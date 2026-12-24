package app.anotelly.core.ink

import app.anotelly.core.model.Stroke
import app.anotelly.core.model.HighlighterTip
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Builds a closed polygon around a stroke (variable width from pressure, round caps).
 * Used for vector export (PDF) and by platforms without Jetpack Ink. It approximates, but
 * does not exactly match, Jetpack Ink's on-screen shapes.
 */
object StrokeOutline {
    private const val CAP_STEPS = 8

    /** Returns x0, y0, x1, y1, ... of a closed polygon, in page units. */
    fun polygon(stroke: Stroke, curve: PressureCurve = PressureCurve.Linear, strength: Float = PressureStrength.DEFAULT, live: Boolean = false): FloatArray {
        val def = BrushCatalog.get(stroke.brush.brushId)
        val p = stroke.points
        if (p.size == 0) return FloatArray(0)

        // Drop consecutive duplicate points; they have no direction.
        val full = StrokeWidths.widths(stroke, curve, strength, live)
        val xs = ArrayList<Float>(p.size); val ys = ArrayList<Float>(p.size); val ws = ArrayList<Float>(p.size)
        for (i in 0 until p.size) {
            if (xs.isNotEmpty() && xs.last() == p.x(i) && ys.last() == p.y(i)) continue
            xs += p.x(i); ys += p.y(i)
            ws += full[i] / 2f
        }
        val n = xs.size
        val tip = if (def.isHighlighter) stroke.brush.highlighterTip else HighlighterTip.Round
        if (n == 1) {
            val x = xs[0]; val y = ys[0]; val r = ws[0]
            if (tip == HighlighterTip.Round) return circle(x, y, r)
            val w = if (tip == HighlighterTip.Chisel) r * 0.25f else r
            val skew = if (tip == HighlighterTip.Chisel) r * 0.45f else 0f
            return floatArrayOf(x-w+skew,y-r, x+w+skew,y-r, x+w-skew,y+r, x-w-skew,y+r)
        }

        val left = ArrayList<Float>(n * 2)
        val right = ArrayList<Float>(n * 2)
        for (i in 0 until n) {
            val a = if (i == 0) 0 else i - 1
            val b = if (i == n - 1) n - 1 else i + 1
            var nx = -(ys[b] - ys[a])
            var ny = xs[b] - xs[a]
            val len = sqrt(nx * nx + ny * ny)
            if (len > 0f) { nx /= len; ny /= len }
            if (def.nibAngleDeg != null) ws[i] = ws[i] * def.nibFactor(xs[b] - xs[a], ys[b] - ys[a])
            val end = when (i) { 0 -> -1f; n - 1 -> 1f; else -> 0f }
            val extra = if (tip == HighlighterTip.Square) end * ws[i] else 0f
            val skew = if (tip == HighlighterTip.Chisel) -0.45f * ws[i] else 0f
            left += xs[i] + nx * ws[i] + ny * (extra + skew)
            left += ys[i] + ny * ws[i] - nx * (extra + skew)
            right += xs[i] - nx * ws[i] + ny * (extra - skew)
            right += ys[i] - ny * ws[i] - nx * (extra - skew)
        }
        val out = ArrayList<Float>(n * 4 + CAP_STEPS * 4)
        out.addAll(left)
        if (tip == HighlighterTip.Round) cap(out, xs[n - 1], ys[n - 1], ws[n - 1], atan2(ys[n - 1] - ys[n - 2], xs[n - 1] - xs[n - 2]))
        for (i in n - 1 downTo 0) { out += right[i * 2]; out += right[i * 2 + 1] }
        if (tip == HighlighterTip.Round) cap(out, xs[0], ys[0], ws[0], atan2(ys[0] - ys[1], xs[0] - xs[1]))
        return out.toFloatArray()
    }

    /** Half-circle from the left side to the right side around the end pointing at [dir]. */
    private fun cap(out: MutableList<Float>, cx: Float, cy: Float, r: Float, dir: Float) {
        for (k in 1 until CAP_STEPS) {
            val a = dir + PI.toFloat() / 2f - PI.toFloat() * k / CAP_STEPS
            out += cx + cos(a) * r; out += cy + sin(a) * r
        }
    }

    private fun circle(cx: Float, cy: Float, r: Float): FloatArray {
        val steps = CAP_STEPS * 2
        return FloatArray(steps * 2) { k ->
            val a = 2 * PI.toFloat() * (k / 2) / steps
            if (k % 2 == 0) cx + cos(a) * r else cy + sin(a) * r
        }
    }
}
