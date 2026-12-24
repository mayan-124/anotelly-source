package app.anotelly.core.ink

import app.anotelly.core.model.BrushSpec
import app.anotelly.core.model.Stroke
import app.anotelly.core.model.StrokePoints
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class BeautifyTest {
    private val rnd = Random(3)

    /** Builds a stroke through [pts] with a little hand jitter; [holdMs] adds a rest at the end. */
    private fun stroke(pts: List<Pair<Float, Float>>, holdMs: Int = 0, jitter: Float = 0.8f): Stroke {
        val b = StrokePoints.Builder()
        var t = 0
        for ((x, y) in pts) {
            b.add(x + (rnd.nextFloat() - 0.5f) * jitter, y + (rnd.nextFloat() - 0.5f) * jitter, 0.4f + rnd.nextFloat() * 0.3f, timeMs = t)
            t += 8
        }
        if (holdMs > 0) {
            val (x, y) = pts.last()
            b.add(x + 0.5f, y, 0.5f, timeMs = t + holdMs / 2)
            b.add(x, y + 0.5f, 0.5f, timeMs = t + holdMs)
        }
        return Stroke("s", BrushSpec("pen", -16777216, 2f), b.build())
    }

    private fun line(x0: Float, y0: Float, x1: Float, y1: Float, n: Int = 40) =
        (0..n).map { x0 + (x1 - x0) * it / n to y0 + (y1 - y0) * it / n }

    private fun ellipse(cx: Float, cy: Float, rx: Float, ry: Float, n: Int = 80) =
        (0..n).map { val a = 2 * PI * it / n; cx + rx * cos(a).toFloat() to cy + ry * sin(a).toFloat() }

    private fun rect(l: Float, t: Float, r: Float, b: Float) =
        line(l, t, r, t) + line(r, t, r, b) + line(r, b, l, b) + line(l, b, l, t)

    @Test
    fun holdIsDetectedFromTimestamps() {
        assertTrue(Beautifier.isHeld(stroke(line(0f, 0f, 100f, 10f), holdMs = 600).points))
        assertTrue(!Beautifier.isHeld(stroke(line(0f, 0f, 100f, 10f)).points))
        assertTrue(!Beautifier.isHeld(stroke(line(0f, 0f, 100f, 10f), holdMs = 200).points))
    }

    @Test
    fun heldWobblyLineBecomesStraight() {
        val wobbly = line(10f, 10f, 200f, 60f).mapIndexed { i, (x, y) -> x to y + 3f * sin(i / 3.0).toFloat() }
        val r = Beautifier.process(stroke(wobbly, holdMs = 600), smooth = true, snap = true)
        assertEquals(SnapShape.Line, r.shape)
        val p = r.stroke.points
        val x0 = p.x(0); val y0 = p.y(0); val x1 = p.x(p.size - 1); val y1 = p.y(p.size - 1)
        assertEquals(10f, x0, 3.5f); assertEquals(200f, x1, 3.5f)
        for (i in 0 until p.size) {
            // Every point on the straight line between the ends.
            assertEquals(y0 + (p.x(i) - x0) * (y1 - y0) / (x1 - x0), p.y(i), 0.05f)
        }
    }

    @Test
    fun withoutHoldNothingSnaps() {
        val r = Beautifier.process(stroke(line(0f, 0f, 100f, 0f)), smooth = false, snap = true)
        assertNull(r.shape)
    }

    @Test
    fun circleEllipseRectangleAndArrow() {
        assertEquals(SnapShape.Ellipse, Beautifier.process(stroke(ellipse(100f, 100f, 50f, 50f), 600), false, true).shape)
        assertEquals(SnapShape.Ellipse, Beautifier.process(stroke(ellipse(100f, 100f, 80f, 30f), 600), false, true).shape)
        val rr = Beautifier.process(stroke(rect(20f, 20f, 160f, 100f), 600), false, true)
        assertEquals(SnapShape.Rectangle, rr.shape)
        val b = rr.stroke.points.bounds()
        assertEquals(20f, b.left, 1.5f); assertEquals(160f, b.right, 1.5f)

        // Shaft left to right, barb up-left, back to the tip, barb down-left.
        val arrow = line(0f, 50f, 150f, 50f) + line(150f, 50f, 125f, 35f, 10) + line(125f, 35f, 150f, 50f, 10) + line(150f, 50f, 125f, 65f, 10)
        assertEquals(SnapShape.Arrow, Beautifier.process(stroke(arrow, 600, jitter = 0.4f), false, true).shape)
    }

    @Test
    fun scribbleHeldIsLeftAlone() {
        val scribble = (0..60).map { (it * 3f) to (if (it % 2 == 0) 0f else 40f) }
        assertNull(Beautifier.process(stroke(scribble, 600), false, true).shape)
    }

    @Test
    fun smoothingCalmsJitterAndKeepsEnds() {
        val s = stroke(line(0f, 0f, 200f, 0f, 100), jitter = 4f)
        val out = Beautifier.process(s, smooth = true, snap = false)
        assertNull(out.shape)
        val p = s.points
        val q = out.stroke.points
        assertEquals(p.size, q.size)
        assertEquals(p.x(0), q.x(0)); assertEquals(p.y(q.size - 1), q.y(q.size - 1))
        fun roughness(sp: StrokePoints) = (1 until sp.size - 1).sumOf { kotlin.math.abs(sp.y(it - 1) - 2 * sp.y(it) + sp.y(it + 1)).toDouble() }
        assertTrue(roughness(q) < roughness(p) * 0.5, "smoothed ${roughness(q)} vs ${roughness(p)}")
    }

    @Test
    fun offLeavesTheStrokeUntouched() {
        val s = stroke(line(0f, 0f, 100f, 0f), 600)
        assertSame(s, Beautifier.process(s, smooth = false, snap = false).stroke)
    }

    @Test
    fun restTimeIsASetting() {
        val held600 = stroke(line(0f, 0f, 100f, 10f), holdMs = 600).points
        assertTrue(Beautifier.isHeld(held600, holdMs = 450))
        assertTrue(!Beautifier.isHeld(held600, holdMs = 1000))
        val held350 = stroke(line(0f, 0f, 100f, 10f), holdMs = 350).points
        assertTrue(!Beautifier.isHeld(held350))
        assertTrue(Beautifier.isHeld(held350, holdMs = 300))
        // process() uses the given time.
        val wobbly = stroke(line(0f, 0f, 100f, 10f), holdMs = 350)
        assertTrue(Beautifier.process(wobbly, smooth = false, snap = true).shape == null)
        assertTrue(Beautifier.process(wobbly, smooth = false, snap = true, holdMs = 300).shape == SnapShape.Line)
    }
}
