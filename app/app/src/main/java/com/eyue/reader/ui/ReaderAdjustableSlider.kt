package com.eyue.reader.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt

internal fun readerSliderValue(value: Float, range: ClosedFloatingPointRange<Float>, step: Float): Float =
    (range.start + ((value.coerceIn(range) - range.start) / step).roundToInt() * step).coerceIn(range)

/**
 * 一行滑杆：标签与当前值在上，轨道占满整行。阅读面板里有九条滑杆，
 * 旧的"标签 + − + 轨道 + + + 数值"五个元素挤在一行，轨道只剩中间一小段；
 * 现在把步进按钮去掉，改用整行拖动与点击定位，数值放在标签右侧。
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
    val thumbFill = MaterialTheme.colorScheme.surface
    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(label, Modifier.weight(1f), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurface, maxLines = 1)
            Text(display(readerSliderValue(draft, range, step)), fontSize = 11.5.sp,
                color = color, fontWeight = FontWeight.SemiBold, maxLines = 1)
            trailing?.invoke()
        }
        Canvas(Modifier.fillMaxWidth().height(34.dp)
            .progressSemantics(readerSliderValue(draft, range, step), range,
                (((range.endInclusive - range.start) / step).roundToInt() - 1).coerceAtLeast(0))
            .semantics {
                contentDescription = description
                setProgress { proposed -> commit(proposed); true }
            }
            .pointerInput(range, step) {
                fun setFromX(x: Float) {
                    val inset = 10.dp.toPx()
                    val usable = (size.width - inset * 2f).coerceAtLeast(1f)
                    val fraction = ((x - inset) / usable).coerceIn(0f, 1f)
                    commit(range.start + fraction * (range.endInclusive - range.start))
                }
                detectTapGestures { setFromX(it.x) }
            }
            .pointerInput(range, step) {
                var unrounded = latestValue
                detectHorizontalDragGestures(onDragStart = { dragging = true; unrounded = draft },
                    onHorizontalDrag = { change, amount ->
                        change.consume()
                        val inset = 10.dp.toPx()
                        unrounded = (unrounded + amount / (size.width - 2 * inset).coerceAtLeast(1f) *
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
            val thumbX = inset + (size.width - inset * 2f).coerceAtLeast(0f) * fraction
            val cy = size.height / 2f
            val thickness = 5.dp.toPx()
            val radius = thickness / 2f
            drawRoundRect(trackColor, Offset(inset, cy - radius), Size(size.width - inset * 2f, thickness),
                CornerRadius(radius, radius))
            if (thumbX > inset + .5f) drawRoundRect(color, Offset(inset, cy - radius),
                Size(thumbX - inset, thickness), CornerRadius(radius, radius))
            val thumbR = 8.dp.toPx()
            drawCircle(thumbFill, thumbR, Offset(thumbX, cy))
            drawCircle(color, thumbR, Offset(thumbX, cy), style = androidx.compose.ui.graphics.drawscope.Stroke(2.dp.toPx()))
        }
    }
}
