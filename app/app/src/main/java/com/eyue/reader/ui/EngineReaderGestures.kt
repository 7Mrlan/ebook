package com.eyue.reader.ui

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.unit.dp
import kotlin.math.abs

/** Initial-pass interception only after a short one-finger drag; long selection and pinch stay with the engine. */
internal suspend fun PointerInputScope.readerEnginePageGestures(vertical: Boolean, onTurn: (Boolean) -> Unit) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        val threshold = (if (vertical) size.height else size.width).times(.08f).coerceIn(24.dp.toPx(), 48.dp.toPx())
        var dragging = false
        var canceled = false
        var distance = 0f
        do {
            val event = awaitPointerEvent(PointerEventPass.Initial)
            if (event.changes.count { it.pressed } > 1) canceled = true
            val change = event.changes.firstOrNull { it.id == down.id } ?: break
            val elapsed = change.uptimeMillis - down.uptimeMillis
            val delta = change.position - down.position
            val primary = if (vertical) delta.y else delta.x
            val cross = if (vertical) delta.x else delta.y
            if (!dragging && elapsed >= viewConfiguration.longPressTimeoutMillis) canceled = true
            if (!canceled && !dragging && abs(primary) > threshold && abs(primary) > abs(cross) * 1.3f) dragging = true
            if (dragging && !canceled) { distance = primary; change.consume() }
            if (!change.pressed) {
                if (dragging && !canceled && abs(distance) >= threshold) onTurn(distance < 0)
                break
            }
        } while (event.changes.any { it.pressed })
    }
}
