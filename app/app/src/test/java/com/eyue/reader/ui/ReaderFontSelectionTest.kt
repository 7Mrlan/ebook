package com.eyue.reader.ui

import com.eyue.reader.data.ReaderSettings
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test

class ReaderFontSelectionTest {
    @Test fun visitingAnotherProfileInvalidatesTheOldRequestEvenAfterReturningToItsOriginalId() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val ready = CompletableDeferred<Unit>()
        var settings = ReaderSettings(activeAppearanceProfileId = "profile-a")
        val original = settings.fontName
        val selection = ReaderFontSelection(scope) { withContext(NonCancellable) { ready.await() } }
        try {
            selection.select("stale-font", null, { settings }, { settings = it })
            settings = settings.copy(activeAppearanceProfileId = "profile-b")
            selection.invalidate()
            settings = settings.copy(activeAppearanceProfileId = "profile-a")
            ready.complete(Unit); yield()
            assertEquals(original, settings.fontName)
        } finally { ready.complete(Unit); scope.cancel() }
    }

    @Test fun resetCancelsAPendingChoiceEvenWhenTheActiveProfileIdStaysTheSame() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val ready = CompletableDeferred<Unit>()
        var settings = ReaderSettings(fontName = "previous", activeAppearanceProfileId = "profile-a")
        val selection = ReaderFontSelection(scope) { withContext(NonCancellable) { ready.await() } }
        try {
            selection.select("pending", null, { settings }, { settings = it })
            selection.invalidate()
            settings = ReaderSettings(activeAppearanceProfileId = "profile-a")
            ready.complete(Unit); yield()
            assertEquals(ReaderSettings().fontName, settings.fontName)
        } finally { ready.complete(Unit); scope.cancel() }
    }

    @Test fun aLateNonCancellableFontLoadCannotOverwriteTheLastChoice() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val first = CompletableDeferred<Unit>()
        val second = CompletableDeferred<Unit>()
        var settings = ReaderSettings()
        val applied = mutableListOf<String>()
        val selection = ReaderFontSelection(scope) { request ->
            withContext(NonCancellable) { if (request.fontName == "first") first.await() else second.await() }
        }
        try {
            selection.select("first", null, { settings }, { settings = it; applied += it.fontName })
            selection.select("second", null, { settings }, { settings = it; applied += it.fontName })
            second.complete(Unit); yield()
            assertEquals(listOf("second"), applied)
            first.complete(Unit); yield()
            assertEquals(listOf("second"), applied)
        } finally { first.complete(Unit); second.complete(Unit); scope.cancel() }
    }

    @Test fun fontPreparationKeepsNewSpacingEditsButDoesNotCrossAProfileOrLifecycleBoundary() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val ready = CompletableDeferred<Unit>()
        var settings = ReaderSettings(activeAppearanceProfileId = "profile-a")
        val selection = ReaderFontSelection(scope) { ready.await() }
        try {
            selection.select("new-font", null, { settings }, { settings = it })
            settings = settings.copy(lineHeight = 2.3f, letterSpacing = 1.1f)
            ready.complete(Unit); yield()
            assertEquals("new-font", settings.fontName)
            assertEquals(2.3f, settings.lineHeight)
            assertEquals(1.1f, settings.letterSpacing)

            val next = CompletableDeferred<Unit>()
            val delayed = ReaderFontSelection(scope) { withContext(NonCancellable) { next.await() } }
            delayed.select("stale-font", null, { settings }, { settings = it })
            settings = settings.copy(activeAppearanceProfileId = "profile-b")
            next.complete(Unit); yield()
            assertEquals("new-font", settings.fontName)

            val dismissed = CompletableDeferred<Unit>()
            val closing = ReaderFontSelection(scope) { withContext(NonCancellable) { dismissed.await() } }
            closing.select("after-dismiss", null, { settings }, { settings = it })
            scope.cancel(); dismissed.complete(Unit); yield()
            assertEquals("new-font", settings.fontName)
        } finally { ready.complete(Unit); scope.cancel() }
    }
}
