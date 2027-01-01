package com.eyue.reader.ui

import android.graphics.Bitmap as AndroidBitmap
import android.graphics.Canvas as AndroidCanvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.Rect as AndroidRect
import android.graphics.RectF
import android.graphics.Shader
import android.util.SparseArray
import android.view.View
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.unit.IntSize
import kotlinx.coroutines.flow.first
import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * 014「卡片删除 · Blocks」动效的绘制层（kubai-design-tips 014 §2 / §5 / §8）。
 *
 * 只负责「条目被删掉那一刻的画面」：调用方给出条目截图与它在容器里的像素矩形，这里在容器之上
 * 播一段约 1.5s 的 Blocks 爆散；不负责删除本身、不做邻居反应（§7）、不做整列补位（那是列表
 * `Modifier.animateItem` 的事），也不实现 Burn / Plume / Peel。
 *
 * ## 坐标约定
 * 全部是**像素（px）**，不是 dp：
 * - [DeleteEffectState.start] 的 `itemRect` 是条目在**容器坐标系**里的矩形，`containerSize` 是容器
 *   的像素尺寸（用来决定碎块落到哪里）。两者都由调用方在删除前用布局测量拿到，
 *   见 [deleteItemRect]。
 * - 内部所有物理量（网格 36px、速度 px/s、重力 px/s²）都再按 §1 的
 *   `k = clamp(sqrt(w * h / (432 * 130)), 0.6, 1.4)` 折算，`w`/`h` 是 `itemRect` 的像素宽高。
 * - [DeleteEffectHost] 的 Canvas 与容器同尺寸同原点（`Modifier.matchParentSize()`），所以容器坐标
 *   就是 Canvas 坐标。
 *
 * ## 生命周期
 * - `start()` 之后效果立即持有截图引用，播完（或被取消）即丢掉引用；本组件**不会** recycle 调用方
 *   传入的 [ImageBitmap]，它的所有权仍在调用方。
 * - 同一张截图重复 `start()`（连点）会替换掉旧的那条，不会叠两层。
 * - 没有效果在跑时 [DeleteEffectHost] 不挂 Canvas、不排帧，静态画面与删除前逐像素一致。
 * - [DeleteEffectHost] 离开组合时取消所有在跑的效果。
 */

// ── 规格常量（014 §5 / §8 的默认值） ────────────────────────────────────────────

/** 一次删除最多同时跑几个 Blocks，多出来的走 §8 降级。 */
private const val MaxConcurrentEffects = 3

/** 分块格子数量上限；条目特别大时放大网格，避免一帧上千个碎块。 */
private const val MaxGridCells = 96

/** §5 起手 70ms 的「白闪 + 胀 4%」。 */
private const val HitSeconds = .07f

/** §5 Blocks 全长 1.5s。 */
private const val TotalSeconds = 1.5f

/** 碎块起爆的最多 30ms 错开。 */
private const val StaggerSeconds = .03f

/** §5 碎块在 0.95s → 1.25s 之间缩到 20% 并淡出。 */
private const val ShrinkStartSeconds = .95f
private const val ShrinkEndSeconds = 1.25f

/** §8 降级：220ms 淡出 + 4% 内缩。时长直接取全局动效令牌，不另写一份。 */
private val DegradeSeconds: Float = MotionTokens.FilterFadeMs / 1000f
private const val DegradeShrink = .04f

/** 2π 与弧度→角度，碎块方向与自转用。 */
private val DeleteTwoPi: Float = (2.0 * PI).toFloat()
private val DeleteDegreesPerRadian: Float = (180.0 / PI).toFloat()

/** §5 重力 2300px/s²（再按 k 折算）。 */
private const val GravityPx = 2300f

/** 碎块右下暗边的不透明度上限：36% 黑。 */
private const val EdgeInk = 0x5C000000

/** 碎块描边：1px、20% 黑。 */
private const val OutlineAlpha = 51

private const val NanosPerSecond = 1_000_000_000f

/** 9 档明暗（92%–100%），按索引共享，避免每块每帧各建一个滤镜。 */
private val DeleteShadeFilters: Array<ColorMatrixColorFilter> = Array(9) { index ->
    val shade = .92f + index * .01f
    ColorMatrixColorFilter(ColorMatrix().apply { setScale(shade, shade, shade, 1f) })
}

// ── 状态 ──────────────────────────────────────────────────────────────────────

/**
 * [DeleteEffectHost] 背后的状态：持有正在跑的删除效果（最多 [MaxConcurrentEffects] 个）。
 *
 * 用 [rememberDeleteEffectState] 创建，与 [DeleteEffectHost] 一一配对；`start()` 只在主线程调用。
 */
@Stable
class DeleteEffectState internal constructor() {
    /** 正在跑的效果；只由主线程读写，绘制时直接遍历。 */
    private val active = ArrayList<ActiveEffect>()

    /** 帧时钟：仅被绘制层读取，写入即触发重绘（不触发重组）。 */
    internal var clockNanos by mutableLongStateOf(0L)

    /** 是否有效果在跑：决定 Host 挂不挂 Canvas、帧循环要不要推。 */
    private var running by mutableStateOf(false)

    /** 有没有效果在跑。 */
    val isRunning: Boolean get() = running

    /** 全局动效门控（LocalAppMotionEnabled / LocalAppEinkMode）的结果，由 rememberDeleteEffectState 写入。 */
    internal var motionSuppressed: Boolean = false

    /** 当前正在跑的删除效果数量（含降级淡出）。 */
    val activeCount: Int get() = active.size

    /**
     * 开始播一次删除。
     *
     * @param snapshot 条目截图。**必须在改列表数据之前**拿到；尺寸最好等于 `itemRect` 的像素尺寸，
     *   尺寸不一致也能播（按比例取切片），但首帧会与真实条目有细微错位。
     * @param itemRect 条目在容器坐标系里的像素矩形（`Modifier` 布局测量结果，不是 dp）。
     * @param containerSize 容器的像素尺寸，用来决定碎块落到哪条「底部可见边界」。
     * @param reducedMotion 传 true 强制走 §8 降级（淡出 + 内缩）；不传时由应用门控
     *   （减弱动效 / 墨水屏）和并发上限（超过 [MaxConcurrentEffects] 个）决定。
     */
    fun start(snapshot: ImageBitmap, itemRect: Rect, containerSize: IntSize,
              reducedMotion: Boolean = false) {
        if (itemRect.width < 1f || itemRect.height < 1f) return
        if (containerSize.width <= 0 || containerSize.height <= 0) return
        // §8：减弱动效、渲染不可用、或第 4 个并发，都退化成 220ms 淡出 + 4% 内缩。
        val degrade = reducedMotion || motionSuppressed || active.size >= MaxConcurrentEffects
        val effect = buildEffect(snapshot, itemRect, containerSize, degrade)
        // 同一张截图连点：替换旧的，避免同一画面叠两层。
        active.removeAll { it.snapshot === snapshot }
        active.add(effect)
        running = true
    }

    /** 撤销（undo）时立刻停掉这一条：效果直接消失，条目按产品原有方式回到列表。 */
    fun cancel(snapshot: ImageBitmap) {
        if (active.removeAll { it.snapshot === snapshot }) running = active.isNotEmpty()
    }

    /** 停掉全部在跑的效果（页面切走、容器销毁）。 */
    fun cancelAll() {
        active.clear()
        running = false
    }

    /** 每帧推进：给新效果补上起始时间戳，摘掉已播完的，然后催一次重绘。 */
    internal fun onFrame(frameTimeNanos: Long) {
        var index = active.size - 1
        while (index >= 0) {
            val effect = active[index]
            if (effect.startNanos < 0L) effect.startNanos = frameTimeNanos
            val elapsed = (frameTimeNanos - effect.startNanos) / NanosPerSecond
            if (elapsed >= effect.durationSeconds) active.removeAt(index)
            index--
        }
        // 写快照状态会触发绘制层重绘；没有任何效果时不写，让画面彻底静止。
        if (active.isNotEmpty()) clockNanos = frameTimeNanos else running = false
    }

    internal fun draw(canvas: AndroidCanvas, nowNanos: Long, scratch: EffectScratch) {
        for (index in 0 until active.size) {
            val effect = active[index]
            // 起始时间戳还没补上（start() 所在这一帧就画）：按 t=0 画，首帧与真实条目完全重合。
            val elapsed = if (effect.startNanos < 0L) 0f else (nowNanos - effect.startNanos) / NanosPerSecond
            drawEffect(canvas, effect, elapsed, scratch)
        }
    }
}

/**
 * 记住一个 [DeleteEffectState]，并接入应用的动效门控。
 *
 * 门控为关（系统减弱动态效果、墨水屏模式）时，`start()` 不传 `reducedMotion` 也会走 §8 降级。
 */
@Composable
fun rememberDeleteEffectState(): DeleteEffectState {
    val state = remember { DeleteEffectState() }
    val motionAllowed = LocalAppMotionEnabled.current && !LocalAppEinkMode.current
    SideEffect { state.motionSuppressed = !motionAllowed }
    return state
}

// ── 绘制层 ────────────────────────────────────────────────────────────────────

/**
 * 删除效果的绘制层：盖在列表容器之上，**不接收输入**（没有任何 pointerInput / clickable 修饰符，
 * 手势照常穿透到下层列表）。
 *
 * 用法是放进列表容器的同一个 `Box` 里、放在列表之后：
 * ```kotlin
 * val deleteEffect = rememberDeleteEffectState()
 * Box(Modifier.fillMaxSize()) {
 *     LazyVerticalGrid(...) { ... }
 *     DeleteEffectHost(deleteEffect, Modifier.matchParentSize())
 * }
 * ```
 * 建议 `matchParentSize()`（不参与容器测量，只覆盖容器区域）；不传则铺满父容器。
 *
 * 没有效果在跑时这个 composable 什么都不挂、不排帧；[state] 变化或 Host 离开组合时旧效果会被丢弃。
 */
@Composable
fun DeleteEffectHost(state: DeleteEffectState, modifier: Modifier = Modifier) {
    LaunchedEffect(state) {
        // 帧循环只在有效果时转；转完一轮就停在 snapshotFlow 上等下一次 start()。
        while (true) {
            withFrameNanos { state.onFrame(it) }
            if (!state.isRunning) snapshotFlow { state.isRunning }.first { it }
        }
    }
    DisposableEffect(state) { onDispose { state.cancelAll() } }
    if (!state.isRunning) return
    val scratch = remember { EffectScratch() }
    Canvas(modifier.fillMaxSize()) {
        // 读帧时钟：只在绘制阶段失效，不会引起重组。
        val now = state.clockNanos
        drawIntoCanvas { canvas -> state.draw(canvas.nativeCanvas, now, scratch) }
    }
}

// ── 调用方辅助 ────────────────────────────────────────────────────────────────

/**
 * 条目在容器坐标系里的像素矩形，直接喂给 [DeleteEffectState.start] 的 `itemRect`。
 *
 * 两个坐标都来自 `Modifier.onGloballyPositioned { }`：容器那个挂在列表容器上，条目那个挂在条目上。
 * `clipBounds = false`，条目被列表边缘裁掉一部分时仍按完整矩形播。
 */
fun deleteItemRect(container: LayoutCoordinates, item: LayoutCoordinates): Rect =
    container.localBoundingBoxOf(item, clipBounds = false)

/**
 * 用现成的 PixelCopy 通道截一张条目截图（复用 [captureAppFrame]，与主题切换同一条路径）。
 *
 * 注意顺序：截图必须在改数据之前发起，但 PixelCopy 是异步的，它读到的是**回调那一帧**的窗口内容。
 * 调用方要先走完截图、再改列表数据，否则截到的是已经补位后的画面。拿不到（窗口未挂载、
 * 硬件加速关闭）时返回 null，此时直接不播效果即可。
 *
 * @param regionInWindow 条目的窗口坐标矩形，见 `LayoutCoordinates.boundsInWindow()`。
 */
suspend fun captureDeleteEffectSnapshot(view: View, regionInWindow: Rect): ImageBitmap? =
    captureAppFrame(view, regionInWindow)?.asImageBitmap()

// ── 内部结构 ──────────────────────────────────────────────────────────────────

/** 一次删除的效果实例：一张截图 + 一组碎块（或降级淡出）。 */
private class ActiveEffect(
    val snapshot: ImageBitmap,
    val bitmap: AndroidBitmap,
    val itemRect: Rect,
    val durationSeconds: Float,
    val gravity: Float,
    val degraded: Boolean,
    val chunks: List<DeleteChunk>,
) {
    /** 首帧的时间戳；-1 表示还没被帧循环认领。 */
    var startNanos: Long = -1L
}

/** 一块碎片的初始条件与解析解参数（逐帧只做一次算术，不再积分）。 */
private class DeleteChunk(
    // 源切片（快照像素）
    val sx: Int, val sy: Int, val sw: Int, val sh: Int,
    // 目标尺寸（容器像素；通常等于 sw / sh，快照被缩放过时会不同）
    val dw: Int, val dh: Int,
    // 初始位置（容器像素，切片左上角）
    val startX: Float, val startY: Float,
    // 起爆速度（px/s）与自转（rad/s）
    val vx: Float, val vy: Float, val spin: Float,
    val delay: Float,
    val shadeIndex: Int,
    val band: Int,
    // 落地与弹跳（落点解在 start() 时算好）
    val landTime: Float, val landX: Float, val restY: Float,
    val bounceVx: Float, val bounceVy: Float, val bounceSpin: Float,
)

/** 一帧绘制里复用的 android 对象，全程零分配。 */
internal class EffectScratch {
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { isFilterBitmap = true }
    val src = AndroidRect()
    val dst = AndroidRect()
    val dstF = RectF()
    val whiteFlash = PorterDuffColorFilter(android.graphics.Color.WHITE, PorterDuff.Mode.SRC_IN)
    private val bottomBands = SparseArray<Shader>()
    private val rightBands = SparseArray<Shader>()

    /** 块底部的 5px 暗边（竖直渐变，落在块高 [length] 的最后 [band] 像素里）。 */
    fun bottomBand(length: Int, band: Int): Shader =
        bands(bottomBands, length, band, true) {
            LinearGradient(0f, (length - band).toFloat(), 0f, length.toFloat(),
                intArrayOf(0, EdgeInk), null, Shader.TileMode.CLAMP)
        }

    /** 块右侧的 5px 暗边（水平渐变）。 */
    fun rightBand(length: Int, band: Int): Shader =
        bands(rightBands, length, band, false) {
            LinearGradient((length - band).toFloat(), 0f, length.toFloat(), 0f,
                intArrayOf(0, EdgeInk), null, Shader.TileMode.CLAMP)
        }

    /** 渐变只跟块尺寸有关，同尺寸共用一个；缓存按尺寸分档，不会随帧增长。 */
    private fun bands(cache: SparseArray<Shader>, length: Int, band: Int,
                      vertical: Boolean, build: () -> Shader): Shader {
        val key = (length shl 13) or (band shl 1) or (if (vertical) 1 else 0)
        val cached: Shader? = cache[key]
        if (cached != null) return cached
        val shader = build()
        cache.put(key, shader)
        return shader
    }
}

// ── 构建 ──────────────────────────────────────────────────────────────────────

private fun buildEffect(snapshot: ImageBitmap, itemRect: Rect, containerSize: IntSize,
                        degrade: Boolean): ActiveEffect {
    val bitmap = snapshot.asAndroidBitmap()
    if (degrade) return ActiveEffect(snapshot, bitmap, itemRect, DegradeSeconds, 1f, true, emptyList())

    val random = Random.Default
    val itemW = itemRect.width
    val itemH = itemRect.height
    // §1：把 432 x 130 的默认尺度折算到真实条目。
    val k = sqrt(itemW * itemH / (432f * 130f)).coerceIn(.6f, 1.4f)
    val gravity = GravityPx * k
    // 36px 网格；格子太多时按面积放粗，保证碎块数量有上限。
    val grid = max(36f * k, sqrt(itemW * itemH / MaxGridCells))
    val columns = ceil(itemW / grid).toInt().coerceAtLeast(1)
    val rows = ceil(itemH / grid).toInt().coerceAtLeast(1)
    val widthPx = itemW.roundToInt().coerceAtLeast(1)
    val heightPx = itemH.roundToInt().coerceAtLeast(1)
    // 快照可能和条目不同分辨率（比如缩放过的截图），按比例换算源切片。
    val scaleX = bitmap.width.toFloat() / widthPx
    val scaleY = bitmap.height.toFloat() / heightPx

    val centerX = itemRect.left + itemW * .5f
    val centerY = itemRect.top + itemH * .5f
    val maxDistance = hypot(itemW * .5f, itemH * .5f).coerceAtLeast(1f)
    val bottomEdge = containerSize.height.toFloat()

    val chunks = ArrayList<DeleteChunk>((columns * rows * 4).coerceAtMost(1024))
    for (row in 0 until rows) {
        val top = unitEdge(row, grid, heightPx)
        val bottom = unitEdge(row + 1, grid, heightPx)
        if (bottom <= top) continue
        for (column in 0 until columns) {
            val left = unitEdge(column, grid, widthPx)
            val right = unitEdge(column + 1, grid, widthPx)
            if (right <= left) continue
            // §5：35% 整块、45% 拆成 18px、20% 拆成 9px（即 1 / 2 / 4 等分）。
            val roll = random.nextFloat()
            val parts = if (roll < .35f) 1 else if (roll < .8f) 2 else 4
            for (partRow in 0 until parts) {
                val cellTop = top + (bottom - top) * partRow / parts
                val cellBottom = top + (bottom - top) * (partRow + 1) / parts
                if (cellBottom <= cellTop) continue
                for (partColumn in 0 until parts) {
                    val cellLeft = left + (right - left) * partColumn / parts
                    val cellRight = left + (right - left) * (partColumn + 1) / parts
                    val dw = cellRight - cellLeft
                    val dh = cellBottom - cellTop
                    if (dw < 1 || dh < 1) continue
                    val sx0 = (cellLeft * scaleX).roundToInt().coerceIn(0, bitmap.width)
                    val sx1 = (cellRight * scaleX).roundToInt().coerceIn(0, bitmap.width)
                    val sy0 = (cellTop * scaleY).roundToInt().coerceIn(0, bitmap.height)
                    val sy1 = (cellBottom * scaleY).roundToInt().coerceIn(0, bitmap.height)
                    if (sx1 <= sx0 || sy1 <= sy0) continue
                    chunks.add(newChunk(itemRect, k, gravity, bottomEdge, maxDistance, centerX, centerY,
                        random, cellLeft, cellTop, dw, dh, sx0, sy0, sx1 - sx0, sy1 - sy0))
                }
            }
        }
    }
    return ActiveEffect(snapshot, bitmap, itemRect, TotalSeconds, gravity, false, chunks)
}

/** 网格第 [index] 条边的整数坐标（px），保证相邻块严丝合缝不留缝、不重叠。 */
private fun unitEdge(index: Int, grid: Float, limit: Int): Int =
    (index * grid).roundToInt().coerceIn(0, limit)

private fun newChunk(itemRect: Rect, k: Float, gravity: Float, bottomEdge: Float, maxDistance: Float,
                     centerX: Float, centerY: Float, random: Random,
                     left: Int, top: Int, dw: Int, dh: Int,
                     sx: Int, sy: Int, sw: Int, sh: Int): DeleteChunk {
    val startX = itemRect.left + left
    val startY = itemRect.top + top
    val chunkCenterX = startX + dw * .5f
    val chunkCenterY = startY + dh * .5f

    // §5 方向：normalize((from - center - (0, 14)) * (1, 2.2) + 最多 20px 随机)
    val spreadAngle = random.nextFloat() * DeleteTwoPi
    val spreadRadius = random.nextFloat() * 20f * k
    val rawX = (chunkCenterX - centerX) + cos(spreadAngle) * spreadRadius
    val rawY = (chunkCenterY - centerY - 14f * k) * 2.2f + sin(spreadAngle) * spreadRadius
    val length = hypot(rawX, rawY)
    val dirX = if (length > 1e-4f) rawX / length else 0f
    val dirY = if (length > 1e-4f) rawY / length else 1f

    // §5 速度：(200 + rand*400 + 220*近心度) * (1.25 - 尺寸/72)，再整体上抬 430。
    val nearness = (1f - hypot(chunkCenterX - centerX, chunkCenterY - centerY) / maxDistance)
        .coerceIn(0f, 1f)
    val size = max(dw, dh).toFloat()
    val speed = (200f + random.nextFloat() * 400f + 220f * nearness) * k *
        (1.25f - size / (72f * k)).coerceAtLeast(.35f)
    val vx = dirX * speed
    val vy = dirY * speed - 430f * k
    val spin = (random.nextFloat() * 2f - 1f) * 6f
    val delay = random.nextFloat() * StaggerSeconds

    // §5 落到可见列表底部附近（26px 内），弹一次。
    val landY = bottomEdge - 26f * k * random.nextFloat()
    val restY = landY - dh
    val drop = startY + dh - landY
    val discriminant = vy * vy - 2f * gravity * drop
    val landTime = if (drop < 0f && discriminant > 0f) {
        val solved = (-vy + sqrt(discriminant)) / gravity
        if (solved > 0f) solved else Float.NaN
    } else Float.NaN
    val landed = !landTime.isNaN()
    val landVelocity = if (landed) vy + gravity * landTime else 0f

    // 5px 暗边按 k 折算，但不吃掉小块的一半以上，否则 9px 的碎块会变成黑点。
    val band = min((5f * k).roundToInt().coerceAtLeast(1), max(1, min(dw, dh) / 2))

    return DeleteChunk(
        sx = sx, sy = sy, sw = sw, sh = sh, dw = dw, dh = dh,
        startX = startX, startY = startY, vx = vx, vy = vy, spin = spin,
        delay = delay, shadeIndex = random.nextInt(DeleteShadeFilters.size), band = band,
        landTime = landTime, landX = startX + vx * landTime, restY = restY,
        bounceVx = if (landed) vx * .6f else 0f,
        bounceVy = if (landed) -landVelocity * .42f else 0f,
        bounceSpin = if (landed) spin * .4f else 0f,
    )
}

// ── 绘制 ──────────────────────────────────────────────────────────────────────

private fun drawEffect(canvas: AndroidCanvas, effect: ActiveEffect, elapsed: Float, scratch: EffectScratch) {
    if (elapsed < 0f) return
    if (effect.degraded) {
        drawFade(canvas, effect, elapsed, scratch)
        return
    }
    if (elapsed < HitSeconds) {
        drawHit(canvas, effect, elapsed, scratch)
        return
    }
    val sinceHit = elapsed - HitSeconds
    for (index in 0 until effect.chunks.size) {
        drawChunk(canvas, effect, effect.chunks[index], sinceHit, elapsed, scratch)
    }
}

/** §5 起手：整条胀 4%、叠一层最多 55% 的白光。首帧即 t=0，与真实条目严丝合缝。 */
private fun drawHit(canvas: AndroidCanvas, effect: ActiveEffect, elapsed: Float, scratch: EffectScratch) {
    val phase = (elapsed / HitSeconds).coerceIn(0f, 1f)
    val pulse = sin(PI.toFloat() * phase)
    val scale = 1f + .04f * pulse
    val flash = .55f * pulse
    val halfW = effect.itemRect.width * .5f
    val halfH = effect.itemRect.height * .5f

    val paint = scratch.paint
    paint.style = Paint.Style.FILL
    paint.shader = null
    paint.colorFilter = null
    paint.alpha = 255
    scratch.src.set(0, 0, effect.bitmap.width, effect.bitmap.height)
    scratch.dstF.set(-halfW, -halfH, halfW, halfH)

    canvas.save()
    canvas.translate(effect.itemRect.center.x.roundToInt().toFloat(),
        effect.itemRect.center.y.roundToInt().toFloat())
    canvas.scale(scale, scale)
    canvas.drawBitmap(effect.bitmap, scratch.src, scratch.dstF, paint)
    if (flash > .004f) {
        // SRC_IN 着色：只在快照不透明处铺白，透明圆角不受影响。
        paint.colorFilter = scratch.whiteFlash
        paint.alpha = (flash * 255f).roundToInt()
        canvas.drawBitmap(effect.bitmap, scratch.src, scratch.dstF, paint)
        paint.colorFilter = null
        paint.alpha = 255
    }
    canvas.restore()
}

/** §8 降级：220ms 淡出 + 4% 内缩，不做任何碎块。 */
private fun drawFade(canvas: AndroidCanvas, effect: ActiveEffect, elapsed: Float, scratch: EffectScratch) {
    val phase = (elapsed / effect.durationSeconds).coerceIn(0f, 1f)
    val alpha = 1f - phase
    if (alpha <= .004f) return
    val scale = 1f - DegradeShrink * phase
    val halfW = effect.itemRect.width * .5f
    val halfH = effect.itemRect.height * .5f

    val paint = scratch.paint
    paint.style = Paint.Style.FILL
    paint.shader = null
    paint.colorFilter = null
    paint.alpha = (alpha * 255f).roundToInt()
    scratch.src.set(0, 0, effect.bitmap.width, effect.bitmap.height)
    scratch.dstF.set(-halfW, -halfH, halfW, halfH)

    canvas.save()
    canvas.translate(effect.itemRect.center.x.roundToInt().toFloat(),
        effect.itemRect.center.y.roundToInt().toFloat())
    canvas.scale(scale, scale)
    canvas.drawBitmap(effect.bitmap, scratch.src, scratch.dstF, paint)
    canvas.restore()
}

/** 一块碎片的整段轨迹：解析解直接算当前位置，弹跳只算一次。 */
private fun drawChunk(canvas: AndroidCanvas, effect: ActiveEffect, chunk: DeleteChunk,
                      sinceHit: Float, elapsed: Float, scratch: EffectScratch) {
    val local = sinceHit - chunk.delay
    var x = chunk.startX
    var y = chunk.startY
    var rotation = 0f
    if (local > 0f) {
        if (chunk.landTime.isNaN() || local <= chunk.landTime) {
            x = chunk.startX + chunk.vx * local
            y = chunk.startY + chunk.vy * local + .5f * effect.gravity * local * local
            rotation = chunk.spin * local
        } else {
            val after = local - chunk.landTime
            x = chunk.landX + chunk.bounceVx * after
            // 弹起之后落回地面就停住，不再二次弹跳。
            y = min(chunk.restY + chunk.bounceVy * after + .5f * effect.gravity * after * after, chunk.restY)
            rotation = chunk.spin * chunk.landTime + chunk.bounceSpin * after
        }
    }
    // §5：0.95s → 1.25s 之间缩到 20% 并淡出。
    val fade = ((elapsed - ShrinkStartSeconds) / (ShrinkEndSeconds - ShrinkStartSeconds)).coerceIn(0f, 1f)
    val alpha = 1f - fade
    if (alpha <= .004f) return
    val scale = 1f - .8f * fade
    val width = chunk.dw.toFloat()
    val height = chunk.dh.toFloat()

    canvas.save()
    canvas.translate(x.roundToInt().toFloat(), y.roundToInt().toFloat())
    if (rotation != 0f) canvas.rotate(rotation * DeleteDegreesPerRadian, width * .5f, height * .5f)
    if (scale != 1f) canvas.scale(scale, scale, width * .5f, height * .5f)

    val paint = scratch.paint
    paint.style = Paint.Style.FILL
    paint.shader = null
    paint.alpha = (alpha * 255f).roundToInt()
    paint.colorFilter = DeleteShadeFilters[chunk.shadeIndex]
    scratch.src.set(chunk.sx, chunk.sy, chunk.sx + chunk.sw, chunk.sy + chunk.sh)
    scratch.dst.set(0, 0, chunk.dw, chunk.dh)
    canvas.drawBitmap(effect.bitmap, scratch.src, scratch.dst, paint)

    // 每块自带的右下暗边，让碎片看起来有厚度。
    val band = chunk.band
    paint.colorFilter = null
    paint.shader = scratch.bottomBand(chunk.dh, band)
    canvas.drawRect(0f, height - band, width, height, paint)
    paint.shader = scratch.rightBand(chunk.dw, band)
    canvas.drawRect(width - band, 0f, width, height, paint)
    paint.shader = null

    // 1px、20% 的描边。
    paint.style = Paint.Style.STROKE
    paint.strokeWidth = 1f
    paint.color = 0xFF000000.toInt()
    paint.alpha = (alpha * OutlineAlpha).roundToInt()
    canvas.drawRect(.5f, .5f, width - .5f, height - .5f, paint)
    paint.style = Paint.Style.FILL
    canvas.restore()
}
