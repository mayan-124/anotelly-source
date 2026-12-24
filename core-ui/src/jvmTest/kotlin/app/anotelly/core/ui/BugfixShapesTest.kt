package app.anotelly.core.ui

import app.anotelly.core.ink.EraserFilter
import app.anotelly.core.ink.LiveDrawing
import app.anotelly.core.model.BrushSpec
import app.anotelly.core.model.ElementKind
import app.anotelly.core.model.PageElement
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

/** Bug batch 1: shapes could not be erased or deleted, and the type chips changed picked shapes. */
class BugfixShapesTest {
    private var now = 1_700_000_000_000L
    private val clock = { now++ }

    private fun TestScope.editor(): EditorState {
        val store = JvmStore.open(null, clock)
        val id = store.createNotebook("T", pageCount = 2, template = Template.Blank)
        val session = NotebookSession(store, store.load(id), backgroundScope, StandardTestDispatcher(testScheduler), clock)
        return EditorState(session, backgroundScope).also { it.viewport.setViewSize(643f, 900f) }
    }

    private fun EditorState.putShape(id: String, type: ShapeType, x: Float = 100f, y: Float = 100f, w: Float = 100f, h: Float = 60f, fill: Int? = null) {
        perform(listOf(Operation.PutElement(pages[0].id, PageElement(id, ElementKind.Shape.id, x, y, w, h, shape = type.id, color = -16777216, fill = fill))))
    }

    private fun EditorState.ids(): List<String> = elements(pages[0].id).map { it.id }

    @Test
    fun strokeEraserRemovesAShapeByItsOutline() = runTest {
        val e = editor()
        val p = e.pages[0].id
        e.putShape("r", ShapeType.Rectangle)
        // Across the empty middle of an unfilled rectangle: no hit.
        e.eraseAlong(p, 150f, 120f, 150f, 140f, 3f, EraserMode.Stroke)
        assertEquals(listOf("r"), e.ids())
        // Across its top edge: gone.
        e.eraseAlong(p, 150f, 90f, 150f, 110f, 3f, EraserMode.Stroke)
        assertEquals(emptyList(), e.ids())
        e.undo()
        assertEquals(listOf("r"), e.ids(), "undo brings the shape back")
    }

    @Test
    fun pointEraserRemovesAShapeToo() = runTest {
        val e = editor()
        val p = e.pages[0].id
        e.putShape("c", ShapeType.Ellipse)
        e.eraseAlong(p, 100f, 130f, 100f, 130f, 4f, EraserMode.Partial) // the left edge of the ellipse
        assertEquals(emptyList(), e.ids())
    }

    @Test
    fun theEraserTakesAFilledShapeFromInside() = runTest {
        val e = editor()
        val p = e.pages[0].id
        e.putShape("f", ShapeType.Rectangle, fill = 0x66FF0000)
        e.eraseAlong(p, 150f, 130f, 150f, 130f, 2f, EraserMode.Stroke)
        assertEquals(emptyList(), e.ids())
    }

    @Test
    fun eraserFilterPenOnlyLeavesShapesAlone() = runTest {
        val e = editor()
        val p = e.pages[0].id
        e.putShape("r", ShapeType.Rectangle)
        e.tools.eraserFilter = EraserFilter.PenOnly
        e.eraseAlong(p, 150f, 90f, 150f, 110f, 3f, EraserMode.Stroke)
        assertEquals(listOf("r"), e.ids())
    }

    @Test
    fun erasingASelectedShapeClearsTheSelection() = runTest {
        val e = editor()
        val p = e.pages[0].id
        e.putShape("r", ShapeType.Rectangle)
        e.selection = Selection(p, emptySet(), setOf("r"))
        e.beginErase()
        e.eraseAlong(p, 150f, 90f, 150f, 110f, 3f, EraserMode.Stroke)
        e.endErase()
        assertNull(e.liveSelection())
        assertTrue(e.elements(p).isEmpty())
    }

    @Test
    fun aFastEraserMoveDoesNotSkipAThinShape() = runTest {
        val e = editor()
        val p = e.pages[0].id
        e.putShape("line", ShapeType.Line, x = 100f, y = 100f, w = 100f, h = 0f)
        // One long jump straight across the line.
        e.eraseAlong(p, 150f, 40f, 150f, 200f, 2f, EraserMode.Stroke)
        assertEquals(emptyList(), e.ids())
    }

    @Test
    fun ink_and_shapes_are_erased_together_by_one_undoable_gesture() = runTest {
        val e = editor()
        val p = e.pages[0].id
        val s = Stroke("s", BrushSpec("pen", 0xFF000000.toInt(), 2f), StrokePoints.Builder().apply { for (i in 0..10) add(95f + i, 100f, 0.5f, timeMs = i) }.build())
        e.perform(listOf(Operation.AddStroke(p, s)))
        e.putShape("r", ShapeType.Rectangle)
        e.beginErase()
        e.eraseAlong(p, 100f, 90f, 100f, 110f, 3f, EraserMode.Stroke)
        e.endErase()
        assertTrue(e.elements(p).isEmpty())
        assertTrue(e.strokes(p).isEmpty())
        e.undo()
        assertEquals(1, e.elements(p).size)
        assertEquals(1, e.strokes(p).size)
    }

    @Test
    fun deleteRemovesTheSelectedShapeAndUndoRestoresIt() = runTest {
        val e = editor()
        val p = e.pages[0].id
        e.tools.tool = Tool.Shape
        e.putShape("r", ShapeType.Star)
        e.selection = Selection(p, emptySet(), setOf("r"))
        e.deleteSelection()
        assertEquals(emptyList(), e.ids())
        assertNull(e.selection)
        e.undo()
        assertEquals(listOf("r"), e.ids())
        e.redo()
        assertEquals(emptyList(), e.ids())
    }

    @Test
    fun drawingAShapeThenDeleteRemovesIt() = runTest {
        val e = editor()
        val p = e.pages[0].id
        e.tools.tool = Tool.Shape
        val vp = e.viewport
        fun sx(x: Float) = vp.pageOriginX(0) + x * vp.scale
        fun sy(y: Float) = vp.pageOriginY(0) + y * vp.scale
        e.gestures.down(sx(100f), sy(100f)); e.gestures.move(sx(150f), sy(140f)); e.gestures.up(sx(200f), sy(180f))
        assertEquals(1, e.elements(p).size)
        assertNotNull(e.liveSelection(), "the new shape is picked")
        e.deleteSelection()
        assertEquals(0, e.elements(p).size)
    }

    @Test
    fun pickingAShapeTypeOnlyAffectsTheNextShape() = runTest {
        val e = editor()
        val p = e.pages[0].id
        e.tools.tool = Tool.Shape
        e.tools.shape = e.tools.shape.copy(type = ShapeType.Rectangle, snapObjects = false)
        val vp = e.viewport
        fun sx(x: Float) = vp.pageOriginX(0) + x * vp.scale
        fun sy(y: Float) = vp.pageOriginY(0) + y * vp.scale
        e.gestures.down(sx(100f), sy(100f)); e.gestures.move(sx(150f), sy(140f)); e.gestures.up(sx(200f), sy(180f))
        val first = e.elements(p).single()
        assertEquals("rect", first.shape)
        // The new shape is still picked. Choosing another type must leave it alone.
        e.chooseNextShapeType(ShapeType.Star)
        assertEquals("rect", e.elements(p).single().shape)
        assertEquals(ShapeType.Star, e.tools.shape.type)
        // The next one drawn is a star; the first is unchanged.
        e.gestures.down(sx(300f), sy(300f)); e.gestures.move(sx(350f), sy(340f)); e.gestures.up(sx(400f), sy(380f))
        val all = e.elements(p)
        assertEquals(2, all.size)
        assertEquals("rect", all.first { it.id == first.id }.shape)
        assertEquals(listOf("star"), all.filter { it.id != first.id }.map { it.shape })
    }

    @Test
    fun changingAnExistingShapeIsAnExplicitUndoableAction() = runTest {
        val e = editor()
        val p = e.pages[0].id
        e.putShape("r", ShapeType.Rectangle)
        e.putShape("l", ShapeType.Line, x = 300f, y = 300f, w = 80f, h = 0f)
        e.selection = Selection(p, emptySet(), setOf("r", "l"))
        e.changeSelectedShapeType(ShapeType.Hexagon)
        assertEquals("hexagon", e.elements(p).first { it.id == "r" }.shape)
        assertEquals("line", e.elements(p).first { it.id == "l" }.shape, "a line does not turn into a closed shape")
        e.undo()
        assertEquals("rect", e.elements(p).first { it.id == "r" }.shape)
    }

    @Test
    fun liveDrawingSettingIsSaved() = runTest {
        val store = JvmStore.open(null, clock)
        val io = StandardTestDispatcher(testScheduler)
        val first = AppState(store, io, this, { 1L }, stampBrushes = true, brushQualitySetting = true)
        first.settings.load()
        assertEquals(LiveDrawing.Auto, first.settings.liveDrawing)
        first.settings.updateLiveDrawing(LiveDrawing.Compatibility)
        advanceUntilIdle()
        val second = AppState(store, io, this, { 1L }, stampBrushes = true, brushQualitySetting = true)
        second.settings.load()
        assertEquals(LiveDrawing.Compatibility, second.settings.liveDrawing)
    }

    @Test
    fun shapeSettingsKeepTheFillStrengthAndRejectTheRegionType() {
        val c = ShapeConfig(type = ShapeType.Hexagon, fill = 0x66FF0000, fillAlpha = 0xB3)
        assertEquals(c, ShapeConfig.decode(c.encode()))
        assertEquals(ShapeType.Rectangle, ShapeConfig.decode("type=region").type)
        assertEquals(0x66, ShapeConfig.decode("type=rect").fillAlpha, "old saved settings keep the default strength")
    }
}
