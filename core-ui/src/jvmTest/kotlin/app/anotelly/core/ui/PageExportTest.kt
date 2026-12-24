package app.anotelly.core.ui

import app.anotelly.core.model.*
import app.anotelly.core.model.oplog.Operation
import app.anotelly.core.storage.JvmStore
import kotlin.test.*

class PageExportTest {
    @Test fun typedColumnsFollowRowsRegardlessOfInsertionOrder() {
        val db = JvmStore.open(null) { 1L }
        val book = db.load(db.createNotebook("dummy")).state
        val page = book.pages.first()
        for ((label, x, y) in listOf(Triple("right", 300f, 10f), Triple("next", 10f, 50f), Triple("left", 10f, 12f))) {
            book.apply(Operation.PutElement(page.id, PageElement(label, ElementKind.Text.id,
                x, y, 100f, 20f, text = label)))
        }
        assertEquals("left right\nnext", book.exportPages(setOf(1)).reviewedText())
    }

    @Test fun printRangesClampAndCancellationStopsWork() {
        assertEquals(setOf(1, 4, 5), printSelection(5, listOf(0..0, 3..Int.MAX_VALUE)) { false })
        assertTrue(printSelection(5, listOf(20..23)) { false }.isEmpty())
        var calls = 0
        assertFailsWith<kotlinx.coroutines.CancellationException> {
            printSelection(100000, listOf(0..Int.MAX_VALUE)) { ++calls == 5 }
        }
        assertEquals(5, calls)
    }

    @Test fun invalidRangesAndDuplicates() {
        for (s in listOf("0", "4", "3-1", "-1", "1-", "1,,2", "1-2-3", "2-99999999999"))
            assertNull(pageSelection(s, 3), s)
        assertEquals(setOf(1, 2, 3), pageSelection("3, 1-2, 3", 3))
        assertEquals(setOf(1, 2, 3), pageSelection("", 3))
    }

    @Test fun reviewedTextLeavesSourceUntouched() {
        val db = JvmStore.open(null) { 1L }
        val original = db.load(db.createNotebook("dummy", pageCount = 3, template = Template.Blank)).state
        for ((i, page) in original.pages.withIndex()) original.apply(Operation.PutElement(page.id,
            PageElement("e$i", ElementKind.Text.id, 10f, 10f, 100f, 20f, text = "page ${i+1}")))
        val selected = original.exportPages(setOf(3,1))
        assertEquals("page 1\n\u000c\npage 3", selected.reviewedText())
        assertEquals(3, original.pages.size)
        assertTrue("page 2" in original.reviewedText())
    }
}
