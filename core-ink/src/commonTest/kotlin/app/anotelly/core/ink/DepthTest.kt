package app.anotelly.core.ink

import app.anotelly.core.model.BrushIds
import app.anotelly.core.model.BrushSpec
import app.anotelly.core.model.Stroke
import app.anotelly.core.model.StrokeFeel
import app.anotelly.core.model.StrokePoints
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DepthTest {
    @Test
    fun typedWidthsAreReadExactlyOrRefused() {
        assertEquals(2.45f, WidthRange.parse("2.45"))
        assertEquals(2.4f, WidthRange.parse(" 2,4 pt "))
        assertEquals(PenConfig.MAX_WIDTH, WidthRange.parse("40"))
        for (bad in listOf("", "abc", "0", "0.1", "41", "-3", "NaN")) assertNull(WidthRange.parse(bad), bad)
    }

    @Test
    fun sliderRangeStaysUsableAndRoundTrips() {
        assertEquals(1f to 5f, WidthRange.clamp(5f, 1f))
        val tight = WidthRange.clamp(40f, 40f)
        assertTrue(tight.first < tight.second && tight.second <= PenConfig.MAX_WIDTH)
        val r = 0.5f to 8f
        assertEquals(0f, WidthRange.position(0.3f, r))
        assertEquals(1f, WidthRange.position(20f, r))
        assertEquals(2f, WidthRange.widthAt(WidthRange.position(2f, r), r), 0.011f)
        assertEquals(r, WidthRange.decode(WidthRange.encode(r)))
        assertNull(WidthRange.decode(""))
        assertNull(WidthRange.decode("a,b"))
    }

    @Test
    fun hexAndHsv() {
        assertEquals(0xFFFFAA00.toInt(), ColorGrid.parseHex("#fa0"))
        assertNull(ColorGrid.parseHex("#-12345"))
        assertNull(ColorGrid.parseHex("#ggg"))
        for (c in ColorGrid.colors) {
            val h = ColorGrid.toHsv(c)
            val back = ColorGrid.hsv(h[0], h[1], h[2])
            for (shift in listOf(16, 8, 0)) assertTrue(abs(((c shr shift) and 0xFF) - ((back shr shift) and 0xFF)) <= 1, ColorGrid.toHex(c))
        }
    }

    @Test
    fun savedColoursHaveNoDuplicatesAndACap() {
        var list = emptyList<Int>()
        for (i in 0 until SavedColors.MAX + 5) list = SavedColors.add(list, i)
        assertEquals(SavedColors.MAX, list.size)
        assertEquals(list, SavedColors.add(list, list.last()))
        assertEquals(list, SavedColors.decode(SavedColors.encode(list)))
    }

    @Test
    fun eraserFilters() {
        assertTrue(EraserFilter.PenOnly.accepts(BrushIds.INK_PEN))
        assertTrue(!EraserFilter.PenOnly.accepts(BrushIds.HIGHLIGHTER))
        assertTrue(EraserFilter.HighlighterOnly.accepts(BrushIds.HIGHLIGHTER))
        assertTrue(!EraserFilter.HighlighterOnly.accepts(BrushIds.PENCIL))
        assertTrue(EraserFilter.All.accepts(BrushIds.HIGHLIGHTER))
    }

    /** Android folds the device settings into the feel; that must give the widths Windows draws. */
    @Test
    fun deviceSettingsInTheFeelMatchDeviceSettingsAtDrawing() {
        val points = StrokePoints.Builder().apply { for (i in 0..10) add(i * 5f, 0f, i / 10f, timeMs = i * 8) }.build()
        val curve = pressureCurve(0.8f)
        for (id in listOf(BrushIds.PENCIL, BrushIds.BRUSH)) {
            val s = Stroke("s", BrushSpec(id, -1, 3f, StrokeFeel(sensitivity = 0.8f, curve = 1.2f)), points)
            val direct = StrokeWidths.widths(s, curve, 0.7f)
            val folded = StrokeWidths.widths(s.copy(brush = s.brush.copy(feel = s.brush.feel.onDevice(curve, 0.7f))))
            for (i in direct.indices) assertEquals(direct[i], folded[i], 0.001f)
        }
        assertEquals(1f, pressureCurve(0.5f).exponent, 0.0001f)
    }
}
