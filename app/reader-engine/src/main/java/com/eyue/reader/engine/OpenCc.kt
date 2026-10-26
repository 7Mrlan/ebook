package com.eyue.reader.engine

import android.content.Context

/**
 * 简繁字典，构建阶段已按首个 UTF-16 code unit 编译成 JS 可直接使用的 JSON。
 *
 * 只保留**等长**映射：换字会改变文本长度，而阅读位置、CFI、批注全部依赖字符偏移。
 * 牺牲「一个词换成一个更长的词」这类条目，换来的偏移稳定比多认几个词重要。
 */
internal class OpenCc(private val context: Context) {
    fun json(prefix: String): String {
        require(prefix == "ST" || prefix == "TS")
        return synchronized(cache) {
            cache.getOrPut(prefix) {
                context.assets.open("opencc/compiled/$prefix.json").bufferedReader().use { it.readText() }
            }
        }
    }

    companion object {
        // APK assets are immutable for the process lifetime. Prefix validation bounds this
        // process cache to two strings; synchronization coalesces warm-up and HTTP reads.
        private val cache = mutableMapOf<String, String>()
    }
}
