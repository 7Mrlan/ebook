package com.eyue.reader.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.eyue.reader.engine.ReaderSearchBatch
import com.eyue.reader.engine.ReaderSearchException
import com.eyue.reader.engine.ReaderSearchMatch
import com.eyue.reader.engine.ReaderSearchMode
import com.eyue.reader.engine.ReaderSearchOptions
import com.eyue.reader.engine.ReaderSearchRequest
import com.eyue.reader.engine.ReaderSearchScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collect
import kotlin.math.abs

/** The reader owns this state, so dismissing the overlay retains the query and exact list position. */
@Stable
internal class ReaderSearchUiState(
    initialQuery: String = "",
    initialOptions: ReaderSearchOptions = ReaderSearchOptions(),
) {
    var query by mutableStateOf(initialQuery)
    var options by mutableStateOf(initialOptions)
    internal var submittedQuery by mutableStateOf(initialQuery.trim())
    var results by mutableStateOf<List<ReaderSearchMatch>>(emptyList())
        internal set
    val listState = LazyListState()
    var loading by mutableStateOf(false)
        internal set
    var error by mutableStateOf<String?>(null)
        internal set
    internal var scanned by mutableIntStateOf(0)
    internal var total by mutableIntStateOf(0)
    internal var truncated by mutableStateOf(false)
    internal var complete by mutableStateOf(false)
    internal var stopped by mutableStateOf(false)
    internal var retryRevision by mutableIntStateOf(0)
    internal val collapsedEntries = mutableStateMapOf<Int, Boolean>()
    internal var revision by mutableIntStateOf(0)
    internal var generation = 0
    internal var cacheKey: SearchScreenKey? = null

    /** Call after a guarded source edit: even an equal query must not reuse stale source excerpts. */
    fun invalidate() { stopped = false; revision++ }

    fun submit() { submittedQuery = query.trim(); stopped = false; revision++ }

    internal fun stop() { generation++; stopped = true; loading = false }
    internal fun retry() { stopped = false; retryRevision++ }
}

internal data class SearchScreenKey(val source: Any, val request: ReaderSearchRequest, val revision: Int)

@Suppress("UNUSED_PARAMETER")
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun ReaderSearchScreen(
    state: ReaderSearchUiState,
    sourceKey: Any,
    currentEntry: Int,
    dark: Boolean,
    motion: Boolean,
    search: (ReaderSearchRequest) -> Flow<ReaderSearchBatch>,
    onDismiss: () -> Unit,
    onNavigate: (ReaderSearchMatch) -> Unit,
    onEdit: ((ReaderSearchMatch, String) -> Unit)? = null,
    /** Receives only replacement text; original UTF-16 hit spans remain on the match. */
    onReplaceKeyword: ((ReaderSearchMatch, String) -> Unit)? = null,
    onReplaceAllMatches: ((ReaderSearchReplaceAllRequest, String) -> Unit)? = null,
    /** Transitional whole-excerpt callback used by the native text reader. */
    onReplace: ((ReaderSearchMatch, String) -> Unit)? = null,
    busy: Boolean = false,
    editingUnavailableReason: String? = null,
) {
    val palette = remember(dark) { SearchScreenPalette(dark) }
    val latestSearch by rememberUpdatedState(search)
    val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateFlow.collectAsState()
    val lifecycleActive = lifecycle.isAtLeast(Lifecycle.State.STARTED)
    val accentForced = state.options.matchCase && state.options.mode in
        setOf(ReaderSearchMode.CONTAINS, ReaderSearchMode.WHOLE_WORD)
    val effectiveOptions = if (accentForced) state.options.copy(matchDiacritics = true) else state.options
    val request = ReaderSearchRequest(state.submittedQuery, effectiveOptions,
        currentEntry = if (state.options.scope == ReaderSearchScope.CHAPTER) currentEntry else 0,
        limit = 500)
    val key = SearchScreenKey(sourceKey, request, state.revision)
    val sourceCurrent = state.cacheKey == key
    val replaceAllRequest = remember(key, state.results, state.complete, state.loading, state.truncated, state.stopped, state.error) {
        if (!state.loading && state.complete && !state.truncated && !state.stopped && state.error == null)
            readerSearchReplacementBatch(request, state.results, state.complete, state.truncated, state.stopped, state.error)
        else null
    }
    var edit by remember { mutableStateOf<SearchScreenEdit?>(null) }
    var menu by remember { mutableStateOf(false) }
    // A hit usually lands within a frame or two, so a placeholder drawn immediately would only
    // ever announce loading over an empty screen. The tail row waits 360ms of real scanning and is
    // appended after the last loaded card, so it cannot push results out of the first screen.
    var tailReady by remember { mutableStateOf(false) }
    LaunchedEffect(state.loading, state.revision) {
        if (!state.loading) { tailReady = false; return@LaunchedEffect }
        tailReady = false
        delay(360)
        tailReady = true
    }
    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val focusRequester = remember { FocusRequester() }
    // Committing a query must release the field, not just the keyboard: a still-focused field
    // reopens the IME on the next window change and keeps the results list squeezed behind it.
    val submit = { state.submit(); focus.clearFocus(force = true); keyboard?.hide(); Unit }
    LaunchedEffect(Unit) { if (state.query.isBlank()) focusRequester.requestFocus() }

    // Each mounted collector owns a generation. Cancellation on close/source/query changes also
    // invalidates queued emissions; cached excerpts belong only to their source and request key.
    DisposableEffect(key) {
        onDispose { state.generation++; state.loading = false }
    }
    // stopped participates in the effect key: stopping cancels the actual source-read coroutine,
    // while generation also rejects already queued results. Partial results remain owned by key.
    // A backgrounded reader cancels its source read too; foregrounding restarts with deduplication.
    LaunchedEffect(key, state.stopped, state.retryRevision, lifecycleActive) {
        val generation = ++state.generation
        val same = state.cacheKey == key
        if (same && (state.complete || state.stopped || !lifecycleActive)) {
            state.loading = false
            return@LaunchedEffect
        }
        if (!same) {
            edit = null
            state.results = emptyList()
            state.scanned = 0
            state.total = 0
            state.truncated = false
            state.complete = false
            state.stopped = false
            state.collapsedEntries.clear()
            state.error = null
            state.cacheKey = key
            state.listState.scrollToItem(0)
        }
        if (!lifecycleActive) {
            state.loading = false
            return@LaunchedEffect
        }
        if (request.query.isBlank()) {
            state.loading = false
            state.complete = true
            return@LaunchedEffect
        }
        state.loading = true
        state.error = null
        try {
            latestSearch(request).collect { batch ->
                if (state.generation != generation) return@collect
                if (batch.matches.isNotEmpty()) {
                    // A closed, incomplete search restarts its flow. Deduplicate those repeated
                    // batches without replacing existing cards or resetting the retained scroll.
                    val known = state.results.mapTo(HashSet()) { it.searchIdentity() }
                    val additions = batch.matches.filter { known.add(it.searchIdentity()) }
                    if (additions.isNotEmpty()) state.results = state.results + additions
                }
                state.scanned = batch.scannedEntries
                state.total = batch.totalEntries
                state.truncated = batch.truncated
                state.complete = batch.complete
            }
            if (state.generation == generation) state.complete = true
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            if (state.generation == generation) {
                state.error = if (failure is ReaderSearchException) failure.message ?: "搜索条件无效"
                else "正文读取失败：${failure.message?.take(180) ?: "请稍后重试"}"
                state.complete = false
            }
        } finally {
            if (state.generation == generation) state.loading = false
        }
    }
    val colorScheme = MaterialTheme.colorScheme.copy(
        primary = palette.jade, onPrimary = palette.background,
        surface = palette.card[0], onSurface = palette.ink,
        surfaceContainer = palette.card[1], surfaceContainerHigh = palette.card[1],
        onSurfaceVariant = palette.muted, outline = palette.outline,
    )
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(
        usePlatformDefaultWidth = false, decorFitsSystemWindows = false,
    )) {
        // Dialog 没有内置进场：搜索是全屏面板（spec c），做一次淡入 + 轻微上移。时长走全屏档
        // MotionTokens.expandFull（与 ReaderFullscreenContents 同一个节奏，不是半屏 expandSheet），
        // 减弱动效 / 墨水屏下由 reducedOr 退化为 snap；位移幅度取浮层统一 token，不再写死 10.dp。
        val enter = remember { Animatable(if (motion) 0f else 1f) }
        LaunchedEffect(Unit) {
            enter.animateTo(1f, reducedOr(MotionTokens.expandFull, motion))
        }
        val risePx = with(LocalDensity.current) { MotionTokens.OverlayEnterOffsetDp.dp.toPx() }
        MaterialTheme(colorScheme = colorScheme) {
            Surface(modifier = Modifier.fillMaxSize()
                .graphicsLayer { alpha = enter.value; translationY = risePx * (1f - enter.value) },
                color = palette.background) {
                Column(Modifier.fillMaxSize().safeDrawingPadding().imePadding()) {
                    Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 16.dp, top = 5.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = onDismiss) {
                            Box(Modifier.semantics { contentDescription = "返回阅读" }) { ReaderSearchGlyph("sword", dark) }
                        }
                        Box(Modifier.weight(1f).height(44.dp), contentAlignment = Alignment.Center) {
                            Box(Modifier.fillMaxWidth().height(32.dp)
                                .clip(RoundedCornerShape(11.dp)).background(palette.field)
                                .border(1.dp, palette.outline, RoundedCornerShape(11.dp)))
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                IconButton(onClick = submit) {
                                    Box(Modifier.semantics { contentDescription = "开始搜索" }) { ReaderSearchGlyph("observe", dark) }
                                }
                                BasicTextField(value = state.query, onValueChange = { state.query = it },
                                    modifier = Modifier.weight(1f).focusRequester(focusRequester).semantics { contentDescription = "搜索内容" },
                                    singleLine = true,
                                    textStyle = TextStyle(color = palette.ink, fontSize = 14.sp),
                                    cursorBrush = SolidColor(palette.jade),
                                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                                    keyboardActions = KeyboardActions(onSearch = { submit() }),
                                    decorationBox = { inner ->
                                        Box { if (state.query.isEmpty()) Text("查找…", color = palette.muted, fontSize = 14.sp); inner() }
                                    })
                                if (state.query.isNotEmpty()) IconButton(onClick = {
                                    state.query = ""; state.submit(); focusRequester.requestFocus(); keyboard?.show()
                                }, modifier = Modifier.size(44.dp)) {
                                    Box(Modifier.semantics { contentDescription = "清空搜索" }) { ReaderSearchGlyph("clear", dark) }
                                }
                            }
                        }
                        Box {
                            IconButton(onClick = { menu = !menu }, modifier = Modifier.size(44.dp)) {
                                Box(Modifier.semantics { contentDescription = "搜索选项" }) { ReaderSearchGlyph("shutter", dark) }
                            }
                            SearchOptionsMenu(menu, { menu = false }, state.options, {
                                state.options = it; state.submit()
                            }, dark, palette)
                        }
                    }
                    Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 12.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(when {
                            !sourceCurrent || state.submittedQuery.isBlank() -> ""
                            state.loading -> if (state.total > 0) "${state.results.size} 处匹配 · 已检索 ${state.scanned}/${state.total}" else "正在检索…"
                            state.stopped -> "${state.results.size} 处匹配 · 已停止"
                            state.error != null -> "${state.results.size} 处匹配 · 搜索未完成"
                            state.truncated -> "已显示 ${state.results.size} 处匹配 · 已达结果上限"
                            else -> "${state.results.size} 处匹配"
                        }, color = palette.muted, fontSize = 10.5.sp)
                        if (busy) Text("正在保存…", color = palette.jade, fontSize = 10.5.sp)
                        else if (sourceCurrent && state.loading) TextButton(onClick = { state.stop() },
                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                            modifier = Modifier.heightIn(min = 44.dp)) { Text("取消搜索", fontSize = 10.5.sp) }
                        else if (sourceCurrent && state.stopped) TextButton(onClick = { state.retry() },
                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                            modifier = Modifier.heightIn(min = 44.dp)) { Text("继续搜索", fontSize = 10.5.sp) }
                        else if (sourceCurrent && !busy && onReplaceAllMatches != null && replaceAllRequest?.canReplaceAllMatches == true)
                            TextButton(onClick = { replaceAllRequest?.let { edit = SearchScreenEdit.ReplaceAll(it) } },
                                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                                modifier = Modifier.heightIn(min = 44.dp)) {
                                Text(if (request.options.scope == ReaderSearchScope.BOOK)
                                    "全书替换 ${replaceAllRequest?.replacementCount ?: 0} 处" else "本章替换 ${replaceAllRequest?.replacementCount ?: 0} 处", fontSize = 10.sp)
                            }
                        else if (sourceCurrent && !busy && onReplaceAllMatches != null && request.options.scope == ReaderSearchScope.BOOK &&
                            (state.truncated || state.stopped || state.error != null))
                            Text("全书替换不可用：搜索结果不完整", color = palette.muted, fontSize = 9.5.sp)
                    }
                    val resultGroups = if (sourceCurrent) state.results.groupBy { it.entryIndex }.toList() else emptyList()
                    // 末尾状态条与下面 LazyColumn 里的 item 一一对应：滚动条刻度要把它们算进
                    // 总条目数，否则比例会整体偏小。
                    val tailLoading = sourceCurrent && state.loading && tailReady
                    val errorRow = sourceCurrent && state.error != null
                    val emptyRow = sourceCurrent && !state.loading && state.results.isEmpty() && state.error == null && !state.stopped
                    val capRow = sourceCurrent && state.truncated && !state.loading
                    val stoppedRow = sourceCurrent && state.stopped && !state.loading
                    val resultLayout = searchResultLayout(resultGroups, state.collapsedEntries,
                        listOf(tailLoading, errorRow, emptyRow, capRow, stoppedRow).count { it })
                    BoxWithConstraints(Modifier.fillMaxSize()) {
                        val viewportPx = if (constraints.hasBoundedHeight) constraints.maxHeight.toFloat() else 0f
                        val rowPx = with(LocalDensity.current) { SearchResultRowHeight.toPx() }
                        val marks = searchResultMarks(resultLayout, viewportPx, rowPx)
                        LazyColumn(state = state.listState, modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
                            verticalArrangement = Arrangement.spacedBy(11.dp)) {
                            resultGroups.forEach { (entryIndex, matches) ->
                                val collapsed = state.collapsedEntries[entryIndex] == true
                                item(key = "chapter:$entryIndex") {
                                    Row(Modifier.fillMaxWidth()
                                        .animateItem(fadeInSpec = reducedOr(MotionTokens.itemFade, motion),
                                            fadeOutSpec = reducedOr(MotionTokens.itemFade, motion),
                                            placementSpec = reducedOr(MotionTokens.reflow, motion))
                                        .heightIn(min = 44.dp)
                                        .clickable { state.collapsedEntries[entryIndex] = !collapsed }
                                        .semantics { contentDescription = "${matches.first().entryTitle}，${matches.size} 处，${if (collapsed) "展开" else "收起"}" }
                                        .padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                                        Canvas(Modifier.size(12.dp)) {
                                            val a = if (collapsed) Offset(size.width * .35f, size.height * .2f) else Offset(size.width * .2f, size.height * .35f)
                                            val b = if (collapsed) Offset(size.width * .65f, size.height * .5f) else Offset(size.width * .5f, size.height * .65f)
                                            val c = if (collapsed) Offset(size.width * .35f, size.height * .8f) else Offset(size.width * .8f, size.height * .35f)
                                            drawLine(palette.jade, a, b, 1.2.dp.toPx())
                                            drawLine(palette.jade, b, c, 1.2.dp.toPx())
                                        }
                                        Text(matches.first().entryTitle.ifBlank { "第 ${entryIndex + 1} 章" },
                                            modifier = Modifier.weight(1f).padding(start = 8.dp, end = 8.dp),
                                            color = palette.jade, fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
                                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text("${matches.size}", color = palette.jade, fontSize = 10.5.sp)
                                    }
                                }
                                if (!collapsed) items(matches, key = { it.searchIdentity() }) { match ->
                                    SearchResultCard(match, dark, palette, editingUnavailableReason, enabled = !busy,
                                        editable = !state.loading && !state.stopped && !busy && state.error == null,
                                        onNavigate = { focus.clearFocus(); keyboard?.hide(); onNavigate(match) },
                                        onEdit = onEdit?.let { { edit = SearchScreenEdit.Edit(match) } },
                                        onReplace = if (onReplaceKeyword != null || onReplace != null)
                                            ({ edit = SearchScreenEdit.ReplaceKeyword(match) }) else null,
                                        modifier = Modifier.animateItem(
                                            fadeInSpec = reducedOr(MotionTokens.itemFade, motion),
                                            fadeOutSpec = reducedOr(MotionTokens.itemFade, motion),
                                            placementSpec = reducedOr(MotionTokens.reflow, motion)))
                                }
                            }
                            if (tailLoading) item(key = "tail-loading") {
                                ReaderSearchTailLoading(dark, motion, state.submittedQuery)
                            }
                            if (errorRow) item(key = "error") {
                                Column(Modifier.fillMaxWidth().padding(12.dp)) {
                                    Text(state.error.orEmpty(), color = palette.rose, fontSize = 12.sp, lineHeight = 20.sp)
                                    TextButton(onClick = { state.retry() }) { Text("重新查找") }
                                }
                            }
                            if (emptyRow) item(key = "empty") {
                                Text(if (state.submittedQuery.isBlank()) "输入词语，开始查找" else "没有找到匹配内容",
                                    modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 24.dp),
                                    color = palette.muted, fontSize = 12.sp)
                            }
                            if (capRow) item(key = "cap") {
                                Text("仅显示前 ${state.results.size} 处匹配；搜索已截断，全部替换不可用。请缩小搜索条件后重新查找。",
                                    modifier = Modifier.padding(8.dp), color = palette.muted, fontSize = 11.sp, lineHeight = 19.sp)
                            }
                            if (stoppedRow) item(key = "stopped-replace") {
                                Text("搜索未完成，全部替换不可用。继续搜索到完整结果后再替换。",
                                    modifier = Modifier.padding(8.dp), color = palette.muted, fontSize = 11.sp, lineHeight = 19.sp)
                            }
                        }
                        // 叠在结果列表之上、贴右缘：列表右内边距本来就是 16dp，命中项不会钻到
                        // 拇指的 16dp 命中区（tip 032 §1、§6）。
                        AppScrollThumb(state = state.listState, modifier = Modifier.align(Alignment.CenterEnd),
                            marks = marks.map { it.fraction },
                            activeMark = marks.firstOrNull { it.entryIndex == currentEntry }?.fraction,
                            dragLabel = { fraction -> searchResultTitleAt(marks, fraction) })
                    }
                }
            }
            edit?.let { target ->
                SearchEditDialog(target, palette, enabled = sourceCurrent && !state.loading && !state.stopped && !busy && state.error == null,
                    onDismiss = { edit = null }, onConfirm = { replacement ->
                        if (sourceCurrent && !state.loading && !state.stopped && !busy && state.error == null) {
                            when (target) {
                                is SearchScreenEdit.Edit -> onEdit?.invoke(target.match, replacement)
                                is SearchScreenEdit.ReplaceKeyword -> {
                                    val keyword = onReplaceKeyword
                                    if (keyword != null) keyword.invoke(target.match, replacement)
                                    else {
                                        val excerpt = readerKeywordReplacementPlan(target.match, replacement)?.replacementExcerpt
                                        if (excerpt != null) onReplace?.invoke(target.match, excerpt)
                                    }
                                }
                                is SearchScreenEdit.ReplaceAll -> onReplaceAllMatches?.invoke(target.batch, replacement)
                            }
                            edit = null
                        }
                    })
            }
        }
    }
}

private fun ReaderSearchMatch.searchIdentity() = "$entryIndex:$sourceStart:$sourceEnd:" +
    spans.joinToString(";") { "${it.start}-${it.endExclusive}" }

/** 结果卡片是变高条目，滚动比例只能按平均行高估算（tip 032 的 KDoc 已写明这个误差）。 */
private val SearchResultRowHeight = 120.dp

/** 刻度上限：结果最多 500 处命中，全画出来会糊成一片，超过就等间隔抽稀。 */
private const val SearchResultMarkLimit = 48

/** 扁平的结果列表：每个章节一个分组头，展开时再接该章的命中卡片，末尾是状态条。 */
private class SearchResultLayout(val itemCount: Int, val hits: List<SearchResultHit>)

/** 一处命中在扁平列表里的位置，[itemIndex] 用来换算滚动比例。 */
private class SearchResultHit(val itemIndex: Int, val title: String, val entryIndex: Int)

/**
 * 命中项在列表里的滚动比例（0f..1f），与 AppScrollThumb 自己「平均项高 × 条目数」的估算同源：
 * 用「扁平下标 / (条目数 - 一屏条目数)」换算，刻度才会和拇指的滑块落在同一条尺子上。
 */
private class SearchResultMark(val fraction: Float, val title: String, val entryIndex: Int)

private fun searchResultLayout(
    groups: List<Pair<Int, List<ReaderSearchMatch>>>,
    collapsed: Map<Int, Boolean>,
    tailItems: Int,
): SearchResultLayout {
    var itemIndex = 0
    val hits = ArrayList<SearchResultHit>()
    groups.forEach { (entryIndex, matches) ->
        itemIndex++    // 章节分组头自己占一格
        if (collapsed[entryIndex] != true) matches.forEach { match ->
            hits += SearchResultHit(itemIndex, match.entryTitle.ifBlank { "第 ${entryIndex + 1} 章" }, entryIndex)
            itemIndex++
        }
    }
    return SearchResultLayout(itemIndex + tailItems, hits)
}

private fun searchResultMarks(layout: SearchResultLayout, viewportPx: Float, rowPx: Float): List<SearchResultMark> {
    val scrollable = layout.itemCount - if (rowPx > 0f) viewportPx / rowPx else 0f
    if (layout.hits.isEmpty() || layout.itemCount <= 0 || scrollable <= 1f) return emptyList()
    val step = maxOf(1, (layout.hits.size + SearchResultMarkLimit - 1) / SearchResultMarkLimit)
    return layout.hits.filterIndexed { index, _ -> index % step == 0 }
        .map { SearchResultMark((it.itemIndex / scrollable).coerceIn(0f, 1f), it.title, it.entryIndex) }
}

/** 拖动气泡：返回离当前滚动比例最近的那处命中的章节名（tip 032 §7）。 */
private fun searchResultTitleAt(marks: List<SearchResultMark>, fraction: Float): String? =
    marks.minByOrNull { abs(it.fraction - fraction) }?.title

private class SearchScreenPalette(dark: Boolean) {
    val background = Color(if (dark) 0xFF111C2A else 0xFFEAF3EE)
    val card = if (dark) listOf(Color(0xFF263A4E), Color(0xFF203145), Color(0xFF1B2B3D))
        else listOf(Color(0xFFFBFFFD), Color(0xFFF0FBF5), Color(0xFFE7F5ED))
    val jade = Color(if (dark) 0xFF79DFCA else 0xFF087965)
    val ink = Color(if (dark) 0xFFD7E7EB else 0xFF2E4540)
    val muted = Color(if (dark) 0xFF90AAB7 else 0xFF738C81)
    val rose = Color(if (dark) 0xFFFF99AD else 0xFFBC3754)
    val outline = Color(if (dark) 0xFF526A79 else 0xFFA8CBBE)
    val field = Color(if (dark) 0xFF1B2D3E else 0xFFF5FCF7)
}

@Composable
private fun SearchResultCard(
    match: ReaderSearchMatch, dark: Boolean, palette: SearchScreenPalette, editingUnavailableReason: String?,
    enabled: Boolean, editable: Boolean, onNavigate: () -> Unit,
    onEdit: (() -> Unit)?, onReplace: (() -> Unit)?, modifier: Modifier = Modifier,
) {
    val highlighted = remember(match.text, match.spans, palette.rose) {
        buildAnnotatedString {
            append(match.text)
            match.spans.forEach { span ->
                if (span.start >= 0 && span.endExclusive <= match.text.length && span.start < span.endExclusive)
                    addStyle(SpanStyle(color = palette.rose), span.start, span.endExclusive)
            }
        }
    }
    val metadata = remember(match.path, match.entryTitle, palette.jade) {
        val title = match.entryTitle.ifBlank { "第 ${match.entryIndex + 1} 章" }
        val path = match.path.ifBlank { title }.let { if (it.contains(title)) it else "$it / $title" }
        buildAnnotatedString {
            append(path)
            val start = path.lastIndexOf(title)
            addStyle(SpanStyle(color = palette.jade, fontWeight = FontWeight.SemiBold), start, start + title.length)
        }
    }
    Box(modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
        .background(Brush.linearGradient(palette.card))) {
        ReaderSearchEtching(dark, Modifier.align(Alignment.TopEnd).padding(top = 10.dp, end = 12.dp))
        Column {
            Column(Modifier.fillMaxWidth().clickable(interactionSource = rememberPressInteraction(), indication = null,
                enabled = enabled, onClick = onNavigate)
                .padding(start = 18.dp, end = 18.dp, top = 14.dp, bottom = 12.dp)) {
                Text(metadata, modifier = Modifier.padding(end = 30.dp, bottom = 9.dp),
                    color = palette.muted, fontSize = 10.5.sp, lineHeight = 17.sp,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(highlighted, color = palette.ink, fontSize = 12.sp, lineHeight = 21.sp,
                    fontWeight = FontWeight.Normal, maxLines = 4, overflow = TextOverflow.Ellipsis)
            }
            Row(Modifier.fillMaxWidth().background(palette.card.last().copy(alpha = .5f))
                .padding(start = 10.dp, end = 10.dp, bottom = 3.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.End) {
                if (editingUnavailableReason != null) Text(editingUnavailableReason, Modifier.weight(1f).padding(start = 8.dp),
                    color = palette.muted, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                SearchCardAction("编辑", "edit", dark, editable && onEdit != null, onEdit ?: {})
                SearchCardAction("替换", "replace", dark, editable && onReplace != null, onReplace ?: {})
            }
        }
    }
}

@Composable
private fun SearchCardAction(label: String, glyph: String, dark: Boolean, enabled: Boolean, action: () -> Unit) {
    TextButton(onClick = action, enabled = enabled, contentPadding = PaddingValues(horizontal = 7.dp),
        modifier = Modifier.heightIn(min = 44.dp)) {
        Box(Modifier.size(20.dp).then(if (enabled) Modifier else Modifier.semantics { contentDescription = "$label 不可用" })) {
            ReaderSearchGlyph(glyph, dark)
        }
        Spacer(Modifier.width(4.dp))
        Text(label, fontSize = 10.5.sp)
    }
}

@Composable
private fun SearchOptionsMenu(
    expanded: Boolean, onDismiss: () -> Unit, options: ReaderSearchOptions,
    onChange: (ReaderSearchOptions) -> Unit, dark: Boolean, palette: SearchScreenPalette,
) {
    val accentForced = options.matchCase && options.mode in
        setOf(ReaderSearchMode.CONTAINS, ReaderSearchMode.WHOLE_WORD)
    var proximityDraft by remember(options.proximityDistance) { mutableFloatStateOf(options.proximityDistance.toFloat()) }
    DropdownMenu(expanded = expanded, onDismissRequest = onDismiss,
        modifier = Modifier.width(268.dp), shape = RoundedCornerShape(15.dp), containerColor = palette.card[0]) {
        SearchMenuChoice("整本书", "book", options.scope == ReaderSearchScope.BOOK, dark) { onChange(options.copy(scope = ReaderSearchScope.BOOK)) }
        SearchMenuChoice("当前章节", "chapter", options.scope == ReaderSearchScope.CHAPTER, dark) { onChange(options.copy(scope = ReaderSearchScope.CHAPTER)) }
        HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = palette.outline.copy(alpha = .25f))
        listOf(Triple("包含", "contains", ReaderSearchMode.CONTAINS), Triple("整词", "word", ReaderSearchMode.WHOLE_WORD),
            Triple("正则表达式", "regex", ReaderSearchMode.REGEX), Triple("临近词语", "proximity", ReaderSearchMode.PROXIMITY)).forEach { (label, glyph, mode) ->
            SearchMenuChoice(label, glyph, options.mode == mode, dark) { onChange(options.copy(mode = mode)) }
        }
        if (options.mode == ReaderSearchMode.PROXIMITY) {
            Column(Modifier.padding(horizontal = 20.dp)) {
                Text("词间最多 ${proximityDraft.toInt()} 字", color = palette.muted, fontSize = 11.sp)
                Slider(value = proximityDraft, onValueChange = { proximityDraft = it },
                    onValueChangeFinished = { if (options.proximityDistance != proximityDraft.toInt()) onChange(options.copy(proximityDistance = proximityDraft.toInt())) },
                    valueRange = 0f..80f, steps = 79)
                Text("用空格分隔词语，间隔按 Unicode 字符计数", color = palette.muted, fontSize = 10.sp, lineHeight = 16.sp)
            }
        }
        HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = palette.outline.copy(alpha = .25f))
        SearchMenuChoice("区分大小写", "lettercase", options.matchCase, dark) { onChange(options.copy(matchCase = !options.matchCase)) }
        SearchMenuChoice("区分变音符号", "accent", options.matchDiacritics || accentForced, dark, enabled = !accentForced) {
            onChange(options.copy(matchDiacritics = !options.matchDiacritics))
        }
        if (accentForced) Text("包含与整词模式中，区分大小写也会区分变音符号。",
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp),
            color = palette.muted, fontSize = 10.sp, lineHeight = 16.sp)
    }
}

@Composable
private fun SearchMenuChoice(label: String, glyph: String, selected: Boolean, dark: Boolean, enabled: Boolean = true, action: () -> Unit) {
    DropdownMenuItem(text = { Text(label, fontSize = 12.sp) }, leadingIcon = { ReaderSearchGlyph(glyph, dark) },
        trailingIcon = { if (selected) Text("✓", color = MaterialTheme.colorScheme.primary, fontSize = 15.sp) },
        onClick = action, enabled = enabled)
}

private sealed interface SearchScreenEdit {
    data class Edit(val match: ReaderSearchMatch) : SearchScreenEdit
    data class ReplaceKeyword(val match: ReaderSearchMatch) : SearchScreenEdit
    data class ReplaceAll(val batch: ReaderSearchReplaceAllRequest) : SearchScreenEdit
}

@Composable
private fun SearchEditDialog(target: SearchScreenEdit, palette: SearchScreenPalette, enabled: Boolean,
    onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    val keywordTarget = target as? SearchScreenEdit.ReplaceKeyword
    val editTarget = target as? SearchScreenEdit.Edit
    var value by remember(target) { mutableStateOf(editTarget?.match?.text.orEmpty()) }
    val plan = remember(keywordTarget, value) { keywordTarget?.let { readerKeywordReplacementPlan(it.match, value) } }
    val canConfirm = when (target) {
        is SearchScreenEdit.Edit -> value != target.match.text
        is SearchScreenEdit.ReplaceKeyword -> plan != null && plan.replacementExcerpt != target.match.text
        is SearchScreenEdit.ReplaceAll -> target.batch.canReplaceAllMatches
    }
    AlertDialog(onDismissRequest = onDismiss, containerColor = palette.card[0],
        title = { Text(when (target) {
            is SearchScreenEdit.Edit -> "编辑这一段"
            is SearchScreenEdit.ReplaceKeyword -> "替换命中词语"
            is SearchScreenEdit.ReplaceAll -> if (target.batch.request.options.scope == ReaderSearchScope.BOOK) "全书替换" else "本章全部替换"
        }, fontSize = 16.sp) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                when (target) {
                    is SearchScreenEdit.ReplaceKeyword -> {
                        val terms = matchedSearchTerms(target.match)
                        Text("命中词：${terms?.joinToString(" · ") ?: "匹配位置已失效"}",
                            color = palette.jade, fontSize = 12.sp, lineHeight = 19.sp)
                    }
                    is SearchScreenEdit.ReplaceAll -> Text(
                        "将${if (target.batch.request.options.scope == ReaderSearchScope.BOOK) "全书" else "本章"} ${target.batch.replacementCount} 处匹配替换为新内容。查找内容：${target.batch.request.query}",
                        color = palette.muted, fontSize = 11.sp, lineHeight = 18.sp)
                    is SearchScreenEdit.Edit -> Unit
                }
                OutlinedTextField(value, { value = it }, modifier = Modifier.fillMaxWidth().heightIn(
                    min = if (target is SearchScreenEdit.Edit) 110.dp else 58.dp,
                    max = if (target is SearchScreenEdit.Edit) 230.dp else 100.dp),
                    textStyle = TextStyle(fontSize = 14.sp, lineHeight = 23.sp),
                    label = { Text(when (target) {
                        is SearchScreenEdit.Edit -> "这一段的新内容"
                        is SearchScreenEdit.ReplaceKeyword -> "替换为"
                        is SearchScreenEdit.ReplaceAll -> "替换为"
                    }, fontSize = 12.sp) })
                when (target) {
                    is SearchScreenEdit.ReplaceKeyword -> {
                        Text("只替换命中词语；词语之间的原文、标点和空白会保留。", modifier = Modifier.padding(top = 10.dp),
                            color = palette.muted, fontSize = 11.sp)
                        Text("上下文预览", modifier = Modifier.padding(top = 8.dp), color = palette.jade, fontSize = 11.sp)
                        Text(plan?.replacementExcerpt ?: "匹配位置已失效，请重新搜索。", modifier = Modifier.padding(top = 4.dp),
                            color = palette.ink, fontSize = 12.sp, lineHeight = 21.sp, maxLines = 7, overflow = TextOverflow.Ellipsis)
                    }
                    is SearchScreenEdit.ReplaceAll -> Text("只改匹配内容，其余正文保留；应用后可在阅读页保存。",
                        modifier = Modifier.padding(top = 10.dp), color = palette.muted, fontSize = 11.sp)
                    is SearchScreenEdit.Edit -> Unit
                }
            }
        },
        confirmButton = { TextButton(onClick = { onConfirm(value) }, enabled = enabled && canConfirm) { Text(if (target is SearchScreenEdit.Edit) "应用修改" else "应用替换") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } })
}
