package com.eyue.reader.ui

import android.app.Application
import android.content.ContextWrapper
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.semantics.SemanticsActions
import android.os.Looper
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.viewModelScope
import androidx.work.Configuration
import androidx.work.WorkManager
import com.eyue.reader.ReaderViewModel
import com.eyue.reader.data.*
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.emptyFlow
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.LooperMode
import java.io.File
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], qualifiers = "w360dp-h800dp-mdpi")
@LooperMode(LooperMode.Mode.PAUSED)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class EReadAppNavigationRobolectricTest {
    @get:Rule val compose = createComposeRule()
    private lateinit var root: File
    private lateinit var application: Application
    private lateinit var vm: ReaderViewModel
    private lateinit var cover: File
    private lateinit var view: View
    private val store = ViewModelStore()

    @Before fun setUp() {
        val base = RuntimeEnvironment.getApplication()
        runCatching { WorkManager.getInstance(base) }.getOrElse {
            WorkManager.initialize(base, Configuration.Builder().build())
            WorkManager.getInstance(base)
        }
        val prefix = "app-navigation-${UUID.randomUUID()}-"
        root = File(base.cacheDir, prefix).apply { mkdirs() }
        val isolated = object : ContextWrapper(base) {
            override fun getFilesDir() = File(root, "files").apply { mkdirs() }
            override fun getCacheDir() = File(root, "cache").apply { mkdirs() }
            override fun getSharedPreferences(name: String, mode: Int) = base.getSharedPreferences(prefix + name, mode)
        }
        application = object : Application() { init { attachBaseContext(isolated) } }
        cover = File(application.filesDir, "navigation-cover.png")
        val image = Bitmap.createBitmap(48, 72, Bitmap.Config.ARGB_8888)
        image.eraseColor(android.graphics.Color.MAGENTA)
        try { cover.outputStream().use { assertTrue(image.compress(Bitmap.CompressFormat.PNG, 100, it)) } }
        finally { image.recycle() }
        LibraryRepository(application).save(LibraryState(books = (0 until 24).map { index ->
            Book(id = "navigation-$index", title = "导航图书 $index", format = BookFormat.TXT,
                mode = LibraryMode.NOVEL, coverPath = cover.absolutePath, chapters = emptyList(),
                addedAt = (24 - index).toLong(), contentVersion = 99)
        }))
        compose.runOnIdle { vm = ReaderViewModel(application); store.put("reader", vm) }
        compose.setContent { view = LocalView.current; EReadApp(vm, emptyFlow()) }
        awaitState { !vm.loading && vm.state.books.size == 24 }
    }

    @After fun tearDown() {
        if (::vm.isInitialized) {
            val job = vm.viewModelScope.coroutineContext[Job]!!
            store.clear()
            awaitState { job.isCompleted }
        }
        root.deleteRecursively()
    }

    @Test fun shelfLayoutSurvivesRepeatedBottomNavigationWithoutKeepingHiddenScreens() {
        selectTab("书架")
        compose.onNodeWithContentDescription("切换书架布局").performClick()
        compose.onNodeWithTag("shelf_book_title_navigation-0").assertDoesNotExist()
        repeat(3) {
            selectTab("阅读")
            compose.onNodeWithTag("bookshelf").assertDoesNotExist()
            selectTab("设置")
            compose.onNodeWithTag("reading_home").assertDoesNotExist()
            selectTab("书架")
            compose.onNodeWithTag("settings_screen").assertDoesNotExist()
            // Only grid cells have this title tag; a reset would silently restore grid mode.
            compose.onNodeWithTag("shelf_book_title_navigation-0").assertDoesNotExist()
        }
    }

    @Test fun shelfScrollAnchorSurvivesBottomNavigation() {
        selectTab("书架")
        compose.onNode(hasScrollToIndexAction() and
            SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange) and
            hasAnyAncestor(hasTestTag("bookshelf")))
            .performScrollToIndex(12)
        compose.onNodeWithTag("shelf_book_title_navigation-12").assertIsDisplayed()
        selectTab("设置")
        selectTab("书架")
        compose.onNodeWithTag("shelf_book_title_navigation-12").assertIsDisplayed()
    }

    @Test fun settingsSubpageSurvivesBottomNavigationWithoutKeepingHiddenScreens() {
        selectTab("设置")
        compose.onNodeWithTag("settings_cloud").performScrollTo().performClick()
        compose.onNodeWithTag("cloud_open_account").assertIsDisplayed()
        selectTab("阅读")
        compose.onNodeWithTag("cloud_account").assertDoesNotExist()
        compose.onNodeWithTag("settings_screen").assertDoesNotExist()
        selectTab("设置")
        compose.onNodeWithTag("settings_subpage_header").assertTextContains("WebDAV", substring = true)
        compose.onNodeWithTag("cloud_open_account").assertIsDisplayed()
        compose.onNodeWithTag("cloud_account").assertDoesNotExist()
    }

    @Test fun returningToAnAlreadyDecodedCoverDoesNotRequireAnotherDiskRead() {
        awaitState { compose.onAllNodesWithContentDescription("《导航图书 0》封面").fetchSemanticsNodes().isNotEmpty() }
        selectTab("设置")
        // A memory cache must serve a warm cover even when its source cannot be read again.
        // Each test owns a unique path, so another test cannot supply this bitmap accidentally.
        assertTrue(cover.delete())
        selectTab("阅读")
        compose.waitForIdle()
        compose.onNodeWithContentDescription("《导航图书 0》封面").assertIsDisplayed()
    }

    @Test fun scrolledCoverLayerNeverPaintsOverModeHeaderAfterModeSwitch() {
        compose.onNodeWithTag("mode_comic").performClick()
        compose.onNodeWithTag("mode_novel").performClick()
        compose.onNodeWithContentDescription("《导航图书 0》封面").assertIsDisplayed()
        compose.onNodeWithTag("reading_home").performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, 120f) }
        compose.waitForIdle()
        val header = compose.onNodeWithTag("mode_tabs").getUnclippedBoundsInRoot()
        val coverBounds = compose.onNodeWithContentDescription("《导航图书 0》封面").fetchSemanticsNode().boundsInRoot
        val captured = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        compose.runOnIdle { view.draw(Canvas(captured)) }
        val pixels = captured.asImageBitmap().toPixelMap()
        // Some native Robolectric region-decoder backends return black for a valid
        // solid PNG. Sample the decoded fixture, so the draw-boundary assertion uses
        // the pixels actually supplied to Image rather than assuming decoder fidelity.
        val decoded = requireNotNull(BitmapLoader.decodeThumbnail(cover))
        val marker = try { decoded.getPixel(20, 20) } finally { decoded.recycle() }
        var coverPixelsInHeader = 0
        for (y in header.top.value.toInt() until header.bottom.value.toInt()) {
            for (x in 0 until pixels.width) if (pixels[x, y].toArgb() == marker) coverPixelsInHeader++
        }
        assertEquals("A scrolled graphics layer must not draw over the fixed header", 0, coverPixelsInHeader)
        assertTrue("The cover must remain visible inside its own viewport",
            (coverBounds.top.toInt() until coverBounds.bottom.toInt()).any { y ->
                (coverBounds.left.toInt() until coverBounds.right.toInt()).any { x -> pixels[x, y].toArgb() == marker }
            })
        captured.recycle()
    }

    private fun selectTab(label: String) {
        compose.onNode(hasText(label) and hasClickAction()).performClick()
    }

    private fun awaitState(condition: () -> Boolean) {
        compose.waitUntil(30_000) {
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            condition()
        }
    }
}
