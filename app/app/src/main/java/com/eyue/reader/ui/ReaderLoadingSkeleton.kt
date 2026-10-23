package com.eyue.reader.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.unit.dp

/**
 * The reader's loading state, drawn as the page it is about to become.
 *
 * A bare background reads as a broken app even when it lasts half a second, so the wait shows the
 * page's own anatomy — heading, text lines at the chosen margins — in the user's paper color. A slow
 * sheen walks the lines once per cycle; on e-ink or with motion off the frame is still, which an
 * e-ink panel renders without a refresh storm.
 */
@Composable
internal fun ReaderLoadingSkeleton(
    background: Color,
    foreground: Color,
    marginLeft: Float,
    marginRight: Float,
    marginTop: Float,
    marginBottom: Float,
    motion: Boolean,
    modifier: Modifier = Modifier,
) {
    val shift by if (motion) {
        val transition = rememberInfiniteTransition(label = "readerSkeleton")
        transition.animateFloat(
            initialValue = 0f, targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(1250, easing = LinearEasing), RepeatMode.Restart),
            label = "readerSkeletonShift",
        )
    } else {
        androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(0.35f) }
    }

    Canvas(modifier
        .fillMaxSize()
        .background(background)
        .padding(start = marginLeft.coerceIn(0f, 160f).dp, end = marginRight.coerceIn(0f, 160f).dp,
            top = marginTop.coerceIn(0f, 160f).dp, bottom = marginBottom.coerceIn(0f, 160f).dp)) {
        drawSkeleton(foreground, shift)
    }
}

private fun DrawScope.drawSkeleton(foreground: Color, shift: Float) {
    val line = 12.dp.toPx()
    val gap = 11.dp.toPx()
    val heading = 17.dp.toPx()
    val radius = CornerRadius(line / 2f)
    val base = foreground.copy(alpha = .10f)
    val sheen = foreground.copy(alpha = .16f)
    val widths = listOf(.44f, .98f, 1f, .95f, 1f, .9f, 1f, .97f, .86f, 1f, .92f, .58f)

    val band = size.width * .55f
    val sweep = -band + shift * (size.width + band)

    fun sheenBrush(top: Float): Brush = Brush.linearGradient(
        listOf(Color.Transparent, sheen, Color.Transparent),
        start = Offset(sweep, top), end = Offset(sweep + band, top + line * 1.4f))

    // Heading: shorter, slightly heavier block where the chapter title will sit.
    val headingWidth = size.width * .5f
    drawRoundRect(base, Offset(0f, 0f), Size(headingWidth, heading), radius)
    if (sheen.alpha > 0f) drawRoundRect(sheenBrush(0f), Offset(0f, 0f), Size(headingWidth, heading), radius)

    // Body lines keep the same rhythm as paginated text, so the swap to real content feels continuous.
    var y = heading + gap * 2.2f
    var index = 0
    while (y + line <= size.height) {
        val width = size.width * widths[index % widths.size]
        drawRoundRect(base, Offset(0f, y), Size(width, line), radius)
        if (sheen.alpha > 0f) drawRoundRect(sheenBrush(y), Offset(0f, y), Size(width, line), radius)
        y += line + gap
        index++
    }
}
