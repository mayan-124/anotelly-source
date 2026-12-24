package app.anotelly.core.ink

import app.anotelly.core.model.Stroke
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * The look of the soft brushes (brush, pencil), shared by the screen and the exports on both
 * platforms. A stroke is drawn as:
 * - a **base**: the usual outline (same widths and pressure range as before), filled at
 *   [Marks.baseAlpha] with soft edges blurred by [Marks.edgeSoftness] page units;
 * - **strands**: bristles (brush) or graphite lines (pencil) running along the stroke at fixed
 *   offsets across it. Each strand is cut into short runs whose alpha follows the pressure, so
 *   pressing harder makes the mark darker, and every layer is translucent, so overlapping
 *   strokes build up.
 *
 * Tilt (when the pen reports it; a mouse gives 0) spreads the strands wider and lightens them,
 * like laying a pencil or brush on its side. With no tilt, nothing reaches past the outline.
 */
object BrushMarks {
    /**
     * One run of one strand: polyline x0, y0, x1, y1, … in page units, drawn [width] wide at
     * [alpha] (0..1) with flat (butt) ends, so consecutive runs meet without overlapping.
     */
    class Run(val points: FloatArray, val width: Float, val alpha: Float)

    class Marks(val baseAlpha: Float, val edgeSoftness: Float, val runs: List<Run>)

    /** Points per run: alpha changes at most this often along a strand. */
    const val RUN_POINTS = 5

    fun isSoft(def: BrushDef) = def.style != MarkStyle.Solid

    /**
     * Marks for [stroke], or null for solid brushes. Alphas are multiplied onto the stroke's
     * colour after the brush's own opacity.
     */
    fun marks(stroke: Stroke, curve: PressureCurve = PressureCurve.Linear, strength: Float = PressureStrength.DEFAULT, live: Boolean = false): Marks? {
        // Ink pens: translucent base plus core runs carrying the ink density ([InkPens]).
        if (app.anotelly.core.model.BrushIds.isInk(stroke.brush.brushId)) return InkPens.marks(stroke, curve, strength, live)
        val def = BrushCatalog.get(stroke.brush.brushId)
        if (!isSoft(def)) return null
        val p = stroke.points
        val bristle = def.style == MarkStyle.Bristle
        val strands = if (bristle) 7 else 4
        val strandWidth = if (bristle) 0.30f else 0.5f
        // Deterministic per stroke, so a stroke looks the same on every redraw and in exports.
        var seed = stroke.id.hashCode().toLong() xor 0x5DEECE66DL
        fun rnd(): Float { seed = (seed * 0x5DEECE66DL + 0xBL) and ((1L shl 48) - 1); return (seed ushr 24).toFloat() / (1 shl 24) }
        val offsets = FloatArray(strands) { k -> ((k + 0.5f) / strands - 0.5f + (rnd() - 0.5f) * 0.6f / strands).coerceIn(-0.5f, 0.5f) }
        val weights = FloatArray(strands) { 0.35f + 0.65f * rnd() }

        val n = p.size
        val runs = ArrayList<Run>()
        if (n >= 2) {
            // Per point: half width, normal, tilt spread and pressure.
            val full = StrokeWidths.widths(stroke, curve, strength)
            val pressureCurve = StrokeWidths.curveFor(stroke, curve)
            val hw = FloatArray(n); val nx = FloatArray(n); val ny = FloatArray(n); val spread = FloatArray(n); val pr = FloatArray(n); val light = FloatArray(n)
            for (i in 0 until n) {
                val a = if (i == 0) 0 else i - 1
                val b = if (i == n - 1) n - 1 else i + 1
                var x = -(p.y(b) - p.y(a)); var y = p.x(b) - p.x(a)
                val len = sqrt(x * x + y * y)
                if (len > 0f) { x /= len; y /= len }
                nx[i] = x; ny[i] = y
                hw[i] = full[i] / 2f
                val t = tiltAmount(p.tilt(i))
                spread[i] = 1f + (if (bristle) 0.6f else 1.2f) * t
                light[i] = 1f - (if (bristle) 0.35f else 0.5f) * t
                pr[i] = pressureCurve.apply(p.pressure(i))
            }
            for (k in 0 until strands) {
                var start = 0
                while (start < n - 1) {
                    val end = minOf(n - 1, start + RUN_POINTS)
                    val pts = FloatArray((end - start + 1) * 2)
                    var sumP = 0f; var sumL = 0f; var sumW = 0f
                    for (i in start..end) {
                        // Strands stay inside the outline (minus their own half width) unless tilted.
                        val off = offsets[k] * 2f * hw[i] * (1f - strandWidth) * spread[i]
                        pts[(i - start) * 2] = p.x(i) + nx[i] * off
                        pts[(i - start) * 2 + 1] = p.y(i) + ny[i] * off
                        sumP += pr[i]; sumL += light[i]; sumW += hw[i]
                    }
                    val m = (end - start + 1).toFloat()
                    val alpha = (if (bristle) 0.10f + 0.55f * (sumP / m) else 0.12f + 0.5f * (sumP / m)) * weights[k] * (sumL / m)
                    runs += Run(pts, 2f * (sumW / m) * strandWidth, alpha.coerceIn(0f, 1f))
                    start = end
                }
            }
        }
        val avgP = if (n == 0) 0.5f else (0 until n).sumOf { StrokeWidths.curveFor(stroke, curve).apply(p.pressure(it)).toDouble() }.toFloat() / n
        return Marks(
            baseAlpha = if (bristle) 0.35f + 0.25f * avgP else 0.30f + 0.25f * avgP,
            edgeSoftness = stroke.brush.baseWidth * (if (bristle) 0.12f else 0.18f),
            runs = runs,
        )
    }

    /** 0 for an upright pen (or none reported), 1 lying flat. Tilt is radians from vertical. */
    fun tiltAmount(tilt: Float): Float = sin(tilt.coerceIn(0f, 1.5707964f))
}
