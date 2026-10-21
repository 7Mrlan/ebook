package com.eyue.reader.ui

import android.graphics.Bitmap
import android.graphics.BitmapRegionDecoder
import android.graphics.Color
import com.eyue.reader.data.BitmapLoader
import org.junit.After
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], shadows = [BookCoverBitmapRegionDecoderShadow::class])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class BookCoverCacheRobolectricTest {
    @get:Rule val files = TemporaryFolder()
    private val decoded = mutableListOf<Bitmap>()

    @After fun releaseImages() { decoded.distinct().forEach { if (!it.isRecycled) it.recycle() } }

    @Test fun replacingTheFileAtTheSamePathRefreshesTheCachedCover() {
        val source = files.newFile("cover.png")
        writeCover(source, Color.RED)
        val identity = BookCoverIdentity(source.path, false, 1, 0)
        val cache = BookCoverBitmapCache()
        val first = requireNotNull(cache.load(identity)).also { decoded += it }
        assertEquals(Color.RED, first.getPixel(4, 4))

        val oldTime = source.lastModified()
        writeCover(source, Color.BLUE)
        assertTrue(source.setLastModified(oldTime + 2_000))
        val replacement = requireNotNull(cache.load(identity)).also { decoded += it }
        assertNotSame(first, replacement)
        assertEquals(Color.BLUE, replacement.getPixel(4, 4))
        assertSame(replacement, cache.peek(identity))
    }

    @Test fun cacheEvictionDoesNotRecycleABitmapThatComposeCanStillBeDrawing() {
        val firstFile = files.newFile("first.png").also { writeCover(it, Color.RED) }
        val secondFile = files.newFile("second.png").also { writeCover(it, Color.BLUE) }
        val firstId = BookCoverIdentity(firstFile.path, false, 1, 0)
        val secondId = BookCoverIdentity(secondFile.path, false, 1, 0)
        val probe = requireNotNull(BitmapLoader.decodeThumbnail(firstFile))
        val singleCoverBytes = probe.allocationByteCount
        probe.recycle()
        val cache = BookCoverBitmapCache(maxBytes = singleCoverBytes + singleCoverBytes / 2)
        val first = requireNotNull(cache.load(firstId)).also { decoded += it }
        assertSame(first, cache.peek(firstId))
        requireNotNull(cache.load(secondId)).also { decoded += it }
        assertNull(cache.peek(firstId))
        assertFalse(first.isRecycled)
        assertEquals(Color.RED, first.getPixel(4, 4))
    }

    private fun writeCover(file: File, color: Int) {
        val bitmap = Bitmap.createBitmap(48, 72, Bitmap.Config.ARGB_8888)
        try {
            bitmap.eraseColor(color)
            file.outputStream().use { assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
        } finally { bitmap.recycle() }
    }
}

/** The JVM region decoder supplies blank pixels; exercise BitmapLoader's real BitmapFactory fallback. */
@Implements(BitmapRegionDecoder::class)
class BookCoverBitmapRegionDecoderShadow {
    companion object {
        @JvmStatic
        @Implementation
        @Suppress("UNUSED_PARAMETER")
        fun newInstance(path: String, isShareable: Boolean): BitmapRegionDecoder? = null
    }
}
