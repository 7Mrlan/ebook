package com.eyue.reader.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import com.eyue.reader.data.AppSkin
import kotlinx.coroutines.CompletableDeferred
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.LooperMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], qualifiers = "w300dp-h500dp-mdpi")
@LooperMode(LooperMode.Mode.PAUSED)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AppThemeRevealRobolectricTest {
    @get:Rule val compose = createComposeRule()
    private lateinit var motion: AppThemeMotion
    private lateinit var view: View
    private var applications = 0
    private var contentCompositions = 0

    @Test fun disablingAnimationsDuringCaptureCommitsTheRequestedSkinWithoutWaitingForTheFrame() {
        val enabled = mutableStateOf(true)
        val capture = CompletableDeferred<Unit>()
        compose.setContent {
            view = LocalView.current
            motion = rememberAppThemeMotion(enabled.value) { capture.await(); null }
            Box(Modifier.fillMaxSize())
        }
        try {
            compose.runOnIdle { motion.change(view, AppSkin.PIXEL, true) { applications++ } }
            compose.runOnIdle { enabled.value = false }
            compose.runOnIdle { assertEquals("Reduced motion must keep the user's latest choice", 1, applications) }
            capture.complete(Unit)
            compose.runOnIdle { assertEquals(1, applications); assertFalse(motion.hasPendingChange) }
        } finally { capture.complete(Unit) }
    }

    private fun start(skin: AppSkin) {
        compose.setContent {
            val scope = rememberCoroutineScope()
            view = LocalView.current
            motion = remember { AppThemeMotion(scope) {
                Bitmap.createBitmap(120, 200, Bitmap.Config.ARGB_8888).apply { eraseColor(android.graphics.Color.MAGENTA) }
            } }
            AppThemeMotionHost(motion) {
                contentCompositions++
                Box(Modifier.fillMaxSize().background(Color.White))
            }
        }
        compose.waitForIdle()
        compose.mainClock.autoAdvance = false
        compose.runOnIdle { motion.change(view, skin, true) { applications++ } }
        compose.mainClock.advanceTimeBy(32)
    }

    @Test fun pixelRevealChangesAtDisplayCadenceWithoutRecomposingPageContent() {
        start(AppSkin.PIXEL)
        val compositions = contentCompositions
        val counts = (0 until 45).map {
            compose.mainClock.advanceTimeByFrame()
            oldPixels()
        }
        assertTrue("Pixel geometry must move continuously, not in 12 jumps: ${counts.distinct()}", counts.distinct().size > 18)
        assertEquals("Reveal progress must invalidate drawing only", compositions, contentCompositions)
        assertEquals(0, counts.last())
        assertEquals(1, applications)
        compose.mainClock.autoAdvance = true
    }

    @Test fun newInteractionImmediatelyRemovesAnAlreadyPresentedOldFrame() {
        start(AppSkin.TOON)
        assertTrue(oldPixels() > 0)
        compose.runOnIdle { motion.recordTouch(Offset(150f, 250f)); Snapshot.sendApplyNotifications() }
        compose.mainClock.advanceTimeBy(32)
        assertEquals("A new gesture must see the live page immediately", 0, oldPixels())
        assertEquals(1, applications)
        assertFalse(motion.hasPendingChange)
        compose.mainClock.autoAdvance = true
    }

    private fun oldPixels(): Int = compose.runOnIdle {
        val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        try {
            view.draw(Canvas(bitmap))
            var count = 0
            for (y in 0 until bitmap.height step 4) for (x in 0 until bitmap.width step 4) {
                if (bitmap.getPixel(x, y) == android.graphics.Color.MAGENTA) count++
            }
            count
        } finally { bitmap.recycle() }
    }
}
