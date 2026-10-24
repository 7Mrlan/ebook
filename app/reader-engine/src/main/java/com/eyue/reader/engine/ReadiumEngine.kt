@file:OptIn(org.readium.r2.shared.ExperimentalReadiumApi::class, org.readium.r2.shared.InternalReadiumApi::class)

package com.eyue.reader.engine

import android.app.Application
import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.snapshotFlow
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
    private suspend fun publication(context: Context, source: File, fonts: List<ReaderFontResource> = emptyList()): Publication {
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
                require(it.readingOrder.isNotEmpty()) { "EPUB 没有可读正文" }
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
        val publication = publication(application, source, fonts)
        try {
            val locator = initial?.let { Locator.fromJSON(JSONObject(it.locator)) }
            val fixed = publication.metadata.layout == Layout.FIXED
            return withContext(Dispatchers.Main.immediate) {
                val reflowable = if (!fixed) requireNotNull(ReflowableWebRenditionFactory(application, publication,
                    ReflowableWebConfiguration(fontFamilyDeclarations = FontFamilyDeclarations {
                        fonts.forEach { font -> addFontFamilyDeclaration(FontFamily(font.name)) {
                            addFontFace { addSource((publication.baseUrl ?: AbsoluteUrl("https://readium_package/")!!).resolve(fontUrl(font))) }
                        } }
                    })))
                    .createRenditionState(initialPreferences = style.preferences(),
                        initialLocation = locator?.let(::ReflowableWebGoLocation)).getOrElse {
                        throw ReaderEngineException(ReaderEngineException.Kind.DECODE, it.message)
                    } else null
                val fixedState = if (fixed) requireNotNull(FixedWebRenditionFactory(application, publication, FixedWebConfiguration()))
                    .createRenditionState(FixedWebPreferences(), locator?.let(::FixedWebGoLocation)).getOrElse {
                        throw ReaderEngineException(ReaderEngineException.Kind.DECODE, it.message)
                    } else null
                ReadiumSession(publication, reflowable, fixedState, originalSha256)
            }
        } catch (error: Throwable) { publication.close(); throw error }
    }

    private fun fontUrl(font: ReaderFontResource): Url {
        val token = java.security.MessageDigest.getInstance("SHA-256").digest(font.path.toByteArray())
            .joinToString("") { "%02x".format(it) }
        return requireNotNull(RelativeUrl("__eread_fonts/$token.ttf"))
    }

    private fun metadata(publication: Publication): ReaderMetadata {
        fun entry(link: Link): ReaderEntry = ReaderEntry(link.title.orEmpty(), anchor(link), link.children.map(::entry))
        return ReaderMetadata(publication.metadata.title.orEmpty(), publication.metadata.authors.joinToString { it.name },
            publication.tableOfContents.ifEmpty { publication.readingOrder }.map(::entry),
            publication.metadata.layout == Layout.FIXED, publication.readingOrder.map(::entry))
    }

    private fun anchor(link: Link) = ReaderAnchor.Publication(
        Locator(href = link.url(), mediaType = link.mediaType ?: MediaType.XHTML, title = link.title).toJSON().toString())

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
    ) : ReaderSession {
        override val metadata = metadata(publication)
        private val position = MutableStateFlow<ReaderAnchor?>(null)
        override val location = position.asStateFlow()
        private var closed = false
        private var pendingStyle: ReaderStyle? = null
        private var decorations: List<ReaderDecoration> = emptyList()

        @Composable override fun Content(modifier: Modifier) {
            if (closed) return
            if (reflowable != null) {
                val controller = reflowable.controller
                LaunchedEffect(controller) {
                    if (controller == null) return@LaunchedEffect
                    pendingStyle?.let { controller.preferences = it.preferences() }
                    decorate(decorations)
                    snapshotFlow { controller.location.toLocator() }.collect {
                        position.value = ReaderAnchor.Publication(it.toJSON().toString(), originalSha256)
                    }
                }
                ReflowableWebRendition(reflowable, modifier)
            } else if (fixed != null) {
                val controller = fixed.controller
                LaunchedEffect(controller) {
                    if (controller == null) return@LaunchedEffect
                    decorate(decorations)
                    snapshotFlow { controller.location.toLocator() }.collect {
                        position.value = ReaderAnchor.Publication(it.toJSON().toString(), originalSha256)
                    }
                }
                FixedWebRendition(fixed, modifier)
            }
        }

        override suspend fun navigate(anchor: ReaderAnchor) {
            check(!closed)
            val locator = (anchor as? ReaderAnchor.Publication)?.let { Locator.fromJSON(JSONObject(it.locator)) }
                ?: throw ReaderEngineException(ReaderEngineException.Kind.UNRESOLVED_POSITION, "此位置不能用于 EPUB")
            reflowable?.controller?.goTo(ReflowableWebGoLocation(locator))
            fixed?.controller?.goTo(FixedWebGoLocation(locator))
        }
        override suspend fun next() { reflowable?.controller?.moveForward(); fixed?.controller?.moveForward() }
        override suspend fun previous() { reflowable?.controller?.moveBackward(); fixed?.controller?.moveBackward() }
        override fun applyStyle(style: ReaderStyle) {
            // Settings update the existing controller; resource identity and WebView lifetime stay session-owned.
            pendingStyle = style
            reflowable?.controller?.preferences = style.preferences()
        }
        override suspend fun selection(): ReaderSelection? = reflowable?.controller?.currentSelection()?.let {
            ReaderSelection(it.text, ReaderAnchor.Publication(it.location.toLocator().toJSON().toString(), originalSha256))
        } ?: fixed?.controller?.currentSelection()?.let {
            ReaderSelection(it.text, ReaderAnchor.Publication(it.location.toLocator().toJSON().toString(), originalSha256))
        }
        override fun decorate(decorations: List<ReaderDecoration>) {
            this.decorations = decorations
            val reflow = decorations.mapNotNull { decoration ->
                val locator = (decoration.anchor as? ReaderAnchor.Publication)?.let { Locator.fromJSON(JSONObject(it.locator)) } ?: return@mapNotNull null
                val location = ReflowableWebDecorationLocation(locator) ?: return@mapNotNull null
                Decoration(Decoration.Id(decoration.id), location, if (decoration.underline) Decoration.Style.Underline(decoration.color) else Decoration.Style.Highlight(decoration.color))
            }.toPersistentList()
            reflowable?.controller?.decorations = persistentMapOf("annotations" to reflow)
            val fixedDecorations = decorations.mapNotNull { decoration ->
                val locator = (decoration.anchor as? ReaderAnchor.Publication)?.let { Locator.fromJSON(JSONObject(it.locator)) } ?: return@mapNotNull null
                val location = FixedWebDecorationLocation(locator) ?: return@mapNotNull null
                Decoration(Decoration.Id(decoration.id), location, if (decoration.underline) Decoration.Style.Underline(decoration.color) else Decoration.Style.Highlight(decoration.color))
            }.toPersistentList()
            fixed?.controller?.decorations = persistentMapOf("annotations" to fixedDecorations)
        }
        override suspend fun search(query: String, limit: Int): List<ReaderSearchMatch> = withContext(Dispatchers.IO) {
            if (query.isBlank()) return@withContext emptyList()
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
        override suspend fun text(entry: Int): String = text(publication, entry)
        override fun close() { if (!closed) { closed = true; publication.close() } }
    }
}

private fun ReaderStyle.preferences() = ReflowableWebPreferences(
    fontSize = fontSize / 16.0, lineHeight = lineHeight, minMargins = horizontalMargin,
    fontFamily = fontFamily?.let(::FontFamily), scroll = scroll,
    backgroundColor = Color(backgroundColor), textColor = Color(textColor),
    overridePublisherColors = dark || overridePublisherStyle, letterSpacing = letterSpacing.coerceAtLeast(0.0),
    paragraphSpacing = paragraphSpacing.coerceAtLeast(0.0),
)
