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
class ReaderFontRefreshRobolectricTest {
    private fun repository() = LibraryRepository(RuntimeEnvironment.getApplication())
    private fun previousPreset(name: String = "霞鹜文楷") = ReaderSettings(fontName = name,
        fontSize = 22f, letterSpacing = 3f, lineHeight = 2.15f, paragraphSpacing = .9f,
        marginLeft = 30f, marginRight = 30f)

    @Test fun theFourBundledFacesAndReferenceNumbersReplaceTheOldCatalogue() {
        assertEquals(listOf("霞鹜文楷屏幕版", "霞鹜臻楷", "朱雀仿宋", "小赖", "悠哉"), ReaderFonts.bundled.map { it.name })
        val s = ReaderSettings()
        assertEquals("霞鹜文楷屏幕版", s.fontName)
        assertEquals(21f, s.fontSize); assertEquals(2.2f, s.letterSpacing)
        assertEquals(2f, s.lineHeight); assertEquals(.85f, s.paragraphSpacing)
        assertEquals(s.appearanceSnapshot(), ReaderAppearance())
        assertEquals(5, ReaderFonts.bundled.map { it.resourceId }.distinct().size)
    }

    @Test fun thePreviouslyGeneratedDefaultAndSavedProfilesAreCorrectedOnUpgrade() {
        val r = repository()
        for (name in listOf("霞鹜文楷", "Droid 黑体")) {
            val before = previousPreset(name).saveAppearanceProfile()
            val result = r.readSettings(r.writeSettings(before))
            assertEquals(ReaderSettings().appearanceSnapshot(), result.appearanceSnapshot())
            assertEquals(result.appearanceSnapshot(), result.appearanceProfiles.single().appearance)
            assertEquals(before.activeAppearanceProfileId, result.activeAppearanceProfileId)
        }
    }

    @Test fun removingABundledFaceDoesNotReplaceIndependentTypographyOrImportedFiles() {
        val r = repository()
        val custom = ReaderSettings(fontName = "Droid 黑体", fontSize = 24f, lineHeight = 1.7f, letterSpacing = .4f)
        val restored = r.readSettings(r.writeSettings(custom))
        assertEquals("霞鹜文楷屏幕版", restored.fontName)
        assertEquals(24f, restored.fontSize); assertEquals(1.7f, restored.lineHeight); assertEquals(.4f, restored.letterSpacing)
        val imported = previousPreset("Droid 黑体").copy(fontPath = "/private/user-typeface.ttf")
        assertEquals(imported, r.readSettings(r.writeSettings(imported)))
    }

    @Test fun aDeliberatelyChosenWenKaiKeepsItsFamilyAndSystemRemainsSystem() {
        val r = repository()
        val custom = ReaderSettings(fontName = "霞鹜文楷", fontSize = 25f)
        val restored = r.readSettings(r.writeSettings(custom))
        assertEquals("霞鹜文楷屏幕版", restored.fontName)
        assertEquals(25f, restored.fontSize)
        assertEquals("跟随系统", r.readSettings(r.writeSettings(ReaderSettings(fontName = "跟随系统"))).fontName)
    }

    @Test fun restoredFangsongKeepsItsChosenFamilyAndTypographyIncludingTheOldTuple() {
        val original = previousPreset("朱雀仿宋")
        val restored = repository().readSettings(repository().writeSettings(original))
        assertEquals(original, restored)
        assertEquals("朱雀仿宋", ReaderFonts.find("朱雀仿宋")!!.name)
    }

    @Test fun repeatedReadWriteDoesNotRepeatOrDriftTheMigration() {
        val r = repository()
        val once = r.readSettings(r.writeSettings(previousPreset().saveAppearanceProfile()))
        assertEquals(once, r.readSettings(r.writeSettings(once)))
    }
}
