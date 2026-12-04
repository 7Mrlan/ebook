package com.eyue.reader.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.size
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sign

/**
 * Kubai 双色图标的渲染与点击动效。
 *
 * 按官方 `packages/core/src/duotone.js` 移植：
 * - 浅色主体 = 主色 40% 与白 60% 混合；其余层用图标自带主色。
 * - 层间留白（gap）会把它之前、不同 part 的层挖空；clip 裁切本层；cut 从本层里挖洞。
 * - 描边层（sw）按真实线宽画；动效里的 w 用路径长度画进度，未画出的笔画不留圆头。
 * - 静置姿态（rest）在进度 0 时生效。
 *
 * 官方由 hover 触发；手机没有 hover，改成点击：播到终点、停 420ms、再退回。
 * 减弱动效或墨水屏下不播。点击监听走 Initial 阶段且不消费事件，外层 clickable 照常工作。
 */

private val KubaiEase = CubicBezierEasing(0.34f, 1.56f, 0.64f, 1f)
private val KubaiEaseBack = CubicBezierEasing(0.33f, 1f, 0.68f, 1f)

private val KubaiRest: Map<String, Float> = mapOf(
    "x" to 0f, "y" to 0f, "r" to 0f, "s" to 1f, "sx" to 1f, "sy" to 1f, "a" to 1f, "w" to 1f
)
private val KubaiMotionKeys = KubaiRest.keys.toList()

private val kubaiPaths = ConcurrentHashMap<String, Path>()
private val kubaiLengths = ConcurrentHashMap<String, Float>()

private fun kubaiPath(d: String): Path = kubaiPaths.getOrPut(d) {
    PathParser().parsePathString(d).toPath()
}

private fun kubaiLength(d: String): Float = kubaiLengths.getOrPut(d) {
    val measure = PathMeasure()
    measure.setPath(kubaiPath(d), false)
    measure.length
}

private fun kubaiInOut(t: Float): Float =
    if (t < 0.5f) 4f * t * t * t else 1f - (-2f * t + 2f).let { it * it * it } / 2f

/** 官方 track()：连续同向的关键帧算一段，只在折返或停住的地方减速。 */
private fun kubaiTrack(from: Float, values: FloatArray, q: Float, ease: (Float) -> Float = { KubaiEase.transform(it) }): Float {
    val points = FloatArray(values.size + 1).also {
        it[0] = from
        values.copyInto(it, 1)
    }
    val m = points.size - 1
    if (m <= 0) return from
    if (m == 1) return from + (points[1] - from) * ease(q)
    // 上限必须真的小于 m。官方 JS 用 double，m-1e-9 能表示；Kotlin 的 Float 精度不够，
    // m-1e-9f 会被舍入成 m，q=1 时 floor(k)=m，随后 way(m) 读 points[m+1] 越界。
    // 这里用 double 算索引，并在取整后再夹一次，保证 a ≤ m-1、b ≤ m。
    val kd = min(m - 1e-9, max(0.0, q.toDouble() * m))
    fun way(j: Int) = sign(points[j + 1] - points[j])
    var a = min(floor(kd).toInt(), m - 1)
    var b = min(a + 1, m)
    val direction = way(a)
    if (direction != 0f) {
        while (a > 0 && way(a - 1) == direction) a--
        while (b < m && way(b) == direction) b++
    }
    val k = kd.toFloat()
    val t = (k - a) / (b - a)
    return points[a] + (points[b] - points[a]) * (if (b == m) ease(t) else kubaiInOut(t))
}

/** 一层在进度 q 的姿态：q=0 为静置姿态，q=1 为终点。 */
private fun kubaiPose(move: KubaiMove, q: Float): Map<String, Float> {
    val rest = KubaiRest + move.rest
    val out = HashMap<String, Float>(KubaiMotionKeys.size)
    for (key in KubaiMotionKeys) {
        val target = move.keys[key]
        if (target == null && key !in move.rest) continue
        out[key] = kubaiTrack(rest.getValue(key), target ?: floatArrayOf(rest.getValue(key)), q) { KubaiEase.transform(it) }
    }
    return out
}

/**
 * 透明度与描边进度按官方 unit() 夹到 0..1。
 * 回弹曲线（.34,1.56,.64,1）会让插值超过 1：w>1 时路径长度越界，
 * 透明度 >1 在部分机型上也会被拒。缩放类不能夹（1.5 的放大是设计的一部分）。
 */
private fun kubaiUnit(v: Float): Float = min(1f, max(0f, v))

private fun kubaiDuration(def: KubaiDef): Int {
    if (def.ms > 0) return def.ms
    val frames = def.moves.values.maxOfOrNull { move -> move.keys.values.maxOfOrNull { it.size } ?: 1 } ?: 1
    return 480 + 110 * (max(1, frames) - 1)
}

/** 每层受哪些 gap 影响：该 gap 在本层之后，且 part 不同。官方按 gap×2 的描边挖空。 */
private fun kubaiEraseMasks(def: KubaiDef): List<List<Pair<String, Float>>> =
    def.layers.mapIndexed { index, layer ->
        def.layers.drop(index + 1)
            .filter { it.gap > 0f && it.part != layer.part }
            .map { it.d to it.gap * 2f }
    }

private fun DrawScope.kubaiDrawLayer(
    layer: KubaiLayer,
    ink: Color,
    pose: Map<String, Float>,
    move: KubaiMove?,
    alpha: Float,
) {
    val a = kubaiUnit(pose["a"] ?: 1f)
    if (a <= 0.01f) return
    val w = kubaiUnit(pose["w"] ?: 1f)
    val ox = move?.originX ?: 8f
    val oy = move?.originY ?: 8f
    val matrix = Matrix().apply {
        translate((pose["x"] ?: 0f) + ox, (pose["y"] ?: 0f) + oy)
        rotateZ(pose["r"] ?: 0f)
        scale((pose["s"] ?: 1f) * (pose["sx"] ?: 1f), (pose["s"] ?: 1f) * (pose["sy"] ?: 1f))
        translate(-ox, -oy)
    }
    val path = kubaiPath(layer.d)
    val tint = alpha * a
    withTransform({ transform(matrix) }) {
        val draw = {
            when {
                layer.stroke > 0f -> {
                    // w 动效：按路径长度画出一段比例，未画出的部分不留圆头。
                    val length = if (move != null && "w" in move.keys) kubaiLength(layer.d) else 0f
                    if (length > 0f) {
                        if (w > 0.01f) {
                            val part = Path()
                            // 终点必须落在 [0, length]：回弹超调时 w 会 >1。
                            PathMeasure().apply { setPath(path, false) }
                                .getSegment(0f, (length * w).coerceIn(0f, length), part, true)
                            drawPath(part, ink, alpha = tint,
                                style = Stroke(layer.stroke, cap = StrokeCap.Round, join = StrokeJoin.Round))
                        }
                    } else drawPath(path, ink, alpha = tint,
                        style = Stroke(layer.stroke, cap = StrokeCap.Round, join = StrokeJoin.Round))
                }
                else -> drawPath(path, ink, alpha = tint)
            }
        }
        val clip = layer.clip
        if (clip != null) clipPath(kubaiPath(clip)) { draw() } else draw()
    }
}

/**
 * 画一个 Kubai 双色图标。tint 为空时用图标自带主色。
 *
 * 点击动效：给 interaction 就跟随整行/整钮的按压（推荐，行内点哪里都播）；
 * 不给则在图标自身的点击上播。两者都不消费事件，外层点击照常工作。
 */
/** 当前界面的图标配色。应用界面与书内设置各提供一份，互不影响。 */
internal val LocalIconAppearance = staticCompositionLocalOf { com.eyue.reader.data.IconAppearance.Default }

/** 按配色模式解析一个图标的实际主色；tint 显式传入时优先。 */
@Composable
internal fun kubaiAccent(icon: KubaiIcon, tint: Color?): Color {
    if (tint != null) return tint
    val appearance = LocalIconAppearance.current
    return when (appearance.mode) {
        com.eyue.reader.data.IconColorMode.MIXED -> icon.accent
        com.eyue.reader.data.IconColorMode.MONO -> MaterialTheme.colorScheme.onSurfaceVariant
        com.eyue.reader.data.IconColorMode.CUSTOM -> Color(appearance.color)
    }
}

@Composable
internal fun KubaiGlyphIcon(
    icon: KubaiIcon,
    tint: Color? = null,
    modifier: Modifier = Modifier,
    alpha: Float = 1f,
    interaction: MutableInteractionSource? = null,
) {
    val def = defs.getValue(icon)
    val accent = kubaiAccent(icon, tint)
    val light = lerp(accent, Color.White, 0.6f)
    val motion = LocalAppMotionEnabled.current && !LocalAppEinkMode.current
    val progress = remember(icon) { Animatable(0f) }
    var taps by remember(icon) { mutableIntStateOf(0) }
    LaunchedEffect(taps) {
        if (taps == 0 || !motion) return@LaunchedEffect
        progress.animateTo(1f, tween(kubaiDuration(def), easing = KubaiEase))
        delay(420)
        progress.animateTo(0f, tween(360, easing = KubaiEaseBack))
    }
    if (interaction != null && motion) {
        val pressed by interaction.collectIsPressedAsState()
        var wasPressed by remember(icon) { mutableStateOf(false) }
        LaunchedEffect(pressed) {
            // 松手才播：按下时图标先随按压高亮，抬起后做自己的动作。
            if (wasPressed && !pressed) taps++
            wasPressed = pressed
        }
    }
    val tapModifier = if (interaction == null && motion) Modifier.pointerInput(icon) {
        awaitEachGesture {
            // Initial 阶段只看不消费：外层 clickable / selectable 照常收到这次点击。
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            val up = waitForUpOrCancellation(pass = PointerEventPass.Initial)
            if (up != null && (up.position - down.position).getDistance() < viewConfiguration.touchSlop) {
                taps++
            }
        }
    } else Modifier
    val erase = remember(icon) { kubaiEraseMasks(def) }
    Canvas(modifier.then(tapModifier)) {
        val fit = if (def.key == "square") 13f / 12f else 1f
        val unit = size.minDimension / 16f
        withTransform({
            scale(unit, unit, pivot = Offset.Zero)
            if (fit != 1f) {
                translate(8f, 8f)
                scale(fit, fit, pivot = Offset.Zero)
                translate(-8f, -8f)
            }
        }) {
            val bounds = Rect(-40f, -40f, 56f, 56f)
            // 只有用到 gap / cut 的图标才需要离屏层；其余直接画，省一层合成。
            val needsLayer = def.layers.any { it.gap > 0f || it.cut.isNotEmpty() }
            drawIntoCanvas { canvas ->
                if (needsLayer) canvas.saveLayer(bounds, Paint())
                def.layers.forEachIndexed { index, layer ->
                    val move = def.moves[layer.id]
                    val pose = if (move != null) kubaiPose(move, progress.value) else emptyMap()
                    val cuts = layer.cut
                    val masks = erase[index]
                    if (cuts.isNotEmpty() || masks.isNotEmpty()) {
                        canvas.saveLayer(bounds, Paint())
                        kubaiDrawLayer(layer, if (layer.light) light else accent, pose, move, alpha)
                        for (cut in cuts) drawPath(kubaiPath(cut), Color.Black, blendMode = BlendMode.Clear)
                        // gap：用本层之后的留白层（含 gap×2 的描边）把当前层挖掉，只影响不同 part 的层。
                        for ((mask, gap) in masks) {
                            drawPath(kubaiPath(mask), Color.Black, blendMode = BlendMode.Clear)
                            drawPath(kubaiPath(mask), Color.Black, blendMode = BlendMode.Clear,
                                style = Stroke(gap, cap = StrokeCap.Round, join = StrokeJoin.Round))
                        }
                        canvas.restore()
                    } else {
                        kubaiDrawLayer(layer, if (layer.light) light else accent, pose, move, alpha)
                    }
                }
                if (needsLayer) canvas.restore()
            }
        }
    }
}
