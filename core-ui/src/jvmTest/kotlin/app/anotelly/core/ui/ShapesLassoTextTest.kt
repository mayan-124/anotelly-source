package app.anotelly.core.ui

import app.anotelly.core.model.Affine
import app.anotelly.core.model.BoxHandle
import app.anotelly.core.model.BrushSpec
import app.anotelly.core.model.ElementKind
import app.anotelly.core.model.PageElement
import app.anotelly.core.model.ShapeType
import app.anotelly.core.model.Stroke
import app.anotelly.core.model.StrokePoints
import app.anotelly.core.model.Template
import app.anotelly.core.storage.JvmStore
import app.anotelly.core.storage.NotebookSession
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ShapesLassoTextTest {
    private var now = 1_700_000_000_000L
    private val clock = { now++ }

    private fun TestScope.editor(pages: Int = 2): EditorState {
        val store = JvmStore.open(null, clock)
        val id = store.createNotebook("T", pageCount = pages, template = Template.Blank)
        val session = NotebookSession(store, store.load(id), backgroundScope, StandardTestDispatcher(testScheduler), clock)
        return EditorState(session, backgroundScope).also { it.viewport.setViewSize(643f, 900f) }
    }

    private fun stroke(id: String, x: Float, y: Float, n: Int = 11) = Stroke(
        id, BrushSpec("pen", 0xFF102030.toInt(), 2f),
        StrokePoints.Builder().apply { for (i in 0 until n) add(x + i * 10f, y, 0.5f, timeMs = i) }.build(),
    )

    private fun square(l: Float, t: Float, r: Float, b: Float) = floatArrayOf(l, t, r, t, r, b, l, b)

    // ---- Shapes ----

    @Test
    fun shapeToolDrawsAShapeSelectsItAndUndoes() = runTest {
        val e = editor()
        val p = e.pages[0].id
        e.tools.tool = Tool.Shape
        e.tools.shape = e.tools.shape.copy(type = ShapeType.Ellipse, fill = 0x66FF0000, snapObjects = false)
        val vp = e.viewport
        val g = e.gestures
        fun sx(x: Float) = vp.pageOriginX(0) + x * vp.scale
        fun sy(y: Float) = vp.pageOriginY(0) + y * vp.scale
        g.down(sx(100f), sy(100f)); g.move(sx(180f), sy(150f))
        assertNotNull(e.draft, "a preview shows while dragging")
        g.up(sx(200f), sy(180f))
        assertNull(e.draft)
        val s = e.elements(p).single()
        assertEquals(ElementKind.Shape, s.type)
        assertEquals("ellipse", s.shape)
        assertEquals(100f, s.x, 1f); assertEquals(100f, s.w, 1f); assertEquals(80f, s.h, 1f)
        assertEquals(0x66FF0000, s.fill)
        assertEquals(setOf(s.id), e.selection!!.elementIds)
        e.undo()
        assertEquals(0, e.elements(p).size)
        e.redo()
        assertEquals(1, e.elements(p).size)
    }

    @Test
    fun aTapGivesAStandardShapeInsideThePage() = runTest {
        val e = editor()
        val p = e.pages[0].id
        e.tools.tool = Tool.Shape
        val vp = e.viewport
        // A tap in the corner still gives a whole shape on the page.
        e.gestures.down(vp.pageOriginX(0) + 2f, vp.pageOriginY(0) + 2f)
        e.gestures.up(vp.pageOriginX(0) + 2f, vp.pageOriginY(0) + 2f)
        val s = e.elements(p).single()
        assertTrue(s.x >= 0f && s.y >= 0f && s.w == TAP_SHAPE_SIZE)
    }

    @Test
    fun linesSnapToAngleStepsAndEqualSidesAreHonoured() = runTest {
        val e = editor()
        val p = e.pages[0].id
        e.tools.shape = e.tools.shape.copy(type = ShapeType.Line, snapAngle = true, angleStep = 45f, snapObjects = false)
        val d = e.shapeFromDrag(p, 50f, 50f, 150f, 58f, 4f, tap = false)!!.element
        assertEquals(0f, d.h, 0.5f) // close to horizontal: snapped flat
        e.tools.shape = e.tools.shape.copy(type = ShapeType.Rectangle, equalSides = true)
        val sq = e.shapeFromDrag(p, 50f, 50f, 150f, 90f, 4f, tap = false)!!.element
        assertEquals(sq.w, sq.h, 0.01f)
        // Dragging up and left gives the same box.
        val back = e.shapeFromDrag(p, 150f, 150f, 50f, 100f, 4f, tap = false)!!.element
        assertEquals(50f, back.x, 0.01f); assertEquals(50f, back.y, 0.01f)
    }

    @Test
    fun snappingToOtherItemsAndTheGrid() = runTest {
        val e = editor()
        val p = e.pages[0].id
        e.perform(listOf(app.anotelly.core.model.oplog.Operation.PutElement(p, PageElement("o", ElementKind.Shape.id, 200f, 300f, 100f, 50f, shape = "rect"))))
        e.tools.shape = e.tools.shape.copy(type = ShapeType.Rectangle, snapObjects = true, snapGrid = false)
        val d = e.shapeFromDrag(p, 30f, 30f, 197f, 302f, 6f, tap = false)!!
        assertEquals(200f, d.element.x + d.element.w, 0.01f)
        assertEquals(listOf(200f), d.guideX)
        assertEquals(listOf(300f), d.guideY)
        e.tools.shape = e.tools.shape.copy(snapObjects = false, snapGrid = true, grid = 25f)
        val g = e.shapeFromDrag(p, 31f, 29f, 112f, 88f, 6f, tap = false)!!.element
        assertEquals(25f, g.x, 0.01f); assertEquals(25f, g.y, 0.01f); assertEquals(75f, g.w, 0.01f)
    }

    @Test
    fun draggingABoxHandleResizesAsOneUndoStep() = runTest {
        val e = editor()
        val p = e.pages[0].id
        val shape = PageElement("sh", ElementKind.Shape.id, 100f, 100f, 100f, 60f, shape = "rect", color = -16777216)
        e.perform(listOf(app.anotelly.core.model.oplog.Operation.PutElement(p, shape)))
        e.selection = Selection(p, emptySet(), setOf("sh"))
        e.tools.tool = Tool.Lasso
        e.tools.shape = e.tools.shape.copy(snapObjects = false)
        val vp = e.viewport
        val h = assertNotNull(e.gestures.boxHandlesScreen())
        val br = h.points.first { it.first == BoxHandle.BottomRight }.second
        fun px(x: Float) = vp.pageOriginX(0) + x * vp.scale
        fun py(y: Float) = vp.pageOriginY(0) + y * vp.scale
        val before = e.undoSteps().size
        e.gestures.down(br.first, br.second)
        e.gestures.move(px(260f), py(200f))
        assertEquals(260f, e.draft!!.element.x + e.draft!!.element.w, 0.5f)
        assertTrue(e.isHiddenElement("sh"), "the stored shape hides while the draft shows")
        e.gestures.up(px(260f), py(200f))
        val n = e.elements(p).single()
        assertEquals(160f, n.w, 0.5f); assertEquals(100f, n.h, 0.5f)
        assertEquals(100f, n.x, 0.01f)
        assertEquals(before + 1, e.undoSteps().size)
        e.undo()
        assertEquals(100f, e.elements(p).single().w, 0.01f)
    }

    @Test
    fun theRotateHandleTurnsAndSnaps() = runTest {
        val e = editor()
        val p = e.pages[0].id
        e.perform(listOf(app.anotelly.core.model.oplog.Operation.PutElement(p, PageElement("sh", ElementKind.Shape.id, 100f, 100f, 100f, 60f, shape = "rect"))))
        e.selection = Selection(p, emptySet(), setOf("sh"))
        e.tools.tool = Tool.Lasso
        val vp = e.viewport
        val rot = e.gestures.boxHandlesScreen()!!.rotate!!
        fun px(x: Float) = vp.pageOriginX(0) + x * vp.scale
        fun py(y: Float) = vp.pageOriginY(0) + y * vp.scale
        e.gestures.down(rot.first, rot.second)
        // To the right of the centre: a quarter turn clockwise.
        e.gestures.move(px(300f), py(130f))
        e.gestures.up(px(300f), py(130f))
        assertEquals((Math.PI / 2).toFloat(), e.elements(p).single().rotation, 0.01f)
    }

    @Test
    fun shapePropertiesChangeOnPickedShapesWithUndo() = runTest {
        val e = editor()
        val p = e.pages[0].id
        e.perform(listOf(app.anotelly.core.model.oplog.Operation.PutElement(p, PageElement("sh", ElementKind.Shape.id, 10f, 10f, 100f, 60f, shape = "rect", color = -16777216))))
        e.selection = Selection(p, emptySet(), setOf("sh"))
        e.editSelectedElements("Change line style", setOf(ElementKind.Shape)) { it.copy(dash = "dashed", strokeW = 6f, fill = 0x66FFFF00) }
        val s = e.elements(p).single()
        assertEquals("dashed", s.dash); assertEquals(6f, s.strokeW); assertEquals(0x66FFFF00, s.fill)
        e.undo()
        assertNull(e.elements(p).single().dash)
    }

    @Test
    fun theShapeToolPicksAndMovesAnExistingShape() = runTest {
        val e = editor()
        val p = e.pages[0].id
        e.perform(listOf(app.anotelly.core.model.oplog.Operation.PutElement(p, PageElement("sh", ElementKind.Shape.id, 100f, 100f, 100f, 60f, shape = "rect", fill = 0x66FF0000))))
        e.tools.tool = Tool.Shape
        val vp = e.viewport
        fun px(x: Float) = vp.pageOriginX(0) + x * vp.scale
        fun py(y: Float) = vp.pageOriginY(0) + y * vp.scale
        e.gestures.down(px(150f), py(130f)) // inside the filled shape
        e.gestures.move(px(170f), py(150f))
        e.gestures.up(px(170f), py(150f))
        assertEquals(1, e.elements(p).size, "nothing new was drawn")
        assertEquals(120f, e.elements(p).single().x, 0.5f)
    }

    // ---- Lasso ----

    @Test
    fun addAndSubtractLoopsChangeASelection() = runTest {
        val e = editor()
        val p = e.pages[0].id
        e.addStroke(p, stroke("a", 10f, 10f, 3))
        e.addStroke(p, stroke("b", 200f, 10f, 3))
        e.addStroke(p, stroke("c", 10f, 300f, 3))
        e.selectInLasso(p, square(0f, 0f, 100f, 50f))
        assertEquals(setOf("a"), e.selection!!.strokeIds)
        e.selectInLasso(p, square(150f, 0f, 300f, 50f), LassoMode.Add)
        assertEquals(setOf("a", "b"), e.selection!!.strokeIds)
        e.selectInLasso(p, square(0f, 0f, 100f, 50f), LassoMode.Subtract)
        assertEquals(setOf("b"), e.selection!!.strokeIds)
        // Removing what is not selected changes nothing; removing everything clears.
        e.selectInLasso(p, square(0f, 280f, 100f, 320f), LassoMode.Subtract)
        assertEquals(setOf("b"), e.selection!!.strokeIds)
        e.selectInLasso(p, square(150f, 0f, 300f, 50f), LassoMode.Subtract)
        assertNull(e.selection)
        // Add with nothing selected is a plain selection.
        e.selectInLasso(p, square(0f, 280f, 100f, 320f), LassoMode.Add)
        assertEquals(setOf("c"), e.selection!!.strokeIds)
    }

    @Test
    fun subtractingThroughAStrokeKeepsTheRest() = runTest {
        val e = editor()
        val p = e.pages[0].id
        e.addStroke(p, stroke("long", 0f, 100f, 21)) // x 0..200
        e.selectInLasso(p, square(-10f, 90f, 300f, 110f))
        assertEquals(setOf("long"), e.selection!!.strokeIds)
        e.selectInLasso(p, square(80f, 90f, 120f, 110f), LassoMode.Subtract)
        val sel = e.selection!!
        assertTrue(sel.strokeIds.isEmpty())
        val kept = e.selectedStrokes(sel)
        assertEquals(2, kept.size)
        assertTrue(kept.none { s -> (0 until s.points.size).any { s.points.x(it) in 85f..115f } })
        // Adding the cut part back joins the whole stroke again.
        e.selectInLasso(p, square(70f, 90f, 130f, 110f), LassoMode.Add)
        assertEquals(setOf("long"), e.selection!!.strokeIds)
        assertTrue(e.selection!!.splits.isEmpty())
    }

    @Test
    fun flippingMirrorsStrokesAndElementsWithUndo() = runTest {
        val e = editor()
        val p = e.pages[0].id
        e.addStroke(p, stroke("a", 10f, 10f, 11)) // x 10..110
        e.perform(listOf(app.anotelly.core.model.oplog.Operation.PutElement(p, PageElement("sh", ElementKind.Shape.id, 10f, 40f, 40f, 20f, shape = "triangle"))))
        e.selection = Selection(p, setOf("a"), setOf("sh"))
        val b = e.selectionBounds()!!
        e.flipSelection(horizontal = true)
        val moved = e.elements(p).single()
        assertEquals(true, moved.flipX)
        assertEquals(b.left + b.right - 50f, moved.x, 0.5f) // the mirror image of x 10..50
        val s = e.strokes(p).single()
        val xs = (0 until s.points.size).map { s.points.x(it) }
        assertEquals(b.left + b.right - 10f, xs.first(), 0.5f)
        assertEquals("Flip left-right", e.undoSteps().last().label)
        e.flipSelection(horizontal = true)
        assertNull(e.elements(p).single().flipX)
        e.undo(); e.undo()
        assertNull(e.elements(p).single().flipX)
        assertEquals(10f, e.strokes(p).single().points.x(0), 0.01f)
    }

    @Test
    fun aQuarterTurnTurnsElementsAndSwapsTheBox() = runTest {
        val e = editor()
        val p = e.pages[0].id
        e.perform(listOf(app.anotelly.core.model.oplog.Operation.PutElement(p, PageElement("t", ElementKind.Text.id, 100f, 100f, 80f, 20f, text = "hi", fontSize = 14f))))
        e.selection = Selection(p, emptySet(), setOf("t"))
        e.rotateSelection90(clockwise = true)
        val t = e.elements(p).single()
        assertEquals((Math.PI / 2).toFloat(), t.rotation, 0.001f)
        assertEquals(140f, t.centerX, 0.01f); assertEquals(110f, t.centerY, 0.01f)
        e.rotateSelection90(clockwise = false)
        assertEquals(0f, e.elements(p).single().rotation, 0.001f)
    }

    @Test
    fun copyAndMoveToAnotherPageKeepThePosition() = runTest {
        val e = editor(3)
        val p0 = e.pages[0].id
        val p2 = e.pages[2].id
        e.addStroke(p0, stroke("a", 50f, 70f, 3))
        e.perform(listOf(app.anotelly.core.model.oplog.Operation.PutElement(p0, PageElement("sh", ElementKind.Shape.id, 60f, 90f, 40f, 20f, shape = "rect"))))
        e.selection = Selection(p0, setOf("a"), setOf("sh"))
        e.sendSelectionToPage(p2, move = false)
        assertEquals(1, e.strokes(p0).size, "a copy leaves the original")
        assertEquals(1, e.strokes(p2).size)
        assertEquals(60f, e.elements(p2).single().x, 0.5f)
        assertEquals(p2, e.selection!!.pageId)
        e.undo()
        assertEquals(0, e.strokes(p2).size)
        // Move: the original goes, as one undo step.
        e.selection = Selection(p0, setOf("a"), setOf("sh"))
        val before = e.undoSteps().size
        e.sendSelectionToPage(e.pages[1].id, move = true)
        assertEquals(0, e.strokes(p0).size); assertEquals(0, e.elements(p0).size)
        assertEquals(1, e.strokes(e.pages[1].id).size)
        assertEquals(before + 1, e.undoSteps().size)
        e.undo()
        assertEquals(1, e.strokes(p0).size); assertEquals(0, e.strokes(e.pages[1].id).size)
    }

    @Test
    fun selectAllPicksEverythingOnThePage() = runTest {
        val e = editor()
        val p = e.pages[0].id
        e.addStroke(p, stroke("a", 10f, 10f, 3))
        e.perform(listOf(app.anotelly.core.model.oplog.Operation.PutElement(p, PageElement("sh", ElementKind.Shape.id, 60f, 90f, 40f, 20f, shape = "rect"))))
        e.selectAll(p)
        assertEquals(setOf("a"), e.selection!!.strokeIds)
        assertEquals(setOf("sh"), e.selection!!.elementIds)
    }

    // ---- Text ----

    @Test
    fun textBoxesKeepTheirStyleAndTheSavedDefaultsApplyToNewOnes() = runTest {
        val e = editor()
        val p = e.pages[0].id
        e.tools.textStyle = TextStyleConfig(bold = true, align = "center", list = "bullet", family = "serif", lineGap = 1.5f)
        e.onPageTool(Tool.Text, p, app.anotelly.core.model.Rect(50f, 80f, 50f, 80f), tap = true, 50f, 80f)
        val draft = assertNotNull(e.textDraft)
        assertEquals(true, draft.element.bold); assertEquals("center", draft.element.align)
        assertEquals("bullet", draft.element.list); assertEquals("serif", draft.element.family)
        e.saveTextBox(draft, draft.element.copy(text = "one\ntwo", italic = true), 40f)
        val t = e.elements(p).single()
        assertEquals("one\ntwo", t.text); assertEquals(true, t.italic)
        e.undo()
        assertEquals(0, e.elements(p).size)
    }

    @Test
    fun textStyleOnPickedBoxesIsOneUndoStep() = runTest {
        val e = editor()
        val p = e.pages[0].id
        e.perform(listOf(app.anotelly.core.model.oplog.Operation.PutElement(p, PageElement("t", ElementKind.Text.id, 50f, 50f, 100f, 20f, text = "hello", fontSize = 14f))))
        e.selection = Selection(p, emptySet(), setOf("t"))
        e.editSelectedElements("Bold", setOf(ElementKind.Text)) { it.copy(bold = true, align = "end") }
        assertEquals(true, e.elements(p).single().bold)
        e.undo()
        assertNull(e.elements(p).single().bold)
    }

    @Test
    fun resizingATextBoxFromTheSideRewrapsAndFromACornerScalesTheFont() = runTest {
        val e = editor()
        val p = e.pages[0].id
        val box = PageElement("t", ElementKind.Text.id, 100f, 100f, 200f, 20f, text = "hello world", fontSize = 14f)
        e.perform(listOf(app.anotelly.core.model.oplog.Operation.PutElement(p, box)))
        e.tools.shape = e.tools.shape.copy(snapObjects = false)
        e.textHeightOf = { el -> if (el.w < 150f) 40f else 20f }
        val side = e.resizeElementDraft(p, box, BoxHandle.Right, 220f, 110f, 4f, false).element
        assertEquals(120f, side.w, 0.5f)
        assertEquals(14f, side.fontSize)
        assertEquals(40f, side.h, 0.5f)
        val corner = e.resizeElementDraft(p, box, BoxHandle.BottomRight, 500f, 300f, 4f, false).element
        assertTrue((corner.fontSize ?: 0f) > 14f)
        assertTrue(abs(corner.w / corner.h - box.w / box.h) < 0.05f)
    }

    // ---- Saved settings ----

    @Test
    fun shapeAndTextSettingsRoundTrip() {
        val c = ShapeConfig(ShapeType.Star, 0xFF123456.toInt(), 5f, 0x66ABCDEF, "dotted", snapAngle = false, angleStep = 30f, snapGrid = true, grid = 40f, snapObjects = false, equalSides = true)
        assertEquals(c, ShapeConfig.decode(c.encode()))
        assertEquals(ShapeConfig(), ShapeConfig.decode(null))
        assertEquals(ShapeConfig(), ShapeConfig.decode("garbage;;=;type=nope;width=abc"))
        assertEquals(40f, ShapeConfig.decode("width=999").width)
        val t = TextStyleConfig("mono", bold = true, italic = true, underline = true, align = "end", list = "number", lineGap = 2f, fill = 0xFFFFF59D.toInt())
        assertEquals(t, TextStyleConfig.decode(t.encode()))
        assertEquals("sans", TextStyleConfig.decode("fam=wingdings").family)
        assertEquals(1f, TextStyleConfig.decode("gap=NaN").lineGap)
    }
}
