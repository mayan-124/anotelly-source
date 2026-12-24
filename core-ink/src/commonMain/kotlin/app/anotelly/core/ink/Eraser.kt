package app.anotelly.core.ink

import app.anotelly.core.model.BrushIds
import app.anotelly.core.model.Rect
import app.anotelly.core.model.Stroke
import app.anotelly.core.model.StrokePoints
import app.anotelly.core.model.newId
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.sqrt

/** Which ink the eraser removes. */
enum class EraserFilter(val label: String) {
    All("All"), PenOnly("Pen only"), HighlighterOnly("Highlighter only");

    fun accepts(brushId: String): Boolean = when (this) {
        All -> true
        PenOnly -> brushId != BrushIds.HIGHLIGHTER
        HighlighterOnly -> brushId == BrushIds.HIGHLIGHTER
    }
}

/** Eraser hit-testing on model strokes. All values in page units. */
object Eraser {

    /** Squared distance from (px, py) to segment (ax, ay)-(bx, by). */
    fun distSqToSegment(px: Float, py: Float, ax: Float, ay: Float, bx: Float, by: Float): Float {
        val dx = bx - ax
        val dy = by - ay
        val len = dx * dx + dy * dy
        val t = if (len == 0f) 0f else (((px - ax) * dx + (py - ay) * dy) / len).coerceIn(0f, 1f)
        val cx = ax + t * dx - px
        val cy = ay + t * dy - py
        return cx * cx + cy * cy
    }

    /** True if the eraser circle at (x, y) with [radius] touches the stroke's inked area. */
    fun hits(stroke: Stroke, x: Float, y: Float, radius: Float): Boolean {
        val reach = radius + stroke.brush.baseWidth / 2f
        if (!stroke.bounds().inflate(radius).contains(x, y)) return false
        val p = stroke.points
        if (p.size == 1) return distSqToSegment(x, y, p.x(0), p.y(0), p.x(0), p.y(0)) <= reach * reach
        for (i in 1 until p.size) {
            if (distSqToSegment(x, y, p.x(i - 1), p.y(i - 1), p.x(i), p.y(i)) <= reach * reach) return true
        }
        return false
    }

    /**
     * Stroke eraser: ids of strokes touched by an eraser moving from (x0, y0) to (x1, y1).
     * The path is sampled every radius/2 so fast eraser moves do not skip strokes.
     */
    fun strokesHitAlong(strokes: List<Stroke>, x0: Float, y0: Float, x1: Float, y1: Float, radius: Float): List<String> {
        val pathBounds = Rect(minOf(x0, x1), minOf(y0, y1), maxOf(x0, x1), maxOf(y0, y1)).inflate(radius)
        val samples = samplePath(x0, y0, x1, y1, radius)
        val out = ArrayList<String>()
        for (s in strokes) {
            if (!s.bounds().intersects(pathBounds)) continue
            var i = 0
            while (i < samples.size) {
                if (hits(s, samples[i], samples[i + 1], radius)) { out += s.id; break }
                i += 2
            }
        }
        return out
    }

    private fun samplePath(x0: Float, y0: Float, x1: Float, y1: Float, radius: Float): FloatArray {
        val dx = x1 - x0
        val dy = y1 - y0
        val n = max(1, ceil(sqrt(dx * dx + dy * dy) / max(radius / 2f, 0.01f)).toInt())
        return FloatArray((n + 1) * 2) { k ->
            val i = k / 2
            val t = i / n.toFloat()
            if (k % 2 == 0) x0 + dx * t else y0 + dy * t
        }
    }

    /**
     * Partial eraser: removes the parts of [stroke] within [radius] of (x, y).
     * Returns null when the stroke is untouched, otherwise the remaining pieces (possibly
     * empty) as new strokes with new ids and the same brush. Pieces of a stamp-brush stroke keep
     * exactly the dabs they had ([app.anotelly.core.ink.stamp.StampStrokes.piece]).
     */
    fun splitAt(stroke: Stroke, x: Float, y: Float, radius: Float, idGen: () -> String = { newId() }): List<Stroke>? {
        if (!hits(stroke, x, y, radius)) return null
        val reach = radius + stroke.brush.baseWidth / 2f
        val pts = densify(stroke.points, x, y, reach)
        val pieces = ArrayList<Stroke>()
        var start = -1
        for (i in 0..pts.size) {
            val erased = i == pts.size || run {
                val dx = pts.x(i) - x
                val dy = pts.y(i) - y
                dx * dx + dy * dy <= reach * reach
            }
            if (!erased && start < 0) start = i
            if (erased && start >= 0) {
                if (i - start >= 2) pieces += app.anotelly.core.ink.stamp.StampStrokes.piece(stroke, idGen(), pts, start, i)
                start = -1
            }
        }
        return pieces
    }

    /** Inserts interpolated points on segments near the eraser so splits land close to its edge. */
    private fun densify(p: StrokePoints, x: Float, y: Float, reach: Float): StrokePoints {
        val step = max(reach / 3f, 0.05f)
        val b = StrokePoints.Builder(p.size + 16)
        for (i in 0 until p.size) {
            if (i > 0) {
                val ax = p.x(i - 1); val ay = p.y(i - 1); val bx = p.x(i); val by = p.y(i)
                val dx = bx - ax; val dy = by - ay
                val len = sqrt(dx * dx + dy * dy)
                val near = distSqToSegment(x, y, ax, ay, bx, by) <= (reach + step) * (reach + step)
                if (near && len > step) {
                    val n = ceil(len / step).toInt()
                    for (k in 1 until n) {
                        val t = k / n.toFloat()
                        b.add(
                            ax + dx * t, ay + dy * t,
                            p.pressure(i - 1) + (p.pressure(i) - p.pressure(i - 1)) * t,
                            p.tilt(i - 1) + (p.tilt(i) - p.tilt(i - 1)) * t,
                            p.azimuth(i - 1) + (p.azimuth(i) - p.azimuth(i - 1)) * t,
                            p.timeMs(i - 1) + ((p.timeMs(i) - p.timeMs(i - 1)) * t).toInt(),
                        )
                    }
                }
            }
            b.add(p.x(i), p.y(i), p.pressure(i), p.tilt(i), p.azimuth(i), p.timeMs(i))
        }
        return b.build()
    }
}
