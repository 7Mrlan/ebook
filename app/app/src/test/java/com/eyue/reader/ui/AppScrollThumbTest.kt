package com.eyue.reader.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * AppScrollThumb 的纯逻辑回归测试（不碰 Compose 运行时）。
 *
 * 锁住 032 评审揪出来的几个点：短轨道不能除零 / 夹取区间反了、拇指长度走缓动不能被拖成跳变、
 * 平均项高必须冻结（否则滚动时 total/share 每屏都变）、marks 抽稀要有上限且保留首尾、
 * activeMark 只认最近的那一个刻度而不是把所有落在容差里的刻度都点亮。
 */
class AppScrollThumbTest {

    private fun snappedEase() = AppScrollThumbEase().apply { snap = true }

    @Test
    fun geometry_shortTrack_collapsesInsteadOfCrashing() {
        // 视口 10px、两边各缩进 3px → 轨道 4px，比最小拇指长度 32px 还短。
        val geometry = appScrollThumbGeometry(
            viewportPx = 10f, share = .5f, insetPx = 3f, minLengthPx = 32f,
            ease = snappedEase(), nanos = 0L,
        )
        assertEquals(4f, geometry.track, .001f)
        assertEquals(4f, geometry.length, .001f)   // 长度跟着轨道收缩，不越界
        assertEquals(0f, geometry.travel, .001f)   // 没得拖，不出现负的可移动距离
    }

    @Test
    fun geometry_lengthIsClampedToMinimumAndShareCap() {
        // 轨道 = 1000 - 2*10 = 980px。
        val low = appScrollThumbGeometry(1000f, 0f, 10f, 32f, snappedEase(), 0L)
        assertEquals(32f, low.length, .001f)
        assertEquals(980f - 32f, low.travel, .001f)

        val high = appScrollThumbGeometry(1000f, 1f, 10f, 32f, snappedEase(), 0L)
        assertEquals(980f * .4f, high.length, .001f)   // 不超过轨道 40%
        assertTrue(high.length <= high.track)

        // share 越界也要被夹住。
        val over = appScrollThumbGeometry(1000f, 3f, 10f, 32f, snappedEase(), 0L)
        assertEquals(high.length, over.length, .001f)
    }

    @Test
    fun ease_snapJumpsStraightToTarget() {
        val ease = snappedEase()
        assertEquals(120f, ease.approach(120f, 0L), .001f)
        assertEquals(80f, ease.approach(80f, 16_000_000L), .001f)
    }

    @Test
    fun ease_approachesTargetMonotonicallyWithoutJumpingPastIt() {
        val ease = AppScrollThumbEase()
        val first = ease.approach(100f, 0L)          // 首帧直接到位，避免开局空白
        assertEquals(100f, first, .001f)
        val next = ease.approach(300f, 16_000_000L)  // +16ms
        assertTrue("缓动应开始向目标靠拢", next > first)
        assertTrue("一阶惯性不会越过目标", next <= 300f)
        val sameFrame = ease.approach(300f, 16_000_000L) // 同一帧重复绘制
        assertEquals(next, sameFrame, .001f)
    }

    @Test
    fun estimate_freezesAverageUntilItemCountChanges() {
        val estimate = AppScrollThumbEstimate()
        var measurements = 0
        val first = estimate.average(10) { measurements++; 100f }
        assertEquals(100f, first, .001f)

        // 条目数没变：不该重新量，即使可见项已经换了一批（scroll 中）。
        val second = estimate.average(10) { measurements++; 500f }
        assertEquals(100f, second, .001f)
        assertEquals(1, measurements)

        // 条目数变了才重新估。
        val third = estimate.average(20) { measurements++; 200f }
        assertEquals(200f, third, .001f)
        assertEquals(2, measurements)

        // 量不到（<=0）时不覆盖旧值。
        val fourth = estimate.average(30) { measurements++; 0f }
        assertEquals(200f, fourth, .001f)
    }

    @Test
    fun marks_areSampledToTheCapAndKeepBothEnds() {
        val marks = (0 until 3000).map { it / 3000f }
        val result = appScrollThumbMarks(marks, activeMark = null)
        assertNotNull(result)
        assertTrue("3000 章必须抽稀（≤ 56，另外可能多留一个当前项）", result!!.values.size <= 57)
        assertEquals(marks.first(), result.values.first(), 0f)
        assertEquals(marks.last(), result.values.last(), 1f / 3000f)
        assertTrue("抽稀后仍按原顺序", result.values.zipWithNext().all { (a, b) -> a <= b })
        assertEquals(-1, result.activeIndex)
    }

    @Test
    fun activeMark_lightsOnlyTheSingleNearestWithinEpsilon() {
        // 两个刻度都在 1e-3 容差内：只能点亮更近的那个，不能两个一起亮。
        val marks = listOf(.1f, .5f, .5001f, .9f)
        val result = appScrollThumbMarks(marks, activeMark = .5f)!!
        assertEquals(1, result.activeIndex)
        assertEquals(.5f, result.values[result.activeIndex], 0f)
    }

    @Test
    fun activeMark_farFromEveryMark_lightsNothing() {
        val result = appScrollThumbMarks(listOf(.1f, .5f), activeMark = .2f)!!
        assertEquals(-1, result.activeIndex)
    }

    @Test
    fun marks_emptyOrNonFinite_returnsNullOrFiltersThemOut() {
        assertNull(appScrollThumbMarks(emptyList(), .5f))
        assertNull(appScrollThumbMarks(listOf(Float.NaN, Float.POSITIVE_INFINITY), .5f))
        val filtered = appScrollThumbMarks(listOf(Float.NaN, .25f, .75f), .25f)!!
        assertEquals(listOf(.25f, .75f), filtered.values)
        assertEquals(0, filtered.activeIndex)
    }
}
