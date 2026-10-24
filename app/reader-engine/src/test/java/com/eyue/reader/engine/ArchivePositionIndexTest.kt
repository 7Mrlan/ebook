package com.eyue.reader.engine

import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.readium.r2.shared.publication.Layout
import org.readium.r2.shared.publication.Link
import org.readium.r2.shared.util.RelativeUrl
import org.readium.r2.shared.util.mediatype.MediaType
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * A long serialized novel is the case that broke import: the toolkit's own EPUB index walks every
 * spine item, so the budget here is deliberately far above a directory scan and far below a walk.
 *
 * Robolectric is only here because Readium URLs are parsed with android.net.Uri.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], manifest = Config.NONE)
class ArchivePositionIndexTest {
    private val chapterBytes = 4096
    private val chapterCount = 1200

    private fun fixture(chapters: Int = chapterCount, fixed: Boolean = false): Pair<File, List<Link>> {
        val file = File.createTempFile("positions", ".epub").apply { deleteOnExit() }
        val body = "正".repeat(chapterBytes / 3)
        ZipOutputStream(file.outputStream()).use { zip ->
            for (index in 0 until chapters) {
                zip.putNextEntry(ZipEntry("EPUB/c$index.xhtml"))
                zip.write("<html><body><p>$body</p></body></html>".toByteArray())
                zip.closeEntry()
            }
        }
        val links = List(chapters) { index ->
            Link(RelativeUrl("EPUB/c$index.xhtml")!!, mediaType = MediaType.XHTML, title = "第 ${index + 1} 章")
        }
        return file to links
    }

    private fun index(file: File, links: List<Link>, layout: Layout? = Layout.REFLOWABLE) =
        ArchivePositionIndex(file, links, layout)

    /**
     * The index recognizes spine items by the href Readium publishes, so a fixture that goes through
     * the real parser proves the archive paths still line up after URL normalization.
     */
    @Test
    fun spinePathsFromTheRealParserMatchArchiveEntries() = runBlocking {
        val file = File.createTempFile("parsed", ".epub").apply { deleteOnExit() }
        try {
            val chapters = 40
            val body = "正".repeat(2000)
            ZipOutputStream(file.outputStream()).use { zip ->
                fun entry(path: String, content: String) {
                    zip.putNextEntry(ZipEntry(path)); zip.write(content.toByteArray()); zip.closeEntry()
                }
                entry("mimetype", "application/epub+zip")
                entry("META-INF/container.xml", """<container xmlns="urn:oasis:names:tc:opendocument:xmlns:container" version="1.0"><rootfiles><rootfile full-path="EPUB/book.opf" media-type="application/oebps-package+xml"/></rootfiles></container>""")
                val manifest = StringBuilder()
                val spine = StringBuilder()
                for (index in 0 until chapters) {
                    entry("EPUB/c $index.xhtml", "<html><body><p>$body</p></body></html>")
                    manifest.append("""<item id="c$index" href="c%20$index.xhtml" media-type="application/xhtml+xml"/>""")
                    spine.append("""<itemref idref="c$index"/>""")
                }
                entry("EPUB/book.opf", """<package xmlns="http://www.idpf.org/2007/opf" version="3.0" unique-identifier="id"><metadata xmlns:dc="http://purl.org/dc/elements/1.1/"><dc:identifier id="id">urn:eread:positions</dc:identifier><dc:title>路径对齐</dc:title><dc:language>zh</dc:language><meta property="dcterms:modified">2026-10-23T00:00:00Z</meta></metadata><manifest>$manifest</manifest><spine>$spine</spine></package>""")
            }
            val metadata = ReadiumEngine.inspect(RuntimeEnvironment.getApplication(), file)
            val links = metadata.readingOrder.map { entry ->
                val href = JSONObject((entry.anchor as ReaderAnchor.Publication).locator).getString("href")
                Link(RelativeUrl(href)!!, mediaType = MediaType.XHTML)
            }
            val positions = index(file, links).positionsByReadingOrder()
            assertEquals(chapters, positions.size)
            // Percent-encoded spacing must still resolve, or every chapter would collapse to one position.
            assertTrue("每章位置数：${positions.map { it.size }}", positions.all { it.size == 6 })
        } finally { file.delete() }
    }

    @Test
    fun longBookIndexIsProportionalToChapterCountNotToText() = runBlocking {
        val (file, links) = fixture()
        try {
            val start = System.nanoTime()
            val positions = index(file, links).positionsByReadingOrder()
            val elapsedMs = (System.nanoTime() - start) / 1_000_000
            assertEquals(chapterCount, positions.size)
            // Five positions per chapter of this size; a content walk would need orders of magnitude more.
            assertTrue("每章位置数应由长度决定：${positions.first().size}", positions.first().size == 5)
            assertTrue("$chapterCount 章建索引耗时 ${elapsedMs}ms", elapsedMs < 2_000)
        } finally { file.delete() }
    }

    @Test
    fun positionsStaySequentialAndProgressIsMonotonic() = runBlocking {
        val (file, links) = fixture(chapters = 20)
        try {
            val positions = index(file, links).positionsByReadingOrder().flatten()
            assertEquals((1..positions.size).toList(), positions.map { it.locations.position })
            val progress = positions.map { it.locations.totalProgression!! }
            assertEquals(progress.sorted(), progress)
            assertTrue("末位进度仍应小于 1：${progress.last()}", progress.last() < 1.0)
        } finally { file.delete() }
    }

    @Test
    fun fixedLayoutKeepsOnePositionPerSpineItem() = runBlocking {
        val (file, links) = fixture(chapters = 6)
        try {
            val positions = index(file, links, Layout.FIXED).positionsByReadingOrder()
            assertTrue(positions.all { it.size == 1 })
            assertEquals("第 3 章", positions[2].single().title)
        } finally { file.delete() }
    }

    @Test
    fun unreadableEntriesStillYieldAMonotonicIndex() = runBlocking {
        val (file, links) = fixture(chapters = 4)
        try {
            val missing = links.take(2) + Link(RelativeUrl("EPUB/gone.xhtml")!!, mediaType = MediaType.XHTML)
            val positions = index(file, missing).positionsByReadingOrder()
            assertEquals(3, positions.size)
            assertEquals(1, positions.last().size)
            assertEquals(positions.flatten().size, positions.flatten().last().locations.position)
        } finally { file.delete() }
    }
}
