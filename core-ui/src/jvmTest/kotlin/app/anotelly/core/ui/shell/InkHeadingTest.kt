package app.anotelly.core.ui.shell

import app.anotelly.core.model.*
import app.anotelly.core.model.oplog.Operation
import app.anotelly.core.ui.*
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlin.test.*

/** Handwriting in the outline (docs/features/links-and-outline.md): it stays with its ink through every change. */
class InkHeadingTest {
    private fun ink(id: String, x: Float, y: Float, start: Long = 0) = Stroke(id, BrushSpec("ballpoint", 0xFF000000.toInt(), 2f), StrokePoints.Builder().apply { for (i in 0..20) add(x + i, y + i % 7, .5f, timeMs = i * 8) }.build()).copy(startMs = start)
    private fun EditorState.outline() = state.headings().map { Triple(it.title, it.pageIndex, it.level) }

    @Test fun aHeadingFollowsItsInk() = runTest {
        val r = panelRig(); val e = r.editor; val (p, q) = e.pages.map { it.id }
        e.perform(listOf(Operation.AddStroke(p, ink("a", 40f, 60f, 100)), Operation.AddStroke(p, ink("b", 70f, 60f, 200)), Operation.AddStroke(p, ink("other", 40f, 300f, 300))))
        e.selection = Selection(p, setOf("a", "b")); assertNull(e.inkHeading()); e.setInkHeading("Cell\nbiology ", 1)
        assertEquals(listOf(Triple("Cell biology", 0, 0)), e.outline()); assertEquals(setOf("a", "b"), e.liveSelection()!!.strokeIds); assertTrue(e.state.drawnElements(p).isEmpty(), "it is never drawn or selected")
        val y = e.state.headings().single().y
        // Moving and recolouring give the ink new ids.
        e.transformSelection(Affine.translate(5f, 100f)); assertEquals(y + 100, e.state.headings().single().y, .1f); assertEquals("Cell biology", e.inkHeading()?.text)
        e.recolorSelection(0xFFCC0000.toInt()); assertEquals("Cell biology", e.inkHeading()?.text)
        e.undo(); e.undo(); assertEquals(y, e.state.headings().single().y, .1f); e.redo(); assertEquals(y + 100, e.state.headings().single().y, .1f); e.undo()
        // A copy of the whole heading is a heading; of half of it is not, and nothing is copied twice.
        e.selection = Selection(p, setOf("a", "b")); e.duplicateSelection(); assertEquals(2, e.outline().size); assertEquals(5, e.state.strokes(p).size); e.undo()
        e.selection = Selection(p, setOf("a")); e.duplicateSelection(); assertEquals(1, e.outline().size); e.undo()
        // To another page.
        e.selection = Selection(p, setOf("a", "b")); assertTrue(e.sendSelectionToPage(q, move = true)); assertEquals(listOf(Triple("Cell biology", 1, 0)), e.outline()); assertTrue(e.state.elements(p).isEmpty()); e.undo(); assertEquals(listOf(Triple("Cell biology", 0, 0)), e.outline())
        // Half of it erased: still there. All of it: gone for good, also after reopening, and back with Undo.
        e.perform(listOf(Operation.EraseStroke(p, "a"))); assertEquals(1, e.outline().size); e.perform(listOf(Operation.EraseStroke(p, "b"))); assertTrue(e.outline().isEmpty()); assertTrue(e.state.elements(p).isEmpty())
        e.undo(); e.undo(); assertEquals(1, e.outline().size)
        val id = e.notebookId; r.app.closeNotebook(); advanceUntilIdle(); r.app.openNotebook(id); advanceUntilIdle(); val again = r.app.editor!!
        assertEquals(listOf(Triple("Cell biology", 0, 0)), again.outline())
        again.selection = Selection(p, setOf("b")); again.setInkHeading("", null); assertTrue(again.outline().isEmpty()); again.undo(); assertEquals(1, again.outline().size)
        coroutineContext.cancelChildren()
    }

    @Test fun theEraserLeavesAHeadingOnThePieces() = runTest {
        val r = panelRig(); val e = r.editor; val p = r.page
        e.perform(listOf(Operation.AddStroke(p, ink("a", 40f, 60f)))); e.selection = Selection(p, setOf("a")); e.setInkHeading("One", 2)
        val pts = ink("a", 40f, 60f).points
        fun piece(id: String, from: Int, to: Int) = Stroke(id, BrushSpec("ballpoint", 0xFF000000.toInt(), 2f), StrokePoints.Builder().apply { for (i in from..to) add(pts.x(i), pts.y(i), .5f) }.build())
        e.perform(listOf(Operation.EraseStroke(p, "a"), Operation.AddStroke(p, piece("l", 0, 7)), Operation.AddStroke(p, piece("r", 12, 20))))
        assertEquals(setOf("l", "r"), e.state.elements(p).single().strokeIds!!.toSet()); assertEquals("One", e.outline().single().first)
        coroutineContext.cancelChildren()
    }

    @Test fun thePanelReadsTheInkAndTheWordsCanBeCorrected() = runTest {
        for (w in listOf(1200, 400)) {
            val r = panelRig(recognizer = FakeReader()); val e = r.editor; val p = r.page
            e.perform(listOf(Operation.AddStroke(p, ink("a", 40f, 260f)))); e.tools.tool = Tool.Lasso; e.selection = Selection(p, setOf("a"))
            showPanels(r, w, 860, sizesViewport = true) {
                r.shell.barPanel = "heading"; settle(); repeat(200) { if (disabled("Make heading")) { Thread.sleep(5); settle() } }
                assertNotNull(pane("Heading")); assertFalse(disabled("Make heading"), "the words were read")
                click("Title"); click("Make heading"); settle(); assertEquals(0, e.outline().single().third); assertTrue(e.outline().single().first.isNotBlank()); assertNull(pane("Heading"))
                r.shell.barPanel = "heading"; settle(); click("Remove heading"); settle(); assertTrue(e.outline().isEmpty())
            }
        }
        coroutineContext.cancelChildren()
    }
}
