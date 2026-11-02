package com.eyue.reader.data

import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction

/** Maps chapter-local edits back to the exact decoded source spans, retaining all untouched bytes' text. */
internal object TxtSourceEdit {
    data class Result(
        val sourceBytes: ByteArray,
        /** Same chapter-local edits accepted by [TxtEdit], with their original ranges and replacement text. */
        val replacementsByChapter: Map<Int, List<TextReplacement>>,
        val chapters: List<ParsedTextChapter>
    )

    fun apply(
        originalBytes: ByteArray,
        oldChapters: List<String>,
        replacementsByChapter: Map<Int, List<TextReplacement>>,
        rule: String
    ): Result {
        val decoded = decodeSource(originalBytes)
        val normalized = normalizeWithOffsets(decoded.text)
        val oldParsed = TextParser.split(normalized.text, rule)
        require(oldParsed.map { it.text } == oldChapters) {
            "TXT 原文与当前章节不一致，无法安全映射修改，请重新打开文本"
        }

        val spans = chapterSpans(normalized.text, rule)
        check(spans.size == oldChapters.size) { "TXT 章节映射失败" }
        val normalizedEdits = replacementsByChapter.flatMap { (chapter, edits) ->
            require(chapter in oldChapters.indices) { "编辑位置无效，请重新打开文本" }
            edits.map { edit ->
                require(edit.start in 0..oldChapters[chapter].length && edit.end in edit.start..oldChapters[chapter].length) {
                    "编辑位置无效，请重新打开文本"
                }
                TextReplacement(spans[chapter].start + edit.start, spans[chapter].start + edit.end, edit.text)
            }
        }
        val patchPlan = TextReplacementPlan(normalized.text, normalizedEdits)
        val editedChapters = oldChapters.mapIndexed { chapter, text ->
            TextReplacementPlan(text, replacementsByChapter[chapter].orEmpty()).text
        }

        // A normalized UTF-16 boundary maps to the corresponding raw-string boundary. For CRLF,
        // the normalized newline covers both original characters so a patch can replace it whole.
        val byteOffsets = encodedOffsets(decoded.text, decoded.charset, decoded.bom.size)
        val rawEdits = patchPlan.replacements.map { edit ->
            TextReplacement(byteOffsets[normalized.rawOffsets[edit.start]], byteOffsets[normalized.rawOffsets[edit.end]], edit.text)
        }
        val output = java.io.ByteArrayOutputStream(originalBytes.size + patchPlan.text.length - normalized.text.length)
        var byteCursor = 0
        rawEdits.forEach { edit ->
            output.write(originalBytes, byteCursor, edit.start - byteCursor)
            output.write(encodeStrict(edit.text, decoded.charset))
            byteCursor = edit.end
        }
        output.write(originalBytes, byteCursor, originalBytes.size - byteCursor)
        val resultBytes = output.toByteArray()
        val verified = TextParser.split(normalizeWithOffsets(decodeSource(resultBytes).text).text, rule)
        require(verified.map { it.text } == editedChapters) { "TXT 修改校验失败，原文件未修改" }
        return Result(resultBytes, replacementsByChapter.mapValues { it.value.toList() },
            verified)
    }

    /** Strict counterpart of TextParser.decode for writeback verification. */
    internal fun decodeSourceText(bytes: ByteArray): String = decodeSource(bytes).text

    private data class Decoded(val text: String, val charset: Charset, val bom: ByteArray)

    private fun decodeSource(bytes: ByteArray): Decoded {
        val (offset, charset, bom) = when {
            bytes.size >= 3 && bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte() ->
                Triple(3, Charsets.UTF_8, bytes.copyOfRange(0, 3))
            bytes.size >= 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte() ->
                Triple(2, Charsets.UTF_16LE, bytes.copyOfRange(0, 2))
            bytes.size >= 2 && bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte() ->
                Triple(2, Charsets.UTF_16BE, bytes.copyOfRange(0, 2))
            else -> Triple(0, Charsets.UTF_8, byteArrayOf())
        }
        if (offset > 0) return Decoded(decodeStrict(bytes, offset, charset), charset, bom)
        return try {
            Decoded(decodeStrict(bytes, 0, Charsets.UTF_8), Charsets.UTF_8, bom)
        } catch (_: CharacterCodingException) {
            val gb18030 = Charset.forName("GB18030")
            Decoded(decodeStrict(bytes, 0, gb18030), gb18030, bom)
        }
    }

    private fun decodeStrict(bytes: ByteArray, offset: Int, charset: Charset): String = charset.newDecoder()
        .onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT)
        .decode(ByteBuffer.wrap(bytes, offset, bytes.size - offset)).toString()

    private fun encodeStrict(text: String, charset: Charset): ByteArray = try {
        charset.newEncoder().onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT).encode(java.nio.CharBuffer.wrap(text))
            .let { buffer -> ByteArray(buffer.remaining()).also(buffer::get) }
    } catch (_: CharacterCodingException) {
        throw IllegalArgumentException("源文件编码无法表示新增字符，请改用可表示的字符后重试")
    }

    /** Maps every UTF-16 boundary to its original byte boundary, including supplementary characters. */
    private fun encodedOffsets(text: String, charset: Charset, prefixBytes: Int): IntArray {
        val offsets = IntArray(text.length + 1)
        var charIndex = 0
        var byteIndex = prefixBytes
        val encoder = charset.newEncoder().onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
        val input = java.nio.CharBuffer.wrap(text)
        val output = ByteBuffer.allocate(8)
        while (charIndex < text.length) {
            offsets[charIndex] = byteIndex
            val width = if (text[charIndex].isHighSurrogate() && text.getOrNull(charIndex + 1)?.isLowSurrogate() == true) 2 else 1
            if (width == 2) offsets[charIndex + 1] = byteIndex
            input.limit(text.length)
            input.position(charIndex)
            input.limit(charIndex + width)
            output.clear()
            val status = encoder.encode(input, output, false)
            if (status.isError) status.throwException()
            check(!status.isOverflow && input.position() == charIndex + width) { "无法计算源文件编码偏移" }
            byteIndex += output.position()
            charIndex += width
            offsets[charIndex] = byteIndex
        }
        input.limit(text.length)
        output.clear()
        val endStatus = encoder.encode(input, output, true)
        if (endStatus.isError) endStatus.throwException()
        check(!endStatus.isOverflow) { "无法计算源文件编码偏移" }
        output.clear()
        val flushStatus = encoder.flush(output)
        if (flushStatus.isError) flushStatus.throwException()
        check(!flushStatus.isOverflow && output.position() == 0) { "源文件编码包含不支持的状态转换" }
        return offsets
    }

    private data class Normalized(val text: String, val rawOffsets: IntArray)

    private fun normalizeWithOffsets(raw: String): Normalized {
        val text = StringBuilder(raw.length)
        val offsets = IntArray(raw.length + 1)
        var index = if (raw.startsWith('\uFEFF')) 1 else 0
        var normalizedIndex = 0
        offsets[normalizedIndex] = index
        while (index < raw.length) {
            val char = raw[index]
            if (char == '\r') {
                text.append('\n')
                index += if (raw.getOrNull(index + 1) == '\n') 2 else 1
                offsets[++normalizedIndex] = index
            } else {
                text.append(char)
                index++
                offsets[++normalizedIndex] = index
            }
        }
        return Normalized(text.toString(), offsets.copyOf(normalizedIndex + 1))
    }

    private data class Span(val start: Int, val end: Int)

    /** Mirrors TextParser.split's heading boundaries and trim behavior, retaining their source offsets. */
    private fun chapterSpans(text: String, rule: String): List<Span> {
        val headings = Regex(rule, RegexOption.MULTILINE).findAll(text).toList()
        val ranges = if (headings.isEmpty()) listOf(trimmedRange(text, 0, text.length)) else buildList {
            val prefixEnd = headings.first().range.first
            trimmedRange(text, 0, prefixEnd).takeIf { it.first < it.last }?.let { add(it) }
            headings.forEachIndexed { index, heading ->
                val end = headings.getOrNull(index + 1)?.range?.first ?: text.length
                add(trimmedRange(text, heading.range.first, end))
            }
        }
        return ranges.map { Span(it.first, it.last + 1) }
    }

    private fun trimmedRange(text: String, start: Int, end: Int): IntRange {
        var first = start
        var last = end
        while (first < last && text[first].isWhitespace()) first++
        while (last > first && text[last - 1].isWhitespace()) last--
        return first until last
    }
}
