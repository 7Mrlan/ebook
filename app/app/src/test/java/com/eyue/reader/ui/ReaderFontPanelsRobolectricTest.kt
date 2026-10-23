package com.eyue.reader.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import com.eyue.reader.data.ReaderSettings
import com.eyue.reader.data.saveAppearanceProfile
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.LooperMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
@LooperMode(LooperMode.Mode.PAUSED)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ReaderFontPanelsRobolectricTest {
    @get:Rule val compose = createComposeRule()

    @Test fun theOpenFontDialogSupersedesAStillLoadingCompactChoice() {
        var settings by mutableStateOf(ReaderSettings().saveAppearanceProfile())
        var showDialog by mutableStateOf(false)
        val gate = CompletableDeferred<Unit>()
        val choices = mutableListOf<String>()
        compose.setContent {
            val scope = rememberCoroutineScope()
            val actor = remember { ReaderFontSelection(scope) {
                if (it.fontName == "霞鹜文楷屏幕版") withContext(NonCancellable) { gate.await() }
            } }
            val handle = remember { ReaderFontSelectionHandle({ name, path ->
                actor.select(name, path, { settings }, { settings = it; choices += it.fontName })
            }, actor::invalidate) }
            MaterialTheme {
                ReaderCompactSettings(settings, false, { settings = it }, {}, {},
                    onFonts = { showDialog = true }, fontSelection = handle)
                if (showDialog) ReaderFontSettings(settings, { settings = it }, {}, { showDialog = false }, handle)
            }
        }
        try {
            compose.onNodeWithText("文楷").performScrollTo().performClick()
            compose.onNodeWithTag("reader_more_fonts").performScrollTo().performClick()
            compose.onNodeWithText("等宽字体").performScrollTo().performClick()
            compose.runOnIdle { assertEquals("等宽字体", settings.fontName) }
            compose.onNodeWithText("完成").performClick()
            compose.runOnIdle { gate.complete(Unit) }
            compose.runOnIdle {
                assertEquals(listOf("等宽字体"), choices)
                assertEquals("等宽字体", settings.fontName)
            }
        } finally { gate.complete(Unit) }
    }
}
