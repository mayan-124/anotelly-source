package app.anotelly.core.ui

import app.anotelly.core.ink.PenConfig
import app.anotelly.core.ink.StrokeOutline
import app.anotelly.core.model.BrushIds
import app.anotelly.core.model.BrushSpec
import app.anotelly.core.model.Stroke
import app.anotelly.core.model.StrokeFeel
import app.anotelly.core.model.StrokePoints
import app.anotelly.core.model.Template
import app.anotelly.core.storage.JvmStore
import app.anotelly.core.storage.NotebookSession
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class PenSettingsTest {
    private var now = 1_700_000_000_000L
    private val clock = { now++ }

    @Test
    fun eachPenKeepsItsOwnSettings() {
        val t = ToolState()
        t.selectPen(BrushIds.INK_PEN)
        t.penWidth = 3.3f
        t.penColor = 0xFFD32F2F.toInt()
        t.updateConfig(t.penConfig.copy(sensitivity = 0.2f, tip = 0.5f))
        t.selectPen(BrushIds.PENCIL)
        assertEquals(PenConfig.default(BrushIds.PENCIL).width, t.penWidth)
        assertEquals(PenConfig.default(BrushIds.PENCIL).color, t.penColor)
        t.penWidth = 0.9f
        t.selectPen(BrushIds.INK_PEN)
        assertEquals(3.3f, t.penWidth)
        assertEquals(0xFFD32F2F.toInt(), t.penColor)
        assertEquals(StrokeFeel(sensitivity = 0.2f, tip = 0.5f), t.brush().feel)
        t.selectPen(BrushIds.PENCIL)
        assertEquals(0.9f, t.penWidth)
        // The highlighter has its own too.
        t.tool = Tool.Highlighter
        t.highlighterWidth = 20f
        assertEquals(20f, t.brush().baseWidth)
        assertEquals(BrushIds.HIGHLIGHTER, t.brush().brushId)
        // Reset puts one pen back without touching the others.
        t.selectPen(BrushIds.INK_PEN)
        t.resetConfig(BrushIds.INK_PEN)
        assertEquals(PenConfig.default(BrushIds.INK_PEN), t.penConfig)
        assertEquals(0.9f, t.config(BrushIds.PENCIL).width)
        assertEquals(20f, t.highlighterWidth)
    }

    @Test
    fun changesAreReportedOnceAndClamped() {
        val t = ToolState()
        val seen = ArrayList<PenConfig>()
        t.onPenConfigChanged = { seen += it }
        t.penWidth = 100f
        assertEquals(PenConfig.MAX_WIDTH, t.penWidth)
        t.penWidth = 100f // same clamped value: nothing new
        assertEquals(1, seen.size)
        var picked: String? = null
        t.onPenSelected = { picked = it }
        t.selectPen(BrushIds.MARKER)
        assertEquals(BrushIds.MARKER, picked)
    }

    @Test
    fun stabilityIsAppliedWhenAStrokeIsFinishedAndFeelIsKept() = runTest {
        val store = JvmStore.open(null, clock)
        val id = store.createNotebook("T", template = Template.Blank)
        val e = EditorState(NotebookSession(store, store.load(id), backgroundScope, StandardTestDispatcher(testScheduler), clock), backgroundScope)
        val page = e.pages[0].id
        e.tools.snapShapes = false
        val b = StrokePoints.Builder(60)
        for (i in 0 until 60) b.add(100f + i * 3f, 200f + if (i % 2 == 0) 2f else -2f, 0.5f, 0f, 0f, i * 8)
        val raw = b.build()
        val feel = StrokeFeel(sensitivity = 0.5f, tip = 0.4f)
        e.tools.updateConfig(e.tools.penConfig.copy(stability = 0.8f))
        e.addStroke(page, Stroke("a", BrushSpec(BrushIds.INK_PEN, -16777216, 2f, feel), raw))
        val stored = e.strokes(page).single()
        assertEquals(feel, stored.brush.feel)
        assertNotEquals(raw, stored.points)
        assertTrue(abs(stored.points.y(30) - 200f) < 1f, "y ${stored.points.y(30)}")
        // Stability 0 stores the points as written.
        e.tools.updateConfig(e.tools.penConfig.copy(stability = 0f))
        e.addStroke(page, Stroke("b", BrushSpec(BrushIds.INK_PEN, -16777216, 2f), raw))
        assertEquals(raw, e.strokes(page).last().points)
        e.undo()
        assertEquals(1, e.strokes(page).size)
    }

    @Test
    fun penSettingsPersistAndReachTheNextNotebook() = runTest {
        val store = JvmStore.open(null) { 1L }
        val io = StandardTestDispatcher(testScheduler)
        val first = AppState(store, io, this, { 1L })
        first.settings.load()
        val custom = PenConfig.default(BrushIds.BRUSH).copy(width = 7f, stability = 0.6f, prediction = false).withColorAdded(0xFF00897B.toInt())
        // A burst of slider changes: only the last value matters.
        for (w in 1..20) first.settings.updatePenConfig(custom.copy(width = w.toFloat()))
        first.settings.updatePenConfig(custom)
        first.settings.updateCurrentPen(BrushIds.BRUSH)
        advanceUntilIdle()
        val second = AppState(store, io, this, { 1L })
        second.settings.load()
        assertEquals(custom, second.settings.penConfigs[BrushIds.BRUSH])
        assertEquals(PenConfig.default(BrushIds.INK_PEN), second.settings.penConfigs[BrushIds.INK_PEN])
        assertEquals(BrushIds.BRUSH, second.settings.currentPen)
    }

    @Test
    fun previewDrawsWithTheSettings() {
        val c = PenConfig.default(BrushIds.INK_PEN)
        val plain = previewStroke(c)
        assertEquals(c.feel, plain.brush.feel)
        val thick = previewStroke(c.copy(width = 10f))
        fun span(s: Stroke): Float { val p = StrokeOutline.polygon(s); var lo = Float.MAX_VALUE; var hi = -Float.MAX_VALUE; for (i in 1 until p.size step 2) { lo = minOf(lo, p[i]); hi = maxOf(hi, p[i]) }; return hi - lo }
        assertTrue(span(thick) > span(plain) + 5f)
        assertFalse(previewStroke(c.copy(stability = 1f)).points == plain.points)
        assertEquals("2.4 pt", formatWidth(2.4f))
        assertEquals("12 pt", formatWidth(12f))
    }
}
