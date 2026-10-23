package com.eyue.reader.data

import android.content.Context
import android.util.AtomicFile
import com.eyue.reader.engine.PdfEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import org.json.JSONObject
import org.json.JSONArray

private val speechPreparationLocks = Array(32) { Mutex() }
private val speechSeedLocks = Array(32) { Mutex() }
private val readabilityLock = Any()

private fun speechReadableFile(context: Context, book: Book, chapter: Int): AtomicFile =
    AtomicFile(File(context.filesDir, "books/${book.id}/speech/readable-$chapter.json"))

private fun speechReadableIdentity(book: Book, chapter: Int): String {
    val value = book.chapters[chapter]
    // Native editable chapters retain their own cache paths; their stamps invalidate a prior
    // readable marker even when an external editor changes text before the next catalogue save.
    val files = if (value.publicationHref != null || book.format == BookFormat.PDF) "" else
        (listOfNotNull(value.textPath) + value.pages.mapNotNull { it.textPath }).joinToString("|") {
            val file = File(it); "$it:${file.length()}:${file.lastModified()}"
        }
    return readerCacheToken("${readerSpeechSourceIdentity(book)}:$chapter:${value.publicationHref}:$files")
}

internal fun recordAiSpeechReadable(context: Context, book: Book, chapter: Int, readable: Boolean): Unit = synchronized(readabilityLock) {
    val file = speechReadableFile(context, book, chapter)
    val output = file.startWrite()
    try {
        output.write(JSONObject().put("identity", speechReadableIdentity(book, chapter)).put("readable", readable)
            .toString().toByteArray(Charsets.UTF_8))
        file.finishWrite(output)
    } catch (error: Throwable) { file.failWrite(output); throw error }
}

/** Unknown chapters remain required, so a partial conversion cannot advertise whole-book completion. */
internal fun aiSpeechReadableChapters(context: Context, book: Book): Set<Int> = synchronized(readabilityLock) {
    book.chapters.indices.filterTo(mutableSetOf()) { index ->
        val row = runCatching { JSONObject(speechReadableFile(context, book, index).readFully().toString(Charsets.UTF_8)) }.getOrNull()
        row == null || row.optString("identity") != speechReadableIdentity(book, index) || row.optBoolean("readable", true)
    }
}

/** Speaker continuity is indexed by the full preceding content generation, never by a page number. */
internal suspend fun cachedAiSpeechRoleChapterSeeds(context: Context, book: Book, chapters: Set<Int>,
    commonRoles: List<BookVoiceRole>): Map<Int, String?> {
    if (chapters.isEmpty()) return emptyMap()
    val roles = readerCacheToken(JSONObject().put("book", JSONArray(book.voiceRoles.map { it.toJson() }))
        .put("common", JSONArray(commonRoles.map { it.toJson() })).toString())
    val root = File(context.filesDir, "books/${book.id}/speech/role-seeds-$roles")
    val lock = speechSeedLocks[(root.path.hashCode() and Int.MAX_VALUE) % speechSeedLocks.size]
    return lock.withLock {
        val active = currentCoroutineContext()
        val planner = AiSpeechRolePlanner(book.id, book.voiceRoles, commonRoles) { active.ensureActive() }
        var previous: String? = null
        var prefix = readerCacheToken("role-seeds-v1:${readerSpeechSourceIdentity(book)}:$roles")
        val seeds = mutableMapOf<Int, String?>()
        for (index in 0..chapters.max()) {
            active.ensureActive()
            if (index in chapters) seeds[index] = previous
            if (index == chapters.max()) break
            prefix = readerCacheToken("$prefix:${speechReadableIdentity(book, index)}")
            val file = AtomicFile(File(root, "$index.json"))
            val row = runCatching { JSONObject(file.readFully().toString(Charsets.UTF_8)) }.getOrNull()
            if (row?.optString("identity") == prefix) {
                previous = row.optString("next").takeIf { it.isNotEmpty() && it != "null" }
            } else {
                val prepared = prepareAiSpeechChapter(context, book, index)
                previous = planner.seedRoleId(aiSpeechChapterSegments(prepared, index).toList(), previous)
                active.ensureActive()
                val output = file.startWrite()
                try {
                    output.write(JSONObject().put("identity", prefix).put("next", previous ?: JSONObject.NULL)
                        .toString().toByteArray(Charsets.UTF_8))
                    file.finishWrite(output)
                } catch (error: Throwable) { file.failWrite(output); throw error }
            }
        }
        seeds
    }
}

/** Explicit narration/conversion prepares only the requested chapter; opening a book never calls this. */
internal suspend fun prepareAiSpeechChapter(context: Context, book: Book, chapterIndex: Int): Book = withContext(Dispatchers.IO) {
    val chapter = book.chapters[chapterIndex]
    val prepared = when {
        chapter.publicationHref != null -> loadChapterContent(context, book, chapterIndex).chapter
        book.format == BookFormat.PDF && chapter.pages.any { it.pdfPage >= 0 && it.textPath == null } -> {
            val identity = readerSpeechSourceIdentity(book)
            val root = File(context.filesDir, "books/${book.id}/speech/pdf-$identity/$chapterIndex")
            speechPreparationLocks[(identity.hashCode() and Int.MAX_VALUE) % speechPreparationLocks.size].withLock {
                val source = prepareReaderSource(context, book)
                val missing = chapter.pages.any { !File(root, "page-${it.pdfPage}.txt").isFile }
                if (missing) {
                    // The document belongs to this preparation, including all cancellation/error paths.
                    val session = PdfEngine.open(context, source)
                    try {
                        for (page in chapter.pages) {
                            currentCoroutineContext().ensureActive()
                            val file = AtomicFile(File(root, "page-${page.pdfPage}.txt"))
                            if (file.baseFile.isFile) continue
                            val text = session.text(page.pdfPage)
                            currentCoroutineContext().ensureActive()
                            val output = file.startWrite()
                            try { output.write(text.toByteArray(Charsets.UTF_8)); file.finishWrite(output) }
                            catch (error: Throwable) { file.failWrite(output); throw error }
                        }
                    } finally { session.close() }
                }
                chapter.copy(pages = chapter.pages.map { page -> page.copy(textPath = File(root, "page-${page.pdfPage}.txt").absolutePath) })
            }
        }
        else -> chapter
    }
    if (prepared == chapter) book else book.copy(chapters = book.chapters.mapIndexed { index, value -> if (index == chapterIndex) prepared else value })
}
