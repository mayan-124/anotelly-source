package app.anotelly.core.ui

import app.anotelly.core.model.ElementKind
import app.anotelly.core.model.Rect
import app.anotelly.core.model.Template
import app.anotelly.core.storage.JvmStore
import app.anotelly.core.storage.NotebookSession
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Recall tape: selecting, its bar's actions, the eraser, the list, remove all, the hint. */
class RecallTapeTest {
    private var now = 1_700_000_000_000L
    private val clock = { now++ }

    private fun TestScope.editor(pages: Int = 1): EditorState {
        val store = JvmStore.open(null, clock)
        val id = store.createNotebook("T", template = Template.Blank)
        val e = EditorState(NotebookSession(store, store.load(id), backgroundScope, StandardTestDispatcher(testScheduler), clock), backgroundScope)
        repeat(pages - 1) { e.addPage(e.pages.size - 1) }
        return e
    }

    private fun EditorState.lay(p: String, l: Float, t: Float, r: Float, b: Float) =
        onPageTool(Tool.Tape, p, Rect(l, t, r, b), tap = false, r, b)

    private fun EditorState.tap(p: String, x: Float, y: Float) =
        onPageTool(Tool.Tape, p, Rect(x, y, x, y), tap = true, x, y)

    private fun EditorState.tapes(p: String) = elements(p).filter { it.type == ElementKind.Tape }

    @Test
    fun layingSelectsTheTapeAndTheFirstOneShowsTheHintOnce() = runTest {
        val e = editor()
        val p = e.pages[0].id
        var saved = 0
        e.onTapeHintShown = { saved++ }
        e.lay(p, 10f, 10f, 110f, 30f)
        val tape = e.tapes(p).single()
        assertEquals(TapeRef(p, tape.id), e.selectedTape)
        assertEquals(TAPE_FIRST_HINT, e.hint)
        assertEquals(1, saved)
        e.hint = null
        e.lay(p, 10f, 100f, 110f, 120f)
        assertNull(e.hint, "the hint is shown only once")
        assertEquals(1, saved)
        // Seen on an earlier run: never shown.
        val f = editor()
        f.tapeHintSeen = true
        f.lay(f.pages[0].id, 10f, 10f, 110f, 30f)
        assertNull(f.hint)
    }

    @Test
    fun tappingTapeLiftsAndSelectsItAndTappingElsewhereClosesTheBar() = runTest {
        val e = editor()
        val p = e.pages[0].id
        e.lay(p, 10f, 10f, 110f, 30f)
        val tape = e.tapes(p).single()
        e.selectedTape = null
        e.tap(p, 50f, 20f)
        assertEquals(tape.id, e.selectedTape?.id)
        assertTrue(tape.id in e.revealed)
        e.tap(p, 50f, 20f)
        assertFalse(tape.id in e.revealed)
        assertEquals(tape.id, e.selectedTapeElement()?.id)
        e.tap(p, 300f, 300f)
        assertNull(e.selectedTape)
    }

    @Test
    fun theBarRecoloursResizesAndDeletesWithUndoAndRedo() = runTest {
        val e = editor()
        val p = e.pages[0].id
        e.lay(p, 10f, 10f, 110f, 30f) // 100 long, 20 wide
        val tape = e.tapes(p).single()
        e.recolorTape(p, tape.id, TAPE_COLORS[2])
        assertEquals(TAPE_COLORS[2], e.tapes(p).single().color)
        e.undo()
        assertEquals(tape.color, e.tapes(p).single().color)
        e.redo()
        assertEquals(TAPE_COLORS[2], e.tapes(p).single().color)

        e.resizeTape(p, tape.id, 40f)
        val wide = e.tapes(p).single()
        assertEquals(40f, wide.h, 1e-4f)
        assertEquals(100f, wide.w, 1e-4f)
        assertEquals(tape.centerY, wide.centerY, 1e-4f, "kept centred")
        e.resizeTape(p, tape.id, 1000f)
        assertEquals(100f, e.tapes(p).single().h, 1e-4f, "capped at its length (100), not past it")
        assertEquals(100f, e.tapes(p).single().w, 1e-4f)
        e.resizeTape(p, tape.id, 0f)
        assertEquals(TAPE_MIN_WIDTH, e.tapes(p).single().tapeWidth, 1e-4f)
        e.undo(); e.undo()
        assertEquals(40f, e.tapes(p).single().h, 1e-4f)
        assertTrue(tapeWidthStep(20f, true) > 20f && tapeWidthStep(20f, false) < 20f)

        e.deleteTape(p, tape.id)
        assertTrue(e.tapes(p).isEmpty())
        assertNull(e.selectedTapeElement())
        e.undo()
        assertEquals(1, e.tapes(p).size)
        e.redo()
        assertTrue(e.tapes(p).isEmpty())
    }

    @Test
    fun theEraserRemovesTapeInBothModesAsOneStepUnlessTurnedOff() = runTest {
        val e = editor()
        val p = e.pages[0].id
        e.lay(p, 10f, 10f, 110f, 30f)
        e.lay(p, 10f, 200f, 110f, 220f)
        // Passing just outside the first tape, the eraser's radius still touches it.
        for (mode in EraserMode.entries) {
            e.beginErase()
            e.eraseAlong(p, 0f, 34f, 200f, 34f, radius = 5f, mode = mode)
            e.endErase()
            assertEquals(1, e.tapes(p).size, "$mode")
            e.undo()
            assertEquals(2, e.tapes(p).size)
        }
        // Not touching: nothing.
        e.eraseAlong(p, 0f, 100f, 200f, 100f, radius = 5f)
        assertEquals(2, e.tapes(p).size)
        // Erase tape off: the eraser leaves tape alone.
        e.tools.eraseTape = false
        e.eraseAlong(p, 0f, 20f, 200f, 20f, radius = 5f)
        assertEquals(2, e.tapes(p).size)
    }

    @Test
    fun theListShowsHidesDeletesAndRemovesAllWithConfirmableCounts() = runTest {
        val e = editor(pages = 2)
        val p0 = e.pages[0].id
        val p1 = e.pages[1].id
        e.lay(p1, 10f, 10f, 110f, 30f)
        e.lay(p0, 10f, 10f, 110f, 30f)
        e.lay(p0, 10f, 50f, 110f, 70f)
        val rows = e.allTapes()
        assertEquals(listOf(0, 0, 1), rows.map { it.pageIndex }, "page order")
        e.setTapeLifted(rows[0].tape.id, true)
        assertTrue(e.allTapes()[0].lifted)
        e.setTapeLifted(rows[0].tape.id, false)
        assertFalse(e.allTapes()[0].lifted)

        assertEquals(2, e.removeAllTape(p0))
        assertEquals(1, e.allTapes().size)
        e.undo()
        assertEquals(3, e.allTapes().size, "one undo step brings back the page's tape")
        assertEquals(3, e.removeAllTape(null))
        assertTrue(e.allTapes().isEmpty())
        e.undo()
        assertEquals(3, e.allTapes().size)
        e.redo()
        assertTrue(e.allTapes().isEmpty())
        assertEquals(0, e.removeAllTape(null))
    }

    @Test
    fun eraserHitTestFollowsRotatedTape() {
        val t = app.anotelly.core.model.PageElement("t", ElementKind.Tape.id, 0f, 0f, 100f, 10f, rotation = (kotlin.math.PI / 2).toFloat())
        // Turned upright around its centre (50, 5): it now spans y -45..55 at x 45..55.
        assertTrue(touches(t, 50f, -40f, 1f))
        assertFalse(touches(t, 5f, 5f, 1f))
        assertTrue(touches(t, 58f, 0f, 4f))
    }
}
