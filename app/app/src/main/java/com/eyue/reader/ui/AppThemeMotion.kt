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
    private var pendingApply: (() -> Unit)? = null
    private val reveal = Animatable(1f)
    private var origin by mutableStateOf(Offset.Zero)
    private var touch: Offset? = null
    private var touchTime = 0L

    val hasPendingChange: Boolean get() = job?.isActive == true

    fun recordTouch(point: Offset) {
        finishForInteraction()
        touch = point
        touchTime = SystemClock.uptimeMillis()
    }

    /** An old frame must not conceal a new gesture. The latest logical choice still commits
     * once, even if an uncancellable PixelCopy has not returned; its generation is now stale. */
    fun finishForInteraction() {
        if (job == null && pendingApply == null) return
        generation++
        job?.cancel()
        job = null
        frame = null
        applyPending()
    }

    private fun applyPending() {
        val apply = pendingApply
        pendingApply = null
        apply?.invoke()
    }

    fun change(view: View, enabled: Boolean, apply: () -> Unit) {
        val owner = ++generation
        job?.cancel()
        pendingApply = apply
        if (!enabled) { job = null; frame = null; applyPending(); return }
        job = scope.launch {
            var unpresented: Bitmap? = null
            try {
                // PixelCopy cannot be cancelled. Hold the gate until its callback even if this
                // request is superseded, so rapid taps never queue many allocated old frames.
                unpresented = captureMutex.withLock { withContext(NonCancellable) { capture(view) } }
                currentCoroutineContext().ensureActive()
                if (owner != generation) return@launch
                val bitmap = unpresented
                if (bitmap == null) { frame = null; applyPending(); return@launch }
                reveal.snapTo(0f)
                origin = touch?.takeIf { SystemClock.uptimeMillis() - touchTime < 1_000L }
                    ?: Offset(view.width / 2f, view.height / 3f)
                frame = ThemeFrame(bitmap)
                unpresented = null
                applyPending()
                withFrameNanos { }
                reveal.animateTo(1f, tween(520, easing = FastOutSlowInEasing))
            } finally {
                // This bitmap never reached a draw node and can be recycled. Presented frames
                // instead lose their reference: the render thread may still hold their pixels.
                unpresented?.recycle()
                if (owner == generation) frame = null
            }
        }
    }

    fun cancel() { generation++; job?.cancel(); job = null; pendingApply = null; frame = null }

    @Composable internal fun Overlay() {
        val current = frame ?: return
        val point = origin
        val path = remember(current) { Path() }
        Canvas(Modifier.fillMaxSize()) {
            val p = reveal.value
            if (p >= 1f) return@Canvas
            val destination = IntSize(size.width.roundToInt(), size.height.roundToInt())
            if (p <= 0f) { drawImage(current.image, dstSize = destination); return@Canvas }
            val center = Offset(point.x.coerceIn(0f, size.width), point.y.coerceIn(0f, size.height))
            val radius = maxOf(center.getDistance(), (center - Offset(size.width, 0f)).getDistance(),
                (center - Offset(0f, size.height)).getDistance(), (center - Offset(size.width, size.height)).getDistance()) * 1.2f
            // 八边形光圈：从触摸点向外推开旧主题帧。
            path.reset()
            val rotation = (1f - p) * PI.toFloat() / 8
            repeat(8) { i ->
                val angle = i * PI.toFloat() / 4 + rotation
                val x = center.x + cos(angle) * radius * p
                val y = center.y + sin(angle) * radius * p
                if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            path.close()
            clipPath(path, ClipOp.Difference) { drawImage(current.image, dstSize = destination) }
        }
    }

    // The root updates these without snapshot state, avoiding a layout -> composition loop.
    internal var viewportWidth = 1f
    internal var viewportHeight = 1f
}

@Composable internal fun rememberAppThemeMotion(enabled: Boolean,
    capture: suspend (View) -> Bitmap? = ::captureThemeFrame): AppThemeMotion {
    val scope = rememberCoroutineScope()
    val motion = remember(scope) { AppThemeMotion(scope, capture) }
    LaunchedEffect(enabled) { if (!enabled) motion.finishForInteraction() }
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

private suspend fun captureThemeFrame(view: View): Bitmap? = captureAppFrame(view)

internal suspend fun captureAppFrame(view: View, region: Rect? = null): Bitmap? {
    if (!view.isAttachedToWindow || !view.isHardwareAccelerated || view.width <= 0 || view.height <= 0) return null
    var context = view.context
    while (context is ContextWrapper && context !is Activity) context = context.baseContext
    val window = (context as? Activity)?.window ?: return null
    val at = IntArray(2)
    view.getLocationInWindow(at)
    val source = AndroidRect(at[0], at[1], at[0] + view.width, at[1] + view.height)
    if (region != null && !source.intersect(floor(region.left).toInt(), floor(region.top).toInt(),
            ceil(region.right).toInt(), ceil(region.bottom).toInt())) return null
    val (width, height) = themeSnapshotSize(source.width(), source.height())
    if (width == 0 || height == 0) return null
    val bitmap = try { Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888) } catch (_: OutOfMemoryError) { return null }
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
