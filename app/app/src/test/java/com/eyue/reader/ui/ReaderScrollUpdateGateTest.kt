package com.eyue.reader.ui

import org.junit.Assert.*
import org.junit.Test

class ReaderScrollUpdateGateTest {
    @Test fun movementWithinOneBlockDoesNotPublishAtEveryDisplayFrame() {
        val gate = ReaderScrollUpdateGate()
        val published = (0..160 step 8).filter { gate.shouldUpdate("0:0", true, it.toLong()) }
        assertEquals(listOf(0, 80, 160), published)
    }

    @Test fun crossingABlockAndStoppingAlwaysPublishTheLatestAnchor() {
        val gate = ReaderScrollUpdateGate()
        assertTrue(gate.shouldUpdate("0:0", true, 0))
        assertFalse(gate.shouldUpdate("0:0", true, 16))
        assertTrue(gate.shouldUpdate("0:1", true, 24))
        assertFalse(gate.shouldUpdate("0:1", true, 32))
        assertTrue(gate.shouldUpdate("0:1", false, 40))
        assertTrue(gate.shouldUpdate("0:1", false, 48))
        assertTrue(gate.shouldUpdate("1:0", true, 56))
    }
}
