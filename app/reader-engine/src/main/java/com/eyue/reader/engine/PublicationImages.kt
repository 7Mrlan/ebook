@file:OptIn(org.readium.r2.shared.InternalReadiumApi::class)

package com.eyue.reader.engine

import android.graphics.BitmapFactory
import android.util.Log
import androidx.exifinterface.media.ExifInterface
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONObject
import org.jsoup.Jsoup
import org.jsoup.parser.Parser
import org.readium.r2.shared.util.AbsoluteUrl
import org.readium.r2.shared.util.Try
import org.readium.r2.shared.util.Url
import org.readium.r2.shared.util.data.Container
import org.readium.r2.shared.util.data.asInputStream
import org.readium.r2.shared.util.mediatype.MediaType
import org.readium.r2.shared.util.resource.Resource
import org.readium.r2.shared.util.resource.map
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap

/** Intrinsic geometry is enough to paginate; decoding the picture's pixels is not a readiness dependency. */
internal data class PublicationImageBounds(val width: Int, val height: Int)

/** Attribute-only edits keep the publisher's elements, CSS, text offsets and body CFIs unchanged. */
internal fun reservePublicationImage(tag: String, bounds: PublicationImageBounds): String {
    val image = Jsoup.parseBodyFragment(tag).selectFirst("img") ?: return tag
    val attributes: String = buildString {
        if (!image.hasAttr("decoding")) append(" decoding=\"async\"")
        if (!image.hasAttr("width") && !image.hasAttr("height") && !image.hasAttr("srcset") && bounds.width > 0 && bounds.height > 0)
            append(" width=\"${bounds.width}\" height=\"${bounds.height}\" data-eread-intrinsic=\"true\"")
    }
    val offset: Int = if (tag.endsWith("/>")) tag.length - 2 else tag.length - 1
    return tag.replaceRange(offset, offset, attributes)
}

/** Bounds belong to this immutable publication; no bitmap or whole-image byte array is retained. */
internal class PublicationImages {
    private val bounds: ConcurrentHashMap<Url, PublicationImageBounds> = ConcurrentHashMap()

    fun wrap(delegate: Container<Resource>, types: Map<Url, MediaType>, baseUrl: AbsoluteUrl?): Container<Resource> = object : Container<Resource> {
        override val entries: Set<Url> = delegate.entries
        override fun get(url: Url): Resource? {
            val resource: Resource = delegate[url] ?: return null
            val type: MediaType = types[url] ?: return resource
            if (!type.isHtml) return resource
            return resource.map { bytes -> withContext(Dispatchers.IO) {
                val charset = type.charset ?: Charsets.UTF_8
                val source: String = bytes.toString(charset)
                val work = currentCoroutineContext()
                val base: AbsoluteUrl = baseUrl ?: requireNotNull(AbsoluteUrl("https://readium_package/"))
                val document: AbsoluteUrl = base.resolve(url)
                val parsed = Parser.htmlParser().setTrackPosition(true).parseInput(source, document.toString())
                val documentBase: AbsoluteUrl = parsed.selectFirst("base[href]")?.attr("href")
                    ?.let { Url(it) }?.let(document::resolve) ?: document
                val prepared: String = parsed.select("img").asReversed().fold(source) { current, image ->
                    work.ensureActive()
                    val range = image.sourceRange()
                    if (!range.isTracked) return@fold current
                    val src: Url? = image.attr("src").takeIf { it.isNotBlank() }?.let { Url(it) }
                    val absolute: AbsoluteUrl? = src?.let(documentBase::resolve)
                    val href: Url? = absolute?.let { resolved ->
                        val relative: Url = base.relativize(resolved)
                        delegate.entries.firstOrNull { it.isEquivalent(relative) || it.isEquivalent(resolved) }
                    }
                    val size: PublicationImageBounds = if (image.hasAttr("width") || image.hasAttr("height") || image.hasAttr("srcset") || image.closest("picture") != null || href == null)
                        PublicationImageBounds(0, 0)
                    else bounds[href] ?: readBounds(delegate, href).also { bounds[href] = it }
                    current.replaceRange(range.start().pos(), range.end().pos(),
                        reservePublicationImage(source.substring(range.start().pos(), range.end().pos()), size))
                }
                Try.success(prepared.toByteArray(charset))
            } }
        }
        override fun close() { bounds.clear(); delegate.close() }
    }

    private fun readBounds(container: Container<Resource>, href: Url): PublicationImageBounds {
        val resource: Resource = container[href] ?: return PublicationImageBounds(0, 0)
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        try {
            resource.asInputStream().buffered(64 * 1024).use { input ->
                // BitmapFactory may absorb stream errors as a null decode; probe first so the
                // resource failure retains its URL and exception in our diagnostics.
                input.mark(1)
                if (input.read() < 0) return PublicationImageBounds(0, 0)
                input.reset()
                BitmapFactory.decodeStream(input, null, options)
            }
            if (options.outWidth <= 0 || options.outHeight <= 0) return PublicationImageBounds(0, 0)
            if (options.outMimeType in setOf("image/jpeg", "image/png", "image/webp", "image/heif", "image/heic", "image/avif")) {
                val exifResource: Resource = container[href] ?: return PublicationImageBounds(0, 0)
                val orientation: Int = exifResource.asInputStream().buffered(64 * 1024).use {
                    ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
                }
                // Browser intrinsic dimensions include EXIF rotation; encoded raster bounds alone
                // would reserve the opposite aspect ratio for portrait photographs.
                if (orientation in setOf(ExifInterface.ORIENTATION_ROTATE_90, ExifInterface.ORIENTATION_ROTATE_270,
                        ExifInterface.ORIENTATION_TRANSPOSE, ExifInterface.ORIENTATION_TRANSVERSE))
                    return PublicationImageBounds(options.outHeight, options.outWidth)
            }
        } catch (error: IOException) {
            // A failed metadata probe must retain the normal image request/error path; it must not
            // turn a recoverable missing picture into a book that cannot be opened at all.
            Log.w("ReaderImageBounds", JSONObject().put("event", "image_bounds_read_failed").put("resource", href.toString()).toString(), error)
            return PublicationImageBounds(0, 0)
        }
        return PublicationImageBounds(options.outWidth, options.outHeight)
    }
}
