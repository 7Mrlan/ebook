package com.eyue.reader.ui

internal class ReaderScrollUpdateGate(private val intervalMillis: Long = 80L) {
    private var previousKey: Any? = null
    private var publishedAt: Long? = null

    fun shouldUpdate(blockKey: Any?, scrolling: Boolean, nowMillis: Long): Boolean {
        val previousTime = publishedAt
        // Sample movement inside a block before it touches reader/global state. Crossing a
        // block and the final idle event bypass the interval so loading and resume stay exact.
        if (scrolling && blockKey == previousKey && previousTime != null &&
            nowMillis >= previousTime && nowMillis - previousTime < intervalMillis) return false
        previousKey = blockKey
        publishedAt = nowMillis
        return true
    }
}
