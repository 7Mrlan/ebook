package com.eyue.reader.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.eyue.reader.R
import kotlinx.coroutines.launch

/** The blade's own orientation: the artwork points left, so every direction is a turn of it. */
internal enum class SwordDirection(val degrees: Float) {
    Left(0f), Up(90f), Right(180f), Down(270f),
}

/**
 * One sword for every directional affordance in the app. The artwork keeps the reader's approved
 * duotone (mint blade, slate outline, coral pommel), so it is not tintable per call site; the
 * surface colour decides which of the two drawables stays legible instead.
 *
 * Changing direction turns the blade the short way round and drags a thin jade sweep behind it.
 * A first composition has no previous direction, so opening a screen never plays the sweep.
 */
@Composable
internal fun SwordArrow(
    direction: SwordDirection,
    modifier: Modifier = Modifier,
    contentDescription: String? = null,
    // What the glyph is drawn on is the ink the container already chose for itself, so a coloured
    // top bar or a tonal button picks the right artwork without every call site guessing.
    dark: Boolean = !LocalContentColor.current.luminanceIsDark(),
    size: Dp = 20.dp,
    enabledAlpha: Float = 1f,
    // Rows that expand on their own (the current part of a TOC) must not turn during first layout.
    animate: Boolean = true,
) {
    val motion = LocalAppMotionEnabled.current && !LocalAppEinkMode.current
    val rotation = remember { Animatable(direction.degrees) }
    val sweep = remember { Animatable(0f) }
    var arcFrom by remember { mutableFloatStateOf(direction.degrees) }
    var arcSweep by remember { mutableFloatStateOf(0f) }
    var started by remember { mutableStateOf(false) }
    LaunchedEffect(direction) {
        if (!started) { started = true; rotation.snapTo(direction.degrees); return@LaunchedEffect }
        val delta = shortestTurn(rotation.value, direction.degrees)
        if (!animate || !motion) { rotation.snapTo(rotation.value + delta); sweep.snapTo(0f); return@LaunchedEffect }
        // The arc is the sector the blade actually crossed, not a fixed decoration.
        arcFrom = rotation.value
        arcSweep = delta
        launch { sweep.snapTo(1f); sweep.animateTo(0f, tween(320, easing = LinearEasing)) }
        rotation.animateTo(rotation.value + delta,
            tween(240, easing = CubicBezierEasing(.34f, 1.28f, .64f, 1f)))
        // Keep the animated angle bounded; repeated toggles would otherwise accumulate turns.
        rotation.snapTo(rotation.value % 360f)
    }
    val jade = if (dark) Color(0xFF79DFCA) else Color(0xFF087965)
    Box(modifier.size(size), contentAlignment = Alignment.Center) {
        Canvas(Modifier.matchParentSize()) {
            val alpha = sweep.value * .35f * enabledAlpha
            if (alpha > .01f) {
                val radius = (this.size.minDimension / 2f - 1.5.dp.toPx()).coerceAtLeast(0f)
                drawArc(
                    color = jade.copy(alpha = alpha),
                    startAngle = arcFrom,
                    sweepAngle = arcSweep,
                    useCenter = false,
                    topLeft = Offset(this.size.width / 2f - radius, this.size.height / 2f - radius),
                    size = Size(radius * 2f, radius * 2f),
                    style = Stroke(width = 1.dp.toPx(), cap = StrokeCap.Round),
                )
            }
        }
        Image(
            painter = painterResource(if (dark) R.drawable.reader_search_sword_dark else R.drawable.reader_search_sword_light),
            contentDescription = contentDescription,
            modifier = Modifier.matchParentSize().graphicsLayer {
                rotationZ = rotation.value
                alpha = enabledAlpha
            },
        )
    }
}

/** Shortest signed turn, drawn from (-180, 180]; a 180° tie always turns the same way. */
private fun shortestTurn(from: Float, to: Float): Float = ((to - from) % 360f + 540f) % 360f - 180f

/** Light surfaces need the dark-stroke artwork and vice versa. */
internal fun Color.luminanceIsDark(): Boolean =
    (0.299f * red + 0.587f * green + 0.114f * blue) < 0.5f
