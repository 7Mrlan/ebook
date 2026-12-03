@file:Suppress("SetJavaScriptEnabled")

package com.eyue.reader.engine

import android.app.Application
import android.content.Context
import android.content.ComponentCallbacks2
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.RectF
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import android.view.ViewGroup
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.Closeable
import java.io.File
import java.io.FileInputStream
import java.io.InputStream
import java.util.UUID
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import java.nio.file.Files
import java.nio.file.attribute.BasicFileAttributes
import kotlin.coroutines.resume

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
    private data class ReuseIdentity(val path: String, val size: Long, val modified: String,
        val fileKey: String?, val originalSha256: String, val fonts: List<ReaderFontResource>,
        val localFontStamps: List<String>, val configuration: Configuration)
    // Main-thread ownership: at most one detached rendition. Active renditions belong exclusively
    // to their UI leases. This never shares an already-closed archive or keeps whole-book DOM.
    private var recent: FoliateSession? = null
    private var callbacksRegistered = false
    private var reuseEpoch = 0L
    private var retentionEpoch = 0L

    fun discardRecent() {
        val discard = { reuseEpoch++; invalidateRecent() }
        if (android.os.Looper.myLooper() == android.os.Looper.getMainLooper()) discard()
        else android.os.Handler(android.os.Looper.getMainLooper()).post { discard() }
    }

    private fun clearRecent() { val previous = recent; recent = null; previous?.close() }
    private fun invalidateRecent() { retentionEpoch++; clearRecent() }
    private fun registerCallbacks(application: Application) {
        if (callbacksRegistered) return
        callbacksRegistered = true
        application.registerComponentCallbacks(object : ComponentCallbacks2 {
            override fun onConfigurationChanged(newConfig: Configuration) = invalidateRecent()
            override fun onLowMemory() = invalidateRecent()
            override fun onTrimMemory(level: Int) {
                // UI_HIDDEN alone is not memory pressure: returning from the launcher should
                // still reuse the last book. Real pressure releases the inactive rendition.
                if (level == ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW ||
                    level == ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL || level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND) invalidateRecent()
            }
        })
    }
    private fun reuseIdentity(application: Application, source: File, originalSha256: String?,
        fonts: List<ReaderFontResource>): ReuseIdentity? {
        if (originalSha256.isNullOrBlank()) return null
        val file = source.canonicalFile
        if (!file.toPath().startsWith(File(application.filesDir, "books").canonicalFile.toPath())) return null
        // Private imported fonts have immutable UUID paths. Include file stamps as well so a
        // restore/replacement invalidates the live rendition without hashing every TTF on reopen.
        val fontRoot = File(application.filesDir, "fonts").canonicalFile.toPath()
        val localFontStamps = fonts.mapNotNull { (it.source as? ReaderFontSource.LocalFile)?.path }.map { path ->
            val font = File(path).canonicalFile
            if (!font.toPath().startsWith(fontRoot)) return null
            val stamp = Files.readAttributes(font.toPath(), BasicFileAttributes::class.java)
            if (!stamp.isRegularFile) return null
            "${font.path}:${stamp.size()}:${stamp.lastModifiedTime()}:${stamp.fileKey()}"
        }
        val stamp = Files.readAttributes(file.toPath(), BasicFileAttributes::class.java)
        if (!stamp.isRegularFile) return null
        return ReuseIdentity(file.path, stamp.size(), stamp.lastModifiedTime().toString(), stamp.fileKey()?.toString(),
            originalSha256, fonts.toList(), localFontStamps, Configuration(application.resources.configuration))
    }
    private fun lease(session: FoliateSession, acquisition: Long, retentionGeneration: Long = retentionEpoch): ReaderSession = ReaderSessionLease(session) {
        val release = {
            if (acquisition != reuseEpoch || retentionGeneration != retentionEpoch) session.close()
            else {
                clearRecent()
                if (session.beginRetention()) recent = session else session.close()
            }
        }
        if (android.os.Looper.myLooper() == android.os.Looper.getMainLooper()) release()
        else android.os.Handler(android.os.Looper.getMainLooper()).post { release() }
    }

    suspend fun inspect(context: Context, source: File): ReaderMetadata =
        withContext(Dispatchers.IO) { EpubArchive(source).use { it.metadata(null) } }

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
        val requestedAt = android.os.SystemClock.uptimeMillis()
        if (initial?.originalSha256 != null && originalSha256 != null && initial.originalSha256 != originalSha256) {
            throw ReaderEngineException(ReaderEngineException.Kind.UNRESOLVED_POSITION, "原文件身份已改变，原定位与批注已保留")
        }
        var ownedArchive: EpubArchive? = null
        var ownedSession: ReaderSession? = null
        try {
            val acquisition = withContext(Dispatchers.Main.immediate) {
                registerCallbacks(application)
                ++reuseEpoch
            }
            val identity = withContext(Dispatchers.IO) { runCatching { reuseIdentity(application, source, originalSha256, fonts) }.getOrNull() }
            val retained = withContext(Dispatchers.Main.immediate) {
                if (acquisition != reuseEpoch) throw CancellationException("开书请求已过期")
                val candidate = recent
                recent = null
                val retentionGeneration = retentionEpoch
                if (candidate != null && candidate.canReuse(identity, initial, style)) {
                    // Own the detached rendition across the asynchronous JS acknowledgement.
                    // Cancellation must not discard it before a new UI lease exists.
                    ownedSession = candidate
                    val resumed = candidate.resumeRetained()
                    if (acquisition != reuseEpoch) throw CancellationException("开书请求已过期")
                    if (resumed && retentionGeneration == retentionEpoch) lease(candidate, acquisition, retentionGeneration).also {
                        ownedSession = it
                        android.util.Log.i("EreadPerf", "recent->acquired ${android.os.SystemClock.uptimeMillis() - requestedAt}ms")
                    }
                    else { candidate.close(); ownedSession = null; null }
                } else { candidate?.close(); null }
            }
            if (retained != null) return retained
            // Register ownership inside the dispatched block: cancellation can discard its return
            // value before the caller resumes, but must never discard an unclosed ZIP or WebView.
            val prepared = withContext(Dispatchers.IO) {
                val archive = EpubArchive(source).also { ownedArchive = it }
                Triple(archive, archive.metadata(originalSha256), fonts.map { font ->
                    when (val origin = font.source) {
                        is ReaderFontSource.Bundled -> "bundled-${origin.revision}"
                        // Unselected files are not part of the open critical path. A session-scoped
                        // URL cannot reuse bytes from another import/session; B3 resolves only the
                        // selected font's content identity when preparing that style operation.
                        is ReaderFontSource.LocalFile -> "local-" + UUID.randomUUID().toString()
                    }
                })
            }
            return withContext(Dispatchers.Main.immediate) {
                if (acquisition != reuseEpoch) throw CancellationException("开书请求已过期")
                lease(FoliateSession(application, source, prepared.first, prepared.second, initial, style, originalSha256, fonts, prepared.third, identity, requestedAt), acquisition)
                    .also { ownedSession = it }
            }
        } catch (error: Throwable) {
            runCatching { ownedSession?.close() ?: ownedArchive?.close() }
            throw error
        }
    }

    /**
     * 阅读偏好 → 注入 CSS。
     *
     * 用根字号缩放而不是逐元素写死 px：出版方基于 em 的层级（标题比正文大多少）原样保留。
     * 颜色由阅读色对独立决定，与原书排版开关无关；插图画布及局部色块保留自己的色对。
     */
    internal fun styleCss(style: ReaderStyle, fontIndex: Int?, fontKey: String? = null): String = buildString {
        fun marginPx(value: Double): String = "${if (value.isFinite()) value.coerceIn(0.0, 64.0) else 0.0}px"
        // The UI's spacing is an absolute reading-pixel distance. A root px variable gives
        // nested bold/large spans the same gap instead of multiplying it by each local em size.
        val tracking = (style.letterSpacing * style.fontSize).takeIf { it.isFinite() } ?: 0.0
        append("html{--eread-prose-tracking:${tracking}px !important;--eread-tracking-loose:${if (tracking != 0.0) 1 else 0};}")
        append("html{--eread-margin-left:${marginPx(style.leftMargin ?: style.horizontalMargin)} !important;")
        append("--eread-margin-right:${marginPx(style.rightMargin ?: style.horizontalMargin)} !important;")
        append("--eread-margin-top:${marginPx(style.topMargin)} !important;--eread-margin-bottom:${marginPx(style.bottomMargin)} !important;}")
        append("html{font-size:${style.fontSize.coerceIn(12.0, 40.0)}px !important;}")
        val leading = if (style.lineHeight.isFinite()) style.lineHeight.coerceIn(1.0, 3.0) else 1.65
        append("html{--eread-prose-leading:${leading} !important;}")
        append("body{line-height:${leading} !important;")
        append("}")
        val paragraphGap = if (style.paragraphSpacing.isFinite()) style.paragraphSpacing.coerceIn(0.0, 2.0) * 0.5 else 0.0
        append("html{--eread-prose-paragraph-gap:${paragraphGap}em !important;}")
        append("p,blockquote,li{margin-block-start:${paragraphGap}em !important;")
        append("margin-block-end:${paragraphGap}em !important;}")
        if (style.bold) append("body p,body li,body blockquote{font-weight:700 !important;}")
        // Ordinary text follows the paper palette. Illustrated canvases are captured before
        // injection and painted once by their surface, independently of the reading column.
        val paperRoot = "html:not([data-eread-publisher-background])"
        append("$paperRoot,$paperRoot body{background-color:${hex(style.backgroundColor)} !important;}")
        if (style.dark || style.overridePublisherColors) {
            append("$paperRoot{--eread-reader-ink:${hex(style.textColor)};}")
            append("$paperRoot body{color:var(--eread-reader-ink) !important;}")
        }
        if (fontIndex != null) {
            // The host owns one decoded FontFace and registers it in each live document before
            // layout. Keep its identity in CSS so a family change invalidates renderer geometry.
            append("/* reader-font:${fontKey ?: fontIndex} */")
            append("body,body p,body div,body li,body h1,body h2,body h3{font-family:\"ERead\" !important;}")
        }
        if (style.overridePublisherStyle) {
            // 只归一标题层级与缩进。**不要**再把所有元素背景置透明：出版方的色块、
            // 底纹、卡片都靠 background-color 实现，一条 !important 就能把它们全抹掉。
            append("h1,h2,h3,h4{font-size:1.25em !important;letter-spacing:0 !important;}")
            // A chapter badge can be a paragraph with its own zero-indent geometry. Treat the
            // reading indent as a default so explicit publisher classes/inline rules still fit.
            append("p{text-indent:2em;}")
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
        private val fontKeys: List<String>,
        private val reuseIdentity: ReuseIdentity?,
        private val requestedAt: Long,
    ) : ReaderSession, Closeable {
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        private val position = MutableStateFlow<ReaderAnchor?>(null)
        override val location = position.asStateFlow()
        private val renderState = MutableStateFlow(ReaderRenderState(ReaderRenderState.Phase.OPENING))
        override val rendering = renderState.asStateFlow()
        private val events = MutableSharedFlow<ReaderInteraction>(extraBufferCapacity = 16)
        override val interactions = events.asSharedFlow()

        private val openCc = OpenCc(application)
        private val resourceBase = "/session/" + UUID.randomUUID().toString()

        init {
            // Read the build-time dictionary on IO while Chromium starts. Its immutable process
            // cache is shared with the HTTP route, so the first request does not repeat the read.
            if (initialStyle.chineseConversion != ReaderChineseConversion.ORIGINAL) {
                scope.launch(Dispatchers.IO) {
                    runCatching { openCc.json(if (initialStyle.chineseConversion == ReaderChineseConversion.SIMPLIFIED) "TS" else "ST") }
                }
            }
        }

        // 性能埋点：logcat -s EreadPerf。只打时间差，不做判断，方便改前改后对比。
        private val startedAt = requestedAt
        private var requestSequence = 0L
        private var latestRequest = 0L
        private data class Pending(val completion: CompletableDeferred<Unit>, val style: ReaderStyle,
            val kind: String, val startedAt: Long, val target: JSONObject?)
        private val requests = mutableMapOf<Long, Pending>()
        private val localFontKeys = ConcurrentHashMap<Int, String>()
        @Volatile private var fontRoutes = fontKeys.withIndex().associate { it.value to fonts[it.index] }
        private var desiredNavigation: JSONObject? = null
        private val initialAnchor = initial
        private fun perf(label: String) =
            android.util.Log.i("EreadPerf", "${android.os.SystemClock.uptimeMillis() - startedAt}ms $label")
        private fun perfSince(label: String, from: Long) =
            android.util.Log.i("EreadPerf", "  +${android.os.SystemClock.uptimeMillis() - from}ms $label")
        private var ready = CompletableDeferred<Unit>()
        @Volatile private var pageLoaded = false
        @Volatile private var hostLoaded = false
        @Volatile private var sized = false
        @Volatile private var started = false
        @Volatile private var closed = false
        @Volatile private var active = true
        @Volatile private var eventEpoch = 0L
        private var retainedReady = false
        private var resumeAnchor: ReaderAnchor.Publication? = null
        @Volatile private var style = initialStyle
        @Volatile private var lastSelection: ReaderSelection? = null
        /** Latest live selection rectangle; the debounced anchor pass attaches it to the selection. */
        @Volatile private var lastSelectionRect: RectF? = null
        /**
         * In-memory replacements for package resources, keyed by href. Edited chapters are served
         * from here so a preview edit takes effect on the next resource load instead of rewriting
         * the whole EPUB; nothing is written to disk until the user saves for real.
         */
        private var transientTextPreview = false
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
            onSized = { sized = true; start(); if (resumeAnchor != null) resumeAfterAttachment() }
            onAttached = { resumeAfterAttachment() }
            addJavascriptInterface(Bridge(), "EreadBridge")
            webViewClient = Client()
            perf("webview created")
        }

        private inner class Bridge {
            @JavascriptInterface
            fun post(type: String, payload: String) {
                val epoch = eventEpoch
                if (closed || !active) return
                val json = runCatching { JSONObject(payload) }.getOrNull() ?: JSONObject()
                scope.launch {
                    if (closed || !active || epoch != eventEpoch) return@launch
                    when (type) {
                        "hostReady" -> { perf("hostReady"); hostLoaded = true; start() }
                        "complete" -> completeRequest(json)
                        "relocate" -> if (renderState.value.phase == ReaderRenderState.Phase.READY &&
                            json.optLong("requestId") == latestRequest) publish(json)
                        "gesture" -> events.tryEmit(ReaderInteraction.Gesture(if (json.has("forward")) json.optBoolean("forward") else null))
                        "turnTiming" -> android.util.Log.i("EreadPerf", "turn $json")
                        "openTiming" -> android.util.Log.i("EreadPerf", "open $json")
                    "tap" -> events.tryEmit(ReaderInteraction.Tap(
                        json.optDouble("x", 0.5).toFloat().coerceIn(0f, 1f),
                        json.optDouble("y", 0.5).toFloat().coerceIn(0f, 1f)))
                    "image" -> events.tryEmit(ReaderInteraction.Image(json.optString("src"), json.optString("alt")))
                    // The live payload carries only what the bubble needs to appear; the anchor is
                    // still being resolved by the debounced detail pass.
                    "selectionLive" -> {
                        val text = json.optString("text")
                        // JS reports WebView-local CSS pixels; ReaderAnnotationPopup anchors in window
                        // pixels, so scale by density AND shift by the WebView's window offset.
                        val rect = json.optJSONObject("rect")?.let {
                            val density = webView.resources.displayMetrics.density
                            val origin = IntArray(2).also(webView::getLocationInWindow)
                            RectF((origin[0] + it.optDouble("left", 0.0) * density).toFloat(),
                                (origin[1] + it.optDouble("top", 0.0) * density).toFloat(),
                                (origin[0] + it.optDouble("right", 0.0) * density).toFloat(),
                                (origin[1] + it.optDouble("bottom", 0.0) * density).toFloat())
                        }
                        lastSelectionRect = rect
                        // Deliberately NOT clearing lastSelection on collapse: tapping a toolbar
                        // item clears the DOM selection *before* onActionItemClicked runs, so
                        // clearing here would leave emitSelection with nothing to report.
                        events.tryEmit(ReaderInteraction.SelectionPreview(text.ifBlank { null }, rect))
                    }
                    "selection" -> {
                        val text = json.optString("text")
                        if (text.isNotBlank()) {
                            val resolved = ReaderSelection(text, selectionAnchor(json, text), lastSelectionRect)
                            lastSelection = resolved
                            // The reader's own sheet is already on screen; this only upgrades it with
                            // a usable anchor. ActionMode is declined, so no Selection event will come.
                            events.tryEmit(ReaderInteraction.SelectionResolved(resolved))
                        }
                    }
                    "error" -> failCurrent(json.optString("message").ifBlank { "排版失败" })
                    }
                }
            }
        }

        private inner class Client : WebViewClient() {
            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
                val url = request.url
                if (closed || !url.host.equals(HOST, ignoreCase = true) || url.scheme != "https") return missing()
                val path = url.path.orEmpty()
                // Everything handed to Chromium is detached bytes or an APK font stream. A closed
                // ZIP, corrupt entry or cancelled dictionary never throws across its JNI boundary.
                return runCatching { when {
                    path == "/host.html" -> asset("foliate/host.html", "text/html")
                    path.startsWith("/foliate/") && !path.contains("..") -> asset("foliate/" + path.removePrefix("/foliate/"), mime(path))
                    path == "$resourceBase/archive.json" -> bytes("application/json", JSONObject(archive.entrySizes).toString().toByteArray())
                    path == "$resourceBase/entry" -> {
                        val name = url.getQueryParameter("name") ?: return missing()
                        if (!archive.entrySizes.containsKey(name)) return missing()
                        archive.read(name)?.let { bytes("application/octet-stream", it) }
                            ?: missing()
                    }
                    path.startsWith("/opencc/") -> dictionary(path.removePrefix("/opencc/"))
                    path.startsWith("/font/") -> font(path.removePrefix("/font/")) ?: missing()
                    else -> missing()
                } }.getOrElse { missing() }
            }
        }

        private fun missing() = WebResourceResponse("text/plain", "utf-8", 404, "Not Found", NO_STORE, ByteArrayInputStream(ByteArray(0)))
        private fun bytes(type: String, body: ByteArray) = WebResourceResponse(type,
            if (type.contains("json")) "utf-8" else null, 200, "OK", NO_STORE, ByteArrayInputStream(body))

        private fun asset(name: String, mime: String): WebResourceResponse? = runCatching {
            // 一定要带 charset：省略时 WebView 会按平台默认解码，中文注释足以破坏整段 CSS。
            val encoding = if (mime.startsWith("text/") || mime.contains("json")) "utf-8" else null
            WebResourceResponse(mime, encoding, 200, "OK", NO_STORE,
                ByteArrayInputStream(application.assets.open(name).use { it.readBytes() }))
        }.getOrNull()

        private fun stream(mime: String, input: InputStream) =
            WebResourceResponse(mime, null, 200, "OK", NO_STORE, input)

        private fun dictionary(prefix: String): WebResourceResponse {
            require(prefix == "TS" || prefix == "ST")
            val body = openCc.json(prefix).toByteArray(Charsets.UTF_8)
            return WebResourceResponse("application/json", "utf-8", 200, "OK", CACHEABLE, ByteArrayInputStream(body))
        }

        private fun font(key: String): WebResourceResponse? {
            val resource = fontRoutes[key] ?: return null
            return runCatching {
                val input = when (val origin = resource.source) {
                    is ReaderFontSource.Bundled -> application.resources.openRawResource(origin.resourceId)
                    is ReaderFontSource.LocalFile -> FileInputStream(File(origin.path))
                }
                // 字体不走 no-store：每个章节都是新 iframe，no-store 意味着每次翻章都重拉整份 TTF。
                WebResourceResponse("font/ttf", null, 200, "OK", CACHEABLE, ChromiumStream(input))
            }.getOrNull()
        }

        private class ChromiumStream(private val input: InputStream) : InputStream() {
            // Chromium reads after shouldInterceptRequest has returned. Failures must remain EOF
            // here too; catching only response construction would leave the JNI boundary exposed.
            override fun read(): Int = runCatching { input.read() }.getOrDefault(-1)
            override fun read(buffer: ByteArray, offset: Int, length: Int): Int =
                runCatching { input.read(buffer, offset, length) }.getOrDefault(-1)
            override fun available(): Int = runCatching { input.available() }.getOrDefault(0)
            override fun skip(count: Long): Long = runCatching { input.skip(count) }.getOrDefault(0L)
            override fun close() { runCatching { input.close() } }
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
            if (closed || !sized || renderState.value.phase == ReaderRenderState.Phase.FAILED) return
            if (!pageLoaded) {
                pageLoaded = true
                perf("sized")
                webView.post { webView.loadUrl("$ORIGIN/host.html") }
                val initialGate = ready
                scope.launch {
                    delay(30_000)
                    if (ready === initialGate && !initialGate.isCompleted && !closed) failCurrent("阅读引擎初始化超时，请重试")
                }
                return
            }
            if (started || !hostLoaded) return
            started = true
            launchOperation { submit("open", initialAnchor?.let(::navigationTarget)) }
        }

        private fun publish(json: JSONObject): Boolean {
            if (closed) return false
            position.value = locationAnchor(json) ?: return false
            return true
        }

        private fun locationAnchor(json: JSONObject): ReaderAnchor.Publication? {
            val index = json.optInt("index", -1)
            if (index !in archive.spine.indices || json.optString("href") != archive.spine[index].href) return null
            val locator = JSONObject()
                .put("href", json.optString("href"))
                .put("type", "application/xhtml+xml")
                .put("index", index)
                .put("legacyHref", archive.spine[index].legacyHref)
                .put("epubPathVersion", 2).put("epubPositionVersion", 2).put("readingOrderSize", archive.spine.size)
                .put("cfi", json.optString("cfi"))
                .put("locations", JSONObject()
                    .put("progression", json.optDouble("sectionFraction", 0.0).coerceIn(0.0, 1.0))
                    .put("totalProgression", json.optDouble("fraction", 0.0).coerceIn(0.0, 1.0)))
            json.optJSONObject("editViewport")?.let { locator.put("editViewport", it) }
            return ReaderAnchor.Publication(locator.toString(), originalSha256)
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
                .put("legacyHref", archive.spine.getOrNull(index)?.legacyHref)
                .put("epubPathVersion", 2).put("epubPositionVersion", 2).put("readingOrderSize", archive.spine.size)
                .put("cfi", json.optString("cfi"))
                .put("locations", JSONObject().put("progression", progression))
                .put("text", JSONObject()
                    .put("highlight", text)
                    .put("sourceHighlight", json.optString("sourceText", text))
                    .put("before", json.optString("before"))
                    .put("after", json.optString("after")))
            return ReaderAnchor.Publication(locator.toString(), originalSha256)
        }

        @Composable
        override fun Content(modifier: Modifier) {
            AndroidView(factory = {
                (webView.parent as? ViewGroup)?.removeView(webView)
                webView
            }, modifier = modifier)
        }

        private fun resumeAfterAttachment() {
            webView.post {
                if (closed || !webView.isAttachedToWindow || webView.width <= 0 || webView.height <= 0) return@post
                val anchor = resumeAnchor ?: return@post
                resumeAnchor = null
                webView.onResume()
                launchOperation { submit("resume", navigationTarget(anchor)) }
            }
        }

        fun canReuse(identity: ReuseIdentity?, initial: ReaderAnchor.Publication?, style: ReaderStyle): Boolean =
            !closed && !active && retainedReady && identity != null && identity == reuseIdentity &&
                this.style == style && initial != null && position.value == initial &&
                renderState.value.phase == ReaderRenderState.Phase.READY && requests.isEmpty()

        fun beginRetention(): Boolean {
            if (transientTextPreview) return false
            if (closed || reuseIdentity == null || requests.isNotEmpty() || position.value == null ||
                renderState.value.phase != ReaderRenderState.Phase.READY) return false
            val locator = JSONObject((position.value as ReaderAnchor.Publication).locator)
            val expected = JSONObject().put("cfi", locator.optString("cfi")).put("index", locator.optInt("index", -1))
            if (expected.optString("cfi").isBlank()) return false
            lastSelection = null
            active = false; retainedReady = false
            val epoch = ++eventEpoch
            webView.evaluateJavascript("window.eread?.park($expected) === true") { result ->
                if (closed || epoch != eventEpoch || active) return@evaluateJavascript
                if (result == "true" && recent === this) {
                    retainedReady = true
                    webView.onPause()
                    perf("recent parked")
                } else {
                    if (recent === this) recent = null
                    close()
                }
            }
            (webView.parent as? ViewGroup)?.removeView(webView)
            return true
        }

        suspend fun resumeRetained(): Boolean {
            val epoch = eventEpoch
            val locator = JSONObject((position.value as ReaderAnchor.Publication).locator)
            val expected = JSONObject().put("cfi", locator.optString("cfi")).put("index", locator.optInt("index", -1))
            webView.onResume()
            val resumed = withTimeoutOrNull(300) {
                suspendCancellableCoroutine { continuation ->
                    webView.evaluateJavascript("window.eread?.validateRetained($expected) === true") { result ->
                        if (continuation.isActive) continuation.resume(result == "true" && !closed && epoch == eventEpoch)
                    }
                }
            } == true
            if (!resumed) return false
            retainedReady = false; eventEpoch++; active = true
            resumeAnchor = position.value as ReaderAnchor.Publication
            // A retained document is not presented until its NEW attachment restores the CFI.
            // All style/navigation/evaluate callers wait this fresh gate, exactly as on first open.
            ready = CompletableDeferred()
            position.value = null
            renderState.value = ReaderRenderState(ReaderRenderState.Phase.OPENING, latestRequest, operation = "resume")
            perf("recent acquired")
            return true
        }

        private fun navigationTarget(publication: ReaderAnchor.Publication): JSONObject {
            if (publication.originalSha256 != null && originalSha256 != null && publication.originalSha256 != originalSha256)
                throw ReaderEngineException(ReaderEngineException.Kind.UNRESOLVED_POSITION, "此位置属于不同原文件，旧记录已保留")
            val locator = JSONObject(publication.locator)
            val locations = locator.optJSONObject("locations")
            val target = JSONObject().put("href", archive.canonicalHref(locator.optString("href"),
                locator.optInt("epubPathVersion") >= 2, locator.optInt("index", -1)).orEmpty())
                .put("index", locator.optInt("index", -1)).put("cfi", locator.optString("cfi"))
            locator.optJSONObject("text")?.let { target.put("text", it) }
            locator.optJSONObject("editViewport")?.let { target.put("editViewport", it) }
            if (locations?.has("progression") == true) target.put("fraction", locations.optDouble("progression", 0.0))
            // Old Foliate wrote total progression into both fields. Keep its CFI first, but when
            // it fails use the original total instead of interpreting it as a section fraction.
            if (locator.optInt("epubPositionVersion") < 2 && locations?.has("totalProgression") == true &&
                locations.optDouble("progression", -1.0) == locations.optDouble("totalProgression", -2.0))
                target.put("totalFraction", locations.optDouble("totalProgression", 0.0))
            return target
        }

        override suspend fun navigate(anchor: ReaderAnchor) {
            val publication = anchor as? ReaderAnchor.Publication ?: throw ReaderEngineException(
                ReaderEngineException.Kind.UNRESOLVED_POSITION, "此位置不能用于 EPUB")
            submit("navigate", navigationTarget(publication))
        }
        override fun progressEntry(progression: Double): Int? = archive.progressEntry(progression)
        override suspend fun seek(progression: Double) {
            require(progression.isFinite())
            submit("navigate", JSONObject().put("totalFraction", progression.coerceIn(0.0, 1.0)))
        }
        override suspend fun next() { submit("next") }
        override suspend fun previous() { submit("previous") }

        override fun applyStyle(style: ReaderStyle) {
            if (this.style == style || closed || !active) return
            this.style = style
            if (ready.isCompleted && !ready.isCancelled) launchOperation { submit("style") }
        }

        private fun launchOperation(action: suspend () -> Unit) {
            scope.launch {
                try { action() }
                catch (cancelled: CancellationException) { throw cancelled }
                catch (error: Exception) { events.tryEmit(ReaderInteraction.Error(error.message ?: "排版失败")) }
            }
        }

        private suspend fun stylePayload(snapshot: ReaderStyle): JSONObject {
            val index = snapshot.fontFamily?.let { name -> fonts.indexOfFirst { it.name == name } }?.takeIf { it >= 0 }
            val key = if (index == null) null else when (val source = fonts[index].source) {
                is ReaderFontSource.Bundled -> fontKeys[index]
                is ReaderFontSource.LocalFile -> localFontKeys[index] ?: withContext(Dispatchers.IO) {
                    val digest = MessageDigest.getInstance("SHA-256")
                    FileInputStream(source.path).use { input ->
                        val buffer = ByteArray(64 * 1024)
                        while (true) {
                            currentCoroutineContext().ensureActive()
                            val count = input.read(buffer)
                            if (count < 0) break
                            digest.update(buffer, 0, count)
                        }
                    }
                    digest.digest().joinToString("") { "%02x".format(it) }.also { localFontKeys.putIfAbsent(index, it) }
                }
            }
            if (key != null && index != null) withContext(Dispatchers.Main.immediate) {
                fontRoutes = fontRoutes + (key to fonts[index])
            }
            return JSONObject().put("css", styleCss(snapshot, index, key)).put("font", index != null)
                .put("fontUrl", key?.let { "$ORIGIN/font/$it" })
                .put("fontSize", snapshot.fontSize.coerceIn(12.0, 40.0)).put("bold", snapshot.bold)
                .put("scroll", snapshot.scroll).put("conversion", snapshot.chineseConversion.name)
                .put("pageAxis", snapshot.pageAxis.name.lowercase()).put("animated", snapshot.animated)
                .put("pageEffect", snapshot.pageEffect.name).put("paper", hex(snapshot.backgroundColor))
                .put("fixedLayoutFitWidth", snapshot.fixedLayoutFitWidth)
                .put("legacyMobiBlockLayout", snapshot.legacyMobiBlockLayout)
        }

        private suspend fun submit(kind: String, target: JSONObject? = null) {
            if (kind != "open" && kind != "resume") ready.await()
            val completion = withContext(Dispatchers.Main.immediate) {
                check(!closed)
                if (target != null) desiredNavigation = target
                val id = ++requestSequence
                latestRequest = id
                val request = Pending(CompletableDeferred(), style, kind, android.os.SystemClock.uptimeMillis(), desiredNavigation)
                requests[id] = request
                val previousPresentation = renderState.value
                val surfaceRetained = previousPresentation.phase == ReaderRenderState.Phase.READY ||
                    previousPresentation.phase == ReaderRenderState.Phase.UPDATING && previousPresentation.contentPreserved
                renderState.value = ReaderRenderState(if (kind == "open" || kind == "resume") ReaderRenderState.Phase.OPENING
                    else ReaderRenderState.Phase.UPDATING, id, operation = kind,
                    contentPreserved = surfaceRetained && (kind == "navigate" || kind == "style") &&
                        !metadata.fixedLayout)
                // Once accepted, the session owns the ACK and deadline. A speech/follow caller may
                // stop awaiting without orphaning UPDATING; closing the session still cancels all work.
                scope.launch {
                    try {
                        val payload = stylePayload(request.style)
                        val sent = withContext(Dispatchers.Main.immediate) {
                            if (closed || id != latestRequest) false else {
                                val operation = JSONObject().put("id", id).put("kind", kind).put("style", payload)
                                    .put("base", resourceBase).put("target", request.target)
                                webView.setBackgroundColor(request.style.backgroundColor)
                                webView.evaluateJavascript("window.eread.execute(${JSONObject.quote(operation.toString())})", null)
                                true
                            }
                        }
                        if (!sent) { request.completion.complete(Unit); return@launch }
                        withTimeout(30_000) { request.completion.await() }
                    } catch (error: Exception) {
                        withContext(NonCancellable + Dispatchers.Main.immediate) {
                            if (!closed && id == latestRequest && (error !is CancellationException || error is TimeoutCancellationException)) {
                                failCurrent(error.message ?: "排版失败")
                                latestRequest = ++requestSequence
                            }
                            if (!request.completion.isCompleted) {
                                if (!closed && id != latestRequest) request.completion.complete(Unit)
                                else request.completion.completeExceptionally(error)
                            }
                        }
                    } finally {
                        withContext(NonCancellable + Dispatchers.Main.immediate) { requests.remove(id) }
                    }
                }
                request.completion
            }
            completion.await()
        }

        private fun completeRequest(json: JSONObject) {
            val id = json.optLong("id", -1)
            val request = requests[id] ?: return
            if (id != latestRequest || json.optString("status") == "cancelled") {
                // Superseded is a completed business request, not cancellation of the caller's
                // long-lived speech-follow coroutine. Only caller/session cancellation propagates.
                request.completion.complete(Unit); return
            }
            if (json.optString("status") != "ready") {
                val message = json.optString("message").ifBlank { "排版失败" }
                failCurrent(message)
                return
            }
            val location = json.optJSONObject("location")
            if (location == null) { failCurrent("排版未返回有效位置"); return }
            if (!publish(location)) { failCurrent("排版返回的位置与当前 EPUB 不一致，原位置已保留"); return }
            desiredNavigation = null
            renderState.value = ReaderRenderState(ReaderRenderState.Phase.READY, id)
            perfSince("${request.kind}#$id->stable", request.startedAt)
            val first = !ready.isCompleted
            if (first) ready.complete(Unit)
            request.completion.complete(Unit)
            if (first) {
                decorate(decorations)
                if (style != request.style) launchOperation { submit("style") }
            }
        }

        private fun failCurrent(message: String) {
            if (closed) return
            renderState.value = ReaderRenderState(ReaderRenderState.Phase.FAILED, latestRequest, message)
            val error = ReaderEngineException(ReaderEngineException.Kind.DECODE, message)
            requests[latestRequest]?.completion?.completeExceptionally(error)
            if (!ready.isCompleted) ready.completeExceptionally(error)
        }

        override suspend fun isIdle(): Boolean = withTimeoutOrNull(2_000) {
            withContext(Dispatchers.Main.immediate) {
                suspendCancellableCoroutine<Boolean> { continuation ->
                    if (closed || !active) { continuation.resume(false) { _, _, _ -> }; return@suspendCancellableCoroutine }
                    webView.evaluateJavascript("window.eread?.isIdle() === true") { value ->
                        if (continuation.isActive) continuation.resume(value == "true") { _, _, _ -> }
                    }
                }
            }
        } ?: false

        override suspend fun captureEditPosition(): ReaderAnchor.Publication? = withTimeoutOrNull(250) {
            withContext(Dispatchers.Main.immediate) {
                suspendCancellableCoroutine { continuation ->
                    if (closed || !active) { continuation.resume(null) { _, _, _ -> }; return@suspendCancellableCoroutine }
                    webView.evaluateJavascript("window.eread?.captureEditPosition()") { value ->
                        if (continuation.isActive) {
                            val captured = runCatching { locationAnchor(JSONObject(value)) }.getOrNull()
                            continuation.resume(captured) { _, _, _ -> }
                        }
                    }
                }
            }
        }

        override suspend fun sourceAnchor(anchor: ReaderAnchor): ReaderAnchor {
            val publication = anchor as? ReaderAnchor.Publication ?: return anchor
            if (publication.originalSha256 != originalSha256) return anchor
            val locator = JSONObject(publication.locator)
            val index = locator.optInt("index", -1)
            if (index !in archive.spine.indices || locator.optString("cfi").isBlank()) return anchor
            ready.await()
            val json = withTimeoutOrNull(5_000) { withContext(Dispatchers.Main.immediate) {
                suspendCancellableCoroutine<String> { continuation ->
                    if (closed || !active) { continuation.cancel(); return@suspendCancellableCoroutine }
                    webView.evaluateJavascript("window.eread.sourceAnchor(${locator})") { value ->
                        if (continuation.isActive) continuation.resume(value) { _, _, _ -> }
                    }
                }
            } }
            if (json == null || json == "null" || json.isBlank()) return anchor
            val point = JSONObject(json)
            val source = withContext(Dispatchers.IO) { archive.text(index) }
            val compactStart = point.optInt("start", -1)
            val compactEnd = point.optInt("end", -1)
            var hash = 0; var hash2 = 0x811c9dc5.toInt(); var length = 0; var offset = -1
            var selectionEnd = -1
            source.forEachIndexed { position, char -> if (!char.isWhitespace()) {
                if (length == compactStart) offset = position
                if (length + 1 == compactEnd) selectionEnd = position + 1
                hash = 31 * hash + char.code; hash2 = (hash2 xor char.code) * 0x01000193; length++
            } }
            if (offset < 0 || length != point.optInt("length") || hash != point.optInt("hash") || hash2 != point.optInt("hash2")) return anchor
            val end = minOf(source.length, offset + 32).let { if (it < source.length && source[it].isLowSurrogate()) it + 1 else it }
            val sourceHighlight = locator.optJSONObject("text")?.optString("sourceHighlight")?.takeIf { it.isNotEmpty() }
            locator.put("text", JSONObject().put("highlight", source.substring(offset, end))
                .put("sourceStart", offset).put("sourceEnd", end)
                .put("before", source.substring(maxOf(0, offset - 40), offset))
                .put("after", source.substring(end, minOf(source.length, end + 40))))
            sourceHighlight?.let {
                val quote = locator.getJSONObject("text").put("sourceHighlight", it)
                // Both endpoints are validated against the same immutable archive text.
                if (selectionEnd > offset && !source[offset].isLowSurrogate() &&
                    source.getOrNull(selectionEnd)?.isLowSurrogate() != true) {
                    quote.put("sourceSelectionEnd", selectionEnd)
                }
            }
            return ReaderAnchor.Publication(locator.toString(), originalSha256)
        }

        override suspend fun previewTextEdit(edit: ReaderTextPreview): Boolean = withContext(Dispatchers.Main.immediate) {
            if (closed || !active || transientTextPreview || renderState.value.phase != ReaderRenderState.Phase.READY)
                return@withContext false
            val payload = JSONObject().put("href", edit.href).put("highlight", edit.original)
                .put("replacement", edit.replacement).put("compactStart", edit.compactStart)
                .put("compactLength", edit.compactLength).put("compactHash", edit.compactHash).put("compactHash2", edit.compactHash2)
                .put("mergeParagraphs", edit.mergeParagraphs)
            transientTextPreview = true
            var painted = false
            try {
                painted = withTimeoutOrNull(750) {
                    suspendCancellableCoroutine<Boolean> { continuation ->
                        webView.evaluateJavascript("window.eread?.previewTextEdit($payload) === true") { result ->
                            if (!continuation.isActive) return@evaluateJavascript
                            if (result != "true") continuation.resume(false) { _, _, _ -> }
                            else webView.postVisualStateCallback(0L, object : WebView.VisualStateCallback() {
                                override fun onComplete(requestId: Long) {
                                    if (continuation.isActive) continuation.resume(true) { _, _, _ -> }
                                }
                            })
                        }
                    }
                } == true
                painted
            } finally {
                if (!painted) discardTextPreview()
            }
        }

        private fun discardTextPreview() {
            if (transientTextPreview && !closed && active)
                webView.evaluateJavascript("window.eread?.rollbackTextPreview()", null)
            transientTextPreview = false
        }

        override suspend fun rollbackTextPreview() = withContext(Dispatchers.Main.immediate) { discardTextPreview() }

        override suspend fun selection(): ReaderSelection? = lastSelection

        override suspend fun clearSelection() {
            lastSelection = null
            lastSelectionRect = null
            withContext(Dispatchers.Main.immediate) { webView.evaluateJavascript("window.eread?.clearSelection()") { } }
        }

        override fun configureSelectionActions(editable: Boolean, role: Boolean) {
            webView.enableEditing = editable && !metadata.fixedLayout
            webView.enableRoleSelection = role
        }

        override fun decorate(decorations: List<ReaderDecoration>) {
            this.decorations = decorations
            val array = JSONArray()
            decorations.forEach { decoration ->
                val anchor = decoration.anchor as? ReaderAnchor.Publication ?: return@forEach
                if (anchor.originalSha256 != originalSha256 &&
                    (anchor.originalSha256 != null || source.parentFile?.parentFile?.name == "revisions")) return@forEach
                val locator = runCatching { JSONObject(anchor.locator) }.getOrNull() ?: return@forEach
                val text = locator.optJSONObject("text") ?: JSONObject()
                array.put(JSONObject()
                    .put("id", decoration.id)
                    .put("index", locator.optInt("index", -1))
                    .put("cfi", locator.optString("cfi"))
                    .put("color", decoration.color)
                    .put("underline", decoration.underline)
                    .put("wave", decoration.wave)
                    .put("highlight", text.optString("highlight"))
                    .put("before", text.optString("before"))
                    .put("after", text.optString("after"))
                    .put("compactStart", text.optInt("compactStart", -1))
                    .put("compactLength", text.optInt("compactLength", -1))
                    .put("compactHash", text.optInt("compactHash"))
                    .put("compactHash2", text.optInt("compactHash2")))
            }
            launchOperation { evaluate("window.eread.decorate(${JSONObject.quote(array.toString())})") }
        }

        override suspend fun search(query: String, limit: Int): List<ReaderSearchMatch> =
            search(ReaderSearchRequest(query, limit = limit.coerceIn(1, 2000))).matches

        override fun searchBatches(request: ReaderSearchRequest): Flow<ReaderSearchBatch> = flow {
            check(!closed && active) { "阅读会话已关闭" }
            var prefixSource: String? = null
            var prefixEnd = 0
            var compactStart = 0
            var compactLength = 0
            var compactHash = 0
            var compactHash2 = 0x811c9dc5.toInt()
            emitAll(searchReaderEntryBatches(metadata, request, { index ->
                check(!closed && active) { "阅读会话已关闭" }
                prefixSource = null
                val source = archive.text(index)
                compactLength = 0; compactHash = 0; compactHash2 = 0x811c9dc5.toInt()
                source.forEachIndexed { offset, char ->
                    if (offset and 4095 == 0) currentCoroutineContext().ensureActive()
                    if (!char.isWhitespace()) {
                        compactLength++
                        compactHash = 31 * compactHash + char.code
                        compactHash2 = (compactHash2 xor char.code) * 0x01000193
                    }
                }
                source
            }) { index, start, end, source ->
                check(!closed && active) { "阅读会话已关闭" }
                if (source.substring(start, end).all { it.isWhitespace() })
                    throw ReaderSearchException("此正则仅匹配空白，无法定位可见正文，请调整表达式")
                val base = archive.anchorAt(index, start.toDouble() / source.length.coerceAtLeast(1), originalSha256)
                    ?: throw ReaderEngineException(ReaderEngineException.Kind.UNRESOLVED_POSITION, "搜索结果所属章节已失效")
                val before = readerSearchContextOffset(source, start, -48)
                val after = readerSearchContextOffset(source, end, 48)
                // DOM and Jsoup disagree about BR whitespace. A compact original-text offset
                // disambiguates identical repeated contexts without rescanning the prefix per hit.
                if (prefixSource !== source || start < prefixEnd) { prefixSource = source; prefixEnd = 0; compactStart = 0 }
                while (prefixEnd < start) {
                    if (prefixEnd and 4095 == 0) currentCoroutineContext().ensureActive()
                    if (!source[prefixEnd].isWhitespace()) compactStart++
                    prefixEnd++
                }
                // The archive owns only this chapter's plain text. Quote/context survives DOM
                // whitespace differences; source offsets disambiguate repeated quotes when exact.
                val locator = JSONObject(base.locator).put("text", JSONObject()
                    .put("highlight", source.substring(start, end))
                    .put("before", source.substring(before, start))
                    .put("after", source.substring(end, after))
                    .put("sourceStart", start).put("sourceEnd", end).put("compactStart", compactStart)
                    .put("compactLength", compactLength).put("compactHash", compactHash).put("compactHash2", compactHash2))
                ReaderAnchor.Publication(locator.toString(), originalSha256)
            })
        }.flowOn(Dispatchers.IO)

        override suspend fun text(entry: Int): String = withContext(Dispatchers.IO) { archive.text(entry) }

        private suspend fun evaluate(script: String) {
            ready.await()
            withContext(Dispatchers.Main.immediate) { if (!closed && active) webView.evaluateJavascript(script, null) }
        }

        override fun close() {
            if (closed) return
            closed = true
            renderState.value = ReaderRenderState(ReaderRenderState.Phase.CLOSED, latestRequest)
            ready.cancel()
            requests.values.forEach { it.completion.cancel() }
            requests.clear()
            scope.cancel()
            perf("webview destroy")
            webView.post {
                // Ask the page to release its renderer/raw prefetch before teardown; unloading is
                // best effort and does not claim immediate browser/Blob memory collection.
                webView.evaluateJavascript("window.eread?.close()", null)
                webView.loadUrl("about:blank")
                webView.removeJavascriptInterface("EreadBridge")
                webView.destroy()
            }
            archive.close()
        }
    }
}
