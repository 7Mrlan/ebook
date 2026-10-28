package com.eyue.reader.ui

import android.content.Context
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.eyue.reader.data.Book
import com.eyue.reader.data.loadChapterContent
import com.eyue.reader.data.TextReplacement
import com.eyue.reader.engine.ReaderAnchor
import com.eyue.reader.engine.ReaderSearchMatch
import com.eyue.reader.engine.ReaderSearchOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal fun Book.searchChapter(match: ReaderSearchMatch): Int {
    val target = match.anchor
    return when (target) {
        is ReaderAnchor.Text -> target.chapter.takeIf { it in chapters.indices } ?: -1
        is ReaderAnchor.Publication -> {
            val href = target.publicationHref()?.substringBefore('#') ?: return -1
            // A reading-order resource is not necessarily a TOC chapter. Never authorize an edit
            // using its numeric position alone when the publication has a different structure.
            val candidates = chapters.indices.filter { chapters[it].publicationHref?.substringBefore('#') == href }
            candidates.singleOrNull() ?: -1
        }
        else -> -1
    }
}

internal fun Book.searchDisplayMatch(match: ReaderSearchMatch): ReaderSearchMatch {
    val chapter = chapters.getOrNull(searchChapter(match))
    val title = match.entryTitle.ifBlank { chapter?.title ?: "第 ${match.entryIndex + 1} 章" }
    return match.copy(entryTitle = title, path = listOfNotNull(chapter?.tocParentTitle?.takeIf(String::isNotBlank), title).distinct().joinToString(" / "))
}

/** Both checks are needed: this preflight identifies the source excerpt, while the existing VM
 * transaction checks expected text again after acquiring edit ownership. No approximate edit is saved. */
internal suspend fun verifySearchEdit(context: Context, book: Book, match: ReaderSearchMatch,
    query: String, options: ReaderSearchOptions, replacement: String): ReaderSearchResult = withContext(Dispatchers.IO) {
    val chapter = book.searchChapter(match)
    check(chapter in book.chapters.indices) { "此结果无法对应可编辑章节，请重新导入或搜索" }
    val source = loadChapterContent(context, book, chapter).text
    val expected = match.text
    check(expected.isNotEmpty()) { "搜索片段已失效，请重新搜索" }
    val start = match.excerptStart
    val exact = start >= 0 && start <= source.length - expected.length && source.regionMatches(start, expected, 0, expected.length)
    val resolved = if (exact) start else {
        val found = source.indexOf(expected)
        check(found >= 0 && source.indexOf(expected, found + 1) < 0) { "正文已变化或片段不唯一，请重新搜索后编辑" }
        found
    }
    ReaderSearchResult(chapter, 0, resolved, expected, query, options, searchEditChanges(match, replacement, resolved))
}

/** Preserve unchanged context and the gaps between proximity terms in the VM's relocation plan. */
private fun searchEditChanges(match: ReaderSearchMatch, replacement: String, absolute: Int): List<TextReplacement> {
    val original = match.text
    fun minimal(from: Int, until: Int, value: String): TextReplacement? {
        val old = original.substring(from, until)
        var first = 0
        while (first < old.length && first < value.length && old[first] == value[first]) first++
        if (first == old.length && first == value.length) return null
        if (first > 0 && first < old.length && old[first].isLowSurrogate() && old[first - 1].isHighSurrogate()) first--
        var end = old.length; var newEnd = value.length
        while (end > first && newEnd > first && old[end - 1] == value[newEnd - 1]) { end--; newEnd-- }
        if (end > 0 && end < old.length && old[end].isLowSurrogate() && old[end - 1].isHighSurrogate()) { end++; newEnd++ }
        return TextReplacement(absolute + from + first, absolute + from + end, value.substring(first, newEnd))
    }
    val ranges = mutableListOf<Pair<Int, Int>>()
    for (span in match.spans.sortedBy { it.start }) {
        check(span.start >= 0 && span.endExclusive <= original.length && span.start < span.endExclusive) { "匹配位置已失效" }
        val previous = ranges.lastOrNull()
        if (previous != null && span.start < previous.second) ranges[ranges.lastIndex] = previous.first to maxOf(previous.second, span.endExclusive)
        else ranges += span.start to span.endExclusive
    }
    if (ranges.isNotEmpty()) {
        val length = replacement.length - original.length + ranges.sumOf { it.second - it.first }
        if (length >= 0 && length % ranges.size == 0) {
            val width = length / ranges.size
            val start = ranges.first().first
            if (start + width <= replacement.length) {
                val value = replacement.substring(start, start + width)
                val candidate = StringBuilder(original)
                ranges.asReversed().forEach { (from, until) -> candidate.replace(from, until, value) }
                if (candidate.toString() == replacement) return ranges.mapNotNull { (from, until) -> minimal(from, until, value) }
            }
        }
    }
    return listOfNotNull(minimal(0, original.length, replacement))
}

@Composable
internal fun ReaderSearchReturnTag(dark: Boolean, label: String, onReturn: () -> Unit,
    onResults: () -> Unit, onDismiss: () -> Unit, modifier: Modifier = Modifier) {
    val ink = Color(if (dark) 0xFFD7E7EB else 0xFF2E4540)
    Surface(modifier.widthIn(max = 420.dp), shape = RoundedCornerShape(22.dp),
        color = Color(if (dark) 0xFF203145 else 0xFFF0FBF5), contentColor = ink, shadowElevation = 6.dp) {
        Row(Modifier.padding(start = 3.dp, end = 3.dp), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onReturn, modifier = Modifier.weight(1f, fill = false),
                contentPadding = PaddingValues(horizontal = 10.dp)) {
                ReaderSearchGlyph("sword", dark, Modifier.size(20.dp))
                Text("返回 $label", Modifier.padding(start = 6.dp), color = ink, fontSize = 11.sp,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            TextButton(onClick = onResults, contentPadding = PaddingValues(horizontal = 8.dp)) {
                Text("搜索结果", color = ink, fontSize = 11.sp)
            }
            IconButton(onClick = onDismiss, modifier = Modifier.size(44.dp)) {
                Icon(androidx.compose.ui.res.painterResource(if (dark) com.eyue.reader.R.drawable.reader_search_clear_dark
                    else com.eyue.reader.R.drawable.reader_search_clear_light), "关闭返回标签", Modifier.size(16.dp), tint = ink)
            }
        }
    }
}
