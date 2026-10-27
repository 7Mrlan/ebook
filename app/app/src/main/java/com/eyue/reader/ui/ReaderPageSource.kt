package com.eyue.reader.ui

import com.eyue.reader.data.Chapter

/** Offsets alone survive eviction. They become readable only with the matching resident text. */
internal fun readerPageFitsText(text: String, page: ReaderTextPage): Boolean =
    page.start >= 0 && page.end >= page.start && page.end <= text.length

internal data class ReaderPageSource(
    val text: String,
    val page: ReaderTextPage,
    val chapter: Chapter,
    val styles: ReaderSourceStyles?,
)

/** A view/animation slot owns this immutable source until disposal, not the mutable chapter window. */
internal fun readerPageSource(document: ReaderDocument?, pages: List<List<ReaderTextPage>>,
    chapter: Int, page: Int): ReaderPageSource? {
    if (document == null || chapter !in document.readyChapters) return null
    val text = document.text.getOrNull(chapter) ?: return null
    val span = pages.getOrNull(chapter)?.getOrNull(page) ?: return null
    if (!readerPageFitsText(text, span)) return null
    val source = document.chapters.getOrNull(chapter) ?: return null
    if (span.imageIndex >= 0 && span.imageIndex !in source.inlineImages.indices) return null
    return ReaderPageSource(text, span, source, document.sourceStyles.getOrNull(chapter))
}

internal fun readerPageSourceStillResident(source: ReaderPageSource, document: ReaderDocument?, chapter: Int): Boolean =
    document != null && chapter in document.readyChapters && document.text.getOrNull(chapter) === source.text &&
        document.chapters.getOrNull(chapter) === source.chapter && document.sourceStyles.getOrNull(chapter) === source.styles
