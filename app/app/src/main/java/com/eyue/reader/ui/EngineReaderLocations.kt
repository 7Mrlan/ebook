package com.eyue.reader.ui

import com.eyue.reader.data.Book
import com.eyue.reader.engine.ReaderAnchor
import com.eyue.reader.engine.ReaderSession
import org.json.JSONObject
import com.eyue.reader.data.readerCompatibilityPosition

internal fun ReaderAnchor?.publicationHref(): String? = (this as? ReaderAnchor.Publication)?.let {
    val locator = JSONObject(it.locator)
    val href = locator.optString("href")
    if (locator.optInt("epubPathVersion") >= 2) href.substringBefore('#').removePrefix("/")
    else android.net.Uri.parse(href).path.orEmpty().removePrefix("/")
}

/** One compatibility rule for reader chrome and speech; unknown resources must stay unknown. */
internal fun ReaderSession.publicationEntryIndex(anchor: ReaderAnchor.Publication): Int? {
    val locator = JSONObject(anchor.locator)
    val order = metadata.readingOrder
    if (locator.has("readingOrderSize") && locator.optInt("readingOrderSize") != order.size) return null
    val href = anchor.publicationHref()
    val indexed = locator.optInt("index", -1).takeIf { it in order.indices }
    if (locator.optInt("epubPathVersion") >= 2) {
        if (indexed != null && order[indexed].anchor.publicationHref() == href) return indexed
        return order.indexOfFirst { it.anchor.publicationHref() == href }.takeIf { it >= 0 }
    }
    fun matches(index: Int): Boolean {
        val entry = order[index].anchor as? ReaderAnchor.Publication ?: return false
        val legacy = JSONObject(entry.locator).optString("legacyHref").takeIf { it.isNotBlank() }
            ?.let { android.net.Uri.parse(it).path.orEmpty().removePrefix("/") }
        return entry.publicationHref() == href || legacy == href
    }
    if (indexed != null && matches(indexed)) return indexed
    // Only an exact canonical or recorded OPF-relative alias can bridge an old record. An index
    // alone is not evidence that a missing resource belongs to this reading order.
    return order.indices.filter(::matches).singleOrNull()
}

internal fun ReaderSession.entryIndex(anchor: ReaderAnchor? = location.value): Int = when (anchor) {
    is ReaderAnchor.Pdf -> anchor.page
    is ReaderAnchor.Publication -> publicationEntryIndex(anchor) ?: 0
    is ReaderAnchor.Text -> anchor.chapter
    else -> 0
}.coerceIn(0, metadata.readingOrder.lastIndex.coerceAtLeast(0))

internal fun ReaderSession.progress(anchor: ReaderAnchor?): Float {
    val count = metadata.readingOrder.size.coerceAtLeast(1)
    return when (anchor) {
        is ReaderAnchor.Publication -> {
            val locations = JSONObject(anchor.locator).optJSONObject("locations")
            if (locations?.has("totalProgression") == true) locations.optDouble("totalProgression", 0.0).toFloat()
            else (entryIndex(anchor) + (locations?.optDouble("progression", 0.0) ?: 0.0)).toFloat() / count
        }
        is ReaderAnchor.Pdf -> if (count <= 1) 0f else anchor.page.toFloat() / (count - 1)
        else -> entryIndex(anchor).toFloat() / count
    }.coerceIn(0f, 1f)
}

/** Legacy numeric coordinates remain useful to old backup/note lists, while the engine anchor is authoritative. */
internal fun Book.compatibleCoordinates(session: ReaderSession, anchor: ReaderAnchor): Pair<Int, Int> {
    val position = readerCompatibilityPosition(this, anchor)
    return position.chapter to position.page
}

internal fun Book.legacyPdfAnchor(chapter: Int, page: Int): ReaderAnchor.Pdf =
    ReaderAnchor.Pdf(chapters.getOrNull(chapter)?.pages?.getOrNull(page)?.pdfPage?.takeIf { it >= 0 }
        ?: (chapters.take(chapter.coerceAtLeast(0)).sumOf { it.pages.size } + page.coerceAtLeast(0)))
