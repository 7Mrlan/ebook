package com.eyue.reader.engine

/** Request identity owns completion even when reflow leaves the persisted position unchanged. */
data class ReaderRenderState(val phase: Phase, val requestId: Long = 0, val message: String? = null, val operation: String? = null) {
    enum class Phase { OPENING, UPDATING, READY, FAILED, CLOSED }
}
