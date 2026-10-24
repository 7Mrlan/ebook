package com.eyue.reader.ui

import android.app.Activity
import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.view.PixelCopy
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import com.eyue.reader.data.PageTurnStyle
import com.eyue.reader.engine.ReaderSession
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.coroutines.resume
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * One transient viewport image animates over one live rendition; no second WebView or publication is
 * opened.
 *
 * A swipe captures the outgoing page once, moves that image with the finger, and on release starts the
 * exit animation in the same frame as the navigation. Waiting for the next page to be laid out before
 * animating is what made paging feel stuck: the viewport sat motionless for as long as the WebView
 * needed to paginate.
 */
@Stable
internal class EnginePageTurn(private val activity: Activity?) {
    var bounds: Rect = Rect.Zero
    var frame by mutableStateOf<Bitmap?>(null)
        private set
    var direction by mutableIntStateOf(1)
        private set
    var style by mutableStateOf(PageTurnStyle.SLIDE)
        private set
    var vertical by mutableStateOf(false)
        private set
    var capturing by mutableStateOf(false)
        private set
    /** How far the outgoing page has travelled out of the viewport, 0..1. */
    var progress by mutableFloatStateOf(0f)
        private set
    var dragging by mutableStateOf(false)
        private set
    private val lock = Mutex()

    /** Captures the current page so the drag can move an image instead of the live WebView. */
    suspend fun beginDrag(turnStyle: PageTurnStyle, isVertical: Boolean): Boolean {
        if (lock.isLocked) return false
        // Accept the gesture before the capture finishes: a quick flick can end in the same frames the
        // snapshot needs, and dropping that release is exactly the "dropped touch" being fixed.
        style = turnStyle
        vertical = isVertical
        progress = 0f
        dragging = true
        frame = snapshot()
        return frame != null
    }

    fun drag(fraction: Float) {
        if (!dragging) return
        direction = if (fraction < 0f) 1 else -1
        progress = abs(fraction).coerceIn(0f, 1f)
    }

    suspend fun endDrag(commit: Boolean, session: ReaderSession?, forward: Boolean, animateExit: Boolean = true) {
        if (!dragging) return
        dragging = false
        if (!commit) { settle(0f, 110); clear(); return }
        if (frame == null) withTimeoutOrNull(150) { while (frame == null) delay(8) }
        direction = if (forward) 1 else -1
        lock.withLock {
            try {
                val before = session?.location?.value
                // The slide and the navigation run together so the first frame after release already moves.
                coroutineScope {
                    if (session != null) launch {
                        try { if (forward) session.next() else session.previous() } catch (cancelled: CancellationException) { throw cancelled }
                        catch (_: Exception) { }
                    }
                    settle(1f, if (animateExit) 140 else 0)
                }
                // Hold the image until the next page is actually on screen; clearing sooner flashes the old one.
                if (before != null) withTimeoutOrNull(700) { session?.location?.first { it != null && it != before } }
            } finally { clear() }
        }
    }

    /** Volume keys and taps have no drag phase: capture, slide and navigate in one step. */
    suspend fun press(session: ReaderSession, forward: Boolean, turnStyle: PageTurnStyle, isVertical: Boolean, animateTurn: Boolean) {
        if (dragging || lock.isLocked) return
        lock.withLock {
            direction = if (forward) 1 else -1; style = turnStyle; vertical = isVertical
            val before = session.location.value
            frame = if (animateTurn) snapshot() else null
            try {
                progress = 0f
                if (frame == null) { if (forward) session.next() else session.previous(); return }
                coroutineScope {
                    launch {
                        try { if (forward) session.next() else session.previous() } catch (cancelled: CancellationException) { throw cancelled }
                        catch (_: Exception) { }
                    }
                    settle(1f, if (turnStyle == PageTurnStyle.CURL) 300 else 170)
                }
                withTimeoutOrNull(700) { session.location.first { it != null && it != before } }
            } finally { clear() }
        }
    }

    private suspend fun settle(target: Float, durationMillis: Int) {
        if (durationMillis <= 0) { progress = target; return }
        animate(progress, target, animationSpec = tween(durationMillis)) { value, _ -> progress = value }
    }

    private fun clear() { frame = null; progress = 0f }

    private suspend fun snapshot(): Bitmap? {
        val window = activity?.window ?: return null
        val region = bounds
        if (region.width < 1 || region.height < 1 || !window.decorView.isAttachedToWindow) return null
        val scale = minOf(1.0, sqrt(2_500_000.0 / (region.width * region.height)))
        val image = Bitmap.createBitmap((region.width * scale).roundToInt().coerceAtLeast(1),
            (region.height * scale).roundToInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        capturing = true
        withFrameNanos { }
        return try { suspendCancellableCoroutine { continuation ->
            try {
                PixelCopy.request(window, android.graphics.Rect(region.left.roundToInt(), region.top.roundToInt(),
                    region.right.roundToInt(), region.bottom.roundToInt()), image, { status ->
                    if (continuation.isActive) continuation.resume(image.takeIf { status == PixelCopy.SUCCESS })
                }, Handler(Looper.getMainLooper()))
            } catch (_: IllegalArgumentException) { if (continuation.isActive) continuation.resume(null) }
        } } finally { capturing = false }
    }
}

@Composable
internal fun EnginePageTurnOverlay(turn: EnginePageTurn, paper: Color) {
    // Remember calls must precede any conditional return, or the composition slot table desyncs.
    val visibility = rememberUpdatedState(1f - turn.progress)
    if (turn.capturing) return
    val image = turn.frame ?: return
    val progress = turn.progress
    if (progress <= 0.001f && !turn.dragging) return
    BoxWithConstraints(Modifier.fillMaxSize().clipToBounds()) {
        val width = constraints.maxWidth.toFloat()
        val height = constraints.maxHeight.toFloat()
        // The page that leaves uncovers the paper the reader is used to, never a white hologram.
        Box(Modifier.fillMaxSize().background(paper))
        val modifier = when (turn.style) {
            PageTurnStyle.CURL -> Modifier.readerPaperFold(visibility, turn.vertical, paper)
            PageTurnStyle.COVER, PageTurnStyle.SLIDE -> Modifier.graphicsLayer {
                if (turn.vertical) translationY = -turn.direction * height * progress
                else translationX = -turn.direction * width * progress
            }
        }
        Image(image.asImageBitmap(), null, Modifier.fillMaxSize().then(modifier), contentScale = ContentScale.FillBounds)
        if (turn.style != PageTurnStyle.CURL && progress > 0.001f) {
            val strength = (progress * 2f).coerceAtMost(1f) * .26f
            androidx.compose.foundation.Canvas(Modifier.fillMaxSize()) {
                val band = 26.dp.toPx()
                if (turn.vertical) {
                    val top = size.height * (1f - progress)
                    drawRect(androidx.compose.ui.graphics.Brush.verticalGradient(
                        listOf(Color.Black.copy(alpha = strength), Color.Transparent), startY = top, endY = top + band),
                        topLeft = androidx.compose.ui.geometry.Offset(0f, top),
                        size = androidx.compose.ui.geometry.Size(size.width, band))
                } else {
                    val left = size.width * (1f - progress)
                    drawRect(androidx.compose.ui.graphics.Brush.horizontalGradient(
                        listOf(Color.Black.copy(alpha = strength), Color.Transparent), startX = left, endX = left + band),
                        topLeft = androidx.compose.ui.geometry.Offset(left, 0f),
                        size = androidx.compose.ui.geometry.Size(band, size.height))
                }
            }
        }
    }
}
