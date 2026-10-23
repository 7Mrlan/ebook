package com.eyue.reader.engine

import org.junit.Assert.*
import org.junit.Test

class ReaderAnchorTest {
    @Test fun formatSpecificPositionsRoundTripWithoutLosingPrecision() {
        val positions = listOf(
            ReaderAnchor.Text(4_000_000_000L, 42, 318),
            ReaderAnchor.Pdf(120, 23.25f, 107.5f, 2.75f, listOf(PageRectangle(120, 1f, 2f, 30f, 40f))),
            ReaderAnchor.Publication("""{"href":"章节/一.xhtml","locations":{"progression":0.25}}""", "ab".repeat(32))
        )
        positions.forEach { assertEquals(it, ReaderAnchor.decode(it.encode())) }
    }
    @Test fun futureVersionsArePreservedWithoutInventingAPosition() {
        val raw = """{"version":8,"kind":"future","location":{"x":3}}"""
        val parsed = ReaderAnchor.decode(raw)
        assertTrue(parsed is ReaderAnchor.Unknown)
        assertEquals(raw, parsed.encode())
    }
    @Test fun corruptLocationIsRetainedAsUnresolved() {
        val raw = """{"version":1,"kind":"pdf","page":-1,"zoom":0}"""
        assertEquals(raw, ReaderAnchor.decode(raw).encode())
        assertTrue(ReaderAnchor.decode(raw) is ReaderAnchor.Unknown)
    }
}
