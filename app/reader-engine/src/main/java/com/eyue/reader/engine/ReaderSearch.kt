package com.eyue.reader.engine

import android.icu.lang.UCharacter
import android.icu.text.BreakIterator
import android.icu.text.Collator
import android.icu.text.RuleBasedCollator
import android.icu.text.SearchIterator
import android.icu.text.StringSearch
import android.icu.text.Normalizer2
import com.google.re2j.Pattern
import com.google.re2j.PatternSyntaxException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.flow
import org.json.JSONObject
import java.text.StringCharacterIterator
import java.util.Locale
import java.util.PriorityQueue
import kotlin.coroutines.CoroutineContext

enum class ReaderSearchMode { CONTAINS, WHOLE_WORD, REGEX, PROXIMITY }
enum class ReaderSearchScope { BOOK, CHAPTER }

data class ReaderSearchOptions(
    val scope: ReaderSearchScope = ReaderSearchScope.BOOK,
    val mode: ReaderSearchMode = ReaderSearchMode.CONTAINS,
    val matchCase: Boolean = false,
    val matchDiacritics: Boolean = false,
    val proximityDistance: Int = 20,
)

data class ReaderSearchRequest(
    val query: String,
    val options: ReaderSearchOptions = ReaderSearchOptions(),
    val currentEntry: Int = 0,
    val limit: Int = 500,
)

data class ReaderSearchSpan(val start: Int, val endExclusive: Int)
data class ReaderSearchPage(val matches: List<ReaderSearchMatch>, val truncated: Boolean = false)

/** [matches] belongs only to this batch. A terminal empty batch never creates a result section. */
data class ReaderSearchBatch(
    val entryIndex: Int,
    val matches: List<ReaderSearchMatch>,
    val scannedEntries: Int,
    val totalEntries: Int,
    val truncated: Boolean = false,
    val complete: Boolean = false,
)

/** A user-correctable query error; source/decoder failures continue to propagate separately. */
class ReaderSearchException(message: String, cause: Throwable? = null) : IllegalArgumentException(message, cause)

private const val MAX_QUERY_LENGTH = 4096
private const val MAX_RESULTS = 2000
private const val MAX_MATCH_LENGTH = 16384
private const val MAX_PROXIMITY_TERMS = 8
private val nfd: Normalizer2 = Normalizer2.getNFDInstance()
private val nfc: Normalizer2 = Normalizer2.getNFCInstance()

/**
 * Owns only the compiled query. Each find call owns its chapter's fold map and releases it on return.
 * Literal/regex results do not overlap; proximity terms may overlap within one result. All returned
 * spans are original UTF-16 offsets. Literal modes follow Readium StringSearchService.IcuAlgorithm:
 * locale collation and ICU word boundaries operate directly on the original chapter text.
 * Proximity and accent-insensitive RE2 searches own a chapter-local normalized offset map.
 */
class CompiledReaderSearch internal constructor(
    private val options: ReaderSearchOptions,
    private val literal: String?,
    private val literals: List<LiteralPattern>,
    private val regex: Pattern?,
    private val empty: Boolean,
) {
    suspend fun find(source: String, limit: Int = MAX_RESULTS): List<List<ReaderSearchSpan>> {
        require(limit in 1..MAX_RESULTS + 1)
        val context = currentCoroutineContext()
        context.ensureActive()
        if (empty || source.isEmpty()) return emptyList()
        val result = ArrayList<List<ReaderSearchSpan>>(minOf(limit, 32))
        fun add(spans: List<ReaderSearchSpan>): Boolean {
            val start = spans.minOf { it.start }
            val end = spans.maxOf { it.endExclusive }
            if (end - start > MAX_MATCH_LENGTH) throw ReaderSearchException("单个匹配过长，请缩小搜索条件")
            result += spans.sortedBy { it.start }.distinct()
            return result.size < limit
        }
        when (options.mode) {
            ReaderSearchMode.CONTAINS, ReaderSearchMode.WHOLE_WORD -> {
                // Readium enables accent sensitivity together with case sensitivity: ICU caseLevel
                // alone is unreliable for StringSearch. Keep that same contract for these two modes.
                val collator = Collator.getInstance(Locale.getDefault()) as RuleBasedCollator
                if (!options.matchCase) collator.strength =
                    if (options.matchDiacritics) Collator.SECONDARY else Collator.PRIMARY
                val words = if (options.mode == ReaderSearchMode.WHOLE_WORD) BreakIterator.getWordInstance() else null
                val search = StringSearch(requireNotNull(literal), StringCharacterIterator(source), collator, words)
                var start = search.first()
                while (start != SearchIterator.DONE) {
                    context.ensureActive()
                    if (search.matchLength > 0 && !add(listOf(ReaderSearchSpan(start, start + search.matchLength)))) break
                    start = search.next()
                }
            }
            ReaderSearchMode.REGEX -> {
                // RE2 never backtracks. The checking CharSequence also observes cancellation during
                // a single long no-match scan, before control returns to our result loop.
                // Sensitive regexes keep RE2's original code-point/atom semantics. NFC would
                // combine a class member or a separately quantified mark with its predecessor.
                val folded = if (options.matchDiacritics) null else foldRegexSource(source, context)
                val matcher = requireNotNull(regex).matcher(CancellableChars(folded?.text ?: source, context))
                while (matcher.find()) {
                    context.ensureActive()
                    val start = matcher.start(); val end = matcher.end()
                    val span = if (folded == null) {
                        if (start >= end) continue
                        ReaderSearchSpan(start, end)
                    } else folded.original(start, end) ?: continue
                    if (!add(listOf(span))) break
                }
            }
            ReaderSearchMode.PROXIMITY -> proximity(source, foldSource(source, options, fullCaseFold = true, context), context, ::add)
        }
        context.ensureActive()
        return result
    }

    private fun proximity(source: String, folded: FoldedSource, context: CoroutineContext,
                          add: (List<ReaderSearchSpan>) -> Boolean) {
        data class Occurrence(val term: Int, val span: ReaderSearchSpan)
        data class Chain(val spans: List<ReaderSearchSpan>, val end: Int, val endCodePoint: Int)
        val cursors = literals.map { it.cursor(folded, context, overlap = true) }
        val queue = PriorityQueue<Occurrence>(compareBy<Occurrence> { it.span.start }.thenBy { it.term })
        cursors.forEachIndexed { term, cursor -> cursor.next()?.let { queue += Occurrence(term, it) } }
        val codePoints = IntArray(source.length + 1)
        var offset = 0; var count = 0
        while (offset < source.length) {
            if (offset and 4095 == 0) context.ensureActive()
            val width = Character.charCount(source.codePointAt(offset))
            repeat(width) { codePoints[offset + it] = count }
            offset += width; count++; codePoints[offset] = count
        }
        // At most 2^8 masks, each holding up to eight spans. For an equal term set, the
        // furthest ending chain dominates future gap checks, so occurrences never accumulate.
        val states = arrayOfNulls<Chain>(1 shl literals.size)
        val full = states.lastIndex
        var nextStart = 0
        while (queue.isNotEmpty()) {
            context.ensureActive()
            val occurrence = queue.remove()
            cursors[occurrence.term].next()?.let { queue += Occurrence(occurrence.term, it) }
            val span = occurrence.span
            if (span.start < nextStart) continue
            val bit = 1 shl occurrence.term
            fun keep(mask: Int, candidate: Chain) {
                val old = states[mask]
                if (old == null || candidate.endCodePoint > old.endCodePoint ||
                    candidate.endCodePoint == old.endCodePoint && candidate.spans.first().start > old.spans.first().start)
                    states[mask] = candidate
            }
            // Descending masks keep this occurrence from being consumed more than once.
            for (mask in full downTo 1) {
                val previous = states[mask] ?: continue
                if (mask and bit != 0 || codePoints[span.start] - previous.endCodePoint > options.proximityDistance) continue
                val end = maxOf(span.endExclusive, previous.end)
                keep(mask or bit, Chain(previous.spans + span, end, codePoints[end]))
            }
            keep(bit, Chain(listOf(span), span.endExclusive, codePoints[span.endExclusive]))
            states[full]?.let { complete ->
                if (!add(complete.spans)) return
                nextStart = complete.end
                states.fill(null)
            }
        }
    }
}

fun compileReaderSearch(request: ReaderSearchRequest): CompiledReaderSearch {
    if (request.limit !in 1..MAX_RESULTS) throw ReaderSearchException("结果上限须为 1–2000")
    if (request.query.length > MAX_QUERY_LENGTH) throw ReaderSearchException("搜索内容过长，最多 4096 个字符")
    if (request.options.proximityDistance !in 0..80) throw ReaderSearchException("临近间隔须为 0–80 字")
    val options = request.options
    val query = request.query.trim()
    val empty = query.isEmpty()
    if (options.mode == ReaderSearchMode.REGEX) {
        val pattern = try {
            val flags = if (options.matchCase) 0 else Pattern.CASE_INSENSITIVE
            // Validate before rewriting too: normalization must never turn invalid RE2 syntax
            // into a different valid expression, or change the diagnostic into a source error.
            val original = Pattern.compile(query, flags)
            if (options.matchDiacritics) original else Pattern.compile(normalizeRegex(query), flags)
        } catch (error: PatternSyntaxException) {
            throw ReaderSearchException("正则表达式无效或包含不支持的语法：${error.description.take(160)}", error)
        }
        return CompiledReaderSearch(options, null, emptyList(), pattern, empty)
    }
    if (options.mode == ReaderSearchMode.CONTAINS || options.mode == ReaderSearchMode.WHOLE_WORD)
        return CompiledReaderSearch(options, query, emptyList(), null, empty)
    val terms = query.split(Regex("[\\s\\p{Z}]+"))
    val normalized = terms.map { foldLiteral(it, options, fullCaseFold = true) }.filter { it.isNotEmpty() }.distinct()
    if (normalized.size > MAX_PROXIMITY_TERMS && options.mode == ReaderSearchMode.PROXIMITY)
        throw ReaderSearchException("临近搜索最多支持 8 个不同词语")
    return CompiledReaderSearch(options, null, normalized.map(::LiteralPattern), null, empty || normalized.isEmpty())
}

/** Scheduling owns only entry indexes; matching and source ownership stay independent of it. */
internal fun readerSearchEntryOrder(metadata: ReaderMetadata, request: ReaderSearchRequest): Iterable<Int> {
    val count = metadata.readingOrder.size
    if (request.options.scope == ReaderSearchScope.CHAPTER) {
        if (request.currentEntry !in 0 until count) throw ReaderSearchException("当前章节无效，请返回正文后重试")
        return listOf(request.currentEntry)
    }
    return 0 until count
}

suspend fun searchReaderEntries(
    metadata: ReaderMetadata,
    request: ReaderSearchRequest,
    readText: suspend (Int) -> String,
    anchor: suspend (Int, Int, Int, String) -> ReaderAnchor,
): ReaderSearchPage = collectReaderSearchPage(searchReaderEntryBatches(metadata, request, readText, anchor))

internal suspend fun collectReaderSearchPage(batches: Flow<ReaderSearchBatch>): ReaderSearchPage {
    val matches = ArrayList<ReaderSearchMatch>()
    var truncated = false
    batches.collect { batch -> matches += batch.matches; truncated = batch.truncated }
    return ReaderSearchPage(matches, truncated)
}

/**
 * Follow publication reading order, publishing each completed resource like liseur/Readium.
 * There is one source read/match/anchor operation in flight; each source and offset map belongs
 * only to its resource. Consumer cancellation or the result limit stops the next source read.
 */
fun searchReaderEntryBatches(
    metadata: ReaderMetadata,
    request: ReaderSearchRequest,
    readText: suspend (Int) -> String,
    anchor: suspend (Int, Int, Int, String) -> ReaderAnchor,
): Flow<ReaderSearchBatch> = flow {
    val matcher = compileReaderSearch(request)
    val order = readerSearchEntryOrder(metadata, request)
    val totalEntries = if (request.options.scope == ReaderSearchScope.CHAPTER) 1 else metadata.readingOrder.size
    if (request.query.isBlank() || totalEntries == 0) {
        emit(ReaderSearchBatch(-1, emptyList(), 0, totalEntries, complete = true))
        return@flow
    }
    var totalMatches = 0
    var scannedEntries = 0
    for (entryIndex in order) {
        currentCoroutineContext().ensureActive()
        val source = readText(entryIndex)
        val found = matcher.find(source, request.limit - totalMatches)
        val matches = ArrayList<ReaderSearchMatch>(minOf(found.size, request.limit - totalMatches))
        for (spans in found) {
            currentCoroutineContext().ensureActive()
            val start = spans.minOf { it.start }; val end = spans.maxOf { it.endExclusive }
            val excerptStart = readerSearchContextOffset(source, start, -35)
            val excerptEnd = readerSearchContextOffset(source, end, 70)
            val target = anchor(entryIndex, start, end, source)
            val entry = metadata.readingOrder[entryIndex]
            val path = when (target) {
                is ReaderAnchor.Publication -> JSONObject(target.locator).optString("href")
                is ReaderAnchor.Pdf -> "page:${target.page + 1}"
                is ReaderAnchor.Text -> "chapter:${target.chapter + 1}"
                is ReaderAnchor.Unknown -> ""
            }
            matches += ReaderSearchMatch(source.substring(excerptStart, excerptEnd), target,
                entryIndex, entry.title, path, start, end, excerptStart, source.substring(start, end),
                spans.map { ReaderSearchSpan(it.start - excerptStart, it.endExclusive - excerptStart) })
            totalMatches++
        }
        currentCoroutineContext().ensureActive()
        scannedEntries++
        val truncated = totalMatches == request.limit
        emit(ReaderSearchBatch(entryIndex, matches, scannedEntries, totalEntries, truncated,
            complete = truncated || scannedEntries == totalEntries))
        if (truncated) return@flow
    }
}

internal fun readerSearchContextOffset(source: String, start: Int, distance: Int): Int {
    var offset = start
    repeat(kotlin.math.abs(distance)) {
        if (distance < 0) {
            if (offset > 0) offset -= Character.charCount(source.codePointBefore(offset))
        } else if (offset < source.length) offset += Character.charCount(source.codePointAt(offset))
    }
    return offset
}

internal data class FoldedSource(val text: String, val starts: IntArray, val ends: IntArray) {
    fun original(start: Int, end: Int): ReaderSearchSpan? {
        if (start >= end || start !in text.indices || end > text.length) return null
        if (start > 0 && starts[start] == starts[start - 1] || end < text.length && ends[end - 1] == ends[end]) return null
        return ReaderSearchSpan(starts[start], ends[end - 1])
    }
}

private fun foldSource(source: String, options: ReaderSearchOptions, fullCaseFold: Boolean,
                       context: CoroutineContext): FoldedSource {
    val builder = StringBuilder(source.length)
    var starts = IntArray(source.length.coerceAtLeast(16))
    var ends = IntArray(starts.size)
    val graphemes = BreakIterator.getCharacterInstance(Locale.ROOT).apply { setText(source) }
    var start = graphemes.first()
    var end = graphemes.next()
    var processed = 0
    while (end != BreakIterator.DONE) {
        if (processed++ and 1023 == 0) context.ensureActive()
        val value = foldLiteral(source.substring(start, end), options, fullCaseFold)
        val length = builder.length + value.length
        if (length > starts.size) {
            val capacity = maxOf(length, starts.size + starts.size / 2)
            starts = starts.copyOf(capacity); ends = ends.copyOf(capacity)
        }
        for (i in builder.length until length) { starts[i] = start; ends[i] = end }
        builder.append(value)
        start = end; end = graphemes.next()
    }
    return FoldedSource(builder.toString(), starts, ends)
}

/** Regex atoms are code points, so an unchanged emoji/ZWJ cluster must retain its inner boundaries.
 * This map belongs to one search call. Removed trailing marks stay in the preceding source span,
 * while expansions of a single source code point remain indivisible for exact navigation. */
private fun foldRegexSource(source: String, context: CoroutineContext): FoldedSource {
    val builder = StringBuilder(source.length)
    var starts = IntArray(source.length.coerceAtLeast(16))
    var ends = IntArray(starts.size)
    var offset = 0
    var processed = 0
    var previousOutputStart = 0
    while (offset < source.length) {
        if (processed++ and 1023 == 0) context.ensureActive()
        val end = offset + Character.charCount(source.codePointAt(offset))
        val value = stripRegexDiacritics(source.substring(offset, end))
        if (value.isEmpty()) {
            for (i in previousOutputStart until builder.length) ends[i] = end
        } else {
            val length = builder.length + value.length
            if (length > starts.size) {
                val capacity = maxOf(length, starts.size + starts.size / 2)
                starts = starts.copyOf(capacity); ends = ends.copyOf(capacity)
            }
            previousOutputStart = builder.length
            for (i in builder.length until length) { starts[i] = offset; ends[i] = end }
            builder.append(value)
        }
        offset = end
    }
    return FoldedSource(builder.toString(), starts, ends)
}

// NFD removes accent marks; NFC restores non-mark canonical decompositions such as Hangul.
// Keep this regex policy separate from the established proximity folding contract.
private fun stripRegexDiacritics(value: String): String = nfc.normalize(stripDiacritics(value))

private fun foldLiteral(value: String, options: ReaderSearchOptions, fullCaseFold: Boolean): String {
    var normalized = if (options.matchDiacritics) nfc.normalize(value) else stripDiacritics(value)
    if (fullCaseFold && !options.matchCase) normalized = UCharacter.foldCase(normalized, true)
    return if (options.matchDiacritics) nfc.normalize(normalized) else stripDiacritics(normalized)
}

private fun stripDiacritics(value: String): String = buildString {
    val decomposed = nfd.normalize(value)
    var i = 0
    while (i < decomposed.length) {
        val cp = decomposed.codePointAt(i)
        val type = UCharacter.getType(cp)
        if (type != Character.NON_SPACING_MARK.toInt() && type != Character.COMBINING_SPACING_MARK.toInt() &&
            type != Character.ENCLOSING_MARK.toInt()) appendCodePoint(cp)
        i += Character.charCount(cp)
    }
}

internal class LiteralPattern(private val value: String) {
    private val prefix = IntArray(value.length).also { prefix ->
        var matched = 0
        for (i in 1 until value.length) {
            while (matched > 0 && value[i] != value[matched]) matched = prefix[matched - 1]
            if (value[i] == value[matched]) matched++
            prefix[i] = matched
        }
    }
    fun cursor(source: FoldedSource, context: CoroutineContext, overlap: Boolean) = Cursor(source, context, overlap)
    inner class Cursor(private val source: FoldedSource, private val context: CoroutineContext, private val overlap: Boolean) {
        private var index = 0
        private var matched = 0
        private var nextStart = 0
        fun next(): ReaderSearchSpan? {
            while (index < source.text.length) {
                if (index and 4095 == 0) context.ensureActive()
                val char = source.text[index]
                while (matched > 0 && char != value[matched]) matched = prefix[matched - 1]
                if (char == value[matched]) matched++
                index++
                if (matched == value.length) {
                    val candidate = source.original(index - value.length, index)
                    matched = prefix[matched - 1]
                    if (candidate != null && candidate.start >= nextStart) {
                        if (!overlap) nextStart = candidate.endExclusive
                        return candidate
                    }
                }
            }
            return null
        }
    }
}

private class CancellableChars(private val value: String, private val context: CoroutineContext) : CharSequence {
    private var reads = 0
    override val length get() = value.length
    override fun get(index: Int): Char {
        if (reads++ and 4095 == 0) context.ensureActive()
        return value[index]
    }
    override fun subSequence(startIndex: Int, endIndex: Int): CharSequence =
        CancellableChars(value.substring(startIndex, endIndex), context)
    override fun toString() = value
}

private data class RegexToken(val text: String, val end: Int, val changed: Boolean = false, val hyphen: Boolean = false)

private fun regexAccentError(detail: String): Nothing =
    throw ReaderSearchException("$detail，请开启“区分变音符号”后搜索")

/** Encode one literal atom, never a literal run: classes and quantifiers own code points, not
 * normalized graphemes. Group an expansion outside a class to retain its quantifier binding. */
private fun regexLiteral(codePoint: Int, end: Int, inClass: Boolean): RegexToken {
    val original = String(Character.toChars(codePoint))
    val normalized = stripRegexDiacritics(original)
    if (normalized.isEmpty()) regexAccentError("正则中的独立组合音符无法安全忽略")
    val atoms = normalized.codePoints().toArray()
    if (inClass && atoms.size != 1) regexAccentError("正则字符类中的多字符归一化无法安全忽略")
    val encoded = atoms.joinToString("") { "\\x{${it.toString(16)}}" }
    return RegexToken(if (atoms.size == 1) encoded else "(?:$encoded)", end, normalized != original)
}

/** The caller has already validated the original RE2 expression. Preserve syntax escapes and
 * Unicode properties verbatim, transforming only literal escapes (including octal and hex). */
private fun regexEscape(query: String, start: Int, inClass: Boolean): RegexToken {
    val escaped = query.codePointAt(start + 1)
    val next = start + 1 + Character.charCount(escaped)
    if (escaped == 'x'.code) {
        val braced = query.getOrNull(next) == '{'
        val end = if (braced) query.indexOf('}', next) + 1 else next + 2
        val hex = query.substring(if (braced) next + 1 else next, if (braced) end - 1 else end)
        return regexLiteral(hex.toInt(16), end, inClass)
    }
    if (escaped in '0'.code..'7'.code) {
        var end = next
        while (end < query.length && end < start + 4 && query[end] in '0'..'7') end++
        return regexLiteral(query.substring(start + 1, end).toInt(8), end, inClass)
    }
    if (escaped == 'p'.code || escaped == 'P'.code) {
        val end = if (query.getOrNull(next) == '{') query.indexOf('}', next) + 1 else next + 1
        return RegexToken(query.substring(start, end), end)
    }
    if (escaped >= 128 || escaped.toChar() !in 'a'..'z' && escaped.toChar() !in 'A'..'Z' &&
        escaped.toChar() !in '0'..'9') return regexLiteral(escaped, next, inClass)
    return RegexToken(query.substring(start, next), next)
}

private fun regexClass(query: String, start: Int): RegexToken {
    val tokens = ArrayList<RegexToken>()
    var index = start + 1
    val negated = query.getOrNull(index) == '^'
    if (negated) index++
    var first = true
    while (index < query.length) {
        val codePoint = query.codePointAt(index)
        if (codePoint == ']'.code && !first) {
            // Folding endpoints can silently broaden/reverse a Unicode range. A class union of
            // individual literals is safe; transformed ranges require the original RE2 alphabet.
            tokens.forEachIndexed { i, token ->
                if (token.hyphen && i > 0 && i < tokens.lastIndex &&
                    (tokens[i - 1].changed || tokens[i + 1].changed))
                    regexAccentError("正则字符范围的端点含变音符号")
            }
            return RegexToken(buildString {
                append('['); if (negated) append('^')
                tokens.forEach { append(it.text) }; append(']')
            }, index + 1)
        }
        val token = when {
            codePoint == '\\'.code -> regexEscape(query, index, inClass = true)
            codePoint == '['.code && query.getOrNull(index + 1) == ':' && query.indexOf(":]", index + 2) >= 0 -> {
                val end = query.indexOf(":]", index + 2) + 2
                RegexToken(query.substring(index, end), end)
            }
            codePoint == '-'.code -> RegexToken("-", index + 1, hyphen = true)
            else -> regexLiteral(codePoint, index + Character.charCount(codePoint), inClass = true)
        }
        tokens += token
        index = token.end
        first = false
    }
    // An unterminated class is rejected by the original-pattern validation before this function.
    throw ReaderSearchException("正则字符类未闭合")
}

/** RE2 grammar is ASCII. Leave it intact and fold each Unicode literal/escape separately; \Q
 * segments are emitted as literal atoms so quoted punctuation never acquires regex meaning. */
private fun normalizeRegex(query: String): String = buildString(query.length) {
    var index = 0
    while (index < query.length) {
        val codePoint = query.codePointAt(index)
        when {
            codePoint == '['.code -> {
                val token = regexClass(query, index)
                append(token.text); index = token.end
            }
            codePoint == '\\'.code && query.getOrNull(index + 1) == 'Q' -> {
                val stop = query.indexOf("\\E", index + 2).takeIf { it >= 0 } ?: query.length
                index += 2
                while (index < stop) {
                    val cp = query.codePointAt(index)
                    val token = regexLiteral(cp, index + Character.charCount(cp), inClass = false)
                    append(token.text); index = token.end
                }
                index = if (stop < query.length) stop + 2 else stop
            }
            codePoint == '\\'.code -> {
                val token = regexEscape(query, index, inClass = false)
                append(token.text); index = token.end
            }
            codePoint >= 128 -> {
                val token = regexLiteral(codePoint, index + Character.charCount(codePoint), inClass = false)
                append(token.text); index = token.end
            }
            else -> { append(query[index]); index++ }
        }
    }
}
