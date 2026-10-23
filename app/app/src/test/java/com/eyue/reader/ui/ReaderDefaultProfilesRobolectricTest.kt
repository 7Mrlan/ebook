package com.eyue.reader.ui

import com.eyue.reader.data.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class ReaderDefaultProfilesRobolectricTest {
    @Test fun freshDefaultsSelectNaturalAndOfferWideWithoutChangingNavigation() {
        val initial = ReaderSettings(readingMode = ReadingMode.PAGED, ttsSpeed = 1.4f)
        val seeded = initial.autosaveAppearanceProfile()
        assertEquals(listOf("配置1", "配置2"), seeded.appearanceProfiles.map { it.name })
        assertEquals("builtin-natural-v1", seeded.activeAppearanceProfileId)
        assertEquals(0f, seeded.letterSpacing)
        val wide = seeded.appearanceProfiles.last()
        assertEquals(seeded.appearanceSnapshot().copy(letterSpacing = 2.2f), wide.appearance)
        val selected = seeded.applyAppearanceProfile(wide).autosaveAppearanceProfile()
        assertEquals(2.2f, selected.letterSpacing)
        assertEquals(initial.readingMode, selected.readingMode)
        assertEquals(initial.ttsSpeed, selected.ttsSpeed)
    }

    @Test fun seedAndDeletionRemainIdempotentAcrossPersistenceAndReset() {
        val repository = LibraryRepository(RuntimeEnvironment.getApplication())
        val initial = ReaderSettings().autosaveAppearanceProfile()
        assertEquals(initial, initial.autosaveAppearanceProfile())
        val deleted = initial.removeAppearanceProfile("builtin-wide-v1")
        val restored = repository.readSettings(repository.writeSettings(deleted)).autosaveAppearanceProfile()
        assertEquals(deleted, restored)
        assertEquals(1, restored.appearanceProfiles.size)
        val reset = LibraryState(settings = restored).resetReaderPreferences(LibraryMode.NOVEL).settings
        assertEquals(1, reset.appearanceProfiles.size)
        assertEquals(1, reset.appearancePresetsVersion)
    }

    @Test fun existingImportedAndCustomizedProfilesKeepTheirIdentityAndValues() {
        val customized = ReaderSettings(fontName = "私人楷体", fontPath = "/private/kai.ttf", fontSize = 25f,
            lineHeight = 1.6f, letterSpacing = .6f).saveAppearanceProfile()
        val seeded = customized.autosaveAppearanceProfile()
        assertEquals(customized.appearanceSnapshot(), seeded.appearanceSnapshot())
        assertEquals(customized.activeAppearanceProfileId, seeded.activeAppearanceProfileId)
        assertEquals(customized.appearanceProfiles.single(), seeded.appearanceProfiles.first())
        assertEquals(3, seeded.appearanceProfiles.size)
        assertEquals(seeded, seeded.autosaveAppearanceProfile())
    }

    @Test fun settingsWithoutProfilesKeepTheirCurrentAppearanceAndComicsKeepZeroMargins() {
        val customized = ReaderSettings(fontSize = 26f)
        assertEquals(customized.appearanceSnapshot(), customized.autosaveAppearanceProfile().appearanceSnapshot())
        val comic = LibraryState().comicSettings.autosaveAppearanceProfile()
        assertEquals(2, comic.appearanceProfiles.size)
        assertTrue(comic.appearanceProfiles.all { with(it.appearance) {
            marginLeft == 0f && marginRight == 0f && marginTop == 0f && marginBottom == 0f } })
    }
}
