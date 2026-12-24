package app.anotelly.core.ui

import app.anotelly.core.ink.recognition.InkSegmenter
import app.anotelly.core.ink.recognition.LineReading
import app.anotelly.core.ink.recognition.WordReading
import app.anotelly.core.model.Affine
import app.anotelly.core.model.BrushSpec
import app.anotelly.core.model.Stroke
import app.anotelly.core.model.StrokePoints
import app.anotelly.core.model.Template
import app.anotelly.core.model.oplog.HistoryKind
import app.anotelly.core.model.oplog.MetaKeys
import app.anotelly.core.model.oplog.Operation
import app.anotelly.core.storage.JvmStore
import app.anotelly.core.storage.NoteStore
import app.anotelly.core.storage.NotebookSession
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** Undo and redo: steps, jumping, saved history, and the edge cases around them. */
class HistoryTest {
    private var now = 1_700_000_000_000L
    private val clock = { now++ }

    private class Open(val store: NoteStore, val id: String, val editor: EditorState)

    private fun TestScope.create(pages: Int = 1): Pair<NoteStore, String> {
        val store = JvmStore.open(null, clock)
        return store to store.createNotebook("T", pageCount = pages, template = Template.Blank)
    }

    /** Opens notebook [id] the way the app does: the saved history comes back with it. */
    private fun TestScope.open(store: NoteStore, id: String, limit: Int = UndoHistory.DEFAULT_LIMIT): EditorState {
        val session = NotebookSession(store, store.load(id), backgroundScope, StandardTestDispatcher(testScheduler), clock)
        return EditorState(session, backgroundScope, store.loadHistory(id, limit), limit)
    }

    private suspend fun EditorState.close() = session.close()

    private fun line(id: String, x: Float, y: Float) = Stroke(
        id, BrushSpec("pen", 0xFF102030.toInt(), 1.5f),
        StrokePoints.Builder().apply { for (i in 0..20) add(x + i, y + if (i % 4 < 2) 0f else 10f, 0.5f, timeMs = i * 5) }.build(),
        startMs = 5000,
    )

    private fun EditorState.ids(page: String) = strokes(page).map { it.id }

    @Test
    fun everyStepIsListedWithAKindAndALabel() = runTest {
        val (store, id) = create()
        val e = open(store, id)
        val p = e.pages[0].id
        e.addStroke(p, line("a", 10f, 10f))
        e.addPage()
        e.beginErase(); e.eraseAlong(p, 12f, 10f, 12f, 12f, 4f, EraserMode.Stroke); e.endErase()
        assertEquals(listOf("Stroke", "Add page", "Erase"), e.undoSteps().map { it.label })
        assertEquals(listOf(HistoryKind.Stroke, HistoryKind.Page, HistoryKind.Erase), e.undoSteps().map { it.kind })
        assertEquals(3, e.undoCount)
    }

    @Test
    fun jumpingGoesBackAndForwardAndRedoStillWorks() = runTest {
        val (store, id) = create()
        val e = open(store, id)
        val p = e.pages[0].id
        for (n in listOf("a", "b", "c", "d")) e.addStroke(p, line(n, n[0].code.toFloat(), 10f))
        assertTrue(e.jumpTo(1)) // right after "a"
        assertEquals(listOf("a"), e.ids(p))
        assertEquals(1, e.undoCount)
        assertEquals(3, e.redoCount)
        assertTrue(e.jumpTo(3))
        assertEquals(listOf("a", "b", "c"), e.ids(p))
        assertTrue(e.jumpTo(0))
        assertEquals(emptyList(), e.ids(p))
        assertFalse(e.jumpTo(0), "already there")
        assertTrue(e.jumpTo(99), "past the end goes to the newest")
        assertEquals(listOf("a", "b", "c", "d"), e.ids(p))
        assertEquals(0, e.redoCount)
    }

    @Test
    fun historyComesBackWhenTheNotebookIsReopened() = runTest {
        val (store, id) = create()
        var e = open(store, id)
        val p = e.pages[0].id
        e.addStroke(p, line("a", 10f, 10f))
        e.addStroke(p, line("b", 40f, 10f))
        e.addStroke(p, line("c", 70f, 10f))
        e.undo() // "c" is undone before closing
        e.close()

        e = open(store, id)
        assertEquals(listOf("a", "b"), e.ids(p))
        assertEquals(listOf("Stroke", "Stroke"), e.undoSteps().map { it.label })
        assertEquals(1, e.redoCount)
        e.redo()
        assertEquals(listOf("a", "b", "c"), e.ids(p))
        e.undo(); e.undo()
        assertEquals(listOf("a"), e.ids(p))
        e.close()

        // And once more: the undo and redo made in the second session are saved too.
        e = open(store, id)
        assertEquals(listOf("a"), e.ids(p))
        assertEquals(1, e.undoCount)
        assertEquals(2, e.redoCount)
        e.redo(); e.redo()
        assertEquals(listOf("a", "b", "c"), e.ids(p))
    }

    @Test
    fun pageStepsAndEraserGesturesComeBackToo() = runTest {
        val (store, id) = create()
        var e = open(store, id)
        val first = e.pages[0].id
        e.addStroke(first, line("a", 10f, 10f))
        val idx = e.addPage()
        val second = e.pages[idx].id
        e.addStroke(second, line("b", 10f, 10f))
        e.deletePage(second)
        e.close()

        e = open(store, id)
        assertEquals(1, e.pages.size)
        assertEquals(listOf("Stroke", "Add page", "Stroke", "Delete page 2"), e.undoSteps().map { it.label })
        e.undo() // the page and its stroke come back
        assertEquals(listOf(first, second), e.pages.map { it.id })
        assertEquals(listOf("b"), e.ids(second))
        e.undo(); e.undo()
        assertEquals(1, e.pages.size)
        e.redo(); e.redo(); e.redo()
        assertEquals(1, e.pages.size)
        assertEquals(listOf("a"), e.ids(first))
    }

    @Test
    fun theLimitKeepsTheNewestStepsAndTheLogKeepsTheRest() = runTest {
        val (store, id) = create()
        var e = open(store, id, limit = 10)
        val p = e.pages[0].id
        repeat(25) { e.addStroke(p, line("s$it", it * 20f, 10f)) }
        assertEquals(10, e.undoCount)
        assertEquals(10, e.historyLimit)
        e.close()
        e = open(store, id, limit = 10)
        assertEquals(10, e.undoCount)
        repeat(10) { e.undo() }
        assertFalse(e.canUndo)
        assertEquals(15, e.strokes(p).size, "older steps cannot be undone, their strokes stay")
        e.close()
        // A longer limit finds the older steps again in the log.
        e = open(store, id, limit = 100)
        assertEquals(15, e.undoCount, "the 15 steps that are left before the 10 undone ones")
        assertEquals(10, e.redoCount)
    }

    @Test
    fun aNewActionClearsRedoAndAutomaticChangesNever() = runTest {
        val (store, id) = create()
        var e = open(store, id)
        val p = e.pages[0].id
        e.addStroke(p, line("a", 10f, 10f))
        e.addStroke(p, line("b", 40f, 10f))
        e.undo()
        assertTrue(e.canRedo)

        // Things the app does by itself: a flashcard review style edit without undo, a snapshot,
        // a write that changes nothing, a zoom.
        e.performWithoutUndo(listOf(Operation.EditMeta(MetaKeys.FAVORITE, "1")))
        e.session.snapshotNow()
        e.perform(listOf(Operation.EraseStroke(p, "nothing-here")))
        e.viewport.zoomBy(1.5f, 0f, 0f)
        e.requestRedraw()
        assertTrue(e.canRedo)
        assertEquals(1, e.redoCount)
        e.close()

        e = open(store, id)
        assertEquals(1, e.redoCount, "automatic changes did not clear the saved redo either")
        // The user's own new action clears redo, in memory and for good.
        e.addStroke(p, line("c", 70f, 10f))
        assertFalse(e.canRedo)
        e.close()
        e = open(store, id)
        assertEquals(0, e.redoCount)
        assertEquals(listOf("a", "c"), e.ids(p))
    }

    @Test
    fun anUndoneAndRedoneStepKeepsTheOrderOfTheOthers() = runTest {
        val (store, id) = create()
        val e = open(store, id)
        val p = e.pages[0].id
        e.addStroke(p, line("a", 10f, 10f))
        e.addStroke(p, line("b", 40f, 10f))
        e.addStroke(p, line("c", 70f, 10f))
        e.undo(); e.undo()
        e.redo()
        assertEquals(listOf("a", "b"), e.ids(p))
        assertEquals(listOf("Stroke"), e.redoSteps().map { it.label })
    }

    @Test
    fun undoAfterBeautifyShowsTheInkAgainEvenAfterReopening() = runTest {
        val (store, id) = create()
        var e = open(store, id)
        val p = e.pages[0].id
        e.addStroke(p, line("a", 100f, 100f))
        e.addStroke(p, line("b", 122f, 100f))
        val lines = InkSegmenter.segment(e.strokes(p)).map { l -> LineReading(l, l.words.map { WordReading(it, "hello", listOf("hello"), false) }) }
        e.applyInkText(p, typesetWords(lines, listOf(ReviewedWord("hello", listOf("hello"))), BeautifyFont.Regular, app.anotelly.core.ink.recognition.TypesetOptions(), "en-US"))
        assertEquals("Convert to text", e.undoSteps().last().label)
        assertEquals(HistoryKind.Text, e.undoSteps().last().kind)
        assertEquals(0, e.state.visibleStrokes(p).size)

        e.undo()
        assertEquals(2, e.state.visibleStrokes(p).size)
        assertEquals(0, e.elements(p).size)
        e.redo()
        assertEquals(0, e.state.visibleStrokes(p).size)
        e.undo()
        e.close()

        e = open(store, id)
        assertEquals(2, e.state.visibleStrokes(p).size)
        e.redo()
        assertEquals(0, e.state.visibleStrokes(p).size)
        assertEquals(1, e.elements(p).size)
        // Converting again after an undo clears the saved redo as any new step does.
        e.undo()
        assertTrue(e.canRedo)
        e.addStroke(p, line("z", 10f, 300f))
        assertFalse(e.canRedo)
    }

    @Test
    fun undoAfterErasingAndAfterAddingAndDeletingPages() = runTest {
        val (store, id) = create(pages = 2)
        val e = open(store, id)
        val (a, b) = e.pages.map { it.id }
        e.addStroke(a, line("a", 10f, 10f))
        e.addStroke(b, line("b", 10f, 10f))
        e.beginErase()
        e.eraseAlong(a, 12f, 10f, 12f, 12f, 4f, EraserMode.Stroke)
        e.eraseAlong(b, 12f, 10f, 12f, 12f, 4f, EraserMode.Stroke)
        e.endErase()
        assertEquals(0, e.strokes(a).size + e.strokes(b).size)
        e.undo() // one gesture, one step, both pages
        assertEquals(1, e.strokes(a).size)
        assertEquals(1, e.strokes(b).size)
        e.redo()

        val c = e.pages[e.addPage()].id
        e.addStroke(c, line("c", 10f, 10f))
        assertTrue(e.deletePage(b))
        assertTrue(e.deletePage(c))
        assertEquals(listOf(a), e.pages.map { it.id })
        e.undo(); e.undo()
        assertEquals(listOf(a, b, c), e.pages.map { it.id })
        assertEquals(listOf("c"), e.ids(c))
        // Undo everything down to a notebook without extra pages, then redo it all.
        e.jumpTo(0)
        assertEquals(listOf(a, b), e.pages.map { it.id })
        assertEquals(0, e.strokes(a).size + e.strokes(b).size)
        e.jumpTo(99)
        assertEquals(listOf(a), e.pages.map { it.id })
    }

    @Test
    fun undoWhileDraggingASelectionCancelsTheDragFirst() = runTest {
        val (store, id) = create()
        val e = open(store, id)
        val p = e.pages[0].id
        e.addStroke(p, line("a", 100f, 100f))
        e.addStroke(p, line("b", 100f, 200f))
        e.selection = Selection(p, setOf("a"))
        e.selectionPreview = Affine.translate(30f, 0f)
        e.gestures.down(0f, 0f) // starts a lasso: gestures are active
        assertTrue(e.gestures.active)
        // The first Undo only ends what is in progress; no step is undone.
        assertFalse(e.undo())
        assertFalse(e.gestures.active)
        assertEquals(2, e.undoCount)
        assertEquals(listOf("a", "b"), e.ids(p))
        // The next one undoes the last step as usual.
        assertTrue(e.undo())
        assertEquals(listOf("a"), e.ids(p))
    }

    @Test
    fun aLassoMoveIsOneNamedStepAndUndoPutsItBack() = runTest {
        val (store, id) = create()
        var e = open(store, id)
        val p = e.pages[0].id
        e.addStroke(p, line("a", 100f, 100f))
        val original = e.strokes(p).single().points.x(0)
        e.selection = Selection(p, setOf("a"))
        e.transformSelection(Affine.translate(50f, 20f))
        assertEquals("Move selection", e.undoSteps().last().label)
        assertEquals(HistoryKind.Move, e.undoSteps().last().kind)
        assertEquals(original + 50f, e.strokes(p).single().points.x(0))
        e.close()
        e = open(store, id)
        e.undo()
        assertEquals(original, e.strokes(p).single().points.x(0))
        assertTrue(e.selection == null || e.liveSelection() == null, "the selection does not point at the moved copy any more")
    }

    @Test
    fun historyIsNotMovedWhileAnEraserGestureIsInProgress() = runTest {
        val (store, id) = create()
        val e = open(store, id)
        val p = e.pages[0].id
        e.addStroke(p, line("a", 10f, 10f))
        e.addStroke(p, line("b", 100f, 10f))
        e.beginErase()
        e.eraseAlong(p, 12f, 10f, 12f, 12f, 4f, EraserMode.Stroke)
        assertFalse(e.undo(), "mid-gesture Undo does nothing")
        assertFalse(e.jumpTo(0))
        e.endErase()
        assertEquals(listOf("b"), e.ids(p))
        assertTrue(e.undo())
        assertEquals(listOf("a", "b"), e.ids(p))
    }

    @Test
    fun clearHistoryIsSavedWithTheNotebook() = runTest {
        val (store, id) = create()
        var e = open(store, id)
        val p = e.pages[0].id
        e.addStroke(p, line("a", 10f, 10f))
        e.addStroke(p, line("b", 40f, 10f))
        e.undo()
        e.clearHistory()
        assertFalse(e.canUndo || e.canRedo)
        assertEquals(listOf("a"), e.ids(p), "the page is untouched")
        e.addStroke(p, line("c", 70f, 10f))
        e.close()
        e = open(store, id)
        assertEquals(1, e.undoCount)
        assertEquals(0, e.redoCount)
    }

    @Test
    fun aTwoFingerTapUndoesAndAThreeFingerTapRedoes() = runTest {
        val (store, id) = create()
        val e = open(store, id)
        val p = e.pages[0].id
        e.addStroke(p, line("a", 10f, 10f))
        e.addStroke(p, line("b", 40f, 10f))
        e.fingerTap(2, e.stepsRecorded)
        assertEquals(listOf("a"), e.ids(p))
        assertEquals("Undid: Stroke", e.hint)
        e.fingerTap(3, e.stepsRecorded)
        assertEquals(listOf("a", "b"), e.ids(p))
        assertEquals("Redid: Stroke", e.hint)
        e.fingerTap(3, e.stepsRecorded)
        assertEquals("Nothing to redo", e.hint)

        // Each shortcut can be turned off.
        e.fingerTaps = FingerTapSettings(twoFingerUndo = false)
        e.fingerTap(2, e.stepsRecorded)
        assertEquals(listOf("a", "b"), e.ids(p))
        e.fingerTaps = FingerTapSettings(threeFingerRedo = false)
        e.fingerTap(2, e.stepsRecorded)
        e.fingerTap(3, e.stepsRecorded)
        assertEquals(listOf("a"), e.ids(p))
    }

    @Test
    fun aStepMadeByTheFingersOfTheTapIsTakenBackWithIt() = runTest {
        val (store, id) = create()
        val e = open(store, id)
        val p = e.pages[0].id
        e.addStroke(p, line("a", 10f, 10f))
        e.addStroke(p, line("b", 100f, 10f))
        val before = e.stepsRecorded
        // A finger that erases on touch removed "b" when it landed.
        e.beginErase(); e.eraseAlong(p, 102f, 10f, 102f, 12f, 4f, EraserMode.Stroke); e.endErase()
        assertEquals(listOf("a"), e.ids(p))
        e.fingerTap(2, before)
        // The erase the finger did and the step before it are both undone: "b" is gone, "a" stays.
        assertEquals(listOf("a"), e.ids(p))
        assertEquals(1, e.undoCount)
    }

    @Test
    fun anUndoneNotebookTitleAndPaperAreSteps() = runTest {
        val (store, id) = create()
        val e = open(store, id)
        e.perform(listOf(Operation.EditMeta(MetaKeys.TITLE, "Physics")))
        assertEquals("Rename notebook", e.undoSteps().single().label)
        e.undo()
        assertEquals("T", e.title)
        assertNotNull(e.redoSteps().singleOrNull())
    }
}
