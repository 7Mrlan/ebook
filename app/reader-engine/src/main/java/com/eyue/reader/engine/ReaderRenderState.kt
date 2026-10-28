package com.eyue.reader.engine

/**
 * Request identity owns completion even when reflow leaves the persisted position unchanged.
 * contentPreserved is an adapter promise that a live rendition stays mounted during this request;
 * it may reflow in place. It must remain false across opening, unstaged replacement and unknown state.
 */
data class ReaderRenderState(val phase: Phase, val requestId: Long = 0, val message: String? = null, val operation: String? = null,
    val contentPreserved: Boolean = false) {
    enum class Phase { OPENING, UPDATING, READY, FAILED, CLOSED }
}
