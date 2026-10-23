package com.eyue.reader.ui

import com.eyue.reader.data.*
import org.junit.Assert.assertEquals
import org.junit.Test

class ReaderWebFontCatalogueTest {
    @Test fun ordinaryBundledFontChangesDoNotReplaceTheReaderSessionIdentity() {
        val profile = ReaderThemeProfile(id = "profile", name = "配置", appearance = ReaderAppearance(fontName = "霞鹜文楷屏幕版"))
        val initial = ReaderSettings(appearanceProfiles = listOf(profile))
        val changed = initial.copy(fontName = "霞鹜臻楷", appearanceProfiles = listOf(profile.copy(
            appearance = profile.appearance.copy(fontName = "霞鹜臻楷"))))
        assertEquals(readerWebFontCatalogue(initial), readerWebFontCatalogue(changed))
    }
    @Test fun selectingAlreadyRegisteredImportedFontsDoesNotDuplicateTheResourceGraph() {
        val profile = ReaderThemeProfile(id = "profile", name = "配置", appearance = ReaderAppearance(fontName = "A", fontPath = "/fonts/a.ttf"))
        val initial = ReaderSettings(fonts = listOf(ImportedFont("A", "/fonts/a.ttf"), ImportedFont("B", "/fonts/b.ttf")),
            appearanceProfiles = listOf(profile))
        val changed = initial.copy(fontName = "B", fontPath = "/fonts/b.ttf", appearanceProfiles = listOf(profile.copy(
            appearance = profile.appearance.copy(fontName = "B", fontPath = "/fonts/b.ttf"))))
        assertEquals(readerWebFontCatalogue(initial), readerWebFontCatalogue(changed))
    }
}
