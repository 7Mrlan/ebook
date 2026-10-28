package com.eyue.reader.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.eyue.reader.R
import com.eyue.reader.data.AiSpeechBatchProgress
import com.eyue.reader.data.Book
import com.eyue.reader.engine.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs

/** One part and the rows currently visible under it; the part header is the section's pinned bar. */
private data class TocSection(val head: EngineOutlineNode, val children: List<EngineOutlineNode>)

/**
 * Split the flattened outline into part sections. Every depth-0 row owns the rows that follow it
 * until the next depth-0 row, so a pinned part header stays above exactly its own chapters.
 */
private fun List<EngineOutlineNode>.toTocSections(): List<TocSection> {
    val out = ArrayList<TocSection>()
    var head: EngineOutlineNode? = null
    var children = ArrayList<EngineOutlineNode>()
    for (node in this) {
        if (node.depth == 0 || head == null) {
            head?.let { out += TocSection(it, children) }
            head = node
            children = ArrayList()
        } else {
            children += node
        }
    }
    head?.let { out += TocSection(it, children) }
    return out
}

@OptIn(ExperimentalFoundationApi::class)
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
    // A current row hidden inside a collapsed part cannot be highlighted; fall back to its nearest
    // visible ancestor so the user still sees where the part is.
    val highlightKey = remember(visibleRows, outline, currentNode) {
        val currentKey = outline.nodes.getOrNull(currentNode)?.key ?: return@remember null
        if (visibleRows.any { it.key == currentKey }) currentKey else {
            val parents = outline.ancestors(currentNode)
            visibleRows.lastOrNull { it.key in parents }?.key
        }
    }
    // Positioning the list is only allowed on the exact row: the fallback above points at an
    // ancestor, and scrolling to it would park the reader at the part header, not the chapter.
    val currentExact = remember(visibleRows, outline, currentNode) {
        val currentKey = outline.nodes.getOrNull(currentNode)?.key ?: return@remember false
        visibleRows.any { it.key == currentKey }
    }
    val sections = remember(visibleRows) { visibleRows.toTocSections() }
    // Flat LazyColumn index of every section head; each section is one header plus its children.
    val sectionStarts = remember(sections) {
        var running = 0
        sections.map { section ->
            val start = running
            running += 1 + section.children.size
            start
        }
    }
    val flatIndex = remember(sections, highlightKey) {
        val target = highlightKey ?: return@remember -1
        var index = 0
        for (section in sections) {
            if (section.head.key == target) return@remember index
            index++
            for (child in section.children) {
                if (child.key == target) return@remember index
                index++
            }
        }
        -1
    }
    val currentIsChild = remember(sections, highlightKey) {
        sections.any { section -> section.children.any { it.key == highlightKey } }
    }
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    // A part row is 48dp tall: its 48dp icon button is the tallest child of the 44dp minimum row.
    val barHeightPx = with(density) { 48.dp.toPx() }
    var settled by remember(session) { mutableStateOf(false) }
    LaunchedEffect(pendingCurrentScroll, currentExact, flatIndex, sections.size) {
        if (!pendingCurrentScroll) { settled = true; return@LaunchedEffect }
        // Wait for the frame where the expanded ancestors made the current row visible; the
        // effect re-runs on that frame because currentExact/flatIndex change with it.
        if (!currentExact || flatIndex < 0) {
            if (currentNode < 0) { pendingCurrentScroll = false; settled = true }
            return@LaunchedEffect
        }
        listState.scrollToItem(flatIndex)
        // The pinned part bar covers the first visible row; push the current chapter below it so
        // "第几部" and "第几章" read as one header plus its first item.
        if (currentIsChild) listState.scrollBy(-barHeightPx)
        pendingCurrentScroll = false
        settled = true
    }
    // A current row that never resolves (unmatched anchor, edited source) must not leave the list
    // hidden forever; after the first attempt there is nothing left to wait for.
    LaunchedEffect(pendingCurrentScroll) {
        if (!pendingCurrentScroll) return@LaunchedEffect
        delay(700)
        if (pendingCurrentScroll) { pendingCurrentScroll = false; settled = true }
    }
    Box(Modifier.fillMaxWidth().weight(1f)) {
        LazyColumn(Modifier.fillMaxSize().testTag("reader_contents_list")
            // The first layout starts from the collapsed list; keep it invisible until the exact
            // current row is in place so opening the panel never shows a jump.
            .alpha(if (!settled && pendingCurrentScroll) 0f else 1f),
            state = listState, contentPadding = PaddingValues(bottom = 16.dp)) {
            sections.forEachIndexed { sectionIndex, section ->
                val head = section.head
                // Every part header is sticky: a pinned bar has to be pushed out by the next
                // sticky header, otherwise it would stay on top of the following parts.
                stickyHeader(key = "head:${head.key}") {
                    val onStep: (Int) -> Unit = { direction ->
                        val target = (sectionIndex + direction).coerceIn(0, sections.lastIndex)
                        scope.launch { listState.animateScrollToItem(sectionStarts[target]) }
                    }
                    TocPartRow(head, head.key in expandedGroups, head.key == highlightKey,
                        pickMode, selected, cache,
                        onToggle = { expandedGroups = expandedGroups.toggle(head.key) },
                        onOpen = { onNavigate(head.entry.anchor) },
                        onSelect = { checked, chapter -> selected = selected.select(chapter, checked) },
                        selectable = onGenerate != null,
                        onStep = onStep)
                }
                if (section.children.isNotEmpty()) items(section.children, key = { it.key }) { row ->
                    TocChapterRow(row, row.key in expandedGroups, row.key == highlightKey,
                        pickMode, selected, cache,
                        onToggle = { expandedGroups = expandedGroups.toggle(row.key) },
                        onOpen = { onNavigate(row.entry.anchor) },
                        onSelect = { checked, chapter -> selected = selected.select(chapter, checked) },
                        selectable = onGenerate != null)
                }
            }
        }
    }
}

private fun Set<String>.toggle(key: String): Set<String> = if (key in this) this - key else this + key

private fun Set<Int>.select(chapter: Int, checked: Boolean): Set<Int> =
    if (checked) this + chapter else this - chapter

/** Shared row frame: icon slot + title + optional trailing pill, at the established sizes. */
@Composable
private fun TocRowFrame(
    indentDp: Int,
    modifier: Modifier = Modifier,
    leading: @Composable () -> Unit,
    afterLeading: @Composable () -> Unit = {},
    trailing: @Composable RowScope.() -> Unit = {},
    title: @Composable RowScope.() -> Unit,
) {
    Row(modifier.fillMaxWidth().padding(start = indentDp.dp, end = 12.dp).heightIn(min = 44.dp),
        verticalAlignment = Alignment.CenterVertically) {
        leading()
        afterLeading()
        title()
        trailing()
    }
}

@Composable
private fun TocPartRow(
    node: EngineOutlineNode,
    expanded: Boolean,
    current: Boolean,
    pickMode: Boolean,
    selected: Set<Int>,
    cache: ReaderSpeechCacheStatus,
    onToggle: () -> Unit,
    onOpen: () -> Unit,
    onSelect: (Boolean, Int) -> Unit,
    selectable: Boolean,
    onStep: (Int) -> Unit,
) {
    val dark = MaterialTheme.colorScheme.surface.luminanceIsDark()
    val chapter = node.chapter
    // The gesture coroutine outlives recomposition, so it must read the latest step targets.
    val step by rememberUpdatedState(onStep)
    TocRowFrame(
        indentDp = 12,
        modifier = Modifier
            .background(MaterialTheme.colorScheme.surface)
            .pointerInput(node.key) {
                val threshold = 38.dp.toPx()
                var total = 0f
                detectVerticalDragGestures(
                    onDragStart = { total = 0f },
                    onVerticalDrag = { change, dy -> total += dy; change.consume() },
                    onDragCancel = { total = 0f },
                    onDragEnd = { if (abs(total) > threshold) step(if (total < 0f) 1 else -1) },
                )
            },
        leading = {
            if (node.hasChildren) IconButton(onClick = onToggle,
                modifier = Modifier.size(48.dp).semantics {
                    contentDescription = "${if (expanded) "收起" else "展开"}${node.entry.title}"
                }) { ReaderContentsSword(open = expanded, dark = dark) }
            else Spacer(Modifier.size(48.dp))
        },
        afterLeading = {
            if (pickMode && selectable && chapter >= 0)
                Checkbox(chapter in selected, { checked -> onSelect(checked, chapter) })
        },
        trailing = {
            if (current) Surface(color = MaterialTheme.colorScheme.primary.copy(alpha = .12f), shape = appShape(6.dp)) {
                Text("当前", Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                    style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
            }
            if (chapter in cache.chapters) Text("已缓存", Modifier.padding(start = 6.dp), style = MaterialTheme.typography.labelSmall)
        },
    ) {
        TextButton(onClick = onOpen, modifier = Modifier.weight(1f),
            colors = ButtonDefaults.textButtonColors(contentColor = if (current) MaterialTheme.colorScheme.primary
                else MaterialTheme.colorScheme.onSurface)) {
            Text(node.entry.title.ifBlank { "正文" }, Modifier.fillMaxWidth())
        }
    }
}

@Composable
private fun TocChapterRow(
    node: EngineOutlineNode,
    expanded: Boolean,
    current: Boolean,
    pickMode: Boolean,
    selected: Set<Int>,
    cache: ReaderSpeechCacheStatus,
    onToggle: () -> Unit,
    onOpen: () -> Unit,
    onSelect: (Boolean, Int) -> Unit,
    selectable: Boolean,
) {
    val dark = MaterialTheme.colorScheme.surface.luminanceIsDark()
    val chapter = node.chapter
    TocRowFrame(
        indentDp = 12 + minOf(node.depth, 8) * 14,
        leading = {
            if (node.hasChildren) IconButton(onClick = onToggle,
                modifier = Modifier.size(48.dp).semantics {
                    contentDescription = "${if (expanded) "收起" else "展开"}${node.entry.title}"
                }) { ReaderContentsSword(open = expanded, dark = dark) }
            else Spacer(Modifier.size(48.dp))
        },
        afterLeading = {
            if (pickMode && selectable && chapter >= 0)
                Checkbox(chapter in selected, { checked -> onSelect(checked, chapter) })
        },
        trailing = {
            if (current) Surface(color = MaterialTheme.colorScheme.primary.copy(alpha = .12f), shape = appShape(6.dp)) {
                Text("当前", Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                    style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
            }
            if (chapter in cache.chapters) Text("已缓存", Modifier.padding(start = 6.dp), style = MaterialTheme.typography.labelSmall)
        },
    ) {
        TextButton(onClick = onOpen, modifier = Modifier.weight(1f),
            colors = ButtonDefaults.textButtonColors(contentColor = if (current) MaterialTheme.colorScheme.primary
                else MaterialTheme.colorScheme.onSurface)) {
            Text(node.entry.title.ifBlank { "正文" }, Modifier.fillMaxWidth())
        }
    }
}

/**
 * The TOC reuses the reader's blade artwork: edge-on it points at the part it will open, and a tap
 * turns the same sword a quarter turn so it points at the chapters below. Only the turn is
 * animated, plus the arc the blade swept, which fades so it never competes with the list.
 */
@Composable
private fun ReaderContentsSword(open: Boolean, dark: Boolean, modifier: Modifier = Modifier) {
    val motion = LocalAppMotionEnabled.current && !LocalAppEinkMode.current
    val rotation by animateFloatAsState(
        targetValue = if (open) -90f else 0f,
        animationSpec = if (motion) tween(durationMillis = 240, easing = CubicBezierEasing(.34f, 1.28f, .64f, 1f))
        else tween(durationMillis = 0),
        label = "contentsSword",
    )
    val trail = remember { Animatable(0f) }
    // Opening the panel expands the current part, so the first composition must not look like a
    // tap: the sweep only plays once the user actually changes a part's state.
    var armed by remember { mutableStateOf(false) }
    LaunchedEffect(open) {
        if (!armed) { armed = true; return@LaunchedEffect }
        if (!motion) { trail.snapTo(0f); return@LaunchedEffect }
        trail.snapTo(1f)
        trail.animateTo(0f, tween(durationMillis = 320, easing = LinearEasing))
    }
    val jade = if (dark) Color(0xFF79DFCA) else Color(0xFF087965)
    Box(modifier.size(20.dp), contentAlignment = Alignment.Center) {
        Canvas(Modifier.matchParentSize()) {
            val alpha = trail.value * .4f
            if (alpha > .01f && abs(rotation) > 1f) {
                val radius = 8.5.dp.toPx()
                drawArc(
                    color = jade.copy(alpha = alpha),
                    startAngle = rotation,
                    sweepAngle = -rotation,
                    useCenter = false,
                    topLeft = Offset(size.width / 2f - radius, size.height / 2f - radius),
                    size = Size(radius * 2f, radius * 2f),
                    style = Stroke(width = 1.dp.toPx(), cap = StrokeCap.Round),
                )
            }
        }
        Image(
            painter = painterResource(if (dark) R.drawable.reader_search_sword_dark else R.drawable.reader_search_sword_light),
            contentDescription = null,
            modifier = Modifier.matchParentSize().graphicsLayer { rotationZ = rotation },
        )
    }
}

/** Light surfaces need the dark-stroke artwork and vice versa. */
private fun Color.luminanceIsDark(): Boolean =
    (0.299f * red + 0.587f * green + 0.114f * blue) < 0.5f
