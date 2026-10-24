package com.eyue.reader.data

import com.eyue.reader.engine.ReadiumEngine
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], manifest = Config.NONE)
class ReadiumEngineRobolectricTest {
    @Test fun standardPublicationKeepsResourcesAndChineseReadingOrder() = runBlocking {
        val app = RuntimeEnvironment.getApplication()
        val file = File.createTempFile("readium-fixture", ".epub", app.cacheDir)
        try {
            ZipOutputStream(file.outputStream()).use { zip ->
                fun entry(path: String, content: String) { zip.putNextEntry(ZipEntry(path)); zip.write(content.toByteArray()); zip.closeEntry() }
                entry("mimetype", "application/epub+zip")
                entry("META-INF/container.xml", """<container xmlns="urn:oasis:names:tc:opendocument:xmlns:container" version="1.0"><rootfiles><rootfile full-path="EPUB/book.opf" media-type="application/oebps-package+xml"/></rootfiles></container>""")
                entry("EPUB/book.opf", """<package xmlns="http://www.idpf.org/2007/opf" version="3.0" unique-identifier="id"><metadata xmlns:dc="http://purl.org/dc/elements/1.1/"><dc:identifier id="id">urn:eread:fixture</dc:identifier><dc:title>中文图文测试</dc:title><dc:language>zh</dc:language><dc:creator>E阅</dc:creator><meta property="dcterms:modified">2026-10-23T00:00:00Z</meta></metadata><manifest><item id="c" href="one.xhtml" media-type="application/xhtml+xml"/><item id="css" href="style.css" media-type="text/css"/><item id="nav" href="nav.xhtml" media-type="application/xhtml+xml" properties="nav"/></manifest><spine><itemref idref="c"/></spine></package>""")
                entry("EPUB/one.xhtml", """<html xmlns="http://www.w3.org/1999/xhtml"><head><title>第一章</title><link rel="stylesheet" href="style.css"/></head><body><h1>第一章</h1><p>中文正文，保留原书样式。</p></body></html>""")
                entry("EPUB/style.css", "h1 { text-align:center } p { line-height:1.8 }")
                entry("EPUB/nav.xhtml", """<html xmlns="http://www.w3.org/1999/xhtml" xmlns:epub="http://www.idpf.org/2007/ops"><head><title>目录</title></head><body><nav epub:type="toc"><ol><li><a href="one.xhtml">第一章</a></li></ol></nav></body></html>""")
            }
            val before = file.readBytes()
            val info = ReadiumEngine.inspect(app, file)
            assertEquals("中文图文测试", info.title)
            assertFalse(info.fixedLayout)
            assertTrue(info.entries.isNotEmpty())
            assertArrayEquals(before, file.readBytes())
            assertTrue(ReadiumEngine.extractText(app, file, 0).contains("中文正文"))
        } finally { file.delete() }
    }
}
