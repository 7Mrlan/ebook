package com.eyue.reader.engine

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import org.jsoup.parser.Parser
import org.json.JSONObject
import java.io.Closeable
import java.io.DataInputStream
import java.io.File
import java.net.URI
import java.net.URLDecoder
import java.security.MessageDigest
import java.util.RandomAccess
import java.util.concurrent.atomic.AtomicReferenceArray
import java.util.zip.ZipFile

/** Read-only list: an index publishes one value even when background consumers race the UI. */
private class ImmutableMemoizedList<T : Any>(override val size: Int, private val create: (Int) -> T) : AbstractList<T>(), RandomAccess {
    private val values = AtomicReferenceArray<T>(size)

    override fun get(index: Int): T {
        if (index < 0 || index >= size) throw IndexOutOfBoundsException("index: $index, size: $size")
        return values.get(index) ?: synchronized(values) {
            values.get(index) ?: create(index).also { values.set(index, it) }
        }
    }
}

/** Immutable package data may be shared; every session owns and closes its own ZIP handle. */
internal class EpubArchive(file: File) : Closeable {
    private val zip = ZipFile(file)
    internal data class SpineItem(val href: String, val path: String, val mediaType: String,
        val title: String, val linear: Boolean, val size: Long, val legacyHref: String)
    private data class TocItem(val title: String, val href: String, val children: List<TocItem>)
    private data class Structure(val opfPath: String, val title: String, val author: String,
        val fixedLayout: Boolean, val spine: List<SpineItem>, val toc: List<TocItem>,
        val coverPath: String?, val entrySizes: Map<String, Long>)

    private val structure: Structure = try {
        // The LRU holds only package values, never a DOM, SHA-bound anchor or open ZIP/stream.
        // A central-directory fingerprint also invalidates same-path replacements with new CRCs.
        val digest = MessageDigest.getInstance("SHA-256")
        zip.entries().asSequence().forEach { entry ->
            digest.update("${entry.name}\u0000${entry.crc}:${entry.size}:${entry.compressedSize}\n".toByteArray())
        }
        val key = file.canonicalPath + ":" + digest.digest().joinToString("") { "%02x".format(it) }
        synchronized(structures) { structures[key] ?: parseStructure().also { structures[key] = it } }
    } catch (error: Throwable) {
        zip.close()
        throw error
    }

    val spine get() = structure.spine
    val sizes: LongArray = LongArray(spine.size) { if (spine[it].linear) spine[it].size.coerceAtLeast(0) else 0 }
    val entrySizes get() = structure.entrySizes
    val opfPath get() = structure.opfPath

    private fun parseStructure(): Structure {
        val container = readXml("META-INF/container.xml") ?: corrupt("EPUB 缺少 container.xml")
        val opfPath = container.selectFirst("rootfile")?.attr("full-path")?.takeIf { it.isNotBlank() }
            ?.let { resolveHref(it, "") } ?: corrupt("EPUB 没有有效的包文件路径")
        val opf = readXml(zipPath(opfPath)) ?: corrupt("EPUB 包文件无法解析")
        val metadata = opf.selectFirst("metadata")
        fun local(name: String) = metadata?.children()?.filter { it.tagName().substringAfter(':') == name }.orEmpty()
        val manifest = opf.select("manifest > item").associateBy { it.attr("id") }
        val order = opf.select("spine > itemref").mapNotNull { ref ->
            val item = manifest[ref.attr("idref")] ?: return@mapNotNull null
            val href = resolveHref(item.attr("href"), opfPath) ?: return@mapNotNull null
            val path = zipPath(href)
            SpineItem(href, path, item.attr("media-type"), "", ref.attr("linear") != "no", zip.getEntry(path)?.size ?: 0, item.attr("href"))
        }
        if (order.isEmpty()) corrupt("EPUB 没有可阅读的章节")
        fun navEntries(list: Element, base: String): List<TocItem> = list.children().filter { it.tagName() == "li" }.mapNotNull { li ->
            val children = li.children().firstOrNull { it.tagName() == "ol" }?.let { navEntries(it, base) }.orEmpty()
            val label = li.children().firstOrNull { it.tagName() == "a" || it.tagName() == "span" }
            val href = label?.takeIf { it.tagName() == "a" }?.attr("href")?.let { resolveHref(it, base) }
                ?: children.firstOrNull()?.href ?: return@mapNotNull null
            TocItem(label?.text().orEmpty(), href, children)
        }
        fun ncxEntries(parent: Element, base: String): List<TocItem> = parent.children().filter { it.tagName() == "navPoint" }.mapNotNull { point ->
            val src = point.children().firstOrNull { it.tagName() == "content" }?.attr("src") ?: return@mapNotNull null
            val href = resolveHref(src, base) ?: return@mapNotNull null
            TocItem(point.selectFirst("navLabel > text")?.text().orEmpty(), href, ncxEntries(point, base))
        }
        val nav = manifest.values.firstOrNull { "nav" in it.attr("properties").split(Regex("\\s+")) }
        val navHref = nav?.attr("href")?.let { resolveHref(it, opfPath) }
        val navDoc = navHref?.let { readXml(zipPath(it)) }
        val tocNav = navDoc?.select("nav")?.firstOrNull { "toc" in it.attr("epub:type").split(Regex("\\s+")) }
            ?: navDoc?.selectFirst("nav")
        var toc = tocNav?.children()?.firstOrNull { it.tagName() == "ol" }?.let { navEntries(it, navHref!!) }.orEmpty()
        if (toc.isEmpty()) {
            val ncx = manifest[opf.selectFirst("spine")?.attr("toc")]
                ?: manifest.values.firstOrNull { it.attr("media-type") == "application/x-dtbncx+xml" }
            val href = ncx?.attr("href")?.let { resolveHref(it, opfPath) }
            val map = href?.let { readXml(zipPath(it)) }?.selectFirst("navMap")
            if (map != null) toc = ncxEntries(map, href)
        }
        val navigationToc = toc
        if (toc.isNotEmpty() && toc.all { it.children.isEmpty() }) {
            val guide = opf.selectFirst("guide > reference[type=toc][href]")
                ?.let { resolveHref(it.attr("href"), opfPath) }
            val landmark = navDoc?.select("nav")?.firstOrNull { "landmarks" in it.attr("epub:type").split(Regex("\\s+")) }
                ?.select("a[href]")?.firstOrNull { "toc" in it.attr("epub:type").split(Regex("\\s+")) }
                ?.let { resolveHref(it.attr("href"), navHref!!) }
            val declaredContents = guide ?: landmark?.takeUnless { zipPath(it) == navHref }
            val convertedMobi = nav?.id() == "eread-nav"
            if (declaredContents != null || convertedMobi) {
                // The optional source page may be unavailable. Only verified hierarchy can
                // replace the flat navigation, and a hint must never make the book fail to open.
                toc = runCatching { restoreContentsDepth(declaredContents, convertedMobi, order.first(), toc) }.getOrNull() ?: toc
            }
        }
        val titles = mutableMapOf<String, String>()
        fun collect(items: List<TocItem>) { items.forEach { collect(it.children); titles.putIfAbsent(it.href.substringBefore('#'), it.title) } }
        // Indentation recovery changes the displayed outline only. Keep the established
        // reading-order title when a parent and child target different anchors in one file.
        collect(navigationToc)
        val cover = manifest.values.firstOrNull { "cover-image" in it.attr("properties").split(Regex("\\s+")) }
            ?: opf.selectFirst("metadata > meta[name=cover]")?.attr("content")?.let(manifest::get)
        return Structure(opfPath, local("title").firstOrNull()?.text().orEmpty(), local("creator").joinToString { it.text() },
            opf.selectFirst("meta[property=rendition:layout]")?.text() == "pre-paginated",
            order.map { it.copy(title = titles[it.href].orEmpty()) }, toc,
            cover?.attr("href")?.let { resolveHref(it, opfPath) }?.let(::zipPath),
            zip.entries().asSequence().filter { !it.isDirectory }.associate { it.name to it.size })
    }

    private fun restoreContentsDepth(declaredContents: String?, convertedMobi: Boolean, first: SpineItem,
        flat: List<TocItem>): List<TocItem>? {
        // The optional hint never reads arbitrary chapters. The converted guide is usually
        // stored on the first spine item, and its link identifies exactly one contents page.
        fun readContents(href: String): Element? {
            val path = zipPath(href)
            val entry = zip.getEntry(path) ?: return null
            if (entry.size !in 1..TOC_HINT_READ_LIMIT) return null
            val bytes = ByteArray(entry.size.toInt())
            DataInputStream(zip.getInputStream(entry)).use { input ->
                input.readFully(bytes)
                if (input.read() != -1) return null
            }
            return Jsoup.parse(bytes.toString(Charsets.UTF_8), path, Parser.xmlParser())
        }
        val firstDocument by lazy(LazyThreadSafetyMode.NONE) { readContents(first.href) }
        val contentsHref = declaredContents ?: (if (convertedMobi)
            firstDocument?.selectFirst("a[data-mobi-reference-type=toc][href]")?.let { resolveHref(it.attr("href"), first.href) }
            else null) ?: return null
        val contents = if (zipPath(contentsHref) == first.path) firstDocument else readContents(contentsHref)
        val body = contents?.selectFirst("body") ?: return null
        val links = body.select("a[href]:not([data-mobi-reference-type])").filter { it.text().isNotBlank() }
        // Match every target including its fragment and occurrence order. Use the source page
        // only for depth; the verified navigation labels and targets remain authoritative.
        if (links.size != flat.size || links.indices.any { resolveHref(links[it].attr("href"), contentsHref) != flat[it].href })
            return null
        val levels = links.map { link ->
            val parents = link.parents()
            val quotes = parents.count { it.tagName() == "blockquote" }
            val lists = parents.count { it.tagName() == "ol" || it.tagName() == "ul" }
            quotes + (lists - 1).coerceAtLeast(0)
        }
        val baseLevel = levels.first()
        val depths = levels.map { it - baseLevel }
        if (depths.any { it !in 0..12 } || depths.none { it > 0 } ||
            depths.zipWithNext().any { (previous, next) -> next > previous + 1 }) return null

        var cursor = 0
        fun readLevel(depth: Int): List<TocItem> = buildList {
            while (depths.getOrNull(cursor) == depth) {
                val entry = flat[cursor++]
                val children = if (depths.getOrNull(cursor) == depth + 1) readLevel(depth + 1) else emptyList()
                add(entry.copy(children = children))
            }
        }
        return readLevel(0)
    }

    fun metadata(sha256: String?): ReaderMetadata {
        // Each metadata owns its SHA-bound anchors. Factories capture package values only, so
        // even an unvisited index remains valid after this session closes its ZIP handle.
        val snapshot = structure
        val order = snapshot.spine
        val readingOrder = ImmutableMemoizedList(order.size) { index ->
            val item = order[index]
            ReaderEntry(item.title, publicationAnchor(item, index, order.size, 0.0, sha256))
        }
        val indices = lazy(LazyThreadSafetyMode.SYNCHRONIZED) { order.withIndex().associate { it.value.href to it.index } }
        val entries = if (snapshot.toc.isEmpty()) readingOrder else tocEntries(snapshot.toc, order.size, indices, sha256)
        return ReaderMetadata(snapshot.title, snapshot.author, entries, snapshot.fixedLayout, readingOrder)
    }

    fun anchorAt(index: Int, progression: Double, sha256: String?): ReaderAnchor.Publication? = spine.getOrNull(index)?.let { item ->
        publicationAnchor(item, index, spine.size, progression, sha256)
    }

    /** Resolve historical OPF-relative paths only at the compatibility boundary, never by suffix. */
    fun canonicalHref(href: String, canonical: Boolean, index: Int = -1): String? {
        val path = href.substringBefore('#')
        // A canonical href is already decodeURI output; parsing it again would turn a literal
        // "%20" filename into a space. Old anchors can disambiguate OPF/root aliases with index.
        if (canonical && spine.any { it.href == path }) return href
        val direct = resolveHref(href, "")
        val relative = resolveHref(href, structure.opfPath)
        if (!canonical) spine.getOrNull(index)?.let { item ->
            if (item.href == path || item.href == relative?.substringBefore('#') || item.href == direct?.substringBefore('#'))
                return item.href + (href.substringAfter('#', "").takeIf { it.isNotEmpty() }?.let { "#$it" } ?: "")
        }
        return listOfNotNull(direct, relative).firstOrNull { candidate -> spine.any { it.href == candidate.substringBefore('#') } }
            ?: relative
    }

    fun progressEntry(progression: Double): Int? {
        val total = prefix.last()
        if (total <= 0) return spine.indexOfFirst { it.linear }.takeIf { it >= 0 }
        val target = progression.coerceIn(0.0, 1.0) * total
        if (target >= total) return sizes.indexOfLast { it > 0 }.takeIf { it >= 0 }
        var lo = 0; var hi = sizes.size
        while (lo < hi) { val mid = (lo + hi) ushr 1; if (prefix[mid + 1] > target) hi = mid else lo = mid + 1 }
        return lo.takeIf { it in spine.indices }
    }
    private val prefix: LongArray = LongArray(sizes.size + 1).also { p -> sizes.indices.forEach { p[it + 1] = p[it] + sizes[it] } }

    // Derived plain text is expensive (ZIP inflate + Jsoup parse of the whole chapter) and the
    // archive is immutable, so the result is safe to reuse. Selection anchors and the editor's
    // source lookup both hit the same few chapters repeatedly; a small LRU keeps off the hot path
    // without pinning every chapter of a large book.
    private val textCache = object : LinkedHashMap<Int, String>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Int, String>?) = size > TEXT_CACHE_SIZE
    }

    fun text(index: Int): String {
        synchronized(textCache) { textCache[index]?.let { return it } }
        val item = spine.getOrNull(index) ?: throw IndexOutOfBoundsException("EPUB chapter $index")
        val text = if (item.mediaType != "application/xhtml+xml" && item.mediaType != "text/html") "" else {
            val html = readText(item.path) ?: throw ReaderEngineException(
                ReaderEngineException.Kind.CORRUPT, "EPUB 章节资源缺失：${item.href}")
            PublicationTextPatch.text(html)
        }
        synchronized(textCache) { textCache[index] = text }
        return text
    }
    fun cover(): Bitmap? = structure.coverPath?.let { read(it) }?.let { BitmapFactory.decodeByteArray(it, 0, it.size) }
    fun read(path: String): ByteArray? = synchronized(zip) { zip.getEntry(path)?.let { zip.getInputStream(it).use { input -> input.readBytes() } } }
    private fun readText(path: String): String? = read(path)?.toString(Charsets.UTF_8)
    private fun readXml(path: String) = readText(path)?.let { Jsoup.parse(it, path, Parser.xmlParser()) }
    override fun close() = synchronized(zip) { zip.close() }

    companion object {
        /** Chapters of derived text retained for repeated anchor/editor lookups. */
        private const val TEXT_CACHE_SIZE = 4
        private const val TOC_HINT_READ_LIMIT = 512L * 1024

        private fun publicationAnchor(item: SpineItem, index: Int, orderSize: Int, progression: Double, sha256: String?) =
            ReaderAnchor.Publication(JSONObject().put("href", item.href).put("type", item.mediaType).put("index", index)
                .put("legacyHref", item.legacyHref)
                .put("epubPathVersion", 2).put("readingOrderSize", orderSize)
                .put("locations", JSONObject().put("progression", progression.coerceIn(0.0, 1.0))).toString(), sha256)

        private fun tocEntries(items: List<TocItem>, orderSize: Int, indices: Lazy<Map<String, Int>>, sha256: String?): List<ReaderEntry> =
            if (items.isEmpty()) emptyList() else ImmutableMemoizedList(items.size) { position ->
                val item = items[position]
                val index = indices.value[item.href.substringBefore('#')] ?: -1
                val locator = JSONObject().put("href", item.href).put("index", index).put("epubPathVersion", 2).put("readingOrderSize", orderSize)
                ReaderEntry(item.title, ReaderAnchor.Publication(locator.toString(), sha256), tocEntries(item.children, orderSize, indices, sha256))
            }

        private val structures = object : LinkedHashMap<String, Structure>(4, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Structure>) = size > 4
        }
        private fun corrupt(message: String): Nothing = throw ReaderEngineException(ReaderEngineException.Kind.CORRUPT, message)
        // Match upstream decodeURI: reserved characters stay escaped in hrefs, but decode for ZIP
        // entry lookup. '+' in a filename is never a form-space.
        private val reserved = Regex("(?i)%(?:3b|2f|3f|3a|40|26|3d|2b|24|2c|23)")
        internal fun resolveHref(value: String, base: String): String? = runCatching {
            val root = URI("https://epub.invalid/")
            fun escaped(text: String) = text.replace(" ", "%20").replace(Regex("%(?![0-9a-fA-F]{2})"), "%25")
            // base is already canonical/decodeURI output. Quote it as a path component before
            // resolving a new raw href, so literal %20, '[' etc. are not interpreted twice.
            val baseUri = URI(null, null, "/" + base.substringBefore('#'), null)
            val resolved = root.resolve(baseUri).resolve(escaped(value)).normalize()
            require(resolved.scheme == root.scheme && resolved.authority == root.authority)
            require(!resolved.rawPath.contains("/../"))
            fun decode(part: String) = URLDecoder.decode(part.replace("+", "%2B"), "UTF-8")
            val path = resolved.rawPath.removePrefix("/")
            val out = StringBuilder(); var offset = 0
            reserved.findAll(path).forEach { match -> out.append(decode(path.substring(offset, match.range.first))); out.append(match.value.uppercase()); offset = match.range.last + 1 }
            out.append(decode(path.substring(offset)))
            require(out.isNotEmpty())
            out.toString() + (resolved.rawFragment?.let { "#$it" } ?: "")
        }.getOrNull()
        private fun zipPath(href: String) = href.substringBefore('#')
    }
}
