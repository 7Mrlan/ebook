package com.eyue.reader.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import com.eyue.reader.data.Book

/**
 * 开书封面延续（interface-continuity-spec 模式 b）的插槽注册。
 *
 * 书架上的每个 BookCover 用 onGloballyPositioned 把自己的窗口矩形登记进 tracker：
 * 懒列表只组合可见格子，滚动时会持续更新矩形，点击瞬间读到的一定是当前画面上的位置。
 * tracker 仅由 EReadApp 持有，供 openFromLibrary 在点击边界同步读取，零异步。
 */
internal class BookCoverSlotTracker {
    private val slots = mutableMapOf<String, Rect>()
    fun put(id: String, rect: Rect) { slots[id] = rect }
    fun slot(id: String): Rect? = slots[id]
}

/** 书架布局内提供 slot tracker；覆盖层与阅读页读取到的默认值为 null（不参与注册）。 */
internal val LocalBookCoverSlot = staticCompositionLocalOf<BookCoverSlotTracker?> { null }

/** 一次待播放的开书飞行：起点为书架卡片格的窗口矩形。 */
internal data class BookCoverFly(val bookId: String, val start: Rect)

/**
 * 开书封面延续覆盖层：从书架卡片格（startRect）连续放大至全屏，内容真正就绪
 * （release=true，由 contentReady 完成 generation/version 校验后翻转）时淡出交还阅读页。
 *
 * 全程只改 graphicsLayer 的 scale / translation / alpha / clip，不触发布局动画；
 * 不挂任何 pointerInput，事件全部穿透到已挂载的阅读页（飞行期最多 520ms，就绪后即淡出）。
 * 被遮挡的加载骨架在封面下继续
 * 准备，release 时先完成余下的放大再 150ms 短淡出——释放前阅读首帧已出现，不会闪白。
 *
 * 与 recent-open 交接契约共存：这里只处理"非最近书"的一次性飞行，recent/TXT 走零动画路径。
 */
@Composable
internal fun BookCoverContinuation(
    book: Book,
    startRect: Rect,
    release: Boolean,
    onFinished: () -> Unit,
    cache: BookCoverBitmapCache,
) {
    val density = LocalDensity.current
    val startRadiusPx = with(density) { 8.dp.toPx() }
    val motion = LocalAppMotionEnabled.current && !LocalAppEinkMode.current
    var size by remember { mutableStateOf(IntSize.Zero) }
    // 防御性对齐：书架登记的是窗口坐标（boundsInWindow）。覆盖层在根 fillMaxSize Box 内，
    // 当前布局下其窗口原点即 (0,0)，换算为 no-op；若未来覆盖层被包进有偏移的容器，扣除后
    // 起点矩形仍落在同一坐标系，残影不致与书架格错位。
    var windowPos by remember { mutableStateOf(Offset.Zero) }
    val progress = remember { Animatable(0f) }
    val fade = remember { Animatable(1f) }

    LaunchedEffect(size.width, size.height) {
        // size 由 onSizeChanged 在当前帧 layout 阶段写入，draw 时必已可见；空尺寸兜底跳过。
        // release 已接管时不重启：否则中途换尺寸会把 progress 拉回 0，而 release 效果不会再触发，
        // 封面将永久停在整屏。size 在飞行中一般不变，只有旋转/窗口变化才会走到这里。
        if (size == IntSize.Zero || release) return@LaunchedEffect
        progress.snapTo(0f)
        fade.snapTo(1f)
        progress.animateTo(1f, reducedOr(MotionTokens.expandFull, motion))
    }
    LaunchedEffect(release) {
        if (!release) return@LaunchedEffect
        // 内容已就绪：快速本地书也可能在 520ms 内就绪，先走到放大终点再淡出，避免中途跳变。
        progress.animateTo(1f, reducedOr(MotionTokens.expandFull, motion))
        fade.animateTo(0f, reducedOr(tween(MotionTokens.ReducedMotionFadeMs, easing = MotionTokens.EaseInOut), motion))
        onFinished()
    }

    Box(Modifier.fillMaxSize()
        .onGloballyPositioned { windowPos = it.boundsInWindow().topLeft }
        .onSizeChanged { size = it }.graphicsLayer {
        val p = progress.value.coerceIn(0f, 1f)
        val w = size.width.toFloat().coerceAtLeast(1f); val h = size.height.toFloat().coerceAtLeast(1f)
        // 起点换算到本覆盖层本地坐标：飞行场景中覆盖层总是顶满父容器，但布局不保证从
        // (0,0) 开始，扣除父容器窗口偏移后残影才与书架原位重合。
        val sx0 = startRect.width / w; val sy0 = startRect.height / h
        val startLeft = startRect.left - windowPos.x
        val startTop = startRect.top - windowPos.y
        val sx = lerp(sx0, 1f, p)
        val sy = lerp(sy0, 1f, p)
        scaleX = sx
        scaleY = sy
        // 默认 pivot 在中心：先回退中心对齐缩放后的落点，再平移到卡片格左上角；p=1 时归零。
        translationX = lerp(startLeft - w / 2f * (1f - sx), 0f, p)
        translationY = lerp(startTop - h / 2f * (1f - sy), 0f, p)
        this.alpha = fade.value
        clip = true
        shape = RoundedCornerShape(lerp(startRadiusPx, 0f, p).toDp())
    }) {
        CompositionLocalProvider(LocalBookCoverCache provides cache) {
            BookCover(book, Modifier.fillMaxSize())
        }
    }
}