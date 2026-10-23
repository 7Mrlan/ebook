package com.eyue.reader.ui

import com.eyue.reader.data.AiSpeechChapterEvidence

/** Full chapter text and its read-time identity travel together through planning. */
internal data class ReaderSpeechChapter(
    val chapter: Int,
    val segments: List<ReaderSpeechSegment>,
    val evidence: AiSpeechChapterEvidence? = null
)

/** A session owns its cursor; the source releases the prepared chapter as soon as it is taken. */
internal class ReaderSpeechSource(
    val startChapter: Int,
    val startPage: Int,
    val startOffset: Int,
    initialChapter: ReaderSpeechChapter,
    private val loader: suspend (Int) -> ReaderSpeechChapter?
) {
    private var initial: ReaderSpeechChapter? = initialChapter

    fun takeInitialChapter(): ReaderSpeechChapter? = initial.also { initial = null }

    suspend fun loadChapter(index: Int): ReaderSpeechChapter? = loader(index)

    fun close() { initial = null }

    fun startingSegments(chapter: ReaderSpeechChapter): List<ReaderSpeechSegment> {
        if (chapter.chapter != startChapter) return chapter.segments
        return chapter.segments.filter { it.page >= startPage }.map { segment ->
            if (segment.page != startPage) segment else {
                require(startOffset in segment.offset..(segment.offset + segment.text.length)) {
                    "朗读位置与章节正文不一致，请重新定位后重试"
                }
                segment.copy(offset = startOffset, text = segment.text.substring(startOffset - segment.offset),
                    roleContext = segment.roleContext ?: segment.text)
            }
        }
    }
}
