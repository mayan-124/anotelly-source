package app.anotelly.core.model

import app.anotelly.core.model.oplog.Operation
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class PdfTextTest {
    /** Text laid out on lines: 10 units per char, 12 high, lines 14 apart; "\n" starts a new line. */
    private fun page(text: String): PdfPageText {
        val boxes = FloatArray(text.length * 4)
        var col = 0
        var row = 0
        for (i in text.indices) {
            if (text[i] == '\n') { boxes[4 * i] = Float.NaN; row++; col = 0; continue }
            boxes[4 * i] = col * 10f; boxes[4 * i + 1] = row * 14f; boxes[4 * i + 2] = col * 10f + 10f; boxes[4 * i + 3] = row * 14f + 12f
            col++
        }
        return PdfPageText(text, boxes)
    }

    @Test fun findsCaseInsensitiveMatchesInOrder() {
        val hits = PdfSearch.find(page("The cat and the CAT"), 3, "cat")
        assertEquals(2, hits.size)
        assertEquals(4, hits[0].start); assertEquals(7, hits[0].end)
        assertEquals(16, hits[1].start)
        assertEquals(3, hits[0].pdfPage)
        assertEquals(1, PdfSearch.find(page("The cat and the CAT"), 0, "cat", matchCase = true).size)
        assertEquals(0, PdfSearch.find(page("The CAT"), 0, "cat", matchCase = true).size)
    }

    @Test fun whitespaceMatchesAcrossLinesAndRunsOfSpaces() {
        val hits = PdfSearch.find(page("hello\nworld  again"), 0, "hello world")
        assertEquals(1, hits.size)
        // Two lines: two boxes.
        assertEquals(2, hits[0].rects.size)
        assertEquals(1, PdfSearch.find(page("a   b"), 0, "a b").size)
    }

    @Test fun wholeWordsSkipPartsOfWords() {
        val p = page("concatenate cat catalog cat.")
        assertEquals(4, PdfSearch.find(p, 0, "cat").size)
        assertEquals(2, PdfSearch.find(p, 0, "cat", wholeWords = true).size)
    }

    @Test fun emptyAndBlankQueriesMatchNothing() {
        assertTrue(PdfSearch.find(page("abc"), 0, "").isEmpty())
        assertTrue(PdfSearch.find(page("abc"), 0, "   ").isEmpty())
        assertTrue(PdfSearch.find(PdfPageText.Empty, 0, "a").isEmpty())
    }

    @Test fun rectsFollowTheMatch() {
        val hit = PdfSearch.find(page("one two"), 0, "two").single()
        val r = hit.rects.single()
        assertEquals(40f, r.left); assertEquals(70f, r.right)
        assertEquals(0f, r.top); assertEquals(12f, r.bottom)
    }

    @Test fun snippetShowsContext() {
        val long = "x".repeat(60) + " needle " + "y".repeat(60)
        val s = PdfSearch.find(page(long), 0, "needle").single().snippet
        assertTrue(s.startsWith("…") && s.endsWith("…") && "needle" in s)
        assertTrue(s.length < 80)
    }

    @Test fun manyMatchesAreCapped() {
        val hits = PdfSearch.find(page("a ".repeat(2000)), 0, "a")
        assertEquals(PdfSearch.MAX_HITS_PER_PAGE, hits.size)
    }

    @Test fun bookmarksAreListedInPageOrderAndNotDrawn() {
        val state = NotebookState(NotebookMeta("n", "t", 0, 0))
        state.apply(Operation.AddPage(PageInfo("p1", Template.Blank, 595f, 842f), 0))
        state.apply(Operation.AddPage(PageInfo("p2", Template.Blank, 595f, 842f), 1))
        state.apply(Operation.PutElement("p2", newBookmark("Chapter 2", 595f)))
        state.apply(Operation.PutElement("p1", newBookmark("Intro", 595f)))
        state.apply(Operation.PutElement("p1", PageElement("t", ElementKind.Text.id, 0f, 0f, 10f, 10f, text = "x")))
        assertEquals(listOf("Intro", "Chapter 2"), state.bookmarks().map { it.title })
        assertEquals(listOf("t"), state.drawnElements("p1").map { it.id })
    }

    @Test fun aCopyOfTheNotebookIsIndependent() {
        val state = NotebookState(NotebookMeta("n", "t", 0, 0))
        state.apply(Operation.AddPage(PageInfo("p1", Template.Blank, 595f, 842f), 0))
        state.apply(Operation.PutElement("p1", PageElement("t", ElementKind.Text.id, 0f, 0f, 10f, 10f, text = "x")))
        val c = state.copy()
        c.apply(Operation.PutElement("p1", PageElement("u", ElementKind.Text.id, 0f, 0f, 10f, 10f, text = "y")))
        assertEquals(1, state.elements("p1").size)
        assertEquals(2, c.elements("p1").size)
        assertNotEquals(state.elements("p1"), c.elements("p1"))
    }
}

class ExportOutlineTest {
    private fun state(): NotebookState {
        val s = NotebookState(NotebookMeta("n", "t", 0, 0))
        for (i in 0 until 4) s.apply(Operation.AddPage(PageInfo("p$i", Template.Blank, 595f, 842f, pdfPageIndex = i), i))
        return s
    }

    @Test fun sourceOutlineKeepsLevelsAndBookmarksComeLast() {
        val s = state()
        s.apply(Operation.PutElement("p3", newBookmark("My note", 595f)))
        val out = s.exportOutline(listOf(OutlineItem("Ch 1", 0, 0), OutlineItem("1.1", 1, 1), OutlineItem("Ch 2", 2, 0)))
        assertEquals(listOf("Ch 1", "1.1", "Ch 2", "Bookmarks", "My note"), out.map { it.title })
        assertEquals(listOf(0, 1, 0, 0, 1), out.map { it.level })
        assertEquals(listOf(0, 1, 2, 3, 3), out.map { it.pageIndex })
    }

    @Test fun deletedPagesAreDroppedAndLevelsStayValid() {
        val s = state()
        s.apply(Operation.DeletePage("p0"))
        val out = s.exportOutline(listOf(OutlineItem("Gone", 0, 0), OutlineItem("Child", 1, 1), OutlineItem("Deep", 2, 4)))
        assertEquals(listOf("Child", "Deep"), out.map { it.title })
        assertEquals(listOf(0, 1), out.map { it.level })
        assertEquals(0, out[0].pageIndex)
    }

    @Test fun bookmarksAloneAreTopLevel() {
        val s = state()
        s.apply(Operation.PutElement("p1", newBookmark("", 595f)))
        val out = s.exportOutline(emptyList())
        assertEquals(1, out.size)
        assertEquals("Page 2", out[0].title); assertEquals(0, out[0].level)
    }

    @Test fun noOutlineNoBookmarksIsEmpty() {
        assertTrue(state().exportOutline(emptyList()).isEmpty())
        assertTrue(state().exportOutline(listOf(OutlineItem("x", null, 0))).isEmpty())
    }
}
