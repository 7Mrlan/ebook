package com.eyue.reader.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Navigation veil for operations that must replace the WebView's document: a long-range slider
 * seek and a font switch. Both reflow the rendition and the toolkit serves a blank iframe while
 * the new document loads — which read as a dead white screen. The veil covers that window with
 * the reader's own paper and a quiet ink pulse, then fades out once the live position reports.
 * It is a transition, not a progress bar: there is nothing to measure, only a moment to bridge.
 */
@Composable
internal fun ReaderNavVeil(visible: Boolean, background: Color, foreground: Color, modifier: Modifier = Modifier) {
    // The veil is a full-screen overlay bridging a document swap, so it takes the overlay fade pair
    // (nothing but alpha: the paper behind it must never appear to shrink or travel). 减弱动效 /
    // 墨水屏下由 reducedOr 退化为 snap，时长一律不再手写。
    val motion = LocalAppMotionEnabled.current && !LocalAppEinkMode.current
    AnimatedVisibility(visible, modifier,
        enter = fadeIn(reducedOr(MotionTokens.overlayFade, motion)),
        exit = fadeOut(reducedOr(MotionTokens.overlayOut, motion))) {
        Box(Modifier.fillMaxSize().background(background), contentAlignment = Alignment.Center) {
            val ink = foreground
            val transition = rememberInfiniteTransition(label = "navVeil")
            val phase by transition.animateFloat(
                initialValue = 0f, targetValue = 1f,
                animationSpec = infiniteRepeatable(tween(1150, easing = LinearEasing), RepeatMode.Restart),
                label = "navVeilPhase",
            )
            Canvas(Modifier.size(64.dp).semantics { contentDescription = "正在跳转" }) {
                val radius = size.minDimension / 2f
                val dot = radius * .11f
                // Three ink beads on a slow circle; each breathes in turn so the eye reads one
                // continuous motion instead of a blinking indicator.
                repeat(3) { index ->
                    val local = (phase * 3f - index).mod(3f) / 3f
                    val alpha = (sin(PI * local)).toFloat().coerceIn(0f, 1f)
                    val angle = index * (2.0 * PI / 3.0) + phase * 2.0 * PI / 3.0
                    val position = Offset(
                        center.x + radius * .62f * cos(angle).toFloat(),
                        center.y + radius * .62f * sin(angle).toFloat())
                    drawCircle(ink.copy(alpha = .18f + .5f * alpha), dot * (0.8f + .5f * alpha), position)
                }
            }
        }
    }
}
