package com.eyue.reader.data

import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.nio.charset.Charset
import java.util.concurrent.CancellationException

class StreamingTextImporterTest {
    @get:Rule val temporary = TemporaryFolder()

    private val chapterRule = "^第[一二三]章[^\\r\\n]*$"

    private fun input(text: String, charset: Charset = Charsets.UTF_8, bom: ByteArray = byteArrayOf()): File =
        temporary.newFile().apply { writeBytes(bom + text.toByteArray(charset)) }

    private fun body(result: StreamingTextImporter.Result): String =
        result.chapters.joinToString("") { File(requireNotNull(it.textPath)).readText() }

    @Test fun importsUtf8Gb18030AndBomUtf16WithoutChangingOriginal() {
        val text = "书名：山海\r\n作者：林秋\r说明\n第一章 春\r\n中文　 空格🙂\n第二章 雨\n终"
        val normalized = text.replace("\r\n", "\n").replace('\r', '\n')
        val variants = listOf(
            Triple(Charsets.UTF_8, byteArrayOf(), "UTF-8"),
            Triple(Charsets.UTF_8, byteArrayOf(0xef.toByte(), 0xbb.toByte(), 0xbf.toByte()), "UTF-8"),
            Triple(Charset.forName("GB18030"), byteArrayOf(), "GB18030"),
            Triple(Charsets.UTF_16LE, byteArrayOf(0xff.toByte(), 0xfe.toByte()), "UTF-16LE"),
            Triple(Charsets.UTF_16BE, byteArrayOf(0xfe.toByte(), 0xff.toByte()), "UTF-16BE")
        )
        for ((charset, bom, encoding) in variants) {
            val source = input(text, charset, bom)
            val original = source.readBytes()
            val result = StreamingTextImporter.import(source, temporary.newFolder(), chapterRule)
            assertEquals(encoding, result.encoding)
            assertEquals(TextMetadata("山海", "林秋"), result.metadata)
            assertEquals(TextParser.split(normalized, chapterRule).map { it.text }, result.chapters.map { File(it.textPath!!).readText() })
            assertEquals(listOf("前言", "第一章 春", "第二章 雨"), result.chapters.map { it.title })
            assertArrayEquals(original, source.readBytes())
            result.chapters.forEach { assertEquals(File(it.textPath!!).readText().length, it.characterCount) }
        }
    }

    @Test fun recognizesReliableBomlessUtf16BothEndianOrders() {
        val text = "Title: Sample\nAuthor: Alice\n第一章 春\n中文与emoji🙂\n"
        for (charset in listOf(Charsets.UTF_16LE, Charsets.UTF_16BE)) {
            val result = StreamingTextImporter.import(input(text, charset), temporary.newFolder(), chapterRule)
            assertEquals(charset.name(), result.encoding)
            assertEquals(TextParser.split(text, chapterRule).map { it.text }, result.chapters.map { File(it.textPath!!).readText() })
        }
    }

    @Test fun preservesHugeSingleLineWhitespaceAcrossPhysicalFragmentsAndSurrogates() {
        val text = "　\n" + "甲".repeat(262_143) + "🙂　  " + "乙\t ".repeat(110_000) + "终\r\n　"
        val source = input(text)
        val result = StreamingTextImporter.import(source, temporary.newFolder(), chapterRule)
        assertTrue(result.chapters.size >= 3)
        assertEquals(text.replace("\r\n", "\n").trim(), body(result))
        result.chapters.forEach {
            val fragment = File(it.textPath!!).readText()
            assertTrue(fragment.length <= 256 * 1024)
            assertEquals(fragment.length, it.characterCount)
            assertTrue(fragment.isEmpty() || !fragment.first().isLowSurrogate())
            assertTrue(fragment.isEmpty() || !fragment.last().isHighSurrogate())
        }
        assertTrue(result.chapters.drop(1).all { it.tocParentTitle == "正文" })
    }

    @Test fun handlesMultibyteCharactersAcrossDecoderBlocksAndMetadataHeaderLimit() {
        val text = "甲".repeat(8191) + "🙂\r\n" + "乙".repeat(6000) + "\n作者：不在头部\n第一章 春\n终"
        val result = StreamingTextImporter.import(input(text), temporary.newFolder(), chapterRule)
        assertEquals("", result.metadata.author)
        assertEquals(TextParser.split(text.replace("\r\n", "\n"), chapterRule).map { it.text }, result.chapters.map { File(it.textPath!!).readText() })
    }

    @Test fun rejectsMalformedBomDocumentsStrictlyAndKeepsExistingFiles() {
        val variants = listOf(
            byteArrayOf(0xef.toByte(), 0xbb.toByte(), 0xbf.toByte(), 0xc3.toByte(), 0x28),
            byteArrayOf(0xff.toByte(), 0xfe.toByte(), 0x00, 0xd8.toByte()),
            byteArrayOf(0xfe.toByte(), 0xff.toByte(), 0xd8.toByte(), 0x00),
            byteArrayOf(0x81.toByte())
        )
        for (bytes in variants) {
            val source = temporary.newFile().apply { writeBytes(bytes) }
            val destination = temporary.newFolder()
            val existing = File(destination, "keep.txt").apply { writeText("existing") }
            assertThrows(Exception::class.java) { StreamingTextImporter.import(source, destination, chapterRule) }
            assertArrayEquals(bytes, source.readBytes())
            assertEquals(listOf(existing.name), destination.list()!!.toList())
            assertEquals("existing", existing.readText())
        }
    }

    @Test fun cancellationDuringIndexingRemovesOnlyNewCaches() {
        val destination = temporary.newFolder()
        val existing = File(destination, "chapter-0.txt").apply { writeText("existing") }
        val source = input("第一章 春\n" + "正文🙂".repeat(250_000))
        var observedOutput = false
        assertThrows(CancellationException::class.java) {
            StreamingTextImporter.import(source, destination, chapterRule) {
                if (destination.listFiles()!!.any { it != existing && it.extension == "txt" }) {
                    observedOutput = true
                    throw CancellationException("cancel")
                }
            }
        }
        assertTrue(observedOutput)
        assertEquals(listOf(existing.name), destination.list()!!.toList())
        assertEquals("existing", existing.readText())
        assertTrue(source.exists())
    }

    @Test fun rejectsCrossLineRulesWithoutLeavingOutputOrChangingOriginal() {
        val source = input("第一章\n标题\n正文")
        val destination = temporary.newFolder()
        assertThrows(IllegalArgumentException::class.java) {
            StreamingTextImporter.import(source, destination, "^第一章\\n标题$")
        }
        assertTrue(destination.list()!!.isEmpty())
        assertEquals("第一章\n标题\n正文", source.readText())
    }

    @Test fun supportsDefaultAndLegacyOptionalWhitespaceRulesOnLogicalLines() {
        val text = "前置说明\n\n　第一章 初遇　\n\n内容🙂\n\n第二章 重逢\n末尾"
        for (rule in listOf(DEFAULT_CHAPTER_RULE, LEGACY_DEFAULT_CHAPTER_RULE)) {
            val result = StreamingTextImporter.import(input(text), temporary.newFolder(), rule)
            assertEquals(TextParser.split(text, rule).map { it.title }, result.chapters.map { it.title })
            assertEquals(TextParser.split(text, rule).map { it.text }, result.chapters.map { File(it.textPath!!).readText() })
        }
    }

    @Test fun failureAfterWritingAChapterRemovesOnlyAttemptOwnedFiles() {
        val destination = temporary.newFolder()
        val existing = File(destination, "keep.txt").apply { writeText("existing") }
        val source = input("第一章\n正文\n第二章\n正文\n \n")
        var sawChapter = false
        assertThrows(IllegalArgumentException::class.java) {
            StreamingTextImporter.import(source, destination, "^第[一二]章$|^[ \t]+$") {
                if (destination.listFiles()!!.any { it != existing && it.extension == "txt" }) sawChapter = true
            }
        }
        assertTrue(sawChapter)
        assertEquals(listOf(existing.name), destination.list()!!.toList())
        assertEquals("existing", existing.readText())
        assertTrue(source.exists())
    }

    @Test fun retainsEmptyBodyAsOneEmptyChapter() {
        val result = StreamingTextImporter.import(input("　\r\n \t"), temporary.newFolder(), chapterRule)
        assertEquals(1, result.chapters.size)
        assertEquals("正文", result.chapters.single().title)
        assertEquals("", body(result))
        assertEquals(0, result.chapters.single().characterCount)
    }
}
