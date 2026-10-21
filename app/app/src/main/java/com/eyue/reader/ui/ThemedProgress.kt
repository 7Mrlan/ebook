@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
package com.eyue.reader.ui

import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.progressSemantics
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.eyue.reader.data.AppSkin
import kotlin.math.roundToInt

@Composable internal fun BookProgressTrack(progress: Float, modifier: Modifier = Modifier, detailed: Boolean = false) {
    val skin = LocalAppSkin.current
    val color = MaterialTheme.colorScheme.primary
    val track = MaterialTheme.colorScheme.outlineVariant
    val fraction = progress.takeIf(Float::isFinite)?.coerceIn(0f, 1f) ?: 0f
    Canvas(modifier.fillMaxWidth().height(14.dp).progressSemantics(fraction)) {
        progressRail(fraction, skin, color, track, detents = detailed)
        if (detailed) {
            val radius = 5.dp.toPx()
            val x = (size.width * fraction).coerceIn(radius, maxOf(radius, size.width - radius))
            val y = size.height / 2
            if (skin == AppSkin.EDITORIAL) {
                drawRoundRect(color, Offset(x - radius, y - radius), Size(radius * 2, radius * 2), CornerRadius(3.dp.toPx()))
            } else {
                val side = 9.dp.toPx()
                val face = if (skin == AppSkin.TOON) Color(0xFFFFB8C7) else Color(0xFFB7E6C3)
                drawRoundRect(face, Offset(x - side, y - side), Size(side * 2, side * 2), CornerRadius(if (skin == AppSkin.TOON) side else 0f))
                val ink = if (skin == AppSkin.TOON) Color(0xFF302945) else Color(0xFF25334B)
                drawCircle(ink, .8.dp.toPx(), Offset(x - side * .35f, y - side * .18f))
                drawCircle(ink, .8.dp.toPx(), Offset(x + side * .35f, y - side * .18f))
                drawLine(ink, Offset(x - side * .2f, y + side * .35f), Offset(x + side * .2f, y + side * .35f), 1.dp.toPx())
            }
        }
    }
}

@Composable internal fun ReaderProgressSlider(value: Float, onValueChange: (Float) -> Unit, onValueChangeFinished: () -> Unit,
    modifier: Modifier = Modifier, valueRange: ClosedFloatingPointRange<Float> = 0f..1f, steps: Int = 0, enabled: Boolean = true) {
    val skin = LocalAppSkin.current
    val motion = LocalAppMotionEnabled.current
    val colors = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    val dragged by interaction.collectIsDraggedAsState()
    val pressed by interaction.collectIsPressedAsState()
    val active = enabled && (dragged || pressed)
    val scale by animateFloatAsState(if (active) 1.12f else 1f,
        if (motion) spring(dampingRatio = .66f, stiffness = 700f) else snap(), label = "progress-thumb")
    val tipAlpha by animateFloatAsState(if (active) 1f else 0f,
        if (motion) tween(120) else snap(), label = "progress-tip")
    val safeValue = value.takeIf(Float::isFinite)?.coerceIn(valueRange) ?: valueRange.start
    val latestValue by rememberUpdatedState(safeValue)
    val fraction = ((safeValue - valueRange.start) / (valueRange.endInclusive - valueRange.start)).coerceIn(0f, 1f)
    Slider(value = safeValue, onValueChange = onValueChange, onValueChangeFinished = onValueChangeFinished,
        modifier = modifier.heightIn(min = 56.dp), enabled = enabled, valueRange = valueRange, steps = steps, interactionSource = interaction,
        thumb = {
            Box(Modifier.width(28.dp).height(56.dp), contentAlignment = Alignment.Center) {
                Canvas(Modifier.size(24.dp).graphicsLayer { scaleX = scale; scaleY = scale }) {
                    val outline = colors.primary.copy(alpha = if (enabled) 1f else .4f)
                    when (skin) {
                        AppSkin.EDITORIAL -> {
                            drawRoundRect(colors.surface, cornerRadius = CornerRadius(7.dp.toPx()))
                            drawRoundRect(outline, cornerRadius = CornerRadius(7.dp.toPx()), style = Stroke(1.dp.toPx()))
                            drawRoundRect(outline, topLeft = Offset(size.width * .43f, size.height * .27f),
                                size = Size(size.width * .14f, size.height * .46f), cornerRadius = CornerRadius(2.dp.toPx()))
                        }
                        AppSkin.TOON -> {
                            drawRoundRect(Color(0xFFFFB8C7), cornerRadius = CornerRadius(size.width * .48f))
                            drawRoundRect(colors.onSurface, cornerRadius = CornerRadius(size.width * .48f), style = Stroke(1.2.dp.toPx()))
                            drawCircle(Color(0xFF302945), 1.dp.toPx(), Offset(size.width * .34f, size.height * .42f))
                            drawCircle(Color(0xFF302945), 1.dp.toPx(), Offset(size.width * .66f, size.height * .42f))
                            drawArc(Color(0xFF302945), 10f, 160f, false, Offset(size.width * .39f, size.height * .48f),
                                Size(size.width * .23f, size.height * .18f), style = Stroke(1.dp.toPx()))
                        }
                        AppSkin.PIXEL -> {
                            val u = size.width / 8
                            drawRect(Color(0xFFB7E6C3), Offset(u, 0f), Size(u * 6, u * 8))
                            drawRect(Color(0xFFB7E6C3), Offset(0f, u), Size(u * 8, u * 6))
                            drawRect(Color(0xFF25334B), Offset(u * 2, u * 2), Size(u, u))
                            drawRect(Color(0xFF25334B), Offset(u * 5, u * 2), Size(u, u))
                            drawRect(Color(0xFF25334B), Offset(u * 3, u * 5), Size(u * 2, u))
                        }
                    }
                }
                Text("${(fraction * 100).roundToInt()}%", Modifier.align(Alignment.TopCenter).requiredWidth(46.dp)
                    .graphicsLayer { alpha = tipAlpha }.background(colors.inverseSurface, appShape(5.dp)).padding(vertical = 2.dp),
                    color = colors.inverseOnSurface, fontSize = 10.sp, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            }
        },
        track = {
            Canvas(Modifier.fillMaxWidth().height(24.dp)) {
                val f = ((latestValue - valueRange.start) / (valueRange.endInclusive - valueRange.start)).coerceIn(0f, 1f)
                progressRail(f, skin, colors.primary.copy(alpha = if (enabled) 1f else .4f), colors.outlineVariant, detents = true)
            }
        })
}

private fun DrawScope.progressRail(fraction: Float, skin: AppSkin, color: Color, track: Color, detents: Boolean) {
    val middle = size.height / 2
    val rtl = layoutDirection == LayoutDirection.Rtl
    val start = if (rtl) size.width else 0f
    val end = if (rtl) size.width * (1 - fraction) else size.width * fraction
    if (skin == AppSkin.PIXEL) {
        val step = 8.dp.toPx()
        var x = 0f
        while (x < size.width) {
            val passed = if (rtl) x >= end else x < end
            drawRect(if (passed) color else track, Offset(x, middle - 2.dp.toPx()), Size(minOf(6.dp.toPx(), size.width - x), 4.dp.toPx()))
            x += step
        }
    } else {
        val stroke = if (skin == AppSkin.TOON) 4.dp.toPx() else 2.dp.toPx()
        drawLine(track, Offset(0f, middle), Offset(size.width, middle), stroke, StrokeCap.Round)
        drawLine(color, Offset(start, middle), Offset(end, middle), stroke, StrokeCap.Round)
    }
    if (detents) repeat(25) { i ->
        val x = size.width * i / 24
        val length = if (i % 4 == 0) 10.dp.toPx() else 5.dp.toPx()
        val passed = if (rtl) x >= end else x <= end
        drawLine((if (passed) color else track).copy(alpha = .8f), Offset(x, middle - length / 2),
            Offset(x, middle + length / 2), 1.dp.toPx())
    }
}
