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
    private fun repository() = LibraryRepository(RuntimeEnvironment.getApplication())
    private fun oldNatural() = ReaderAppearance(fontName = "霞鹜臻楷", letterSpacing = 0f)
    private fun oldSettings(wide: ReaderAppearance = oldNatural().copy(letterSpacing = 2.2f)): ReaderSettings {
        val profiles = listOf(ReaderThemeProfile("builtin-natural-v1", "配置1", oldNatural()),
            ReaderThemeProfile("builtin-wide-v1", "配置2", wide))
        return ReaderSettings(appearanceProfiles = profiles, appearancePresetsVersion = 1)
            .applyAppearanceProfile(profiles.first())
    }

    @Test fun freshDefaultIsOnlyWenKaiWithTheFormerWideParameters() {
        val result = ReaderSettings().autosaveAppearanceProfile()
        assertEquals("霞鹜文楷屏幕版", result.fontName)
        assertEquals(21f, result.fontSize); assertEquals(2.2f, result.letterSpacing)
        assertEquals(2f, result.lineHeight); assertEquals(.85f, result.paragraphSpacing)
        assertEquals(30f, result.marginLeft); assertEquals(30f, result.marginRight)
        assertEquals("配置1", result.appearanceProfiles.single().name)
        assertEquals(result.appearanceProfiles.single().id, result.activeAppearanceProfileId)
        assertEquals(2, result.appearancePresetsVersion)
        assertEquals(result, result.autosaveAppearanceProfile())
    }

    @Test fun upgradeRemovesNaturalPromotesWideAndChangesOnlyItsFont() {
        val wide = oldNatural().copy(letterSpacing = 2.2f, fontSize = 25f, lineHeight = 2.1f,
            paragraphSpacing = 1.1f, marginLeft = 29f, marginRight = 32f, background = ReaderBackground.GREEN)
        val before = oldSettings(wide).copy(readingMode = ReadingMode.PAGED, ttsSpeed = 1.4f)
        val result = repository().readSettings(repository().writeSettings(before)).autosaveAppearanceProfile()
        assertEquals("builtin-wide-v1", result.activeAppearanceProfileId)
        assertEquals(wide.copy(fontName = "霞鹜文楷屏幕版", fontPath = null), result.appearanceSnapshot())
        assertEquals(result.appearanceSnapshot(), result.appearanceProfiles.single().appearance)
        assertEquals("配置1", result.appearanceProfiles.single().name)
        assertEquals(before.readingMode, result.readingMode); assertEquals(before.ttsSpeed, result.ttsSpeed)
        assertEquals(result, repository().readSettings(repository().writeSettings(result)).autosaveAppearanceProfile())
    }

    @Test fun resettingDuringUpgradeStillUsesFactoryValuesInsteadOfTheSavedWideEdits() {
        val before = oldSettings(oldNatural().copy(letterSpacing = 1.6f, fontSize = 26f))
        val reset = LibraryState(settings = before).resetReaderPreferences(LibraryMode.NOVEL).settings
        assertEquals(ReaderSettings().appearanceSnapshot(), reset.appearanceSnapshot())
        assertEquals("builtin-wide-v1", reset.activeAppearanceProfileId)
        assertEquals(1, reset.appearanceProfiles.size)
    }

    @Test fun upgradingAnOldUuidNaturalProfileKeepsAdditionalCustomProfiles() {
        val before = oldSettings()
        val natural = before.appearanceProfiles.first().copy(id = "old-generated-uuid")
        val imported = ReaderThemeProfile("private", "配置3", ReaderAppearance(fontName = "私人字体", fontPath = "/private/a.ttf"))
        val result = repository().readSettings(repository().writeSettings(before.copy(
            appearanceProfiles = listOf(natural, before.appearanceProfiles.last(), imported),
            activeAppearanceProfileId = natural.id))).autosaveAppearanceProfile()
        assertEquals(listOf("builtin-wide-v1", "private"), result.appearanceProfiles.map { it.id })
        assertEquals(listOf("配置1", "配置2"), result.appearanceProfiles.map { it.name })
        assertEquals(imported.appearance, result.appearanceProfiles.last().appearance)
    }

    @Test fun aPrivateConfigOneIsNotDeletedAlongWithTheGeneratedNaturalPreset() {
        val before = oldSettings()
        val private = ReaderThemeProfile("private-one", "配置1", ReaderAppearance(fontName = "私有字体", fontPath = "/private/one.ttf"))
        val natural = before.appearanceProfiles.first().copy(name = "自然排版")
        val result = repository().readSettings(repository().writeSettings(before.copy(
            appearanceProfiles = listOf(private, natural, before.appearanceProfiles.last()))))
        assertEquals(listOf(private.id, "builtin-wide-v1"), result.appearanceProfiles.map { it.id })
        assertEquals(private.appearance, result.appearanceProfiles.first().appearance)
        assertEquals("builtin-wide-v1", result.activeAppearanceProfileId)
    }

    @Test fun aPrivateConfigTwoIsNotReplacedWhenTheGeneratedWidePresetWasAlreadyDeleted() {
        val before = oldSettings()
        val private = ReaderThemeProfile("private-two", "配置2", ReaderAppearance(fontName = "私有字体", fontPath = "/private/two.ttf"))
        val result = repository().readSettings(repository().writeSettings(before.copy(
            appearanceProfiles = listOf(before.appearanceProfiles.first(), private))))
        assertEquals(private.appearance, result.appearanceProfiles.first { it.id == private.id }.appearance)
        assertNotEquals(private.id, result.activeAppearanceProfileId)
        assertEquals(ReaderSettings().appearanceSnapshot(), result.appearanceSnapshot())
    }

    @Test fun deletingThreeRenumbersFourAndFiveWithoutChangingTheirIdentityOrAppearance() {
        var settings = ReaderSettings(appearancePresetsVersion = 2)
        repeat(5) { settings = settings.copy(fontSize = 20f + it).saveAppearanceProfile() }
        val before = settings.appearanceProfiles
        val result = settings.removeAppearanceProfile(before[2].id).autosaveAppearanceProfile()
        assertEquals(listOf("配置1", "配置2", "配置3", "配置4"), result.appearanceProfiles.map { it.name })
        assertEquals(listOf(before[0].id, before[1].id, before[3].id, before[4].id), result.appearanceProfiles.map { it.id })
        assertEquals(before[4].id, result.activeAppearanceProfileId)
        assertEquals(before[4].appearance, result.appearanceSnapshot())
        assertEquals(before[3].appearance, result.appearanceProfiles[2].appearance)
        val added = result.saveAppearanceProfile()
        assertEquals("配置5", added.appearanceProfiles.last().name)
        assertEquals(5, added.appearanceProfiles.map { it.id }.distinct().size)
    }

    @Test fun readingOldNumberGapsPreservesCustomNamesAndDeletionDoesNotReseed() {
        val profiles = listOf(ReaderThemeProfile("a", "配置1", ReaderAppearance()),
            ReaderThemeProfile("custom", "夜读", ReaderAppearance(background = ReaderBackground.DARK)),
            ReaderThemeProfile("b", "配置4", ReaderAppearance(letterSpacing = .5f)))
        val before = ReaderSettings(appearanceProfiles = profiles, activeAppearanceProfileId = "b", appearancePresetsVersion = 2)
            .applyAppearanceProfile(profiles.last())
        val restored = repository().readSettings(repository().writeSettings(before)).autosaveAppearanceProfile()
        assertEquals(listOf("配置1", "夜读", "配置2"), restored.appearanceProfiles.map { it.name })
        assertEquals("b", restored.activeAppearanceProfileId)
        val deleted = restored.removeAppearanceProfile("a")
        assertEquals(listOf("夜读", "配置1"), deleted.appearanceProfiles.map { it.name })
        assertEquals(deleted, repository().readSettings(repository().writeSettings(deleted)).autosaveAppearanceProfile())
    }

    @Test fun deletingActiveAndLastProfilesLeavesAValidSelectionAndComicMarginsStayZero() {
        val initial = LibraryState().comicSettings.autosaveAppearanceProfile()
        assertTrue(initial.appearanceProfiles.all { it.appearance.marginLeft == 0f && it.appearance.marginBottom == 0f })
        val two = initial.saveAppearanceProfile()
        val deleted = two.removeAppearanceProfile(two.activeAppearanceProfileId!!)
        assertEquals(initial.activeAppearanceProfileId, deleted.activeAppearanceProfileId)
        val last = deleted.removeAppearanceProfile(deleted.activeAppearanceProfileId!!)
        assertEquals(1, last.appearanceProfiles.size)
        assertEquals(last.appearanceSnapshot(), last.appearanceProfiles.single().appearance)
        assertEquals(last.appearanceProfiles.single().id, last.activeAppearanceProfileId)
    }
}
