package app.anotelly.core.ink

import app.anotelly.core.model.Stroke
import app.anotelly.core.model.StrokePoints
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/** Shapes the beautifier can snap a held stroke to. */
enum class SnapShape { Line, Ellipse, Rectangle, Arrow, Polygon }

/**
 * Optional handwriting beautification, applied to a finished stroke before it is stored. It works
 * on the stored points only; live input, smoothing while writing, pressure mapping and palm
 * rejection are not touched.
 *
 * - [smooth]: a gentle moving average over positions and a wider one over pressure, so lines
 *   are calmer and widths even. Ends stay where they were.
 * - Shape snapping: a stroke whose pen rested at its end for [HOLD_MS] (the "hold") is replaced
 *   by the ideal line, ellipse, rectangle or arrow it resembles. A hold that matches no shape
 *   leaves the stroke as written.
 */
object Beautifier {
    /** Default rest at the end of a stroke that asks for a shape, in ms (a setting). */
    const val HOLD_MS = 450
    /** Rest times offered in settings, in ms. */
    val HOLD_CHOICES = listOf(300, 450, 600, 800, 1000)
    /** How far (page units) the pen may drift while resting. */
    const val HOLD_RADIUS = 3f

    class Result(val stroke: Stroke, val shape: SnapShape?)

    fun process(stroke: Stroke, smooth: Boolean, snap: Boolean, holdMs: Int = HOLD_MS): Result {
        if (snap && isHeld(stroke.points, holdMs)) {
            val shape = recognize(withoutHold(stroke.points))
            if (shape != null) return Result(stroke.copy(points = shape.second), shape.first)
        }
        if (smooth) return Result(stroke.copy(points = smooth(stroke.points)), null)
        return Result(stroke, null)
    }

    /** True when the pen stayed within [HOLD_RADIUS] of the last point for at least [holdMs]. */
    fun isHeld(p: StrokePoints, holdMs: Int = HOLD_MS): Boolean {
        if (p.size < 3) return false
        val lx = p.x(p.size - 1)
        val ly = p.y(p.size - 1)
        var i = p.size - 1
        while (i > 0 && hypot(p.x(i - 1) - lx, p.y(i - 1) - ly) <= HOLD_RADIUS) i--
        // A stroke that never left the rest circle is a dot, not a held shape.
        if (i == 0) return false
        return p.timeMs(p.size - 1) - p.timeMs(i) >= holdMs
    }

    /** Points up to the start of the final rest (the rest itself is jitter). */
    fun withoutHold(p: StrokePoints): StrokePoints {
        val lx = p.x(p.size - 1)
        val ly = p.y(p.size - 1)
        var i = p.size - 1
        while (i > 0 && hypot(p.x(i - 1) - lx, p.y(i - 1) - ly) <= HOLD_RADIUS) i--
        return p.slice(0, i + 1)
    }

    // ---- Smoothing ----

    fun smooth(p: StrokePoints, radius: Int = 2, pressureRadius: Int = 4): StrokePoints {
        val n = p.size
        if (n < 5) return p
        val b = StrokePoints.Builder(n)
        for (i in 0 until n) {
            if (i == 0 || i == n - 1) {
                b.add(p.x(i), p.y(i), avg(p, i, pressureRadius) { pressure(it) }, p.tilt(i), p.azimuth(i), p.timeMs(i))
                continue
            }
            // Shrink the window near the ends so the ends do not get pulled inwards.
            val r = min(radius, min(i, n - 1 - i))
            b.add(avg(p, i, r) { x(it) }, avg(p, i, r) { y(it) }, avg(p, i, pressureRadius) { pressure(it) }, p.tilt(i), p.azimuth(i), p.timeMs(i))
        }
        return b.build()
    }

    private inline fun avg(p: StrokePoints, i: Int, r: Int, f: StrokePoints.(Int) -> Float): Float {
        var sum = 0f
        var w = 0f
        for (k in max(0, i - r)..min(p.size - 1, i + r)) {
            val weight = (r + 1 - abs(k - i)).toFloat()
            sum += p.f(k) * weight
            w += weight
        }
        return sum / w
    }

    // ---- Recognition ----

    /** The shape [p] resembles, with its ideal points, or null. */
    fun recognize(p: StrokePoints): Pair<SnapShape, StrokePoints>? {
        if (p.size < 2) return null
        val xs = FloatArray(p.size) { p.x(it) }
        val ys = FloatArray(p.size) { p.y(it) }
        val pressure = median(FloatArray(p.size) { p.pressure(it) })
        val length = pathLength(xs, ys)
        if (length < 8f) return null
        val chord = hypot(xs.last() - xs[0], ys.last() - ys[0])

        // Line: every point close to the chord.
        if (chord > 0.5f * length && maxDistanceToSegment(xs, ys, xs[0], ys[0], xs.last(), ys.last()) < max(2f, 0.06f * chord)) {
            return SnapShape.Line to polyline(listOf(xs[0] to ys[0], xs.last() to ys.last()), pressure)
        }

        arrow(xs, ys)?.let { return SnapShape.Arrow to polyline(it, pressure) }

        // Closed shapes: the end comes back near the start.
        if (chord < 0.2f * length) {
            val l = xs.min(); val r = xs.max(); val t = ys.min(); val bt = ys.max()
            val w = r - l; val h = bt - t
            if (w < 4f || h < 4f) return null
            // One trip around: a scribble that fills the box is not a shape.
            if (length > 1.6f * 2f * (w + h)) return null
            val rectError = rectangleError(xs, ys, l, t, r, bt)
            val ellipseError = ellipseError(xs, ys, (l + r) / 2, (t + bt) / 2, w / 2, h / 2)
            if (rectError < ellipseError && rectError < 0.09f) {
                return SnapShape.Rectangle to polyline(listOf(l to t, r to t, r to bt, l to bt, l to t), pressure)
            }
            if (ellipseError < 0.14f) {
                return SnapShape.Ellipse to ellipse((l + r) / 2, (t + bt) / 2, w / 2, h / 2, atan2(ys[0] - (t + bt) / 2, xs[0] - (l + r) / 2), pressure)
            }
        }
        return null
    }

    /**
     * A one-stroke arrow: shaft A→B, one barb B→C, back to B, the other barb B→D. Returns a clean
     * arrow (barbs at ±28° from the shaft, their average length) or null.
     */
    private fun arrow(xs: FloatArray, ys: FloatArray): List<Pair<Float, Float>>? {
        val diag = hypot(xs.max() - xs.min(), ys.max() - ys.min())
        val v = simplify(xs, ys, 0.05f * diag)
        if (v.size != 5) return null
        val (a, b, c, b2, d) = v
        val shaft = dist(a, b)
        val barb1 = dist(b, c)
        val barb2 = dist(b2, d)
        if (barb1 > 0.6f * shaft || barb2 > 0.6f * shaft || barb1 < 0.05f * shaft || barb2 < 0.05f * shaft) return null
        if (dist(b, b2) > 0.4f * max(barb1, barb2)) return null
        // Barbs point back along the shaft, on opposite sides of it.
        val sx = a.first - b.first; val sy = a.second - b.second
        fun back(p: Pair<Float, Float>) = (p.first - b.first) * sx + (p.second - b.second) * sy > 0f
        fun side(p: Pair<Float, Float>) = sx * (p.second - b.second) - sy * (p.first - b.first)
        if (!back(c) || !back(d) || side(c) * side(d) >= 0f) return null
        val len = (barb1 + barb2) / 2
        val dir = atan2(sy, sx)
        val spread = 28f * PI.toFloat() / 180f
        val p1 = b.first + cos(dir + spread) * len to b.second + sin(dir + spread) * len
        val p2 = b.first + cos(dir - spread) * len to b.second + sin(dir - spread) * len
        return listOf(a, b, p1, b, p2)
    }

    // ---- Geometry helpers ----

    private fun dist(a: Pair<Float, Float>, b: Pair<Float, Float>) = hypot(a.first - b.first, a.second - b.second)

    private fun pathLength(xs: FloatArray, ys: FloatArray): Float {
        var s = 0f
        for (i in 1 until xs.size) s += hypot(xs[i] - xs[i - 1], ys[i] - ys[i - 1])
        return s
    }

    private fun median(v: FloatArray): Float { v.sort(); return v[v.size / 2] }

    private fun distanceToSegment(px: Float, py: Float, ax: Float, ay: Float, bx: Float, by: Float): Float {
        val dx = bx - ax; val dy = by - ay
        val len2 = dx * dx + dy * dy
        val t = if (len2 == 0f) 0f else (((px - ax) * dx + (py - ay) * dy) / len2).coerceIn(0f, 1f)
        return hypot(px - (ax + t * dx), py - (ay + t * dy))
    }

    private fun maxDistanceToSegment(xs: FloatArray, ys: FloatArray, ax: Float, ay: Float, bx: Float, by: Float): Float {
        var m = 0f
        for (i in xs.indices) m = max(m, distanceToSegment(xs[i], ys[i], ax, ay, bx, by))
        return m
    }

    /** Mean distance to the nearest box edge, relative to the shorter side; plus a penalty for unvisited corners. */
    private fun rectangleError(xs: FloatArray, ys: FloatArray, l: Float, t: Float, r: Float, b: Float): Float {
        val s = min(r - l, b - t)
        var sum = 0f
        for (i in xs.indices) sum += minOf(abs(xs[i] - l), abs(xs[i] - r), abs(ys[i] - t), abs(ys[i] - b))
        val mean = sum / xs.size / s
        val corners = listOf(l to t, r to t, r to b, l to b)
        var cornerMiss = 0f
        for ((cx, cy) in corners) {
            var best = Float.MAX_VALUE
            for (i in xs.indices) best = min(best, hypot(xs[i] - cx, ys[i] - cy))
            cornerMiss = max(cornerMiss, best / s)
        }
        return mean + 0.5f * cornerMiss
    }

    /** Mean |normalised radius − 1| against the box's inscribed ellipse. */
    private fun ellipseError(xs: FloatArray, ys: FloatArray, cx: Float, cy: Float, rx: Float, ry: Float): Float {
        var sum = 0f
        for (i in xs.indices) {
            val nx = (xs[i] - cx) / rx
            val ny = (ys[i] - cy) / ry
            sum += abs(sqrt(nx * nx + ny * ny) - 1f)
        }
        return sum / xs.size
    }

    /** Ramer–Douglas–Peucker: the stroke's corner points. */
    private fun simplify(xs: FloatArray, ys: FloatArray, eps: Float): List<Pair<Float, Float>> {
        val keep = BooleanArray(xs.size)
        keep[0] = true; keep[xs.size - 1] = true
        fun rec(a: Int, b: Int) {
            var idx = -1; var m = eps
            for (i in a + 1 until b) {
                val d = distanceToSegment(xs[i], ys[i], xs[a], ys[a], xs[b], ys[b])
                if (d > m) { m = d; idx = i }
            }
            if (idx >= 0) { keep[idx] = true; rec(a, idx); rec(idx, b) }
        }
        rec(0, xs.size - 1)
        return xs.indices.filter { keep[it] }.map { xs[it] to ys[it] }
    }

    /** Points every ~2 page units along the given corners, at constant pressure. */
    private fun polyline(corners: List<Pair<Float, Float>>, pressure: Float): StrokePoints {
        val b = StrokePoints.Builder()
        var t = 0
        b.add(corners[0].first, corners[0].second, pressure, timeMs = t)
        for (k in 1 until corners.size) {
            val (x0, y0) = corners[k - 1]
            val (x1, y1) = corners[k]
            val n = max(1, (hypot(x1 - x0, y1 - y0) / 2f).toInt())
            for (s in 1..n) {
                val f = s / n.toFloat()
                t += 4
                b.add(x0 + (x1 - x0) * f, y0 + (y1 - y0) * f, pressure, timeMs = t)
            }
        }
        return b.build()
    }

    private fun ellipse(cx: Float, cy: Float, rx: Float, ry: Float, start: Float, pressure: Float): StrokePoints {
        val n = max(24, ((rx + ry) * PI.toFloat() / 2f).toInt())
        val b = StrokePoints.Builder(n + 1)
        for (k in 0..n) {
            val a = start + 2f * PI.toFloat() * k / n
            b.add(cx + cos(a) * rx, cy + sin(a) * ry, pressure, timeMs = k * 4)
        }
        return b.build()
    }
}
