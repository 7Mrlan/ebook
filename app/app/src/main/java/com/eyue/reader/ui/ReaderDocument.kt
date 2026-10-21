package com.eyue.reader.ui

import com.eyue.reader.data.Chapter

internal data class ReaderDocument(val text: List<String>, val pageText: List<List<String>>, val errors: List<String>,
    val sourceStyles: List<ReaderSourceStyles?> = emptyList(), val scrollBlocks: List<List<ReaderTextPage>> = emptyList(),
    val scrollIndex: ReaderScrollIndex? = null, val chapters: List<Chapter> = emptyList(),
    val readyChapters: Set<Int> = emptySet(), val readText: (suspend (Int) -> String)? = null)

internal fun ReaderDocument.withLoadedChapter(index: Int, loaded: ReaderLoadedChapter,
    sourceChapters: List<Chapter>, retainedChapters: Set<Int>): ReaderDocument {
    // The store's LRU cannot reclaim payloads while Compose still references them. Keep the
    // same bounded window here, including visible/interaction pins supplied by the reader.
    val resident = (readyChapters + index).intersect(retainedChapters + index)
    val texts = text.toMutableList()
    val styles = sourceStyles.toMutableList()
    val preparedChapters = chapters.toMutableList()
    for (previous in readyChapters - resident) {
        texts[previous] = ""
        styles[previous] = null
        preparedChapters[previous] = sourceChapters[previous]
    }
    texts[index] = loaded.text
    styles[index] = loaded.styles
    preparedChapters[index] = loaded.chapter
    // Scroll boundaries contain only offsets. Retaining them avoids collapsing lazy-list
    // item counts when old text is evicted, so anchors remain valid on a later revisit.
    return copy(text = texts, sourceStyles = styles, chapters = preparedChapters,
        scrollBlocks = scrollBlocks.toMutableList().apply { this[index] = loaded.blocks },
        readyChapters = resident)
}
