package app.anotelly.core.ui

import app.anotelly.core.ink.EraserFilter
import app.anotelly.core.model.BrushIds
import app.anotelly.core.model.BrushSpec
import app.anotelly.core.model.ElementKind
import app.anotelly.core.model.PageElement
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

class DepthToolsTest {
    private val red = 0xFFD81E1E.toInt()
    private val yellow = 0xFFFFEB3B.toInt()

    private fun TestScope.editor(): EditorState {
        val store = JvmStore.open(null) { 1L }
        val id = store.createNotebook("T", pageCount = 1, template = Template.Blank)
        val session = NotebookSession(store, store.load(id), backgroundScope, StandardTestDispatcher(testScheduler), { 1L })
        return EditorState(session, backgroundScope)
    }

    private fun line(id: String, brush: String, color: Int, y: Float) = Stroke(
        id, BrushSpec(brush, color, 4f),
        StrokePoints.Builder().apply { for (i in 0..100) add(i.toFloat(), y, 0.5f, timeMs = i) }.build(),
    )

    /** A pen line and a highlighter line crossing x = 50, and a tape across both. */
    private fun EditorState.fill(): String {
        val p = pages[0].id
        perform(
            listOf(
                Operation.AddStroke(p, line("pen", BrushIds.INK_PEN, red, 20f)),
                Operation.AddStroke(p, line("hl", BrushIds.HIGHLIGHTER, yellow, 30f)),
                Operation.PutElement(p, PageElement("tape", ElementKind.Tape.id, 40f, 10f, 20f, 30f, color = -16776961)),
            ),
        )
        return p
    }

    @Test
    fun filtersEraseOnlyTheirOwnInkInBothModesWithOneUndoStep() = runTest {
        for (mode in EraserMode.entries) for (filter in listOf(EraserFilter.PenOnly, EraserFilter.HighlighterOnly)) {
            val e = editor()
            val p = e.fill()
            e.tools.eraserMode = mode
            e.tools.eraserFilter = filter
            e.beginErase()
            e.eraseAlong(p, 50f, 0f, 50f, 60f, 3f)
            e.endErase()
            val kept = if (filter == EraserFilter.PenOnly) "hl" else "pen"
            val ids = e.strokes(p).map { it.id }
            if (mode == EraserMode.Stroke) assertEquals(listOf(kept), ids, "$mode $filter")
            // Point mode: the kept line is untouched and the other one is cut in two.
            else assertEquals(listOf(1, 3), listOf(ids.count { it == kept }, ids.size), "$mode $filter")
            assertEquals(1, e.elements(p).size, "a filtered eraser leaves tape")
            e.undo()
            assertEquals(setOf("pen", "hl"), e.strokes(p).map { it.id }.toSet())
        }
    }

    @Test
    fun customTargetsInBothModesRoundTripAndUndo() = runTest {
        for (mask in 0..31) for (mode in EraserMode.entries) {
            val targets = EraseTarget.entries.filter { mask and (1 shl it.ordinal) != 0 }.toSet()
            val e = editor()
            val page = e.fill()
            e.perform(listOf(
                Operation.PutElement(page, PageElement("box", ElementKind.Text.id, 40f, 10f, 20f, 30f, text = "test")),
                Operation.PutElement(page, PageElement("rect", ElementKind.Shape.id, 40f, 10f, 20f, 30f,
                    shape = app.anotelly.core.model.ShapeType.Rectangle.id, color = red)),
            ))
            val config = EraserConfig(mode = mode, targets = targets)
            e.tools.eraserConfig = EraserConfig.decode(config.encode())
            assertEquals(config, e.tools.eraserConfig)
            e.beginErase()
            e.eraseAlong(page, 50f, 0f, 50f, 60f, 3f)
            e.endErase()
            fun present(id: String) = e.strokes(page).any { it.id == id } || e.elements(page).any { it.id == id }
            fun checkTargets() {
                assertEquals(EraseTarget.Pen !in targets, present("pen"))
                assertEquals(EraseTarget.Highlighter !in targets, present("hl"))
                assertEquals(EraseTarget.Shapes !in targets, present("rect"))
                assertEquals(EraseTarget.Text !in targets, present("box"))
                assertEquals(EraseTarget.Tape !in targets, present("tape"))
            }
            checkTargets()
            if (mask != 0) {
                e.undo()
                assertEquals(3, e.elements(page).size)
                assertEquals(setOf("pen", "hl"), e.strokes(page).map { it.id }.toSet())
                e.redo()
                checkTargets()
            }
        }
    }

    @Test
    fun allRemovesInkAndTape() = runTest {
        val e = editor()
        val p = e.fill()
        e.eraseAlong(p, 50f, 0f, 50f, 60f, 3f)
        assertEquals(0, e.strokes(p).size)
        assertEquals(0, e.elements(p).size)
    }

    @Test
    fun goingBackAfterErasingOnlyAffectsTheEraserTool() = runTest {
        val e = editor()
        e.tools.eraserReturns = true
        e.tools.tool = Tool.Highlighter
        e.tools.tool = Tool.Eraser
        e.beginErase(); e.endErase()
        assertEquals(Tool.Highlighter, e.tools.tool)
        // The pen's eraser end erases while another tool stays selected.
        e.tools.tool = Tool.Lasso
        e.beginErase(); e.endErase()
        assertEquals(Tool.Lasso, e.tools.tool)
    }

    @Test
    fun eyedropperReadsTapeThenPenThenHighlighterThenPaper() = runTest {
        val e = editor()
        val p = e.fill()
        assertEquals(-16776961, e.colorAt(0, 50f, 20f))
        assertEquals(red, e.colorAt(0, 10f, 20f))
        assertEquals(yellow, e.colorAt(0, 10f, 30f))
        assertEquals(-1, e.colorAt(0, 10f, 200f))
        // Pen ink wins over highlighter laid on top of it.
        e.perform(listOf(Operation.AddStroke(p, line("over", BrushIds.HIGHLIGHTER, yellow, 20f))))
        assertEquals(red, e.colorAt(0, 10f, 20f))
    }

    @Test
    fun pickingSetsTheColourOfTheToolItCameFromAndReturnsToIt() = runTest {
        val e = editor()
        e.fill()
        e.viewport.setViewSize(800f, 600f)
        var used = 0
        e.onColorUsed = { used = it }
        val x = e.viewport.pageToScreenX(0, 10f)
        val y = e.viewport.pageToScreenY(0, 20f)
        for (from in listOf(Tool.Pen, Tool.Highlighter)) {
            e.tools.tool = from
            e.toggleEyedropper()
            e.gestures.down(x, y)
            assertEquals(red, e.pick?.color)
            e.gestures.up(x, y)
            assertEquals(from, e.tools.tool)
            assertEquals(null, e.pick)
        }
        assertEquals(red, e.tools.penColor)
        assertEquals(red, e.tools.highlighterColor)
        assertEquals(red, used)
        // Toggled off again: nothing changes.
        e.tools.tool = Tool.Eraser
        e.toggleEyedropper()
        e.toggleEyedropper()
        assertEquals(Tool.Eraser, e.tools.tool)
    }

    @Test
    fun eraserWidthRangeSavedColoursAndPressurePersist() = runTest {
        val store = JvmStore.open(null) { 1L }
        val io = StandardTestDispatcher(testScheduler)
        val first = AppState(store, io, this, { 1L })
        first.settings.load()
        assertEquals(EraserConfig(), first.settings.eraser)
        val eraser = EraserConfig(EraserMode.Partial, 33f, EraserFilter.HighlighterOnly, returns = true)
        first.settings.updateEraser(eraser)
        first.settings.saveColor(red)
        first.settings.saveColor(yellow)
        first.settings.removeSavedColor(red)
        first.settings.updateWidthRange(BrushIds.INK_PEN, 1f to 6f)
        first.settings.updateWidthRange(BrushIds.PENCIL, 1f to 6f)
        first.settings.updateWidthRange(BrushIds.PENCIL, null)
        first.settings.updatePressurePosition(0.75f)
        first.settings.updatePressureStrength(9f)
        advanceUntilIdle()
        val second = AppState(store, io, this, { 1L })
        second.settings.load()
        assertEquals(eraser, second.settings.eraser)
        assertEquals(listOf(yellow), second.settings.savedColors)
        assertEquals(1f to 6f, second.settings.widthRange(BrushIds.INK_PEN))
        assertEquals(0.3f to 40f, second.settings.widthRange(BrushIds.PENCIL))
        assertEquals(0.75f, second.settings.pressurePosition)
        assertEquals(1.5f, second.settings.pressureStrength)
    }

    @Test
    fun damagedEraserSettingsFallBackToDefaults() {
        assertEquals(EraserConfig(), EraserConfig.decode(null))
        assertEquals(EraserConfig(), EraserConfig.decode("nonsense|NaN|x"))
        assertEquals(EraserConfig.MAX_RADIUS, EraserConfig.decode("Stroke|999|All|false").radiusDp)
    }
}
