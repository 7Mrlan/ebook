package com.eyue.reader.ui

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerInputScope
import kotlin.math.abs

/**
 * Swipe paging that follows the finger.
 *
 * The previous detector only reported a turn on release, after a hard 8% threshold and a 500 ms
 * long-press veto, so slow or short swipes did nothing and read as dropped touches. Here the drag is
 * reported from the first few pixels, a stationary long press still yields to text selection, and the
 * release decides between committing (distance or fling) and springing back.
 */
internal suspend fun PointerInputScope.readerEnginePageGestures(
    vertical: Boolean,
    onStart: () -> Unit,
    onDrag: (fraction: Float) -> Unit,
    onRelease: (fraction: Float, velocity: Float) -> Unit,
    onCancel: () -> Unit,
) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        val extent = (if (vertical) size.height else size.width).toFloat().coerceAtLeast(1f)
        val slop = viewConfiguration.touchSlop * 2f
        var dragging = false
        var settled = false
        var canceled = false
        var distance = 0f
        var lastPosition = down.position
        var lastTime = down.uptimeMillis
        var velocity = 0f
        do {
            val event = awaitPointerEvent(PointerEventPass.Initial)
            if (event.changes.count { it.pressed } > 1) canceled = true
            val change = event.changes.firstOrNull { it.id == down.id } ?: break
            val delta = change.position - down.position
            val primary = if (vertical) delta.y else delta.x
            val cross = if (vertical) delta.x else delta.y
            if (!dragging && !canceled) {
                // A finger that stays put is selecting text; one that leaves the slop box is a swipe.
                if (abs(primary) > slop && abs(primary) > abs(cross)) {
                    dragging = true
                    distance = primary
                    onStart()
                } else if (change.uptimeMillis - down.uptimeMillis >= viewConfiguration.longPressTimeoutMillis &&
                    abs(primary) < slop && abs(cross) < slop) canceled = true
            }
            if (dragging && !canceled) {
                val elapsed = (change.uptimeMillis - lastTime).coerceAtLeast(1L)
                velocity = 0.85f * velocity + 0.15f * ((change.position - lastPosition).let { if (vertical) it.y else it.x } * 1000f / elapsed)
                lastPosition = change.position
                lastTime = change.uptimeMillis
                distance = primary
                change.consume()
                onDrag((distance / extent).coerceIn(-1f, 1f))
            }
            if (!change.pressed) {
                // Every exit from a started drag settles it. A drag abandoned mid-flight — a second
                // finger, a stolen pointer — otherwise parks the page half off the screen for good.
                if (dragging && !canceled) onRelease(distance / extent, velocity)
                else if (dragging) onCancel()
                settled = dragging
                break
            }
        } while (event.changes.any { it.pressed })
        if (dragging && !settled) onCancel()
    }
}
