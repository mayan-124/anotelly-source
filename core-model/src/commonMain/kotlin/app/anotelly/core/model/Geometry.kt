package app.anotelly.core.model

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/** 2-D affine transform: x' = a·x + c·y + tx, y' = b·x + d·y + ty. */
data class Affine(val a: Float = 1f, val b: Float = 0f, val c: Float = 0f, val d: Float = 1f, val tx: Float = 0f, val ty: Float = 0f) {
    fun mapX(x: Float, y: Float) = a * x + c * y + tx
    fun mapY(x: Float, y: Float) = b * x + d * y + ty

    /** This transform applied after [o] (o first, then this). */
    fun after(o: Affine) = Affine(
        a * o.a + c * o.b, b * o.a + d * o.b,
        a * o.c + c * o.d, b * o.c + d * o.d,
        a * o.tx + c * o.ty + tx, b * o.tx + d * o.ty + ty,
    )

    /** How much lengths grow (geometric mean of the axes). */
    val scaleFactor: Float get() = sqrt(abs(a * d - b * c))

    val isIdentity get() = this == Identity

    /** The transform that undoes this one (identity when this one cannot be undone). */
    fun inverse(): Affine {
        val det = a * d - b * c
        if (det == 0f || !det.isFinite()) return Identity
        val ia = d / det; val ib = -b / det; val ic = -c / det; val id = a / det
        return Affine(ia, ib, ic, id, -(ia * tx + ic * ty), -(ib * tx + id * ty))
    }

    companion object {
        val Identity = Affine()
        fun translate(dx: Float, dy: Float) = Affine(tx = dx, ty = dy)
        fun scale(s: Float, cx: Float, cy: Float) = Affine(a = s, d = s, tx = cx - s * cx, ty = cy - s * cy)
        fun rotate(rad: Float, cx: Float, cy: Float): Affine {
            val co = cos(rad); val si = sin(rad)
            return Affine(co, si, -si, co, cx - co * cx + si * cy, cy - si * cx - co * cy)
        }
    }
}

/** Point-in-polygon (even-odd) for a polygon given as x0, y0, x1, y1, … */
fun polygonContains(poly: FloatArray, x: Float, y: Float): Boolean {
    var inside = false
    val n = poly.size / 2
    var j = n - 1
    for (i in 0 until n) {
        val xi = poly[2 * i]; val yi = poly[2 * i + 1]
        val xj = poly[2 * j]; val yj = poly[2 * j + 1]
        if ((yi > y) != (yj > y) && x < (xj - xi) * (y - yi) / (yj - yi) + xi) inside = !inside
        j = i
    }
    return inside
}

/** Points mapped through [t]. Pressure, tilt and time are kept; azimuth turns with a rotation. */
fun StrokePoints.transformed(t: Affine): StrokePoints {
    val b = StrokePoints.Builder(size)
    val turn = kotlin.math.atan2(t.b, t.a)
    for (i in 0 until size) {
        b.add(t.mapX(x(i), y(i)), t.mapY(x(i), y(i)), pressure(i), tilt(i), azimuth(i) + if (azimuth(i) != 0f) turn else 0f, timeMs(i))
    }
    return b.build()
}

/**
 * A copy under [t] with id [newId]; the brush width scales with the transform, and a stamp
 * stroke's grain frame follows it (same seed, so the same marks).
 */
fun Stroke.transformed(t: Affine, newId: String): Stroke =
    Stroke(newId, brush.copy(baseWidth = brush.baseWidth * t.scaleFactor, stamp = brush.stamp?.transformed(t)), points.transformed(t), startMs, group)

/** Union of rectangles, or null for none. */
fun union(rects: Iterable<Rect>): Rect? {
    var r: Rect? = null
    for (x in rects) r = r?.let { Rect(minOf(it.left, x.left), minOf(it.top, x.top), maxOf(it.right, x.right), maxOf(it.bottom, x.bottom)) } ?: x
    return r
}

/**
 * A stroke's points cut where they cross the closed loop [poly]: [inside] and [outside] are runs
 * of consecutive points. Each run starts and ends on the loop where it was cut, at a point
 * interpolated between the two neighbours (pressure, tilt, azimuth and time too). Times in each
 * run start again at 0. A stroke that never crosses the loop gives a single run.
 */
class StrokeSplit(
    val inside: List<StrokePoints>,
    val outside: List<StrokePoints>,
    /**
     * Where each run of [inside] / [outside] starts in the original stroke: point index plus the
     * fraction along the next segment (0 for a run that starts at the stroke's first point).
     */
    val insideStarts: List<Float> = List(inside.size) { 0f },
    val outsideStarts: List<Float> = List(outside.size) { 0f },
) {
    val isWhollyInside get() = outside.isEmpty() && inside.isNotEmpty()
    val isWhollyOutside get() = inside.isEmpty()
}

fun StrokePoints.splitByPolygon(poly: FloatArray): StrokeSplit {
    val inside = ArrayList<StrokePoints>()
    val outside = ArrayList<StrokePoints>()
    val insideStarts = ArrayList<Float>()
    val outsideStarts = ArrayList<Float>()
    if (size == 0) return StrokeSplit(inside, outside)
    var runStart = 0f
    var run = StrokePoints.Builder()
    var baseT = timeMs(0)
    var inRun = polygonContains(poly, x(0), y(0))
    fun add(px: Float, py: Float, p: Float, tl: Float, az: Float, t: Int) { run.add(px, py, p, tl, az, t - baseT) }
    add(x(0), y(0), pressure(0), tilt(0), azimuth(0), timeMs(0))
    for (i in 1 until size) {
        val isIn = polygonContains(poly, x(i), y(i))
        if (isIn != inRun) {
            // Find where segment i-1 → i crosses the loop, by bisection on the inside test.
            var lo = 0f; var hi = 1f
            repeat(16) {
                val m = (lo + hi) / 2
                val mx = x(i - 1) + (x(i) - x(i - 1)) * m
                val my = y(i - 1) + (y(i) - y(i - 1)) * m
                if (polygonContains(poly, mx, my) == inRun) lo = m else hi = m
            }
            val f = (lo + hi) / 2
            fun lerp(a: Float, b: Float) = a + (b - a) * f
            val cx = lerp(x(i - 1), x(i)); val cy = lerp(y(i - 1), y(i))
            val cp = lerp(pressure(i - 1), pressure(i)); val ct = lerp(tilt(i - 1), tilt(i)); val ca = lerp(azimuth(i - 1), azimuth(i))
            val ctime = (timeMs(i - 1) + (timeMs(i) - timeMs(i - 1)) * f).toInt()
            add(cx, cy, cp, ct, ca, ctime)
            (if (inRun) inside else outside) += run.build()
            (if (inRun) insideStarts else outsideStarts) += runStart
            runStart = (i - 1) + f
            run = StrokePoints.Builder()
            baseT = ctime
            add(cx, cy, cp, ct, ca, ctime)
            inRun = isIn
        }
        add(x(i), y(i), pressure(i), tilt(i), azimuth(i), timeMs(i))
    }
    (if (inRun) inside else outside) += run.build()
    (if (inRun) insideStarts else outsideStarts) += runStart
    return StrokeSplit(inside, outside, insideStarts, outsideStarts)
}
