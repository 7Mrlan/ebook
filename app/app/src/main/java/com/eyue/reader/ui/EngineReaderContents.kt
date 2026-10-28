package com.eyue.reader.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.eyue.reader.data.AiSpeechBatchProgress
import com.eyue.reader.data.Book
import com.eyue.reader.engine.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

@Composable
internal fun EngineReaderContents(session: ReaderSession?, currentEntry: Int, book: Book,
    onGenerate: ((Set<Int>) -> Unit)?, busy: Boolean, generation: AiSpeechBatchProgress?,
    onCancel: (() -> Unit)?, cache: ReaderSpeechCacheStatus, onNavigate: (ReaderAnchor) -> Unit) = Column(Modifier.fillMaxSize()) {
    val chapters = book.chapters
    val outline by key(session, chapters) {
        produceState(EngineReaderOutlineIndex.build(emptyList(), emptyList()), session, chapters) {
            // Opening the panel may materialize a large lazy TOC. Keep its anchor construction
            // and href decoding off the UI thread; a new session gets a separate empty state.
            val index = withContext(Dispatchers.IO) {
                val context = currentCoroutineContext()
                context.ensureActive()
                val chapterByHref = buildMap {
                    chapters.forEachIndexed { chapter, item ->
                        item.publicationHref?.substringBefore('#')?.removePrefix("/")?.let { putIfAbsent(it, chapter) }
                    }
                }
                EngineReaderOutlineIndex.build(
                    entries = session?.metadata?.entries.orEmpty(),
                    readingOrder = session?.metadata?.readingOrder.orEmpty(),
                    chapterByHref = chapterByHref,
                    readingOrderIndex = { anchor ->
                        val publication = anchor as? ReaderAnchor.Publication
                        publication?.let { session?.publicationEntryIndex(it) }
                    },
                    checkActive = { context.ensureActive() },
                )
            }
            currentCoroutineContext().ensureActive()
            value = index
        }
    }
    var selected by remember(book.id) { mutableStateOf<Set<Int>>(emptySet()) }
    // The pick checkboxes are a tool, not furniture: they only appear while the user is actively
    // assembling a cache selection, and disappear again once the pick ends or completes.
    var pickMode by remember(book.id) { mutableStateOf(false) }
    Text("${session?.metadata?.readingOrder?.size ?: 0} 个阅读章节或页面",
        Modifier.padding(horizontal = 24.dp, vertical = 12.dp), style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant)
    if (onGenerate != null) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (!pickMode) {
                TextButton(onClick = { pickMode = true }, enabled = !busy) { Text("缓存朗读章节") }
            } else {
                TextButton(onClick = {
                    onGenerate(selected.ifEmpty { book.chapters.indices.toSet() })
                    selected = emptySet(); pickMode = false
                }, enabled = !busy) {
                    Text(if (selected.isEmpty()) "缓存全书朗读" else "缓存选中章节 (${selected.size})")
                }
                TextButton(onClick = { selected = emptySet(); pickMode = false }) { Text("取消") }
            }
            if (busy && onCancel != null) TextButton(onClick = onCancel) { Text("取消生成") }
        }
        generation?.let { status ->
            Text(status.error ?: if (status.running) "正在生成：${status.chapterTitle} (${status.completed}/${status.total})"
                else if (status.cancelled) "已取消，完成的音频已保留" else "朗读缓存已完成",
                Modifier.padding(horizontal = 20.dp), maxLines = 2, style = MaterialTheme.typography.bodySmall)
            status.fraction?.let { fraction -> LinearProgressIndicator(progress = { fraction }, modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp)) }
        }
    }
    val currentHref = session?.metadata?.readingOrder?.getOrNull(currentEntry)?.anchor.publicationHref()
    val currentNode = remember(outline, currentHref, currentEntry) {
        val pdfMatch = outline.nodes.indexOfFirst { (it.entry.anchor as? ReaderAnchor.Pdf)?.page == currentEntry }
        if (pdfMatch >= 0) pdfMatch else outline.deepestMatch(currentHref)
    }
    var expandedGroups by remember(session) { mutableStateOf<Set<String>>(emptySet()) }
    var pendingCurrentScroll by remember(session) { mutableStateOf(false) }
    LaunchedEffect(session, outline.nodes, currentNode) {
        if (outline.nodes.isNotEmpty() && currentNode >= 0) {
            expandedGroups = expandedGroups + outline.ancestors(currentNode)
            pendingCurrentScroll = true
        }
    }
    val visibleRows = remember(outline, expandedGroups) { visibleEngineOutlineNodes(outline.nodes, expandedGroups) }
    val visibleCurrentRow = remember(visibleRows, currentNode) {
        val currentKey = outline.nodes.getOrNull(currentNode)?.key ?: return@remember -1
        visibleRows.indexOfFirst { it.key == currentKey }.takeIf { it >= 0 } ?: run {
            val parentKeys = outline.ancestors(currentNode)
            visibleRows.indexOfLast { it.key in parentKeys }
        }
    }
    // Open at the chapter the reader is actually in: a 1415-entry TOC starting at the cover is a
    // dead end — the user asked "where am I", and the answer must be visible without scrolling.
    // Exact anchor match only; a fuzzy prefix fallback would match every sibling chapter under
    // the same directory and land the list on a wrong row, so no match means no jump.
    val listState = rememberLazyListState()
    LaunchedEffect(pendingCurrentScroll, visibleRows, currentNode) {
        // Expanding another part must not pull the user back to the reading chapter.
        // Automatic scrolling belongs only to a newly opened/current-changed outline.
        if (pendingCurrentScroll && visibleRows.getOrNull(visibleCurrentRow)?.key == outline.nodes.getOrNull(currentNode)?.key) {
            listState.scrollToItem(visibleCurrentRow)
            pendingCurrentScroll = false
        }
    }
    LazyColumn(Modifier.fillMaxWidth().weight(1f).testTag("reader_contents_list"), state = listState, contentPadding = PaddingValues(bottom = 16.dp)) {
        items(visibleRows, key = { it.key }) { row ->
            val chapter = row.chapter
            val isCurrent = visibleRows.getOrNull(visibleCurrentRow)?.key == row.key
            Row(Modifier.fillMaxWidth().padding(start = (12 + row.depth.coerceAtMost(8) * 14).dp, end = 12.dp).heightIn(min = 44.dp),
                verticalAlignment = Alignment.CenterVertically) {
                if (row.hasChildren) IconButton(onClick = {
                    expandedGroups = if (row.key in expandedGroups) expandedGroups - row.key else expandedGroups + row.key
                }, modifier = Modifier.size(48.dp).semantics {
                    contentDescription = "${if (row.key in expandedGroups) "收起" else "展开"}${row.entry.title}"
                }) { Icon(if (row.key in expandedGroups) Icons.Filled.ExpandMore else Icons.Filled.ChevronRight, null) }
                else Spacer(Modifier.width(48.dp))
                if (pickMode && onGenerate != null && chapter >= 0)
                    Checkbox(chapter in selected, { checked -> selected = if (checked) selected + chapter else selected - chapter })
                TextButton(onClick = { onNavigate(row.entry.anchor) }, modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.textButtonColors(contentColor = if (isCurrent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)) {
                    Text(row.entry.title.ifBlank { "正文" }, Modifier.fillMaxWidth())
                }
                if (isCurrent) Surface(color = MaterialTheme.colorScheme.primary.copy(alpha = .12f), shape = appShape(6.dp)) {
                    Text("当前", Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                        style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                }
                if (chapter in cache.chapters) Text("已缓存", Modifier.padding(start = 6.dp), style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}
