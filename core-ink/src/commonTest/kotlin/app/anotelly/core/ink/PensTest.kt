package app.anotelly.core.ink

import app.anotelly.core.model.BrushIds
import app.anotelly.core.model.BrushSpec
import app.anotelly.core.model.Stroke
import app.anotelly.core.model.StrokePoints
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PensTest {
    @Test
    fun everyPresetHasItsOwnBrush() {
        val ids = PenPresets.pens.map { it.brushId }
        assertEquals(7, ids.toSet().size)
        for (p in PenPresets.pens + PenPresets.highlighter) {
            assertEquals(p.brushId, BrushCatalog.get(p.brushId).id, "${p.brushId} falls back to the pen")
            assertTrue(p.width > 0f && p.opacity in 0f..1f)
        }
        assertEquals("No pressure", PenPresets.forBrush(BrushIds.MARKER).pressureResponse)
        assertEquals("Strong pressure", PenPresets.forBrush(BrushIds.BRUSH).pressureResponse)
        assertEquals("Light pressure", PenPresets.forBrush(BrushIds.BALLPOINT).pressureResponse)
    }

    @Test
    fun newBrushWidthRanges() {
        assertEquals(0.72f, BrushCatalog.ballpoint.widthAt(1.2f, 0f), 1e-4f)
        assertEquals(0.36f, BrushCatalog.brush.widthAt(4.5f, 0f), 1e-4f)
        assertEquals(4.5f, BrushCatalog.brush.widthAt(4.5f, 1f), 1e-4f)
    }

    @Test
    fun opacityScalesAlpha() {
        assertEquals(0xFF123456.toInt(), withOpacity(0xFF123456.toInt(), 1f))
        assertEquals(0x7F123456, withOpacity(0xFF123456.toInt(), 0.5f))
    }

    @Test
    fun favoritesAndRecentColoursRoundTrip() {
        val favs = listOf(FavoritePen(BrushIds.FOUNTAIN, 0xFF1E4FD8.toInt(), 2.4f, 1f), FavoritePen(BrushIds.MARKER, 0xFFD32F2F.toInt(), 3f, 0.5f))
        assertEquals(favs, FavoritePen.decode(FavoritePen.encode(favs)))
        assertEquals(favs.take(1), FavoritePen.decode(FavoritePen.encode(favs.take(1)) + ";junk;a,b,c,d"))
        assertEquals(emptyList(), FavoritePen.decode(null))

        var recent = emptyList<Int>()
        for (c in listOf(1, 2, 3, 2)) recent = RecentColors.push(recent, c)
        assertEquals(listOf(2, 3, 1), recent)
        val many = (1..20).fold(emptyList<Int>()) { l, c -> RecentColors.push(l, c or (0xFF shl 24)) }
        assertEquals(RecentColors.MAX, many.size)
        assertEquals(many, RecentColors.decode(RecentColors.encode(many)))
    }

    @Test
    fun colorGridAndHex() {
        assertEquals(56, ColorGrid.colors.size)
        assertEquals(0xFFFF0000.toInt(), ColorGrid.hsv(0f, 1f, 1f))
        assertEquals(0xFF00FF00.toInt(), ColorGrid.hsv(120f, 1f, 1f))
        assertEquals(0xFF1E4FD8.toInt(), ColorGrid.parseHex("#1e4fd8"))
        assertEquals("#1E4FD8", ColorGrid.toHex(0xFF1E4FD8.toInt()))
        assertNull(ColorGrid.parseHex("12345"))
    }

    @Test
    fun calligraphyWidthDependsOnDirection() {
        val c = BrushCatalog.calligraphy
        // Along the nib's edge (40°) the line is thinnest, across it (130°) widest.
        val along = c.nibFactor(kotlin.math.cos(0.698f), kotlin.math.sin(0.698f))
        val across = c.nibFactor(kotlin.math.cos(2.269f), kotlin.math.sin(2.269f))
        assertEquals(c.nibThinFactor, along, 0.01f)
        assertEquals(1f, across, 0.01f)
        assertEquals(1f, BrushCatalog.pen.nibFactor(1f, 0f))

        fun height(brush: String, horizontal: Boolean): Float {
            val b = StrokePoints.Builder()
            for (i in 0..50) if (horizontal) b.add(i.toFloat(), 0f, 1f) else b.add(0f, i.toFloat(), 1f)
            val poly = StrokeOutline.polygon(Stroke("s", BrushSpec(brush, -1, 5f), b.build()))
            var lo = Float.MAX_VALUE; var hi = -Float.MAX_VALUE
            var i = if (horizontal) 1 else 0
            while (i < poly.size) { lo = minOf(lo, poly[i]); hi = maxOf(hi, poly[i]); i += 2 }
            return hi - lo
        }
        // Thickness across a horizontal stroke and a vertical one differ for the nib, not for the pen.
        assertNotEquals(height(BrushIds.CALLIGRAPHY, true), height(BrushIds.CALLIGRAPHY, false), 0.3f)
        assertEquals(height(BrushIds.PEN, true), height(BrushIds.PEN, false), 0.01f)
    }

    private fun assertNotEquals(a: Float, b: Float, tolerance: Float) =
        assertTrue(kotlin.math.abs(a - b) > tolerance, "$a and $b are within $tolerance")
}
