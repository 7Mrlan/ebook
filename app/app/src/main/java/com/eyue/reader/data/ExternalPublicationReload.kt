package com.eyue.reader.data

import android.content.Context
import com.eyue.reader.engine.FoliateEngine
import com.eyue.reader.engine.ReaderAnchor
import com.eyue.reader.engine.ReaderEntry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.UUID
import java.util.zip.ZipFile

class ExternalPublicationPositionConfirmationRequiredException(val href: String) :
    IOException("当前章节原文已变化，确认后才能按原进度近似恢复")

/** Read-only import refresh. The old private rendition remains owned by the current library record. */
internal object ExternalPublicationReload {
    data class Result(
        val updatedBook: Book,
        val unchangedHrefs: Set<String>,
        val previousAnchor: String?,
        val approximatePosition: Boolean,
        private val baseSha256: String,
        private val newSha256: String,
        private val newChapterIndices: Map<String, Int>
    ) {
        /** Keep stale annotation anchors intact; only anchors belonging to the exact base can inherit the new SHA. */
        fun migrateAnnotationAnchor(raw: String?): String? {
            val anchor = raw?.let(ReaderAnchor::decode) as? ReaderAnchor.Publication ?: return raw
            if (!anchor.originalSha256.equals(baseSha256, ignoreCase = true)) return raw
            val locator = JSONObject(anchor.locator)
            val href = locator.optString("href").takeIf { it.isNotBlank() } ?: return raw
            val resource = resourceHref(href)
            if (resource !in unchangedHrefs) return raw
            newChapterIndices[resource]?.let { locator.put("index", it) }
            locator.put("epubPathVersion", 2).put("readingOrderSize", updatedBook.chapters.size)
            return ReaderAnchor.Publication(locator.toString(), newSha256).encode()
        }

        private companion object {
            fun resourceHref(href: String): String = href.substringBefore('#')
        }
    }

    suspend fun prepare(
        context: Context,
        book: Book,
        expectedExternalSha: String,
        allowApproximatePosition: Boolean,
        anchors: List<String>
    ): Result = withContext(Dispatchers.IO) {
        require(book.format == BookFormat.EPUB && !book.cloudOnly && !book.sourceLinked &&
            !book.sourcePath.isNullOrBlank() && !book.sourceUri.isNullOrBlank()) { "只支持刷新关联原件的私有 EPUB 导入" }
        val oldSha = book.sourceSha256
        require(oldSha?.matches(SHA256) == true) { "书籍缺少原件校验信息，无法安全刷新" }
        val expectedSha = expectedExternalSha.lowercase()
        require(expectedSha.matches(SHA256)) { "外部原件 SHA-256 无效" }

        val bookRoot = File(context.filesDir, "books/${safeBookId(book.id)}").canonicalFile
        val root = File(bookRoot, "revisions").canonicalFile
        require(root.parentFile == bookRoot)
        val revision = File(root, UUID.randomUUID().toString()).canonicalFile
        require(revision.parentFile == root && revision.mkdirs()) { "无法准备外部原件版本目录" }
        try {
            val work = currentCoroutineContext()
            val partial = File(revision, ".source.part")
            val candidate = File(revision, "source.epub")
            val actualSha = copyAndHash(context, requireNotNull(book.sourceUri), partial)
            require(actualSha == expectedSha) { "外部原件在检查后再次变化，请重新检查" }
            work.ensureActive()
            try {
                java.nio.file.Files.move(partial.toPath(), candidate.toPath(), java.nio.file.StandardCopyOption.ATOMIC_MOVE)
            } catch (_: java.nio.file.AtomicMoveNotSupportedException) {
                java.nio.file.Files.move(partial.toPath(), candidate.toPath())
            }
            work.ensureActive()
            require(hashFile(candidate, work) == expectedSha) { "外部原件暂存校验失败" }

            val metadata = FoliateEngine.inspect(context, candidate)
            work.ensureActive()
            require(metadata.readingOrder.isNotEmpty()) { "外部 EPUB 没有可阅读章节" }
            val newHrefs = metadata.readingOrder.map { entry -> entryHref(entry) }
            require(newHrefs.all { it.isNotBlank() }) { "外部 EPUB 目录定位无效，无法安全刷新" }
            val requestedHrefs = linkedSetOf<String>()
            (anchors + listOfNotNull(book.readerAnchor)).forEach { raw ->
                (ReaderAnchor.decode(raw) as? ReaderAnchor.Publication)?.let { anchor ->
                    JSONObject(anchor.locator).optString("href").takeIf { it.isNotBlank() }?.let { requestedHrefs += resourceHref(it) }
                }
            }
            val oldActiveChapter = book.chapters.getOrNull(book.chapterIndex)
            val currentAnchorHasHref = book.readerAnchor?.let { raw ->
                (ReaderAnchor.decode(raw) as? ReaderAnchor.Publication)?.let { anchor ->
                    JSONObject(anchor.locator).optString("href").isNotBlank()
                }
            } == true
            if (!currentAnchorHasHref) oldActiveChapter?.publicationHref?.let { requestedHrefs += resourceHref(it) }
            val oldSource = File(requireNotNull(book.sourcePath)).canonicalFile
            require(oldSource.isFile && oldSource != candidate) { "原私有 EPUB 不存在，无法比较资源" }
            require(hashFile(oldSource, work) == oldSha.lowercase()) { "原私有 EPUB 已变化，无法安全刷新" }
            val resourceHashes = ZipFile(oldSource).use { oldZip ->
                ZipFile(candidate).use { newZip ->
                    val keys = requestedHrefs.toList()
                    keys.associateWith { href -> hashEntry(oldZip, href, work) to hashEntry(newZip, href, work) }
                }
            }
            val unchanged = requestedHrefs.filterTo(linkedSetOf()) { href ->
                resourceHashes[href]?.let { (old, new) -> old != null && old == new } == true
            }
            val newChapterIndices = newHrefs.withIndex().associate { resourceHref(it.value) to it.index }
            val oldChapters = book.chapters.groupBy { chapter -> chapter.publicationHref?.let(::resourceHref).orEmpty() }
                .mapValues { (_, chapters) -> ArrayDeque(chapters) }
            val chapters = metadata.readingOrder.mapIndexed { index, entry ->
                work.ensureActive()
                val href = newHrefs[index]
                val old = oldChapters[href]?.removeFirstOrNull()
                if (old == null) Chapter(title = entry.title.ifBlank { "第 ${index + 1} 节" }, publicationHref = href)
                else if (href in unchanged) old.copy(title = entry.title.ifBlank { old.title }, publicationHref = href)
                else old.copy(title = entry.title.ifBlank { old.title }, publicationHref = href,
                    characterCount = -1, inlineImages = emptyList(), sourceStyles = emptyList(), sourceFootnotes = emptyList(),
                    sourceCssStyles = emptyList(), tocParentTitle = null, lazySourcePath = null)
            }
            val previousAnchor = book.readerAnchor
            val current = updateCurrentAnchor(book, previousAnchor, oldActiveChapter, unchanged, expectedSha,
                allowApproximatePosition, chapters, newChapterIndices)
            File(revision, "origin-anchor.json").writeText(JSONObject()
                .put("version", 1).put("bookId", book.id).put("sourceSha256", book.sourceSha256)
                .put("readerAnchor", previousAnchor ?: JSONObject.NULL).toString())
            work.ensureActive()

            val next = book.copy(title = metadata.title.ifBlank { book.title }, author = metadata.author,
                chapters = chapters, sourcePath = candidate.absolutePath, sourceSha256 = expectedSha,
                sourceFileBytes = candidate.length(), sourceLinked = false, contentVersion = book.contentVersion + 1,
                hasTextEdits = false, renditionPath = null, readerAnchor = current.anchor)
            val position = current.anchor?.let { readerCompatibilityPosition(next, ReaderAnchor.decode(it)) }
            val updated = if (position == null) next else next.copy(chapterIndex = position.chapter,
                pageIndex = position.page, characterOffset = position.offset, progress = position.progress)
            Result(updated, unchanged, previousAnchor, current.approximate, oldSha.lowercase(), expectedSha, newChapterIndices)
        } catch (error: Throwable) {
            revision.deleteRecursively()
            throw error
        }
    }

    private data class CurrentAnchor(val anchor: String?, val approximate: Boolean)

    private fun updateCurrentAnchor(
        book: Book,
        raw: String?,
        activeChapter: Chapter?,
        unchanged: Set<String>,
        newSha: String,
        allowApproximate: Boolean,
        newChapters: List<Chapter>,
        newIndices: Map<String, Int>
    ): CurrentAnchor {
        val oldAnchor = raw?.let(ReaderAnchor::decode) as? ReaderAnchor.Publication
        val locator = oldAnchor?.let { JSONObject(it.locator) }
        val href = locator?.optString("href")?.takeIf { it.isNotBlank() }?.let(::resourceHref)
            ?: activeChapter?.publicationHref?.let(::resourceHref)
        if (href == null) {
            if (raw == null) return CurrentAnchor(null, false)
            if (!allowApproximate) throw ExternalPublicationPositionConfirmationRequiredException("")
            throw IOException("旧阅读位置没有可核对的章节路径，无法安全近似恢复")
        }

        // A locator with another or unknown source SHA cannot authorize its CFI, even when the
        // new resource bytes happen to match. Explicit approval may reuse only its href/progression.
        if (!oldAnchor?.originalSha256.equals(book.sourceSha256, ignoreCase = true)) {
            if (!allowApproximate) throw ExternalPublicationPositionConfirmationRequiredException(href)
            val index = newIndices[href]
                ?: throw IOException("外部 EPUB 已移除旧位置所属章节，无法按原进度恢复")
            val progression = locator?.optJSONObject("locations")?.optDouble("progression", Double.NaN)
                ?.takeIf { it.isFinite() }?.coerceIn(0.0, 1.0)
                ?: activeChapter?.takeIf { it.publicationHref?.let(::resourceHref) == href }
                    ?.characterCount?.takeIf { it > 0 }?.let {
                        (book.characterOffset.toDouble() / it).coerceIn(0.0, 1.0)
                    } ?: 0.0
            val approximate = JSONObject().put("href", href).put("type", "application/xhtml+xml").put("index", index)
                .put("epubPathVersion", 2).put("readingOrderSize", newChapters.size)
                .put("locations", JSONObject().put("progression", progression))
            return CurrentAnchor(ReaderAnchor.Publication(approximate.toString(), newSha).encode(), true)
        }
        val newIndex = newIndices[href]
        if (href in unchanged && newIndex != null) {
            val progression = activeChapter?.characterCount?.takeIf { it > 0 }?.let {
                (book.characterOffset.toDouble() / it).coerceIn(0.0, 1.0)
            } ?: 0.0
            val migrated = locator ?: JSONObject().put("href", href).put("type", "application/xhtml+xml")
                .put("locations", JSONObject().put("progression", progression))
            migrated.put("href", migrated.optString("href", href))
                .put("index", newIndex).put("epubPathVersion", 2).put("readingOrderSize", newChapters.size)
            migrated.optJSONObject("locations")?.remove("totalProgression")
            val anchor = ReaderAnchor.Publication(migrated.toString(), newSha)
            return CurrentAnchor(anchor.encode(), false)
        }
        if (!allowApproximate) throw ExternalPublicationPositionConfirmationRequiredException(href)
        val progression = locator?.optJSONObject("locations")?.optDouble("progression", Double.NaN)
            ?.takeIf { it.isFinite() }?.coerceIn(0.0, 1.0)
            ?: activeChapter?.characterCount?.takeIf { it > 0 }?.let {
                (book.characterOffset.toDouble() / it).coerceIn(0.0, 1.0)
            } ?: 0.0
        val index = newIndex ?: newChapters.indexOfFirst { it.publicationHref?.let(::resourceHref) == href }
        if (index !in newChapters.indices) throw IOException("外部 EPUB 已移除当前章节，无法按原进度恢复")
        val approximate = JSONObject().put("href", href).put("type", "application/xhtml+xml").put("index", index)
            .put("epubPathVersion", 2).put("readingOrderSize", newChapters.size)
            .put("locations", JSONObject().put("progression", progression))
        return CurrentAnchor(ReaderAnchor.Publication(approximate.toString(), newSha).encode(), true)
    }

    private suspend fun copyAndHash(context: Context, source: String, destination: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val work = currentCoroutineContext()
        val buffer = ByteArray(64 * 1024)
        openDocumentStream(context, source).use { input ->
            destination.outputStream().use { output ->
                while (true) {
                    work.ensureActive()
                    val count = input.read(buffer)
                    if (count < 0) break
                    digest.update(buffer, 0, count)
                    output.write(buffer, 0, count)
                }
                output.flush()
            }
        }
        return digest.digest().hex()
    }

    private suspend fun hashEntry(zip: ZipFile, href: String, work: kotlin.coroutines.CoroutineContext): String? {
        val entry = zip.getEntry(href) ?: return null
        if (entry.isDirectory) return null
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(64 * 1024)
        zip.getInputStream(entry).use { input ->
            while (true) {
                work.ensureActive()
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        return digest.digest().hex()
    }

    private suspend fun hashFile(file: File, work: kotlin.coroutines.CoroutineContext): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(64 * 1024)
        file.inputStream().buffered().use { input ->
            while (true) {
                work.ensureActive()
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        return digest.digest().hex()
    }

    private fun entryHref(entry: ReaderEntry): String {
        val anchor = entry.anchor as? ReaderAnchor.Publication ?: throw IOException("外部 EPUB 章节定位格式不受支持")
        return resourceHref(JSONObject(anchor.locator).optString("href"))
    }

    private fun resourceHref(href: String): String = href.substringBefore('#')

    private fun safeBookId(value: String): String {
        require(value.matches(Regex("[A-Za-z0-9_-]{1,128}"))) { "书籍标识无效" }
        return value
    }

    private fun ByteArray.hex(): String = joinToString("") { "%02x".format(it) }
    private val SHA256 = Regex("[a-fA-F0-9]{64}")
}
