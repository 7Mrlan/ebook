package com.eyue.reader.ui

import com.eyue.reader.data.PageTurnSensitivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Regression guard for the two-tier page-turn gesture: both presets must stay narrower
 * than the legacy 10% / 24-48dp rule, and the fling trigger must stay below distance-only reach. */
class ReaderPageTurnSensitivityTest {
    private fun legacy(axisPx: Float, density: Float) =
        (axisPx * .1f).coerceIn(24f * density, 48f * density)

    @Test fun sensitiveIsNarrowerThanNormalWhichIsNarrowerThanTheLegacyRule() {
        listOf(1080f to 2.75f, 2560f to 2.4f, 800f to 2f, 1440f to 3.5f, 720f to 1.5f).forEach { (axis, density) ->
            val normal = readerPageTurnDistanceThreshold(axis, density, PageTurnSensitivity.NORMAL)
            val sensitive = readerPageTurnDistanceThreshold(axis, density, PageTurnSensitivity.SENSITIVE)
            val old = legacy(axis, density)
            assertTrue("normal must be narrower than legacy at ${axis}px/@${density}d", normal < old)
            assertTrue("sensitive must be narrower than normal at ${axis}px/@${density}d", sensitive < normal)
        }
    }

    @Test fun distanceThresholdsClampOnVerySmallAndVeryLargeAxes() {
        val density = 2.75f
        assertEquals(16f * density, readerPageTurnDistanceThreshold(300f, density, PageTurnSensitivity.NORMAL), .01f)
        assertEquals(10f * density, readerPageTurnDistanceThreshold(120f, density, PageTurnSensitivity.SENSITIVE), .01f)
        assertEquals(36f * density, readerPageTurnDistanceThreshold(4000f, density, PageTurnSensitivity.NORMAL), .01f)
        assertEquals(20f * density, readerPageTurnDistanceThreshold(4000f, density, PageTurnSensitivity.SENSITIVE), .01f)
    }

    @Test fun flingThresholdsScaleWithDensityAndStayDistinctPerTier() {
        listOf(1.5f, 2f, 2.75f, 3.5f).forEach { density ->
            assertEquals(1400f * density, readerPageTurnFlingThreshold(density, PageTurnSensitivity.NORMAL), .01f)
            assertEquals(500f * density, readerPageTurnFlingThreshold(density, PageTurnSensitivity.SENSITIVE), .01f)
            assertTrue(readerPageTurnFlingThreshold(density, PageTurnSensitivity.SENSITIVE) <
                readerPageTurnFlingThreshold(density, PageTurnSensitivity.NORMAL))
        }
    }
}
