package com.eyue.reader.ui

import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.ui.input.pointer.PointerInputScope

/**
 * One swipe, one page.
 *
 * The reader no longer asks the user to choose a sensitivity preset: the distance/fling thresholds it
 * used before made slow or short swipes do nothing, which read as dropped touches, and the preset only
 * changed how much travel was silently discarded. A drag that has left Compose's touch slop and stays
 * on the reading axis is an intentional page turn, so the first reported drag amount decides both the
 * direction and the turn. A held finger still never pages: the detector only reports after slop.
 */
internal suspend fun PointerInputScope.readerPageDragGestures(vertical: Boolean,
    onStart: () -> Unit, onTurn: (Int) -> Unit, onFinish: () -> Unit) {
    var turned = false
    fun drag(amount: Float) {
        if (!turned && amount != 0f) { turned = true; onTurn(if (amount < 0f) 1 else -1) }
    }
    fun start() { turned = false; onStart() }
    if (vertical) detectVerticalDragGestures(onDragStart = { start() }, onVerticalDrag = { _, amount -> drag(amount) },
        onDragEnd = onFinish, onDragCancel = onFinish)
    else detectHorizontalDragGestures(onDragStart = { start() }, onHorizontalDrag = { _, amount -> drag(amount) },
        onDragEnd = onFinish, onDragCancel = onFinish)
}
