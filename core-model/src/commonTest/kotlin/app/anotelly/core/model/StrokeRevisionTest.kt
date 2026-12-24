package app.anotelly.core.model

import app.anotelly.core.model.oplog.Operation
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class StrokeRevisionTest {
    @Test fun everyChangeOfAPagesInkIsCounted() {
        val state = NotebookState(TestData.meta())
        val page = PageInfo("p", Template.Blank, 595f, 842f)
        val random = Random(76)
        val a = TestData.stroke(random, 4)
        val b = TestData.stroke(random, 4)
        val c = TestData.stroke(random, 4)
        state.restorePage(page, listOf(a))
        assertEquals(0L, state.strokeRevision(page.id))
        assertTrue(state.apply(Operation.AddStroke(page.id, b, index = 1)))
        assertTrue(state.apply(Operation.AddStroke(page.id, c, index = 0)))
        assertEquals(listOf(c.id, a.id, b.id), state.strokes(page.id).map { it.id })
        assertTrue(state.apply(Operation.EraseStroke(page.id, b.id)))
        assertTrue(state.apply(Operation.SetPageSize(page.id, 610f, 850f)))
        assertEquals(4L, state.strokeRevision(page.id))
        assertTrue(state.apply(Operation.DeletePage(page.id)))
        assertTrue(state.apply(Operation.AddPage(page, 0)))
        assertEquals(5L, state.strokeRevision(page.id))
    }
}
