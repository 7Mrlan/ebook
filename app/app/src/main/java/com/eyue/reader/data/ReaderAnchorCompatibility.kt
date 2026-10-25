package com.eyue.reader.data

import android.net.Uri
import com.eyue.reader.engine.ReaderAnchor
import org.json.JSONObject

internal data class ReaderCompatibilityPosition(val chapter: Int, val page: Int, val offset: Int, val progress: Float)

private fun publicationResource(value: String): String = Uri.parse(value).path.orEmpty().removePrefix("/")

/** Legacy fields remain meaningful for existing history, AI chapter selection and backup clients. */
internal fun readerCompatibilityPosition(book: Book, anchor: ReaderAnchor): ReaderCompatibilityPosition {
    fun position(chapter: Int = book.chapterIndex, page: Int = book.pageIndex, offset: Int = book.characterOffset,
                 progress: Float = book.progress) = ReaderCompatibilityPosition(chapter, page, offset, progress.coerceIn(0f, 1f))
    return when (anchor) {
        is ReaderAnchor.Publication -> {
            val locator = runCatching { JSONObject(anchor.locator) }.getOrNull() ?: return position()
            val resource = publicationResource(locator.optString("href"))
            val legacyResource = locator.optString("legacyHref").takeIf { it.isNotBlank() }?.let(::publicationResource)
            // Existing libraries may still have OPF-relative chapter paths. A versioned Foliate
            // index can bridge to those records only while the reading-order cardinality agrees.
            val indexed = locator.optInt("index", -1).takeIf { it in book.chapters.indices &&
                (locator.has("readingOrderSize") && locator.optInt("readingOrderSize") == book.chapters.size ||
                    !locator.has("readingOrderSize") && locator.optInt("epubPathVersion") < 2) &&
                book.chapters[it].publicationHref?.let(::publicationResource)?.let { known -> known == resource || known == legacyResource } == true }
            val index = indexed ?: book.chapters.indexOfFirst { it.publicationHref?.let(::publicationResource) == resource }
                .takeIf { it >= 0 } ?: book.chapterIndex.coerceIn(0, (book.chapters.size - 1).coerceAtLeast(0))
            val locations = locator.optJSONObject("locations")
            val fraction = locations?.optDouble("progression", 0.0)?.takeIf(Double::isFinite)?.coerceIn(0.0, 1.0) ?: 0.0
            val total = locations?.optDouble("totalProgression", Double.NaN)?.takeIf(Double::isFinite)
                ?: if (book.chapters.isNotEmpty()) (index + fraction) / book.chapters.size else book.progress.toDouble()
            val count = book.chapters.getOrNull(index)?.characterCount ?: -1
            position(index, 0, if (count >= 0) (fraction * count).toInt() else 0, total.toFloat())
        }
        is ReaderAnchor.Pdf -> {
            var preceding = 0
            for ((index, chapter) in book.chapters.withIndex()) {
                val page = chapter.pages.indexOfFirst { it.pdfPage == anchor.page }
                if (page >= 0) return position(index, page, 0,
                    (preceding + page).toFloat() / (book.chapters.sumOf { it.pages.size } - 1).coerceAtLeast(1))
                preceding += chapter.pages.size
            }
            position(page = anchor.page, offset = 0)
        }
        is ReaderAnchor.Text -> {
            val total = book.chapters.sumOf { it.characterCount.coerceAtLeast(0).toLong() }
            val sameViewport = book.chapterIndex == anchor.chapter && book.characterOffset == anchor.offset
            position(anchor.chapter, if (book.chapterIndex == anchor.chapter) book.pageIndex else 0, anchor.offset,
                if (sameViewport || total <= 0) book.progress else anchor.absoluteOffset.toFloat() / total)
        }
        is ReaderAnchor.Unknown -> position()
    }
}

/** Resolution is transient; incomplete historical records are kept verbatim in the catalogue. */
internal fun legacyAnnotationAnchor(book: Book, annotation: Annotation): ReaderAnchor? {
    annotation.readerAnchor?.let { return ReaderAnchor.decode(it) }
    val chapter = book.chapters.getOrNull(annotation.chapterIndex) ?: return null
    if (book.format == BookFormat.PDF) {
        val page = chapter.pages.getOrNull(annotation.pageIndex)?.pdfPage?.takeIf { it >= 0 }
            ?: annotation.pageIndex.takeIf { it >= 0 } ?: return null
        return ReaderAnchor.Pdf(page)
    }
    val href = chapter.publicationHref ?: return null
    val locator = JSONObject().put("href", href).put("type", "application/xhtml+xml").put("title", chapter.title)
        .put("index", annotation.chapterIndex).put("readingOrderSize", book.chapters.size)
    if (annotation.quote.isNotBlank()) locator.put("text", JSONObject().put("highlight", annotation.quote))
    else if (chapter.characterCount > 0) locator.put("locations", JSONObject().put("progression",
        annotation.characterOffset.toDouble().div(chapter.characterCount).coerceIn(0.0, 1.0)))
    return ReaderAnchor.Publication(locator.toString(), book.sourceSha256)
}
