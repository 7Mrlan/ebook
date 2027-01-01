package com.eyue.reader.ui

import androidx.compose.foundation.ExperimentalFoundationApi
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
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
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
    val barHeightPx = with(density) { TocRowHeight.toPx() }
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
    // 滚动条刻度、拖动气泡都按「扁平 item 下标」换算成 0f..1f 的滚动比例（总条目数换算成内容
    // 长度）：目录每一行都是 48dp 的图标行，与 AppScrollThumb 自己的「平均项高 × 条目数」估算
    // 同源，刻度不会跑偏到别处。
    val motion = LocalAppMotionEnabled.current && !LocalAppEinkMode.current
    // 列表在「当前行落位」之前是隐形的，条目动画也要等到那一刻再开，否则开场会看见半透明的
    // 条目在淡入（与 animateSword = settled 同一个理由）。
    val rowMotion = motion && settled
    BoxWithConstraints(Modifier.fillMaxWidth().weight(1f)) {
        val viewportPx = if (constraints.hasBoundedHeight) constraints.maxHeight.toFloat() else 0f
        val rowPx = with(density) { TocRowHeight.toPx() }
        val tocMarks: List<Float> = remember(sectionStarts, visibleRows.size, viewportPx, rowPx) {
            val scrollable = visibleRows.size - if (rowPx > 0f) viewportPx / rowPx else 0f
            if (visibleRows.isEmpty() || scrollable <= 1f) emptyList()
            else sectionStarts.map { (it / scrollable).coerceIn(0f, 1f) }
        }
        val sectionTitles = remember(sections) { sections.map { it.head.entry.title.ifBlank { "正文" } } }
        val currentSection = remember(sections, highlightKey) {
            sections.indexOfFirst { section ->
                section.head.key == highlightKey || section.children.any { it.key == highlightKey }
            }
        }
        LazyColumn(Modifier.fillMaxSize().testTag("reader_contents_list")
            // The first layout starts from the collapsed list; keep it invisible until the exact
            // current row is in place so opening the panel never shows a jump.
            .alpha(if (!settled && pendingCurrentScroll) 0f else 1f),
            state = listState, contentPadding = PaddingValues(bottom = 16.dp)) {
            sections.forEachIndexed { sectionIndex, section ->
                val head = section.head
                // Every part header is sticky: a pinned bar has to be pushed out by the next
                // sticky header, otherwise it would stay on top of the following parts.
                // 有意不给这条 sticky 行挂 animateItem（下面两类普通行都挂）：吸顶横条的落位每帧
                // 由 sticky 逻辑按列表上缘重算，再叠一层 placement 动画会和吸顶抢同一条纵轴
                // （展开/折叠时横条会脱离吸顶，或把上一帧的位置再播一遍），所以这里保持硬切。
                if (head.hasChildren) stickyHeader(key = "head:${head.key}") {
                    val onStep: (Int) -> Unit = { direction ->
                        val target = (sectionIndex + direction).coerceIn(0, sections.lastIndex)
                        scope.launch { listState.animateScrollToItem(sectionStarts[target]) }
                    }
                    TocPartRow(head, head.key in expandedGroups, head.key == highlightKey,
                        pickMode, selected, cache, animateSword = settled,
                        onToggle = { expandedGroups = expandedGroups.toggle(head.key) },
                        onOpen = { onNavigate(head.entry.anchor) },
                        onSelect = { checked, chapter -> selected = selected.select(chapter, checked) },
                        selectable = onGenerate != null,
                        onStep = onStep)
                } else item(key = head.key) {
                    // A root chapter is not a part: its row must leave vertical drags to the
                    // LazyColumn, including fling velocity, instead of consuming a step gesture.
                    TocChapterRow(head, false, head.key == highlightKey,
                        pickMode, selected, cache, animateSword = settled,
                        onToggle = {}, onOpen = { onNavigate(head.entry.anchor) },
                        onSelect = { checked, chapter -> selected = selected.select(chapter, checked) },
                        selectable = onGenerate != null,
                        modifier = Modifier.animateItem(
                            fadeInSpec = reducedOr(MotionTokens.itemFade, rowMotion),
                            fadeOutSpec = reducedOr(MotionTokens.itemFade, rowMotion),
                            placementSpec = reducedOr(MotionTokens.reflow, rowMotion)))
                }
                if (section.children.isNotEmpty()) items(section.children, key = { it.key }) { row ->
                    TocChapterRow(row, row.key in expandedGroups, row.key == highlightKey,
                        pickMode, selected, cache, animateSword = settled,
                        onToggle = { expandedGroups = expandedGroups.toggle(row.key) },
                        onOpen = { onNavigate(row.entry.anchor) },
                        onSelect = { checked, chapter -> selected = selected.select(chapter, checked) },
                        selectable = onGenerate != null,
                        modifier = Modifier.animateItem(
                            fadeInSpec = reducedOr(MotionTokens.itemFade, rowMotion),
                            fadeOutSpec = reducedOr(MotionTokens.itemFade, rowMotion),
                            placementSpec = reducedOr(MotionTokens.reflow, rowMotion)))
                }
            }
        }
        // 叠在内容之上、贴右缘：目录条目靠右的内边距（TocRowFrame 的 16dp）已经让出了它的
        // 16dp 命中区，所以拖动拇指不会和行内的点击、滚动抢手势（tip 032 §1）。
        AppScrollThumb(state = listState, modifier = Modifier.align(Alignment.CenterEnd),
            marks = tocMarks, activeMark = tocMarks.getOrNull(currentSection),
            dragLabel = { fraction -> tocSectionTitleAt(sectionTitles, tocMarks, fraction) })
    }
}

/** 目录每一行都是 48dp 的图标行（48dp 的箭头按钮 / 占位），刻度与跳部估算共用这个值。 */
private val TocRowHeight = 48.dp

/** 拖动气泡：返回离当前滚动比例最近的那个部头标题（tip 032 §7）。 */
private fun tocSectionTitleAt(titles: List<String>, marks: List<Float>, fraction: Float): String? {
    if (marks.isEmpty() || marks.size != titles.size) return null
    var nearest = 0
    for (index in marks.indices) {
        if (abs(marks[index] - fraction) < abs(marks[nearest] - fraction)) nearest = index
    }
    return titles.getOrNull(nearest)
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
    // 右内边距 16dp：滚动条拇指的命中区就是右缘 16dp 的竖条，行内容（标题按钮、状态药丸）
    // 必须让出来，否则贴着右缘会被拇指吃掉（tip 032 §1）。
    Row(modifier.fillMaxWidth().padding(start = indentDp.dp, end = 16.dp).heightIn(min = 44.dp),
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
    animateSword: Boolean,
    onStep: (Int) -> Unit,
) {
    val dark = MaterialTheme.colorScheme.surface.luminanceIsDark()
    val chapter = node.chapter
    // The gesture coroutine outlives recomposition, so it must read the latest step targets.
    val step by rememberUpdatedState(onStep)
    TocRowFrame(
        indentDp = 12,
        modifier = Modifier.background(MaterialTheme.colorScheme.surface),
        leading = {
            if (node.hasChildren) IconButton(onClick = onToggle,
                modifier = Modifier.size(48.dp)
                    // 跳部手势只挂在部头的箭头上（tip 032 §0/§1）：整行都挂会连 change.consume()
                    // 把 LazyColumn 的纵向滚动一起吞掉，在部头上拖一下就跳部、根本滚不动目录；
                    // 箭头以外的整行交还给列表滚动，点击展开/折叠不受影响（拖动过 touch slop
                    // 才会触发跳部，轻点仍是 toggle）。
                    .pointerInput(node.key) {
                        val threshold = 38.dp.toPx()
                        var total = 0f
                        detectVerticalDragGestures(
                            onDragStart = { total = 0f },
                            onVerticalDrag = { change, dy -> total += dy; change.consume() },
                            onDragCancel = { total = 0f },
                            onDragEnd = { if (abs(total) > threshold) step(if (total < 0f) 1 else -1) },
                        )
                    }
                    .semantics {
                        contentDescription = "${if (expanded) "收起" else "展开"}${node.entry.title}"
                    }) {
                    SwordArrow(if (expanded) SwordDirection.Down else SwordDirection.Right,
                        dark = dark, animate = animateSword)
                }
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
    animateSword: Boolean,
    modifier: Modifier = Modifier,
) {
    val dark = MaterialTheme.colorScheme.surface.luminanceIsDark()
    val chapter = node.chapter
    TocRowFrame(
        indentDp = 12 + minOf(node.depth, 8) * 14,
        modifier = modifier,
        leading = {
            if (node.hasChildren) IconButton(onClick = onToggle,
                modifier = Modifier.size(48.dp).semantics {
                    contentDescription = "${if (expanded) "收起" else "展开"}${node.entry.title}"
                }) {
                    SwordArrow(if (expanded) SwordDirection.Down else SwordDirection.Right,
                        dark = dark, animate = animateSword)
                }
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

