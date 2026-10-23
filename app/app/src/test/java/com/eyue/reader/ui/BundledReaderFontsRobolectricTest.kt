package com.eyue.reader.ui

import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import com.eyue.reader.data.*
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class BundledReaderFontsRobolectricTest {
    @Test fun newAndResetAppearanceUseTheReferenceTypographyTogether() {
        val settings = ReaderSettings()
        assertEquals("霞鹜文楷屏幕版", settings.fontName)
        assertEquals(21f, settings.fontSize)
        assertEquals(2.2f, settings.letterSpacing)
        assertEquals(2f, settings.lineHeight)
        assertEquals(.85f, settings.paragraphSpacing)
        assertEquals(30f, settings.marginLeft)
        assertEquals(30f, settings.marginRight)
        assertEquals(settings.appearanceSnapshot(), ReaderAppearance())
        val reset = LibraryState(settings = ReaderSettings(fontSize = 30f).saveAppearanceProfile())
            .resetReaderPreferences(LibraryMode.NOVEL).settings
        assertEquals(settings.appearanceSnapshot(), reset.appearanceSnapshot())
    }

    @Test fun readingOldSavedTypographyDoesNotReplaceAnExplicitFontOrSpacing() {
        val old = JSONObject().put("fontSize", 19).put("lineHeight", 1.85).put("paragraphSpacing", .8)
            .put("letterSpacing", 0).put("fontName", "我的字体").put("fontPath", "/private/my-font.otf")
            .put("marginLeft", 24).put("marginRight", 25)
        val settings = LibraryRepository(RuntimeEnvironment.getApplication()).readSettings(old)
        assertEquals("我的字体", settings.fontName)
        assertEquals("/private/my-font.otf", settings.fontPath)
        assertEquals(19f, settings.fontSize)
        assertEquals(1.85f, settings.lineHeight)
        assertEquals(.8f, settings.paragraphSpacing)
        assertEquals(0f, settings.letterSpacing)
        assertEquals(24f, settings.marginLeft)
        assertEquals(25f, settings.marginRight)
        val legacy = LibraryRepository(RuntimeEnvironment.getApplication()).readSettings(JSONObject())
        assertEquals("跟随系统", legacy.fontName)
        assertEquals(19f, legacy.fontSize)
        assertEquals(0f, legacy.letterSpacing)
        assertEquals(1.85f, legacy.lineHeight)
        assertEquals(.8f, legacy.paragraphSpacing)
        assertEquals(24f, legacy.marginLeft)
        assertEquals(legacy.appearanceSnapshot(), ReaderAppearance.fromJson(JSONObject()))
    }

    @Test fun packagedNamesResolveToRealResourceFamiliesAndVersionThePageCache() {
        val context = RuntimeEnvironment.getApplication()
        val versions = mapOf("霞鹜臻楷" to "76efad289fe4dbd8", "霞鹜文楷屏幕版" to "2b65beeb43c44c2e",
            "小赖" to "9ef679e5d6d80c81", "悠哉" to "e8e47d111d2ec691", "朱雀仿宋" to "aecf2c21d1391959")
        val families = versions.map { (name, revision) ->
            val settings = ReaderSettings(fontName = name)
            val spec = readerLayoutSpec(settings, Density(1f), LayoutDirection.Ltr, IntSize(400, 800))
            assertNotEquals("A bundled font must not silently alias the system font", FontFamily.Default, spec.textStyle.fontFamily)
            assertTrue("Font updates must invalidate persistent page measurements", readerLayoutPlatform(context, settings).contains(revision))
            spec.textStyle.fontFamily
        }
        assertEquals(5, families.distinct().size)
    }
}
