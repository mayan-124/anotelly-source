package app.anotelly.core.ink

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Width at pressure 0, 0.25, 0.5, 0.75 and 1 for every brush. These numbers are the contract
 * between the platforms: Windows draws with them, both platforms export with them, and Android's
 * live ink brush families are built from the same ranges.
 */
class WidthMappingTest {
    private val pressures = listOf(0f, 0.25f, 0.5f, 0.75f, 1f)

    private fun widths(def: BrushDef, base: Float = def.defaultWidth, curve: PressureCurve = PressureCurve.Linear, strength: Float = 1f) =
        pressures.map { def.widthAt(base, it, curve, strength) }

    private fun assertWidths(expected: List<Float>, actual: List<Float>) {
        assertEquals(expected.size, actual.size)
        expected.zip(actual).forEachIndexed { i, (e, a) -> assertEquals(e, a, 1e-4f, "at pressure ${pressures[i]}: $actual") }
    }

    @Test
    fun penIs15To100PercentOf24Points() {
        assertEquals(2.4f, BrushCatalog.pen.defaultWidth)
        // 2.4 × (0.15 + 0.85 p)
        assertWidths(listOf(0.36f, 0.87f, 1.38f, 1.89f, 2.4f), widths(BrushCatalog.pen))
    }

    @Test
    fun pencilIs35To100Percent() {
        // 1.2 × (0.35 + 0.65 p)
        assertWidths(listOf(0.42f, 0.615f, 0.81f, 1.005f, 1.2f), widths(BrushCatalog.pencil))
    }

    @Test
    fun fountainIs20To100Percent() {
        // 2.4 × (0.2 + 0.8 p)
        assertWidths(listOf(0.48f, 0.96f, 1.44f, 1.92f, 2.4f), widths(BrushCatalog.fountain))
    }

    @Test
    fun markerAndHighlighterStayConstant() {
        assertWidths(List(5) { 3f }, widths(BrushCatalog.marker))
        assertWidths(List(5) { 14f }, widths(BrushCatalog.highlighter))
        assertWidths(List(5) { 3f }, widths(BrushCatalog.marker, strength = 1.5f))
    }

    @Test
    fun widthIsProportionalToTheChosenBaseWidth() {
        assertWidths(listOf(0.75f, 1.8125f, 2.875f, 3.9375f, 5f), widths(BrushCatalog.pen, base = 5f))
    }

    @Test
    fun strengthScalesThePressureRange() {
        val pen = BrushCatalog.pen
        assertWidths(List(5) { 2.4f }, widths(pen, strength = 0f))
        // Half strength: 1 - 0.85 × 0.5 = 0.575 at zero pressure.
        assertWidths(listOf(1.38f, 1.635f, 1.89f, 2.145f, 2.4f), widths(pen, strength = 0.5f))
        // Above 1 the range widens, but zero pressure never goes below 5 %.
        assertEquals(PressureStrength.MIN_FACTOR, pen.minWidthFactor(1.5f), 1e-6f)
        assertEquals(1f - 0.65f * 1.2f, BrushCatalog.pencil.minWidthFactor(1.2f), 1e-6f)
        assertEquals(PressureStrength.MIN_FACTOR, BrushCatalog.pencil.minWidthFactor(1.5f), 1e-6f)
        assertEquals(pen.minWidthFactor(PressureStrength.MAX), pen.minWidthFactor(99f), "clamped")
        assertEquals(1f, pen.minWidthFactor(-1f), "negative strength is constant width")
    }

    @Test
    fun curveAndStrengthCombine() {
        val soft = PressureCurve(0.5f)
        val w = widths(BrushCatalog.pen, curve = soft)
        assertEquals(0.36f, w[0], 1e-4f)
        assertEquals(2.4f, w[4], 1e-4f)
        assertTrue(w[1] > widths(BrushCatalog.pen)[1], "a soft curve widens light strokes")
        // Width never decreases as pressure rises.
        for (s in listOf(0f, 0.5f, 1f, 1.5f)) {
            val ws = (0..20).map { BrushCatalog.pen.widthAt(2.4f, it / 20f, soft, s) }
            assertTrue(ws.zipWithNext().all { (a, b) -> b >= a - 1e-6f }, "monotonic at strength $s")
        }
    }
}
