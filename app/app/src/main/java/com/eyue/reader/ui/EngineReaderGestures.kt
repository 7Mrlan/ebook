package com.eyue.reader.ui

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerInputScope
import kotlin.math.abs

/**
 * Swipe paging that follows the finger.
 *
 * One horizontal swipe is one page turn. The reader used to demand a fixed share of the viewport (8%
 * of the width, later 18%) or a hard fling, and a slow short swipe therefore did nothing at all — which
 * reads as a dropped touch, not as an intentional refusal. A drag that has left the touch slop and stays
 * on the reading axis is now a page turn from the moment it is recognised.
 *
 * The turn itself starts here rather than on release, so the image that follows the finger can uncover
 * the page that is already being navigated to. A finger that stays inside the slop stays a tap or a
 * long-press selection: nothing is captured and nothing is navigated.
 */
internal suspend fun PointerInputScope.readerEnginePageGestures(
    vertical: Boolean,
    onStart: (forward: Boolean) -> Unit,
    onDrag: (fraction: Float) -> Unit,
    onRelease: (fraction: Float, velocity: Float) -> Unit,
    onCancel: () -> Unit,
) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        val extent = (if (vertical) size.height else size.width).toFloat().coerceAtLeast(1f)
        val slop = viewConfiguration.touchSlop
        var dragging = false
        var settled = false
        var canceled = false
        var lastPosition = down.position
        var lastTime = down.uptimeMillis
        var velocity = 0f
        var distance = 0f
        do {
            val event = awaitPointerEvent(PointerEventPass.Initial)
            if (event.changes.count { it.pressed } > 1) canceled = true
            val change = event.changes.firstOrNull { it.id == down.id } ?: break
            val delta = change.position - down.position
            val primary = if (vertical) delta.y else delta.x
            val cross = if (vertical) delta.x else delta.y
            if (!dragging && !canceled) {
                if (abs(primary) > slop && abs(primary) > abs(cross)) {
                    dragging = true
                    distance = primary
                    onStart(primary < 0f)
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
