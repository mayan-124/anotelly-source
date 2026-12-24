package app.anotelly.core.model

import app.anotelly.core.model.oplog.HistoryAction
import app.anotelly.core.model.oplog.HistoryKind
import app.anotelly.core.model.oplog.HistoryRebuild
import app.anotelly.core.model.oplog.OpLogCodec
import app.anotelly.core.model.oplog.OpLogEntry
import app.anotelly.core.model.oplog.Operation
import app.anotelly.core.model.oplog.StepLabels
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class HistoryTest {
    private val random = Random(5)
    private var counter = 0L
    private fun entry(op: Operation) = OpLogEntry("dev", ++counter, 1_000L + counter, op)

    private fun addStroke(page: String = "p1") = Operation.AddStroke(page, TestData.stroke(random, points = 8))

    /** The entries of one step the way the editor writes them: its operations, then the mark. */
    private fun step(label: String, vararg ops: Operation, inverse: List<Operation> = emptyList(), kind: HistoryKind = HistoryKind.Stroke): List<OpLogEntry> =
        ops.map(::entry) + entry(Operation.HistoryMark(HistoryAction.Step, kind, label, ops.size, inverse))

    private fun undo() = listOf(entry(Operation.EraseStroke("p1", "x")), entry(Operation.HistoryMark(HistoryAction.Undo, HistoryKind.Stroke, "s", 1)))
    private fun redo() = listOf(entry(addStroke()), entry(Operation.HistoryMark(HistoryAction.Redo, HistoryKind.Stroke, "s", 1)))

    @Test
    fun marksSurviveTheLogCodecWithTheirInverse() {
        val s = TestData.stroke(random)
        val mark = Operation.HistoryMark(
            HistoryAction.Step, HistoryKind.Erase, "Delete page 3", 4,
            listOf(Operation.AddStroke("p1", s), Operation.PutElement("p1", PageElement("e1", ElementKind.Tape.id, 1f, 2f, 3f, 4f)), Operation.DeletePage("p9")),
        )
        val back = OpLogCodec.decodeFrame(OpLogCodec.encodeFrame(entry(mark)))
        assertNotNull(back)
        assertEquals(mark, back.op)
        // Through a whole log, too.
        val log = OpLogCodec.decodeLog(OpLogCodec.encodeLog(listOf(entry(addStroke()), entry(mark))))
        assertFalse(log.damaged)
        assertEquals(mark, log.entries[1].op)
    }

    @Test
    fun aMarkChangesNothingOnThePage() {
        val s = NotebookState(TestData.meta())
        s.apply(Operation.AddPage(PageInfo("p1", Template.Lined, 595f, 842f), 0))
        assertFalse(s.apply(Operation.HistoryMark(HistoryAction.Step, HistoryKind.Stroke, "x", 1)))
        assertEquals(1, s.pages.size)
    }

    @Test
    fun stepsUndoAndRedoRebuildTheStacks() {
        val a = addStroke(); val b = addStroke(); val c = addStroke()
        val log = step("A", a) + step("B", b) + step("C", c) + undo() + undo() + redo()
        val r = HistoryRebuild.rebuild(log, 100)
        assertEquals(listOf("A", "B"), r.undo.map { it.label })
        assertEquals(listOf("C"), r.redo.map { it.label })
        assertEquals(listOf<Operation>(b), r.undo[1].forward)
        assertFalse(r.incomplete)
    }

    @Test
    fun aNewStepClearsRedoButNothingElseDoes() {
        val log = step("A", addStroke()) + step("B", addStroke()) + undo() +
            // An automatic change (a flashcard review) is logged without a mark.
            listOf(entry(Operation.EditMeta("title", "x")))
        val kept = HistoryRebuild.rebuild(log, 100)
        assertEquals(listOf("B"), kept.redo.map { it.label })
        val cleared = HistoryRebuild.rebuild(log + step("C", addStroke()), 100)
        assertEquals(emptyList(), cleared.redo)
        assertEquals(listOf("A", "C"), cleared.undo.map { it.label })
    }

    @Test
    fun theLimitKeepsTheNewestSteps() {
        val log = (1..10).flatMap { step("S$it", addStroke()) }
        val r = HistoryRebuild.rebuild(log, 4)
        assertEquals(listOf("S7", "S8", "S9", "S10"), r.undo.map { it.label })
    }

    @Test
    fun aClearMarkForgetsEverythingBeforeIt() {
        val log = step("A", addStroke()) + undo() + entry(Operation.HistoryMark(HistoryAction.Clear, HistoryKind.Other, "", 0)) + step("B", addStroke())
        val r = HistoryRebuild.rebuild(log, 100)
        assertEquals(listOf("B"), r.undo.map { it.label })
        assertEquals(emptyList(), r.redo)
        assertFalse(r.incomplete)
    }

    @Test
    fun aWindowThatStartsLateIsReportedAsIncomplete() {
        val log = step("A", addStroke(), addStroke()) + step("B", addStroke()) + undo() + undo()
        // Cut the first step's operations off: its mark is there, its operations are not.
        val cut = log.drop(1)
        assertTrue(HistoryRebuild.rebuild(cut, 100).incomplete)
        // An undo whose step lies before the window is incomplete too.
        assertTrue(HistoryRebuild.rebuild(log.drop(log.size - 4), 100).incomplete)
        assertFalse(HistoryRebuild.rebuild(log, 100).incomplete)
    }

    @Test
    fun aLogWithoutMarksHasNoHistory() {
        val r = HistoryRebuild.rebuild(listOf(entry(addStroke()), entry(addStroke())), 100)
        assertEquals(emptyList(), r.undo)
        assertEquals(emptyList(), r.redo)
    }

    @Test
    fun stepsAreNamedFromWhatTheyDo() {
        val s = NotebookState(TestData.meta())
        s.apply(Operation.AddPage(PageInfo("p1", Template.Lined, 595f, 842f), 0))
        s.apply(Operation.AddPage(PageInfo("p2", Template.Lined, 595f, 842f), 1))
        val st = TestData.stroke(random)
        s.apply(Operation.AddStroke("p1", st))
        fun d(vararg ops: Operation) = StepLabels.describe(s, ops.toList()).let { it.kind to it.label }
        assertEquals(HistoryKind.Stroke to "Stroke", d(Operation.AddStroke("p1", st)))
        assertEquals(HistoryKind.Erase to "Erase", d(Operation.EraseStroke("p1", st.id)))
        assertEquals(HistoryKind.Page to "Delete page 2", d(Operation.DeletePage("p2")))
        assertEquals(HistoryKind.Page to "Add page", d(Operation.AddPage(PageInfo("p3", Template.Lined, 1f, 1f), 2)))
        assertEquals(HistoryKind.Notebook to "Rename notebook", d(Operation.EditMeta("title", "T")))
        val tape = PageElement("e1", ElementKind.Tape.id, 0f, 0f, 10f, 10f)
        assertEquals(HistoryKind.Object to "Add tape", d(Operation.PutElement("p1", tape)))
        s.apply(Operation.PutElement("p1", tape))
        assertEquals(HistoryKind.Object to "Remove tape", d(Operation.RemoveElement("p1", "e1")))
        assertEquals(HistoryKind.Object to "Edit tape", d(Operation.PutElement("p1", tape.copy(x = 5f))))
        assertEquals(HistoryKind.Other to "Edit", d(Operation.EraseStroke("p1", st.id), Operation.AddStroke("p1", TestData.stroke(random))))
    }
}
