package com.eyue.reader.ui

import com.eyue.reader.data.Book
import com.eyue.reader.data.BookFormat
import com.eyue.reader.data.ReaderSettings
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * The snapshot only serves its purpose if it matches the current style: a page remembered with another
 * type size must not be shown, and only the newest capture may stay on disk.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], manifest = Config.NONE)
class ReaderOpenSnapshotRobolectricTest {
    private val book = Book(id = "snap", title = "快照", format = BookFormat.EPUB,
        mode = com.eyue.reader.data.LibraryMode.NOVEL, chapters = emptyList())

    private fun draw(settings: ReaderSettings): android.graphics.Bitmap {
        val bitmap = android.graphics.Bitmap.createBitmap(8, 8, android.graphics.Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(if (settings.nightMode) 0xFF111111.toInt() else 0xFFFFFFFF.toInt())
        return bitmap
    }

    @Test
    fun sameStyleRoundTripsAndOtherStylesNeverMatch() {
        val context = RuntimeEnvironment.getApplication()
        val light = ReaderSettings()
        val dark = light.copy(nightMode = true)
        ReaderOpenSnapshot.store(context, book, light, draw(light))
        assertTrue(ReaderOpenSnapshot.file(context, book, light).isFile)
        assertFalse("夜间模式不得复用日间快照", ReaderOpenSnapshot.file(context, book, dark).isFile)
        assertEquals(ReaderOpenSnapshot.styleKey(light), ReaderOpenSnapshot.styleKey(light.copy(fontSize = light.fontSize)))
        assertTrue(ReaderOpenSnapshot.styleKey(light) != ReaderOpenSnapshot.styleKey(light.copy(fontSize = 30f)))
        // Same font name with a different backing file (imported path) is a different page look.
        assertTrue(ReaderOpenSnapshot.styleKey(light) != ReaderOpenSnapshot.styleKey(light.copy(fontPath = "/private/other.ttf")))
    }

    @Test
    fun newerCaptureReplacesOlderOnesSoDiskDoesNotGrow() {
        val context = RuntimeEnvironment.getApplication()
        ReaderOpenSnapshot.store(context, book, ReaderSettings(), draw(ReaderSettings()))
        ReaderOpenSnapshot.store(context, book, ReaderSettings().copy(fontSize = 30f), draw(ReaderSettings()))
        val kept = context.filesDir.resolve("books/${book.id}").listFiles()
            ?.filter { it.name.startsWith("reader-open-") }.orEmpty()
        assertEquals(1, kept.size)
        ReaderOpenSnapshot.clear(context, book)
        assertTrue(context.filesDir.resolve("books/${book.id}").listFiles()
            ?.none { it.name.startsWith("reader-open-") } == true)
    }

    @Test
    fun unusableCaptureStillReportsDoneSoClosingNeverStalls() {
        val context = RuntimeEnvironment.getApplication()
        // closeReader() defers onClose() to this callback; a missing window or an
        // unplaced turn layer (Rect.Zero) must not swallow it.
        var done = 0
        ReaderOpenSnapshot.captureAndStore(null, androidx.compose.ui.geometry.Rect(0f, 0f, 100f, 200f),
            context, book, ReaderSettings()) { done += 1 }
        assertEquals(1, done)
        ReaderOpenSnapshot.captureAndStore(null, androidx.compose.ui.geometry.Rect.Zero,
            context, book, ReaderSettings()) { done += 1 }
        assertEquals(2, done)
    }
}
