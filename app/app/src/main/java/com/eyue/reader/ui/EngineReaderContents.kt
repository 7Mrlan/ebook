package com.eyue.reader.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.eyue.reader.data.AiSpeechBatchProgress
import com.eyue.reader.data.Book
import com.eyue.reader.engine.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

private data class EngineContentsRow(val entry: ReaderEntry, val depth: Int, val href: String?, val chapter: Int)

@Composable
internal fun EngineReaderContents(session: ReaderSession?, currentEntry: Int, book: Book,
    onGenerate: ((Set<Int>) -> Unit)?, busy: Boolean, generation: AiSpeechBatchProgress?,
    onCancel: (() -> Unit)?, cache: ReaderSpeechCacheStatus, onNavigate: (ReaderAnchor) -> Unit) {
    val chapters = book.chapters
    val rows by key(session, chapters) {
        produceState<List<EngineContentsRow>>(emptyList(), session, chapters) {
            // Opening the panel may materialize a large lazy TOC. Keep its anchor construction
            // and href decoding off the UI thread; a new session gets a separate empty state.
            val flattened = withContext(Dispatchers.IO) {
                val context = currentCoroutineContext()
                buildList<EngineContentsRow> {
                    fun flatten(entries: List<ReaderEntry>, depth: Int) {
                        for (index in entries.indices) {
                            context.ensureActive()
                            val entry = entries[index]
                            val href = entry.anchor.publicationHref()
                            val chapter = when (val target = entry.anchor) {
                                is ReaderAnchor.Publication -> {
                                    val indexed = session?.takeIf { it.metadata.readingOrder.size == chapters.size }?.publicationEntryIndex(target)
                                    indexed ?: chapters.indexOfFirst { it.publicationHref?.substringBefore('#')?.removePrefix("/") == href }
                                }
                                else -> -1
                            }
                            add(EngineContentsRow(entry, depth, href, chapter))
                            flatten(entry.children, (depth + 1).coerceAtMost(8))
                        }
                    }
                    flatten(session?.metadata?.entries.orEmpty(), 0)
                }
            }
            currentCoroutineContext().ensureActive()
            value = flattened
        }
    }
    var selected by remember(book.id) { mutableStateOf<Set<Int>>(emptySet()) }
    // The pick checkboxes are a tool, not furniture: they only appear while the user is actively
    // assembling a cache selection, and disappear again once the pick ends or completes.
    var pickMode by remember(book.id) { mutableStateOf(false) }
    ReaderPanelTitle("目录", "${session?.metadata?.readingOrder?.size ?: 0} 个阅读章节或页面")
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
    fun isCurrent(row: EngineContentsRow): Boolean = when (val anchor = row.entry.anchor) {
        is ReaderAnchor.Pdf -> anchor.page == currentEntry
        else -> currentHref != null && row.href == currentHref
    }
    // Open at the chapter the reader is actually in: a 1415-entry TOC starting at the cover is a
    // dead end — the user asked "where am I", and the answer must be visible without scrolling.
    // Exact anchor match only; a fuzzy prefix fallback would match every sibling chapter under
    // the same directory and land the list on a wrong row, so no match means no jump.
    val currentRow = remember(rows, currentHref, currentEntry) {
        rows.indexOfFirst(::isCurrent).takeIf { it >= 0 } ?: -1
    }
    val listState = rememberLazyListState()
    LaunchedEffect(currentRow, rows.size) {
        if (currentRow >= 0 && rows.isNotEmpty()) listState.scrollToItem(currentRow.coerceAtMost(rows.size - 1))
    }
    LazyColumn(Modifier.fillMaxWidth().heightIn(max = 500.dp), state = listState, contentPadding = PaddingValues(bottom = 16.dp)) {
        items(rows) { row ->
            val chapter = row.chapter
            val isCurrent = isCurrent(row)
            Row(Modifier.fillMaxWidth().padding(start = (12 + row.depth * 14).dp, end = 12.dp).heightIn(min = 44.dp),
                verticalAlignment = Alignment.CenterVertically) {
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
