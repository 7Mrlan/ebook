package com.eyue.reader.engine

import org.json.JSONObject
import org.json.JSONArray

/** Persisted at the business boundary; a renderer never has to reinterpret another format's offsets. */
sealed interface ReaderAnchor {
    data class Text(val absoluteOffset: Long, val chapter: Int, val offset: Int) : ReaderAnchor {
        init { require(absoluteOffset >= 0 && chapter >= 0 && offset >= 0) }
    }
    class Publication(locator: String, val originalSha256: String? = null) : ReaderAnchor {
        val locator: String = JSONObject(locator).also { require(it.optString("href").isNotBlank()) }.toString()
        override fun equals(other: Any?) = other is Publication && locator == other.locator && originalSha256 == other.originalSha256
        override fun hashCode() = 31 * locator.hashCode() + originalSha256.hashCode()
        override fun toString() = "Publication($locator, $originalSha256)"
    }
    data class Pdf(val page: Int, val x: Float = 0f, val y: Float = 0f, val zoom: Float = 1f, val rectangles: List<PageRectangle> = emptyList()) : ReaderAnchor {
        init { require(page >= 0 && x.isFinite() && y.isFinite() && zoom.isFinite() && zoom > 0) }
    }
    // An upgrade, restore, or malformed record must not destroy information it cannot interpret.
    data class Unknown(val raw: String) : ReaderAnchor

    fun encode(): String {
        if (this is Unknown) return raw
        return JSONObject().put("version", 1).apply {
            when (val anchor = this@ReaderAnchor) {
                is Text -> put("kind", "text").put("absoluteOffset", anchor.absoluteOffset)
                    .put("chapter", anchor.chapter).put("offset", anchor.offset)
                is Publication -> put("kind", "publication").put("locator", JSONObject(anchor.locator))
                    .put("originalSha256", anchor.originalSha256)
                is Pdf -> put("kind", "pdf").put("page", anchor.page).put("x", anchor.x)
                    .put("y", anchor.y).put("zoom", anchor.zoom).put("rectangles", JSONArray(anchor.rectangles.map {
                        JSONObject().put("page", it.page).put("left", it.left).put("top", it.top).put("right", it.right).put("bottom", it.bottom)
                    }))
                is Unknown -> Unit
            }
        }.toString()
    }

    companion object {
        fun decode(raw: String): ReaderAnchor = try {
            val json = JSONObject(raw)
            if (json.getInt("version") != 1) Unknown(raw) else when (json.getString("kind")) {
                "text" -> Text(json.getLong("absoluteOffset"), json.getInt("chapter"), json.getInt("offset"))
                "publication" -> Publication(json.getJSONObject("locator").toString(),
                    json.optString("originalSha256").takeIf { it.isNotBlank() && it != "null" })
                "pdf" -> Pdf(json.getInt("page"), json.optDouble("x", 0.0).toFloat(),
                    json.optDouble("y", 0.0).toFloat(), json.getDouble("zoom").toFloat(),
                    json.optJSONArray("rectangles")?.let { array -> (0 until array.length()).map { index ->
                        val rect = array.getJSONObject(index)
                        PageRectangle(rect.getInt("page"), rect.getDouble("left").toFloat(), rect.getDouble("top").toFloat(),
                            rect.getDouble("right").toFloat(), rect.getDouble("bottom").toFloat())
                    } }.orEmpty())
                else -> Unknown(raw)
            }
        } catch (_: Exception) { Unknown(raw) }
    }
}


data class PageRectangle(val page: Int, val left: Float, val top: Float, val right: Float, val bottom: Float) {
    init { require(page >= 0 && listOf(left, top, right, bottom).all { it.isFinite() } && right >= left && bottom >= top) }
}
