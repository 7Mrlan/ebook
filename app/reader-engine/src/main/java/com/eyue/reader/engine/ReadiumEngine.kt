@file:OptIn(org.readium.r2.shared.ExperimentalReadiumApi::class, org.readium.r2.shared.InternalReadiumApi::class)

package com.eyue.reader.engine

import android.app.Application
import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.unit.dp
import android.view.ActionMode
import android.view.Menu
import android.view.MenuItem
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import org.readium.navigator.common.InputListener
import org.readium.navigator.common.TapEvent
import org.readium.navigator.common.TapContext
import org.readium.navigator.common.HyperlinkListener
import org.readium.navigator.common.LinkContext
import org.readium.navigator.common.FootnoteContext
import org.readium.navigator.common.DecorationListener
import org.readium.r2.shared.publication.services.PositionsService
import org.readium.r2.shared.publication.services.positionsByReadingOrder
import org.readium.r2.shared.publication.services.locateProgression
import androidx.compose.ui.Modifier
import kotlinx.collections.immutable.toPersistentList
import kotlinx.collections.immutable.persistentMapOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import org.json.JSONObject
import org.readium.navigator.web.common.FontFamilyDeclarations
import org.readium.r2.shared.util.AbsoluteUrl
import org.readium.r2.shared.util.RelativeUrl
import org.readium.r2.shared.util.Url
import org.readium.r2.shared.util.data.Container
import org.readium.r2.shared.util.data.CompositeContainer
import org.readium.r2.shared.util.resource.Resource
import org.readium.r2.shared.util.file.FileResource
import org.readium.navigator.common.Decoration
import org.readium.navigator.web.fixedlayout.*
import org.readium.navigator.web.fixedlayout.preferences.FixedWebPreferences
import org.readium.navigator.web.reflowable.*
import org.readium.navigator.web.reflowable.preferences.ReflowableWebPreferences
import org.readium.r2.navigator.preferences.Color
import org.readium.r2.navigator.preferences.FontFamily
import org.readium.r2.shared.publication.*
import org.readium.r2.shared.publication.services.content.Content
import org.readium.r2.shared.publication.services.content.content
import org.readium.r2.shared.publication.services.search.search
import org.readium.r2.shared.publication.services.cover
import org.readium.r2.shared.publication.services.isRestricted
import org.readium.r2.shared.util.asset.AssetRetriever
import org.readium.r2.shared.util.getOrElse
import org.readium.r2.shared.util.http.DefaultHttpClient
import org.readium.r2.shared.util.mediatype.MediaType
import org.readium.r2.streamer.PublicationOpener
import org.readium.r2.streamer.parser.DefaultPublicationParser
import java.io.File

/** All Toolkit types are confined to this adapter, including the experimental Compose navigator. */
object ReadiumEngine {
    private suspend fun publication(context: Context, source: File, fonts: List<ReaderFontResource> = emptyList(),
                                    display: PublicationDisplayBridge? = null): Publication {
        var acquired: Publication? = null
        return try { withContext(Dispatchers.IO) {
        val http = DefaultHttpClient()
        val retriever = AssetRetriever(context.contentResolver, http)
        val asset = retriever.retrieve(source).getOrElse {
            throw ReaderEngineException(ReaderEngineException.Kind.CORRUPT, "EPUB 资源无法打开：${it.message}")
        }
        try {
            val parser = DefaultPublicationParser(context, http, retriever, pdfFactory = null)
            PublicationOpener(parser).open(asset, allowUserInteraction = false, onCreatePublication = {
                servicesBuilder.decorate(PositionsService::class) { factory -> { serviceContext ->
                    // The toolkit's own EPUB index walks every spine item through the session
                    // container, which stalls a long novel. Keep the factory only as the signal that
                    // this publication has positions at all, and measure the archive instead.
                    factory?.let {
                        ArchivePositionIndex(source, serviceContext.manifest.readingOrder,
                            serviceContext.manifest.metadata.layout)
                    }
                } }
                if (display != null) {
                    container = display.wrap(container, manifest.readingOrder.associate { it.url() to (it.mediaType ?: MediaType.XHTML) } +
                        manifest.resources.mapNotNull { link -> link.mediaType?.let { link.url() to it } }.toMap(), (manifest.links.firstWithRel("self")?.href?.resolve() as? AbsoluteUrl))
                    manifest = manifest.copy(resources = manifest.resources + display.links)
                }
                if (fonts.isNotEmpty()) {
                    val files = fonts.associate { font -> fontUrl(font) to File(font.path) }
                    val fontContainer = object : Container<Resource> {
                        override val entries = files.keys
                        override fun get(url: Url): Resource? = files[url]?.let(::FileResource)
                        override fun close() {}
                    }
                    container = CompositeContainer(fontContainer, container)
                    manifest = manifest.copy(resources = manifest.resources + files.keys.map { Link(it, mediaType = MediaType("font/ttf")) })
                }
            }).getOrElse {
                throw ReaderEngineException(ReaderEngineException.Kind.CORRUPT, "EPUB 无法解析：${it.message}")
            }.also {
                if (it.isRestricted) {
                    it.close()
                    throw ReaderEngineException(ReaderEngineException.Kind.UNSUPPORTED, "不支持此加密出版物，原文件已保留")
                }
                if (it.readingOrder.isEmpty()) {
                    it.close()
                    throw ReaderEngineException(ReaderEngineException.Kind.CORRUPT, "EPUB 没有可读正文")
                }
                acquired = it
            }
        } catch (error: Throwable) { asset.close(); throw error }
        } } catch (error: Throwable) {
            // withContext may cancel while delivering an already opened publication back to Main.
            acquired?.close()
            throw error
        }
    }

    suspend fun inspect(context: Context, source: File): ReaderMetadata {
        val publication = publication(context, source)
        return try { metadata(publication) } finally { publication.close() }
    }

    suspend fun cover(context: Context, source: File): android.graphics.Bitmap? {
        val publication = publication(context, source)
        return try { publication.cover() } finally { publication.close() }
    }

    suspend fun extractText(context: Context, source: File, entry: Int): String {
        val publication = publication(context, source)
        return try { text(publication, entry) } finally { publication.close() }
    }

    suspend fun open(application: Application, source: File, initial: ReaderAnchor.Publication? = null,
                     style: ReaderStyle = ReaderStyle(), originalSha256: String? = initial?.originalSha256,
                     fonts: List<ReaderFontResource> = emptyList()): ReaderSession {
        if (initial?.originalSha256 != null && originalSha256 != null && initial.originalSha256 != originalSha256)
            throw ReaderEngineException(ReaderEngineException.Kind.UNRESOLVED_POSITION, "原文件身份已改变，原定位与批注已保留")
        val display = PublicationDisplayBridge(application, style)
        withContext(Dispatchers.IO) { display.preload(style.chineseConversion) }
        val publication = publication(application, source, fonts, display)
        try {
            // The rendition state awaits the whole index on Main, so measure the archive on IO once
            // here; the index itself is a directory scan, not a content walk.
            withContext(Dispatchers.IO) { publication.positionsByReadingOrder() }
            val locator = initial?.let { Locator.fromJSON(JSONObject(it.locator)) }
            val fixed = publication.metadata.layout == Layout.FIXED
            return withContext(Dispatchers.Main.immediate) {
                // A bundled CJK family is tens of megabytes: the WebView downloads and parses it before
                // it lays out text, which is the dominant cost of opening a book. Lay the first page out
                // with the fallback family and swap the requested one in once a position exists, so the
                // page is readable immediately and only the typeface changes afterwards.
                val deferredFont = !fixed && style.fontFamily != null && fonts.any { it.name == style.fontFamily }
                val firstStyle = if (deferredFont) style.copy(fontFamily = null) else style
                val reflowable = if (!fixed) requireNotNull(ReflowableWebRenditionFactory(application, publication,
                    ReflowableWebConfiguration(fontFamilyDeclarations = FontFamilyDeclarations {
                        fonts.forEach { font -> addFontFamilyDeclaration(FontFamily(font.name)) {
                            addFontFace { addSource((publication.baseUrl ?: AbsoluteUrl("https://readium_package/")!!).resolve(fontUrl(font))) }
                        } }
                    })))
                    .createRenditionState(initialPreferences = firstStyle.preferences(),
                        initialLocation = locator?.let(::ReflowableWebGoLocation)).getOrElse {
                        throw ReaderEngineException(ReaderEngineException.Kind.DECODE, it.message)
                    } else null
                val fixedState = if (fixed) requireNotNull(FixedWebRenditionFactory(application, publication, FixedWebConfiguration()))
                    .createRenditionState(FixedWebPreferences(), locator?.let(::FixedWebGoLocation)).getOrElse {
                        throw ReaderEngineException(ReaderEngineException.Kind.DECODE, it.message)
                    } else null
                ReadiumSession(publication, reflowable, fixedState, originalSha256, display, firstStyle,
                    deferredStyle = style.takeIf { deferredFont })
            }
        } catch (error: Throwable) { publication.close(); throw error }
    }

    private fun fontUrl(font: ReaderFontResource): Url {
        val token = java.security.MessageDigest.getInstance("SHA-256").digest(font.path.toByteArray())
            .joinToString("") { "%02x".format(it) }
        return requireNotNull(RelativeUrl("__eread_fonts/$token.ttf"))
    }

    private fun metadata(publication: Publication, originalSha256: String? = null): ReaderMetadata {
        fun entry(link: Link): ReaderEntry = ReaderEntry(link.title.orEmpty(), anchor(link, originalSha256), link.children.map(::entry))
        return ReaderMetadata(publication.metadata.title.orEmpty(), publication.metadata.authors.joinToString { it.name },
            publication.tableOfContents.ifEmpty { publication.readingOrder }.map(::entry),
            publication.metadata.layout == Layout.FIXED, publication.readingOrder.map(::entry))
    }

    private fun anchor(link: Link, originalSha256: String? = null) = ReaderAnchor.Publication(
        Locator(href = link.url(), mediaType = link.mediaType ?: MediaType.XHTML, title = link.title).toJSON().toString(), originalSha256)

    private suspend fun text(publication: Publication, entry: Int): String = withContext(Dispatchers.IO) {
        val link = publication.readingOrder.getOrNull(entry) ?: return@withContext ""
        val locator = Locator(href = link.url(), mediaType = link.mediaType ?: MediaType.XHTML)
        val iterator = publication.content(locator)?.iterator()
            ?: throw ReaderEngineException(ReaderEngineException.Kind.UNSUPPORTED, "此出版物没有可提取的朗读文字")
        buildString {
            while (iterator.hasNext()) {
                currentCoroutineContext().ensureActive()
                val element = iterator.next()
                if (element.locator.href.toString().substringBefore('#') != link.url().toString().substringBefore('#')) break
                (element as? Content.TextualElement)?.text?.takeIf { it.isNotBlank() }?.let { append(it); append('\n') }
            }
        }
    }

    private class ReadiumSession(
        private val publication: Publication,
        private val reflowable: ReflowableWebRenditionState?,
        private val fixed: FixedWebRenditionState?,
        private val originalSha256: String?,
        private val display: PublicationDisplayBridge,
        initialStyle: ReaderStyle,
        /** Set while the first layout runs with a fallback family; applied once a position exists. */
        private var deferredStyle: ReaderStyle? = null,
    ) : ReaderSession {
        override val metadata = metadata(publication, originalSha256)
        private val position = MutableStateFlow<ReaderAnchor?>(null)
        override val location = position.asStateFlow()
        private var closed = false
        private var pendingStyle: ReaderStyle? = initialStyle
        private val events = MutableSharedFlow<ReaderInteraction>(extraBufferCapacity = 16)
        override val interactions = events.asSharedFlow()
        private val styleState = androidx.compose.runtime.mutableStateOf(initialStyle)
        private var queuedNavigation: ReaderAnchor.Publication? = null
        private var decorations: List<ReaderDecoration> = emptyList()
        private val unresolvedDecorationIds = mutableSetOf<String>()
        private val sessionScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        private var styleJob: Job? = null
        private var pendingRestoration: Pair<Long, ReaderAnchor.Publication>? = null
        private var navigationGeneration = 0L
        private fun cancelRestoration() { navigationGeneration++; pendingRestoration = null }

        @Composable override fun Content(modifier: Modifier) {
            if (closed) return
            val style = styleState.value
            val scope = rememberCoroutineScope()
            val input = remember { object : InputListener {
                override fun onTap(event: TapEvent, context: TapContext) {
                    events.tryEmit(ReaderInteraction.Tap(
                        (event.offset.x.value / context.viewport.width.value.coerceAtLeast(1f)).coerceIn(0f, 1f),
                        (event.offset.y.value / context.viewport.height.value.coerceAtLeast(1f)).coerceIn(0f, 1f)))
                }
            } }
            val hyperlink = remember { object : HyperlinkListener {
                private fun footnote(context: LinkContext?): Boolean {
                    if (context !is FootnoteContext) return false
                    events.tryEmit(ReaderInteraction.Footnote(context.noteContent))
                    return true
                }
                override fun onReadingOrderLinkActivated(url: Url, context: LinkContext?) {
                    if (!footnote(context)) scope.launch {
                        cancelRestoration()
                        reflowable?.controller?.goTo(url)
                        fixed?.controller?.goTo(url)
                    }
                }
                override fun onNonLinearLinkActivated(url: Url, context: LinkContext?) {
                    if (!footnote(context)) scope.launch {
                        try { events.emit(nonLinearInteraction(url)) }
                        catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
                        catch (error: Exception) { events.emit(ReaderInteraction.Error(error.message ?: "此链接无法打开")) }
                    }
                }
                override fun onExternalLinkActivated(url: AbsoluteUrl, context: LinkContext?) {
                    if (footnote(context)) return
                    val uri = android.net.Uri.parse(url.toString())
                    if (uri.scheme == "eread") when (uri.host) {
                        "image" -> uri.getQueryParameter("resource")?.let { events.tryEmit(ReaderInteraction.Image(it, uri.getQueryParameter("description").orEmpty())) }
                        "user-input" -> cancelRestoration()
                        "style-applied" -> {
                            val revision = uri.getQueryParameter("revision")?.toLongOrNull()
                            if (revision == display.revision) {
                                decorate(decorations)
                                val restore = pendingRestoration
                                val document = uri.getQueryParameter("document")?.let { Url(it) }
                                val base = publication.baseUrl ?: AbsoluteUrl("https://readium_package/")!!
                                val href = (document as? AbsoluteUrl)?.let(base::relativize) ?: document
                                val source = restore?.second?.let { Locator.fromJSON(JSONObject(it.locator)) }
                                if (restore?.first == revision && href != null && source?.href?.removeFragment()?.isEquivalent(href.removeFragment()) == true) {
                                    pendingRestoration = null
                                    scope.launch { navigate(restore.second) }
                                }
                            }
                        }
                    } else events.tryEmit(ReaderInteraction.ExternalLink(url.toString()))
                }
            } }
            val selectionAction = remember { object : ActionMode.Callback {
                override fun onCreateActionMode(mode: ActionMode?, menu: Menu?): Boolean {
                    menu?.add(0, 1, 0, "复制")
                    menu?.add(0, 2, 1, "高亮 / 批注")
                    return true
                }
                override fun onPrepareActionMode(mode: ActionMode?, menu: Menu?) = false
                override fun onActionItemClicked(mode: ActionMode?, item: MenuItem?): Boolean {
                    scope.launch { try {
                        if (item?.itemId == 1) {
                            val text = reflowable?.controller?.currentSelection()?.text ?: fixed?.controller?.currentSelection()?.text
                            text?.let {
                                val manager = display.applicationContext.getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                                manager.setPrimaryClip(android.content.ClipData.newPlainText("", it))
                            }
                        } else selection()?.let { events.emit(ReaderInteraction.Selection(it)) }
                        mode?.finish()
                    } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
                        catch (error: Exception) { events.emit(ReaderInteraction.Error(error.message ?: "选区无法读取")) }
                    }
                    return true
                }
                override fun onDestroyActionMode(mode: ActionMode?) {}
            } }
            val contentModifier = if (reflowable != null) modifier.padding(
                start = (style.leftMargin ?: 0.0).coerceIn(0.0, 160.0).dp,
                end = (style.rightMargin ?: 0.0).coerceIn(0.0, 160.0).dp,
                top = style.topMargin.coerceIn(0.0, 160.0).dp,
                bottom = style.bottomMargin.coerceIn(0.0, 160.0).dp) else modifier
            if (reflowable != null) {
                val controller = reflowable.controller
                LaunchedEffect(controller) {
                    if (controller == null) return@LaunchedEffect
                    pendingStyle?.let { controller.preferences = it.preferences() }
                    decorate(decorations)
                    queuedNavigation?.let { queuedNavigation = null; navigate(it) }
                    snapshotFlow { controller.location.toLocator() }.collect {
                        position.value = ReaderAnchor.Publication(it.toJSON().toString(), originalSha256)
                        // A laid-out position means the page is already on screen, so the deferred
                        // multi-megabyte family can be fetched without holding an empty viewport.
                        deferredStyle?.let { pending -> deferredStyle = null; applyStyle(pending) }
                    }
                }
                ReflowableWebRendition(reflowable, contentModifier, inputListener = input, hyperlinkListener = hyperlink,
                    decorationListener = object : DecorationListener<ReflowableWebDecorationLocation> {
                        override fun onDecorationActivated(event: DecorationListener.OnActivatedEvent<ReflowableWebDecorationLocation>) {
                            events.tryEmit(ReaderInteraction.DecorationActivated(event.decoration.id.value))
                        }
                    }, textSelectionActionModeCallback = selectionAction)
            } else if (fixed != null) {
                val controller = fixed.controller
                LaunchedEffect(controller) {
                    if (controller == null) return@LaunchedEffect
                    decorate(decorations)
                    queuedNavigation?.let { queuedNavigation = null; navigate(it) }
                    snapshotFlow { controller.location.toLocator() }.collect {
                        position.value = ReaderAnchor.Publication(it.toJSON().toString(), originalSha256)
                    }
                }
                FixedWebRendition(fixed, modifier, backgroundColor = androidx.compose.ui.graphics.Color(style.backgroundColor),
                    inputListener = input, hyperlinkListener = hyperlink,
                    decorationListener = object : DecorationListener<FixedWebDecorationLocation> {
                        override fun onDecorationActivated(event: DecorationListener.OnActivatedEvent<FixedWebDecorationLocation>) {
                            events.tryEmit(ReaderInteraction.DecorationActivated(event.decoration.id.value))
                        }
                    }, textSelectionActionModeCallback = selectionAction)
            }
        }

        override suspend fun navigate(anchor: ReaderAnchor) {
            check(!closed)
            cancelRestoration()
            val publicationAnchor = anchor as? ReaderAnchor.Publication
            if (publicationAnchor?.originalSha256 != null && originalSha256 != null && publicationAnchor.originalSha256 != originalSha256)
                throw ReaderEngineException(ReaderEngineException.Kind.UNRESOLVED_POSITION, "此位置属于不同原文件，旧记录已保留")
            val locator = publicationAnchor?.let { Locator.fromJSON(JSONObject(it.locator)) }
                ?: throw ReaderEngineException(ReaderEngineException.Kind.UNRESOLVED_POSITION, "此位置不能用于 EPUB")
            if (reflowable?.controller == null && fixed?.controller == null) {
                queuedNavigation = anchor as ReaderAnchor.Publication
                return
            }
            reflowable?.controller?.goTo(ReflowableWebGoLocation(display.displayLocator(locator)))
            fixed?.controller?.goTo(FixedWebGoLocation(locator))
        }
        override suspend fun seek(progression: Double) {
            require(progression.isFinite())
            val locator = withContext(Dispatchers.IO) { publication.locateProgression(progression.coerceIn(0.0, 1.0)) }
                ?: throw ReaderEngineException(ReaderEngineException.Kind.UNRESOLVED_POSITION, "此出版物无法定位到指定进度")
            navigate(ReaderAnchor.Publication(locator.toJSON().toString(), originalSha256))
        }
        override suspend fun next() { cancelRestoration(); reflowable?.controller?.moveForward(); fixed?.controller?.moveForward() }
        override suspend fun previous() { cancelRestoration(); reflowable?.controller?.moveBackward(); fixed?.controller?.moveBackward() }
        override fun applyStyle(style: ReaderStyle) {
            // Nothing may rush the deferred family: a settings update that arrives before the first
            // layout only records the newest style, which the first position then applies in one go.
            if (deferredStyle != null) { deferredStyle = style; styleState.value = style; return }
            // Settings update the existing controller; resource identity and WebView lifetime stay session-owned.
            if (pendingStyle == style) return
            val restore = position.value as? ReaderAnchor.Publication
            val generation = navigationGeneration
            pendingStyle = style
            styleState.value = style
            styleJob?.cancel()
            styleJob = sessionScope.launch {
                try {
                withContext(Dispatchers.IO) { display.preload(style.chineseConversion) }
                display.style = style
                // The document acknowledges its actual CSS/text reflow. A user gesture or explicit
                // navigation clears this pending anchor, so a late settings response cannot jump back.
                pendingRestoration = restore?.takeIf { generation == navigationGeneration }?.let { display.revision to it }
                reflowable?.controller?.preferences = style.preferences()
                } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
                  catch (error: Exception) { events.emit(ReaderInteraction.Error(error.message ?: "阅读样式无法应用")) }
            }
        }
        override suspend fun selection(): ReaderSelection? {
            val selected = reflowable?.controller?.currentSelection()?.let { it.text to it.location.toLocator() }
                ?: fixed?.controller?.currentSelection()?.let { it.text to it.location.toLocator() } ?: return null
            val index = publication.readingOrder.indexOfFirst { it.url().removeFragment().isEquivalent(selected.second.href.removeFragment()) }
            val locator = withContext(Dispatchers.IO) {
                display.sourceLocator(selected.second, if (display.hasConversionHistory) text(publication, index) else "")
            } ?: throw ReaderEngineException(ReaderEngineException.Kind.UNRESOLVED_POSITION, "无法将此简繁选区准确定位回原书，请切换原文后标注；已有批注已保留")
            return ReaderSelection(selected.first, ReaderAnchor.Publication(locator.toJSON().toString(), originalSha256))
        }
        private fun decorationLocator(decoration: ReaderDecoration): Locator? {
            val anchor = decoration.anchor as? ReaderAnchor.Publication ?: return null
            val mismatch = anchor.originalSha256 != null && originalSha256 != null && anchor.originalSha256 != originalSha256
            val locator = if (mismatch) null else runCatching { Locator.fromJSON(JSONObject(anchor.locator)) }.getOrNull()
            if (locator == null && unresolvedDecorationIds.add(decoration.id))
                events.tryEmit(ReaderInteraction.Error("部分批注无法匹配当前原文件，原数据已保留"))
            return locator
        }
        override fun decorate(decorations: List<ReaderDecoration>) {
            this.decorations = decorations
            val reflow = decorations.mapNotNull { decoration ->
                val locator = decorationLocator(decoration) ?: return@mapNotNull null
                val location = ReflowableWebDecorationLocation(display.displayLocator(locator)) ?: return@mapNotNull null
                Decoration(Decoration.Id(decoration.id), location, if (decoration.underline) Decoration.Style.Underline(decoration.color) else Decoration.Style.Highlight(decoration.color))
            }.toPersistentList()
            reflowable?.controller?.decorations = persistentMapOf("annotations" to reflow)
            val fixedDecorations = decorations.mapNotNull { decoration ->
                val locator = decorationLocator(decoration) ?: return@mapNotNull null
                val location = FixedWebDecorationLocation(display.displayLocator(locator)) ?: return@mapNotNull null
                Decoration(Decoration.Id(decoration.id), location, if (decoration.underline) Decoration.Style.Underline(decoration.color) else Decoration.Style.Highlight(decoration.color))
            }.toPersistentList()
            fixed?.controller?.decorations = persistentMapOf("annotations" to fixedDecorations)
        }
        override suspend fun search(query: String, limit: Int): List<ReaderSearchMatch> = withContext(Dispatchers.IO) {
            if (query.isBlank()) return@withContext emptyList()
            val conversion = display.style.chineseConversion
            if (conversion != ReaderChineseConversion.ORIGINAL) {
                // Search follows what is displayed, while match anchors retain the source wording.
                // This fallback loads one resource at a time and remains cancellable between hits.
                return@withContext buildList {
                    for ((index, link) in publication.readingOrder.withIndex()) {
                        currentCoroutineContext().ensureActive()
                        val source = text(publication, index).replace(Regex("[\\s\\u00a0]+"), " ").trim()
                        val visible = display.convertText(source, conversion)
                        var offset = visible.indexOf(query, ignoreCase = true)
                        while (offset >= 0 && size < limit.coerceIn(1, 2000)) {
                            currentCoroutineContext().ensureActive()
                            val end = offset + query.length
                            val before = maxOf(0, offset - 40)
                            val after = minOf(source.length, end + 40)
                            val locator = Locator(href = link.url(), mediaType = link.mediaType ?: MediaType.XHTML,
                                text = Locator.Text(highlight = source.substring(offset, end),
                                    before = source.substring(before, offset), after = source.substring(end, after)))
                            add(ReaderSearchMatch(visible.substring(before, after), ReaderAnchor.Publication(locator.toJSON().toString(), originalSha256)))
                            offset = visible.indexOf(query, offset + query.length.coerceAtLeast(1), ignoreCase = true)
                        }
                        if (size >= limit.coerceIn(1, 2000)) break
                    }
                }
            }
            val iterator = publication.search(query)
                ?: throw ReaderEngineException(ReaderEngineException.Kind.UNSUPPORTED, "此出版物不支持搜索")
            try {
                buildList {
                    while (size < limit.coerceIn(1, 2000)) {
                        currentCoroutineContext().ensureActive()
                        val page = iterator.next().getOrElse { throw ReaderEngineException(ReaderEngineException.Kind.DECODE, it.message) } ?: break
                        page.locators.take(limit - size).forEach {
                            add(ReaderSearchMatch(it.text.highlight.orEmpty(), ReaderAnchor.Publication(it.toJSON().toString(), originalSha256)))
                        }
                    }
                }
            } finally { iterator.close() }
        }
        private suspend fun nonLinearInteraction(url: Url): ReaderInteraction = withContext(Dispatchers.IO) {
            val link = (publication.readingOrder + publication.resources).firstOrNull { it.url().isEquivalent(url.removeFragment()) }
                ?: return@withContext ReaderInteraction.Error("原书中的此链接资源不存在，原文件已保留")
            if (link.mediaType?.toString()?.startsWith("image/") == true)
                return@withContext ReaderInteraction.Image(link.url().toString(), link.title.orEmpty())
            if (link.mediaType?.isHtml != true)
                return@withContext ReaderInteraction.Error("暂不支持打开此附加资源：${link.mediaType}")
            val resource = publication.container[link.url()]
                ?: return@withContext ReaderInteraction.Error("此附加资源无法读取")
            try {
                val length = resource.length().getOrNull() ?: return@withContext ReaderInteraction.Error("此附加资源无法读取")
                if (length !in 1..(4L * 1024 * 1024)) return@withContext ReaderInteraction.Error("此附加文档超过预览大小限制")
                val html = resource.read().getOrNull()?.toString(link.mediaType?.charset ?: Charsets.UTF_8)
                    ?: return@withContext ReaderInteraction.Error("此附加资源无法读取")
                ReaderInteraction.Footnote(html.replace(Regex("<(script|style)\\b[^>]*>[\\s\\S]*?</\\1\\s*>", RegexOption.IGNORE_CASE), ""))
            } finally { resource.close() }
        }
        override suspend fun resource(resource: String): ByteArray? = withContext(Dispatchers.IO) {
            val parsed = Url(resource) ?: return@withContext null
            val base = publication.baseUrl ?: AbsoluteUrl("https://readium_package/")!!
            val href = if (parsed is AbsoluteUrl) base.relativize(parsed) else parsed
            val link = (publication.readingOrder + publication.resources).firstOrNull { it.url().isEquivalent(href) }
                ?: return@withContext null
            if (link.mediaType?.toString()?.startsWith("image/") != true) return@withContext null
            val image = publication.container[link.url()] ?: return@withContext null
            try {
                val length = image.length().getOrNull() ?: return@withContext null
                if (length !in 1..(32L * 1024 * 1024)) return@withContext null
                image.read(0L until length).getOrNull()
            } finally { image.close() }
        }
        override suspend fun text(entry: Int): String = text(publication, entry)
        override fun close() { if (!closed) { closed = true; sessionScope.cancel(); publication.close() } }
    }
}

private fun ReaderStyle.preferences() = ReflowableWebPreferences(
    fontSize = fontSize / 16.0, lineHeight = lineHeight,
    minMargins = if (leftMargin != null || rightMargin != null) 0.0 else horizontalMargin,
    fontFamily = fontFamily?.let(::FontFamily), scroll = scroll,
    backgroundColor = Color(backgroundColor), textColor = Color(textColor),
    overridePublisherColors = true, fontWeight = if (bold) 2.0 else 1.0, letterSpacing = letterSpacing.coerceAtLeast(0.0),
    paragraphSpacing = paragraphSpacing.coerceAtLeast(0.0),
)
