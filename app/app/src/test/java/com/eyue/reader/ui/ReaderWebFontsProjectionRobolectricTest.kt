package com.eyue.reader.ui

import com.eyue.reader.data.ReaderFonts
import com.eyue.reader.data.ReaderSettings
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File

/**
 * Font updates project new bytes under a new revision name; the sweep must delete
 * the previous build's projections (tens of MB) while keeping every current one,
 * including half-written AtomicFile temporaries.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class ReaderWebFontsProjectionRobolectricTest {
    @Test fun staleRevisionProjectionsAreSweptButCurrentOnesSurvive() = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        val dir = File(context.filesDir, "reader-web-fonts")
        dir.mkdirs()
        // Pre-existing current revisions skip the copy path: this test is about the
        // sweep, not about projecting 60MB of fonts in a unit test.
        for (font in ReaderFonts.bundled) File(dir, "${font.revision}.ttf").writeText("current")
        val stale = File(dir, "deadbeefdeadbeef.ttf").apply { writeText("previous build") }
        val temp = File(dir, "0123456789abcdef.ttf.new").apply { writeText("interrupted write") }

        val fonts = readerWebFonts(context, ReaderSettings())

        assertTrue("bundled fonts must still be projected", fonts.isNotEmpty())
        assertFalse("stale revision file must be deleted", stale.isFile)
        assertFalse("interrupted temporary must be deleted", temp.isFile)
        for (font in ReaderFonts.bundled) {
            assertTrue("current revision ${font.revision} must survive", File(dir, "${font.revision}.ttf").isFile)
        }
    }
}
