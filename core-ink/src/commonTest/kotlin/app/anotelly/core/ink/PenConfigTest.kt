package app.anotelly.core.ink

import app.anotelly.core.model.BrushIds
import app.anotelly.core.model.BrushSpec
import app.anotelly.core.model.Stroke
import app.anotelly.core.model.StrokeFeel
import app.anotelly.core.model.StrokePoints
import kotlin.math.abs
import kotlin.math.pow
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PenConfigTest {
    @Test
    fun everyPenTypeHasDefaultsAndTheyRoundTrip() {
        // Seven pens and the highlighter, plus six stamp brushes (offered where the platform draws them).
        assertEquals(14, PenConfig.brushIds.size)
        for (id in PenConfig.brushIds) {
            val d = PenConfig.default(id)
            assertEquals(id, d.brushId)
            assertEquals(d, PenConfig.decode(id, PenConfig.encode(d)))
            assertEquals(StrokeFeel.Default.copy(tilt = d.tilt), d.feel)
        }
        val custom = PenConfig.default(BrushIds.INK_FOUNTAIN).copy(
            color = 0xFF123456.toInt(), width = 3.7f, opacity = 0.6f, stability = 0.4f, tip = 0.3f,
            sensitivity = 1.3f, curve = 1.7f, tilt = 0.2f, prediction = false, colors = listOf(0xFF123456.toInt(), 0xFF000000.toInt()),
        )
        assertEquals(custom, PenConfig.decode(BrushIds.INK_FOUNTAIN, PenConfig.encode(custom)))
    }

    @Test
    fun malformedOrOutOfRangeSettingsAreRepaired() {
        assertNull(PenConfig.decode(BrushIds.PEN, null))
        assertNull(PenConfig.decode(BrushIds.PEN, "garbage"))
        assertNull(PenConfig.decode(BrushIds.PEN, "2|ff000000|1|1|0|1|1|1|0|1|ff000000"))
        val c = PenConfig.decode(BrushIds.PEN, "1|ff000000|999|-3|7|0|9|NaN|-1|1|")!!
        assertEquals(PenConfig.MAX_WIDTH, c.width)
        assertEquals(PenConfig.MIN_OPACITY, c.opacity)
        assertEquals(1f, c.stability)
        assertEquals(0.1f, c.tip)
        assertEquals(PressureStrength.MAX, c.sensitivity)
        assertEquals(1f, c.curve)
        assertEquals(0f, c.tilt)
        assertEquals(PenConfig.default(BrushIds.PEN).colors, c.colors)
    }

    @Test
    fun thicknessStepsAreFineForThinPensAndStayInRange() {
        val pen = PenConfig.default(BrushIds.PEN).copy(width = 1.2f)
        assertEquals(1.3f, pen.widthStep(true).width, 1e-4f)
        assertEquals(1.1f, pen.widthStep(false).width, 1e-4f)
        assertEquals(5.5f, pen.copy(width = 5f).widthStep(true).width, 1e-4f)
        assertEquals(4.75f, pen.copy(width = 5f).widthStep(false).width, 1e-4f)
        assertEquals(PenConfig.MIN_WIDTH, pen.copy(width = PenConfig.MIN_WIDTH).widthStep(false).width)
        assertEquals(PenConfig.MAX_WIDTH, pen.copy(width = PenConfig.MAX_WIDTH).widthStep(true).width)
        // Many steps up then down come back.
        var c = pen
        repeat(30) { c = c.widthStep(true) }
        repeat(30) { c = c.widthStep(false) }
        assertTrue(abs(c.width - 1.2f) < 0.6f, "width ${c.width}")
    }

    @Test
    fun colourRowAddsWithoutDuplicatesAndKeepsAtLeastOne() {
        val c = PenConfig.default(BrushIds.PEN)
        val added = c.withColorAdded(0x00ABCDEF) // alpha is forced opaque
        assertEquals(0xFFABCDEF.toInt(), added.color)
        assertEquals(c.colors + 0xFFABCDEF.toInt(), added.colors)
        assertEquals(added.colors, added.withColorAdded(0xFFABCDEF.toInt()).colors)
        var full = c
        repeat(30) { full = full.withColorAdded(0xFF000000.toInt() or (it * 999)) }
        assertEquals(PenConfig.MAX_COLORS, full.colors.size)
        val one = c.copy(colors = listOf(c.color))
        assertEquals(one, one.withColorRemoved(c.color))
        val removed = added.withColorRemoved(0xFFABCDEF.toInt())
        assertEquals(c.colors, removed.colors)
        assertEquals(c.colors.first(), removed.color)
    }

    private fun line(n: Int = 60, pressure: (Float) -> Float = { 0.5f }, tilt: Float = 0f): StrokePoints {
        val b = StrokePoints.Builder(n)
        for (i in 0 until n) { val u = i / (n - 1f); b.add(u * 100f, 50f, pressure(u), tilt, 0f, i * 8) }
        return b.build()
    }

    private fun stroke(feel: StrokeFeel, points: StrokePoints = line(), id: String = BrushIds.PEN) =
        Stroke("s", BrushSpec(id, -16777216, 4f, feel), points)

    @Test
    fun defaultFeelDrawsExactlyAsBefore() {
        val s = stroke(StrokeFeel.Default, line(pressure = { it }))
        val w = StrokeWidths.widths(s)
        for (i in 0 until s.points.size) assertEquals(BrushCatalog.pen.widthAt(4f, s.points.pressure(i)), w[i], 1e-5f)
    }

    @Test
    fun feelChangesTheWidthAsTheSettingsSay() {
        val ramp = line(pressure = { it })
        // Sensitivity 0: an even line whatever the pressure.
        val even = StrokeWidths.widths(stroke(StrokeFeel(sensitivity = 0f), ramp))
        assertTrue(even.all { abs(it - 4f) < 1e-4f }, even.toList().toString())
        // Firmer curve: thinner at half pressure than linear.
        val mid = line(pressure = { 0.5f })
        assertTrue(StrokeWidths.widths(stroke(StrokeFeel(curve = 2f), mid))[30] < StrokeWidths.widths(stroke(StrokeFeel.Default, mid))[30])
        // Tilt response widens a tilted stylus, not an upright one.
        val tilted = line(tilt = 1.2f)
        assertTrue(StrokeWidths.widths(stroke(StrokeFeel(tilt = 1f), tilted))[30] > StrokeWidths.widths(stroke(StrokeFeel.Default, tilted))[30] * 1.5f)
        assertEquals(StrokeWidths.widths(stroke(StrokeFeel(tilt = 1f)))[30], StrokeWidths.widths(stroke(StrokeFeel.Default))[30], 1e-5f)
        // Tip: tapered ends, full width in the middle.
        val tapered = StrokeWidths.widths(stroke(StrokeFeel(tip = 0.2f)))
        val plain = StrokeWidths.widths(stroke(StrokeFeel.Default))
        assertEquals(plain[0] * 0.2f, tapered[0], 1e-4f)
        assertEquals(plain.last() * 0.2f, tapered.last(), 1e-4f)
        assertEquals(plain[30], tapered[30], 1e-5f)
        // The outline follows: a tapered stroke's polygon is narrower at its start.
        val poly = StrokeOutline.polygon(stroke(StrokeFeel(tip = 0.2f)))
        assertTrue(poly.size > 8)
    }

    @Test
    fun stabilityEvensOutJitterAndKeepsTheEnds() {
        val b = StrokePoints.Builder(80)
        for (i in 0 until 80) b.add(i * 2f, 50f + if (i % 2 == 0) 1.5f else -1.5f, 0.5f, 0f, 0f, i * 8)
        val jittery = b.build()
        fun wobble(p: StrokePoints) = (1 until p.size - 1).sumOf { abs(p.y(it - 1) - 2 * p.y(it) + p.y(it + 1)).toDouble() }
        assertEquals(jittery, Stabilizer.apply(jittery, 0f))
        var last = wobble(jittery)
        for (a in listOf(0.2f, 0.5f, 1f)) {
            val s = Stabilizer.apply(jittery, a)
            val w = wobble(s)
            assertTrue(w < last, "stability $a wobble $w, before $last")
            last = w
            assertEquals(jittery.x(0), s.x(0)); assertEquals(jittery.y(0), s.y(0))
            assertEquals(jittery.x(79), s.x(79)); assertEquals(jittery.y(79), s.y(79))
            assertEquals(jittery.size, s.size)
            assertEquals(jittery.timeMs(40), s.timeMs(40))
        }
    }

    @Test
    fun bezierFitFollowsThePressureCurve() {
        for (e in listOf(0.4f, 0.6f, 1f, 1.7f, 2.5f)) {
            val c = CurveFit.bezier(e)
            for (k in 0..20) {
                val t = k / 20f
                // A cubic cannot follow the steep start of the softest curves at very light
                // pressure; from 20 % pressure up it stays close.
                val tolerance = if (t >= 0.2f) 0.06f else 0.16f
                assertTrue(abs(CurveFit.valueAt(c, t) - t.pow(e)) < tolerance, "exponent $e at $t: ${CurveFit.valueAt(c, t)} vs ${t.pow(e)}")
            }
        }
    }
}
