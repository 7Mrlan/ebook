package com.eyue.reader.data

import com.eyue.reader.engine.ReaderAnchor
import com.eyue.reader.engine.PublicationTextPatch
import org.json.JSONObject

/** A new identity is granted only to unchanged resources or exactly mapped original quotes. */
internal object PublicationEditMigration {
    data class Fingerprint(val length: Int, val hash: Int, val hash2: Int, val prefix: IntArray)
    fun fingerprint(text: String): Fingerprint {
        val prefix = IntArray(text.length + 1)
        var hash = 0; var hash2 = 0x811c9dc5.toInt()
        text.forEachIndexed { index, char ->
            prefix[index + 1] = prefix[index]
            if (!char.isWhitespace()) {
                prefix[index + 1]++
                hash = 31 * hash + char.code; hash2 = (hash2 xor char.code) * 0x01000193
            }
        }
        return Fingerprint(prefix.last(), hash, hash2, prefix)
    }
    fun point(href: String, text: String, offset: Int, template: ReaderAnchor.Publication, sha: String,
        fingerprint: Fingerprint = fingerprint(text)): ReaderAnchor.Publication {
        var start = offset.coerceIn(0, (text.length - 1).coerceAtLeast(0))
        if (start > 0 && start < text.length && text[start].isLowSurrogate() && text[start - 1].isHighSurrogate()) start--
        var end = minOf(text.length, start + 32)
        if (end < text.length && end > 0 && text[end].isLowSurrogate() && text[end - 1].isHighSurrogate()) end++
        val locator = JSONObject(template.locator).put("href", href)
        locator.remove("cfi")
        locator.remove("editingReadingAnchor")
        locator.put("text", JSONObject().put("highlight", text.substring(start, end))
            .put("before", text.substring(maxOf(0, start - 40), start))
            .put("after", text.substring(end, minOf(text.length, end + 40)))
            .put("sourceStart", start).put("sourceEnd", end).put("compactStart", fingerprint.prefix[start])
            .put("compactLength", fingerprint.length).put("compactHash", fingerprint.hash).put("compactHash2", fingerprint.hash2))
        return ReaderAnchor.Publication(locator.toString(), sha)
    }

    /** Reading points map even when the following quote overlaps an edit; annotations keep stricter range semantics. */
    fun reading(raw: String?, href: String, original: String, target: String, sha: String, oldSha: String,
        changes: List<PublicationTextPatch.TextEdit> = PublicationTextPatch.changes(original, target),
        fingerprint: Fingerprint = fingerprint(target)): Pair<String?, Boolean> {
        val anchor = raw?.let(ReaderAnchor::decode) as? ReaderAnchor.Publication ?: return raw to false
        if (anchor.originalSha256 != oldSha) return raw to false
        val locator = JSONObject(anchor.locator)
        if (locator.optString("href").substringBefore('#') != href)
            return ReaderAnchor.Publication(locator.toString(), sha).encode() to false
        val quote = locator.optJSONObject("text")
        val offset = quote?.optInt("sourceStart", -1) ?: -1
        val highlight = quote?.optString("highlight").orEmpty()
        if (offset in 0..original.length && highlight.isNotEmpty() && original.startsWith(highlight, offset)) {
            val mapped = mappedOffset(offset, changes)
            return point(href, target, mapped, anchor, sha, fingerprint).encode() to false
        }
        // An old CFI with no verifiable source point cannot be silently authorized for new text.
        locator.remove("cfi"); locator.remove("text"); locator.remove("editingReadingAnchor")
        return ReaderAnchor.Publication(locator.toString(), sha).encode() to !locator.has("editViewport")
    }

    fun migrate(raw: String?, href: String, original: String, target: String, sha: String,
        oldSha: String, changes: List<PublicationTextPatch.TextEdit> = PublicationTextPatch.changes(original, target),
        fingerprint: Fingerprint = fingerprint(target)): String? {
        val anchor = raw?.let(ReaderAnchor::decode) as? ReaderAnchor.Publication ?: return raw
        if (anchor.originalSha256 != oldSha) return raw
        val locator = JSONObject(anchor.locator)
        if (locator.optString("href").substringBefore('#') != href)
            return ReaderAnchor.Publication(locator.toString(), sha).encode()
        val quote = locator.optJSONObject("text") ?: return raw
        val value = quote.optString("highlight").takeIf { it.isNotEmpty() } ?: return raw
        val sourceStart = quote.optInt("sourceStart", -1)
        val from = if (sourceStart >= 0 && sourceStart <= original.length - value.length && original.startsWith(value, sourceStart)) sourceStart
            else original.indexOf(value).takeIf { it >= 0 && original.indexOf(value, it + 1) < 0 } ?: return raw
        if (changes.any { it.start < from + value.length && it.end > from || it.start == it.end && it.start > from && it.start < from + value.length }) return raw
        val shifted = mappedOffset(from, changes, afterInsertion = true)
        val mapped = point(href, target, shifted, anchor, sha, fingerprint)
        val mappedLocator = JSONObject(mapped.locator)
        mappedLocator.getJSONObject("text").put("highlight", value).put("sourceEnd", shifted + value.length)
            .put("after", target.substring(shifted + value.length, minOf(target.length, shifted + value.length + 40)))
        return ReaderAnchor.Publication(mappedLocator.toString(), sha).encode()
    }
    private fun mappedOffset(offset: Int, changes: List<PublicationTextPatch.TextEdit>, afterInsertion: Boolean = false): Int {
        var delta = 0
        for (edit in changes) {
            if (offset < edit.start) break
            if (edit.start == edit.end && offset == edit.start) return offset + delta + if (afterInsertion) edit.replacement.length else 0
            if (offset < edit.end) return edit.start + delta + minOf(offset - edit.start, edit.replacement.length)
            delta += edit.replacement.length - (edit.end - edit.start)
        }
        return offset + delta
    }

}
