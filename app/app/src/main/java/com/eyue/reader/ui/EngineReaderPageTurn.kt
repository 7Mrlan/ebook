package com.eyue.reader.ui

import android.app.Activity
import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.view.PixelCopy
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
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
 * The outgoing page as a viewport image over one live rendition.
 *
 * Two ordering rules make the turn silent: the snapshot is taken *before* the navigation starts, so the
 * image is always the page the reader is leaving, and the image stays put until the session reports that
 * the next page is laid out. Only then does the exit animation run over the already painted page.
 *
 * Earlier versions animated first and waited afterwards. Whenever the WebView needed longer than the
 * animation, the paper underneath the moving image was visible: a blank flash between two pages, and a
 * page edge that seemed to slide away on its own. Nothing is revealed here that is not the real next
 * page, so a slow navigation shows the previous page for a few more frames instead of a gap.
 */
@Stable
internal class EnginePageTurn(private val activity: Activity?, private val scope: CoroutineScope) {
    var bounds: Rect = Rect.Zero
    var frame by mutableStateOf<PageFrame?>(null)
        private set
    var direction by mutableIntStateOf(1)
        private set
    var style by mutableStateOf(PageTurnStyle.DIRECT)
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
    /** A tap/volume turn holds the image while its navigation lands, exactly like an open drag. */
    var pressing by mutableStateOf(false)
        private set
    private val lock = Mutex()
    private var turnInFlight: Job? = null
    private var target = 0f
    /** Owned by this session; only ever written while no turn is displaying it. */
    private var buffer: Bitmap? = null
    /** The next page has reported a position and had a frame to paint; only then may it be uncovered. */
    private var ready = false

    /**
     * Starts a turn from a swipe: capture the page being left, then navigate. The capture must finish
     * before the navigation, or a fast WebView would be photographed after it changed pages.
     *
     * Synchronous on purpose: the release of a fast flick arrives in the same frame as its start, and
     * an [endDrag] that ran before this coroutine was dispatched would settle a turn that then began.
     * A gesture that arrives while the previous turn still settles is refused instead of queued; two
     * navigations on one rendition would interleave and the second image would be the wrong page.
     */
    fun beginDrag(session: ReaderSession, forward: Boolean, turnStyle: PageTurnStyle,
                  isVertical: Boolean, animate: Boolean) {
        if (dragging || lock.isLocked || turnInFlight?.isActive == true) return
        // A vertical turn has no horizontal leading edge to fold; the fold is a single-page,
        // horizontal style only, so it degrades to a plain slide instead of folding the top/bottom.
        style = if (isVertical && turnStyle == PageTurnStyle.FOLD) PageTurnStyle.DIRECT else turnStyle
        vertical = isVertical
        direction = if (forward) 1 else -1
        progress = 0f
        target = 0f
        ready = false
        dragging = true
        turnInFlight = scope.launch {
            frame = if (animate) snapshot() else null
            // The captured page must be composed over the viewport before the WebView changes, or the
            // first frame of the new page shows before the old one starts moving.
            if (frame != null) withFrameNanos { }
            val before = session.location.value
            try {
                if (forward) session.next() else session.previous()
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { }
            // A position means the navigator moved; two frames mean it also composed. Both are required
            // before the image may leave, or the area it uncovers would still show the page being left.
            withTimeoutOrNull(READY_TIMEOUT_MILLIS) { session.location.first { it != null && it != before } }
            withFrameNanos { }
            withFrameNanos { }
            ready = true
            // The finger may still be down, waiting for the page it just revealed.
            if (dragging) progress = target
        }
    }

    /**
     * The image follows the finger 1:1, but not before the page under it is the new one.
     *
     * The direction belongs to the navigation that was already issued; a finger that reverses mid-drag
     * must not flip the image to the other edge, because the page underneath is only the one the turn
     * navigated to.
     */
    fun drag(fraction: Float) {
        if (!dragging) return
        target = abs(fraction).coerceIn(0f, 1f)
        progress = if (ready) target else 0f
    }

    /** Settles whatever the gesture started. Cancellation still finishes the turn: the navigation was
     *  already issued, and an image parked mid-flight would keep covering the reader. */
    suspend fun endDrag(animateExit: Boolean = true) {
        // Settling while another turn still holds the lock must not clear that turn's image.
        if (!dragging) { if (!lock.isLocked && turnInFlight?.isActive != true) clear(); return }
        dragging = false
        if (!animateExit) { clear(); return }
        lock.withLock {
            try {
                turnInFlight?.join()
                val deadline = System.nanoTime() + READY_TIMEOUT_MILLIS * 1_000_000
                while (!ready && System.nanoTime() < deadline) delay(4)
                if (frame != null && progress < 1f) {
                    animate(progress, 1f, animationSpec = tween(exitMillis(style))) { value, _ -> progress = value }
                }
            } finally { turnInFlight = null; clear() }
        }
    }

    /** The reader is leaving: drop the image at once, without cancelling a navigation already issued. */
    fun abandon() { dragging = false; pressing = false; turnInFlight = null; clear(); buffer = null }

    /** Volume keys and tap zones have no drag phase: capture, navigate, then slide the old page out. */
    suspend fun press(session: ReaderSession, forward: Boolean, turnStyle: PageTurnStyle,
                      isVertical: Boolean, animateTurn: Boolean) {
        if (dragging || lock.isLocked || turnInFlight?.isActive == true) return
        lock.withLock {
            try {
                direction = if (forward) 1 else -1
                style = if (isVertical && turnStyle == PageTurnStyle.FOLD) PageTurnStyle.DIRECT else turnStyle
                vertical = isVertical
                val before = session.location.value
                if (animateTurn) frame = snapshot()
                progress = 0f
                if (frame == null) {
                    try { if (forward) session.next() else session.previous() } catch (cancelled: CancellationException) { throw cancelled }
                    catch (_: Exception) { }
                    return
                }
                // Take the viewport before navigating: the captured page must be on screen while the
                // WebView repaints, or the new page shows for a frame and the old one slides back in.
                pressing = true
                withFrameNanos { }
                withFrameNanos { }
                val navigation = scope.launch {
                    try { if (forward) session.next() else session.previous() } catch (cancelled: CancellationException) { throw cancelled }
                    catch (_: Exception) { }
                }
                navigation.join()
                withTimeoutOrNull(READY_TIMEOUT_MILLIS) { session.location.first { it != null && it != before } }
                withFrameNanos { }
                withFrameNanos { }
                animate(0f, 1f, animationSpec = tween(exitMillis(turnStyle))) { value, _ ->
                    progress = value
                }
            } finally { pressing = false; clear() }
        }
    }

    private fun clear() { frame = null; progress = 0f; target = 0f; ready = false }

    private suspend fun snapshot(): PageFrame? {
        val window = activity?.window ?: return null
        val region = bounds
        if (region.width < 1 || region.height < 1 || !window.decorView.isAttachedToWindow) return null
        val scale = minOf(1.0, sqrt(SNAPSHOT_PIXELS / (region.width * region.height)))
        val width = (region.width * scale).roundToInt().coerceAtLeast(1)
        val height = (region.height * scale).roundToInt().coerceAtLeast(1)
        // One viewport-sized buffer for the whole session. A full-page ARGB bitmap is ~10 MB, and
        // allocating one per turn made continuous paging collect garbage every few pages.
        val image = buffer?.takeIf { it.width == width && it.height == height && !it.isRecycled }
            ?: Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).also { buffer = it }
        capturing = true
        withFrameNanos { }
        return try { suspendCancellableCoroutine { continuation ->
            try {
                PixelCopy.request(window, android.graphics.Rect(region.left.roundToInt(), region.top.roundToInt(),
                    region.right.roundToInt(), region.bottom.roundToInt()), image, { status ->
                    // A fresh wrapper per capture: the bitmap buffer itself is reused, so the state
                    // would otherwise compare equal and the overlay would keep painting old pixels.
                    if (continuation.isActive) continuation.resume(PageFrame(image).takeIf { status == PixelCopy.SUCCESS })
                }, Handler(Looper.getMainLooper()))
            } catch (_: IllegalArgumentException) { if (continuation.isActive) continuation.resume(null) }
        } } finally { capturing = false }
    }

    private companion object {
        // One duration per style; a turn runs the same number of milliseconds in both directions.
        fun exitMillis(style: PageTurnStyle): Int = when (style) {
            PageTurnStyle.DIRECT -> 120
            PageTurnStyle.PARALLAX -> 140
            PageTurnStyle.FOLD -> 260
        }
        const val READY_TIMEOUT_MILLIS = 800L
        const val SNAPSHOT_PIXELS = 2_500_000.0
    }
}

/** One captured page. The pixels live in [EnginePageTurn]'s reusable buffer, the identity is per turn. */
internal class PageFrame(val bitmap: Bitmap)

@Composable
internal fun EnginePageTurnOverlay(turn: EnginePageTurn, paper: Color) {
    // Remember calls must precede any conditional return, or the composition slot table desyncs.
    val visibility = rememberUpdatedState(1f - turn.progress)
    if (turn.capturing) return
    val image = turn.frame ?: return
    val progress = turn.progress
    if (progress <= 0.001f && !turn.dragging && !turn.pressing) return
    BoxWithConstraints(Modifier.fillMaxSize().clipToBounds()) {
        val width = constraints.maxWidth.toFloat()
        val height = constraints.maxHeight.toFloat()
        // No opaque sheet under the image: whatever the image uncovers is the live page the turn has
        // already navigated to. Covering the viewport here is what produced the blank paper flash.
        val modifier = when (turn.style) {
            // The sheet leaves the viewport while its leading edge folds, exactly like the text path.
            PageTurnStyle.FOLD -> Modifier.graphicsLayer {
                if (turn.vertical) translationY = -turn.direction * height * progress
                else translationX = -turn.direction * width * progress
            }.then(Modifier.readerPaperFold(visibility, turn.vertical, paper))
            PageTurnStyle.DIRECT, PageTurnStyle.PARALLAX -> Modifier.graphicsLayer {
                if (turn.vertical) translationY = -turn.direction * height * progress
                else translationX = -turn.direction * width * progress
            }
        }
        Image(image.bitmap.asImageBitmap(), null, Modifier.fillMaxSize().then(modifier), contentScale = ContentScale.FillBounds)
        // Only the parallax cue carries a leading-edge shadow; a direct slide stays shadow-free.
        if (turn.style == PageTurnStyle.PARALLAX && progress > 0.001f) {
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
