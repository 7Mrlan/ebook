package com.eyue.reader.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.progressSemantics
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt

internal fun readerSliderValue(value: Float, range: ClosedFloatingPointRange<Float>, step: Float): Float =
    (range.start + ((value.coerceIn(range) - range.start) / step).roundToInt() * step).coerceIn(range)

/**
 * One row per setting: label, −, track, +, value. The reading panel holds nine sliders, so a
 * separate label/value line above every track cost ~48dp each and pushed the rest off-screen.
 * A track tap does nothing. A deliberate horizontal drag previews locally and submits once on release.
 */
@Composable
internal fun ReaderAdjustableSlider(label: String, description: String, value: Float,
    range: ClosedFloatingPointRange<Float>, step: Float, onCommit: (Float) -> Unit,
    display: (Float) -> String, trailing: (@Composable () -> Unit)? = null) {
    // The pointer coroutine survives value updates. Its draft must keep the same state holder;
    // recreating it on commit leaves later drags writing into an invisible, retired holder.
    var draft by remember { mutableFloatStateOf(value.coerceIn(range)) }
    var dragging by remember { mutableStateOf(false) }
    val latestValue by rememberUpdatedState(value.coerceIn(range))
    val latestCommit by rememberUpdatedState(onCommit)
    LaunchedEffect(value, range) {
        if (!dragging) draft = value.coerceIn(range)
    }
    fun commit(proposed: Float) {
        val next = readerSliderValue(proposed, range, step)
        draft = next
        if (next != latestValue) latestCommit(next)
    }
    val color = MaterialTheme.colorScheme.primary
    val trackColor = MaterialTheme.colorScheme.outlineVariant
    Row(Modifier.fillMaxWidth().heightIn(min = 40.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.width(40.dp), fontSize = 12.sp, maxLines = 1,
            color = MaterialTheme.colorScheme.onSurface)
        ReaderSliderStep("−", "$description 减小", draft > range.start) {
            commit(draft - step)
        }
        Canvas(Modifier.weight(1f).height(40.dp)
            .progressSemantics(readerSliderValue(draft, range, step), range,
                (((range.endInclusive - range.start) / step).roundToInt() - 1).coerceAtLeast(0))
            .semantics {
                contentDescription = description
                setProgress { proposed -> commit(proposed); true }
            }.pointerInput(range, step) {
                var unrounded = latestValue
                detectHorizontalDragGestures(onDragStart = { dragging = true; unrounded = draft },
                    onHorizontalDrag = { change, amount ->
                        change.consume()
                        val padding = 10.dp.toPx()
                        unrounded = (unrounded + amount / (size.width - 2 * padding).coerceAtLeast(1f) *
                            (range.endInclusive - range.start)).coerceIn(range)
                        // Track the finger continuously; only the displayed number and final
                        // setting snap to steps. No persistence or reader reflow runs per pixel.
                        draft = unrounded
                    }, onDragEnd = {
                        dragging = false
                        commit(draft)
                    }, onDragCancel = { draft = latestValue; dragging = false })
            }) {
            val inset = 10.dp.toPx()
            val fraction = ((draft - range.start) / (range.endInclusive - range.start)).coerceIn(0f, 1f)
            val thumb = inset + (size.width - inset * 2).coerceAtLeast(0f) * fraction
            val thickness = 3.dp.toPx()
            drawLine(trackColor, Offset(inset, center.y), Offset(size.width - inset, center.y), thickness)
            drawLine(color, Offset(inset, center.y), Offset(thumb, center.y), thickness)
            drawCircle(color, 7.dp.toPx(), Offset(thumb, center.y))
        }
        ReaderSliderStep("+", "$description 增大", draft < range.endInclusive) {
            commit(draft + step)
        }
        Text(display(readerSliderValue(draft, range, step)), Modifier.width(if (trailing == null) 38.dp else 32.dp), fontSize = 11.sp,
            textAlign = TextAlign.End, color = color, fontWeight = FontWeight.SemiBold, maxLines = 1)
        trailing?.invoke()
    }
}

@Composable
private fun ReaderSliderStep(glyph: String, description: String, enabled: Boolean, onClick: () -> Unit) {
    // Merged semantics keep the label and the click action on one node for both touch and TalkBack.
    Box(Modifier.size(width = 30.dp, height = 40.dp)
        .semantics(mergeDescendants = true) { contentDescription = description }
        .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center) {
        Text(glyph, fontSize = 17.sp,
            color = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.outlineVariant)
    }
}
