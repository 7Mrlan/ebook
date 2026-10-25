@file:Suppress("SetJavaScriptEnabled")

package com.eyue.reader.engine

import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.Closeable
import java.io.File
import java.io.FileInputStream
import java.io.InputStream

/**
 * EPUB 渲染引擎：解析在 [EpubArchive]（Kotlin），排版在 WebView 里的 foliate-js。
 *
 * 分工的理由：目录/封面/朗读文本不需要等 WebView 启动，界面一打开就能用；排版必须交给真正的
 * CSS 引擎，才能保住出版方的字体、底色、图片比例与分页。两边的唯一契约是
 * [ReaderAnchor.Publication] 里的 JSON：Kotlin 写入 href + 章节内比例（+ CFI），JS 按同一份 JSON 定位。
 *
 * 与旧实现的产品取向差别：默认不注入覆盖样式。只有用户真的改了字号、行距、主题或字体，
 * 才生成一段只作用于排版节奏与配色的 CSS；不再把所有元素背景置透明、不再给图片补像素宽高，
 * 也不再无条件覆盖出版方字体。
 */
object FoliateEngine {
    private const val HOST = "eread.local"
    private const val ORIGIN = "https://$HOST"
    private const val HIGHLIGHT_ACTION = 0x0EAD + 1

    // manifest 解析结果按「路径+大小+修改时间」缓存，导入期的 inspect 和打开期的 open 共用一份。
    private val metadataCache = object : LinkedHashMap<String, ReaderMetadata>(4, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ReaderMetadata>) = size > 4
    }
    private val cacheLock = Any()

    private fun cachedMetadata(source: File, build: (EpubArchive) -> ReaderMetadata): ReaderMetadata {
        val key = "${source.absolutePath}:${source.length()}:${source.lastModified()}"
        synchronized(cacheLock) { metadataCache[key] }?.let { return it }
        return EpubArchive(source).use { archive ->
            val metadata = build(archive)
            synchronized(cacheLock) { metadataCache[key] = metadata }
            metadata
        }
    }

    suspend fun inspect(context: Context, source: File): ReaderMetadata =
        withContext(Dispatchers.IO) { cachedMetadata(source) { it.metadata(null) } }

    suspend fun cover(context: Context, source: File): Bitmap? =
        withContext(Dispatchers.IO) { EpubArchive(source).use { it.cover() } }

    suspend fun extractText(context: Context, source: File, entry: Int): String =
        withContext(Dispatchers.IO) { EpubArchive(source).use { it.text(entry) } }

    suspend fun open(
        application: Application,
        source: File,
        initial: ReaderAnchor.Publication? = null,
        style: ReaderStyle = ReaderStyle(),
        originalSha256: String? = initial?.originalSha256,
        fonts: List<ReaderFontResource> = emptyList(),
    ): ReaderSession {
        if (initial?.originalSha256 != null && originalSha256 != null && initial.originalSha256 != originalSha256) {
            throw ReaderEngineException(ReaderEngineException.Kind.UNRESOLVED_POSITION, "原文件身份已改变，原定位与批注已保留")
        }
        val metadata = withContext(Dispatchers.IO) { cachedMetadata(source) { it.metadata(originalSha256) } }
        val archive = withContext(Dispatchers.IO) { EpubArchive(source) }
        return withContext(Dispatchers.Main.immediate) {
            FoliateSession(application, source, archive, metadata, initial, style, originalSha256, fonts)
        }
    }

    /**
     * 阅读偏好 → 注入 CSS。
     *
     * 用根字号缩放而不是逐元素写死 px：出版方基于 em 的层级（标题比正文大多少）原样保留。
     * 颜色只在深色主题下覆盖——浅色主题让出版方自己的配色生效，这是「细节都在」的前提。
     */
    internal fun styleCss(style: ReaderStyle, fontIndex: Int?): String = buildString {
        append("html{font-size:${style.fontSize.coerceIn(12.0, 40.0)}px !important;}")
        append("body{line-height:${style.lineHeight.coerceIn(1.0, 3.0)} !important;")
        if (style.letterSpacing > 0.001) append("letter-spacing:${style.letterSpacing}em !important;")
        append("}")
        if (style.paragraphSpacing > 0.01) {
            append("p,blockquote,li{margin-block-start:${style.paragraphSpacing * 0.5}em !important;")
            append("margin-block-end:${style.paragraphSpacing * 0.5}em !important;}")
        }
        if (style.bold) append("body p,body li,body blockquote{font-weight:700 !important;}")
        if (style.dark) {
            append("html,body{background-color:${hex(style.backgroundColor)} !important;}")
            append("body,body :not(img):not(svg):not(image){color:${hex(style.textColor)} !important;}")
        }
        if (fontIndex != null) {
            append("@font-face{font-family:\"ERead\";src:url(\"$ORIGIN/font/$fontIndex\");font-display:swap;}")
            append("body,body p,body div,body li,body h1,body h2,body h3{font-family:\"ERead\" !important;}")
        }
        if (style.overridePublisherStyle) {
            // 只归一标题层级与缩进。**不要**再把所有元素背景置透明：出版方的色块、
            // 底纹、卡片都靠 background-color 实现，一条 !important 就能把它们全抹掉。
            append("h1,h2,h3,h4{font-size:1.25em !important;letter-spacing:0 !important;}")
            append("p{text-indent:2em !important;}")
        }
    }

    private fun hex(argb: Int): String = String.format("#%06X", 0xFFFFFF and argb)

    private val NO_STORE = mapOf("Cache-Control" to "no-store")
    private val CACHEABLE = mapOf("Cache-Control" to "max-age=86400, immutable")

    private class FoliateSession(
        private val application: Application,
        private val source: File,
        private val archive: EpubArchive,
        override val metadata: ReaderMetadata,
        initial: ReaderAnchor.Publication?,
        initialStyle: ReaderStyle,
        private val originalSha256: String?,
        private val fonts: List<ReaderFontResource>,
    ) : ReaderSession, Closeable {
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        private val position = MutableStateFlow<ReaderAnchor?>(null)
        override val location = position.asStateFlow()
        private val events = MutableSharedFlow<ReaderInteraction>(extraBufferCapacity = 16)
        override val interactions = events.asSharedFlow()

        private val openCc = OpenCc(application)

        init {
            // 词表现在编译约百毫秒且在 WebView 的取线程上发生；提前到会话建立时在 IO 预热当前字形。
            if (initialStyle.chineseConversion != ReaderChineseConversion.ORIGINAL) {
                CoroutineScope(Dispatchers.IO).launch {
                    runCatching { openCc.json(if (initialStyle.chineseConversion == ReaderChineseConversion.SIMPLIFIED) "TS" else "ST") }
                }
            }
        }

        // 性能埋点：logcat -s EreadPerf。只打时间差，不做判断，方便改前改后对比。
        private val startedAt = android.os.SystemClock.uptimeMillis()
        private var seekStartedAt = 0L
        private var seekLabel = ""
        private fun perf(label: String) =
            android.util.Log.i("EreadPerf", "${android.os.SystemClock.uptimeMillis() - startedAt}ms $label")
        private fun perfSince(label: String, from: Long) =
            android.util.Log.i("EreadPerf", "  +${android.os.SystemClock.uptimeMillis() - from}ms $label")
        private val ready = CompletableDeferred<Unit>()
        @Volatile private var pageLoaded = false
        @Volatile private var hostLoaded = false
        @Volatile private var sized = false
        @Volatile private var started = false
        @Volatile private var closed = false
        @Volatile private var style = initialStyle
        @Volatile private var lastSelection: ReaderSelection? = null
        private var pendingNavigation: ReaderAnchor.Publication? = initial
        private var decorations: List<ReaderDecoration> = emptyList()

        private val webView: ReaderWebView = ReaderWebView(application).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.allowFileAccess = false
            settings.allowContentAccess = false
            settings.setSupportZoom(false)
            settings.builtInZoomControls = false
            settings.displayZoomControls = false
            settings.textZoom = 100
            setBackgroundColor(initialStyle.backgroundColor)
            onHighlight = { emitSelection() }
            onSized = { sized = true; start() }
            addJavascriptInterface(Bridge(), "EreadBridge")
            webViewClient = Client()
            perf("webview created")
        }

        private inner class Bridge {
            @JavascriptInterface
            fun post(type: String, payload: String) {
                if (closed) return
                val json = runCatching { JSONObject(payload) }.getOrNull() ?: JSONObject()
                when (type) {
                    // 页面已经在加载 host.html；这里只触发打开书，不能再 loadUrl，否则会自循环重载。
                    // 不能走 evaluate()：它会等 ready，而 ready 要等这行 open 的结果，会自己卡死 4 秒。
                    "hostReady" -> { perf("hostReady"); hostLoaded = true; start() }
                    "ready" -> {
                        ready.complete(Unit)
                        perf("bookOpened")
                        scope.launch {
                            flushPendingScripts()
                            pushStyle()
                            pendingNavigation?.let { target -> pendingNavigation = null; navigate(target) }
                        }
                    }
                    "relocate" -> publish(json)
                    "tap" -> events.tryEmit(ReaderInteraction.Tap(
                        json.optDouble("x", 0.5).toFloat().coerceIn(0f, 1f),
                        json.optDouble("y", 0.5).toFloat().coerceIn(0f, 1f)))
                    "image" -> events.tryEmit(ReaderInteraction.Image(json.optString("src"), json.optString("alt")))
                    "selection" -> {
                        val text = json.optString("text")
                        if (text.isNotBlank()) lastSelection = ReaderSelection(text, selectionAnchor(json, text))
                    }
                    "error" -> events.tryEmit(ReaderInteraction.Error(json.optString("message").ifBlank { "排版失败" }))
                }
            }
        }

        private inner class Client : WebViewClient() {
            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
                val url = request.url
                if (!url.host.equals(HOST, ignoreCase = true)) return null
                val path = url.path.orEmpty()
                return when {
                    path == "/host.html" -> asset("foliate/host.html", "text/html")
                    path.startsWith("/foliate/") -> asset("foliate/" + path.removePrefix("/foliate/"), mime(path))
                    path == "/book.epub" -> stream("application/epub+zip", FileInputStream(source))
                    path.startsWith("/opencc/") -> dictionary(path.removePrefix("/opencc/"))
                    path.startsWith("/font/") -> font(path.removePrefix("/font/").toIntOrNull() ?: 0)
                    else -> WebResourceResponse("text/plain", "utf-8", 404, "Not Found", NO_STORE,
                        ByteArrayInputStream(ByteArray(0)))
                }
            }
        }

        private fun asset(name: String, mime: String): WebResourceResponse? = runCatching {
            // 一定要带 charset：省略时 WebView 会按平台默认解码，中文注释足以破坏整段 CSS。
            val encoding = if (mime.startsWith("text/") || mime.contains("json")) "utf-8" else null
            WebResourceResponse(mime, encoding, 200, "OK", NO_STORE,
                ByteArrayInputStream(application.assets.open(name).use { it.readBytes() }))
        }.getOrNull()

        private fun stream(mime: String, input: InputStream) =
            WebResourceResponse(mime, null, 200, "OK", NO_STORE, input)

        private fun dictionary(prefix: String): WebResourceResponse {
            val body = openCc.json(prefix).toByteArray(Charsets.UTF_8)
            return WebResourceResponse("application/json", "utf-8", 200, "OK", CACHEABLE, ByteArrayInputStream(body))
        }

        private fun font(index: Int): WebResourceResponse? {
            val resource = fonts.getOrNull(index) ?: return null
            return runCatching {
                val input = when (val origin = resource.source) {
                    is ReaderFontSource.Bundled -> application.resources.openRawResource(origin.resourceId)
                    is ReaderFontSource.LocalFile -> FileInputStream(File(origin.path))
                }
                // 字体不走 no-store：每个章节都是新 iframe，no-store 意味着每次翻章都重拉整份 TTF。
                WebResourceResponse("font/ttf", null, 200, "OK", CACHEABLE, input)
            }.getOrNull()
        }

        private fun mime(path: String): String = when (path.substringAfterLast('.', "")) {
            "js" -> "text/javascript"
            "css" -> "text/css"
            "html" -> "text/html"
            "json" -> "application/json"
            "svg" -> "image/svg+xml"
            "png" -> "image/png"
            "jpg", "jpeg" -> "image/jpeg"
            else -> "application/octet-stream"
        }

        /**
         * 三步都必须等 WebView 量出非零尺寸：
         * 1. 加载宿主页面（早于布局会让 100vh / 100% 全部算成 0，且不会自己恢复）；
         * 2. 宿主脚本就绪；
         * 3. 打开书（foliate 按视口分栏，0 高度会分出一片空白）。
         * 这三条在桌面 Chromium 里都复现不到，是 Android WebView 专有的时序。
         */
        private fun start() {
            if (closed || !sized) return
            if (!pageLoaded) {
                pageLoaded = true
                perf("sized")
                webView.post { webView.loadUrl("$ORIGIN/host.html") }
                return
            }
            if (started || !hostLoaded) return
            started = true
            webView.post { webView.evaluateJavascript("window.eread.open('/book.epub')", null) }
        }

        private fun publish(json: JSONObject) {
            if (seekStartedAt > 0) {
                perfSince("$seekLabel->relocate", seekStartedAt)
                seekStartedAt = 0L
            }
            val locator = JSONObject()
                .put("href", json.optString("href"))
                .put("type", "application/xhtml+xml")
                .put("index", json.optInt("index", 0))
                .put("cfi", json.optString("cfi"))
                .put("locations", JSONObject()
                    .put("progression", json.optDouble("fraction", 0.0))
                    .put("totalProgression", json.optDouble("fraction", 0.0)))
            position.value = ReaderAnchor.Publication(locator.toString(), originalSha256)
        }

        private fun selectionAnchor(json: JSONObject, text: String): ReaderAnchor.Publication {
            val index = json.optInt("index", 0)
            val href = archive.spine.getOrNull(index)?.href.orEmpty()
            val progression = (position.value as? ReaderAnchor.Publication)
                ?.let { runCatching { JSONObject(it.locator).optJSONObject("locations")?.optDouble("progression", 0.0) }.getOrNull() }
                ?: 0.0
            val locator = JSONObject()
                .put("href", href)
                .put("type", "application/xhtml+xml")
                .put("index", index)
                .put("cfi", json.optString("cfi"))
                .put("locations", JSONObject().put("progression", progression))
                .put("text", JSONObject()
                    .put("highlight", text)
                    .put("before", json.optString("before"))
                    .put("after", json.optString("after")))
            return ReaderAnchor.Publication(locator.toString(), originalSha256)
        }

        @Composable
        override fun Content(modifier: Modifier) {
            AndroidView(factory = { webView }, modifier = modifier)
        }

        override suspend fun navigate(anchor: ReaderAnchor) {
            check(!closed)
            val publication = anchor as? ReaderAnchor.Publication
                ?: throw ReaderEngineException(ReaderEngineException.Kind.UNRESOLVED_POSITION, "此位置不能用于 EPUB")
            if (publication.originalSha256 != null && originalSha256 != null &&
                publication.originalSha256 != originalSha256) {
                throw ReaderEngineException(ReaderEngineException.Kind.UNRESOLVED_POSITION, "此位置属于不同原文件，旧记录已保留")
            }
            if (!ready.isCompleted) { pendingNavigation = publication; return }
            seekStartedAt = android.os.SystemClock.uptimeMillis(); seekLabel = "navigate"
            val locator = runCatching { JSONObject(publication.locator) }.getOrNull() ?: return
            val target = JSONObject()
                .put("href", locator.optString("href"))
                .put("index", locator.optInt("index", -1))
                .put("cfi", locator.optString("cfi"))
                .put("fraction", locator.optJSONObject("locations")?.optDouble("progression", 0.0) ?: 0.0)
            evaluate("window.eread.goTo(${JSONObject.quote(target.toString())})")
        }

        /**
         * 进度条拖动时的章节预览。按各章字节量折算，与 host.js 里 goTo 的折算同一套算法，
         * 所以预览的章节和实际落点一致（边界处误差不大于一章）。
         */
        override fun progressEntry(progression: Double): Int? {
            if (archive.spine.isEmpty()) return null
            val total = archive.sizes.sumOf { it }
            if (total <= 0L) return null
            var accumulated = 0L
            val target = (progression.coerceIn(0.0, 0.999) * total).toLong()
            for (index in archive.spine.indices) {
                accumulated += archive.sizes[index]
                if (accumulated > target) return index
            }
            return archive.spine.size - 1
        }

        override suspend fun seek(progression: Double) {
            seekStartedAt = android.os.SystemClock.uptimeMillis(); seekLabel = "seek"
            require(progression.isFinite())
            evaluate("window.eread.goToFraction(${progression.coerceIn(0.0, 0.999)})")
        }

        override suspend fun next() { evaluate("window.eread.next()") }
        override suspend fun previous() { evaluate("window.eread.prev()") }

        override fun applyStyle(style: ReaderStyle) {
            if (this.style == style) return
            this.style = style
            pushStyle()
        }

        private fun pushStyle() {
            // 字体按名字在资源列表里的真实下标取，不能假定用户选的那支就是第 0 个。
            val fontIndex = style.fontFamily?.let { name -> fonts.indexOfFirst { it.name == name } }?.takeIf { it >= 0 }
            val css = styleCss(style, fontIndex)
            val payload = JSONObject()
                .put("css", css)
                .put("scroll", style.scroll)
                .put("conversion", style.chineseConversion.name)
            scope.launch { evaluate("window.eread.setStyle(${JSONObject.quote(payload.toString())})") }
            webView.post { webView.setBackgroundColor(style.backgroundColor) }
        }

        override suspend fun selection(): ReaderSelection? = lastSelection

        private fun emitSelection() {
            lastSelection?.let { events.tryEmit(ReaderInteraction.Selection(it)) }
        }

        override fun decorate(decorations: List<ReaderDecoration>) {
            this.decorations = decorations
            val array = JSONArray()
            decorations.forEach { decoration ->
                val anchor = decoration.anchor as? ReaderAnchor.Publication ?: return@forEach
                val text = runCatching { JSONObject(anchor.locator).optJSONObject("text") }.getOrNull() ?: return@forEach
                array.put(JSONObject()
                    .put("id", decoration.id)
                    .put("color", decoration.color)
                    .put("underline", decoration.underline)
                    .put("highlight", text.optString("highlight"))
                    .put("before", text.optString("before"))
                    .put("after", text.optString("after")))
            }
            scope.launch { evaluate("window.eread.decorate(${JSONObject.quote(array.toString())})") }
        }

        override suspend fun search(query: String, limit: Int): List<ReaderSearchMatch> = withContext(Dispatchers.IO) {
            if (query.isBlank()) return@withContext emptyList()
            val maximum = limit.coerceIn(1, 2000)
            buildList {
                for (index in archive.spine.indices) {
                    if (size >= maximum) break
                    currentCoroutineContext().ensureActive()
                    val text = archive.text(index).replace(Regex("[\\s\\u00a0]+"), " ")
                    if (text.isEmpty()) continue
                    var offset = text.indexOf(query, ignoreCase = true)
                    while (offset >= 0 && size < maximum) {
                        val before = maxOf(0, offset - 35)
                        val after = minOf(text.length, offset + query.length + 70)
                        archive.anchorAt(index, offset.toDouble() / text.length, originalSha256)?.let {
                            add(ReaderSearchMatch(text.substring(before, after), it))
                        }
                        offset = text.indexOf(query, offset + query.length.coerceAtLeast(1), ignoreCase = true)
                    }
                }
            }
        }

        override suspend fun text(entry: Int): String = withContext(Dispatchers.IO) { archive.text(entry) }

        /**
         * ready 之前的脚本一律排队，ready 后按序补发；不再用超时兜底——
         * 超时兜底会把脚本发到宿主脚本加载之前，静默丢失。
         */
        private val pendingScripts = mutableListOf<String>()

        private suspend fun evaluate(script: String) {
            if (closed) return
            withContext(Dispatchers.Main.immediate) {
                if (ready.isCompleted) webView.evaluateJavascript(script, null)
                else pendingScripts.add(script)
            }
        }

        private fun flushPendingScripts() {
            if (closed || pendingScripts.isEmpty()) return
            val scripts = pendingScripts.toList()
            pendingScripts.clear()
            for (script in scripts) webView.evaluateJavascript(script, null)
        }

        override fun close() {
            if (closed) return
            closed = true
            scope.cancel()
            perf("webview destroy")
            webView.post {
                // 先卸页面再销毁：blob 里的章节文本和 zip.js 的整个 zip 缓存能立刻回收。
                webView.loadUrl("about:blank")
                webView.removeJavascriptInterface("EreadBridge")
                webView.destroy()
            }
            archive.close()
        }
    }
}
