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
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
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
import kotlin.math.exp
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
 *   按下时记下抓取偏移，拇指保持手指在它身上的相对位置，起手不会跳到手指正下方。
 * - 厚度、时长、透明度全部取自 [MotionTokens] 与 `LocalAppMotionEnabled` / `LocalAppEinkMode`：
 *   关闭动效或墨水屏时直接显隐（不淡入淡出），拇指照常可拖（tip 032 §8 reduced motion）。
 * - 拖动气泡画在节点左侧、刻度也画在节点左侧（都比节点 16dp 的边界更靠左），所以父级不要
 *   `clipToBounds`，且本组件要排在内容之后。
 * - 父容器高度必须是有界的（内容本身撑满）：无界高度下 `fillMaxHeight` 会让节点高度为 0，此时不画。
 * - 没有 hover：Android 触摸端无指针悬停，tip 032 §5/§6 的 hover 卡片与命中高亮不实现。
 *
 * 坐标约定：`marks` / `activeMark` / `dragLabel` 的入参与回调一律是 **0f..1f 的滚动比例**
 * （0 = 内容顶部，1 = 内容底部），不是像素、不是 item 下标。`LazyListState` / `LazyGridState`
 * 拿不到真实内容高度，比例由可见项平均尺寸估算；这个平均值**只在首次测量或总条目数变化时**
 * 更新（见 [AppScrollThumbEstimate]），否则条目高度不一的列表每滚一屏拇指就抖一次。
 * `ScrollState` 版本用 `maxValue`，是精确值。
 *
 * `marks` 每帧最多画 [AppScrollThumbMaxMarks] 个（组件内部等间隔抽稀），`activeMark` 只高亮离它
 * 最近的那一个刻度；调用方给多少刻度都可以。
 */
@Composable
internal fun AppScrollThumb(
    state: LazyListState,
    modifier: Modifier = Modifier,
    marks: List<Float> = emptyList(),
    activeMark: Float? = null,
    dragLabel: ((Float) -> String?)? = null,
) {
    // 平均项高的冻结估计跟着 state 走：换书 / 换列表（新的 state）才重新测。
    val estimate = remember(state) { AppScrollThumbEstimate() }
    AppScrollThumb(
        inProgress = state.isScrollInProgress,
        metrics = { viewport -> lazyScrollThumbMetrics(state, viewport, estimate) },
        scrollTo = { fraction, viewport -> lazyScrollThumbTo(state, fraction, viewport, estimate) },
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
    val estimate = remember(state) { AppScrollThumbEstimate() }
    AppScrollThumb(
        inProgress = state.isScrollInProgress,
        metrics = { viewport -> gridScrollThumbMetrics(state, viewport, estimate) },
        scrollTo = { fraction, viewport -> gridScrollThumbTo(state, fraction, viewport, estimate) },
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

/**
 * 刻度的右缘距容器 14dp，让到拇指**外侧**同一车道：拇指常态占 3dp..7dp，按住拖动占 3dp..11dp，
 * 刻度从 14dp 起往左铺（常态 14dp..20dp、当前项 14dp..23dp），拖动加宽也压不到刻度上。
 *
 * 刻度因此比节点 16dp 的边界更靠左，是画在节点之外的——与拖动气泡同一个前提：父级不裁剪。
 */
private val AppScrollThumbMarkInset = 14.dp
private const val AppScrollThumbMarkAlpha = .22f
private const val AppScrollThumbMarkActiveAlpha = .55f

/** 一帧最多画几个刻度：3000 章的目录全画会叠成实心墨带，还要每帧做 3000 次 `Color.copy`。 */
private const val AppScrollThumbMaxMarks = 56

/** `activeMark` 与某个刻度的匹配容差：调用方算出来的比例可能差一个浮点尾数。 */
private const val AppScrollThumbMarkEpsilon = 1e-3f

/** 拖动气泡：深色药丸，贴在拇指左侧（tip 032 §7）。 */
private val AppScrollThumbBubbleGap = 6.dp
private val AppScrollThumbBubblePadX = 9.dp
private val AppScrollThumbBubblePadY = 5.dp
private val AppScrollThumbBubbleRadius = 8.dp

/** 停止滚动后拇指保留的时间：触摸端没有 hover，停手 800ms 后淡出（tip 032 §2、§8）。 */
private const val AppScrollThumbRestMs = 800L

/**
 * 显隐的淡入淡出时长（tip 032 §2）。
 *
 * 这里写正常动效的值，减弱动效 / 墨水屏由 [reducedOr] 退化成 `snap()`；不要拿
 * `MotionTokens.ReducedMotionFadeMs` 当正常时长用——那个值是「系统开了减弱动效时唯一保留的
 * 短淡入」，不是常态时长。
 */
private const val AppScrollThumbFadeMs = 200

/** 按下 / 松开时墨色、加宽、气泡的微过渡：比显隐更快，免得跟手有迟滞。 */
private const val AppScrollThumbPressMs = 120

private const val AppScrollThumbBubbleAlpha = .92f

/** 拇指长度缓动的一阶惯性速率（1/s）：约 70ms 收敛到 1/e。 */
private const val AppScrollThumbEaseRate = 14f
private const val NanosPerSecond = 1_000_000_000f

/** 只读的滚动量，供三种滚动容器共用。 */
private class AppScrollThumbMetrics(val fraction: Float, val share: Float)

/**
 * 一次拖动目标：比例 + 当时量到的可视高度（像素）+ 自增序号。
 *
 * 序号是为了绕开 `snapshotFlow` 的 `equals` 去重：拖到某个位置、中途被别的方式改走、
 * 再拖回同一个位置时，前两个字段与上次完全相同，没有序号那次 emit 会被丢掉、拇指失灵。
 */
private data class AppScrollThumbTarget(val fraction: Float, val viewportPx: Float, val sequence: Long)

/** 拇指在轨道里的几何：轨道起点、轨道长度、拇指长度、可移动距离。 */
internal class AppScrollThumbGeometry(val trackTop: Float, val track: Float, val length: Float, val travel: Float)

/**
 * 平均项高的冻结估计。
 *
 * 懒列表拿不到未测量项的高度，总长只能用可见项的平均尺寸估；条目高度不一时（搜索卡片、
 * 目录混合行、阅读页插图），每滚一屏可见项就换一批，平均值跟着变，`total` / `share` /
 * `fraction` 一起飘，拇指的长度和位置每帧都在抖。所以平均值只在**首次测量**或
 * **总条目数变化**时更新一次，之后冻结；拖动换算用的也是同一个冻结值，两边才不会互相错位。
 *
 * 只在绘制与手势回调里读写，不是快照状态：更新它不需要重组，读它的地方本来就在重绘。
 */
internal class AppScrollThumbEstimate {
    private var frozenCount = -1
    private var frozenAverage = 0f

    /** @param measure 只在需要重新测量时才求值。 */
    fun average(count: Int, measure: () -> Float): Float {
        if (frozenAverage > 0f && count == frozenCount) return frozenAverage
        val measured = measure()
        if (measured > 0f) {
            frozenAverage = measured
            frozenCount = count
        }
        return frozenAverage
    }
}

/**
 * 拇指长度的缓动（tip 032 §1：长度变化走缓动，不跳）。
 *
 * 目标长度只在条目数 / 视口尺寸变化时变（平均项高已经冻结），不用每帧追新值；按帧时间差做
 * 一阶惯性收敛 `len += (target - len) * (1 - e^(-14·dt))`，收敛到半像素就吸附到位。
 * 首帧与关闭动效时直接跳到目标值。
 */
internal class AppScrollThumbEase {
    var length = 0f
        private set

    /** 关闭动效 / 墨水屏：长度直接到位。 */
    var snap = false

    private var lastNanos = 0L

    fun approach(target: Float, nanos: Long): Float {
        if (snap || length <= 0f) {
            length = target
            lastNanos = nanos
            return length
        }
        val dt = (nanos - lastNanos) / NanosPerSecond
        // 同一帧里的重复绘制（拖动与重排落在同一帧）：不动，等下一帧的 dt。
        if (dt <= 0f) return length
        lastNanos = nanos
        length += (target - length) * (1f - exp(-AppScrollThumbEaseRate * dt))
        if (abs(target - length) < .5f) length = target
        return length
    }
}

/** 抽稀后要画的刻度，以及其中哪一个是当前项（-1 = 没有）。 */
internal class AppScrollThumbMarks(val values: List<Float>, val activeIndex: Int)

internal fun appScrollThumbGeometry(viewportPx: Float, share: Float, insetPx: Float, minLengthPx: Float,
                                   ease: AppScrollThumbEase, nanos: Long): AppScrollThumbGeometry {
    val track = (viewportPx - insetPx * 2f).coerceAtLeast(0f)
    // 轨道很短时下限跟着轨道收缩，上限不低于下限，coerceIn 才不会收到空区间。
    val lower = minOf(minLengthPx, track)
    val upper = maxOf(lower, track * AppScrollThumbMaxShare)
    val target = (share.coerceIn(0f, 1f) * track).coerceIn(lower, upper)
    val length = ease.approach(target, nanos)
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

    // 拇指长度的缓动与帧时钟：都只在绘制阶段读写，写时钟只触发重绘、不触发重组。
    val ease = remember { AppScrollThumbEase() }
    SideEffect { ease.snap = !motion }
    var clock by remember { mutableLongStateOf(0L) }

    // 刻度抽稀与当前项匹配按入参记忆：3000 章的目录不会每帧重算、每帧画 3000 个药丸。
    val sampledMarks = remember(marks, activeMark) { appScrollThumbMarks(marks, activeMark) }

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
    // 长度缓动要按帧推进：只在拇指可见且开着动效时排帧，藏起来后画面彻底静止。
    LaunchedEffect(visible, motion) {
        if (!visible || !motion) return@LaunchedEffect
        while (true) withFrameNanos { clock = it }
    }

    val barAlpha by animateFloatAsState(if (visible) 1f else 0f,
        reducedOr(tween<Float>(AppScrollThumbFadeMs, easing = MotionTokens.EaseOutExpo), motion),
        label = "scroll-thumb-alpha")
    val inkAlpha by animateFloatAsState(if (dragging) AppScrollThumbDragInkAlpha else AppScrollThumbInkAlpha,
        reducedOr(tween<Float>(AppScrollThumbPressMs), motion), label = "scroll-thumb-ink")
    val grow by animateFloatAsState(if (dragging) 1f else 0f,
        reducedOr(tween<Float>(AppScrollThumbPressMs), motion), label = "scroll-thumb-grow")
    val bubbleAlpha by animateFloatAsState(if (dragging) 1f else 0f,
        reducedOr(tween<Float>(AppScrollThumbPressMs), motion), label = "scroll-thumb-bubble")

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
                // 拖动序号：同一位置再拖一次也要能 emit（snapshotFlow 按 equals 去重）。
                var sequence = 0L
                // 抓取偏移：按下点相对拇指中心的距离。右缘 16dp 命中区任意处都能起手，
                // 保持这个偏移，拇指才不会在起手瞬间跳到手指正下方（长书里就是一下跳到书头/书尾）。
                var grabDelta = 0f
                detectVerticalDragGestures(
                    onDragStart = { pointer ->
                        dragging = true
                        val viewport = size.height.toFloat()
                        val current = latestMetrics(viewport)
                        grabDelta = 0f
                        if (current != null) {
                            val geometry = appScrollThumbGeometry(viewport, current.share,
                                AppScrollThumbTrackInset.toPx(), AppScrollThumbMinLength.toPx(), ease, clock)
                            grabDelta = if (geometry.travel <= 0f) 0f else
                                pointer.y - (geometry.trackTop + geometry.travel * current.fraction +
                                    geometry.length / 2f)
                            // 起手位置就画在当前位置，等第一次移动再按抓取偏移反算。
                            dragFraction = current.fraction
                        }
                    },
                    onDragEnd = { dragging = false; dragFraction = null },
                    onDragCancel = { dragging = false; dragFraction = null },
                    onVerticalDrag = { change, _ ->
                        change.consume()
                        val viewport = size.height.toFloat()
                        val current = latestMetrics(viewport) ?: return@detectVerticalDragGestures
                        val geometry = appScrollThumbGeometry(viewport, current.share,
                            AppScrollThumbTrackInset.toPx(), AppScrollThumbMinLength.toPx(), ease, clock)
                        // 拇指中心跟手指：扣掉抓取偏移后按指针位置反算比例，不用累积增量，来回拖不会漂。
                        val fraction = if (geometry.travel <= 0f) current.fraction else
                            ((change.position.y - grabDelta - geometry.trackTop - geometry.length / 2f) /
                                geometry.travel).coerceIn(0f, 1f)
                        dragFraction = fraction
                        dragText = latestDragLabel?.invoke(fraction)
                        target = AppScrollThumbTarget(fraction, viewport, ++sequence)
                    })
            }
    ) {
        val viewport = size.height
        if (viewport <= 0f || size.width <= 0f) return@Canvas
        // 内容一屏装得下就没有可滚动的余地，整条不画（含刻度与气泡）。
        val current = latestMetrics(viewport) ?: return@Canvas
        // 读帧时钟：长度缓动按帧时间差推进；这个读取只在绘制阶段登记失效，不会引起重组。
        val geometry = appScrollThumbGeometry(viewport, current.share,
            AppScrollThumbTrackInset.toPx(), AppScrollThumbMinLength.toPx(), ease, clock)
        val fraction = dragFraction ?: current.fraction
        val bar = barAlpha
        if (bar > 0f) {
            sampledMarks?.let { drawAppScrollThumbMarks(it, geometry, ink, bar) }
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

/** 刻度：横着的小药丸，右缘距容器 14dp（拇指外侧车道），常态与当前项只差宽高和墨色浓度。 */
private fun DrawScope.drawAppScrollThumbMarks(marks: AppScrollThumbMarks, geometry: AppScrollThumbGeometry,
                                              ink: Color, barAlpha: Float) {
    if (marks.values.isEmpty()) return
    val right = size.width - AppScrollThumbMarkInset.toPx()
    marks.values.forEachIndexed { index, mark ->
        val active = index == marks.activeIndex
        val width = (if (active) AppScrollThumbMarkActiveWidth else AppScrollThumbMarkWidth).toPx()
        if (width <= 0f) return@forEachIndexed
        val height = (if (active) AppScrollThumbMarkActiveHeight else AppScrollThumbMarkHeight).toPx()
        val alpha = ((if (active) AppScrollThumbMarkActiveAlpha else AppScrollThumbMarkAlpha) * barAlpha)
            .coerceIn(0f, 1f)
        val center = geometry.trackTop + geometry.track * mark.coerceIn(0f, 1f)
        drawRoundRect(ink.copy(alpha = alpha), Offset(right - width, center - height / 2f), Size(width, height),
            CornerRadius(height / 2f, height / 2f))
    }
}

/**
 * 刻度抽稀 + 当前项匹配。
 *
 * 均匀等间隔取样到 ≤ [AppScrollThumbMaxMarks] 个（首尾都保留），并保证当前项一定留在里面；
 * 当前项只认「离 [activeMark] 最近、且在 [AppScrollThumbMarkEpsilon] 容差内」的那一个刻度——
 * 老写法 `abs(mark - active) <= eps` 在长书里会让相邻的若干刻度同时高亮。
 */
internal fun appScrollThumbMarks(marks: List<Float>, activeMark: Float?): AppScrollThumbMarks? {
    if (marks.isEmpty()) return null
    val valid = if (marks.all { it.isFinite() }) marks else marks.filter { it.isFinite() }
    if (valid.isEmpty()) return null
    var active = -1
    if (activeMark != null && activeMark.isFinite()) {
        var nearest = Float.MAX_VALUE
        valid.forEachIndexed { index, mark ->
            val distance = abs(mark - activeMark)
            if (distance <= AppScrollThumbMarkEpsilon && distance < nearest) {
                nearest = distance
                active = index
            }
        }
    }
    if (valid.size <= AppScrollThumbMaxMarks) return AppScrollThumbMarks(valid, active)
    val step = valid.lastIndex.toFloat() / (AppScrollThumbMaxMarks - 1)
    val picked = sortedSetOf<Int>()
    for (slot in 0 until AppScrollThumbMaxMarks) {
        picked += if (slot == AppScrollThumbMaxMarks - 1) valid.lastIndex else (slot * step).roundToInt()
    }
    if (active >= 0) picked += active
    val indices = picked.toList()
    return AppScrollThumbMarks(indices.map { valid[it] }, indices.indexOf(active))
}

/**
 * `LazyListState` 的比例按可见项平均尺寸估算：懒列表拿不到未测量项的高度。
 *
 * contentPadding 也是滚动内容：`after` 直接算进内容总长，`before` 在列表顶部——位置从
 * 「第一个条目的顶边」量起（这样滚动比例 0 才是真正的顶部），所以可滚动余量也把 `before`
 * 扣掉，底部时 `scrolled` 正好等于 `scrollable`，比例落在 1。
 */
private fun lazyScrollThumbMetrics(state: LazyListState, viewportPx: Float,
                                   estimate: AppScrollThumbEstimate): AppScrollThumbMetrics? {
    val info = state.layoutInfo
    val items = info.visibleItemsInfo
    if (viewportPx <= 0f || info.totalItemsCount <= 0 || items.isEmpty()) return null
    val average = estimate.average(info.totalItemsCount) {
        items.sumOf { it.size.toLong() }.toFloat() / items.size
    }
    if (average <= 0f) return null
    val before = info.beforeContentPadding.toFloat()
    val after = info.afterContentPadding.toFloat()
    val total = average * info.totalItemsCount + before + after
    // 能不能滚看真实的内容总长（含两端的 contentPadding）。
    if (total - viewportPx <= 1f) return null
    // 比例的分母同样不含 before（位置从第一个条目顶边量起）；极端情况（padding 比可滚余量还大）按 0 算。
    val scrollable = (total - viewportPx - before).coerceAtLeast(1f)
    val scrolled = state.firstVisibleItemIndex * average + state.firstVisibleItemScrollOffset
    return AppScrollThumbMetrics((scrolled / scrollable).coerceIn(0f, 1f), (viewportPx / total).coerceIn(0f, 1f))
}

private suspend fun lazyScrollThumbTo(state: LazyListState, fraction: Float, viewportPx: Float,
                                      estimate: AppScrollThumbEstimate) {
    val info = state.layoutInfo
    val items = info.visibleItemsInfo
    val count = info.totalItemsCount
    if (viewportPx <= 0f || count <= 0 || items.isEmpty()) return
    // 用同一个冻结的 average 换算，拖到的位置与画出来的拇指才对得上。
    val average = estimate.average(count) { items.sumOf { it.size.toLong() }.toFloat() / items.size }
    if (average <= 0f) return
    // 换算与 [lazyScrollThumbMetrics] 同源：条目单位下，尾部 contentPadding 也是可滚动余量。
    val visible = (viewportPx / average).coerceAtLeast(1f)
    val maxScrolled = (count - visible + info.afterContentPadding / average).coerceAtLeast(0f)
    if (maxScrolled <= 0f) return
    val target = fraction.coerceIn(0f, 1f) * maxScrolled
    val index = target.toInt().coerceIn(0, count - 1)
    state.scrollToItem(index, ((target - index) * average).roundToInt().coerceAtLeast(0))
}

/** 网格按「行」估算：可见项里出现过的最大列号决定列数，行数由总条目数推出来。 */
private fun gridScrollThumbMetrics(state: LazyGridState, viewportPx: Float,
                                   estimate: AppScrollThumbEstimate): AppScrollThumbMetrics? {
    val info = state.layoutInfo
    val items = info.visibleItemsInfo
    if (viewportPx <= 0f || info.totalItemsCount <= 0 || items.isEmpty()) return null
    val average = estimate.average(info.totalItemsCount) {
        items.sumOf { it.size.height.toLong() }.toFloat() / items.size
    }
    if (average <= 0f) return null
    val lanes = (items.maxOf { it.column } + 1).coerceAtLeast(1)
    val rows = ((info.totalItemsCount + lanes - 1) / lanes).coerceAtLeast(1)
    val before = info.beforeContentPadding.toFloat()
    val after = info.afterContentPadding.toFloat()
    val total = rows * average + before + after
    // 同 [lazyScrollThumbMetrics]：能不能滚看含两端 padding 的真实总长，比例把 before 两头扣掉。
    if (total - viewportPx <= 1f) return null
    val scrollable = (total - viewportPx - before).coerceAtLeast(1f)
    val scrolled = (state.firstVisibleItemIndex / lanes) * average + state.firstVisibleItemScrollOffset
    return AppScrollThumbMetrics((scrolled / scrollable).coerceIn(0f, 1f), (viewportPx / total).coerceIn(0f, 1f))
}

private suspend fun gridScrollThumbTo(state: LazyGridState, fraction: Float, viewportPx: Float,
                                      estimate: AppScrollThumbEstimate) {
    val info = state.layoutInfo
    val items = info.visibleItemsInfo
    val count = info.totalItemsCount
    if (viewportPx <= 0f || count <= 0 || items.isEmpty()) return
    val average = estimate.average(count) { items.sumOf { it.size.height.toLong() }.toFloat() / items.size }
    if (average <= 0f) return
    val lanes = (items.maxOf { it.column } + 1).coerceAtLeast(1)
    val rows = ((count + lanes - 1) / lanes).coerceAtLeast(1)
    val visible = (viewportPx / average).coerceAtLeast(1f)
    val maxScrolledRows = (rows - visible + info.afterContentPadding / average).coerceAtLeast(0f)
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
