package app.anotelly.core.model

import app.anotelly.core.model.oplog.Inverses
import app.anotelly.core.model.oplog.MetaKeys
import app.anotelly.core.model.oplog.Operation
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals

class InversesTest {
    private val random = Random(11)

    private fun state(): NotebookState {
        val s = NotebookState(TestData.meta())
        s.apply(Operation.AddPage(PageInfo("p1", Template.Lined, 595f, 842f), 0))
        s.apply(Operation.AddPage(PageInfo("p2", Template.Grid, 595f, 842f), 1))
        s.apply(Operation.AddPage(PageInfo("p3", Template.Blank, 595f, 842f), 2))
        repeat(3) { s.apply(Operation.AddStroke("p1", TestData.stroke(random))) }
        repeat(2) { s.apply(Operation.AddStroke("p2", TestData.stroke(random))) }
        return s
    }

    private fun snapshot(s: NotebookState) = Triple(s.meta, s.pages.toList(), s.pages.associate { it.id to s.strokes(it.id).map { st -> st.id }.toSet() })

    private fun assertUndoes(op: Operation) {
        val s = state()
        val before = snapshot(s)
        val inverse = Inverses.of(s, op)
        s.apply(op)
        inverse.forEach { s.apply(it) }
        assertEquals(before, snapshot(s), "undo of $op")
    }

    @Test
    fun everyOperationIsUndone() {
        val s = state()
        assertUndoes(Operation.AddStroke("p3", TestData.stroke(random)))
        assertUndoes(Operation.EraseStroke("p1", s.strokes("p1")[1].id))
        assertUndoes(Operation.AddPage(PageInfo("new", Template.Dotted, 100f, 100f), 1))
        assertUndoes(Operation.DeletePage("p2"))
        assertUndoes(Operation.MovePage("p1", 2))
        assertUndoes(Operation.SetPageTemplate("p3", Template.Dotted))
        assertUndoes(Operation.EditMeta(MetaKeys.TITLE, "Other"))
        assertUndoes(Operation.EditMeta(MetaKeys.DEFAULT_TEMPLATE, "grid"))
        assertUndoes(Operation.EditMeta(MetaKeys.FOLDER, "f9"))
    }

    @Test
    fun deletedPageComesBackWithItsStrokesInPlace() {
        val s = state()
        val strokes = s.strokes("p2")
        val inverse = Inverses.of(s, Operation.DeletePage("p2"))
        s.apply(Operation.DeletePage("p2"))
        inverse.forEach { s.apply(it) }
        assertEquals(listOf("p1", "p2", "p3"), s.pages.map { it.id })
        assertEquals(strokes, s.strokes("p2"))
    }
}
