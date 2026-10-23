@file:OptIn(org.readium.r2.shared.InternalReadiumApi::class)
package com.eyue.reader.engine

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import org.readium.r2.shared.publication.Link
import org.readium.r2.shared.publication.Locator
import org.readium.r2.shared.util.AbsoluteUrl
import org.readium.r2.shared.util.RelativeUrl
import org.readium.r2.shared.util.Try
import org.readium.r2.shared.util.Url
import org.readium.r2.shared.util.data.Container
import org.readium.r2.shared.util.file.FileResource
import org.readium.r2.shared.util.mediatype.MediaType
import org.readium.r2.shared.util.resource.Resource
import org.readium.r2.shared.util.resource.StringResource
import org.readium.r2.shared.util.resource.map
import java.io.File
import java.nio.charset.Charset

/** Display-only resources belong to one session; originals and cached XHTML are never modified. */
internal class PublicationDisplayBridge(private val context: Context, initialStyle: ReaderStyle) {
    val applicationContext: Context get() = context
    @Volatile private var settings = 0L to initialStyle
    var style: ReaderStyle
        get() = settings.second
        @Synchronized set(value) { if (settings.second != value) settings = (settings.first + 1L) to value }
    val revision: Long get() = settings.first
    private val root = "__eread_display/"
    private val script by lazy { context.assets.open("eread/reader-display.js").bufferedReader().use { it.readText() } }
    private val dictionaries = mutableMapOf<String, String>()
    private val conversionEntries = java.util.concurrent.ConcurrentHashMap<ReaderChineseConversion, Map<Char, List<Pair<String, String>>>>()
    fun preload(mode: ReaderChineseConversion) {
        if (mode != ReaderChineseConversion.ORIGINAL) dictionary(if (mode == ReaderChineseConversion.SIMPLIFIED) "TS" else "ST")
    }
    fun convertText(source: String, mode: ReaderChineseConversion = style.chineseConversion): String {
        val entries = conversionEntries[mode] ?: return source
        return buildString(source.length) {
            var index = 0
            while (index < source.length) {
                val matched = entries[source[index]]?.firstOrNull { source.startsWith(it.first, index) }
                if (matched != null) { append(matched.second); index += matched.first.length }
                else { append(source[index]); index++ }
            }
        }
    }
    fun displayLocator(locator: Locator): Locator {
        val before = locator.text.before.orEmpty()
        val highlight = locator.text.highlight.orEmpty()
        val after = locator.text.after.orEmpty()
        // Phrase dictionaries need adjacent context: 头|发 must retain 頭|髮 at a selection boundary.
        val converted = convertText(before + highlight + after)
        return locator.copy(text = locator.text.copy(
            before = locator.text.before?.let { converted.substring(0, before.length) },
            highlight = locator.text.highlight?.let { converted.substring(before.length, before.length + highlight.length) },
            after = locator.text.after?.let { converted.substring(before.length + highlight.length) }))
    }
    val hasConversionHistory: Boolean get() = conversionEntries.isNotEmpty()
    fun sourceLocator(locator: Locator, source: String): Locator? {
        if (!hasConversionHistory) return locator
        val highlight = locator.text.highlight ?: return locator
        fun normalize(value: String) = value.replace(Regex("[\\s\\u00a0]+"), " ").trim()
        val plain = normalize(source)
        val needle = normalize(highlight)
        if (needle.isEmpty()) return null
        val before = normalize(locator.text.before.orEmpty())
        val after = normalize(locator.text.after.orEmpty())
        var best = -1
        var bestScore = -1
        var equalBest = false
        val modes = listOf(ReaderChineseConversion.ORIGINAL, style.chineseConversion) + conversionEntries.keys
        modes.distinct().forEach { conversion ->
            val visible = convertText(plain, conversion)
            var offset = visible.indexOf(needle)
            while (offset >= 0) {
                var score = 0
                val previous = visible.substring(maxOf(0, offset - before.length), offset).trim()
                val following = visible.substring(offset + needle.length, minOf(visible.length, offset + needle.length + after.length)).trim()
                if (before.isNotEmpty() && before.endsWith(previous)) score += previous.length
                if (after.isNotEmpty() && after.startsWith(following)) score += following.length
                if (score > bestScore) { best = offset; bestScore = score; equalBest = false }
                else if (score == bestScore && best != offset) equalBest = true
                offset = visible.indexOf(needle, offset + 1)
            }
        }
        if (best < 0 || equalBest) return null
        return locator.copy(text = locator.text.copy(highlight = plain.substring(best, best + needle.length),
            before = plain.substring(maxOf(0, best - before.length), best),
            after = plain.substring(best + needle.length, minOf(plain.length, best + needle.length + after.length))))
    }
    val links: List<Link> = listOf(
        Link(RelativeUrl(root + "display.js")!!, mediaType = MediaType("text/javascript")),
        Link(RelativeUrl(root + "style.json")!!, mediaType = MediaType("application/json")),
        Link(RelativeUrl(root + "SIMPLIFIED.json")!!, mediaType = MediaType("application/json")),
        Link(RelativeUrl(root + "TRADITIONAL.json")!!, mediaType = MediaType("application/json")),
        Link(RelativeUrl(root + "background")!!, mediaType = MediaType("image/png")),
    )
    fun wrap(delegate: Container<Resource>, html: Map<Url, MediaType>, baseUrl: AbsoluteUrl?): Container<Resource> = object : Container<Resource> {
        override val entries = delegate.entries + links.map { it.url() }
        override fun get(url: Url): Resource? {
            val path = url.removeQuery().removeFragment().toString()
            return when (path) {
                root + "display.js" -> StringResource(script)
                root + "style.json" -> StringResource(styleJson())
                root + "SIMPLIFIED.json" -> StringResource { Try.success(dictionary("TS")) }
                root + "TRADITIONAL.json" -> StringResource { Try.success(dictionary("ST")) }
                root + "background" -> style.backgroundImagePath?.let(::File)?.takeIf(File::isFile)?.let(::FileResource)
                else -> delegate[url]?.let { resource ->
                    val mediaType = html[url]
                    if (mediaType == null || !mediaType.isHtml) resource else resource.map { bytes ->
                        // Decode exactly as the declared resource; replace only the document head suffix.
                        val charset = mediaType.charset ?: detectCharset(bytes)
                        val source = bytes.toString(charset)
                            .replace(Regex("(<\\?xml[^>]*encoding\\s*=\\s*[\"'])[^\"']+", RegexOption.IGNORE_CASE), "$1UTF-8")
                            .replace(Regex("(<meta[^>]*charset\\s*=\\s*[\"']?)[A-Za-z0-9_-]+", RegexOption.IGNORE_CASE), "$1UTF-8")
                        val scriptUrl = (baseUrl ?: AbsoluteUrl("https://readium_package/")!!)
                            .resolve(RelativeUrl(root + "display.js")!!).toString()
                        val tag = "<script src=\"$scriptUrl\" defer=\"defer\"></script>"
                        val end = Regex("</head\\s*>", RegexOption.IGNORE_CASE).find(source)
                        val body = Regex("<body(?:\\s|>)", RegexOption.IGNORE_CASE).find(source)
                        val injected = when {
                            end != null -> source.replaceRange(end.range.first, end.range.first, tag)
                            body != null -> source.replaceRange(body.range.first, body.range.first, tag)
                            else -> return@map Try.success(bytes)
                        }
                        // Readium normalizes its injected output to UTF-8. Feed its declared input
                        // charset here, with UTF-8 declarations ready for that final normalization.
                        Try.success(injected.toByteArray(mediaType.charset ?: Charsets.UTF_8))
                    }
                }
            }
        }
        override fun close() = delegate.close()
    }
    private fun styleJson(): String {
        val snapshot = settings
        return snapshot.second.let {
        JSONObject().put("revision", snapshot.first).put("conversion", it.chineseConversion.name).put("bold", it.bold)
            .put("background", it.backgroundColor).put("foreground", it.textColor)
            .put("overrideColors", true).put("backgroundImage", it.backgroundImagePath != null)
            .put("imageOpacity", it.backgroundImageOpacity.coerceIn(0.0, 1.0))
            .put("imageRevision", it.backgroundImagePath?.let { path -> File(path).let { file -> "${file.path.hashCode()}-${file.lastModified()}" } }.orEmpty())
            .put("imageBlur", it.backgroundImageBlur.coerceIn(0.0, 40.0)).toString()
        }
    }
    private fun dictionary(prefix: String): String = synchronized(dictionaries) {
        dictionaries.getOrPut(prefix) {
            val entries = HashMap<String, String>()
            listOf("Characters", "Phrases").forEach { suffix ->
                context.assets.open("opencc/$prefix$suffix.txt").bufferedReader().useLines { lines ->
                    lines.filter { it.isNotBlank() && !it.startsWith('#') }.forEach { line ->
                        val parts = line.split('\t', limit = 2)
                        if (parts.size == 2) {
                            val replacement = parts[1].substringBefore(' ')
                            // DOM text offsets remain identical to source Locators. Unequal-length phrases
                            // fall back to character entries so old selections/notes never shift silently.
                            if (parts[0].length == replacement.length) entries[parts[0]] = replacement
                        }
                    }
                }
            }
            val mode = if (prefix == "TS") ReaderChineseConversion.SIMPLIFIED else ReaderChineseConversion.TRADITIONAL
            conversionEntries[mode] = entries.entries.groupBy { it.key.first() }.mapValues { (_, values) ->
                values.sortedByDescending { it.key.length }.map { it.key to it.value }
            }
            JSONObject().also { json -> entries.entries.groupBy { it.key.first() }.forEach { (first, values) ->
                json.put(first.toString(), JSONArray().also { array -> values.sortedByDescending { it.key.length }.forEach {
                    array.put(JSONArray().put(it.key).put(it.value))
                } })
            } }.toString()
        }
    }
    private fun detectCharset(bytes: ByteArray): Charset {
        if (bytes.size >= 2 && bytes[0] == 0xff.toByte() && bytes[1] == 0xfe.toByte()) return Charsets.UTF_16LE
        if (bytes.size >= 2 && bytes[0] == 0xfe.toByte() && bytes[1] == 0xff.toByte()) return Charsets.UTF_16BE
        val header = bytes.copyOfRange(0, minOf(bytes.size, 1024)).toString(Charsets.ISO_8859_1)
        val declared = Regex("(?:encoding|charset)\\s*=\\s*[\"']?([A-Za-z0-9_-]+)", RegexOption.IGNORE_CASE)
            .find(header)?.groupValues?.get(1)
        return declared?.let { runCatching { Charset.forName(it) }.getOrNull() } ?: Charsets.UTF_8
    }
}
