package com.eyue.reader.ui

import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.unit.dp
import com.eyue.reader.data.PageTurnSensitivity
import kotlin.math.abs

/** Distance (px) an intentional drag must cover before it turns the page.
 * Both presets are deliberately narrower than the legacy 10% / 24-48dp rule. */
internal fun readerPageTurnDistanceThreshold(axisPx: Float, density: Float, sensitivity: PageTurnSensitivity): Float {
    val (fraction, minDp, maxDp) = if (sensitivity == PageTurnSensitivity.SENSITIVE) Triple(.04f, 10f, 20f)
        else Triple(.07f, 16f, 36f)
    return (axisPx * fraction).coerceIn(minDp * density, maxDp * density)
}

/** Fling speed (px/s) that turns the page regardless of remaining travel, so a short quick
 * swipe still pages. Normal demands a decisive flick; sensitive reacts to a light one. */
internal fun readerPageTurnFlingThreshold(density: Float, sensitivity: PageTurnSensitivity): Float =
    (if (sensitivity == PageTurnSensitivity.SENSITIVE) 500f else 1400f) * density

/** Keep normal touch-slop/selection arbitration, but turn as soon as an intentional drag crosses
 * its distance threshold or, after a minimal travel, a flick reaches the fling threshold. */
internal suspend fun PointerInputScope.readerPageDragGestures(vertical: Boolean, sensitivity: PageTurnSensitivity,
    onStart: () -> Unit, onTurn: (Int) -> Unit, onFinish: () -> Unit) {
    val axis = (if (vertical) size.height else size.width).toFloat()
    val distanceThreshold = readerPageTurnDistanceThreshold(axis, density, sensitivity)
    val flingThreshold = readerPageTurnFlingThreshold(density, sensitivity)
    val velocityTravel = 8.dp.toPx()
    var distance = 0f
    var turned = false
    val tracker = VelocityTracker()
    fun start() { distance = 0f; turned = false; tracker.resetTracking(); onStart() }
    fun turn() { turned = true; onTurn(if (distance < 0f) 1 else -1) }
    fun drag(change: PointerInputChange, amount: Float) {
        change.consume()
        tracker.addPosition(change.uptimeMillis, change.position)
        if (turned) return
        distance += amount
        if (abs(distance) >= distanceThreshold) { turn(); return }
        if (abs(distance) >= velocityTravel) {
            val velocity = tracker.calculateVelocity()
            if (abs(if (vertical) velocity.y else velocity.x) >= flingThreshold) turn()
        }
    }
    if (vertical) detectVerticalDragGestures(onDragStart = { start() }, onVerticalDrag = ::drag,
        onDragEnd = onFinish, onDragCancel = onFinish)
    else detectHorizontalDragGestures(onDragStart = { start() }, onHorizontalDrag = ::drag,
        onDragEnd = onFinish, onDragCancel = onFinish)
}
