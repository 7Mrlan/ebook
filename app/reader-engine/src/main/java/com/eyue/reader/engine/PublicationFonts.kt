@file:OptIn(org.readium.r2.shared.InternalReadiumApi::class)

package com.eyue.reader.engine

import android.content.Context
import android.util.AtomicFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import org.jsoup.parser.Parser
import org.readium.r2.shared.publication.Link
import org.readium.r2.shared.util.AbsoluteUrl
import org.readium.r2.shared.util.RelativeUrl
import org.readium.r2.shared.util.Try
import org.readium.r2.shared.util.Url
import org.readium.r2.shared.util.getOrElse
import org.readium.r2.shared.util.data.Container
import org.readium.r2.shared.util.data.ReadError
import org.readium.r2.shared.util.data.ReadException
import org.readium.r2.shared.util.file.FileResource
import org.readium.r2.shared.util.mediatype.MediaType
import org.readium.r2.shared.util.resource.InMemoryResource
import org.readium.r2.shared.util.resource.FailureResource
import org.readium.r2.shared.util.resource.Resource
import org.readium.r2.shared.util.resource.buffered
import org.readium.r2.shared.util.resource.map
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/** Versioned with the native library's feature policy: persisted subsets must never cross algorithms. */
internal object FontSubsetNative {
    const val VERSION: String = "hb15-features-all-v1"
    init { System.loadLibrary("reader_font") }
    external fun subset(path: String, characters: IntArray): ByteArray
}

/** A document owns its character coverage; the complementary face remains the exact selected font. */
internal fun fontCharacters(source: String): IntArray {
    val decoded: String = Parser.unescapeEntities(source, false)
    val expanded: String = decoded + decoded.uppercase(Locale.ROOT) + decoded.lowercase(Locale.ROOT)
    return (expanded.codePoints().toArray().asSequence() + (0x20..0x7e).asSequence())
        .filter { it !in 0xd800..0xdfff }.distinct().sorted().toList().toIntArray()
}

/** Coalescing preserves supplementary characters and avoids thousands of independent CSS rules. */
internal fun fontUnicodeRanges(characters: IntArray): String {
    val ranges: MutableList<String> = mutableListOf()
    var index: Int = 0
    while (index < characters.size) {
        val first: Int = characters[index]
        var last: Int = first
        while (index + 1 < characters.size && characters[index + 1] == last + 1) { index++; last++ }
        ranges += if (first == last) "U+${first.toString(16)}" else "U+${first.toString(16)}-${last.toString(16)}"
        index++
    }
    return ranges.joinToString(",")
}

/** Disjoint faces prevent FontFaceSet from treating the unneeded full font as a second pending match. */
internal fun fontUnicodeComplement(characters: IntArray): String {
    val ranges: MutableList<String> = mutableListOf()
    var first: Int = 0
    characters.forEach { point ->
        if (point > first) ranges += if (point - 1 == first) "U+${first.toString(16)}" else "U+${first.toString(16)}-${(point - 1).toString(16)}"
        first = point + 1
    }
    if (first <= 0x10ffff) ranges += "U+${first.toString(16)}-10ffff"
    return ranges.joinToString(",")
}

/** Font names come from imported filenames, so even quotes and HTML delimiters must stay CSS data. */
internal fun fontCssName(name: String): String = name.codePoints().toArray().joinToString("") { "\\${it.toString(16)} " }

/** Resource names follow actual input content without exposing private font paths to the document. */
internal fun fontDigest(value: String): String = MessageDigest.getInstance("SHA-256")
    .digest(value.toByteArray()).joinToString("") { (it.toInt() and 255).toString(16).padStart(2, '0') }

internal fun readerFontUrl(font: ReaderFontResource): Url =
    requireNotNull(RelativeUrl("__eread_fonts/${fontDigest(font.source.toString())}.ttf"))

/** AtomicFile does not serialize writers; one transaction lock spans overlapping reader sessions. */
private object FontCacheTransactions {
    val lock: Mutex = Mutex()
}

/** Only requested families are materialized. The cache holds files, never full CJK fonts in the heap. */
internal class PublicationFonts(private val context: Context, private val fonts: List<ReaderFontResource>,
    private val publicationIdentity: String, private val coverage: (String) -> IntArray) {
    private val plans: LinkedHashMap<Url, IntArray> = LinkedHashMap()
    private val planLock: Any = Any()
    private val documentTokens: ConcurrentHashMap<Url, String> = ConcurrentHashMap()
    private val fontIds: Map<ReaderFontResource, String> = fonts.associateWith { fontDigest(it.source.toString()) }
    private val root: File = File(context.cacheDir, "reader-font-subsets/${FontSubsetNative.VERSION}")
    @Volatile private var closed: Boolean = false

    private fun checkOpen() { if (closed) throw CancellationException("Reader font session was closed") }

    fun url(font: ReaderFontResource): Url = readerFontUrl(font)

    private fun scriptUrl(document: Url): Url = requireNotNull(RelativeUrl("__eread_fonts/${documentToken(document)}.js"))

    private fun subsetUrl(document: Url, font: ReaderFontResource): Url =
        requireNotNull(RelativeUrl("__eread_fonts/${documentToken(document)}/${fontIds.getValue(font)}.otf"))

    private fun documentToken(document: Url): String = documentTokens.computeIfAbsent(document) {
        fontDigest("$publicationIdentity:$document:${FontSubsetNative.VERSION}:${fontIds.values.joinToString(",")}")
    }

    /** Readium freezes its MIME map at publication creation, before any document is requested. */
    fun links(documents: Map<Url, MediaType>): List<Link> = fonts.map { Link(url(it), mediaType = MediaType("font/ttf")) } +
        documents.filterValues { it.isHtml }.keys.flatMap { document ->
            listOf(Link(scriptUrl(document), mediaType = MediaType("text/javascript"))) +
                fonts.map { Link(subsetUrl(document, it), mediaType = MediaType("font/otf")) }
        }

    fun wrap(delegate: Container<Resource>, html: Map<Url, MediaType>, baseUrl: AbsoluteUrl?): Container<Resource> = object : Container<Resource> {
        override val entries: Set<Url> = delegate.entries + links(html).map { it.url() }
        private val scripts: Map<Url, Url> = html.filterValues { it.isHtml }.keys.associateBy(::scriptUrl)
        private val subsets: Map<Url, Pair<ReaderFontResource, Url>> = html.filterValues { it.isHtml }.keys
            .flatMap { document -> fonts.map { font -> subsetUrl(document, font) to (font to document) } }.toMap()
        override fun get(url: Url): Resource? {
            scripts[url]?.let { document -> return scriptResource {
                fontScript(document, plan(document, delegate, html), baseUrl)
            } }
            subsets[url]?.let { (font, document) -> return subsetResource(font) { plan(document, delegate, html) } }
            fonts.firstOrNull { url(it) == url }?.let { font -> return originalResource(font) }
            val resource: Resource = delegate[url] ?: return null
            val type: MediaType = html[url] ?: return resource
            if (!type.isHtml || fonts.isEmpty()) return resource.buffered(resourceLength = null, bufferSize = 256 * 1024)
            return resource.map { bytes ->
                val charset = type.charset ?: Charsets.UTF_8
                val source: String = bytes.toString(charset)
                val head: MatchResult = Regex("</head\\s*>", RegexOption.IGNORE_CASE).find(source)
                    ?: return@map Try.success(bytes)
                val base: AbsoluteUrl = baseUrl ?: requireNotNull(AbsoluteUrl("https://readium_package/"))
                val scriptUrl: Url = scriptUrl(url)
                // A style tag here would make Readium mistake an unstyled book for publisher-styled
                // content and skip its default stylesheet. A synchronous head script keeps that contract
                // and body CFIs intact while installing faces before the first text node is parsed.
                Try.success(source.replaceRange(head.range.first, head.range.first,
                    "<script src=\"${base.resolve(scriptUrl)}\"></script>").toByteArray(charset))
            }
        }
        override fun close() {
            synchronized(planLock) { closed = true; plans.clear() }
            documentTokens.clear()
            delegate.close()
        }
    }

    /** Evicted plans are reconstructed from the immutable document, so a late request never becomes a 404. */
    private suspend fun plan(document: Url, container: Container<Resource>, types: Map<Url, MediaType>): IntArray {
        synchronized(planLock) { plans.remove(document)?.let { plans[document] = it; return it } }
        checkOpen()
        val resource: Resource = container[document] ?: throw IOException("Font coverage document is missing: $document")
        val bytes: ByteArray = try { resource.read().getOrElse { throw ReadException(it) } } finally { resource.close() }
        val characters: IntArray = coverage(bytes.toString(types[document]?.charset ?: Charsets.UTF_8))
        currentCoroutineContext().ensureActive()
        synchronized(planLock) {
            checkOpen()
            plans[document] = characters
            if (plans.size > 12) plans.remove(plans.keys.first())
        }
        return characters
    }

    private fun fontScript(document: Url, characters: IntArray, baseUrl: AbsoluteUrl?): String {
        val ranges: String = fontUnicodeRanges(characters)
        val complement: String = fontUnicodeComplement(characters)
        val base: AbsoluteUrl = baseUrl ?: requireNotNull(AbsoluteUrl("https://readium_package/"))
        val css: String = fonts.joinToString("") { font ->
            val family: String = "font-family:'${fontCssName(font.name)}';font-display:block;"
            "@font-face{$family src:url('${base.resolve(url(font))}');unicode-range:$complement;}" +
                "@font-face{$family src:url('${base.resolve(subsetUrl(document, font))}');unicode-range:$ranges;}"
        }
        return "(()=>{const s=document.createElement('style');s.textContent=${JSONObject.quote(css)};document.head.appendChild(s);})();"
    }

    private fun scriptResource(prepare: suspend () -> String): Resource = InMemoryResource(null, Resource.Properties()) {
        withContext(Dispatchers.IO) {
            try { checkOpen(); Try.success(prepare().toByteArray()) }
            catch (error: IOException) { Try.failure(ReadError.Decoding(error)) }
        }
    }

    private fun originalResource(font: ReaderFontResource): Resource = lazyResource(font) { original ->
        FileResource(original).buffered(original.length(), 256 * 1024)
    }

    private fun subsetResource(font: ReaderFontResource, prepare: suspend () -> IntArray): Resource = lazyResource(font) { original ->
        val characters: IntArray = prepare()
        val identity: String = fontDigest("${original.path}:${original.length()}:${original.lastModified()}:${characters.joinToString(",")}")
        val target: File = File(root, "$identity.otf")
        if (target.isFile) {
            target.setLastModified(System.currentTimeMillis())
            InMemoryResource(target.readBytes())
        } else {
            val bytes: ByteArray = FontSubsetNative.subset(original.absolutePath, characters)
            currentCoroutineContext().ensureActive()
            checkOpen()
            if (bytes.isEmpty()) FileResource(original).buffered(original.length(), 256 * 1024)
            else {
                val atomic: AtomicFile = AtomicFile(target)
                val output = atomic.startWrite()
                try { output.write(bytes); currentCoroutineContext().ensureActive(); checkOpen(); atomic.finishWrite(output) }
                catch (error: Throwable) { atomic.failWrite(output); throw error }
                trim(target)
                InMemoryResource(bytes)
            }
        }
    }

    private fun lazyResource(font: ReaderFontResource, open: suspend (File) -> Resource): Resource = object : Resource {
        private val lock: Mutex = Mutex()
        private var acquired: Resource? = null
        override val sourceUrl: AbsoluteUrl? = null
        private suspend fun acquire(): Resource = lock.withLock {
            acquired ?: withContext(Dispatchers.IO) {
                FontCacheTransactions.lock.withLock {
                    currentCoroutineContext().ensureActive()
                    checkOpen()
                    open(original(font))
                }
            }.also { acquired = it }
        }
        private suspend fun checkedResource(): Resource = try { acquire() }
        catch (error: IOException) {
            FailureResource(ReadError.Decoding(IOException("Cannot prepare reader font '${font.name}', source=${font.source}", error)))
        }
        override suspend fun properties(): Try<Resource.Properties, ReadError> = checkedResource().properties()
        override suspend fun length(): Try<Long, ReadError> = checkedResource().length()
        override suspend fun read(range: LongRange?): Try<ByteArray, ReadError> = checkedResource().read(range)
        override fun close() { acquired?.close() }
    }

    private fun original(font: ReaderFontResource): File = when (val source: ReaderFontSource = font.source) {
        is ReaderFontSource.LocalFile -> File(source.path).also {
            if (!it.isFile) throw IOException("Selected reader font is missing: ${it.path}")
        }
        is ReaderFontSource.Bundled -> {
            val target: File = File(context.filesDir, "reader-web-fonts/${source.revision}.ttf")
            if (!target.isFile) {
                val atomic: AtomicFile = AtomicFile(target)
                val output = atomic.startWrite()
                try {
                    context.resources.openRawResource(source.resourceId).use { input ->
                        val buffer: ByteArray = ByteArray(64 * 1024)
                        while (true) {
                            checkOpen()
                            val count: Int = input.read(buffer)
                            if (count < 0) break
                            output.write(buffer, 0, count)
                        }
                    }
                    checkOpen()
                    atomic.finishWrite(output)
                } catch (error: Throwable) { atomic.failWrite(output); throw error }
            }
            target
        }
    }

    /** LRU files are disposable; an open stream still owns its inode and new subsets publish atomically. */
    private fun trim(current: File) {
        val files: List<File> = root.listFiles()?.filter { it.extension == "otf" }?.sortedByDescending(File::lastModified).orEmpty()
        var retained: Long = 0L
        files.forEach { file ->
            retained += file.length()
            if (retained > 64L * 1024 * 1024 && file != current && !file.delete())
                throw IOException("Cannot evict reader font subset: ${file.path}")
        }
    }
}
