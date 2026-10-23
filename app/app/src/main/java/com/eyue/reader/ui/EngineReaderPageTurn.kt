package com.eyue.reader.ui

import android.app.Activity
import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.view.PixelCopy
import androidx.compose.animation.core.Animatable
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
import com.eyue.reader.data.PageTurnStyle
import com.eyue.reader.engine.ReaderSession
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.coroutines.resume
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** A transient viewport image animates over one live rendition; no second WebView or publication is opened. */
@Stable
internal class EnginePageTurn(private val activity: Activity?) {
    var bounds: Rect = Rect.Zero
    var frame by mutableStateOf<Bitmap?>(null)
        private set
    var incoming by mutableStateOf<Bitmap?>(null)
        private set
    var direction by mutableIntStateOf(1)
        private set
    var style by mutableStateOf(PageTurnStyle.SLIDE)
        private set
    var vertical by mutableStateOf(false)
        private set
    var capturing by mutableStateOf(false)
        private set
    val amount = Animatable(0f)
    private val lock = Mutex()

    suspend fun turn(session: ReaderSession, forward: Boolean, turnStyle: PageTurnStyle, isVertical: Boolean, animate: Boolean) {
        if (lock.isLocked) return
        lock.withLock {
            direction = if (forward) 1 else -1; style = turnStyle; vertical = isVertical
            val before = session.location.value
            // PixelCopy captures AndroidView/WebView pixels too, unlike Compose-only graphics recording.
            frame = if (animate) snapshot() else null
            try {
                amount.snapTo(0f)
                if (forward) session.next() else session.previous()
                if (frame == null) return
                val changed = withTimeoutOrNull(1800) { session.location.first { it != null && it != before } }
                if (changed == null) return
                withFrameNanos { }; withFrameNanos { }
                if (turnStyle == PageTurnStyle.CURL && !forward) incoming = snapshot()
                amount.animateTo(1f, tween(if (turnStyle == PageTurnStyle.CURL) 300 else 180))
            } finally {
                // Compose may still draw the previous frame until the next frame; let GC own bitmap reclamation.
                frame = null; incoming = null
            }
        }
    }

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

    fun liveModifier(): Modifier = Modifier.graphicsLayer {
        if (frame != null && style == PageTurnStyle.SLIDE && !capturing) {
            if (vertical) translationY = direction * size.height * (1f - amount.value)
            else translationX = direction * size.width * (1f - amount.value)
        }
    }
}

@Composable
internal fun EnginePageTurnOverlay(turn: EnginePageTurn, paper: Color) {
    if (turn.capturing) return
    val image = turn.frame ?: return
    val fraction = turn.amount.asState()
    BoxWithConstraints(Modifier.fillMaxSize().clipToBounds()) {
        val width = constraints.maxWidth.toFloat()
        val height = constraints.maxHeight.toFloat()
        val modifier = when (turn.style) {
            PageTurnStyle.CURL -> if (turn.direction > 0) Modifier.readerPaperFold(derivedStateOf { 1f - fraction.value }, turn.vertical, paper) else Modifier
            PageTurnStyle.COVER, PageTurnStyle.SLIDE -> Modifier.graphicsLayer {
                if (turn.vertical) translationY = -turn.direction * height * fraction.value
                else translationX = -turn.direction * width * fraction.value
            }
        }
        Image(image.asImageBitmap(), null, Modifier.fillMaxSize().then(modifier), contentScale = ContentScale.FillBounds)
        if (turn.style == PageTurnStyle.CURL && turn.direction < 0) turn.incoming?.let {
            Image(it.asImageBitmap(), null, Modifier.fillMaxSize().readerPaperFold(fraction, turn.vertical, paper), contentScale = ContentScale.FillBounds)
        }
    }
}
