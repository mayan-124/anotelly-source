package app.anotelly.core.ui

import app.anotelly.core.ink.StampConfig
import app.anotelly.core.ink.stamp.StampParam
import app.anotelly.core.ink.stamp.StampStrokes
import app.anotelly.core.model.BrushIds
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class StampToolsTest {
    @Test
    fun platformsWithoutTheStampRendererDoNotOfferThem() {
        val t = ToolState()
        assertFalse(t.pens.any { BrushIds.isStamp(it.brushId) })
        t.selectPen(BrushIds.STAMP_CHALK)
        assertEquals(BrushIds.INK_PEN, t.penBrushId)
        t.cycleStampBrush(true)
        assertEquals(BrushIds.INK_PEN, t.penBrushId)
    }

    @Test
    fun aStampBrushDrawsWithItsSelectedPreset() {
        val t = ToolState().apply { stampBrushes = true }
        assertEquals(6, t.pens.count { BrushIds.isStamp(it.brushId) })
        t.selectPen(BrushIds.STAMP_PENCIL)
        t.updateConfig(StampConfig.withParam(t.penConfig, StampParam.Grain, 0.2f).copy(width = 3f, opacity = 0.5f))
        val b = t.brush()
        assertEquals(BrushIds.STAMP_PENCIL, b.brushId)
        assertEquals(3f, b.baseWidth)
        assertEquals(mapOf(StampParam.Grain.key to 0.2f), b.stamp!!.params)
        assertEquals(0x7F, b.colorArgb ushr 24)
        // What the stroke will be drawn with is what the panel shows.
        assertEquals(StampConfig.preset(t.penConfig), StampStrokes.preset(b))
    }

    @Test
    fun brushesCycleAndThePreviousPenIsRemembered() {
        val t = ToolState().apply { stampBrushes = true }
        t.selectPen(BrushIds.INK_FOUNTAIN)
        t.cycleStampBrush(true)
        assertEquals(BrushIds.STAMP_ALL[0], t.penBrushId)
        assertEquals(BrushIds.INK_FOUNTAIN, t.previousPenId)
        t.cycleStampBrush(true)
        assertEquals(BrushIds.STAMP_ALL[1], t.penBrushId)
        t.cycleStampBrush(false); t.cycleStampBrush(false)
        assertEquals(BrushIds.STAMP_ALL.last(), t.penBrushId)
    }

    @Test
    fun thePreviewUsesTheStampPreset() {
        val c = StampConfig.withParam(app.anotelly.core.ink.PenConfig.default(BrushIds.STAMP_PAINT), StampParam.Flow, 0.9f)
        val s = previewStroke(c)
        assertEquals(0.9f, StampStrokes.preset(s.brush).flow)
        assertTrue(StampStrokes.prepare(s).dabs.size > 50)
    }
}
