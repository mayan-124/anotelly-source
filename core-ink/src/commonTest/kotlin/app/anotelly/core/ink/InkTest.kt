package app.anotelly.core.ink

import app.anotelly.core.model.BrushIds
import app.anotelly.core.model.BrushSpec
import app.anotelly.core.model.Stroke
import app.anotelly.core.model.StrokePoints
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class InkTest {
    private val brush = BrushSpec(BrushIds.PEN, 0xFF000000.toInt(), 2f)

    /** Horizontal line from (0, 0) to (100, 0), one point per unit. */
    private fun line(id: String = "s"): Stroke {
        val b = StrokePoints.Builder()
        for (i in 0..100) b.add(i.toFloat(), 0f, 0.5f, timeMs = i)
        return Stroke(id, brush, b.build())
    }

    @Test
    fun strokeEraserHitsOnlyNearbyStrokes() {
        val s = line()
        assertTrue(Eraser.hits(s, 50f, 3f, 2.5f)) // 3 away, reach = 2.5 + 1
        assertTrue(!Eraser.hits(s, 50f, 5f, 2.5f))
        assertTrue(!Eraser.hits(s, 200f, 0f, 5f))
    }

    @Test
    fun fastEraserMoveDoesNotSkipStrokes() {
        val vertical = Stroke("v", brush, StrokePoints.Builder().add(50f, -50f, 1f).add(50f, 50f, 1f).build())
        val other = line("far").let { Stroke("far", brush, it.points.translated(0f, 500f)) }
        // Eraser jumps from x=0 to x=100 between two events, crossing the vertical stroke.
        val hit = Eraser.strokesHitAlong(listOf(vertical, other), 0f, 0f, 100f, 0f, 2f)
        assertEquals(listOf("v"), hit)
    }

    @Test
    fun partialEraserSplitsAStrokeInTwo() {
        var n = 0
        val pieces = Eraser.splitAt(line(), 50f, 0f, 5f) { "piece${n++}" }!!
        assertEquals(2, pieces.size)
        val left = pieces[0].points
        val right = pieces[1].points
        assertEquals(0f, left.x(0))
        assertTrue(left.x(left.size - 1) < 45f)
        assertTrue(right.x(0) > 55f)
        assertEquals(100f, right.x(right.size - 1))
        assertEquals(0, right.timeMs(0)) // times re-based
        assertEquals(brush, pieces[1].brush)
    }

    @Test
    fun partialEraserOnEndAndMissCases() {
        assertNull(Eraser.splitAt(line(), 50f, 30f, 5f))
        val pieces = Eraser.splitAt(line(), 100f, 0f, 10f)!!
        assertEquals(1, pieces.size)
        // Erasing a whole short stroke leaves nothing.
        val dot = Stroke("d", brush, StrokePoints.Builder().add(1f, 1f, 1f).add(1.5f, 1f, 1f).build())
        assertEquals(emptyList(), Eraser.splitAt(dot, 1f, 1f, 5f))
    }

    @Test
    fun outlineIsClosedAndCoversTheStroke() {
        val poly = StrokeOutline.polygon(line())
        assertTrue(poly.size > 100 * 4)
        var minY = Float.MAX_VALUE; var maxY = -Float.MAX_VALUE
        for (i in 1 until poly.size step 2) { minY = minOf(minY, poly[i]); maxY = maxOf(maxY, poly[i]) }
        val half = BrushCatalog.pen.widthAt(2f, 0.5f) / 2f
        assertEquals(-half, minY, 0.01f)
        assertEquals(half, maxY, 0.01f)
        val dot = Stroke("d", brush, StrokePoints.Builder().add(5f, 5f, 1f).build())
        assertEquals(32, StrokeOutline.polygon(dot).size)
    }

    @Test
    fun pressureCurveAndWidth() {
        assertEquals(0.25f, PressureCurve(2f).apply(0.5f))
        assertEquals(0.5f, PressureCurve.Linear.apply(0.5f))
        assertEquals(1f, PressureCurve.Linear.apply(3f))
        assertEquals(2f, BrushCatalog.pen.widthAt(2f, 1f))
        assertEquals(2f * 0.15f, BrushCatalog.pen.widthAt(2f, 0f), 1e-6f)
        assertEquals(14f, BrushCatalog.highlighter.widthAt(14f, 0f))
        assertEquals(BrushCatalog.pen, BrushCatalog.get("some-future-brush"))
    }

    @Test
    fun normalizerSimulatesPressureFromSpeed() {
        val n = DefaultInputNormalizer()
        n.onRaw(RawPenEvent(PointerKind.Finger, 0f, 0f, null, timeMs = 0, down = true))
        var slow = 0f
        for (i in 1..20) slow = n.onRaw(RawPenEvent(PointerKind.Finger, i * 0.1f, 0f, null, timeMs = i * 10L)).single().pressure
        n.onRaw(RawPenEvent(PointerKind.Finger, 0f, 0f, null, timeMs = 0, down = true))
        var fast = 0f
        for (i in 1..20) fast = n.onRaw(RawPenEvent(PointerKind.Finger, i * 40f, 0f, null, timeMs = i * 10L)).single().pressure
        assertTrue(slow > fast, "slow=$slow fast=$fast")
        // Real pressure passes through.
        assertEquals(0.7f, n.onRaw(RawPenEvent(PointerKind.Stylus, 0f, 0f, 0.7f, timeMs = 0)).single().pressure)
    }

    @Test
    fun recorderBuildsAStrokeWithRelativeTimes() {
        val r = StrokeRecorder()
        r.begin(brush, InkSample(1f, 2f, 0.5f, 0f, 0f, 1000))
        r.add(InkSample(3f, 4f, 0.6f, 0f, 0f, 1016))
        val s = r.finish("id1")
        assertEquals("id1", s.id)
        assertEquals(2, s.points.size)
        assertEquals(16, s.points.timeMs(1))
        assertTrue(!r.isActive)
    }
}
