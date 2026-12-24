package app.anotelly.core.ink

import app.anotelly.core.model.StrokeFeel
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.roundToInt

/** Pen width entry and the width slider's range (page units, points). */
object WidthRange {
    /** The narrowest a slider range may be: its top is at least this many times its bottom. */
    private const val MIN_SPAN = 1.5f

    private fun round(v: Float) = (v * 100f).roundToInt() / 100f

    /** A typed width ("2.4", "2,4", "2.4 pt"), or null if it is not a width a pen can have. */
    fun parse(text: String): Float? = text.trim().removeSuffix("pt").trim().replace(',', '.').toFloatOrNull()
        ?.takeIf { it.isFinite() && it >= PenConfig.MIN_WIDTH && it <= PenConfig.MAX_WIDTH }
        ?.let(::round)

    /** A usable range inside the pen's limits, low end first. */
    fun clamp(min: Float, max: Float): Pair<Float, Float> {
        val a = if (min.isFinite()) min else PenConfig.MIN_WIDTH
        val b = if (max.isFinite()) max else PenConfig.MAX_WIDTH
        val lo = minOf(a, b).coerceIn(PenConfig.MIN_WIDTH, PenConfig.MAX_WIDTH / MIN_SPAN)
        val hi = maxOf(a, b).coerceIn(lo * MIN_SPAN, PenConfig.MAX_WIDTH)
        return round(lo) to round(hi)
    }

    /** Slider position 0..1 of [width] in [range], on a log scale (fine control for thin pens). */
    fun position(width: Float, range: Pair<Float, Float>): Float =
        ((ln(width) - ln(range.first)) / (ln(range.second) - ln(range.first))).coerceIn(0f, 1f)

    fun widthAt(position: Float, range: Pair<Float, Float>): Float =
        round(exp(ln(range.first) + position.coerceIn(0f, 1f) * (ln(range.second) - ln(range.first)))).coerceIn(range.first, range.second)

    fun encode(range: Pair<Float, Float>) = "${range.first},${range.second}"

    fun decode(text: String?): Pair<Float, Float>? {
        val p = text.orEmpty().split(',')
        if (p.size != 2) return null
        return clamp(p[0].toFloatOrNull() ?: return null, p[1].toFloatOrNull() ?: return null)
    }
}

/** The device pressure curve for a 0..1 slider position; 0.5 is linear, the ends 1/3 and 3. */
fun pressureCurve(position: Float): PressureCurve = PressureCurve(3f.pow(2f * position.coerceIn(0f, 1f) - 1f))

/**
 * This feel with the device-wide pressure settings folded in, for renderers that take only a feel
 * (Android's Jetpack Ink brushes). Gives the same widths as passing [curve] and [strength] to the
 * shared renderer. For drawing only: strokes keep their own feel.
 */
fun StrokeFeel.onDevice(curve: PressureCurve, strength: Float): StrokeFeel =
    copy(sensitivity = (sensitivity * strength).coerceIn(0f, PressureStrength.MAX), curve = this.curve * curve.exponent)
