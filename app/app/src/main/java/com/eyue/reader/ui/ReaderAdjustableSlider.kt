package com.eyue.reader.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.widthIn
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
 * 一行滑杆：标签、轨道、数值同一行。阅读面板里有九条滑杆，必须和「字体」这类选项行
 * 共用同一条左侧标签列（[ReaderLabelColumn]），否则滑杆标签从 0 开始、选项标签从
 * 44dp 开始，整块排版看着是歪的。
 *
 * 拖动与点击定位都作用在整条轨道上，不设步进按钮；数值固定右对齐，长度变化不会让轨道跳动。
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
    Row(Modifier.fillMaxWidth().heightIn(min = 40.dp).padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically) {
        ReaderLabelColumn { Text(label, fontSize = 11.5.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1) }
        Canvas(Modifier.weight(1f).height(34.dp)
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
        Text(display(readerSliderValue(draft, range, step)), Modifier.widthIn(min = 34.dp).padding(start = 8.dp),
            fontSize = 11.5.sp, color = color, fontWeight = FontWeight.SemiBold, maxLines = 1,
            textAlign = androidx.compose.ui.text.style.TextAlign.End)
        trailing?.invoke()
    }
}
