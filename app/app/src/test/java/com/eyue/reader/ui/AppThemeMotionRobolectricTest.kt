package com.eyue.reader.ui

import android.view.View
import androidx.compose.ui.geometry.Offset
import com.eyue.reader.data.AppSkin
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], manifest = Config.NONE)
class AppThemeMotionRobolectricTest {
    @Test fun aNewTouchSettlesThePendingThemeWithoutWaitingForCaptureOrReapplyingItLater() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val completion = CompletableDeferred<Unit>()
        val applied = mutableListOf<AppSkin>()
        val motion = AppThemeMotion(scope) { completion.await(); null }
        try {
            val view = View(RuntimeEnvironment.getApplication())
            motion.change(view, AppSkin.PIXEL, true) { applied += AppSkin.PIXEL }
            assertTrue(applied.isEmpty())
            motion.recordTouch(Offset(12f, 24f))
            assertEquals("The old frame must not hide a new interaction", listOf(AppSkin.PIXEL), applied)
            assertFalse(motion.hasPendingChange)
            completion.complete(Unit)
            yield()
            assertEquals(listOf(AppSkin.PIXEL), applied)
        } finally { motion.cancel(); completion.complete(Unit); scope.cancel() }
    }

    @Test fun rapidChoicesSerializeUncancellableCapturesAndOnlyApplyTheLatestChoice() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val completion = Channel<Unit>(Channel.UNLIMITED)
        var inFlight = 0
        var peak = 0
        val applied = mutableListOf<AppSkin>()
        val motion = AppThemeMotion(scope) {
            inFlight++
            peak = maxOf(peak, inFlight)
            completion.receive()
            inFlight--
            null
        }
        try {
            val view = View(RuntimeEnvironment.getApplication())
            motion.change(view, AppSkin.PIXEL, true) { applied += AppSkin.PIXEL }
            motion.change(view, AppSkin.TOON, true) { applied += AppSkin.TOON }
            motion.change(view, AppSkin.EDITORIAL, true) { applied += AppSkin.EDITORIAL }
            assertEquals(1, peak)
            assertTrue(applied.isEmpty())
            completion.send(Unit)
            yield()
            assertEquals(1, peak)
            assertTrue(applied.isEmpty())
            completion.send(Unit)
            yield()
            assertEquals(listOf(AppSkin.EDITORIAL), applied)
            assertEquals(0, inFlight)
        } finally { motion.cancel(); completion.close(); scope.cancel() }
    }

    @Test fun disablingMotionCancelsThePendingCaptureWithoutLosingTheNewChoice() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val completion = CompletableDeferred<Unit>()
        val applied = mutableListOf<AppSkin>()
        val motion = AppThemeMotion(scope) { completion.await(); null }
        try {
            val view = View(RuntimeEnvironment.getApplication())
            motion.change(view, AppSkin.PIXEL, true) { applied += AppSkin.PIXEL }
            motion.change(view, AppSkin.TOON, false) { applied += AppSkin.TOON }
            assertEquals(listOf(AppSkin.TOON), applied)
            completion.complete(Unit)
            yield()
            assertEquals(listOf(AppSkin.TOON), applied)
        } finally { motion.cancel(); completion.complete(Unit); scope.cancel() }
    }
}
