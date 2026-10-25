package com.eyue.reader.engine

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import org.jsoup.parser.Parser
import java.io.Closeable
import java.io.File
import java.util.zip.ZipFile

/**
 * EPUB 的容器/包/目录解析。
 *
 * 渲染已经交给 WebView 里的 foliate-js，但目录、元数据、朗读文本和封面不需要等 WebView：
 * 一次 zip 扫描就能拿到，界面打开时不会出现「目录稍后再说」的空档。这里只做包结构解析，
 * 不产出任何 HTML，也不参与排版。
 */
internal class EpubArchive(file: File) : Closeable {
    private val zip = ZipFile(file)
    private val root: String
    private val opf: Document
    private val opfDir: String

    /** 阅读顺序；[path] 是 zip 内路径，[href] 是相对 OPF 的路径，用于和 WebView 的 section id 对齐。 */
    internal data class SpineItem(val href: String, val path: String, val mediaType: String, val title: String?)

    val title: String
    val author: String
    val fixedLayout: Boolean
    val spine: List<SpineItem>

    /** 各章未压缩字节数，与 foliate 侧用来折算全书进度的量纲一致。 */
    val sizes: LongArray
    val toc: List<ReaderEntry>

    init {
        val container = readXml("META-INF/container.xml")
            ?: throw ReaderEngineException(ReaderEngineException.Kind.CORRUPT, "EPUB 缺少 container.xml")
        val opfPath = container.selectFirst("rootfile")?.attr("full-path")
            ?: throw ReaderEngineException(ReaderEngineException.Kind.CORRUPT, "EPUB 没有声明包文件")
        root = opfPath.substringBeforeLast('/', "")
        opfDir = root
        opf = readXml(opfPath)
            ?: throw ReaderEngineException(ReaderEngineException.Kind.CORRUPT, "EPUB 包文件无法解析")

        val metadata = opf.selectFirst("metadata")
        // XML 解析后是 dc:title / dc:creator，按本地名匹配才不会漏。
        fun local(name: String) = metadata?.children()?.filter { it.tagName().substringAfter(':') == name }.orEmpty()
        title = local("title").firstOrNull()?.text().orEmpty()
        author = local("creator").joinToString { it.text() }
        fixedLayout = opf.selectFirst("meta[property=rendition:layout]")?.text()
            ?.equals("pre-paginated", ignoreCase = true) == true

        val manifest = opf.select("manifest > item").associateBy { it.attr("id") }
        spine = opf.select("spine > itemref").mapNotNull { itemref ->
            val item = manifest[itemref.attr("idref")] ?: return@mapNotNull null
            val href = item.attr("href")
            SpineItem(href, resolve(href), item.attr("media-type"), null)
        }
        sizes = LongArray(spine.size) { i -> runCatching { zip.getEntry(spine[i].path)?.size ?: 0L }.getOrDefault(0L) }
        toc = readToc(manifest)
    }

    fun metadata(sha256: String?): ReaderMetadata = ReaderMetadata(
        title, author, toc.ifEmpty { spine.mapIndexed { index, item -> ReaderEntry(item.title.orEmpty(), anchor(index, item, 0.0, sha256)) } },
        fixedLayout, spine.mapIndexed { index, item -> ReaderEntry(item.title.orEmpty(), anchor(index, item, 0.0, sha256)) })

    /** 定位 JSON 一律带章节下标：只给 href 时，跨引擎恢复要靠字符串比对，容易落空。 */
    private fun anchor(index: Int, item: SpineItem, progression: Double, sha256: String?): ReaderAnchor.Publication =
        ReaderAnchor.Publication(
            org.json.JSONObject()
                .put("href", item.href)
                .put("type", item.mediaType)
                .put("index", index)
                .put("locations", org.json.JSONObject().put("progression", progression.coerceIn(0.0, 1.0)))
                .toString(), sha256)

    fun anchorAt(index: Int, progression: Double, sha256: String?): ReaderAnchor.Publication? =
        spine.getOrNull(index)?.let { anchor(index, it, progression, sha256) }

    /** 朗读与搜索用的纯文本；与渲染无关，因此不依赖 WebView 是否已就绪。 */
    fun text(index: Int): String {
        val item = spine.getOrNull(index) ?: return ""
        if (!item.mediaType.isHtml()) return ""
        val html = readText(item.path) ?: return ""
        val document = Jsoup.parse(html, item.path, Parser.xmlParser())
        document.select("script,style,head,title").remove()
        return document.body()?.wholeText()?.trim().orEmpty()
    }

    fun cover(): Bitmap? {
        val coverHref = opf.select("manifest > item[properties~=cover-image]").firstOrNull()?.attr("href")
            ?: opf.selectFirst("metadata > meta[name=cover]")?.attr("content")
                ?.let { id -> opf.select("manifest > item[id=$id]").firstOrNull()?.attr("href") }
            ?: return null
        val bytes = read(resolve(coverHref)) ?: return null
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
    }

    // --- 目录 -------------------------------------------------------------

    private fun readToc(manifest: Map<String, Element>): List<ReaderEntry> {
        val nav = opf.select("manifest > item[properties~=nav]").firstOrNull()
        if (nav != null) {
            val document = readXml(resolve(nav.attr("href"))) ?: return emptyList()
            val list = document.selectFirst("nav[epub\\:type=toc]")?.selectFirst("ol")
                ?: document.selectFirst("nav")?.selectFirst("ol")
            if (list != null) return navEntries(list, resolve(nav.attr("href")).substringBeforeLast('/'))
        }
        val ncx = opf.selectFirst("manifest > item[media-type=application/x-dtbncx+xml]")
            ?: opf.selectFirst("spine[toc]")?.attr("toc")?.let { manifest[it] }?.takeIf { it != null }
        if (ncx != null) {
            val document = readXml(resolve(ncx.attr("href"))) ?: return emptyList()
            val points = document.select("navMap > navPoint")
            if (points.isNotEmpty()) return points.map { point ->
                ReaderEntry(point.selectFirst("navLabel > text")?.text().orEmpty(),
                    anchorFor(point.selectFirst("content")?.attr("src").orEmpty()), emptyList())
            }
        }
        return emptyList()
    }

    private fun navEntries(list: Element, baseDir: String): List<ReaderEntry> = list.children()
        .filter { it.tagName() == "li" }
        .mapNotNull { item ->
            val link = item.selectFirst("a") ?: return@mapNotNull null
            val href = link.attr("href")
            ReaderEntry(link.text(), anchorFor(if (href.startsWith("/")) href.drop(1) else join(baseDir, href)),
                item.selectFirst("ol")?.let { navEntries(it, baseDir) } ?: emptyList())
        }

    private fun anchorFor(href: String): ReaderAnchor.Publication {
        val target = href.substringBefore('#')
        val index = spine.indexOfFirst { it.href == target || it.path == resolve(target) }.coerceAtLeast(0)
        val item = spine.getOrNull(index) ?: return ReaderAnchor.Publication("{}", null)
        return anchor(index, item, 0.0, null)
    }

    // --- zip 访问 ---------------------------------------------------------

    private fun resolve(href: String): String {
        val decoded = href.substringBefore('#')
        return when {
            root.isEmpty() -> decoded
            decoded.startsWith(root + "/") -> decoded
            else -> "$root/$decoded"
        }
    }

    private fun join(baseDir: String, href: String): String {
        if (baseDir.isEmpty()) return href
        var result = "$baseDir/$href"
        // 折叠 ../ 与 ./，否则 zip 里查不到条目
        while (result.contains("/../")) result = result.replace(Regex("[^/]+/\\.\\./"), "")
        return result.replace("/./", "/")
    }

    private fun read(path: String): ByteArray? = runCatching {
        zip.getEntry(path)?.let { entry -> zip.getInputStream(entry).use { it.readBytes() } }
    }.getOrNull()

    private fun readText(path: String): String? = read(path)?.toString(Charsets.UTF_8)

    private fun readXml(path: String): Document? =
        readText(path)?.let { Jsoup.parse(it, path, Parser.xmlParser()) }

    override fun close() = runCatching { zip.close() }.let { }

    private fun String.isHtml() =
        equals("application/xhtml+xml", true) || equals("text/html", true)
}
