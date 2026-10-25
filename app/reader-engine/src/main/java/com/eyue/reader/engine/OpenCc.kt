package com.eyue.reader.engine

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * 简繁字典，按 OpenCC 的词表编译成 JS 侧可以按首字索引的 JSON。
 *
 * 只保留**等长**映射：换字会改变文本长度，而阅读位置、CFI、批注全部依赖字符偏移。
 * 牺牲「一个词换成一个更长的词」这类条目，换来的偏移稳定比多认几个词重要。
 */
internal class OpenCc(private val context: Context) {
    fun json(prefix: String): String = synchronized(cache) { cache.getOrPut(prefix) {
        val entries = HashMap<String, String>()
        listOf("Characters", "Phrases").forEach { suffix ->
                context.assets.open("opencc/$prefix$suffix.txt").bufferedReader().useLines { lines ->
                    lines.filter { it.isNotBlank() && !it.startsWith('#') }.forEach { line ->
                        val parts = line.split('\t', limit = 2)
                        if (parts.size != 2) return@forEach
                        val source = parts[0]
                        val replacement = parts[1].substringBefore(' ')
                        if (source.isNotEmpty() && source.length == replacement.length) entries[source] = replacement
                    }
                }
        }
        val grouped = entries.entries.groupBy({ it.key.first() }, { it.key to it.value })
        JSONObject().also { json ->
            grouped.forEach { (first, values) ->
                json.put(first.toString(), JSONArray().also { array ->
                    // 长词优先，否则「干」会先于「干净」命中。
                    values.sortedByDescending { it.first.length }.forEach { pair ->
                        array.put(JSONArray().put(pair.first).put(pair.second))
                    }
                })
            }
        }.toString()
    } }

    companion object {
        // Dictionaries depend only on APK assets. Share compiled strings across sessions, and
        // serialize the first compilation so IO warm-up and WebView requests do not do it twice.
        private val cache = mutableMapOf<String, String>()
    }
}
