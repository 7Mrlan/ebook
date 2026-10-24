package com.eyue.reader.engine

import android.content.Context
import java.io.IOException

/** Coverage is independent of the active conversion, so a font URL always serves immutable glyphs. */
internal class FontCharacterCoverage(context: Context) {
    private val data: String = context.assets.open("eread/font-character-variants.tsv").bufferedReader().use {
        it.readText().replace("\r\n", "\n")
    }.also { if (!it.lineSequence().first().matches(Regex("# source-sha256=[a-f0-9]{64}")))
        throw IOException("Reader font coverage asset has no valid identity") }
    val identity: String = fontDigest(data)
    private val variants: Map<Int, IntArray> = data.lineSequence().drop(1).filter(String::isNotBlank).associate { line ->
        val parts: List<String> = line.trim().split('\t')
        parts[0].toInt(16) to parts[1].split(',').map { it.toInt(16) }.toIntArray()
    }

    fun characters(source: String): IntArray {
        val covered: MutableSet<Int> = fontCharacters(source).toMutableSet()
        val pending: ArrayDeque<Int> = ArrayDeque(covered)
        while (pending.isNotEmpty()) {
            variants[pending.removeFirst()]?.forEach { point -> if (covered.add(point)) pending.addLast(point) }
        }
        return covered.sorted().toIntArray()
    }
}
