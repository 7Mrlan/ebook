package com.eyue.reader.ui

import org.junit.Assert.*
import org.junit.Test

class AppMotionPolicyTest {
    @Test fun disabledMotionNeverAllocatesSnapshot() {
        assertFalse(appMotionAllowed(eink = true, durationScale = 1f))
        assertFalse(appMotionAllowed(eink = false, durationScale = 0f))
        assertFalse(appMotionAllowed(eink = false, durationScale = Float.NaN))
        assertTrue(appMotionAllowed(eink = false, durationScale = .5f))
    }

    @Test fun snapshotHasABoundedPixelBudgetAndPreservesAspectRatio() {
        val phone = themeSnapshotSize(1440, 3200)
        assertTrue(phone.first * phone.second <= 1_048_576)
        assertEquals(1440f / 3200f, phone.first.toFloat() / phone.second, .002f)
        val small = themeSnapshotSize(390, 844)
        assertEquals(390 to 844, small)
        assertEquals(0 to 0, themeSnapshotSize(0, 844))
    }
}
