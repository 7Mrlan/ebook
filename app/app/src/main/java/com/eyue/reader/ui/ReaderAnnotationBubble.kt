package com.eyue.reader.ui

import android.graphics.Rect as AndroidRect
import androidx.compose.foundation.Canvas
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.BorderStroke
import androidx.compose.ui.graphics.Color
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import kotlin.math.roundToInt

internal data class ReaderBubblePlacement(val offset: IntOffset, val above: Boolean, val tailX: Float)

/** All rectangles use window pixels; visibleBounds already excludes system bars and the keyboard. */
internal fun readerAnnotationBubblePlacement(anchor: Rect, visibleBounds: IntRect, popupSize: IntSize,
    margin: Int = 8, tail: Int = 10): ReaderBubblePlacement {
    val left = visibleBounds.left + margin
    val right = (visibleBounds.right - margin - popupSize.width).coerceAtLeast(left)
    val top = visibleBounds.top + margin
    val bottom = (visibleBounds.bottom - margin - popupSize.height).coerceAtLeast(top)
    val above = anchor.top - popupSize.height >= top
    val x = (anchor.center.x - popupSize.width / 2f).roundToInt().coerceIn(left, right)
    val y = (if (above) anchor.top - popupSize.height else anchor.bottom).roundToInt().coerceIn(top, bottom)
    val tailMargin = (tail * 2).coerceAtMost(popupSize.width / 2).toFloat()
    return ReaderBubblePlacement(IntOffset(x, y), above,
        (anchor.center.x - x).coerceIn(tailMargin, (popupSize.width - tailMargin).coerceAtLeast(tailMargin)))
}

/**
 * Selection-sheet flavour of [ReaderAnnotationPopup]: dark capsule with a tail pointing at the text.
 *
 * 这个 popup 自己不跑进场动画。唯一的调用方 ReaderSelectionSheet 已经忽略传下去的 enter 值，
 * 改由它自己按 [MotionTokens.selectionIn] / [MotionTokens.selectionItem] 驱动整块胶囊与内部
 * 按钮的级联——这里原先那条 `spring(0.62f, 900f)` 既与 selectionIn 重复，又没人读它的结果，
 * 纯属每个选区都白跑一遍。
 *
 * [motion] 与 [content] 的 enter 形参因此暂时没有实际用途，保留只是为了不动
 * ReaderSelectionSheet 里的调用点（本次改动不允许碰那个文件）；跟进时可以一并删掉，
 * content 变成 `@Composable () -> Unit`。
 */
@Composable
internal fun ReaderSelectionPopup(anchor: Rect, @Suppress("UNUSED_PARAMETER") motion: Boolean, onDismiss: () -> Unit,
    dismissOnClickOutside: Boolean, content: @Composable (enter: Float) -> Unit) {
    val density = LocalDensity.current
    val view = LocalView.current
    val window = LocalWindowInfo.current.containerSize
    val ime = WindowInsets.ime.getBottom(density)
    val visible = remember(view, window, ime) {
        val frame = AndroidRect()
        view.getWindowVisibleDisplayFrame(frame)
        val screen = IntArray(2); val inWindow = IntArray(2)
        view.getLocationOnScreen(screen); view.getLocationInWindow(inWindow)
        val originX = screen[0] - inWindow[0]; val originY = screen[1] - inWindow[1]
        if (frame.width() > 0 && frame.height() > 0) IntRect(frame.left - originX, frame.top - originY,
            frame.right - originX, frame.bottom - originY) else IntRect(0, 0, window.width, window.height)
    }
    val margin = with(density) { 12.dp.roundToPx() }
    // A tail plus breathing room, so the capsule reads as pointing at the text rather than as a
    // stray box dropped on top of it.
    val tail = with(density) { 9.dp.roundToPx() }
    var placement by remember(anchor) { mutableStateOf(ReaderBubblePlacement(IntOffset.Zero, true, 20f)) }
    val provider = remember(anchor, visible, margin, tail) {
        object : PopupPositionProvider {
            override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize,
                layoutDirection: LayoutDirection, popupContentSize: IntSize): IntOffset {
                val bounds = IntRect(visible.left.coerceIn(0, windowSize.width), visible.top.coerceIn(0, windowSize.height),
                    visible.right.coerceIn(0, windowSize.width), visible.bottom.coerceIn(0, windowSize.height))
                return readerAnnotationBubblePlacement(anchor, bounds, popupContentSize, margin, tail)
                    .also { placement = it }.offset
            }
        }
    }
    val availableWidth = with(density) { (visible.width - margin * 2).coerceAtLeast(1).toDp() }
    Popup(popupPositionProvider = provider, onDismissRequest = onDismiss,
        properties = PopupProperties(focusable = false, dismissOnClickOutside = dismissOnClickOutside)) {
        // The shadow bleeds past the capsule, so the popup carries its own inset; without it the
        // popup window clips the blur and the shadow reads as a hard edge.
        Box(Modifier.padding(12.dp)
            .widthIn(max = minOf(340.dp, availableWidth)).testTag("reader_selection_sheet")) {
            val half = with(density) { 9.dp.toPx() }
            val tailHeight = tail.toFloat()
            val corner = with(density) { 18.dp.toPx() }
            Canvas(Modifier.matchParentSize()) {
                val middle = placement.tailX.coerceIn(0f, size.width)
                val bodyTop = if (placement.above) 0f else tailHeight
                val bodyBottom = if (placement.above) size.height - tailHeight else size.height
                val triangle = Path().apply {
                    if (placement.above) {
                        moveTo(middle - half, size.height - tailHeight)
                        lineTo(middle + half, size.height - tailHeight)
                        lineTo(middle, size.height)
                    } else {
                        moveTo(middle, 0f)
                        lineTo(middle + half, tailHeight)
                        lineTo(middle - half, tailHeight)
                    }
                    close()
                }
                // One silhouette (capsule + tail) so the shadow belongs to the whole shape.
                val silhouette = android.graphics.Path().apply {
                    addPath(triangle.asAndroidPath())
                    addRoundRect(android.graphics.RectF(0f, bodyTop, size.width, bodyBottom),
                        corner, corner, android.graphics.Path.Direction.CW)
                }
                val wash = android.graphics.Paint().apply {
                    isAntiAlias = true
                    color = android.graphics.Color.argb(20, 0, 0, 0)
                    style = android.graphics.Paint.Style.FILL
                }
                val washOffset = with(density) { 3.dp.toPx() }
                drawIntoCanvas { canvas ->
                    canvas.nativeCanvas.save()
                    canvas.nativeCanvas.translate(0f, washOffset)
                    canvas.nativeCanvas.drawPath(silhouette, wash)
                    canvas.nativeCanvas.restore()
                }
                drawPath(triangle, ReaderSheetSurfaceToken)
            }
            Surface(modifier = Modifier.padding(top = if (placement.above) 0.dp else 10.dp,
                bottom = if (placement.above) 10.dp else 0.dp),
                color = ReaderSheetSurfaceToken, contentColor = Color(0xFFF2F3F5),
                shape = RoundedCornerShape(18.dp), shadowElevation = 20.dp, tonalElevation = 0.dp,
                border = BorderStroke(1.dp, Color(0x1FFFFFFF))) {
                // 已经到位：进场动画归调用方，这里不再有中间值可报。
                content(1f)
            }
        }
    }
}

@Composable
internal fun ReaderAnnotationPopup(anchor: Rect, onDismiss: () -> Unit, focusable: Boolean = false,
    content: @Composable ColumnScope.() -> Unit) {
    val density = LocalDensity.current
    val view = LocalView.current
    val window = LocalWindowInfo.current.containerSize
    // Reading the IME inset invalidates the visible display frame when the editor keyboard changes.
    val ime = WindowInsets.ime.getBottom(density)
    val visible = remember(view, window, ime) {
        val frame = AndroidRect()
        view.getWindowVisibleDisplayFrame(frame)
        val screen = IntArray(2); val inWindow = IntArray(2)
        view.getLocationOnScreen(screen); view.getLocationInWindow(inWindow)
        val originX = screen[0] - inWindow[0]; val originY = screen[1] - inWindow[1]
        if (frame.width() > 0 && frame.height() > 0) IntRect(frame.left - originX, frame.top - originY,
            frame.right - originX, frame.bottom - originY) else IntRect(0, 0, window.width, window.height)
    }
    val margin = with(density) { 8.dp.roundToPx() }
    val tail = with(density) { 10.dp.roundToPx() }
    var placement by remember(anchor) { mutableStateOf(ReaderBubblePlacement(IntOffset.Zero, true, 20f)) }
    val provider = remember(anchor, visible, margin, tail) {
        object : PopupPositionProvider {
            override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize,
                layoutDirection: LayoutDirection, popupContentSize: IntSize): IntOffset {
                val bounds = IntRect(visible.left.coerceIn(0, windowSize.width), visible.top.coerceIn(0, windowSize.height),
                    visible.right.coerceIn(0, windowSize.width), visible.bottom.coerceIn(0, windowSize.height))
                return readerAnnotationBubblePlacement(anchor, bounds, popupContentSize, margin, tail).also { placement = it }.offset
            }
        }
    }
    val color = MaterialTheme.colorScheme.surface.copy(alpha = 1f)
    val availableWidth = with(density) { (visible.width - margin * 2).coerceAtLeast(1).toDp() }
    val visibleTop = visible.top + margin
    val visibleBottom = (visible.bottom - margin).coerceAtLeast(visibleTop)
    val aboveSpace = anchor.top.coerceIn(visibleTop.toFloat(), visibleBottom.toFloat()) - visibleTop
    val belowSpace = visibleBottom - anchor.bottom.coerceIn(visibleTop.toFloat(), visibleBottom.toFloat())
    val availableHeight = with(density) { (maxOf(aboveSpace, belowSpace).toInt() - tail).coerceAtLeast(1).toDp() }
    // A Popup is its own window and Compose gives it no entrance, so the bubble grows out of the
    // anchor itself: [MotionTokens.popupIn] carries the scale and the 4dp slide, [MotionTokens.popupFade]
    // lights the surface before it settles. 减弱动效 / 墨水屏下两者都退化为 snap，气泡直接到位。
    val motion = LocalAppMotionEnabled.current && !LocalAppEinkMode.current
    // 进场只播一次，key 不能用 anchor：选区手柄拖动、正文重排都会让 Rect 微动，key 一变就重建
    // Animatable，气泡会跟着一次次重播进场、闪一下。无 key 的 remember / LaunchedEffect(Unit)
    // 绑的是这次组合（每个调用点都由 if / let 包着，新选区一定换新组合），anchor 变化只走上面的
    // placement / provider，位置更新、进场不重放。
    val enter = remember { Animatable(if (motion) 0f else 1f) }
    val fade = remember { Animatable(if (motion) 0f else 1f) }
    LaunchedEffect(Unit) { if (motion) enter.animateTo(1f, MotionTokens.popupIn) }
    LaunchedEffect(Unit) { if (motion) fade.animateTo(1f, MotionTokens.popupFade) }
    // The dismiss the popup owns (tap outside, back) fades out first so the bubble does not blink
    // away; callers that clear their own state from a content button still snap, since that path
    // never reaches this handler.
    var closing by remember { mutableStateOf(false) }
    val dismiss: () -> Unit = { if (motion) closing = true else onDismiss() }
    LaunchedEffect(closing) {
        if (closing) { fade.animateTo(0f, MotionTokens.popupOut); onDismiss() }
    }
    Popup(popupPositionProvider = provider, onDismissRequest = dismiss,
        properties = PopupProperties(focusable = focusable, dismissOnClickOutside = true)) {
        Box(Modifier.widthIn(max = minOf(360.dp, availableWidth)).graphicsLayer {
                // 原点落在尾巴指向的那一侧：缩放与位移都从锚点长出来，而不是整块浮起。
                val pivotX = if (size.width > 0f) (placement.tailX / size.width).coerceIn(0f, 1f) else .5f
                transformOrigin = TransformOrigin(pivotX, if (placement.above) 1f else 0f)
                val progress = enter.value
                val scale = MotionTokens.PopupEnterScale + (1f - MotionTokens.PopupEnterScale) * progress
                scaleX = scale
                scaleY = scale
                // 气泡在锚点上方时先向下贴 4dp 再落位，在下方时先向上抬，方向始终朝着锚点。
                val shift = MotionTokens.PopupEnterOffsetDp.dp.toPx() * (1f - progress)
                translationY = if (placement.above) shift else -shift
                alpha = fade.value
            }.testTag("reader_annotation_bubble")) {
            // The tail follows the measured body; it must not expand a short menu to the maximum width.
            Canvas(Modifier.matchParentSize()) {
            val middle = placement.tailX.coerceIn(0f, size.width)
            val half = with(density) { 9.dp.toPx() }
            val height = tail.toFloat()
            val triangle = Path().apply {
                if (placement.above) {
                    moveTo(middle - half, size.height - height); lineTo(middle + half, size.height - height); lineTo(middle, size.height)
                } else { moveTo(middle, 0f); lineTo(middle + half, height); lineTo(middle - half, height) }
                close()
            }
            drawPath(triangle, color)
            }
            Surface(modifier = Modifier.padding(top = if (placement.above) 0.dp else 10.dp,
                bottom = if (placement.above) 10.dp else 0.dp), color = color, contentColor = MaterialTheme.colorScheme.onSurface,
                shadowElevation = 8.dp, shape = RoundedCornerShape(14.dp)) {
                Column(Modifier.heightIn(max = availableHeight).verticalScroll(rememberScrollState()).padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp), content = content)
            }
        }
    }
}
