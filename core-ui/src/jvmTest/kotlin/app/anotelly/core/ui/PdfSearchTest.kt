package app.anotelly.core.ui

import app.anotelly.core.model.OutlineItem
import app.anotelly.core.model.PageSize
import app.anotelly.core.model.PdfPageText
import app.anotelly.core.model.PdfRef
import app.anotelly.core.model.Template
import app.anotelly.core.storage.JvmStore
import app.anotelly.core.storage.NotebookSession
import app.anotelly.core.ui.shell.findCount
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PdfSearchTest {
    private var now = 1_700_000_000_000L
    private val clock = { now++ }

    private fun TestScope.editor(pages: Int, pdfBacked: Boolean = false): EditorState {
        val store = JvmStore.open(null, clock)
        val id = store.createNotebook(
            "T", pageCount = pages, template = Template.Blank,
            pdf = if (pdfBacked) PdfRef("synthetic.pdf", pages) else null,
            pdfPageSizes = if (pdfBacked) List(pages) { PageSize.A4 } else null,
        )
        val session = NotebookSession(store, store.load(id), backgroundScope, StandardTestDispatcher(testScheduler), clock)
        return EditorState(session, backgroundScope).also { it.viewport.setViewSize(643f, 900f) }
    }

    private fun page(text: String) = PdfPageText(text, FloatArray(text.length * 4) { if (it % 4 == 0) (it / 4) * 6f else if (it % 4 == 2) (it / 4) * 6f + 6f else if (it % 4 == 1) 0f else 10f })

    private class FakeSource(val pages: List<String>, private val beforeRead: (Int) -> Unit = {}) : PdfTextSource {
        override fun open() = object : PdfTextReader {
            override val pageCount = pages.size
            override fun pageText(index: Int): PdfPageText {
                beforeRead(index)
                val text = pages[index]
                return PdfPageText(text, FloatArray(text.length * 4) { if (it % 4 == 2) 6f else if (it % 4 == 3) 10f else 0f })
            }
            override fun outline() = listOf(OutlineItem("One", 0, 0))
            override fun close() {}
        }
    }

    private fun TestScope.finish(e: EditorState, deadlineMs: Long = 10_000) {
        val end = System.currentTimeMillis() + deadlineMs
        while (e.pdfSearch.running && System.currentTimeMillis() < end) { testScheduler.runCurrent(); Thread.sleep(5) }
        testScheduler.runCurrent()
    }

    @Test fun findsMatchesAcrossPagesAndStepsThroughThem() = runTest {
        val e = editor(3, pdfBacked = true)
        e.pdfText = FakeSource(listOf("alpha beta", "nothing", "Beta again beta"))
        e.pdfSearch.query = "beta"
        e.pdfSearch.search()
        finish(e)
        assertEquals(3, e.pdfSearch.hits.size)
        e.pdfSearch.next(); e.pdfSearch.next()
        val first = e.pdfSearch.current
        e.pdfSearch.previous()
        assertTrue(e.pdfSearch.current != first)
        e.pdfSearch.clear()
        assertTrue(e.pdfSearch.hits.isEmpty())
    }

    @Test fun findNextSkipsADeletedPdfBackedNotebookPage() = runTest {
        val e = editor(3, pdfBacked = true)
        val reads = mutableListOf<Int>()
        e.pdfText = FakeSource(listOf("first match", "deleted match", "last match")) { reads += it }
        val (first, deleted, last) = e.pages.map { it.id }
        assertEquals(1, e.deletePages(listOf(deleted)))
        assertEquals(listOf(0, 2), e.pages.map { it.pdfPageIndex })

        val search = e.pdfSearch
        search.query = "match"
        search.search()
        finish(e, deadlineMs = 1_500)
        assertFalse(search.running, "The synthetic three-page search should finish")
        fun currentNotebookPage(): String? =
            search.hits.getOrNull(search.current)?.let(search::pageIndex)?.let { e.pages[it].id }

        assertEquals(first, currentNotebookPage())
        search.next()
        assertEquals(last, currentNotebookPage(),
            "Next must move to the last retained page, not source page index ${search.hits.getOrNull(search.current)?.pdfPage}")
        assertEquals(listOf(0, 2), search.hits.map { it.pdfPage })
        assertEquals(listOf(0, 2), reads, "Deleted PDF pages are not read, even from an unchanged source file")
        assertEquals("2 of 2", findCount(search))
        search.next()
        assertEquals(first, currentNotebookPage(), "Next wraps across retained pages only")
    }

    @Test fun findDropsBothPublishedAndInFlightHitsForDeletedPages() = runTest {
        val e = editor(3, pdfBacked = true)
        val (published, inFlight, retained) = e.pages.map { it.id }
        val started = CountDownLatch(1)
        val release = CountDownLatch(1)
        e.pdfText = FakeSource(listOf("first match", "in-flight match", "retained match")) { index ->
            if (index == 1) {
                started.countDown()
                check(release.await(1_500, TimeUnit.MILLISECONDS)) { "The test did not release the fake reader" }
            }
        }
        val search = e.pdfSearch
        search.query = "match"
        search.search()
        try {
            val deadline = System.currentTimeMillis() + 1_500
            while (started.count != 0L && System.currentTimeMillis() < deadline) {
                testScheduler.runCurrent()
                Thread.sleep(5)
            }
            assertEquals(0L, started.count, "The middle PDF lookup should be in flight")
            assertEquals(listOf(0), search.hits.map { it.pdfPage }, "The first hit was already published")
            assertEquals(2, e.deletePages(listOf(published, inFlight)))
        } finally {
            release.countDown()
        }
        finish(e, deadlineMs = 1_500)
        assertFalse(search.running)
        assertEquals(listOf(2), search.hits.map { it.pdfPage })
        assertEquals(retained, search.pageIndex(search.hits.single())?.let { e.pages[it].id })
        assertEquals("1 of 1", findCount(search))
    }

    @Test fun matchCaseAndWholeWordsNarrowTheResult() = runTest {
        val e = editor(1, pdfBacked = true)
        e.pdfText = FakeSource(listOf("Cat concat cat"))
        e.pdfSearch.query = "cat"
        e.pdfSearch.search(); finish(e)
        assertEquals(3, e.pdfSearch.hits.size)
        e.pdfSearch.wholeWords = true; e.pdfSearch.search(); finish(e)
        assertEquals(2, e.pdfSearch.hits.size)
        e.pdfSearch.matchCase = true; e.pdfSearch.search(); finish(e)
        assertEquals(1, e.pdfSearch.hits.size)
    }

    @Test fun aPdfWithoutTextSaysSo() = runTest {
        val e = editor(2, pdfBacked = true)
        e.pdfText = FakeSource(listOf("", ""))
        e.pdfSearch.query = "x"; e.pdfSearch.search(); finish(e)
        assertTrue(e.pdfSearch.noText)
        assertFalse(e.pdfSearch.hasHits)
    }

    @Test fun bookmarksToggleAndUndo() = runTest {
        val e = editor(3)
        val id = e.state.pages[1].id
        assertFalse(e.isBookmarked(id))
        e.addBookmark(id, "Mine")
        assertTrue(e.isBookmarked(id))
        assertEquals(listOf("Mine"), e.bookmarkRows().map { it.title })
        e.undo()
        assertFalse(e.isBookmarked(id))
        e.redo()
        e.removeBookmark(id)
        assertTrue(e.bookmarkRows().isEmpty())
    }
}
