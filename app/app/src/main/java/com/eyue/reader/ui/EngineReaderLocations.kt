package com.eyue.reader.ui

import com.eyue.reader.data.Book
import com.eyue.reader.engine.ReaderAnchor
import com.eyue.reader.engine.ReaderSession
import org.json.JSONObject
import com.eyue.reader.data.readerCompatibilityPosition

internal fun ReaderAnchor?.publicationHref(): String? = (this as? ReaderAnchor.Publication)?.let {
    android.net.Uri.parse(JSONObject(it.locator).optString("href")).path.orEmpty().removePrefix("/")
}

internal fun ReaderSession.entryIndex(anchor: ReaderAnchor? = location.value): Int = when (anchor) {
    is ReaderAnchor.Pdf -> anchor.page
    is ReaderAnchor.Publication -> {
        val locator = JSONObject(anchor.locator)
        val indexed = locator.optInt("index", -1).takeIf { it in metadata.readingOrder.indices }
        val exact = metadata.readingOrder.indexOfFirst { it.anchor.publicationHref() == anchor.publicationHref() }
        if (locator.optInt("epubPathVersion") < 2 && indexed != null) indexed
        else if (exact >= 0) exact else indexed ?: 0
    }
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
