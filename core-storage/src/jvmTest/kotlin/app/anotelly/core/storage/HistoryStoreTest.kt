package app.anotelly.core.storage

import app.anotelly.core.model.BrushSpec
import app.anotelly.core.model.Stroke
import app.anotelly.core.model.StrokePoints
import app.anotelly.core.model.oplog.HistoryAction
import app.anotelly.core.model.oplog.HistoryKind
import app.anotelly.core.model.oplog.Operation
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The undo history lives in the operation log as marks: written by the session, read back by the store. */
class HistoryStoreTest {
    private var now = 1_700_000_000_000L
    private val clock = { now++ }

    private fun stroke(id: String) = Stroke(
        id, BrushSpec("pen", -16777216, 2f),
        StrokePoints.Builder().apply { for (i in 0..5) add(i.toFloat(), 1f, 0.5f, timeMs = i) }.build(),
    )

    private fun mark(action: HistoryAction, label: String, count: Int, inverse: List<Operation> = emptyList()) =
        Operation.HistoryMark(action, HistoryKind.Stroke, label, count, inverse)

    @Test
    fun marksWrittenBySessionsComeBackAfterClosingAndReopening() = runTest {
        val store = JvmStore.open(null, clock)
        val id = store.createNotebook("T")
        val page = store.load(id).state.pages.single().id
        val session = NotebookSession(store, store.load(id), backgroundScope, StandardTestDispatcher(testScheduler), clock)
        for (n in listOf("a", "b", "c")) {
            val rec = session.applyRecording(listOf(Operation.AddStroke(page, stroke(n))))
            session.recordHistory(mark(HistoryAction.Step, "Stroke $n", rec.applied.size, rec.inverse))
        }
        // Undo "c": the inverse operations are logged, then the mark.
        val undone = session.apply(listOf(Operation.EraseStroke(page, "c")))
        session.recordHistory(mark(HistoryAction.Undo, "Stroke c", undone.size))
        session.close()

        val history = store.loadHistory(id, 100)
        assertEquals(listOf("Stroke a", "Stroke b"), history.undo.map { it.label })
        assertEquals(listOf("Stroke c"), history.redo.map { it.label })
        assertEquals(listOf<Operation>(Operation.AddStroke(page, stroke("c"))), history.redo.single().forward.map { (it as Operation.AddStroke).copy(stroke = stroke("c")) })
        assertEquals(listOf<Operation>(Operation.EraseStroke(page, "c")), history.redo.single().inverse)
        // The marks changed nothing on the page: it is just a, b.
        assertEquals(listOf("a", "b"), store.load(id).state.strokes(page).map { it.id })
    }

    @Test
    fun anOldNotebookWithoutMarksHasNoHistory() {
        val store = JvmStore.open(null, clock)
        val id = store.createNotebook("T")
        val page = store.load(id).state.pages.single().id
        store.append(id, listOf(Operation.AddStroke(page, stroke("a"))))
        val h = store.loadHistory(id, 100)
        assertEquals(0, h.undo.size + h.redo.size)
    }

    @Test
    fun theStoreReadsFurtherBackWhenAnUndoPointsBeforeTheFirstRowsItReads() {
        val store = JvmStore.open(null, clock)
        val id = store.createNotebook("T")
        val page = store.load(id).state.pages.single().id
        store.append(id, listOf(Operation.AddStroke(page, stroke("first")), mark(HistoryAction.Step, "First", 1)))
        // Lots of undo/redo of another step, so "First" is far from the end of the log.
        store.append(id, listOf(Operation.AddStroke(page, stroke("x")), mark(HistoryAction.Step, "X", 1, listOf(Operation.EraseStroke(page, "x")))))
        repeat(150) {
            store.append(id, listOf(Operation.EraseStroke(page, "x"), mark(HistoryAction.Undo, "X", 1)))
            store.append(id, listOf(Operation.AddStroke(page, stroke("x")), mark(HistoryAction.Redo, "X", 1)))
        }
        // Undo X and then First.
        store.append(id, listOf(Operation.EraseStroke(page, "x"), mark(HistoryAction.Undo, "X", 1)))
        store.append(id, listOf(Operation.EraseStroke(page, "first"), mark(HistoryAction.Undo, "First", 1)))
        val h = store.loadHistory(id, 5)
        assertEquals(emptyList(), h.undo.map { it.label })
        assertEquals(listOf("X", "First"), h.redo.map { it.label })
        assertTrue(!h.incomplete)
    }
}
