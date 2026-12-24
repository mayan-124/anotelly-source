package app.anotelly.core.ui

import app.anotelly.core.model.ElementKind
import app.anotelly.core.model.Rect
import app.anotelly.core.model.Template
import app.anotelly.core.storage.JvmStore
import app.anotelly.core.storage.NotebookSession
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class TapeTest {
    private var now = 1_700_000_000_000L
    private val clock = { now++ }

    @Test
    fun tapeIsLaidLiftedAndSavedHiddenAreasCoverInRecallMode() = runTest {
        val store = JvmStore.open(null, clock)
        val id = store.createNotebook("T", template = Template.Lined)
        val session = NotebookSession(store, store.load(id), backgroundScope, StandardTestDispatcher(testScheduler), clock)
        val e = EditorState(session, backgroundScope)
        val p = e.pages[0].id

        e.onPageTool(Tool.Tape, p, Rect(10f, 10f, 12f, 12f), tap = false, 12f, 12f)
        assertEquals(0, e.elements(p).size, "a sliver is ignored")
        e.onPageTool(Tool.Tape, p, Rect(10f, 10f, 110f, 30f), tap = false, 110f, 30f)
        val tape = e.elements(p).single()
        assertEquals(ElementKind.Tape, tape.type)
        assertEquals(e.tools.tapeColor, tape.color)

        e.onPageTool(Tool.Tape, p, Rect(50f, 20f, 50f, 20f), tap = true, 50f, 20f)
        assertTrue(tape.id in e.revealed)
        e.onPageTool(Tool.Tape, p, Rect(50f, 20f, 50f, 20f), tap = true, 50f, 20f)
        assertFalse(tape.id in e.revealed)

        e.tools.tapeHides = true
        e.onPageTool(Tool.Tape, p, Rect(200f, 200f, 300f, 260f), tap = false, 0f, 0f)
        val mask = e.elements(p).last()
        assertEquals(ElementKind.Mask, mask.type)
        assertFalse(e.toggleRevealAt(p, 250f, 230f), "hidden areas only toggle in recall mode")
        e.recallMode = true
        assertTrue(e.toggleRevealAt(p, 250f, 230f))

        // Lasso picks up elements too, and moving them is one undo step.
        e.selectInLasso(p, floatArrayOf(0f, 0f, 400f, 0f, 400f, 400f, 0f, 400f))
        assertEquals(setOf(tape.id, mask.id), e.selection!!.elementIds)
        e.transformSelection(app.anotelly.core.model.Affine.translate(5f, 0f))
        assertEquals(15f, e.state.element(p, tape.id)!!.x, 1e-4f)
        e.undo()
        assertEquals(10f, e.state.element(p, tape.id)!!.x, 1e-4f)

        e.removeAll(p, ElementKind.Tape)
        assertEquals(listOf(ElementKind.Mask), e.elements(p).map { it.type })
        e.session.close()
        assertEquals(e.elements(p), store.load(id).state.elements(p))
    }
}
