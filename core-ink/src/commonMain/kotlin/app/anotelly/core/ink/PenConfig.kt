package app.anotelly.core.ink

import app.anotelly.core.model.BrushIds
import app.anotelly.core.model.HighlighterTip
import app.anotelly.core.model.Stroke
import app.anotelly.core.model.StrokeFeel
import app.anotelly.core.model.StrokePoints
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * One pen type's saved settings (batch C per-pen settings). Every pen type, the highlighter
 * included, keeps its own.
 *
 * - [color]: opaque ARGB; [opacity] (concentration, 0.05..1) is multiplied in when drawing.
 * - [width]: thickness in page units.
 * - [stability]: 0..1, smoothing applied when a stroke is finished ([Stabilizer]).
 * - [tip], [sensitivity], [curve], [tilt]: the stroke feel, stored with each stroke ([StrokeFeel]).
 * - [prediction]: draw a predicted tail ahead of the pen while writing (never stored).
 * - [colors]: the pen's own colour row.
 * - [stampVariants], [stampActive]: stamp brushes only: the brush's presets (built-in and the
 *   user's duplicates) and which one draws ([StampConfig]).
 */
data class PenConfig(
    val brushId: String,
    val color: Int,
    val width: Float,
    val opacity: Float,
    val stability: Float = 0f,
    val tip: Float = 1f,
    val sensitivity: Float = 1f,
    val curve: Float = 1f,
    val tilt: Float = 0f,
    val prediction: Boolean = true,
    val colors: List<Int> = BrushCatalog.colors,
    val stampVariants: List<StampVariant> = emptyList(),
    val stampActive: String = StampVariant.BUILT_IN,
    /** Ink pens only: the Advanced values that differ from the pen's preset ([InkParam] keys). */
    val inkParams: Map<Int, Float> = emptyMap(),
    val highlighterTip: HighlighterTip = HighlighterTip.Round,
) {
    val isStamp: Boolean get() = BrushIds.isStamp(brushId)
    val isInk: Boolean get() = BrushIds.isInk(brushId)

    /** The ink preset this pen draws new strokes with (ink pens only). */
    val inkPreset: InkPreset get() = InkPresets.latest(brushId).with(inkParams)

    val feel: StrokeFeel get() = StrokeFeel(sensitivity, curve, tilt, tip)
    val label: String get() = BrushCatalog.get(brushId).label

    /** Every value inside its range; the colour row without duplicates and at most [MAX_COLORS]. */
    fun clamped(): PenConfig = copy(
        width = width.finite(BrushCatalog.get(brushId).defaultWidth).coerceIn(MIN_WIDTH, MAX_WIDTH),
        opacity = opacity.finite(1f).coerceIn(MIN_OPACITY, 1f),
        stability = stability.finite(0f).coerceIn(0f, 1f),
        tip = tip.finite(1f).coerceIn(0.1f, 1f),
        sensitivity = sensitivity.finite(1f).coerceIn(0f, PressureStrength.MAX),
        curve = curve.finite(1f).coerceIn(MIN_CURVE, MAX_CURVE),
        tilt = tilt.finite(0f).coerceIn(0f, 1f),
        colors = colors.map { it or (0xFF shl 24) }.distinct().take(MAX_COLORS).ifEmpty { default(brushId).colors },
        stampVariants = if (!isStamp) emptyList() else {
            // The built-in variant always exists, first, on the newest preset version.
            val builtIn = stampVariants.firstOrNull { it.isBuiltIn }?.copy(version = app.anotelly.core.ink.stamp.StampPresets.latest(brushId).version)
                ?: StampVariant.builtIn(brushId)
            (listOf(builtIn) + stampVariants.filter { !it.isBuiltIn }.distinctBy { it.uid }).take(StampVariant.MAX_VARIANTS)
        },
        stampActive = if (isStamp && stampVariants.any { it.uid == stampActive }) stampActive else StampVariant.BUILT_IN,
        inkParams = if (isInk) InkPresets.changes(InkPresets.latest(brushId), inkParams) else emptyMap(),
    )

    /** One step thicker (or thinner): finer steps for thin pens. */
    fun widthStep(up: Boolean): PenConfig {
        val w = width
        val step = when {
            w < 2f || (!up && w <= 2f) -> 0.1f
            w < 5f || (!up && w <= 5f) -> 0.25f
            w < 10f || (!up && w <= 10f) -> 0.5f
            else -> 1f
        }
        val next = ((w + if (up) step else -step) * 100f).roundToInt() / 100f
        return copy(width = next.coerceIn(MIN_WIDTH, MAX_WIDTH))
    }

    /** Adds [argb] to the end of the colour row (no duplicates; the oldest custom one drops when full). */
    fun withColorAdded(argb: Int): PenConfig {
        val c = argb or (0xFF shl 24)
        if (c in colors) return copy(color = c)
        val row = if (colors.size < MAX_COLORS) colors + c else colors.drop(1) + c
        return copy(colors = row, color = c)
    }

    fun withColorRemoved(argb: Int): PenConfig {
        val row = colors.filter { it != argb }
        if (row.isEmpty()) return this
        return copy(colors = row, color = if (color == argb) row.first() else color)
    }

    companion object {
        const val MIN_WIDTH = 0.3f
        const val MAX_WIDTH = 40f
        const val MIN_OPACITY = 0.05f
        const val MIN_CURVE = 0.4f
        const val MAX_CURVE = 2.5f
        const val MAX_COLORS = 16

        /** Highlighter colour row (light, see-through colours). */
        val highlighterColors = listOf(
            0xFFFFEB3B.toInt(), 0xFF8BC34A.toInt(), 0xFF4DD0E1.toInt(), 0xFFF48FB1.toInt(), 0xFFFFB74D.toInt(),
            0xFFB39DDB.toInt(), 0xFF90CAF9.toInt(), 0xFF80CBC4.toInt(),
        )

        /** Pen types with settings, in toolbar order, then the highlighter. */
        val brushIds: List<String> get() = PenPresets.pens.map { it.brushId } + BrushIds.HIGHLIGHTER + PenPresets.stamps.map { it.brushId }

        /** Factory settings of [brushId]. */
        fun default(brushId: String): PenConfig {
            if (brushId == BrushIds.HIGHLIGHTER) {
                return PenConfig(BrushIds.HIGHLIGHTER, highlighterColors[0], BrushCatalog.highlighter.defaultWidth, 1f, prediction = false, colors = highlighterColors)
            }
            val p = PenPresets.forBrush(brushId)
            return PenConfig(
                p.brushId, BrushCatalog.colors[0], p.width, p.opacity,
                // The pencil shades when tilted, as a real one does.
                tilt = if (p.brushId == BrushIds.PENCIL) 0.4f else 0f,
                stampVariants = if (BrushIds.isStamp(p.brushId)) listOf(StampVariant.builtIn(p.brushId)) else emptyList(),
            )
        }

        fun defaults(): Map<String, PenConfig> = brushIds.associateWith { default(it) }

        /**
         * Saved settings [text] of an old pen ([oldId]: ballpoint, fountain or pen) moved to the ink
         * pen that replaced it: the same colours, opacity and feel, the width scaled so a line at
         * medium pressure is as wide as before (the ink pens have other pressure ranges). Null when
         * [oldId] was not replaced or [text] does not decode.
         */
        fun migrate(oldId: String, text: String?): PenConfig? {
            val newId = BrushIds.current(oldId)
            if (newId == oldId) return null
            val c = decode(newId, text) ?: return null
            fun mid(def: BrushDef): Float { val m = def.minWidthFactor(c.sensitivity); return m + (1f - m) * 0.5f }
            val scale = mid(BrushCatalog.get(oldId)) / mid(BrushCatalog.get(newId))
            return c.copy(width = (c.width * scale * 10f).roundToInt() / 10f).clamped()
        }

        /**
         * "1|color|width|opacity|stability|tip|sensitivity|curve|tilt|prediction|c1,c2,…"
         * (colours as hex ARGB), then for stamp brushes "|activeVariant|variants"
         * ([StampVariant.encode]). The settings-table encoding.
         */
        fun encode(c: PenConfig): String = listOf(
            "1", hex(c.color), c.width, c.opacity, c.stability, c.tip, c.sensitivity, c.curve, c.tilt,
            if (c.prediction) "1" else "0", c.colors.joinToString(",") { hex(it) },
        ).let {
            when {
                c.isStamp -> it + listOf(c.stampActive, StampVariant.encode(c.stampVariants))
                c.isInk -> it + listOf(encodeInk(c.inkParams))
                c.brushId == BrushIds.HIGHLIGHTER -> it + c.highlighterTip.name
                else -> it
            }
        }.joinToString("|")

        /** "key:value,key:value" (ink pens' Advanced values). */
        fun encodeInk(params: Map<Int, Float>): String = params.toSortedMap().entries.joinToString(",") { "${it.key}:${it.value}" }

        /** Reads [encodeInk]'s output; malformed entries are skipped. */
        fun decodeInk(text: String?): Map<Int, Float> = text.orEmpty().split(",").mapNotNull { e ->
            val kv = e.split(":")
            if (kv.size != 2) return@mapNotNull null
            val k = kv[0].toIntOrNull() ?: return@mapNotNull null
            val v = kv[1].toFloatOrNull()?.takeIf { it.isFinite() } ?: return@mapNotNull null
            k to v
        }.toMap()

        /** Reads [encode]'s output for [brushId]; null if missing or malformed (then the defaults apply). */
        fun decode(brushId: String, text: String?): PenConfig? {
            val p = text?.split('|') ?: return null
            if (p.size < 11 || p[0] != "1") return null
            val d = default(brushId)
            return runCatching {
                PenConfig(
                    brushId,
                    color = p[1].toLong(16).toInt(),
                    width = p[2].toFloat(),
                    opacity = p[3].toFloat(),
                    stability = p[4].toFloat(),
                    tip = p[5].toFloat(),
                    sensitivity = p[6].toFloat(),
                    curve = p[7].toFloat(),
                    tilt = p[8].toFloat(),
                    prediction = p[9] == "1",
                    colors = p[10].split(',').mapNotNull { it.toLongOrNull(16)?.toInt() }.ifEmpty { d.colors }.let { row ->
                        if (brushId == BrushIds.HIGHLIGHTER && p.size == 11 && row == highlighterColors.take(5)) highlighterColors else row
                    },
                    stampActive = if (brushId == BrushIds.HIGHLIGHTER) StampVariant.BUILT_IN else p.getOrNull(11) ?: StampVariant.BUILT_IN,
                    stampVariants = StampVariant.decode(p.getOrNull(12)),
                    inkParams = if (BrushIds.isInk(brushId)) decodeInk(p.getOrNull(11)) else emptyMap(),
                    highlighterTip = if (brushId == BrushIds.HIGHLIGHTER) {
                        HighlighterTip.entries.find { it.name == p.getOrNull(11) } ?: HighlighterTip.Round
                    } else HighlighterTip.Round,
                ).clamped()
            }.getOrNull()
        }

        private fun hex(argb: Int) = (argb.toLong() and 0xFFFFFFFFL).toString(16)
        private fun Float.finite(d: Float) = if (isFinite()) this else d
    }
}

/**
 * Stability: smooths a finished stroke's path. 0 leaves it untouched; 1 is strong. The ends stay
 * where they were written; pressure, tilt and timing are kept.
 */
object Stabilizer {
    fun apply(p: StrokePoints, amount: Float): StrokePoints {
        val a = amount.coerceIn(0f, 1f)
        if (a <= 0.01f || p.size < 5) return p
        val radius = (1 + a * 5f).roundToInt()
        val passes = 1 + (a * 2.5f).toInt()
        var out = p
        repeat(passes) { out = Beautifier.smooth(out, radius = radius, pressureRadius = 0) }
        return out
    }
}

/**
 * Stroke width at every point: the brush's pressure range after the device pressure calibration
 * ([curve], [strength]) and the stroke's own [StrokeFeel] (sensitivity, pressure curve, tilt
 * response and tapered tips). With the default feel this is exactly [BrushDef.widthAt].
 */
object StrokeWidths {
    /** How much a fully tilted stylus widens the line at tilt response 1. */
    const val TILT_GAIN = 1.5f
    /** Length of a tapered end, in multiples of the base width (at most half the stroke). */
    const val TAPER_WIDTHS = 4f

    /** The pressure curve a stroke is drawn with: the device curve times the stroke's own. */
    fun curveFor(stroke: Stroke, curve: PressureCurve): PressureCurve {
        val f = stroke.brush.feel.curve
        return if (f == 1f) curve else PressureCurve(curve.exponent * f)
    }

    /** Full width (not half) of each point of [stroke], in page units. */
    fun widths(stroke: Stroke, curve: PressureCurve = PressureCurve.Linear, strength: Float = PressureStrength.DEFAULT, live: Boolean = false): FloatArray {
        // Ink pens (pen types): speed, nib direction, pooling and taper as well.
        if (BrushIds.isInk(stroke.brush.brushId)) return InkPens.widths(stroke, curve, strength, live)
        val def = BrushCatalog.get(stroke.brush.brushId)
        val feel = stroke.brush.feel
        val p = stroke.points
        val n = p.size
        val c = curveFor(stroke, curve)
        val st = strength * feel.sensitivity
        val base = stroke.brush.baseWidth
        val out = FloatArray(n)
        for (i in 0 until n) {
            var w = def.widthAt(base, p.pressure(i), c, st)
            if (feel.tilt > 0f) w *= 1f + feel.tilt * TILT_GAIN * sin(p.tilt(i).coerceIn(0f, 1.5707964f))
            out[i] = w
        }
        if (feel.tip < 1f && n >= 2) taperInPlace(p, out, feel.tip, base)
        return out
    }

    internal fun taperInPlace(p: StrokePoints, w: FloatArray, tip: Float, base: Float) {
        val n = p.size
        val along = FloatArray(n)
        for (i in 1 until n) {
            val dx = p.x(i) - p.x(i - 1); val dy = p.y(i) - p.y(i - 1)
            along[i] = along[i - 1] + sqrt(dx * dx + dy * dy)
        }
        val total = along[n - 1]
        if (total <= 0f) return
        val t = minOf(TAPER_WIDTHS * base, total / 2f).coerceAtLeast(1e-3f)
        for (i in 0 until n) {
            val d = minOf(along[i], total - along[i]) / t
            if (d >= 1f) continue
            val s = d * d * (3f - 2f * d) // smoothstep
            w[i] *= tip + (1f - tip) * s
        }
    }
}

/**
 * A cubic Bézier easing (control points (1/3, y1) and (2/3, y2), so x runs evenly) that best
 * fits the pressure curve p^[exponent] in least squares. Android's Ink brushes take response
 * curves only as Béziers; this keeps them close to the shared [PressureCurve].
 */
object CurveFit {
    /** x1, y1, x2, y2. */
    fun bezier(exponent: Float): FloatArray {
        var s11 = 0.0; var s12 = 0.0; var s22 = 0.0; var r1 = 0.0; var r2 = 0.0
        val n = 64
        for (k in 0..n) {
            val t = k.toDouble() / n
            val b1 = 3 * (1 - t) * (1 - t) * t
            val b2 = 3 * (1 - t) * t * t
            val r = t.pow(exponent.toDouble()) - t * t * t
            s11 += b1 * b1; s12 += b1 * b2; s22 += b2 * b2; r1 += b1 * r; r2 += b2 * r
        }
        val det = s11 * s22 - s12 * s12
        val a = (r1 * s22 - r2 * s12) / det
        val b = (s11 * r2 - s12 * r1) / det
        return floatArrayOf(1f / 3f, a.toFloat(), 2f / 3f, b.toFloat())
    }

    /** The fitted curve's value at [t] (for tests). */
    fun valueAt(c: FloatArray, t: Float): Float {
        val u = 1 - t
        return 3 * u * u * t * c[1] + 3 * u * t * t * c[3] + t * t * t
    }
}
