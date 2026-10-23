@file:OptIn(org.readium.r2.shared.InternalReadiumApi::class)

package com.eyue.reader.engine

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.readium.r2.shared.publication.Layout
import org.readium.r2.shared.publication.Link
import org.readium.r2.shared.publication.Locator
import org.readium.r2.shared.publication.services.PositionsService
import org.readium.r2.shared.util.mediatype.MediaType
import java.io.File
import java.util.zip.ZipFile
import kotlin.math.ceil
import kotlin.math.max

/**
 * Whole-book position index built from the archive directory alone.
 *
 * The toolkit asks for every position before it can create a navigator state, and its own EPUB
 * service walks the spine through the session container to measure each resource. On a serialized
 * novel with a thousand chapters that walk is long enough to wedge an import or the first frame,
 * so lengths come from the ZIP central directory instead: one position per 1024 bytes, the
 * granularity the toolkit documents, without decoding any text.
 *
 * Nothing is persisted. The scan costs a few milliseconds and a stored index would have to be
 * invalidated against every source rewrite, which is a worse trade than recomputing it.
 */
internal class ArchivePositionIndex(
    private val source: File,
    private val readingOrder: List<Link>,
    private val layout: Layout?,
) : PositionsService {
    /** The navigator asks when it is created and again when it restores a location. */
    @Volatile private var loaded: List<List<Locator>>? = null

    override suspend fun positionsByReadingOrder(): List<List<Locator>> {
        loaded?.let { return it }
        return withContext(Dispatchers.IO) { build() }.also { loaded = it }
    }

    private fun build(): List<List<Locator>> {
        if (readingOrder.isEmpty()) return emptyList()
        val fixed = layout == Layout.FIXED
        val lengths = if (fixed) emptyMap() else archiveLengths()
        val counts = readingOrder.map { link ->
            if (fixed) 1 else positionsIn(lengths[spinePath(link, lengths.keys)])
        }
        val total = counts.sum().coerceAtLeast(1)
        var consumed = 0
        return readingOrder.mapIndexed { index, link ->
            val count = counts[index]
            List(count) { offset ->
                val position = consumed + offset
                Locator(
                    href = link.url(),
                    mediaType = link.mediaType ?: MediaType.XHTML,
                    title = link.title,
                    locations = Locator.Locations(
                        progression = if (count <= 1) 0.0 else offset.toDouble() / count,
                        totalProgression = position.toDouble() / total,
                        position = position + 1,
                    ),
                )
            }.also { consumed += count }
        }
    }

    private fun positionsIn(length: Long?): Int =
        if (length == null || length <= 0) 1 else max(1, ceil(length.toDouble() / POSITION_BYTES).toInt())

    /** A missing or streamed archive entry keeps one position so the index stays monotonic. */
    private fun archiveLengths(): Map<String, Long> = runCatching {
        ZipFile(source).use { zip ->
            buildMap {
                val entries = zip.entries()
                while (entries.hasMoreElements()) {
                    val entry = entries.nextElement()
                    if (!entry.isDirectory) put(entry.name, entry.size)
                }
            }
        }
    }.getOrDefault(emptyMap())

    /** Spine hrefs are publication-relative, which is exactly the archive entry path. */
    private fun spinePath(link: Link, names: Set<String>): String {
        val path = link.url().toString().substringBefore('#').substringBefore('?').removePrefix("/")
        if (path in names) return path
        return runCatching { java.net.URLDecoder.decode(path, "UTF-8") }.getOrDefault(path)
    }

    override fun close() {}

    private companion object {
        const val POSITION_BYTES = 1024.0
    }
}
