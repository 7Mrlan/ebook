package com.eyue.reader.engine

import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import org.jsoup.nodes.Node
import org.jsoup.nodes.TextNode
import org.jsoup.parser.Parser

/** Text projection and source patches share one parser contract; untouched markup stays byte-for-byte intact. */
object PublicationTextPatch {
    private const val MAX_RESOURCE_CHARS = 4 * 1024 * 1024
    private const val UNMAPPED = -1

    fun text(html: String): String = parseProjection(html, includeSourceMap = false).text

    fun replace(html: String, expected: String, target: String, checkActive: () -> Unit = {},
        selection: EditRange? = null): String {
        require(html.length <= MAX_RESOURCE_CHARS) { "此正文资源过大，请缩小编辑范围" }
        checkActive()
        val projection = parseProjection(html, includeSourceMap = true)
        require(projection.text == expected) { "原文已变化，请重新打开编辑器" }
        if (expected == target) return html
        require(target.isNotBlank()) { "正文资源不能为空" }

        val edits = changes(expected, target, selection)
        if (edits.isEmpty()) return html

        val mapped = edits.map { edit ->
            checkActive()
            val source = projection.sourceRange(edit, html)
            val insertion = edit.replacement.replace("&", "&amp;").replace("<", "&lt;")
                .replace(">", "&gt;").replace("\n", "<br/>")
            SourceEdit(source.first, source.last, insertion)
        }
        val result = StringBuilder(html)
        mapped.sortedByDescending { it.start }.forEach { edit ->
            checkActive()
            result.replace(edit.start, edit.end, edit.value)
        }
        val updated = result.toString()
        checkActive()
        require(text(updated) == target) { "修改后的原文映射无法保持一致，原文件未修改" }
        return updated
    }

    /** Reused by record migration so disjoint edits do not swallow unchanged text between them. */
    fun changes(expected: String, target: String, selection: EditRange? = null): List<TextEdit> {
        // A saved range disambiguates an append even if the added text repeats the last glyph.
        // Verify the entire prefix and suffix before treating the selected end as its owner.
        if (selection != null && selection.start in expected.indices && selection.end in selection.start + 1..expected.length &&
            target.length > expected.length) {
            val end = selection.end
            val suffixStart = end + target.length - expected.length
            if (target.regionMatches(0, expected, 0, end) &&
                target.regionMatches(suffixStart, expected, end, expected.length - end)) {
                val appended = target.substring(end, suffixStart)
                if (appended.length <= MAX_DIFF_DISTANCE && appended.none { it == '\r' || it == '\n' })
                    return listOf(TextEdit(end, end, appended, appendToSelection = true))
            }
        }
        if (selection != null && selection.start in expected.indices &&
            selection.end in selection.start + 1..expected.length) {
            val targetEnd = target.length - (expected.length - selection.end)
            if (targetEnd in selection.start..target.length &&
                target.regionMatches(0, expected, 0, selection.start) &&
                target.regionMatches(targetEnd, expected, selection.end, expected.length - selection.end)) {
                val selected = expected.substring(selection.start, selection.end)
                val replacement = target.substring(selection.start, targetEnd)
                if (isParagraphMerge(selected, replacement))
                    return listOf(TextEdit(selection.start, selection.end, replacement, mergeParagraphs = true))
            }
        }
        val oldBreaks = lineSeparators(expected).size
        val newBreaks = lineSeparators(target).size
        return when {
            oldBreaks == newBreaks -> lineEdits(expected, target)
            newBreaks == oldBreaks + 1 -> listOfNotNull(singleBreakInsertion(expected, target))
            else -> throw IllegalArgumentException("行数变化范围过大，请按段落分别编辑")
        }
    }

    fun isParagraphMerge(selected: String, replacement: String): Boolean =
        selected.any { it == '\r' || it == '\n' } && replacement.none { it == '\r' || it == '\n' }

    data class EditRange(val start: Int, val end: Int)
    data class TextEdit(val start: Int, val end: Int, val replacement: String,
        internal val appendToSelection: Boolean = false, internal val mergeParagraphs: Boolean = false)
    private data class SourceEdit(val start: Int, val end: Int, val value: String)

    private fun lineEdits(before: String, after: String): List<TextEdit> {
        require(lineSeparators(before) == lineSeparators(after)) { "换行格式变化不受支持，请保留原行分隔" }
        val oldLines = lineRanges(before)
        val newLines = lineRanges(after)
        require(oldLines.size == newLines.size) { "行数变化范围过大，请按段落分别编辑" }
        val result = ArrayList<TextEdit>()
        oldLines.indices.forEach { index ->
            val old = before.substring(oldLines[index].first, oldLines[index].second)
            val new = after.substring(newLines[index].first, newLines[index].second)
            val lineEdits = diffEdits(old, new)
            require(result.size + lineEdits.size <= MAX_PATCHES) { "单次编辑修改范围过多，请缩小选择范围" }
            lineEdits.forEach { result += TextEdit(oldLines[index].first + it.start,
                oldLines[index].first + it.end, it.replacement) }
        }
        return result
    }

    /** Preserve line structure unless the user inserts exactly one controlled BR in one text node. */
    private fun singleBreakInsertion(before: String, after: String): TextEdit? {
        val edit = diffEdits(before, after).singleOrNull() ?: throw IllegalArgumentException("换行插入必须是单一连续修改")
        val removed = before.substring(edit.start, edit.end)
        val added = edit.replacement
        require('\n' !in removed && added.count { it == '\n' } == 1) {
            "不能跨行或跨段落改寫，請分段編輯"
        }
        return edit
    }

    private fun diffEdits(before: String, after: String): List<TextEdit> {
        var start = 0
        while (start < minOf(before.length, after.length) && before[start] == after[start]) start++
        if (start > 0 && start < before.length && before[start].isLowSurrogate()) start--
        var end = before.length
        var newEnd = after.length
        while (end > start && newEnd > start && before[end - 1] == after[newEnd - 1]) { end--; newEnd-- }
        if (end < before.length && before[end].isLowSurrogate()) { end++; newEnd++ }
        if (start == end && start == newEnd) return emptyList()

        val oldMiddle = before.substring(start, end)
        val newMiddle = after.substring(start, newEnd)
        require(oldMiddle.length + newMiddle.length <= MAX_DIFF_WINDOW) { "单行改动过大，无法安全对齐原文" }
        val ops = shortestEditScript(oldMiddle, newMiddle)
            ?: throw IllegalArgumentException("单行改动过于复杂，无法安全对齐原文")
        val edits = mutableListOf<TextEdit>()
        var oldOffset = 0
        var hunkStart = -1
        var inserted = StringBuilder()
        fun finishHunk() {
            if (hunkStart < 0) return
            val from = start + hunkStart
            val to = start + oldOffset
            val removed = before.substring(from, to)
            if (removed.isEmpty() && inserted.isNotEmpty()) {
                require(before.isEmpty() || after.indexOf(before) == after.lastIndexOf(before)) {
                    "插入文本重复且位置不唯一，请通过选区定位后再编辑"
                }
                require(!sameCodePointBefore(before, from, inserted.codePointAt(0)) &&
                    !sameCodePointAt(before, from, inserted.codePointBefore(inserted.length))) {
                    "重复字符处的插入位置不唯一，请通过选区定位后再编辑"
                }
            } else if (inserted.isEmpty() && removed.isNotEmpty()) {
                require(after.isEmpty() || before.indexOf(after) == before.lastIndexOf(after)) {
                    "原文重复且删除位置不唯一，请通过选区定位后再编辑"
                }
                require(!sameCodePointBefore(before, from, removed.codePointAt(0)) &&
                    !sameCodePointAt(before, to, removed.codePointBefore(removed.length))) {
                    "重复字符处的删除位置不唯一，请通过选区定位后再编辑"
                }
            }
            edits += TextEdit(from, to, inserted.toString())
            hunkStart = -1
            inserted = StringBuilder()
        }
        ops.forEach { operation ->
            when (operation.kind) {
                OpKind.EQUAL -> {
                    finishHunk()
                    oldOffset += Character.charCount(operation.codePoint)
                }
                OpKind.DELETE -> {
                    if (hunkStart < 0) hunkStart = oldOffset
                    oldOffset += Character.charCount(operation.codePoint)
                }
                OpKind.INSERT -> {
                    if (hunkStart < 0) hunkStart = oldOffset
                    inserted.appendCodePoint(operation.codePoint)
                }
            }
        }
        finishHunk()
        return edits
    }

    private fun sameCodePointBefore(value: String, offset: Int, codePoint: Int): Boolean =
        offset > 0 && value.codePointBefore(offset) == codePoint

    private fun sameCodePointAt(value: String, offset: Int, codePoint: Int): Boolean =
        offset < value.length && value.codePointAt(offset) == codePoint

    private enum class OpKind { EQUAL, DELETE, INSERT }
    private data class Op(val kind: OpKind, val codePoint: Int)

    /** Bounded Myers diff: only the changed middle is indexed, and highly divergent lines fail closed. */
    private fun shortestEditScript(before: String, after: String): List<Op>? {
        val a = before.codePoints().toArray()
        val b = after.codePoints().toArray()
        val maxDistance = minOf(MAX_DIFF_DISTANCE, a.size + b.size)
        val offset = maxDistance + 1
        val vector = IntArray(maxDistance * 2 + 3) { -1 }
        vector[offset + 1] = 0
        val trace = ArrayList<IntArray>(maxDistance + 1)
        var found = -1
        loop@ for (distance in 0..maxDistance) {
            trace += vector.copyOf()
            var diagonal = -distance
            while (diagonal <= distance) {
                val slot = offset + diagonal
                var x = if (diagonal == -distance ||
                    (diagonal != distance && vector[slot - 1] < vector[slot + 1])) vector[slot + 1]
                else vector[slot - 1] + 1
                var y = x - diagonal
                while (x < a.size && y < b.size && a[x] == b[y]) { x++; y++ }
                vector[slot] = x
                if (x >= a.size && y >= b.size) { found = distance; break@loop }
                diagonal += 2
            }
        }
        if (found < 0) return null

        var x = a.size
        var y = b.size
        val reversed = ArrayList<Op>(a.size + b.size)
        for (distance in found downTo 1) {
            val previous = trace[distance]
            val diagonal = x - y
            val previousDiagonal = if (diagonal == -distance ||
                (diagonal != distance && previous[offset + diagonal - 1] < previous[offset + diagonal + 1])) diagonal + 1
            else diagonal - 1
            val previousX = previous[offset + previousDiagonal]
            val previousY = previousX - previousDiagonal
            while (x > previousX && y > previousY) {
                reversed += Op(OpKind.EQUAL, a[x - 1]); x--; y--
            }
            if (x == previousX) {
                reversed += Op(OpKind.INSERT, b[y - 1]); y--
            } else {
                reversed += Op(OpKind.DELETE, a[x - 1]); x--
            }
        }
        while (x > 0 && y > 0) { reversed += Op(OpKind.EQUAL, a[x - 1]); x--; y-- }
        while (x > 0) { reversed += Op(OpKind.DELETE, a[x - 1]); x-- }
        while (y > 0) { reversed += Op(OpKind.INSERT, b[y - 1]); y-- }
        reversed.reverse()
        return reversed
    }

    private fun lineRanges(value: String): List<Pair<Int, Int>> {
        val result = ArrayList<Pair<Int, Int>>()
        var start = 0
        var index = 0
        while (index < value.length) {
            val separatorLength = when {
                value[index] == '\r' && value.getOrNull(index + 1) == '\n' -> 2
                value[index] == '\r' || value[index] == '\n' -> 1
                else -> 0
            }
            if (separatorLength == 0) { index++; continue }
            require(result.size < MAX_LINE_BREAKS) { "正文行数过多，无法安全编辑" }
            result += start to index
            index += separatorLength
            start = index
        }
        result += start to value.length
        return result
    }

    private fun lineSeparators(value: String): List<String> {
        val separators = ArrayList<String>()
        var index = 0
        while (index < value.length) {
            when {
                value[index] == '\r' && value.getOrNull(index + 1) == '\n' -> {
                    require(separators.size < MAX_LINE_BREAKS) { "正文行数过多，无法安全编辑" }
                    separators += "\r\n"; index += 2
                }
                value[index] == '\r' || value[index] == '\n' -> {
                    require(separators.size < MAX_LINE_BREAKS) { "正文行数过多，无法安全编辑" }
                    separators += value[index].toString(); index++
                }
                else -> index++
            }
        }
        return separators
    }

    private data class Projection(
        val text: String,
        val sourcePositions: IntArray,
        val segments: List<Segment>,
        val base: Int
    ) {
        fun sourceRange(edit: TextEdit, html: String): IntRange {
            val start = edit.start
            val end = edit.end
            require(start in 0..text.length && end in start..text.length) { "文本修改范围无效" }
            val fromIndex = base + start
            val toIndex = base + end

            if (start == end) {
                val left = if (start > 0) segmentFor(fromIndex - 1) else null
                val right = if (start < text.length) segmentFor(fromIndex) else null
                val before = text.getOrNull(start - 1)
                val after = text.getOrNull(start)
                val afterBreak = before == '\n' || before == '\r'
                val beforeBreak = after == '\n' || after == '\r'
                val segment = when {
                    left == null || right == null || left.owner == right.owner -> left ?: right
                    !afterBreak && (edit.appendToSelection || beforeBreak) -> left
                    afterBreak && !beforeBreak -> right
                    else -> null
                }
                require(segment != null) { "插入位置跨越结构边界，拒绝猜测" }
                val position = when (fromIndex) {
                    segment.start -> segment.sourceStart
                    segment.end -> segment.sourceEnd
                    else -> sourcePositions[fromIndex]
                }
                require(position >= 0) { "插入位置切开了 Unicode 字符或实体" }
                return position..position
            }

            val first = segmentFor(fromIndex)
            val last = segmentFor(toIndex - 1)
            if (first !== last) {
                require(edit.mergeParagraphs && canMergeParagraphs(first.node, last.node, html)) {
                    "选区包含不同样式、插图或特殊结构，请分段编辑"
                }
            }
            val from = if (fromIndex == first.start) first.sourceStart else sourcePositions[fromIndex]
            val until = if (toIndex == last.end) last.sourceEnd else sourcePositions[toIndex]
            require(from >= 0 && until >= from) { "文本范围切开了 Unicode 字符或实体，拒绝猜测源码范围" }
            return from..until
        }

        // Remove only paragraph wrappers that the selection fully crosses. Preserve the
        // first opening tag, last closing tag, and unselected text at both endpoints.
        private fun canMergeParagraphs(first: TextNode?, last: TextNode?, html: String): Boolean {
            val left = first?.parent() as? Element ?: return false
            val right = last?.parent() as? Element ?: return false
            if (left === right || left.parent() !== right.parent()) return false
            fun compatible(node: Element): Boolean {
                if (node.normalName() != "p" || node.childNodeSize() != 1 || node.hasAttr("id") ||
                    node.hasAttr("name") || node.attributes() != left.attributes()) return false
                val text = node.childNode(0) as? TextNode ?: return false
                val open = node.sourceRange()
                val close = node.endSourceRange()
                val range = text.sourceRange()
                return open.isTracked && close.isTracked && range.isTracked &&
                    open.end().pos() == range.start().pos() && range.end().pos() == close.start().pos()
            }
            if (!compatible(left)) return false
            var afterPrevious = left.endSourceRange().end().pos()
            var node = left.nextSibling()
            while (node != null) {
                if (node is Element && compatible(node)) {
                    val before = node.sourceRange().start().pos()
                    // The projected DOM excludes scripts and styles. Check the original bytes
                    // as well so ignored markup between these paragraphs cannot be removed.
                    if (before !in afterPrevious..html.length ||
                        html.substring(afterPrevious, before).any { !it.isWhitespace() }) return false
                    if (node === right) return true
                    afterPrevious = node.endSourceRange().end().pos()
                } else if (node !is TextNode || node.wholeText.any { !it.isWhitespace() }) return false
                node = node.nextSibling()
            }
            return false
        }

        private fun segmentFor(charIndex: Int): Segment {
            var low = 0
            var high = segments.lastIndex
            while (low <= high) {
                val middle = (low + high) ushr 1
                val segment = segments[middle]
                when {
                    charIndex < segment.start -> high = middle - 1
                    charIndex >= segment.end -> low = middle + 1
                    else -> return segment
                }
            }
            throw IllegalArgumentException("编辑范围没有对应的原文节点")
        }
    }

    private data class Segment(val start: Int, var end: Int, val sourceStart: Int, var sourceEnd: Int,
        val owner: Int, val node: TextNode?)

    private fun parseProjection(html: String, includeSourceMap: Boolean): Projection {
        val parser = Parser.htmlParser().setTrackPosition(includeSourceMap)
        val doc = Jsoup.parse(html, "", parser)
        doc.select("script,style,head,title").remove()
        if (!includeSourceMap) {
            return Projection(doc.body().wholeText().trim(), IntArray(0), emptyList(), 0)
        }

        val output = StringBuilder()
        val sourcePositions = if (includeSourceMap) IntArray(html.length + 1) { UNMAPPED } else IntArray(0)
        val segments = ArrayList<Segment>()
        var nextOwner = 0

        fun assignBoundary(index: Int, source: Int) {
            if (!includeSourceMap) return
            val previous = sourcePositions[index]
            sourcePositions[index] = when {
                previous == UNMAPPED -> source
                previous == source -> previous
                previous == AMBIGUOUS -> AMBIGUOUS
                else -> AMBIGUOUS
            }
        }

        fun appendMapped(value: String, sourceStart: Int, sourceEnd: Int, owner: Int, node: TextNode? = null) {
            require(sourceStart in 0..html.length && sourceEnd in sourceStart..html.length) { "正文资源位置无法映射" }
            require(output.length + value.length <= html.length) { "正文资源投影过大，无法安全映射" }
            val offset = output.length
            assignBoundary(offset, sourceStart)
            output.append(value)
            if (!includeSourceMap) return
            if (value.length > 1) for (relative in 1 until value.length) assignBoundary(offset + relative, UNMAPPED)
            assignBoundary(output.length, sourceEnd)
            val previous = segments.lastOrNull()
            if (previous != null && previous.owner == owner && previous.end == offset && previous.sourceEnd == sourceStart) {
                previous.end = output.length
                previous.sourceEnd = sourceEnd
            } else {
                segments += Segment(offset, output.length, sourceStart, sourceEnd, owner, node)
            }
        }

        fun sourceRange(node: Node): IntRange {
            val range = node.sourceRange()
            require(range.isTracked) { "正文节点缺少可验证的源码位置" }
            val start = range.start().pos()
            val end = range.end().pos()
            require(start in 0..html.length && end in start..html.length) { "正文节点源码位置越界" }
            return start until end
        }

        fun nodeOwner(node: TextNode): Int = nextOwner++

        doc.body().nodeStream().forEach { node ->
            when {
                node is TextNode -> {
                    val range = sourceRange(node)
                    val raw = html.substring(range.first, range.last + 1)
                    val owner = nodeOwner(node)
                    val decodedNode = StringBuilder()
                    var rawOffset = range.first
                    while (rawOffset < range.last + 1) {
                        val entityEnd = if (html[rawOffset] == '&') html.indexOf(';', rawOffset + 1)
                            .takeIf { it in rawOffset + 2..minOf(range.last, rawOffset + 64) } else null
                        val entity = entityEnd?.let { html.substring(rawOffset, it + 1) }
                        val decodedEntity = entity?.let { Parser.unescapeEntities(it, false) }
                        if (entity != null && decodedEntity != entity) {
                            appendMapped(decodedEntity.orEmpty(), rawOffset, entityEnd + 1, owner, node)
                            decodedNode.append(decodedEntity)
                            rawOffset = entityEnd + 1
                        } else {
                            val codePoint = html.codePointAt(rawOffset)
                            val width = Character.charCount(codePoint)
                            val literal = String(Character.toChars(codePoint))
                            appendMapped(literal, rawOffset, rawOffset + width, owner, node)
                            decodedNode.append(literal)
                            rawOffset += width
                        }
                    }
                    require(decodedNode.toString() == node.wholeText) { "正文实体映射与阅读文本不一致，拒绝编辑此资源" }
                }
                node is Element && node.normalName() == "br" -> {
                    val range = sourceRange(node)
                    appendMapped("\n", range.first, range.last + 1, nextOwner++)
                }
            }
        }

        val whole = output.toString()
        val first = whole.indexOfFirst { !it.isWhitespace() }.let { if (it < 0) whole.length else it }
        val last = whole.indexOfLast { !it.isWhitespace() } + 1
        val visibleEnd = maxOf(first, last)
        val visible = whole.substring(first, visibleEnd)
        require(visible == doc.body().wholeText().trim()) { "源码映射与阅读文本投影不一致，拒绝编辑此资源" }
        return Projection(visible, sourcePositions, segments, first)
    }

    private const val MAX_DIFF_DISTANCE = 128
    private const val MAX_DIFF_WINDOW = 16 * 1024
    private const val MAX_LINE_BREAKS = 8192
    private const val MAX_PATCHES = 256
    private const val AMBIGUOUS = -2
}
