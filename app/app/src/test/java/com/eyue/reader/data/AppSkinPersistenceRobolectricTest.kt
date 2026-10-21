package com.eyue.reader.data

import android.content.ContextWrapper
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], manifest = Config.NONE)
class AppSkinPersistenceRobolectricTest {
    private lateinit var directory: File
    private lateinit var repository: LibraryRepository
    private val stateFile get() = File(directory, "library.json")

    @Before fun setUp() {
        val base = RuntimeEnvironment.getApplication()
        directory = File(base.cacheDir, "app-skin-${UUID.randomUUID()}").apply { mkdirs() }
        repository = LibraryRepository(object : ContextWrapper(base) { override fun getFilesDir() = directory })
    }

    @After fun tearDown() { directory.deleteRecursively() }

    @Test fun oldLibraryDefaultsToEditorialWithoutChangingExistingReaderPreferences() {
        val legacy = JSONObject().put("version", 13).put("themeMode", "SYSTEM")
            .put("settings", JSONObject().put("fontSize", 23).put("background", "GREEN"))
            .put("comicSettings", JSONObject().put("fontSize", 17).put("brightness", .37))
        stateFile.writeText(legacy.toString())
        val bytes = stateFile.readBytes()
        val loaded = repository.load()
        assertArrayEquals("Loading an old library must not rewrite its catalogue", bytes, stateFile.readBytes())
        repository.save(loaded)
        assertEquals("EDITORIAL", JSONObject(stateFile.readText()).optString("appSkin"))
        assertEquals(ThemeMode.SYSTEM, loaded.themeMode)
        assertEquals(23f, loaded.settings.fontSize, 0f)
        assertEquals(ReaderBackground.GREEN, loaded.settings.background)
        assertEquals(17f, loaded.comicSettings.fontSize, 0f)
        assertEquals(.37f, loaded.comicSettings.brightness, 0f)
    }

    @Test fun unknownSkinFallsBackToEditorialInsteadOfRejectingTheCatalogue() {
        stateFile.writeText("""{"version":13,"appSkin":"FUTURE_SKIN","themeMode":"DARK"}""")
        val loaded = repository.load()
        repository.save(loaded)
        assertEquals("EDITORIAL", JSONObject(stateFile.readText()).optString("appSkin"))
        assertEquals(ThemeMode.DARK, loaded.themeMode)
    }

    @Test fun everySkinRoundTripsThroughTheCatalogue() {
        for (skin in listOf("EDITORIAL", "TOON", "PIXEL")) {
            stateFile.writeText(JSONObject().put("version", 13).put("appSkin", skin).toString())
            val loaded = repository.load()
            repository.save(loaded)
            assertEquals(skin, JSONObject(stateFile.readText()).optString("appSkin"))
            repository.save(repository.load())
            assertEquals(skin, JSONObject(stateFile.readText()).optString("appSkin"))
        }
    }

    @Test fun resolvingSystemDayAndNightPreservesSkinAndIndependentReaderSettings() {
        for (skin in listOf("EDITORIAL", "TOON", "PIXEL")) {
            stateFile.writeText(JSONObject().put("version", 13).put("appSkin", skin)
                .put("themeMode", "SYSTEM")
                .put("settings", JSONObject().put("fontSize", 23).put("background", "GREEN"))
                .put("comicSettings", JSONObject().put("fontSize", 17).put("brightness", .37)).toString())
            val initial = repository.load()
            for (dark in listOf(true, false, true)) {
                val resolved = initial.withResolvedTheme(dark)
                repository.save(resolved)
                val restored = repository.load()
                assertEquals(skin, JSONObject(stateFile.readText()).optString("appSkin"))
                assertEquals(ThemeMode.SYSTEM, restored.themeMode)
                assertEquals(initial.settings.copy(nightMode = dark), restored.settings)
                assertEquals(initial.comicSettings.copy(nightMode = dark), restored.comicSettings)
            }
        }
    }
    @Test fun changingOnlyTheSkinPreservesANewerSidecarPosition() {
        repository.save(LibraryState(books = listOf(Book(id = "skin-position", title = "保留位置",
            format = BookFormat.TXT, mode = LibraryMode.NOVEL, chapters = emptyList()))))
        val before = repository.load()
        repository.saveReadingPositions(listOf(before.books.single().copy(characterOffset = 91, pageIndex = 3,
            progress = .6f, lastReadAt = 1000L)), 240L)
        repository.save(before.copy(appSkin = AppSkin.PIXEL))
        val restored = repository.load()
        assertEquals(AppSkin.PIXEL, restored.appSkin)
        assertEquals(91, restored.books.single().characterOffset)
        assertEquals(3, restored.books.single().pageIndex)
        assertEquals(.6f, restored.books.single().progress, 0f)
        assertEquals(240L, restored.readingSeconds)
    }

}
