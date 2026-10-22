package com.eyue.reader.ui

import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.foundation.layout.Column
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import com.eyue.reader.data.AppSkin
import com.eyue.reader.data.LibraryMode
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], qualifiers = "w390dp-h844dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class NativeThemeControlsRobolectricTest {
    @get:Rule val compose = createComposeRule()

    @Test fun pixelModeIndicatorMovesContinuouslyInsteadOfHoldingSixPositions() {
        val mode = mutableStateOf(LibraryMode.NOVEL)
        compose.setContent { EReadTheme(AppSkin.PIXEL, false, false, true) {
            LibraryModeSwitch(mode.value, { mode.value = it })
        } }
        assertContinuousPositions("mode_indicator") { mode.value = LibraryMode.COMIC }
    }

    @Test fun pixelNavigationIndicatorMovesContinuouslyInsteadOfHoldingSixPositions() {
        val selected = mutableStateOf(0)
        compose.setContent { EReadTheme(AppSkin.PIXEL, false, false, true) {
            AppNavigationBar(selected.value, { selected.value = it })
        } }
        assertContinuousPositions("navigation_indicator") { selected.value = 2 }
    }

    private fun assertContinuousPositions(tag: String, change: () -> Unit) {
        compose.mainClock.autoAdvance = false
        compose.runOnIdle(change)
        val positions = (0 until 18).map {
            compose.mainClock.advanceTimeByFrame()
            compose.onNodeWithTag(tag).getUnclippedBoundsInRoot().left.value
        }.distinct()
        assertTrue("Continuous motion must not hold six coarse positions: $positions", positions.size > 10)
        compose.mainClock.autoAdvance = true
    }

    @Test fun rtlReducedMotionPlacesIndicatorsInTheSelectedLogicalSlots() {
        val mode = mutableStateOf(LibraryMode.NOVEL)
        val tab = mutableStateOf(0)
        compose.setContent { CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
            EReadTheme(AppSkin.PIXEL, false, false, false) {
                Column {
                    LibraryModeSwitch(mode.value, { mode.value = it })
                    AppNavigationBar(tab.value, { tab.value = it })
                }
            }
        } }
        compose.onNodeWithTag("mode_comic").performClick()
        compose.onNodeWithTag("app_nav_2").performClick()
        val indicator = compose.onNodeWithTag("mode_indicator").getUnclippedBoundsInRoot()
        val selected = compose.onNodeWithTag("mode_comic").getUnclippedBoundsInRoot()
        assertEquals((selected.left.value + selected.right.value) / 2, (indicator.left.value + indicator.right.value) / 2, .5f)
        val nav = compose.onNodeWithTag("navigation_indicator").getUnclippedBoundsInRoot()
        val selectedNav = compose.onNodeWithTag("app_nav_2").getUnclippedBoundsInRoot()
        assertEquals((selectedNav.left.value + selectedNav.right.value) / 2, (nav.left.value + nav.right.value) / 2, .5f)
        compose.onNodeWithTag("mode_comic").assertIsSelected()
        compose.onNodeWithTag("app_nav_2").assertIsSelected()
    }

    @Test fun rapidReversalRetargetsTheLiveIndicatorWithoutCommittingAnOldSelection() {
        val mode = mutableStateOf(LibraryMode.NOVEL)
        val choices = mutableListOf<LibraryMode>()
        compose.setContent { EReadTheme(AppSkin.PIXEL, false, false, true) {
            LibraryModeSwitch(mode.value, { mode.value = it; choices += it })
        } }
        compose.mainClock.autoAdvance = false
        compose.onNodeWithTag("mode_comic").performClick()
        compose.mainClock.advanceTimeBy(80)
        compose.onNodeWithTag("mode_novel").performClick()
        compose.mainClock.advanceTimeBy(320)
        compose.onNodeWithTag("mode_novel").assertIsSelected()
        val indicator = compose.onNodeWithTag("mode_indicator").getUnclippedBoundsInRoot()
        val selected = compose.onNodeWithTag("mode_novel").getUnclippedBoundsInRoot()
        assertEquals((selected.left.value + selected.right.value) / 2, (indicator.left.value + indicator.right.value) / 2, .5f)
        assertEquals(listOf(LibraryMode.COMIC, LibraryMode.NOVEL), choices)
        compose.mainClock.autoAdvance = true
    }

    @Test fun modeSelectionSurvivesSkinChangesAndDoesNotRecommitTheSelectedMode() {
        val mode = mutableStateOf(LibraryMode.NOVEL)
        val skin = mutableStateOf(AppSkin.EDITORIAL)
        var calls = 0
        compose.setContent { EReadTheme(skin.value, false, false, false) {
            LibraryModeSwitch(mode.value, { mode.value = it; calls++ })
        } }
        compose.onNodeWithTag("mode_novel").assertIsSelected()
        compose.onNodeWithTag("mode_comic").performClick().assertIsSelected()
        compose.onNodeWithTag("mode_comic").performClick()
        compose.runOnIdle { assertEquals(1, calls); skin.value = AppSkin.PIXEL }
        compose.onNodeWithTag("mode_comic").assertIsSelected()
        compose.onNodeWithTag("mode_novel").assertIsNotSelected()
    }

    @Test fun navigationCommitsOnlyANewDestination() {
        val selected = mutableStateOf(0)
        var calls = 0
        compose.setContent { EReadTheme(AppSkin.TOON, false, false, false) {
            AppNavigationBar(selected.value, { selected.value = it; calls++ })
        } }
        compose.onNodeWithTag("app_nav_1").performClick().assertIsSelected()
        compose.onNodeWithTag("app_nav_1").performClick()
        compose.runOnIdle { assertEquals(1, calls); assertEquals(1, selected.value) }
    }

    @Test fun progressOnlyCommitsSeekAfterTheDragFinishes() {
        val value = mutableStateOf(.2f)
        var commits = 0
        compose.setContent { EReadTheme(AppSkin.EDITORIAL, false, false, false) {
            ReaderProgressSlider(value.value, { value.value = it }, { commits++ }, Modifier.testTag("progress"))
        } }
        compose.onNodeWithTag("progress").performTouchInput { down(center); moveTo(centerRight - Offset(20f, 0f)); moveTo(centerRight - Offset(2f, 0f)) }
        compose.runOnIdle { assertEquals(0, commits); assertTrue("Drag must preview before release; value=${value.value}", value.value > .2f) }
        compose.onNodeWithTag("progress").performTouchInput { up() }
        compose.runOnIdle { assertEquals(1, commits) }
    }

    @Test fun disabledProgressDoesNotNavigate() {
        var calls = 0
        compose.setContent { EReadTheme(AppSkin.PIXEL, false, false, false) {
            ReaderProgressSlider(.5f, { calls++ }, { calls++ }, Modifier.testTag("progress"), enabled = false)
        } }
        compose.onNodeWithTag("progress").performTouchInput { swipeLeft() }
        compose.runOnIdle { assertEquals(0, calls) }
    }
}
