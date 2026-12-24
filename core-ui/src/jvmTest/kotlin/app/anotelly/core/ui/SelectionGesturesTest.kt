package app.anotelly.core.ui

import app.anotelly.core.model.BrushSpec
import app.anotelly.core.model.PageElement
import app.anotelly.core.model.Stroke
import app.anotelly.core.model.StrokePoints
import app.anotelly.core.model.Template
import app.anotelly.core.model.oplog.Operation
import app.anotelly.core.storage.JvmStore
import app.anotelly.core.storage.NotebookSession
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SelectionGesturesTest {
    private var now = 1_700_000_000_000L
    private val clock = { now++ }

    private fun TestScope.editor(pages: Int = 3): EditorState {
        val store = JvmStore.open(null, clock)
        val id = store.createNotebook("T", pageCount = pages, template = Template.Blank)
        val session = NotebookSession(store, store.load(id), backgroundScope, StandardTestDispatcher(testScheduler), clock)
        return EditorState(session, backgroundScope).also { it.viewport.setViewSize(643f, 900f); it.tools.tool = Tool.Lasso; it.gestures.density = 1f }
    }

    private fun stroke(id: String, x: Float, y: Float) = Stroke(
        id, BrushSpec("pen", 0xFF102030.toInt(), 2f),
        StrokePoints.Builder().apply { for (i in 0..10) add(x + i, y, 0.5f, timeMs = i) }.build(),
    )

    private fun EditorState.sx(page: Int, x: Float) = viewport.pageToScreenX(page, x)
    private fun EditorState.sy(page: Int, y: Float) = viewport.pageToScreenY(page, y)
    private fun EditorState.tap(page: Int, x: Float, y: Float) { gestures.down(sx(page, x), sy(page, y)); gestures.up(sx(page, x), sy(page, y)) }
    private fun EditorState.drag(x0: Float, y0: Float, x1: Float, y1: Float) {
        gestures.down(x0, y0)
        val n = 5
        for (k in 1..n) gestures.move(x0 + (x1 - x0) * k / n, y0 + (y1 - y0) * k / n)
        gestures.up(x1, y1)
    }

    @Test fun lassoToolTapPicksTapsAgainAndEmptyClears() = runTest {
        val e = editor(); val p = e.pages[0].id
        e.addStroke(p, stroke("a", 50f, 50f)); e.addStroke(p, stroke("b", 50f, 150f))
        e.tap(0, 55f, 50f)
        assertEquals(setOf("a"), e.selection!!.strokeIds)
        e.tap(0, 55f, 150f) // another stroke replaces
        assertEquals(setOf("b"), e.selection!!.strokeIds)
        e.tap(0, 55f, 150f) // a tap inside the box on the selected stroke deselects it
        assertNull(e.selection)
        e.tap(0, 55f, 50f); e.tap(0, 300f, 400f)
        assertNull(e.selection)
    }

    @Test fun tapThenDragMovesWithoutDrawingALoop() = runTest {
        val e = editor(); val p = e.pages[0].id
        e.addStroke(p, stroke("a", 50f, 50f))
        e.tap(0, 55f, 50f)
        e.drag(e.sx(0, 55f), e.sy(0, 50f), e.sx(0, 95f), e.sy(0, 50f))
        assertEquals(90f, e.strokes(p).single().points.x(0), 1.5f)
    }

    @Test fun rectangleToolSelectsWithABox() = runTest {
        val e = editor(); val p = e.pages[0].id
        e.tools.selectPrefs = e.tools.selectPrefs.copy(shape = SelectShape.Rectangle, rectWhole = true)
        e.addStroke(p, stroke("a", 50f, 50f)); e.addStroke(p, stroke("b", 50f, 300f))
        e.drag(e.sx(0, 20f), e.sy(0, 20f), e.sx(0, 120f), e.sy(0, 90f))
        assertEquals(setOf("a"), e.selection!!.strokeIds)
        assertTrue(e.gestures.lasso.isEmpty())
    }

    @Test fun pasteHereOffersAtTheTapAndPastesThere() = runTest {
        val e = editor(); val p = e.pages[0].id
        e.addStroke(p, stroke("a", 50f, 50f))
        e.selection = Selection(p, setOf("a")); e.copySelection(); e.selection = null
        e.tap(1, 200f, 300f)
        val hint = assertNotNull(e.pasteHint)
        assertEquals(e.pages[1].id, hint.pageId)
        e.paste(hint.pageId, hint.x, hint.y)
        assertEquals(1, e.strokes(e.pages[1].id).size)
        assertEquals(202f, e.strokes(e.pages[1].id).single().points.x(0), 0.5f) // box left is 2 units (the pen width) left of the point
    }

    @Test fun lockedElementTapShowsTheChipAndNeverMoves() = runTest {
        val e = editor(); val p = e.pages[0].id
        e.perform(listOf(Operation.PutElement(p, PageElement("pic", "image", 100f, 100f, 80f, 80f, locked = true))))
        e.tap(0, 120f, 120f)
        assertNull(e.selection); assertEquals("pic", e.lockedHint?.elementId)
        e.drag(e.sx(0, 120f), e.sy(0, 120f), e.sx(0, 220f), e.sy(0, 220f))
        assertEquals(100f, e.state.element(p, "pic")!!.x)
    }

    @Test fun draggingOntoAnotherPageMovesOrCopiesAsOneUndoStepAndUndoRestores() = runTest {
        val e = editor(); val p0 = e.pages[0].id; val p1 = e.pages[1].id
        e.addStroke(p0, stroke("a", 50f, 50f)); e.addStroke(p0, stroke("keep", 50f, 400f))
        e.tap(0, 55f, 50f)
        val before = e.strokes(p0).map { it.id }
        val x0 = e.sx(0, 55f); val y0 = e.sy(0, 50f)
        val x1 = e.sx(1, 255f); val y1 = e.sy(1, 150f)
        e.gestures.down(x0, y0); e.gestures.move(x1, y1)
        assertEquals(p1, e.dropTarget)
        e.gestures.up(x1, y1)
        assertNull(e.dropTarget)
        assertEquals(listOf("keep"), e.strokes(p0).map { it.id })
        assertEquals(250f, e.strokes(p1).single().points.x(0), 1.5f)
        assertEquals(150f - 0f, e.strokes(p1).single().points.y(0), 1.5f)
        e.undo()
        assertEquals(before, e.strokes(p0).map { it.id }); assertTrue(e.strokes(p1).isEmpty())
        // Copy through the drag's small bar.
        e.tap(0, 55f, 50f)
        e.dragCopy = true
        e.drag(x0, y0, x1, y1)
        assertEquals(2, e.strokes(p0).size); assertEquals(1, e.strokes(p1).size)
        e.undo(); assertTrue(e.strokes(p1).isEmpty())
    }

    @Test fun snapsElementsToTheOtherEdgeAndNotInk() = runTest {
        val e = editor(); val p = e.pages[0].id
        e.perform(listOf(Operation.PutElement(p, PageElement("t", "shape", 300f, 300f, 60f, 60f, shape = "rect"))))
        e.perform(listOf(Operation.PutElement(p, PageElement("m", "shape", 100f, 100f, 40f, 40f, shape = "rect"))))
        e.selection = Selection(p, emptySet(), setOf("m"))
        // Move "m" so its left edge lands 3 units from the other box's left (300): it snaps to 300.
        e.drag(e.sx(0, 120f), e.sy(0, 120f), e.sx(0, 120f + 203f), e.sy(0, 120f + 10f))
        assertEquals(300f, e.state.element(p, "m")!!.x, 0.01f)
        // Ink does not snap by default.
        e.addStroke(p, stroke("ink", 100f, 500f))
        e.selection = Selection(p, setOf("ink"))
        e.drag(e.sx(0, 105f), e.sy(0, 500f), e.sx(0, 105f + 203f), e.sy(0, 500f))
        assertEquals(303f, e.strokes(p).last().points.x(0), 0.6f)
    }

    @Test fun snapTargetsAreBuiltOnceAndMoveEventsStayBoundedAndTouchNoStrokes() = runTest {
        val e = editor(); val p = e.pages[0].id
        for (i in 0 until 400) e.addStroke(p, stroke("s$i", (i % 20) * 25f, 100f + (i / 20) * 25f))
        for (i in 0 until 12) e.perform(listOf(Operation.PutElement(p, PageElement("e$i", "shape", 100f * i % 600, 20f + 70f * (i / 6), 60f, 60f, shape = "rect"))))
        e.selection = Selection(p, emptySet(), setOf("e0"))
        SnapStats.reset()
        val x0 = e.sx(0, 30f); val y0 = e.sy(0, 50f)
        e.gestures.down(x0, y0)
        assertEquals(1, SnapStats.targetsBuilt); assertEquals(0, SnapStats.strokeBoundsRead)
        SnapStats.comparisons = 0
        for (k in 1..50) e.gestures.move(x0 + k, y0)
        assertTrue(SnapStats.comparisons <= 50 * 200, "comparisons ${SnapStats.comparisons}")
        assertEquals(1, SnapStats.targetsBuilt)
        SelectionStats.reset()
        e.gestures.up(x0 + 50, y0)
        assertEquals(0, SelectionStats.strokesExamined)
    }

    @Test fun snapGuidesShowWhileSnappingAndClearAtTheEnd() = runTest {
        val e = editor(); val p = e.pages[0].id
        e.perform(listOf(Operation.PutElement(p, PageElement("t", "shape", 300f, 300f, 60f, 60f, shape = "rect"))))
        e.perform(listOf(Operation.PutElement(p, PageElement("m", "shape", 100f, 100f, 40f, 40f, shape = "rect"))))
        e.selection = Selection(p, emptySet(), setOf("m"))
        e.gestures.down(e.sx(0, 120f), e.sy(0, 120f))
        e.gestures.move(e.sx(0, 321f), e.sy(0, 150f))
        assertNotNull(e.snapGuides); assertTrue(300f in e.snapGuides!!.x)
        e.gestures.noSnap = true
        e.gestures.move(e.sx(0, 321f), e.sy(0, 150f))
        assertNull(e.snapGuides)
        e.gestures.up(e.sx(0, 321f), e.sy(0, 150f))
        assertNull(e.snapGuides)
        e.gestures.noSnap = false
    }

    @Test fun groupDragIsOneStepAndTouchesEachStrokeOnce() = runTest {
        val e = editor(); val p = e.pages[0].id
        for (i in 0 until 60) e.addStroke(p, stroke("g$i", 20f + (i % 10) * 12f, 100f + (i / 10) * 20f).let { it.copy(group = "G") })
        e.tap(0, 25f, 100f)
        assertEquals(60, e.selection!!.strokeIds.size)
        val steps = e.undoCount
        e.drag(e.sx(0, 25f), e.sy(0, 100f), e.sx(0, 65f), e.sy(0, 130f))
        assertEquals(steps + 1, e.undoCount)
        assertTrue(e.strokes(p).all { it.group == "G" })
        e.undo()
        assertEquals(steps, e.undoCount)
    }
}
