package com.eyue.reader.data

import java.io.BufferedOutputStream
import java.io.File
import java.io.InputStreamReader
import java.io.RandomAccessFile
import java.io.OutputStreamWriter
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import java.util.regex.Pattern

/** File I/O belongs to the caller's IO dispatcher; cancellation is checked between bounded blocks. */
object StreamingTextImporter {
    data class Result(val metadata: TextMetadata, val chapters: List<Chapter>, val encoding: String)

    private const val BLOCK_CHARS = 8192
    private const val MAX_FRAGMENT_CHARS = 256 * 1024
    private const val MAX_TITLE_CHARS = 8192

    /** Rules run on logical lines, so whitespace escapes also refer to whitespace within that line. */
    fun import(source: File, directory: File, rule: String, checkActive: () -> Unit = {}): Result {
        val pattern = linePattern(rule)
        checkActive()
        require(directory.isDirectory || directory.mkdirs()) { "无法创建章节缓存目录" }
        val created = mutableListOf<File>()
        var normalized: File? = null
        try {
            val encoding = detectEncoding(source, checkActive)
            normalized = File.createTempFile(".txt-import-", ".utf16", directory)
            val header = normalize(source, normalized, encoding, checkActive)
            val chapters = mutableListOf<Chapter>()
            DiskText(normalized, checkActive).use { text ->
                var chapterStart = 0L
                var chapterTitle = "正文"
                var foundHeading = false
                var lineStart = 0L
                var cursor = 0L
                fun finishChapter(end: Long, title: String, omitEmpty: Boolean = false) {
                    writeChapter(text, chapterStart, end, title, omitEmpty, directory, created, chapters, checkActive)
                }
                fun inspectLine(end: Long) {
                    checkActive()
                    require(end - lineStart <= Int.MAX_VALUE) { "TXT 单行超过可索引长度" }
                    val matcher = pattern.matcher(DiskSlice(text, lineStart, (end - lineStart).toInt()))
                    while (matcher.find()) {
                        checkActive()
                        val size = matcher.end() - matcher.start()
                        require(size in 1..MAX_TITLE_CHARS) { "目录标题为空或超过 $MAX_TITLE_CHARS 字符，请收紧目录规则" }
                        val title = text.string(lineStart + matcher.start(), size).trim()
                        require(title.isNotEmpty()) { "目录规则匹配到了空白内容，请收紧规则" }
                        val nextStart = lineStart + matcher.start()
                        if (foundHeading) finishChapter(nextStart, chapterTitle)
                        else finishChapter(nextStart, "前言", omitEmpty = true)
                        foundHeading = true
                        chapterStart = nextStart
                        chapterTitle = title
                    }
                }
                while (cursor < text.length) {
                    if (text[cursor] == '\n') {
                        inspectLine(cursor)
                        lineStart = cursor + 1
                    }
                    cursor++
                }
                inspectLine(text.length)
                finishChapter(text.length, chapterTitle)
            }
            checkActive()
            return Result(TextParser.metadata(header), chapters, encoding.charset.name())
        } catch (failure: Throwable) {
            // Each attempt owns only its uniquely created files; existing caches and the original survive failure.
            created.forEach { it.delete() }
            throw failure
        } finally {
            normalized?.delete()
        }
    }

    private data class Encoding(val charset: Charset, val bomBytes: Int = 0)

    private fun strictReader(source: File, encoding: Encoding): InputStreamReader {
        val input = source.inputStream()
        try {
            repeat(encoding.bomBytes) { require(input.read() >= 0) { "TXT BOM 不完整" } }
            return InputStreamReader(input, encoding.charset.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT))
        } catch (failure: Throwable) {
            input.close()
            throw failure
        }
    }

    private fun detectEncoding(source: File, checkActive: () -> Unit): Encoding {
        checkActive()
        val sample = ByteArray(BLOCK_CHARS)
        val count = source.inputStream().use { input ->
            var count = 0
            while (count < sample.size) {
                checkActive()
                val read = input.read(sample, count, sample.size - count)
                if (read < 0) break
                count += read
            }
            count
        }
        fun byte(index: Int) = if (index < count) sample[index].toInt() and 255 else -1
        require(!(byte(0) == 0xff && byte(1) == 0xfe && byte(2) == 0 && byte(3) == 0) &&
            !(byte(0) == 0 && byte(1) == 0 && byte(2) == 0xfe && byte(3) == 0xff)) { "暂不支持 UTF-32 TXT" }
        if (byte(0) == 0xef && byte(1) == 0xbb && byte(2) == 0xbf) return Encoding(Charsets.UTF_8, 3)
        if (byte(0) == 0xff && byte(1) == 0xfe) return Encoding(Charsets.UTF_16LE, 2)
        if (byte(0) == 0xfe && byte(1) == 0xff) return Encoding(Charsets.UTF_16BE, 2)
        var evenZeros = 0
        var oddZeros = 0
        for (index in 0 until count - 1 step 2) {
            if (byte(index) == 0 && byte(index + 1) != 0) evenZeros++
            if (byte(index + 1) == 0 && byte(index) != 0) oddZeros++
        }
        // A BOM-less Chinese-only byte stream is ambiguous with legacy encodings. Only asymmetric
        // NUL lanes with enough ASCII evidence authorize UTF-16, rather than guessing from validity.
        val pairs = count / 2
        if (oddZeros >= 2 && oddZeros * 20 >= pairs && oddZeros >= evenZeros * 10)
            return Encoding(Charsets.UTF_16LE)
        if (evenZeros >= 2 && evenZeros * 20 >= pairs && evenZeros >= oddZeros * 10)
            return Encoding(Charsets.UTF_16BE)
        try {
            strictReader(source, Encoding(Charsets.UTF_8)).use { reader ->
                val buffer = CharArray(BLOCK_CHARS)
                while (true) {
                    checkActive()
                    if (reader.read(buffer) < 0) break
                }
            }
            return Encoding(Charsets.UTF_8)
        } catch (_: CharacterCodingException) {
            return Encoding(Charset.forName("GB18030"))
        }
    }

    private fun normalize(source: File, destination: File, encoding: Encoding, checkActive: () -> Unit): String {
        val header = StringBuilder(12_000)
        val chars = CharArray(BLOCK_CHARS)
        val bytes = ByteArray(BLOCK_CHARS * 2)
        var previousCr = false
        strictReader(source, encoding).use { reader ->
            BufferedOutputStream(destination.outputStream()).use { output ->
                while (true) {
                    checkActive()
                    val count = reader.read(chars)
                    if (count < 0) break
                    var size = 0
                    for (index in 0 until count) {
                        val char = chars[index]
                        val skip = previousCr && char == '\n'
                        previousCr = char == '\r'
                        if (skip) continue
                        val normalized = if (char == '\r') '\n' else char
                        if (header.length < 12_000) header.append(normalized)
                        bytes[size++] = (normalized.code ushr 8).toByte()
                        bytes[size++] = normalized.code.toByte()
                    }
                    checkActive()
                    output.write(bytes, 0, size)
                }
            }
        }
        return header.toString()
    }

    private fun writeChapter(text: DiskText, rawStart: Long, rawEnd: Long, title: String, omitEmpty: Boolean,
                             directory: File, created: MutableList<File>, chapters: MutableList<Chapter>,
                             checkActive: () -> Unit) {
        var start = rawStart
        var end = rawEnd
        while (start < end && text[start].isWhitespace()) start++
        while (end > start && text[end - 1].isWhitespace()) end--
        if (omitEmpty && start == end) return
        val split = end - start > MAX_FRAGMENT_CHARS
        var part = 0
        do {
            checkActive()
            var fragmentEnd = minOf(end, start + MAX_FRAGMENT_CHARS)
            if (fragmentEnd < end && text[fragmentEnd - 1].isHighSurrogate() && text[fragmentEnd].isLowSurrogate())
                fragmentEnd--
            val file = File.createTempFile("chapter-", ".txt", directory)
            created += file
            val chars = CharArray(BLOCK_CHARS)
            OutputStreamWriter(file.outputStream(), Charsets.UTF_8.newEncoder()
                .onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT)).buffered().use { writer ->
                var cursor = start
                while (cursor < fragmentEnd) {
                    checkActive()
                    val count = minOf(chars.size.toLong(), fragmentEnd - cursor).toInt()
                    for (index in 0 until count) chars[index] = text[cursor + index]
                    writer.write(chars, 0, count)
                    cursor += count
                }
            }
            chapters += Chapter(title = if (part == 0) title else "$title（续 ${part + 1}）",
                textPath = file.absolutePath, characterCount = (fragmentEnd - start).toInt(),
                tocParentTitle = if (split) title else null)
            start = fragmentEnd
            part++
        } while (start < end)
    }

    private fun linePattern(rule: String): Pattern {
        TextParser.validateRule(rule)
        val error = "流式 TXT 目录规则仅支持单行匹配，不能包含跨行表达式"
        require(!Regex("\\(\\?[idmsuxU-]*s").containsMatchIn(rule)) { error }
        var cursor = 0
        while (cursor < rule.length) {
            val char = rule[cursor]
            require(char != '\n' && char != '\r') { error }
            if (char == '[') {
                val start = cursor++
                var depth = 1
                while (cursor < rule.length && depth > 0) {
                    when (rule[cursor]) {
                        '\\' -> cursor++
                        '[' -> depth++
                        ']' -> depth--
                    }
                    cursor++
                }
                val characterClass = Pattern.compile(rule.substring(start, cursor))
                require(!characterClass.matcher("\n").matches() && !characterClass.matcher("\r").matches()) { error }
                continue
            }
            if (char == '\\' && cursor + 1 < rule.length) {
                val escaped = rule[++cursor]
                // Preserve legacy whitespace rules within a logical line. Explicit line breaks,
                // whole-input anchors, backreferences and opaque unicode/octal escapes are rejected
                // because their full-text meaning cannot be preserved by a line-local matcher.
                require(escaped in "dsSwtbB" || !escaped.isLetterOrDigit()) { error }
            }
            cursor++
        }
        return Pattern.compile(rule, Pattern.MULTILINE)
    }

    /** The normalized spool is attempt-owned. A fixed page, never a full line, is retained in memory. */
    private class DiskText(file: File, private val checkActive: () -> Unit) : AutoCloseable {
        private val input = RandomAccessFile(file, "r")
        val length = input.length() / 2
        private val page = ByteArray(BLOCK_CHARS * 2)
        private var pageStart = -1L
        private var pageSize = 0
        private var accesses = 0
        operator fun get(index: Long): Char {
            if (accesses++ and 4095 == 0) checkActive()
            require(index in 0 until length)
            val offset = index * 2
            if (offset < pageStart || offset >= pageStart + pageSize) {
                checkActive()
                pageStart = offset / page.size * page.size
                input.seek(pageStart)
                pageSize = minOf(page.size.toLong(), length * 2 - pageStart).toInt()
                input.readFully(page, 0, pageSize)
            }
            val local = (offset - pageStart).toInt()
            return (((page[local].toInt() and 255) shl 8) or (page[local + 1].toInt() and 255)).toChar()
        }
        fun string(start: Long, size: Int): String = String(CharArray(size) { get(start + it) })
        override fun close() = input.close()
    }

    private class DiskSlice(private val text: DiskText, private val start: Long, override val length: Int) : CharSequence {
        override fun get(index: Int): Char {
            require(index in 0 until length)
            return text[start + index]
        }
        override fun subSequence(startIndex: Int, endIndex: Int): CharSequence =
            DiskSlice(text, start + startIndex, endIndex - startIndex)
        override fun toString(): String {
            require(length <= MAX_TITLE_CHARS) { "目录标题过长，请收紧目录规则" }
            return text.string(start, length)
        }
    }
}
