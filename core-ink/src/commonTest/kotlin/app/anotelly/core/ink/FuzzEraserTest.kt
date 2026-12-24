package app.anotelly.core.ink

import app.anotelly.core.model.BrushSpec
import app.anotelly.core.model.Stroke
import app.anotelly.core.model.StrokePoints
import app.anotelly.core.model.newId
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertTrue

/** Bug hunt round 3: partial eraser and the stroke eraser on random strokes. */
class FuzzEraserTest {
    private fun stroke(r: Random, n: Int, width: Float): Stroke {
        val b = StrokePoints.Builder(n)
        var x = r.nextFloat() * 300f; var y = r.nextFloat() * 300f
        for (i in 0 until n) {
            x += r.nextFloat() * 40f - 20f; y += r.nextFloat() * 40f - 20f
            b.add(x, y, r.nextFloat(), timeMs = i * 5)
        }
        return Stroke(newId(r), BrushSpec("pen", -16777216, width), b.build())
    }

    private fun segDist(px: Float, py: Float, p: StrokePoints, i: Int): Float =
        kotlin.math.sqrt(Eraser.distSqToSegment(px, py, p.x(i - 1), p.y(i - 1), p.x(i), p.y(i)))

    @Test
    fun partialEraseLeavesNothingInsideTheEraser() {
        val r = Random(21)
        repeat(3000) {
            val s = stroke(r, r.nextInt(1, 25), 0.5f + r.nextFloat() * 8f)
            val x = r.nextFloat() * 300f; val y = r.nextFloat() * 300f
            val radius = 1f + r.nextFloat() * 30f
            val pieces = Eraser.splitAt(s, x, y, radius) ?: return@repeat
            val reach = radius + s.brush.baseWidth / 2f
            for (p in pieces) {
                assertTrue(p.points.size >= 2, "piece with one point")
                for (i in 1 until p.points.size) {
                    // A kept piece must not run through the eraser circle (small slack for quantisation).
                    assertTrue(segDist(x, y, p.points, i) >= reach - 0.2f, "piece segment inside the eraser: ${segDist(x, y, p.points, i)} < $reach")
                }
            }
        }
    }

    @Test
    fun strokeEraserFindsEveryStrokeTheEraserTouches() {
        val r = Random(22)
        repeat(1000) {
            val strokes = List(6) { stroke(r, r.nextInt(1, 20), 1f + r.nextFloat() * 4f) }
            val x0 = r.nextFloat() * 300f; val y0 = r.nextFloat() * 300f
            val x1 = x0 + r.nextFloat() * 200f - 100f; val y1 = y0 + r.nextFloat() * 200f - 100f
            val radius = 2f + r.nextFloat() * 20f
            val hit = Eraser.strokesHitAlong(strokes, x0, y0, x1, y1, radius).toSet()
            // Every point of every stroke that lies on the eraser's path must be a hit.
            for (s in strokes) for (i in 0 until s.points.size) {
                val d = kotlin.math.sqrt(Eraser.distSqToSegment(s.points.x(i), s.points.y(i), x0, y0, x1, y1))
                if (d <= radius * 0.9f) assertTrue(s.id in hit, "stroke point at distance $d of radius $radius was not erased")
            }
        }
    }
}
