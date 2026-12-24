package app.anotelly.core.ui

import app.anotelly.core.ink.BrushMarks
import app.anotelly.core.ink.BrushQuality
import app.anotelly.core.ink.PenConfig
import app.anotelly.core.ink.StampConfig
import app.anotelly.core.ink.StrokeOutline
import app.anotelly.core.ink.stamp.StampParam
import app.anotelly.core.ink.stamp.StampSeed
import app.anotelly.core.ink.stamp.StampStrokes
import app.anotelly.core.model.BrushIds
import app.anotelly.core.model.BrushSpec
import app.anotelly.core.model.Stroke
import app.anotelly.core.model.StrokePoints
import app.anotelly.core.model.Template
import app.anotelly.core.storage.JvmStore
import app.anotelly.core.storage.NotebookSession
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import java.io.File
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Notes with stamp strokes (and every other pen) look the same after they are saved and reopened. */
class StampPersistenceTest {
    private var now = 1_700_000_000_000L
    private val clock = { now++ }

    private fun points(y: Float): StrokePoints {
        val b = StrokePoints.Builder(80)
        for (i in 0 until 80) b.add(40f + i * 3f, y + 14f * sin(i / 11f), 0.15f + 0.8f * i / 79f, 0.4f, 1.2f, i * 8)
        return b.build()
    }

    private fun pixels(s: Stroke): IntArray = StampStrokes.rasterize(StampStrokes.prepare(s), 2f)!!.argb

    /** What a stroke is drawn from, whatever its kind. */
    private fun assertSameLook(a: Stroke, b: Stroke) {
        if (BrushIds.isStamp(a.brush.brushId)) assertContentEquals(pixels(a), pixels(b), a.brush.brushId)
        else {
            assertContentEquals(StrokeOutline.polygon(a), StrokeOutline.polygon(b), a.brush.brushId)
            assertEquals(BrushMarks.marks(a)?.runs?.map { it.alpha }, BrushMarks.marks(b)?.runs?.map { it.alpha }, a.brush.brushId)
        }
    }

    @Test
    fun stampStrokesSurviveSavingAndReopening() = runTest {
        val file = File.createTempFile("anotelly-stamps", ".db").also { it.delete() }
        try {
            val io = StandardTestDispatcher(testScheduler)
            val store = JvmStore.open(file.path, clock)
            val id = store.createNotebook("T", template = Template.Blank)
            val session = NotebookSession(store, store.load(id), backgroundScope, io, clock)
            val e = EditorState(session, backgroundScope)
            val page = e.pages[0].id
            e.tools.stampBrushes = true
            e.tools.snapShapes = false
            var y = 60f
            val brushes = BrushIds.STAMP_ALL + listOf(BrushIds.INK_BALLPOINT, BrushIds.INK_PEN, BrushIds.INK_FOUNTAIN, BrushIds.PEN, BrushIds.PENCIL)
            for ((k, brushId) in brushes.withIndex()) {
                e.tools.selectPen(brushId)
                if (brushId == BrushIds.STAMP_PENCIL) e.tools.updateConfig(StampConfig.withParam(e.tools.penConfig, StampParam.Grain, 0.2f))
                var spec: BrushSpec = e.tools.brush()
                spec.stamp?.let { spec = spec.copy(stamp = it.copy(seed = StampSeed.fromId("live$k"))) }
                e.addStroke(page, Stroke("s$k", spec, points(y)))
                y += 50f
            }
            // A partly erased stamp stroke keeps the marks of what is left.
            e.eraseAlong(page, 160f, 40f, 160f, 80f, 6f, EraserMode.Partial)
            val before = e.strokes(page)
            assertTrue(before.size > brushes.size)
            // Undo and redo bring back the same strokes.
            e.undo()
            e.redo()
            assertEquals(before, e.strokes(page))
            session.close()
            advanceUntilIdle()

            val reopened = JvmStore.open(file.path, clock).load(id).state.strokes(page)
            assertEquals(before.map { it.id }, reopened.map { it.id })
            for ((a, b) in before.zip(reopened)) {
                assertEquals(a.brush, b.brush)
                assertSameLook(a, b)
            }
        } finally {
            file.delete()
        }
    }

    @Test
    fun brushQualityAndFrameTimeAreSaved() = runTest {
        val store = JvmStore.open(null) { 1L }
        val io = StandardTestDispatcher(testScheduler)
        val first = AppState(store, io, this, { 1L }, stampBrushes = true, brushQualitySetting = true)
        first.settings.load()
        assertEquals(BrushQuality.Balanced, first.settings.brushQuality)
        first.settings.updateBrushQuality(BrushQuality.Fast)
        first.settings.updateDiagnosticsOverlay(true)
        first.settings.updateCurrentPen(BrushIds.STAMP_CHALK)
        first.settings.updatePenConfig(PenConfig.default(BrushIds.STAMP_CHALK).copy(width = 9f))
        advanceUntilIdle()
        val second = AppState(store, io, this, { 1L }, stampBrushes = true, brushQualitySetting = true)
        second.settings.load()
        assertEquals(BrushQuality.Fast, second.settings.brushQuality)
        assertTrue(second.settings.diagnosticsOverlay)
        assertEquals(BrushIds.STAMP_CHALK, second.settings.currentPen)
        assertEquals(9f, second.settings.penConfigs.getValue(BrushIds.STAMP_CHALK).width)
    }
}
