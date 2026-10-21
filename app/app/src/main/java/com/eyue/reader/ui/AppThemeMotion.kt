package com.eyue.reader.ui

import android.app.Activity
import android.content.ContextWrapper
import android.database.ContentObserver
import android.graphics.Bitmap
import android.graphics.Rect as AndroidRect
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.view.PixelCopy
import android.view.View
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.IntSize
import com.eyue.reader.data.AppSkin
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume
import kotlin.math.*

@Composable internal fun rememberAppMotionEnabled(eink: Boolean): Boolean {
    val context = LocalContext.current
    fun scale() = runCatching { Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) }.getOrDefault(1f)
    var durationScale by remember(context) { mutableFloatStateOf(scale()) }
    DisposableEffect(context) {
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) { durationScale = scale() }
        }
        context.contentResolver.registerContentObserver(Settings.Global.getUriFor(Settings.Global.ANIMATOR_DURATION_SCALE), false, observer)
        onDispose { context.contentResolver.unregisterContentObserver(observer) }
    }
    return appMotionAllowed(eink, durationScale)
}

private class ThemeFrame(val bitmap: Bitmap) { val image = bitmap.asImageBitmap() }

/** The only owner of a transient old frame; page content is never composed twice. */
internal class AppThemeMotion(private val scope: CoroutineScope,
    private val capture: suspend (View) -> Bitmap? = ::captureThemeFrame) {
    private var frame by mutableStateOf<ThemeFrame?>(null)
    private val captureMutex = Mutex()
    private var generation = 0L
    private var job: Job? = null
    private val reveal = Animatable(1f)
    private var style by mutableStateOf(AppSkin.EDITORIAL)
    private var origin by mutableStateOf(Offset.Zero)
    private var touch: Offset? = null
    private var touchTime = 0L

    val hasPendingChange: Boolean get() = job?.isActive == true

    fun recordTouch(point: Offset) { touch = point; touchTime = SystemClock.uptimeMillis() }

    fun change(view: View, skin: AppSkin, enabled: Boolean, apply: () -> Unit) {
        val owner = ++generation
        job?.cancel()
        if (!enabled) { frame = null; apply(); return }
        job = scope.launch {
            var unpresented: Bitmap? = null
            try {
                // PixelCopy cannot be cancelled. Hold the gate until its callback even if this
                // request is superseded, so rapid taps never queue many allocated old frames.
                unpresented = captureMutex.withLock { withContext(NonCancellable) { capture(view) } }
                currentCoroutineContext().ensureActive()
                if (owner != generation) return@launch
                val bitmap = unpresented
                if (bitmap == null) { frame = null; apply(); return@launch }
                reveal.snapTo(0f)
                style = skin
                origin = touch?.takeIf { SystemClock.uptimeMillis() - touchTime < 1_000L }
                    ?: Offset(view.width / 2f, view.height / 3f)
                frame = ThemeFrame(bitmap)
                unpresented = null
                apply()
                withFrameNanos { }
                val duration = when (skin) { AppSkin.EDITORIAL -> 520; AppSkin.TOON -> 610; AppSkin.PIXEL -> 630 }
                reveal.animateTo(1f, tween(duration, easing = FastOutSlowInEasing))
            } finally {
                // This bitmap never reached a draw node and can be recycled. Presented frames
                // instead lose their reference: the render thread may still hold their pixels.
                unpresented?.recycle()
                if (owner == generation) frame = null
            }
        }
    }

    fun cancel() { generation++; job?.cancel(); frame = null }

    @Composable internal fun Overlay() {
        val current = frame ?: return
        val selected = style
        val point = origin
        val path = remember(current) { Path() }
        // Stable tile order and geometry are built once per transition, not once per frame.
        val tiles = remember(current, point) {
            val cell = viewTileSize(current.bitmap.width, current.bitmap.height)
            val cols = ceil(current.bitmap.width / cell).toInt()
            val rows = ceil(current.bitmap.height / cell).toInt()
            val scaledPoint = Offset(point.x * current.bitmap.width / max(1f, viewportWidth), point.y * current.bitmap.height / max(1f, viewportHeight))
            (0 until rows).flatMap { y -> (0 until cols).map { x ->
                Rect(x * cell, y * cell, min((x + 1) * cell, current.bitmap.width.toFloat()), min((y + 1) * cell, current.bitmap.height.toFloat()))
            } }.sortedBy { rect -> (rect.center - scaledPoint).getDistance() + ((rect.left.toInt() * 17 + rect.top.toInt() * 31) % 29) }
        }
        val tileCount = remember(current) { intArrayOf(-1) }
        Canvas(Modifier.fillMaxSize()) {
            val p = reveal.value
            if (p >= 1f) return@Canvas
            val destination = IntSize(size.width.roundToInt(), size.height.roundToInt())
            if (p <= 0f) { drawImage(current.image, dstSize = destination); return@Canvas }
            val center = Offset(point.x.coerceIn(0f, size.width), point.y.coerceIn(0f, size.height))
            val radius = maxOf(center.getDistance(), (center - Offset(size.width, 0f)).getDistance(),
                (center - Offset(0f, size.height)).getDistance(), (center - Offset(size.width, size.height)).getDistance()) * 1.2f
            when (selected) {
                AppSkin.EDITORIAL -> {
                    path.reset()
                    val rotation = (1f - p) * PI.toFloat() / 8
                    repeat(8) { i ->
                        val angle = i * PI.toFloat() / 4 + rotation
                        val x = center.x + cos(angle) * radius * p
                        val y = center.y + sin(angle) * radius * p
                        if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
                    }
                    path.close()
                }
                AppSkin.TOON -> {
                    path.reset()
                    val rx = radius * min(1f, p * 1.18f)
                    val ry = radius * (p * p * (3 - 2 * p))
                    path.addOval(Rect(center.x - rx, center.y - ry, center.x + rx, center.y + ry))
                }
                AppSkin.PIXEL -> {
                    val count = (ceil(p * 12) / 12 * tiles.size).toInt().coerceIn(0, tiles.size)
                    if (tileCount[0] != count) {
                        path.reset()
                        val sx = size.width / current.bitmap.width
                        val sy = size.height / current.bitmap.height
                        for (i in 0 until count) {
                            val tile = tiles[i]
                            path.addRect(Rect(tile.left * sx, tile.top * sy, tile.right * sx + 1, tile.bottom * sy + 1))
                        }
                        tileCount[0] = count
                    }
                }
            }
            clipPath(path, ClipOp.Difference) { drawImage(current.image, dstSize = destination) }
        }
    }

    // The root updates these without snapshot state, avoiding a layout -> composition loop.
    internal var viewportWidth = 1f
    internal var viewportHeight = 1f
}

private fun viewTileSize(width: Int, height: Int) = max(1f, max(width / 12f, height / 32f))

@Composable internal fun rememberAppThemeMotion(enabled: Boolean): AppThemeMotion {
    val scope = rememberCoroutineScope()
    val motion = remember(scope) { AppThemeMotion(scope) }
    LaunchedEffect(enabled) { if (!enabled) motion.cancel() }
    DisposableEffect(motion) { onDispose { motion.cancel() } }
    return motion
}

@Composable internal fun AppThemeMotionHost(motion: AppThemeMotion, content: @Composable () -> Unit) {
    val view = LocalView.current
    Box(Modifier.fillMaxSize().pointerInput(motion) {
        awaitPointerEventScope {
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                event.changes.firstOrNull { it.pressed && !it.previousPressed }?.let { motion.recordTouch(it.position) }
            }
        }
    }) {
        motion.viewportWidth = view.width.toFloat()
        motion.viewportHeight = view.height.toFloat()
        content()
        motion.Overlay()
    }
}

private suspend fun captureThemeFrame(view: View): Bitmap? {
    if (!view.isAttachedToWindow || !view.isHardwareAccelerated || view.width <= 0 || view.height <= 0) return null
    var context = view.context
    while (context is ContextWrapper && context !is Activity) context = context.baseContext
    val window = (context as? Activity)?.window ?: return null
    val (width, height) = themeSnapshotSize(view.width, view.height)
    if (width == 0 || height == 0) return null
    val bitmap = try { Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888) } catch (_: OutOfMemoryError) { return null }
    val at = IntArray(2)
    view.getLocationInWindow(at)
    val source = AndroidRect(at[0], at[1], at[0] + view.width, at[1] + view.height)
    return suspendCancellableCoroutine { continuation ->
        try {
            PixelCopy.request(window, source, bitmap, { result ->
                if (result == PixelCopy.SUCCESS && continuation.isActive) continuation.resume(bitmap)
                else { bitmap.recycle(); if (continuation.isActive) continuation.resume(null) }
            }, view.handler ?: Handler(Looper.getMainLooper()))
        } catch (_: IllegalArgumentException) {
            bitmap.recycle()
            if (continuation.isActive) continuation.resume(null)
        }
    }
}
