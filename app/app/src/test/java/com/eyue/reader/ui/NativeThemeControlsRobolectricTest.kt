package com.eyue.reader.ui

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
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
