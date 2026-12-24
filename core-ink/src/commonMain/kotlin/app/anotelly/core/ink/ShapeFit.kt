package app.anotelly.core.ink

import app.anotelly.core.model.ElementKind
import app.anotelly.core.model.PageElement
import app.anotelly.core.model.ShapeGeometry
import app.anotelly.core.model.ShapeType
import app.anotelly.core.model.StrokePoints
import app.anotelly.core.model.outlineTurned
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Finds the clean shape a finished, closed stroke was meant to be (docs/features/smart-pen.md 1). Every shape the Shape
 * tool draws is tried at several turns, and the one whose outline lies closest to the stroke wins, if it is close enough.
 */
object ShapeFit {
    private val CLOSED = listOf(ShapeType.Ellipse, ShapeType.Rectangle, ShapeType.Triangle, ShapeType.Diamond, ShapeType.Pentagon, ShapeType.Hexagon, ShapeType.Star)
    private const val SAMPLES = 72
    private const val MIN_SIZE = 12f
    /** The mean distance between stroke and outline, as a part of the shape's size, up to which it is that shape. */
    private const val LIMIT = 0.052f
    private const val STEP = 6

    private class Candidate(val e: PageElement, val error: Float)

    /** The shape as an element with no colour or width set, or null. Lines and arrows are [Beautifier]'s. */
    fun closed(p: StrokePoints): PageElement? {
        if (p.size < 8) return null
        val pts = resample(p) ?: return null
        val length = pathLength(p)
        val gap = hypot(p.x(0) - p.x(p.size - 1), p.y(0) - p.y(p.size - 1))
        if (gap > 0.2f * length) return null
        var best: Candidate? = null
        // A turn of 0 is what people mean most of the time, so another turn has to be clearly better.
        for (type in CLOSED) {
            val turns = when (type) {
                ShapeType.Ellipse -> 0 until 180 step 10
                ShapeType.Rectangle, ShapeType.Diamond -> 0 until 90 step STEP
                ShapeType.Hexagon -> 0 until 60 step STEP
                ShapeType.Pentagon, ShapeType.Star -> 0 until 72 step STEP
                else -> 0 until 360 step STEP
            }
            for (deg in turns) {
                val c = fit(pts, type, deg * PI.toFloat() / 180f) ?: continue
                val cost = c.error * bias(type) * (if (deg == 0) 0.82f else 1f)
                if (best == null || cost < best.error) best = Candidate(c.e, cost)
            }
        }
        val found = best ?: return null
        val type = ShapeType.fromId(found.e.shape)
        // Look closer round the winning turn.
        var fine = fit(pts, type, found.e.rotation) ?: return null
        if (found.e.rotation != 0f) for (d in -5..5) {
            val c = fit(pts, type, found.e.rotation + d * PI.toFloat() / 180f) ?: continue
            if (c.error < fine.error) fine = c
        }
        if (fine.error > LIMIT) return null
        // One trip round: a scribble that fills the shape is not the shape.
        if (length > 1.5f * outlineLength(fine.e)) return null
        return tidy(fine.e, type)
    }

    /** More corners fit any wobble better, so they have to earn it. */
    private fun bias(t: ShapeType) = when (t) {
        ShapeType.Ellipse, ShapeType.Rectangle -> 1f
        ShapeType.Triangle -> 1.05f
        ShapeType.Diamond -> 1.1f
        ShapeType.Star -> 1.1f
        else -> 1.3f
    }

    /** Upright when nearly so, equal sides when nearly equal. A diamond that is a turned square is one. */
    private fun tidy(e: PageElement, type: ShapeType): PageElement {
        var turn = e.rotation
        val quarter = PI.toFloat() / 2
        val near = kotlin.math.round(turn / quarter)
        val round = type == ShapeType.Ellipse
        if (abs(turn - near * quarter) < 8f * PI.toFloat() / 180f) turn = near * quarter
        val same = abs(e.w - e.h) < 0.12f * max(e.w, e.h)
        val s = (e.w + e.h) / 2
        var out = if (same) e.copy(x = e.centerX - s / 2, y = e.centerY - s / 2, w = s, h = s) else e
        if (round && same) turn = 0f
        // A quarter turn of a box is the box with its sides swapped: simpler to edit upright.
        val quarters = (turn / quarter).let { q -> if (abs(q - kotlin.math.round(q)) < 1e-3f) kotlin.math.round(q).toInt() else -1 }
        if (quarters >= 0 && type in listOf(ShapeType.Rectangle, ShapeType.Ellipse, ShapeType.Diamond)) {
            if (quarters % 2 == 1) out = out.copy(x = out.centerX - out.h / 2, y = out.centerY - out.w / 2, w = out.h, h = out.w)
            turn = 0f
        }
        return out.copy(rotation = turn)
    }

    /** [type] in the smallest box round [pts] when turned by [turn], and how far the two are apart. */
    private fun fit(pts: FloatArray, type: ShapeType, turn: Float): Candidate? {
        val c = cos(turn)
        val s = sin(turn)
        var l = Float.MAX_VALUE; var t = Float.MAX_VALUE; var r = -Float.MAX_VALUE; var b = -Float.MAX_VALUE
        for (i in 0 until pts.size / 2) {
            val x = pts[2 * i] * c + pts[2 * i + 1] * s
            val y = -pts[2 * i] * s + pts[2 * i + 1] * c
            l = min(l, x); r = max(r, x); t = min(t, y); b = max(b, y)
        }
        val w = r - l
        val h = b - t
        if (min(w, h) < MIN_SIZE || max(w, h) > 8f * min(w, h)) return null
        val mx = (l + r) / 2
        val my = (t + b) / 2
        val e = PageElement("fit", ElementKind.Shape.id, mx * c - my * s - w / 2, mx * s + my * c - h / 2, w, h, rotation = turn, shape = type.id)
        val o = e.outlineTurned().first().points
        val size = (w + h) / 2
        var sum = 0f
        for (i in 0 until pts.size / 2) sum += distance(pts[2 * i], pts[2 * i + 1], o, closed = true)
        // And the other way round, so a corner the pen never reached counts.
        var back = 0f
        var n = 0
        val k = o.size / 2
        for (i in 0 until k) for (part in 0..2) {
            val j = (i + 1) % k
            val f = part / 3f
            back += distance(o[2 * i] + (o[2 * j] - o[2 * i]) * f, o[2 * i + 1] + (o[2 * j + 1] - o[2 * i + 1]) * f, pts, closed = true)
            n++
        }
        return Candidate(e, max(sum / (pts.size / 2), back / n) / size)
    }

    private fun PageElement.outlineTurned() = ShapeGeometry.outlineTurned(this)

    private fun distance(px: Float, py: Float, poly: FloatArray, closed: Boolean): Float {
        var best = Float.MAX_VALUE
        val n = poly.size / 2
        for (i in 0 until if (closed) n else n - 1) {
            val j = (i + 1) % n
            val ax = poly[2 * i]; val ay = poly[2 * i + 1]
            val dx = poly[2 * j] - ax; val dy = poly[2 * j + 1] - ay
            val len = dx * dx + dy * dy
            val t = if (len == 0f) 0f else (((px - ax) * dx + (py - ay) * dy) / len).coerceIn(0f, 1f)
            best = min(best, hypot(px - ax - t * dx, py - ay - t * dy))
        }
        return best
    }

    private fun outlineLength(e: PageElement): Float {
        val o = e.outlineTurned().first().points
        var s = 0f
        for (i in 0 until o.size / 2) { val j = (i + 1) % (o.size / 2); s += hypot(o[2 * j] - o[2 * i], o[2 * j + 1] - o[2 * i + 1]) }
        return s
    }

    private fun pathLength(p: StrokePoints): Float {
        var s = 0f
        for (i in 1 until p.size) s += hypot(p.x(i) - p.x(i - 1), p.y(i) - p.y(i - 1))
        return s
    }

    /** Evenly spaced points, so a slow corner does not weigh more than a fast side. */
    private fun resample(p: StrokePoints): FloatArray? {
        val total = pathLength(p)
        if (total < 3 * MIN_SIZE) return null
        val out = FloatArray(SAMPLES * 2)
        var i = 1
        var before = 0f
        for (k in 0 until SAMPLES) {
            val at = total * k / (SAMPLES - 1)
            while (i < p.size - 1) {
                val d = hypot(p.x(i) - p.x(i - 1), p.y(i) - p.y(i - 1))
                if (before + d >= at) break
                before += d; i++
            }
            val d = hypot(p.x(i) - p.x(i - 1), p.y(i) - p.y(i - 1))
            val f = if (d == 0f) 0f else ((at - before) / d).coerceIn(0f, 1f)
            out[2 * k] = p.x(i - 1) + (p.x(i) - p.x(i - 1)) * f
            out[2 * k + 1] = p.y(i - 1) + (p.y(i) - p.y(i - 1)) * f
        }
        return out
    }

    /** The shape as ink: points every 2 units round its outline, evenly pressed. */
    fun ink(e: PageElement, pressure: Float): StrokePoints {
        val o = e.outlineTurned().first().points
        val b = StrokePoints.Builder()
        var time = 0
        b.add(o[0], o[1], pressure)
        for (i in 0 until o.size / 2) {
            val j = (i + 1) % (o.size / 2)
            val n = max(1, (hypot(o[2 * j] - o[2 * i], o[2 * j + 1] - o[2 * i + 1]) / 2f).toInt())
            for (k in 1..n) { time += 4; b.add(o[2 * i] + (o[2 * j] - o[2 * i]) * k / n, o[2 * i + 1] + (o[2 * j + 1] - o[2 * i + 1]) * k / n, pressure, timeMs = time) }
        }
        return b.build()
    }

    /** A line or arrow element from ([x0], [y0]) to ([x1], [y1]); an arrow's head is at the second point. */
    fun line(type: ShapeType, x0: Float, y0: Float, x1: Float, y1: Float): PageElement {
        // The stored arrow has its head at the first end of the line.
        val swap = type == ShapeType.Arrow
        val ax = if (swap) x1 else x0; val ay = if (swap) y1 else y0
        val bx = if (swap) x0 else x1; val by = if (swap) y0 else y1
        return PageElement("fit", ElementKind.Shape.id, min(ax, bx), min(ay, by), abs(bx - ax), abs(by - ay), shape = type.id,
            flipX = (bx < ax).takeIf { it }, flipY = (by < ay).takeIf { it })
    }
}

/** Straightening and rubbing out with a finished stroke (docs/features/smart-pen.md 3 and 4). */
object StrokeGestures {
    private const val LEVEL = 7f * PI.toFloat() / 180f

    /**
     * [p] as a straight line when it nearly is one, level when nearly level, with its start, end and middle pressure kept; null
     * when it bends, so a highlighter can still go round something.
     */
    fun straighten(p: StrokePoints): StrokePoints? {
        if (p.size < 2) return null
        val x0 = p.x(0); val y0 = p.y(0)
        val x1 = p.x(p.size - 1); val y1 = p.y(p.size - 1)
        val chord = hypot(x1 - x0, y1 - y0)
        if (chord < 12f) return null
        var far = 0f
        var length = 0f
        for (i in 0 until p.size) {
            val t = (((p.x(i) - x0) * (x1 - x0) + (p.y(i) - y0) * (y1 - y0)) / (chord * chord)).coerceIn(0f, 1f)
            far = max(far, hypot(p.x(i) - x0 - t * (x1 - x0), p.y(i) - y0 - t * (y1 - y0)))
            if (i > 0) length += hypot(p.x(i) - p.x(i - 1), p.y(i) - p.y(i - 1))
        }
        if (far > max(5f, 0.09f * chord) || length > 1.35f * chord) return null
        val angle = atan2(y1 - y0, x1 - x0)
        val flat = min(abs(angle), PI.toFloat() - abs(angle)) < LEVEL
        // Level lines sit at the stroke's average height, where most of it already was.
        var mean = 0f
        for (i in 0 until p.size) mean += p.y(i)
        mean /= p.size
        val sy = if (flat) mean else y0
        val ey = if (flat) mean else y1
        val n = max(2, (chord / 4f).toInt())
        val b = StrokePoints.Builder(n + 1)
        val end = p.timeMs(p.size - 1)
        for (k in 0..n) {
            val f = k / n.toFloat()
            val i = (f * (p.size - 1)).toInt()
            b.add(x0 + (x1 - x0) * f, sy + (ey - sy) * f, p.pressure(i), p.tilt(i), p.azimuth(i), (end * f).toInt())
        }
        return b.build()
    }

    /**
     * Whether [p] is a rubbing-out scribble: it runs back and forth along one direction at least four times, its sweeps
     * overlap, and it is much longer than the area it covers. Writing, zigzag rules and hatching with spaced lines are not.
     */
    fun isScribble(p: StrokePoints): Boolean {
        if (p.size < 12) return false
        val b = p.bounds()
        val across = hypot(b.width, b.height)
        if (across < 12f) return false
        var length = 0f
        for (i in 1 until p.size) length += hypot(p.x(i) - p.x(i - 1), p.y(i) - p.y(i - 1))
        if (length < 4f * across) return false
        // The direction of the sweeps: the turn at which the stroke travels most.
        var axis = 0f
        var most = 0f
        for (deg in 0 until 180 step 10) {
            val a = deg * PI.toFloat() / 180f
            var sum = 0f
            for (i in 1 until p.size) sum += abs((p.x(i) - p.x(i - 1)) * cos(a) + (p.y(i) - p.y(i - 1)) * sin(a))
            if (sum > most) { most = sum; axis = a }
        }
        if (most < 0.8f * length) return false // loops and curls travel every way
        // Turns back along that direction, each after a real sweep.
        fun u(i: Int) = p.x(i) * cos(axis) + p.y(i) * sin(axis)
        var lo = Float.MAX_VALUE; var hi = -Float.MAX_VALUE
        for (i in 0 until p.size) { lo = min(lo, u(i)); hi = max(hi, u(i)) }
        val sweep = 0.35f * (hi - lo)
        var turns = 0
        var extreme = u(0)
        var dir = 0
        for (i in 1 until p.size) {
            val v = u(i)
            when (dir) {
                0 -> if (abs(v - extreme) > sweep) { dir = if (v > extreme) 1 else -1; extreme = v }
                1 -> if (v > extreme) extreme = v else if (extreme - v > sweep) { turns++; dir = -1; extreme = v }
                else -> if (v < extreme) extreme = v else if (v - extreme > sweep) { turns++; dir = 1; extreme = v }
            }
        }
        if (turns < 4) return false
        // Sweeps lie close together: a wide zigzag border across a page is not rubbing.
        var wide = 0f
        var vMin = Float.MAX_VALUE; var vMax = -Float.MAX_VALUE
        for (i in 0 until p.size) { val v = -p.x(i) * sin(axis) + p.y(i) * cos(axis); vMin = min(vMin, v); vMax = max(vMax, v) }
        wide = vMax - vMin
        return wide / turns < 0.35f * (hi - lo)
    }

    /** Whether scribble [s] covers most of stroke points [p]: most of them are closer to the scribble than [reach]. */
    fun covers(s: StrokePoints, p: StrokePoints, reach: Float): Boolean {
        val area = s.bounds().inflate(reach)
        if (!area.intersects(p.bounds())) return false
        val step = max(1, p.size / 48)
        var inside = 0
        var n = 0
        var i = 0
        while (i < p.size) {
            n++
            if (area.contains(p.x(i), p.y(i)) && near(s, p.x(i), p.y(i), reach)) inside++
            i += step
        }
        return inside >= 0.6f * n
    }

    private fun near(s: StrokePoints, x: Float, y: Float, reach: Float): Boolean {
        for (i in 1 until s.size) {
            val ax = s.x(i - 1); val ay = s.y(i - 1)
            val dx = s.x(i) - ax; val dy = s.y(i) - ay
            val len = dx * dx + dy * dy
            val t = if (len == 0f) 0f else (((x - ax) * dx + (y - ay) * dy) / len).coerceIn(0f, 1f)
            if (hypot(x - ax - t * dx, y - ay - t * dy) <= reach) return true
        }
        return false
    }
}
