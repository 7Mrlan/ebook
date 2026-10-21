package com.eyue.reader.ui

import kotlin.math.max
import kotlin.math.roundToInt

internal fun appMotionAllowed(eink: Boolean, durationScale: Float): Boolean =
    !eink && durationScale.isFinite() && durationScale > 0f

/** A transition owns one temporary frame, bounded to at most 4 MiB in ARGB_8888. */
internal fun themeSnapshotSize(width: Int, height: Int): Pair<Int, Int> {
    if (width <= 0 || height <= 0) return 0 to 0
    val scale = minOf(1f, 1024f / max(width, height))
    return max(1, (width * scale).roundToInt()) to max(1, (height * scale).roundToInt())
}
