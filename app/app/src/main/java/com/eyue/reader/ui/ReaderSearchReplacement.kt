package com.eyue.reader.ui

import com.eyue.reader.data.TextReplacement
import com.eyue.reader.engine.ReaderSearchMatch
import com.eyue.reader.engine.ReaderSearchOptions
import com.eyue.reader.engine.ReaderSearchRequest
import com.eyue.reader.engine.ReaderSearchScope
import com.eyue.reader.engine.ReaderAnchor

/** Exact per-match replacement data; offsets are original UTF-16 chapter coordinates. */
internal data class ReaderKeywordReplacementPlan(
    val expectedExcerpt: String,
    val replacementExcerpt: String,
    val changes: List<TextReplacement>,
)

/** Immutable evidence sent to the VM before a whole-book replacement can be authorized. */
internal data class ReaderSearchReplaceAllRequest(
    val request: ReaderSearchRequest,
    val matches: List<ReaderSearchMatch>,
    val complete: Boolean,
    val truncated: Boolean,
    val stopped: Boolean,
    val error: String?,
    val replacementCount: Int,
    val offsetsValid: Boolean,
) {
    val matchCount: Int get() = matches.size
    val canReplaceAllMatches: Boolean get() =
        request.query.isNotBlank() && complete && !truncated && !stopped && error == null && matchCount > 0 &&
        offsetsValid
    val canReplaceWholeBook: Boolean get() = request.options.scope == ReaderSearchScope.BOOK && canReplaceAllMatches
}
internal fun readerKeywordReplacementPlan(match: ReaderSearchMatch, replacement: String): ReaderKeywordReplacementPlan? {
    val normalizedReplacement = replacement.replace("\r\n", "\n").replace('\r', '\n')
    val ranges = mergeSearchSpans(match) ?: return null
    val changes = ranges.map { (start, end) ->
        TextReplacement(match.excerptStart + start, match.excerptStart + end, normalizedReplacement)
    }
    val preview = buildString(match.text.length + changes.sumOf { it.text.length - (it.end - it.start) }) {
        var cursor = 0
        ranges.forEach { (start, end) ->
            append(match.text, cursor, start)
            append(normalizedReplacement)
            cursor = end
        }
        append(match.text, cursor, match.text.length)
    }
    return ReaderKeywordReplacementPlan(match.text, preview, changes)
}

internal fun matchedSearchTerms(match: ReaderSearchMatch): List<String>? =
    mergeSearchSpans(match)?.map { (start, end) -> match.text.substring(start, end) }

/** Merge overlaps within a proximity result while preserving every untouched gap. */
private fun mergeSearchSpans(match: ReaderSearchMatch): List<Pair<Int, Int>>? {
    if (match.spans.isEmpty() || match.excerptStart < 0 || match.sourceStart < match.excerptStart ||
        match.sourceEnd < match.sourceStart || match.sourceEnd > match.excerptStart + match.text.length) return null
    val ranges = mutableListOf<Pair<Int, Int>>()
    for (span in match.spans.sortedWith(compareBy({ it.start }, { it.endExclusive }))) {
        if (span.start < 0 || span.endExclusive <= span.start || span.endExclusive > match.text.length) return null
        if (!isCodePointBoundary(match.text, span.start) || !isCodePointBoundary(match.text, span.endExclusive)) return null
        val previous = ranges.lastOrNull()
        if (previous != null && span.start < previous.second) {
            ranges[ranges.lastIndex] = previous.first to maxOf(previous.second, span.endExclusive)
        } else ranges += span.start to span.endExclusive
    }
    if (ranges.isEmpty()) return null
    if (match.excerptStart + ranges.first().first != match.sourceStart ||
        match.excerptStart + ranges.last().second != match.sourceEnd) return null
    return ranges
}

private fun isCodePointBoundary(text: String, offset: Int): Boolean =
    offset !in 1 until text.length || !(text[offset].isLowSurrogate() && text[offset - 1].isHighSurrogate())

internal fun readerSearchReplacementBatch(
    request: ReaderSearchRequest,
    matches: List<ReaderSearchMatch>,
    complete: Boolean,
    truncated: Boolean,
    stopped: Boolean,
    error: String?,
): ReaderSearchReplaceAllRequest {
    val immutableMatches = matches.toList()
    val plans = immutableMatches.map { readerKeywordReplacementPlan(it, "") }
    val validOffsets = plans.all { it != null }
    val replacementCount = plans.sumOf { it?.changes?.size ?: 0 }
    val nonOverlapping = immutableMatches.indices.groupBy { matchSourceKey(immutableMatches[it]) }.values.all { indices ->
        val edits = indices.flatMap { index -> plans[index]?.changes.orEmpty() }
            .sortedWith(compareBy<TextReplacement> { it.start }.thenBy { it.end })
        edits.zipWithNext().all { (left, right) -> left.end <= right.start }
    }
    return ReaderSearchReplaceAllRequest(request, immutableMatches, complete, truncated, stopped, error,
        replacementCount, validOffsets && nonOverlapping)
}

private fun matchSourceKey(match: ReaderSearchMatch): String = when (val anchor = match.anchor) {
    is ReaderAnchor.Publication -> "publication:${anchor.publicationHref()?.substringBefore('#') ?: match.entryIndex}"
    is ReaderAnchor.Text -> "text:${anchor.chapter}"
    is ReaderAnchor.Pdf -> "pdf:${anchor.page}"
    is ReaderAnchor.Unknown -> "entry:${match.entryIndex}"
}
