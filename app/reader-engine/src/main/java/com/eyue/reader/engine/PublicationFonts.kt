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
        // A 64-bit FNV-1a mix: tokens are in-process URL path segments (not disk identities), so a
        // 64-bit space is far beyond collision reach for a book's spine, and building thousands of
        // SHA-256 digests on the open path was measurable. The SHA digest stays for disk identities.
        var hash = -3750763034362895579L // FNV-1a 64-bit offset basis (0xcbf29ce484222325 unsigned)
        for (unit in "$publicationIdentity:$document:${FontSubsetNative.VERSION}".chars()) {
            hash = (hash xor unit.toLong()) * 1099511628211L // FNV prime
        }
        java.lang.Long.toHexString(hash)
    }

    /**
     * The toolkit's parser chain runs the publication callback more than once, and each run used to
     * rebuild the whole per-document declaration set — thousands of Links for a serialized novel,
     * seconds of CPU on the open path. The set is a pure function of the publication identity, so
     * the derived maps and link list are memoized across runs (and instances) under that identity.
     */
    private class Derived(val key: String, build: () -> Triple<List<Link>,
        Map<Url, Url>, Map<Url, Pair<ReaderFontResource, Url>>>) {
        val value: Triple<List<Link>, Map<Url, Url>, Map<Url, Pair<ReaderFontResource, Url>>> by lazy(build)
    }

    private companion object {
        @Volatile private var derived: Derived? = null
    }

    private fun derivedKey(html: Map<Url, MediaType>) = "$publicationIdentity:${html.size}"

    private fun derivedFor(html: Map<Url, MediaType>): Triple<List<Link>, Map<Url, Url>, Map<Url, Pair<ReaderFontResource, Url>>> {
        derived?.takeIf { it.key == derivedKey(html) }?.let { return it.value }
        val built = Triple(
            fonts.map { Link(url(it), mediaType = MediaType("font/ttf")) } +
                html.filterValues { it.isHtml }.keys.flatMap { document ->
                    listOf(Link(scriptUrl(document), mediaType = MediaType("text/javascript"))) +
                        fonts.map { font -> Link(subsetUrl(document, font), mediaType = MediaType("font/otf")) }
                },
            scriptsFor(html), subsetsFor(html))
        derived = Derived(derivedKey(html)) { built }
        return built
    }

    private fun scriptsFor(html: Map<Url, MediaType>): Map<Url, Url> =
        html.filterValues { it.isHtml }.keys.associateBy(::scriptUrl)

    private fun subsetsFor(html: Map<Url, MediaType>): Map<Url, Pair<ReaderFontResource, Url>> =
        html.filterValues { it.isHtml }.keys
            .flatMap { document -> fonts.map { font -> subsetUrl(document, font) to (font to document) } }.toMap()

    /** Readium freezes its MIME map at publication creation, before any document is requested. */
    fun links(documents: Map<Url, MediaType>): List<Link> = derivedFor(documents).first

    fun wrap(delegate: Container<Resource>, html: Map<Url, MediaType>, baseUrl: AbsoluteUrl?): Container<Resource> {
        val (links, scripts, subsets) = derivedFor(html)
        return object : Container<Resource> {
            override val entries: Set<Url> = delegate.entries + links.map { it.url() }
            override fun get(url: Url): Resource? {
                scripts[url]?.let { document -> return scriptResource {
                    fontScript(document, plan(document, delegate, html), baseUrl)
                }.jniGuarded() }
                subsets[url]?.let { (font, document) -> return subsetResource(font) { plan(document, delegate, html) }.jniGuarded() }
                fonts.firstOrNull { url(it) == url }?.let { font -> return originalResource(font).jniGuarded() }
                val resource: Resource = delegate[url] ?: return null
                val type: MediaType = html[url] ?: return resource.jniGuarded()
                if (!type.isHtml || fonts.isEmpty()) return resource.buffered(resourceLength = null, bufferSize = 256 * 1024).jniGuarded()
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
    }

    /**
     * Pre-generates the document's coverage plan and the selected font's subset off the render
     * path. The installed faces use font-display:block, so a document whose subset is not yet
     * cached renders invisible text on paper — the "loading ends in a blank page" failure.
     * Warming during open turns that on-demand native subsetting into disk-cache hits. Only the
     * family the reader actually displays is warmed; Chromium downloads no other face.
     */
    suspend fun warm(document: Url, container: Container<Resource>, types: Map<Url, MediaType>, font: ReaderFontResource) {
        if (fonts.isEmpty()) return
        try {
            val characters: IntArray = plan(document, container, types)
            val resource: Resource = subsetResource(font) { characters }
            try { resource.read(null) } finally { resource.close() }
        } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
        catch (_: Exception) {
            // Best effort only: a warm failure (missing document, native subset error) must not
            // fail the open — the document's own request path still generates or degrades.
        }
    }

    /** warm() for the family addressed by its display name, as ReaderStyle carries it. */
    suspend fun warmNamed(document: Url, container: Container<Resource>, types: Map<Url, MediaType>, fontName: String?) {
        if (fontName == null || fonts.isEmpty()) return
        val font: ReaderFontResource = fonts.firstOrNull { it.name == fontName } ?: return
        warm(document, container, types, font)
    }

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

    /**
     * Barrier between every resource we serve and Chromium's JNI callback. The WebView server calls
     * Resource methods from Chromium threads; a Throwable crossing that boundary is rethrown by
     * JniAndroid as an uncaught native crash and kills the process ("FATAL EXCEPTION:
     * ThreadPoolForeground", seen with "zip file closed" after the container was closed under an
     * in-flight chapter prefetch). At this boundary every failure must be a failed Try instead.
     */
    private fun readError(error: Throwable): ReadError.Decoding =
        ReadError.Decoding(error as? IOException ?: IOException("Reader resource serving failed", error))

    private fun Resource.jniGuarded(): Resource = object : Resource by this {
        override suspend fun properties(): Try<Resource.Properties, ReadError> =
            try { this@jniGuarded.properties() } catch (error: Throwable) { Try.failure(readError(error)) }
        override suspend fun length(): Try<Long, ReadError> =
            try { this@jniGuarded.length() } catch (error: Throwable) { Try.failure(readError(error)) }
        override suspend fun read(range: LongRange?): Try<ByteArray, ReadError> =
            try { this@jniGuarded.read(range) } catch (error: Throwable) { Try.failure(readError(error)) }
    }

    private fun scriptResource(prepare: suspend () -> String): Resource = InMemoryResource(null, Resource.Properties()) {
        withContext(Dispatchers.IO) {
            try { checkOpen(); Try.success(prepare().toByteArray()) }
            catch (error: IOException) { Try.failure(ReadError.Decoding(error)) }
            // Closing the session races with WebView's in-flight chapter prefetches. The exception
            // must fail the request here: it is served on a Chromium thread, and a CancellationException
            // crossing the JNI callback boundary is treated by JniAndroid as uncaught — it kills the
            // whole process ("FATAL EXCEPTION: ThreadPoolForeground"). A failed resource is benign.
            catch (cancelled: CancellationException) {
                Try.failure(ReadError.Decoding(IOException("Reader font session was closed while serving", cancelled)))
            }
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
        // Same JNI-boundary rule as scriptResource: any failure on the serving path must surface as
        // a failed resource, never as an exception escaping into Chromium (process-killing crash).
        catch (cancelled: CancellationException) {
            FailureResource(ReadError.Decoding(IOException("Reader font session was closed while serving '${font.name}'", cancelled)))
        }
        catch (error: Exception) {
            FailureResource(ReadError.Decoding(IOException("Cannot serve reader font '${font.name}', source=${font.source}", error)))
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
