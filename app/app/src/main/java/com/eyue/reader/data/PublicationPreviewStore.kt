package com.eyue.reader.data

import android.content.Context
import android.util.AtomicFile
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.security.MessageDigest

internal data class PublicationPreviewRecord(
    val baseBook: Book,
    val previewBook: Book,
    val annotations: List<Annotation>,
    val directories: List<File>,
    val commitBaseDigest: String? = null,
    val commitTargetDigest: String? = null
)

internal data class CompletedPublicationSave(val record: PublicationPreviewRecord, val applyTail: Boolean)

/** Crash-safe local EPUB preview state. It never modifies the linked/original publication. */
internal class PublicationPreviewStore(context: Context) {
    private val application = context.applicationContext
    private val repository = LibraryRepository(application)
    val recoveryIssues = mutableListOf<String>()
    val completedSaves = linkedMapOf<String, CompletedPublicationSave>()
    private data class CandidateKey(val bookId: String, val version: Int, val path: String)
    private data class CandidateStamp(val path: String, val bytes: Long, val modified: Long)
    // A preview EPUB is immutable inside its revision UUID. Reuse its hash while saving progress
    // or annotation snapshots; startup recovery always recomputes the digest from disk.
    private val saveHashCache = object : LinkedHashMap<CandidateKey, Pair<CandidateStamp, String>>(4, .75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<CandidateKey, Pair<CandidateStamp, String>>?) = size > 4
    }

    @Synchronized
    fun save(record: PublicationPreviewRecord) {
        val id = safeBookId(record.baseBook.id)
        require(record.previewBook.id == id && record.baseBook.format == BookFormat.EPUB &&
            record.previewBook.format == BookFormat.EPUB && !record.baseBook.cloudOnly && !record.previewBook.cloudOnly &&
            record.previewBook.contentVersion > record.baseBook.contentVersion && !record.previewBook.hasTextEdits &&
            record.baseBook.sourceSha256?.matches(SHA256) == true &&
            record.annotations.all { it.bookId == id }) { "出版物预览记录无效" }
        require((record.commitBaseDigest == null) == (record.commitTargetDigest == null) &&
            (record.commitBaseDigest == null || record.commitBaseDigest.matches(SHA256) &&
                record.commitTargetDigest!!.matches(SHA256))) { "出版物提交指纹无效" }
        val dirs = validateDirectories(id, record.directories)
        val candidate = requireRevisionFile(record.previewBook.sourcePath, dirs)
        val candidateSha = hashForSave(candidate, CandidateKey(id, record.previewBook.contentVersion, candidate.canonicalPath))
        require(record.previewBook.sourceSha256.equals(candidateSha, ignoreCase = true)) { "出版物预览原件校验失败" }
        val json = JSONObject().put("version", VERSION).put("bookId", id)
            .put("baseBook", repository.writeBook(record.baseBook))
            .put("previewBook", repository.writeBook(record.previewBook))
            .put("annotations", JSONArray(record.annotations.map(repository::writeAnnotation)))
            .put("directories", JSONArray(dirs.map(File::getCanonicalPath)))
            .put("candidateSha256", candidateSha)
            .put("commitBaseDigest", record.commitBaseDigest ?: JSONObject.NULL)
            .put("commitTargetDigest", record.commitTargetDigest ?: JSONObject.NULL)
        write(id, json.toString().toByteArray(Charsets.UTF_8))
    }

    /** Invalid or stale records are retained on disk for review, never auto-applied or deleted. */
    @Synchronized
    fun loadAll(library: LibraryState): Map<String, PublicationPreviewRecord> {
        recoveryIssues.clear()
        completedSaves.clear()
        val result = linkedMapOf<String, PublicationPreviewRecord>()
        val books = library.books.associateBy { it.id }
        books.values.filter { it.format == BookFormat.EPUB && !it.cloudOnly }.forEach { book ->
            load(book, library.annotations.filter { it.bookId == book.id })?.let { result[book.id] = it }
        }
        return result
    }

    @Synchronized
    fun delete(bookId: String) {
        atomic(safeBookId(bookId)).delete()
        saveHashCache.keys.removeAll { it.bookId == bookId }
    }

    /** Called only after the completed preview's latest position/notes have been saved to the library. */
    @Synchronized
    fun finishCompletedSave(bookId: String) {
        val id = safeBookId(bookId)
        val record = completedSaves[id]?.record ?: return
        val candidate = requireAnyRevisionFile(id, record.previewBook.sourcePath)
        atomic(id).delete()
        completedSaves.remove(id)
        record.directories.filterNot { dir -> revisionDirectoryIsReferenced(dir, listOf(candidate.path)) }
            .forEach { dir ->
                val safe = runCatching { dir.canonicalFile }.getOrNull() ?: return@forEach
                val root = File(application.filesDir, "books/$id/revisions").canonicalFile
                if (safe.parentFile == root && REVISION_ID.matches(safe.name)) safe.deleteRecursively()
            }
        saveHashCache.keys.removeAll { it.bookId == id }
    }

    /** Preview-owned revision directories are protected even when a record cannot be applied. */
    @Synchronized
    fun protectedDirectories(): List<File> = File(application.filesDir, "books").listFiles().orEmpty()
        .filter { it.isDirectory && BOOK_ID.matches(it.name) }
        .flatMap { root ->
            val record = atomic(root.name).baseFile
            if (!record.isFile && !File(record.path + ".bak").isFile) emptyList()
            else File(root, "revisions").listFiles().orEmpty().filter { dir ->
                dir.isDirectory && REVISION_ID.matches(dir.name) && dir.canonicalFile.parentFile == File(root, "revisions").canonicalFile
            }
        }

    private fun load(current: Book, currentAnnotations: List<Annotation>): PublicationPreviewRecord? {
        val atomic = atomic(current.id)
        if (!atomic.baseFile.exists() && !File(atomic.baseFile.path + ".bak").exists()) return null
        return try {
            val bytes = atomic.openRead().use { input ->
                val output = ByteArrayOutputStream()
                val buffer = ByteArray(32 * 1024)
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    require(output.size() + count <= MAX_BYTES) { "出版物预览记录过大" }
                    output.write(buffer, 0, count)
                }
                output.toByteArray()
            }
            val json = JSONObject(bytes.toString(Charsets.UTF_8))
            require(json.getInt("version") == VERSION && json.getString("bookId") == current.id)
            val base = repository.readBook(json.getJSONObject("baseBook"))
            val preview = repository.readBook(json.getJSONObject("previewBook"))
            val candidate = requireAnyRevisionFile(current.id, preview.sourcePath)
            val candidateSha = json.getString("candidateSha256")
            require(candidateSha.equals(hashFile(candidate), ignoreCase = true) &&
                preview.sourceSha256.equals(candidateSha, ignoreCase = true)) { "出版物预览原件校验失败" }
            require(base.id == current.id && base.format == BookFormat.EPUB && !base.cloudOnly &&
                preview.id == current.id && preview.format == BookFormat.EPUB && !preview.cloudOnly &&
                !preview.hasTextEdits && preview.sourceSha256?.matches(SHA256) == true) {
                "出版物预览记录版本或书籍标识无效"
            }
            val annotations = json.getJSONArray("annotations").let { array ->
                (0 until array.length()).map { repository.readAnnotation(array.getJSONObject(it)) }
            }
            require(annotations.all { it.bookId == current.id }) { "出版物预览批注书籍标识不匹配" }
            if (current.contentVersion == preview.contentVersion && current.sourcePath == preview.sourcePath &&
                current.sourceSha256.equals(preview.sourceSha256, ignoreCase = true)) {
                // The source commit may have finished before its latest reader position/notes did.
                // Return the tail snapshot to the VM; it deletes this record only after persisting it.
                val dirs = rawDirectories(current.id, json.getJSONArray("directories"))
                val record = PublicationPreviewRecord(base, preview, annotations,
                    (dirs + candidate.parentFile).distinctBy { it.canonicalPath},
                    json.nullableString("commitBaseDigest"), json.nullableString("commitTargetDigest"))
                val applyTail = when {
                    record.commitBaseDigest == null || record.commitTargetDigest == null -> false
                    else -> when (val currentDigest = commitDigest(current, currentAnnotations)) {
                        record.commitTargetDigest -> false
                        record.commitBaseDigest -> true
                        else -> {
                            recoveryIssues += "${current.title}: 已保存版本之后又有更新，保留预览记录待核对"
                            return null
                        }
                    }
                }
                completedSaves[current.id] = CompletedPublicationSave(record, applyTail)
                return null
            }
            val dirs = validateDirectories(current.id, json.getJSONArray("directories").let { array ->
                (0 until array.length()).map { File(array.getString(it)) }
            })
            require(base.id == current.id && base.format == BookFormat.EPUB && !base.cloudOnly &&
                base.contentVersion == current.contentVersion && base.sourceSha256 == current.sourceSha256 &&
                base.sourcePath == current.sourcePath && base.sourceUri == current.sourceUri &&
                preview.id == current.id && preview.format == BookFormat.EPUB && !preview.cloudOnly &&
                preview.contentVersion > base.contentVersion && !preview.hasTextEdits &&
                preview.sourceSha256?.matches(SHA256) == true && preview.sourcePath != base.sourcePath) {
                "出版物预览基线已变化"
            }
            PublicationPreviewRecord(base, preview, annotations, dirs)
        } catch (error: Exception) {
            recoveryIssues += "${current.title}: ${error.message ?: "出版物预览无法自动恢复"}"
            null
        }
    }

    private fun validateDirectories(bookId: String, values: List<File>): List<File> {
        require(values.isNotEmpty()) { "出版物预览版本目录缺失" }
        val root = File(application.filesDir, "books/$bookId/revisions").canonicalFile
        val dirs = values.map { it.canonicalFile }.distinct()
        require(dirs.size == values.size && dirs.all { dir ->
            dir.parentFile == root && REVISION_ID.matches(dir.name) && dir.isDirectory
        }) { "出版物预览目录无效" }
        return dirs
    }

    private fun requireRevisionFile(path: String?, directories: List<File>): File {
        val file = path?.let { runCatching { File(it).canonicalFile }.getOrNull() }
            ?: throw IOException("出版物预览文件缺失")
        require(file.isFile && file.name == "source.epub" && directories.any { isChild(it, file) }) {
            "出版物预览文件不在专属版本目录中"
        }
        return file
    }

    private fun requireAnyRevisionFile(bookId: String, path: String?): File {
        val file = path?.let { runCatching { File(it).canonicalFile }.getOrNull() }
            ?: throw IOException("出版物预览文件缺失")
        val revisions = File(application.filesDir, "books/$bookId/revisions").canonicalFile
        require(file.isFile && file.name == "source.epub" && REVISION_ID.matches(file.parentFile?.name.orEmpty()) &&
            file.parentFile?.canonicalFile?.parentFile == revisions) { "出版物候选版本路径无效" }
        return file
    }

    private fun rawDirectories(bookId: String, array: JSONArray): List<File> {
        val root = File(application.filesDir, "books/$bookId/revisions").canonicalFile
        return (0 until array.length()).mapNotNull { index ->
            runCatching { File(array.getString(index)).canonicalFile }.getOrNull()?.takeIf { dir ->
                dir.parentFile == root && REVISION_ID.matches(dir.name)
            }
        }
    }

    /** Fingerprint only this book and its annotations; global readingSeconds is unrelated. */
    internal fun commitDigest(book: Book, annotations: List<Annotation>): String {
        require(annotations.all { it.bookId == book.id }) { "出版物批注书籍标识不匹配" }
        val json = JSONObject().put("book", repository.writeBook(book)).put("annotations",
            JSONArray(annotations.sortedBy { it.id }.map(repository::writeAnnotation)))
        return MessageDigest.getInstance("SHA-256").digest(json.toString().toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
    }

    private fun JSONObject.nullableString(key: String): String? =
        if (has(key) && !isNull(key)) optString(key).takeIf { it.isNotEmpty() } else null

    private fun write(bookId: String, bytes: ByteArray) {
        require(bytes.size <= MAX_BYTES) { "出版物预览记录过大" }
        val file = atomic(bookId)
        file.baseFile.parentFile?.mkdirs()
        val output = file.startWrite()
        try {
            output.write(bytes)
            file.finishWrite(output)
        } catch (error: Throwable) {
            file.failWrite(output)
            throw error
        }
    }

    private fun atomic(bookId: String) = AtomicFile(File(application.filesDir, "books/${safeBookId(bookId)}/publication-preview.json"))
    private fun safeBookId(value: String): String { require(BOOK_ID.matches(value)); return value }
    private fun isChild(parent: File, child: File) = child.path.startsWith(parent.path.trimEnd(File.separatorChar) + File.separator)

    private fun hashFile(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(64 * 1024)
        file.inputStream().buffered().use { input ->
            while (true) { val count = input.read(buffer); if (count < 0) break; digest.update(buffer, 0, count) }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private fun hashForSave(file: File, key: CandidateKey): String {
        val stamp = CandidateStamp(file.canonicalPath, file.length(), file.lastModified())
        saveHashCache[key]?.takeIf { it.first == stamp }?.let { return it.second }
        val hash = hashFile(file)
        if (file.isFile && file.length() == stamp.bytes && file.lastModified() == stamp.modified)
            saveHashCache[key] = stamp to hash
        return hash
    }

    private companion object {
        private const val VERSION = 1
        private const val MAX_BYTES = 32 * 1024 * 1024
        private val BOOK_ID = Regex("[A-Za-z0-9_-]{1,128}")
        private val REVISION_ID = Regex("[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}")
        private val SHA256 = Regex("[0-9a-fA-F]{64}")
    }
}
