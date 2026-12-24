package app.anotelly.core.ui

import app.anotelly.core.model.BrushIds
import app.anotelly.core.model.BrushSpec
import app.anotelly.core.model.ElementKind
import app.anotelly.core.model.PageElement
import app.anotelly.core.model.RegionShape
import app.anotelly.core.model.ShapeType
import app.anotelly.core.model.Stroke
import app.anotelly.core.model.StrokePoints
import app.anotelly.core.model.Template
import app.anotelly.core.model.oplog.Operation
import app.anotelly.core.storage.JvmStore
import app.anotelly.core.storage.NotebookSession
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The paint bucket (Tool.Bucket): fills closed shapes and loops of ink. */
class BucketTest {
    private var now = 1_700_000_000_000L
    private val clock = { now++ }

    private fun TestScope.editor(): EditorState {
        val store = JvmStore.open(null, clock)
        val id = store.createNotebook("T", pageCount = 2, template = Template.Blank)
        val session = NotebookSession(store, store.load(id), backgroundScope, StandardTestDispatcher(testScheduler), clock)
        return EditorState(session, backgroundScope).also { it.viewport.setViewSize(643f, 900f) }
    }

    /** A closed rectangle of ink drawn as one stroke, optionally leaving a [gap] on the right side. */
    private fun EditorState.inkLoop(id: String, l: Float, t: Float, r: Float, b: Float, gap: Float = 0f, brush: String = BrushIds.INK_PEN) {
        val pts = StrokePoints.Builder().apply {
            var i = 0
            fun line(x0: Float, y0: Float, x1: Float, y1: Float) {
                val n = 40
                for (k in 0..n) { add(x0 + (x1 - x0) * k / n, y0 + (y1 - y0) * k / n, 0.5f, timeMs = i++) }
            }
            val mid = t + 0.5f * (b - t)
            line(r, mid - gap / 2, r, t); line(r, t, l, t); line(l, t, l, b); line(l, b, r, b); line(r, b, r, mid + gap / 2)
        }.build()
        perform(listOf(Operation.AddStroke(pages[0].id, Stroke(id, BrushSpec(brush, 0xFF000000.toInt(), 2.4f), pts))))
    }

    private fun EditorState.regions() = elements(pages[0].id).filter { it.shape == ShapeType.Region.id }

    @Test
    fun aTapInsideAClosedLoopOfInkMakesAFilledAreaThatUndoes() = runTest {
        val e = editor()
        val p = e.pages[0].id
        e.inkLoop("loop", 100f, 100f, 300f, 250f)
        e.tools.penColor = 0xFFD32F2F.toInt()
        e.tools.tool = Tool.Bucket
        assertTrue(e.bucketFillAt(p, 200f, 180f))
        val r = e.regions().single()
        assertEquals(ElementKind.Shape, r.type)
        assertEquals(0xFFD32F2F.toInt(), r.fill)
        assertTrue(r.x in 98f..103f && r.y in 98f..103f && r.x + r.w in 297f..302f && r.y + r.h in 247f..252f, "box ${r.x},${r.y} ${r.w}x${r.h}")
        assertNotNull(RegionShape.decode(r.text, r.w, r.h), "outline is stored")
        assertEquals(1, e.strokes(p).size, "the ink is untouched")
        e.undo()
        assertTrue(e.regions().isEmpty())
        e.redo()
        assertEquals(1, e.regions().size)
        assertEquals("Fill area", e.undoSteps().last().label)
    }

    @Test
    fun aTapThroughTheGestureLayerFillsToo() = runTest {
        val e = editor()
        val p = e.pages[0].id
        e.inkLoop("loop", 100f, 100f, 300f, 250f)
        e.tools.tool = Tool.Bucket
        val vp = e.viewport
        val x = vp.pageOriginX(0) + 200f * vp.scale
        val y = vp.pageOriginY(0) + 180f * vp.scale
        e.gestures.down(x, y); e.gestures.up(x, y)
        assertEquals(1, e.regions().size)
        // A drag is not a tap: nothing more happens.
        e.gestures.down(x, y); e.gestures.move(x + 60f, y + 60f); e.gestures.up(x + 60f, y + 60f)
        assertEquals(1, e.regions().size + 0)
    }

    @Test
    fun aGapStopsTheFillUntilGapClosingIsRaised() = runTest {
        val e = editor()
        val p = e.pages[0].id
        e.inkLoop("loop", 100f, 100f, 300f, 250f, gap = 12f)
        e.tools.bucket = e.tools.bucket.copy(gap = 0f)
        assertEquals(false, e.bucketFillAt(p, 200f, 180f))
        assertNotNull(e.hint)
        assertTrue("not closed" in e.hint!!)
        assertTrue(e.regions().isEmpty())
        e.tools.bucket = e.tools.bucket.copy(gap = 28f)
        assertTrue(e.bucketFillAt(p, 200f, 180f))
        assertEquals(1, e.regions().size)
    }

    @Test
    fun aTapOnAClosedShapeFillsTheShapeItself() = runTest {
        val e = editor()
        val p = e.pages[0].id
        e.perform(listOf(Operation.PutElement(p, PageElement("s", ElementKind.Shape.id, 100f, 100f, 120f, 80f, shape = "ellipse", color = 0xFF000000.toInt(), strokeW = 3f))))
        e.tools.penColor = 0xFF2E7D32.toInt()
        e.tools.bucket = e.tools.bucket.copy(strength = 0xB3)
        assertTrue(e.bucketFillAt(p, 160f, 140f))
        val s = e.elements(p).single()
        assertEquals("s", s.id)
        assertEquals(0xB32E7D32.toInt(), s.fill)
        assertTrue(e.regions().isEmpty(), "no extra element: the shape was filled")
        e.undo()
        assertNull(e.elements(p).single().fill)
    }

    @Test
    fun inkInsideAShapeCutsItUpSoOnlyThePieceIsFilled() = runTest {
        val e = editor()
        val p = e.pages[0].id
        e.perform(listOf(Operation.PutElement(p, PageElement("s", ElementKind.Shape.id, 100f, 100f, 200f, 100f, shape = "rect", color = 0xFF000000.toInt(), strokeW = 3f))))
        // A vertical line of ink right through the middle of the rectangle.
        val line = StrokePoints.Builder().apply { for (i in 0..40) add(200f, 95f + i * 2.8f, 0.5f, timeMs = i) }.build()
        e.perform(listOf(Operation.AddStroke(p, Stroke("cut", BrushSpec(BrushIds.INK_PEN, 0xFF000000.toInt(), 2.4f), line))))
        assertTrue(e.bucketFillAt(p, 150f, 150f))
        val r = e.regions().single()
        assertTrue(r.x + r.w < 205f, "only the left half is filled: ${r.x + r.w}")
        assertNull(e.elements(p).first { it.id == "s" }.fill)
    }

    @Test
    fun tappingAFilledAreaAgainChangesItsColourWithoutAddingAnotherOne() = runTest {
        val e = editor()
        val p = e.pages[0].id
        e.inkLoop("loop", 100f, 100f, 300f, 250f)
        e.tools.penColor = 0xFFD32F2F.toInt()
        e.bucketFillAt(p, 200f, 180f)
        e.tools.penColor = 0xFF1565C0.toInt()
        assertTrue(e.bucketFillAt(p, 200f, 180f))
        val r = e.regions().single()
        assertEquals(0xFF1565C0.toInt(), r.fill)
        e.undo()
        assertEquals(0xFFD32F2F.toInt(), e.regions().single().fill)
    }

    @Test
    fun theHighlighterDoesNotStopTheFillAndTappingALineSaysSo() = runTest {
        val e = editor()
        val p = e.pages[0].id
        e.inkLoop("hl", 100f, 100f, 300f, 250f, brush = BrushIds.HIGHLIGHTER)
        // Only a highlighter loop: nothing closes the area.
        assertEquals(false, e.bucketFillAt(p, 200f, 180f))
        e.inkLoop("loop", 100f, 300f, 300f, 450f)
        assertEquals(false, e.bucketFillAt(p, 200f, 300f))
        assertTrue("line" in e.hint!!, e.hint)
    }

    @Test
    fun filledAreasMoveResizeAndSurviveASaveAndReopen() = runTest {
        val e = editor()
        val p = e.pages[0].id
        e.inkLoop("loop", 100f, 100f, 300f, 250f)
        e.bucketFillAt(p, 200f, 180f)
        val r = e.regions().single()
        e.selection = Selection(p, emptySet(), setOf(r.id))
        e.transformSelection(app.anotelly.core.model.Affine.translate(50f, 20f))
        val moved = e.regions().single()
        assertEquals(r.x + 50f, moved.x, 0.01f)
        assertEquals(r.text, moved.text, "the outline is relative to the box, so it moves with it")
        val round = PageElement.decode(PageElement.encode(moved))
        assertEquals(moved, round)
    }

    @Test
    fun bucketSettingsRoundTripAndAreSavedByTheApp() = runTest {
        val c = BucketConfig(gap = 14f, strength = 0x66, fillShapes = false, fillInk = true, pageEdge = true)
        assertEquals(c, BucketConfig.decode(c.encode()))
        assertEquals(BucketConfig(), BucketConfig.decode(null))
        assertEquals(BucketConfig(), BucketConfig.decode("garbage;;gap=abc"))
        assertEquals(60f, BucketConfig.decode("gap=9999").gap)
        val store = JvmStore.open(null, clock)
        val io = StandardTestDispatcher(testScheduler)
        val first = AppState(store, io, this, { 1L })
        first.settings.load()
        first.settings.updateBucket(c)
        advanceUntilIdle()
        val second = AppState(store, io, this, { 1L })
        second.settings.load()
        assertEquals(c, second.settings.bucket)
    }
}
