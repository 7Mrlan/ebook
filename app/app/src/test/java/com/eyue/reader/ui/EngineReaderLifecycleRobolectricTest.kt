package com.eyue.reader.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import com.eyue.reader.engine.*
import kotlinx.coroutines.flow.MutableStateFlow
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
class EngineReaderLifecycleRobolectricTest {
    @get:Rule val compose = createComposeRule()
    @Test fun settingsAndPositionUpdatesKeepTheSessionAndDisposeExactlyOnce() {
        val fake = FakeSession()
        var shown by mutableStateOf(true)
        var style by mutableStateOf(ReaderStyle())
        var opens = 0
        compose.setContent {
            MaterialTheme {
                if (shown) ReaderSessionHost("book:content:1", style, { opens++; fake }) { session ->
                    session.Content(Modifier)
                }
            }
        }
        compose.waitUntil { opens == 1 }
        compose.runOnIdle { style = style.copy(fontSize = 24.0) }
        compose.waitForIdle()
        compose.runOnIdle { assertEquals(1, opens); assertEquals(24.0, fake.style.fontSize, 0.0); shown = false }
        compose.waitForIdle()
        compose.waitUntil { fake.closes == 1 }
        compose.runOnIdle { assertEquals(1, fake.closes) }
    }
    private class FakeSession : ReaderSession {
        override val metadata = ReaderMetadata("test", "", emptyList())
        override val location = MutableStateFlow<ReaderAnchor?>(null)
        var closes = 0
        var style = ReaderStyle()
        @Composable override fun Content(modifier: Modifier) {}
        override suspend fun navigate(anchor: ReaderAnchor) {}
        override suspend fun next() {}
        override suspend fun previous() {}
        override fun applyStyle(style: ReaderStyle) { this.style = style }
        override suspend fun selection(): ReaderSelection? = null
        override fun decorate(decorations: List<ReaderDecoration>) {}
        override suspend fun search(query: String, limit: Int) = emptyList<ReaderSearchMatch>()
        override suspend fun text(entry: Int) = ""
        override fun close() { closes++ }
    }
}
