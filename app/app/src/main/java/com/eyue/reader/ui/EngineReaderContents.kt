package com.eyue.reader.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.eyue.reader.data.AiSpeechBatchProgress
import com.eyue.reader.data.Book
import com.eyue.reader.engine.*

private data class EngineContentsRow(val entry: ReaderEntry, val depth: Int)

@Composable
internal fun EngineReaderContents(session: ReaderSession?, currentEntry: Int, book: Book,
    onGenerate: ((Set<Int>) -> Unit)?, busy: Boolean, generation: AiSpeechBatchProgress?,
    onCancel: (() -> Unit)?, cache: ReaderSpeechCacheStatus, onNavigate: (ReaderAnchor) -> Unit) {
    val rows = remember(session) {
        fun flatten(entries: List<ReaderEntry>, depth: Int): List<EngineContentsRow> =
            entries.flatMap { listOf(EngineContentsRow(it, depth)) + flatten(it.children, (depth + 1).coerceAtMost(8)) }
        flatten(session?.metadata?.entries.orEmpty(), 0)
    }
    var selected by remember(book.id) { mutableStateOf<Set<Int>>(emptySet()) }
    ReaderPanelTitle("目录", "${session?.metadata?.readingOrder?.size ?: 0} 个阅读章节或页面")
    if (onGenerate != null) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(onClick = { onGenerate(selected.ifEmpty { book.chapters.indices.toSet() }) }, enabled = !busy) {
                Text(if (selected.isEmpty()) "缓存全书朗读" else "缓存选中章节 (${selected.size})")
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
    LazyColumn(Modifier.fillMaxWidth().heightIn(max = 500.dp), contentPadding = PaddingValues(bottom = 16.dp)) {
        items(rows) { row ->
            val chapter = if (row.entry.anchor is ReaderAnchor.Pdf) -1 else row.entry.anchor.publicationHref()?.let { href ->
                book.chapters.indexOfFirst { it.publicationHref?.substringBefore('#')?.removePrefix("/") == href }
            } ?: -1
            val isCurrent = session?.metadata?.readingOrder?.getOrNull(currentEntry)?.anchor.publicationHref()?.let {
                it == row.entry.anchor.publicationHref()
            } ?: (row.entry.anchor as? ReaderAnchor.Pdf)?.let { it.page == currentEntry } ?: false
            Row(Modifier.fillMaxWidth().padding(start = (12 + row.depth * 14).dp, end = 12.dp)) {
                if (onGenerate != null && chapter >= 0) Checkbox(chapter in selected, { checked -> selected = if (checked) selected + chapter else selected - chapter })
                TextButton(onClick = { onNavigate(row.entry.anchor) }, modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.textButtonColors(contentColor = if (isCurrent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)) {
                    Text(row.entry.title.ifBlank { "正文" }, Modifier.fillMaxWidth())
                }
                if (chapter in cache.chapters) Text("已缓存", Modifier.padding(top = 16.dp), style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}
