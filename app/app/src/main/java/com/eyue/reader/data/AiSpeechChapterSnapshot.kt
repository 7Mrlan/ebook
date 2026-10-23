package com.eyue.reader.data

import android.content.Context
import com.eyue.reader.data.cloud.AndroidCloudResourceAccess
import com.eyue.reader.ui.ReaderSpeechSegment
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/** Evidence belongs to the complete chapter that produced the audio keys, never a later reread. */
internal data class AiSpeechChapterEvidence(
    val bookId: String,
    val chapterIndex: Int,
    val chapterId: String,
    val contentVersion: Int,
    val sources: List<AiSpeechChapterSourceEvidence>,
    val sourceDigest: String,
)

internal data class AiSpeechChapterSourceEvidence(val page: Int, val path: String, val strongToken: String?)

internal data class AiSpeechChapterSnapshot(val segments: List<ReaderSpeechSegment>, val evidence: AiSpeechChapterEvidence)

internal data class AiSpeechPreparedChapterCompletion(
    val evidence: AiSpeechChapterEvidence,
    val seedRoleId: String?,
    val keys: List<String>,
    val completeChapter: Boolean,
)

/** Null tokens explicitly require fresh bytes at publication; provider timestamps are not versions. */
internal interface AiSpeechChapterSourceAccess {
    fun readText(path: String): String
    fun strongToken(path: String): String?
}

internal class AndroidAiSpeechChapterSourceAccess(context: Context) : AiSpeechChapterSourceAccess {
    private val resources = AndroidCloudResourceAccess(context)
    override fun readText(path: String): String = File(path).readText()
    override fun strongToken(path: String): String? = resources.strongToken(path)
}

internal suspend fun loadAiSpeechChapterSnapshot(
    context: Context,
    book: Book,
    chapterIndex: Int,
    sourceAccess: AiSpeechChapterSourceAccess = AndroidAiSpeechChapterSourceAccess(context),
): AiSpeechChapterSnapshot = withContext(Dispatchers.IO) {
    val active = currentCoroutineContext()
    readAiSpeechChapterSnapshot(book, chapterIndex, sourceAccess) { active.ensureActive() }
}

internal fun aiSpeechChapterSources(book: Book, chapterIndex: Int): List<Pair<Int, String>> {
    val chapter = book.chapters[chapterIndex]
    return chapter.textPath?.let { listOf(0 to it) } ?: chapter.pages.mapIndexedNotNull { page, source ->
        source.textPath?.let { page to it }
    }
}

internal fun readAiSpeechChapterSnapshot(book: Book, chapterIndex: Int, sourceAccess: AiSpeechChapterSourceAccess,
    checkActive: () -> Unit = {}): AiSpeechChapterSnapshot {
    checkActive()
    val sources = aiSpeechChapterSources(book, chapterIndex).map { (page, path) ->
        checkActive()
        AiSpeechChapterSourceEvidence(page, path, sourceAccess.strongToken(path))
    }
    val segments = sources.map { source ->
        checkActive()
        ReaderSpeechSegment(chapterIndex, source.page, 0, sourceAccess.readText(source.path)).also { checkActive() }
    }
    // Observe all files before and after reading: a multi-page chapter must have one coherent identity.
    for (source in sources) {
        checkActive()
        if (sourceAccess.strongToken(source.path) != source.strongToken) throw IOException("朗读正文已变化，请重试")
    }
    return AiSpeechChapterSnapshot(segments, AiSpeechChapterEvidence(book.id, chapterIndex, book.chapters[chapterIndex].id,
        book.contentVersion, sources, aiSpeechSourceDigest(segments)))
}

internal fun aiSpeechSourceDigest(segments: List<ReaderSpeechSegment>): String {
    val digest = MessageDigest.getInstance("SHA-256")
    for (segment in segments) {
        digest.update("${segment.page}:${segment.offset}:${segment.text.length}:".toByteArray(Charsets.UTF_8))
        digest.update(segment.text.toByteArray(Charsets.UTF_8))
    }
    return digest.digest().joinToString("") { "%02x".format(it) }
}

internal fun AiSpeechChapterEvidence.matchesChapter(book: Book, chapterIndex: Int): Boolean =
    bookId == book.id && this.chapterIndex == chapterIndex && chapterIndex in book.chapters.indices &&
        chapterId == book.chapters[chapterIndex].id && contentVersion == book.contentVersion &&
        sources.map { it.page to it.path } == aiSpeechChapterSources(book, chapterIndex)

internal fun AiSpeechChapterEvidence.hasCurrentStrongTokens(access: AiSpeechChapterSourceAccess,
    checkActive: () -> Unit = {}): Boolean = sources.all { source ->
    checkActive()
    source.strongToken != null && access.strongToken(source.path) == source.strongToken
}
