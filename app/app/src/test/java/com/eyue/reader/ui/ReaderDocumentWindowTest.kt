package com.eyue.reader.ui

import com.eyue.reader.data.Chapter
import org.junit.Assert.*
import org.junit.Test

class ReaderDocumentWindowTest {
    private val originals = (0 until 30).map { Chapter(id = "chapter-$it", title = "Chapter $it") }
    private fun document() = ReaderDocument(List(30) { "" }, emptyList(), emptyList(),
        List(30) { null }, List(30) { emptyList() }, chapters = originals)
    private fun loaded(index: Int): ReaderLoadedChapter {
        val text = "Chapter $index: " + "正文".repeat(600)
        return ReaderLoadedChapter(originals[index].copy(characterCount = text.length), text,
            ReaderSourceStyles(text, emptyList()), listOf(ReaderTextPage(0, 800), ReaderTextPage(800, text.length)))
    }

    @Test fun visitingManyChaptersReleasesHeavyPayloadsButPreservesScrollItemBoundaries() {
        var document = document()
        val first = loaded(0)
        document = document.withLoadedChapter(0, first, originals, setOf(0, 1))
        for (index in 1 until 30) {
            document = document.withLoadedChapter(index, loaded(index), originals, setOf(index - 1, index, index + 1))
            assertTrue("UI must not keep all chapters evicted by the store", document.text.count { it.isNotEmpty() } <= 3)
            assertTrue(document.sourceStyles.count { it != null } <= 3)
        }
        assertEquals("", document.text[0])
        assertNull(document.sourceStyles[0])
        assertSame(originals[0], document.chapters[0])
        assertSame("Eviction must not collapse lazy-list item counts", first.blocks, document.scrollBlocks[0])
        assertEquals(setOf(28, 29), document.readyChapters)
    }

    @Test fun explicitVisibleOrInteractionPinsSurviveUntilTheyLeaveTheRetainedWindow() {
        var document = document().withLoadedChapter(0, loaded(0), originals, setOf(0))
        document = document.withLoadedChapter(20, loaded(20), originals, setOf(0, 19, 20, 21))
        assertTrue(document.text[0].isNotEmpty())
        document = document.withLoadedChapter(21, loaded(21), originals, setOf(20, 21, 22))
        assertEquals("", document.text[0])
        val reloaded = loaded(0)
        document = document.withLoadedChapter(0, reloaded, originals, setOf(0, 1))
        assertSame(reloaded.text, document.text[0])
        assertEquals(setOf(0), document.readyChapters)
        assertTrue(document.scrollBlocks[20].isNotEmpty())
    }
}
