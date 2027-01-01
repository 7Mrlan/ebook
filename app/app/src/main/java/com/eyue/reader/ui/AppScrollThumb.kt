package com.eyue.reader.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.filterNotNull
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * 叠层滚动拇指（tip 032 的 Android 版）：贴在内容右缘、画在内容之上，**不占布局宽度**。
 *
 * 用法——放在内容所在的 Box 里，作为最后一个子项，用 [Modifier.align] 贴到右缘：
 *
 * ```kotlin
 * Box(Modifier.fillMaxSize()) {
 *     LazyColumn(state = listState, modifier = Modifier.fillMaxSize()) { ... }
 *     AppScrollThumb(
 *         state = listState,
 *         modifier = Modifier.align(Alignment.CenterEnd),
 *         marks = chapters.map { it.progress },     // 章节刻度，0f..1f
 *         activeMark = currentChapterProgress,      // 当前章节（加粗加长）
 *         dragLabel = { chapterTitleAt(it) },       // 拖动时拇指旁的气泡文字
 *     )
 * }
 * ```
 *
 * 约定：
 * - 滚动本身仍由 `LazyColumn` / `verticalScroll` / `LazyVerticalGrid` 负责，本组件只读位置、
 *   只在拖动拇指时把目标位置写回容器（`scrollToItem` / `scrollTo`），不接管手势、不改滚动规则。
 * - 命中区是右缘 16dp 的竖条：内容若有可点区域贴到最右边，需自行留出 ≥16dp 的右内边距
 *   （tip 032 §1）。命中区始终可拖：静止时拇指淡出，但按下去拖动仍会立刻出现并跟随手指。
 * - 厚度、时长、透明度全部取自 [MotionTokens] 与 `LocalAppMotionEnabled` / `LocalAppEinkMode`：
 *   关闭动效或墨水屏时直接显隐（不淡入淡出），拇指照常可拖（tip 032 §8 reduced motion）。
 * - 拖动气泡画在节点左侧（即节点边界之外），所以父级不要 `clipToBounds`，且本组件要排在内容之后。
 * - 父容器高度必须是有界的（内容本身撑满）：无界高度下 `fillMaxHeight` 会让节点高度为 0，此时不画。
 * - 没有 hover：Android 触摸端无指针悬停，tip 032 §5/§6 的 hover 卡片与命中高亮不实现。
 *
 * 坐标约定：`marks` / `activeMark` / `dragLabel` 的入参与回调一律是 **0f..1f 的滚动比例**
 * （0 = 内容顶部，1 = 内容底部），不是像素、不是 item 下标。`LazyListState` / `LazyGridState`
 * 拿不到真实内容高度，比例由可见项平均尺寸估算，条目高度差异很大时会有几像素误差；
 * `ScrollState` 版本用 `maxValue`，是精确值。
 */
@Composable
internal fun AppScrollThumb(
    state: LazyListState,
    modifier: Modifier = Modifier,
    marks: List<Float> = emptyList(),
    activeMark: Float? = null,
    dragLabel: ((Float) -> String?)? = null,
) {
    AppScrollThumb(
        inProgress = state.isScrollInProgress,
        metrics = { viewport -> lazyScrollThumbMetrics(state, viewport) },
        scrollTo = { fraction, viewport -> lazyScrollThumbTo(state, fraction, viewport) },
        dragLabel = dragLabel,
        modifier = modifier,
        marks = marks,
        activeMark = activeMark,
    )
}

/** [AppScrollThumb] 的 `verticalScroll` 版本，`marks` / `dragLabel` 语义同上。 */
@Composable
internal fun AppScrollThumb(
    state: ScrollState,
    modifier: Modifier = Modifier,
    marks: List<Float> = emptyList(),
    activeMark: Float? = null,
    dragLabel: ((Float) -> String?)? = null,
) {
    AppScrollThumb(
        inProgress = state.isScrollInProgress,
        metrics = { viewport -> scrollThumbMetrics(state, viewport) },
        scrollTo = { fraction, _ -> scrollThumbTo(state, fraction) },
        dragLabel = dragLabel,
        modifier = modifier,
        marks = marks,
        activeMark = activeMark,
    )
}

/** [AppScrollThumb] 的网格版本（书架 3 列 / 1 列），比例按行估算，`marks` / `dragLabel` 语义同上。 */
@Composable
internal fun AppScrollThumb(
    state: LazyGridState,
    modifier: Modifier = Modifier,
    marks: List<Float> = emptyList(),
    activeMark: Float? = null,
    dragLabel: ((Float) -> String?)? = null,
) {
    AppScrollThumb(
        inProgress = state.isScrollInProgress,
        metrics = { viewport -> gridScrollThumbMetrics(state, viewport) },
        scrollTo = { fraction, viewport -> gridScrollThumbTo(state, fraction, viewport) },
        dragLabel = dragLabel,
        modifier = modifier,
        marks = marks,
        activeMark = activeMark,
    )
}

/** 拇指宽 4dp、距右缘 3dp；命中区 16dp；拇指长下限 32dp、上限为轨道 40%（tip 032 §1、§3）。 */
private val AppScrollThumbHitWidth = 16.dp
private val AppScrollThumbWidth = 4.dp
private val AppScrollThumbDragWidth = 8.dp
private val AppScrollThumbEdgeGap = 3.dp
private val AppScrollThumbTrackInset = 3.dp
private val AppScrollThumbMinLength = 32.dp
private const val AppScrollThumbMaxShare = .4f

/** 墨色：常态 40%，按住拖动 60%（tip 032 §1）。 */
private const val AppScrollThumbInkAlpha = .4f
private const val AppScrollThumbDragInkAlpha = .6f

/** 刻度（目录部刻度 / 搜索命中）：常态 22%，当前项 55%（tip 032 §5、§6）。 */
private val AppScrollThumbMarkWidth = 6.dp
private val AppScrollThumbMarkActiveWidth = 9.dp
private val AppScrollThumbMarkHeight = 3.dp
private val AppScrollThumbMarkActiveHeight = 4.dp
private val AppScrollThumbMarkInset = 7.dp
private const val AppScrollThumbMarkAlpha = .22f
private const val AppScrollThumbMarkActiveAlpha = .55f

/** `activeMark` 与 `marks` 里某一项的匹配容差，避免调用方传进来时差一个浮点尾数对不上。 */
private const val AppScrollThumbMarkEpsilon = 1e-3f

/** 拖动气泡：深色药丸，贴在拇指左侧（tip 032 §7）。 */
private val AppScrollThumbBubbleGap = 6.dp
private val AppScrollThumbBubblePadX = 9.dp
private val AppScrollThumbBubblePadY = 5.dp
private val AppScrollThumbBubbleRadius = 8.dp

/** 停止滚动后拇指保留的时间：触摸端没有 hover，停手约 1s 后淡出（tip 032 §2、§8）。 */
private const val AppScrollThumbRestMs = 1_000L

private const val AppScrollThumbBubbleAlpha = .92f

/** 只读的滚动量，供三种滚动容器共用。 */
private class AppScrollThumbMetrics(val fraction: Float, val share: Float)

/** 一次拖动目标：比例 + 当时量到的可视高度（像素）。 */
private class AppScrollThumbTarget(val fraction: Float, val viewportPx: Float)

/** 拇指在轨道里的几何：轨道起点、轨道长度、拇指长度、可移动距离。 */
private class AppScrollThumbGeometry(val trackTop: Float, val track: Float, val length: Float, val travel: Float)

private fun appScrollThumbGeometry(viewportPx: Float, share: Float, insetPx: Float, minLengthPx: Float): AppScrollThumbGeometry {
    val track = (viewportPx - insetPx * 2f).coerceAtLeast(0f)
    // 轨道很短时下限跟着轨道收缩，上限不低于下限，coerceIn 才不会收到空区间。
    val lower = minOf(minLengthPx, track)
    val upper = maxOf(lower, track * AppScrollThumbMaxShare)
    val length = (share.coerceIn(0f, 1f) * track).coerceIn(lower, upper)
    return AppScrollThumbGeometry(insetPx, track, length, (track - length).coerceAtLeast(0f))
}

@Composable
private fun AppScrollThumb(
    inProgress: Boolean,
    metrics: (viewportPx: Float) -> AppScrollThumbMetrics?,
    scrollTo: suspend (fraction: Float, viewportPx: Float) -> Unit,
    dragLabel: ((Float) -> String?)?,
    modifier: Modifier,
    marks: List<Float>,
    activeMark: Float?,
) {
    val motion = LocalAppMotionEnabled.current && !LocalAppEinkMode.current
    val colors = MaterialTheme.colorScheme
    val measurer = rememberTextMeasurer()
    // 手势协程与绘制 lambda 都跨重组存活，读最新的入参要走 rememberUpdatedState。
    val latestMetrics by rememberUpdatedState(metrics)
    val latestScrollTo by rememberUpdatedState(scrollTo)
    val latestDragLabel by rememberUpdatedState(dragLabel)

    var visible by remember { mutableStateOf(false) }
    var dragging by remember { mutableStateOf(false) }
    var dragFraction by remember { mutableStateOf<Float?>(null) }
    var dragText by remember { mutableStateOf<String?>(null) }
    var target by remember { mutableStateOf<AppScrollThumbTarget?>(null) }

    // 拖动位置每帧变一次；只保留最后一次请求，连续拖动不会在协程里排队，也不会被中途取消掉尾帧。
    LaunchedEffect(Unit) {
        snapshotFlow { target }.filterNotNull().collect { latestScrollTo(it.fraction, it.viewportPx) }
    }

    val holding = inProgress || dragging
    LaunchedEffect(holding) {
        if (holding) visible = true else {
            delay(AppScrollThumbRestMs)
            visible = false
        }
    }

    val barAlpha by animateFloatAsState(if (visible) 1f else 0f,
        reducedOr(tween<Float>(MotionTokens.FilterFadeMs, easing = MotionTokens.EaseOutExpo), motion),
        label = "scroll-thumb-alpha")
    val inkAlpha by animateFloatAsState(if (dragging) AppScrollThumbDragInkAlpha else AppScrollThumbInkAlpha,
        reducedOr(tween<Float>(MotionTokens.ReducedMotionFadeMs), motion), label = "scroll-thumb-ink")
    val grow by animateFloatAsState(if (dragging) 1f else 0f,
        reducedOr(tween<Float>(MotionTokens.ReducedMotionFadeMs), motion), label = "scroll-thumb-grow")
    val bubbleAlpha by animateFloatAsState(if (dragging) 1f else 0f,
        reducedOr(tween<Float>(MotionTokens.ReducedMotionFadeMs), motion), label = "scroll-thumb-bubble")

    val ink = colors.onSurface
    val pill = colors.inverseSurface
    val onPill = colors.inverseOnSurface
    val bubbleStyle = remember(onPill) {
        TextStyle(color = onPill, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
    }

    Canvas(
        modifier
            .width(AppScrollThumbHitWidth)
            .fillMaxHeight()
            .pointerInput(Unit) {
                detectVerticalDragGestures(
                    onDragStart = { dragging = true },
                    onDragEnd = { dragging = false; dragFraction = null },
                    onDragCancel = { dragging = false; dragFraction = null },
                    onVerticalDrag = { change, _ ->
                        change.consume()
                        val viewport = size.height.toFloat()
                        val current = latestMetrics(viewport) ?: return@detectVerticalDragGestures
                        val geometry = appScrollThumbGeometry(viewport, current.share,
                            AppScrollThumbTrackInset.toPx(), AppScrollThumbMinLength.toPx())
                        // 拇指中心跟手指：按指针位置反算比例，不用累积增量，来回拖不会漂。
                        val fraction = if (geometry.travel <= 0f) current.fraction else
                            ((change.position.y - geometry.trackTop - geometry.length / 2f) / geometry.travel)
                                .coerceIn(0f, 1f)
                        dragFraction = fraction
                        dragText = latestDragLabel?.invoke(fraction)
                        target = AppScrollThumbTarget(fraction, viewport)
                    })
            }
    ) {
        val viewport = size.height
        if (viewport <= 0f || size.width <= 0f) return@Canvas
        // 内容一屏装得下就没有可滚动的余地，整条不画（含刻度与气泡）。
        val current = latestMetrics(viewport) ?: return@Canvas
        val geometry = appScrollThumbGeometry(viewport, current.share,
            AppScrollThumbTrackInset.toPx(), AppScrollThumbMinLength.toPx())
        val fraction = dragFraction ?: current.fraction
        val bar = barAlpha
        if (bar > 0f) {
            drawAppScrollThumbMarks(marks, activeMark, geometry, ink, bar)
            val width = (AppScrollThumbWidth + (AppScrollThumbDragWidth - AppScrollThumbWidth) * grow).toPx()
            val right = size.width - AppScrollThumbEdgeGap.toPx()
            drawRoundRect(
                color = ink.copy(alpha = (bar * inkAlpha).coerceIn(0f, 1f)),
                topLeft = Offset(right - width, geometry.trackTop + geometry.travel * fraction),
                size = Size(width, geometry.length),
                cornerRadius = CornerRadius(width / 2f, width / 2f))
        }
        val label = dragText
        val bubble = bubbleAlpha
        if (bubble > 0f && label != null) {
            val layout = measurer.measure(AnnotatedString(label), bubbleStyle)
            val padX = AppScrollThumbBubblePadX.toPx()
            val padY = AppScrollThumbBubblePadY.toPx()
            val width = layout.size.width + padX * 2f
            val height = layout.size.height + padY * 2f
            val center = geometry.trackTop + geometry.travel * fraction + geometry.length / 2f
            val top = (center - height / 2f).coerceIn(0f, (viewport - height).coerceAtLeast(0f))
            // 气泡右边贴拇指左侧让 6dp：这一块落在节点边界之外，父级不裁剪才看得见。
            val right = size.width - AppScrollThumbEdgeGap.toPx() - AppScrollThumbBubbleGap.toPx()
            val left = right - width
            drawRoundRect(pill.copy(alpha = bubble * AppScrollThumbBubbleAlpha), Offset(left, top), Size(width, height),
                CornerRadius(AppScrollThumbBubbleRadius.toPx(), AppScrollThumbBubbleRadius.toPx()))
            drawText(layout, color = onPill.copy(alpha = bubble),
                topLeft = Offset(left + padX, top + padY))
        }
    }
}

/** 刻度：横着的小药丸，右缘距容器 7dp，常态与当前项只差宽高和墨色浓度。 */
private fun DrawScope.drawAppScrollThumbMarks(marks: List<Float>, activeMark: Float?, geometry: AppScrollThumbGeometry,
                                              ink: Color, barAlpha: Float) {
    if (marks.isEmpty()) return
    val right = (size.width - AppScrollThumbMarkInset.toPx()).coerceAtLeast(0f)
    marks.forEach { mark ->
        if (!mark.isFinite()) return@forEach
        val active = activeMark?.let { abs(mark - it) <= AppScrollThumbMarkEpsilon } == true
        val width = (if (active) AppScrollThumbMarkActiveWidth else AppScrollThumbMarkWidth).toPx()
        val height = (if (active) AppScrollThumbMarkActiveHeight else AppScrollThumbMarkHeight).toPx()
        val alpha = ((if (active) AppScrollThumbMarkActiveAlpha else AppScrollThumbMarkAlpha) * barAlpha).coerceIn(0f, 1f)
        val left = (right - width).coerceAtLeast(0f)
        if (right - left <= 0f) return@forEach
        val center = geometry.trackTop + geometry.track * mark.coerceIn(0f, 1f)
        drawRoundRect(ink.copy(alpha = alpha), Offset(left, center - height / 2f), Size(right - left, height),
            CornerRadius(height / 2f, height / 2f))
    }
}

/** `LazyListState` 的比例按可见项平均尺寸估算：懒列表拿不到未测量项的高度。 */
private fun lazyScrollThumbMetrics(state: LazyListState, viewportPx: Float): AppScrollThumbMetrics? {
    val info = state.layoutInfo
    val items = info.visibleItemsInfo
    if (viewportPx <= 0f || info.totalItemsCount <= 0 || items.isEmpty()) return null
    val average = items.sumOf { it.size.toLong() }.toFloat() / items.size
    if (average <= 0f) return null
    val total = average * info.totalItemsCount
    val scrollable = total - viewportPx
    if (scrollable <= 1f) return null
    val scrolled = state.firstVisibleItemIndex * average + state.firstVisibleItemScrollOffset
    return AppScrollThumbMetrics((scrolled / scrollable).coerceIn(0f, 1f), (viewportPx / total).coerceIn(0f, 1f))
}

private suspend fun lazyScrollThumbTo(state: LazyListState, fraction: Float, viewportPx: Float) {
    val info = state.layoutInfo
    val items = info.visibleItemsInfo
    val count = info.totalItemsCount
    if (viewportPx <= 0f || count <= 0 || items.isEmpty()) return
    val average = items.sumOf { it.size.toLong() }.toFloat() / items.size
    if (average <= 0f) return
    val visible = (viewportPx / average).coerceAtLeast(1f)
    val maxScrolled = (count - visible).coerceAtLeast(0f)
    if (maxScrolled <= 0f) return
    val target = fraction.coerceIn(0f, 1f) * maxScrolled
    val index = target.toInt().coerceIn(0, count - 1)
    state.scrollToItem(index, ((target - index) * average).roundToInt().coerceAtLeast(0))
}

/** 网格按「行」估算：可见项里出现过的最大列号决定列数，行数由总条目数推出来。 */
private fun gridScrollThumbMetrics(state: LazyGridState, viewportPx: Float): AppScrollThumbMetrics? {
    val info = state.layoutInfo
    val items = info.visibleItemsInfo
    if (viewportPx <= 0f || info.totalItemsCount <= 0 || items.isEmpty()) return null
    val average = items.sumOf { it.size.height.toLong() }.toFloat() / items.size
    if (average <= 0f) return null
    val lanes = (items.maxOf { it.column } + 1).coerceAtLeast(1)
    val rows = ((info.totalItemsCount + lanes - 1) / lanes).coerceAtLeast(1)
    val total = rows * average
    val scrollable = total - viewportPx
    if (scrollable <= 1f) return null
    val scrolled = (state.firstVisibleItemIndex / lanes) * average + state.firstVisibleItemScrollOffset
    return AppScrollThumbMetrics((scrolled / scrollable).coerceIn(0f, 1f), (viewportPx / total).coerceIn(0f, 1f))
}

private suspend fun gridScrollThumbTo(state: LazyGridState, fraction: Float, viewportPx: Float) {
    val info = state.layoutInfo
    val items = info.visibleItemsInfo
    val count = info.totalItemsCount
    if (viewportPx <= 0f || count <= 0 || items.isEmpty()) return
    val average = items.sumOf { it.size.height.toLong() }.toFloat() / items.size
    if (average <= 0f) return
    val lanes = (items.maxOf { it.column } + 1).coerceAtLeast(1)
    val rows = ((count + lanes - 1) / lanes).coerceAtLeast(1)
    val visible = (viewportPx / average).coerceAtLeast(1f)
    val maxScrolledRows = (rows - visible).coerceAtLeast(0f)
    if (maxScrolledRows <= 0f) return
    val target = fraction.coerceIn(0f, 1f) * maxScrolledRows
    val row = target.toInt()
    val index = (row * lanes).coerceIn(0, count - 1)
    state.scrollToItem(index, ((target - row) * average).roundToInt().coerceAtLeast(0))
}

/** `ScrollState` 用 `maxValue`，比例是精确值，不需要估算。 */
private fun scrollThumbMetrics(state: ScrollState, viewportPx: Float): AppScrollThumbMetrics? {
    val range = state.maxValue.toFloat()
    if (viewportPx <= 0f || range <= 0f) return null
    return AppScrollThumbMetrics((state.value / range).coerceIn(0f, 1f),
        (viewportPx / (range + viewportPx)).coerceIn(0f, 1f))
}

private suspend fun scrollThumbTo(state: ScrollState, fraction: Float) {
    if (state.maxValue <= 0) return
    state.scrollTo((state.maxValue * fraction.coerceIn(0f, 1f)).roundToInt().coerceIn(0, state.maxValue))
}
