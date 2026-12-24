package app.anotelly.core.ink

import app.anotelly.core.model.BrushIds
import app.anotelly.core.model.InkSpec
import app.anotelly.core.model.Stroke
import app.anotelly.core.model.StrokePoints
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.floor
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Stable keys of the ink-pen parameters stored with each stroke ([InkSpec.params]). Never reuse
 * or renumber a key; readers skip keys they do not know.
 */
object InkParam {
    /** Width at zero pressure, as a fraction of the full width. */
    const val WIDTH_MIN = 1
    /** How much fast movement thins the line (0 = not at all). */
    const val SPEED_THIN = 2
    /** How much slow movement swells the line. */
    const val SLOW_SWELL = 3
    /** Nib angle in degrees (direction of the nib's broad side). */
    const val NIB_ANGLE = 4
    /** Width along the nib's edge as a fraction of the width across it (1 = round tip). */
    const val NIB_THIN = 5
    /** Width at a quickly flicked end, as a fraction (1 = no taper). */
    const val TAPER = 6
    /** How much ink pools (wider, darker) at a slow start or end. */
    const val POOLING = 7
    /** How much wider the first touch of the pen is (ballpoint blob). */
    const val START_BLOB = 8
    /** Ink density of the line's body (the rest comes from the core: pressure, flow). */
    const val BASE_ALPHA = 9
    /** How much pressing harder darkens the line. */
    const val DARKENING = 10
    /** How much the ink density varies along the line. */
    const val FLOW = 11
    /** How often the line skips (fades) when moving very fast. */
    const val SKIP = 12

    /** Range of every key, for clamping and for the settings sliders. */
    val ranges: Map<Int, ClosedFloatingPointRange<Float>> = mapOf(
        WIDTH_MIN to 0.05f..1f,
        SPEED_THIN to 0f..0.8f,
        SLOW_SWELL to 0f..0.8f,
        NIB_ANGLE to 0f..180f,
        NIB_THIN to 0.2f..1f,
        TAPER to 0.05f..1f,
        POOLING to 0f..0.8f,
        START_BLOB to 0f..0.8f,
        BASE_ALPHA to 0.3f..1f,
        DARKENING to 0f..1f,
        FLOW to 0f..0.6f,
        SKIP to 0f..1f,
    )

    val all: List<Int> get() = ranges.keys.toList()
}

/**
 * One built-in ink-pen preset (pen types). Every value is a parameter the user can change on
 * the pen's Advanced page; see [InkParam] for what each one does.
 */
data class InkPreset(
    val id: String,
    val version: Int,
    val widthMin: Float,
    val speedThin: Float = 0f,
    val slowSwell: Float = 0f,
    val nibAngle: Float = 0f,
    val nibThin: Float = 1f,
    val taper: Float = 1f,
    val pooling: Float = 0f,
    val startBlob: Float = 0f,
    val baseAlpha: Float = 1f,
    val darkening: Float = 0f,
    val flow: Float = 0f,
    val skip: Float = 0f,
) {
    operator fun get(key: Int): Float = when (key) {
        InkParam.WIDTH_MIN -> widthMin
        InkParam.SPEED_THIN -> speedThin
        InkParam.SLOW_SWELL -> slowSwell
        InkParam.NIB_ANGLE -> nibAngle
        InkParam.NIB_THIN -> nibThin
        InkParam.TAPER -> taper
        InkParam.POOLING -> pooling
        InkParam.START_BLOB -> startBlob
        InkParam.BASE_ALPHA -> baseAlpha
        InkParam.DARKENING -> darkening
        InkParam.FLOW -> flow
        InkParam.SKIP -> skip
        else -> Float.NaN
    }

    /** This preset with [params] applied (unknown keys skipped, values clamped to their ranges). */
    fun with(params: Map<Int, Float>): InkPreset {
        if (params.isEmpty()) return this
        fun v(key: Int, d: Float): Float {
            val x = params[key] ?: return d
            if (!x.isFinite()) return d
            return x.coerceIn(InkParam.ranges.getValue(key))
        }
        return copy(
            widthMin = v(InkParam.WIDTH_MIN, widthMin),
            speedThin = v(InkParam.SPEED_THIN, speedThin),
            slowSwell = v(InkParam.SLOW_SWELL, slowSwell),
            nibAngle = v(InkParam.NIB_ANGLE, nibAngle),
            nibThin = v(InkParam.NIB_THIN, nibThin),
            taper = v(InkParam.TAPER, taper),
            pooling = v(InkParam.POOLING, pooling),
            startBlob = v(InkParam.START_BLOB, startBlob),
            baseAlpha = v(InkParam.BASE_ALPHA, baseAlpha),
            darkening = v(InkParam.DARKENING, darkening),
            flow = v(InkParam.FLOW, flow),
            skip = v(InkParam.SKIP, skip),
        )
    }
}

/**
 * The built-in ink presets, every version that ever shipped. A stroke names its version
 * ([InkSpec.version]), so tuning a preset later adds a version and never restyles old strokes.
 */
object InkPresets {
    val ballpointV1 = InkPreset(
        BrushIds.INK_BALLPOINT, 1, widthMin = 0.85f, speedThin = 0.06f, startBlob = 0.35f,
        baseAlpha = 0.6f, darkening = 0.45f, flow = 0.04f, skip = 0.5f,
    )
    val fountainV1 = InkPreset(
        BrushIds.INK_FOUNTAIN, 1, widthMin = 0.35f, speedThin = 0.25f, slowSwell = 0.3f,
        nibAngle = 45f, nibThin = 0.65f, taper = 0.25f, pooling = 0.3f,
        baseAlpha = 0.8f, darkening = 0.15f, flow = 0.35f,
    )
    val penV1 = InkPreset(BrushIds.INK_PEN, 1, widthMin = 0.85f)

    private val registry: Map<String, List<InkPreset>> = mapOf(
        BrushIds.INK_BALLPOINT to listOf(ballpointV1),
        BrushIds.INK_FOUNTAIN to listOf(fountainV1),
        BrushIds.INK_PEN to listOf(penV1),
    )

    /** The newest version of [id]; unknown `ink.*` ids (from newer apps) give the pen. */
    fun latest(id: String): InkPreset = (registry[id] ?: registry.getValue(BrushIds.INK_PEN)).last()

    /** Version [version] of [id]; a version this app does not know gives the newest it knows. */
    fun get(id: String, version: Int): InkPreset {
        val list = registry[id] ?: registry.getValue(BrushIds.INK_PEN)
        return list.firstOrNull { it.version == version } ?: list.last()
    }

    /** What [stroke] draws with: its preset version with its own Advanced values. */
    fun resolve(stroke: Stroke): InkPreset {
        val spec = stroke.brush.ink ?: InkSpec()
        return get(stroke.brush.brushId, spec.version).with(spec.params)
    }

    /** The values of [params] that differ from [preset] (what a pen config stores). */
    fun changes(preset: InkPreset, params: Map<Int, Float>): Map<Int, Float> =
        params.filter { (k, v) -> k in InkParam.ranges && v.isFinite() && abs(v.coerceIn(InkParam.ranges.getValue(k)) - preset[k]) > 1e-4f }
            .mapValues { (k, v) -> v.coerceIn(InkParam.ranges.getValue(k)) }
}

/**
 * The ink pens' look (pen types), shared by every renderer on both platforms:
 * - [widths]: the width at every point from pressure, speed, nib direction, start blob, pooling
 *   at slow ends and taper at flicked ends;
 * - [marks]: the line's ink density as a translucent base plus core runs along the centre
 *   (darker with pressure, varying with flow, darkest in pools, faint where a ballpoint skips).
 *
 * Speed comes from the stored point times, in page units per second. Noise (flow, skips) is
 * seeded from the stroke's pressure and timing, which a move, scale or recolour keeps.
 * A [live] stroke (pen still down) gets no effect at its last end, which is not finished yet.
 */
object InkPens {
    /** Below this speed (page units per second) a pen counts as slow (swells, pools). */
    const val SLOW_SPEED = 40f
    /** Above this speed it counts as fast (thins, tapers). */
    const val FAST_SPEED = 600f
    /** A ballpoint starts to skip above this speed. */
    const val SKIP_SPEED = 300f
    /** And skips most at this speed. */
    const val SKIP_FULL_SPEED = 750f
    /** Core runs cover this much of the width, so the line keeps a clean edge. */
    const val CORE = 0.9f
    /** Half-width of the speed window, ms. */
    private const val WINDOW_MS = 24

    fun isInk(stroke: Stroke) = BrushIds.isInk(stroke.brush.brushId)

    /** Full width (not half) at every point of an ink-pen [stroke], page units. */
    fun widths(
        stroke: Stroke,
        curve: PressureCurve = PressureCurve.Linear,
        strength: Float = PressureStrength.DEFAULT,
        live: Boolean = false,
    ): FloatArray = shape(stroke, curve, strength, live).widths

    /** The ink density of [stroke], or null for a pen drawn solid (base density 100 %). */
    fun marks(
        stroke: Stroke,
        curve: PressureCurve = PressureCurve.Linear,
        strength: Float = PressureStrength.DEFAULT,
        live: Boolean = false,
    ): BrushMarks.Marks? {
        val pr = InkPresets.resolve(stroke)
        if (pr.baseAlpha >= 0.999f) return null
        val s = shape(stroke, curve, strength, live, pr)
        return BrushMarks.Marks(pr.baseAlpha, 0f, runs(stroke.points, s.widths, s.core))
    }

    /** Per point: width and core density (0..1). */
    class Shape(val widths: FloatArray, val core: FloatArray, val speed: FloatArray)

    fun shape(
        stroke: Stroke,
        curve: PressureCurve = PressureCurve.Linear,
        strength: Float = PressureStrength.DEFAULT,
        live: Boolean = false,
        preset: InkPreset = InkPresets.resolve(stroke),
    ): Shape {
        val pr = preset
        val p = stroke.points
        val n = p.size
        val base = stroke.brush.baseWidth
        val feel = stroke.brush.feel
        val c = StrokeWidths.curveFor(stroke, curve)
        // Width at zero pressure after the device strength and the stroke's sensitivity, as for
        // every other pen ([BrushDef.minWidthFactor]).
        val st = (strength * feel.sensitivity).coerceIn(0f, PressureStrength.MAX)
        val min = if (pr.widthMin >= 1f) 1f else (1f - (1f - pr.widthMin) * st).coerceIn(PressureStrength.MIN_FACTOR, 1f)

        val w = FloatArray(n)
        val core = FloatArray(n)
        if (n == 0) return Shape(w, core, FloatArray(0))
        val along = alongDistances(p)
        val total = along[n - 1]
        val speed = speeds(p, along)
        val seed = seedOf(p)

        for (i in 0 until n) {
            val pressure = c.apply(p.pressure(i))
            var width = base * (min + (1f - min) * pressure)
            if (feel.tilt > 0f) width *= 1f + feel.tilt * StrokeWidths.TILT_GAIN * sin(p.tilt(i).coerceIn(0f, 1.5707964f))
            // Speed: slow swells, fast thins (no effect where the speed is unknown).
            val sp = speed[i]
            if (!sp.isNaN()) {
                val fast = smooth((sp - SLOW_SPEED) / (FAST_SPEED - SLOW_SPEED))
                width *= 1f + pr.slowSwell * (1f - fast) - pr.speedThin * fast
            }
            // Nib direction: fullest across the nib's broad side.
            if (pr.nibThin < 1f && n >= 2) {
                val a = if (i == 0) 0 else i - 1
                val b = if (i == n - 1) n - 1 else i + 1
                val dx = p.x(b) - p.x(a); val dy = p.y(b) - p.y(a)
                if (dx != 0f || dy != 0f) {
                    val nib = pr.nibAngle * PI.toFloat() / 180f
                    val s = abs(sin(atan2(dy, dx) - nib))
                    width *= pr.nibThin + (1f - pr.nibThin) * s
                }
            }
            w[i] = width
            // Core density: pressure darkens, flow varies along the line.
            var d = (1f - pr.darkening) + pr.darkening * pressure
            if (pr.flow > 0f) d *= 1f - pr.flow * valueNoise(seed, along[i] / (base * 6f + 4f))
            core[i] = d.coerceIn(0f, 1f)
        }

        // The stroke's own tapered tips (pen settings "Tip").
        if (feel.tip < 1f && n >= 2) StrokeWidths.taperInPlace(p, w, feel.tip, base)

        if (n >= 2 && total > 0f) {
            ends(pr, w, core, along, speed, base, total, live)
            if (pr.skip > 0f) skips(pr, w, core, along, speed, seed, base)
        } else if (n == 1 && pr.startBlob > 0f) {
            w[0] *= 1f + pr.startBlob
            core[0] = 1f
        }
        for (i in 0 until n) w[i] = w[i].coerceAtLeast(base * PressureStrength.MIN_FACTOR)
        return Shape(w, core, speed)
    }

    /** Start blob, pooling at slow ends, taper at fast ends. */
    private fun ends(pr: InkPreset, w: FloatArray, core: FloatArray, along: FloatArray, speed: FloatArray, base: Float, total: Float, live: Boolean) {
        val n = w.size
        val startSlow = 1f - smooth((endSpeed(speed, true) - SLOW_SPEED) / (250f - SLOW_SPEED))
        val endSlow = 1f - smooth((endSpeed(speed, false) - SLOW_SPEED) / (250f - SLOW_SPEED))
        val poolLen = minOf(base * 1.4f, total / 3f).coerceAtLeast(1e-3f)
        val taperLen = minOf(base * 4f, total / 3f).coerceAtLeast(1e-3f)
        val blobLen = minOf(base * 1.1f, total / 3f).coerceAtLeast(1e-3f)
        for (i in 0 until n) {
            val fromStart = along[i]
            val fromEnd = total - along[i]
            var f = 1f
            var dark = 0f
            // Start (always: the start is known as soon as the pen touches down).
            if (pr.startBlob > 0f && fromStart < blobLen) {
                val e = 1f - smooth(fromStart / blobLen)
                f *= 1f + pr.startBlob * e
                dark = maxOf(dark, e)
            }
            if (fromStart < poolLen && pr.pooling > 0f) {
                val e = (1f - smooth(fromStart / poolLen)) * startSlow
                f *= 1f + pr.pooling * e
                dark = maxOf(dark, e)
            }
            if (fromStart < taperLen && pr.taper < 1f) {
                val e = (1f - smooth(fromStart / taperLen)) * (1f - startSlow)
                f *= 1f - (1f - pr.taper) * e
            }
            // End (only once the stroke is finished).
            if (!live) {
                if (fromEnd < poolLen && pr.pooling > 0f) {
                    val e = (1f - smooth(fromEnd / poolLen)) * endSlow
                    f *= 1f + pr.pooling * e
                    dark = maxOf(dark, e)
                }
                if (fromEnd < taperLen && pr.taper < 1f) {
                    val e = (1f - smooth(fromEnd / taperLen)) * (1f - endSlow)
                    f *= 1f - (1f - pr.taper) * e
                }
            }
            w[i] *= f
            core[i] = core[i] + (1f - core[i]) * dark
        }
    }

    /** Ballpoint skips: short faint sections where the pen moved very fast. */
    private fun skips(pr: InkPreset, w: FloatArray, core: FloatArray, along: FloatArray, speed: FloatArray, seed: Int, base: Float) {
        val cell = base * 2.5f + 1.5f
        for (i in w.indices) {
            val sp = speed[i]
            if (sp.isNaN()) continue
            val fast = ((sp - SKIP_SPEED) / (SKIP_FULL_SPEED - SKIP_SPEED)).coerceIn(0f, 1f)
            if (fast <= 0f) continue
            // A cell skips when its hash falls under the chance; chance grows with speed.
            val k = floor(along[i] / cell).toInt()
            if (hash01(seed, k) < pr.skip * fast * 0.6f) {
                core[i] *= 0.06f
                w[i] *= 0.92f
            }
        }
    }

    private fun endSpeed(speed: FloatArray, start: Boolean): Float {
        val n = speed.size
        var sum = 0f; var k = 0
        for (j in 0 until minOf(3, n)) {
            val v = speed[if (start) j else n - 1 - j]
            if (!v.isNaN()) { sum += v; k++ }
        }
        // Unknown speed (no times): neither pool nor taper strongly; count as slow-ish.
        return if (k == 0) SLOW_SPEED else sum / k
    }

    /** Distance along the stroke at every point. */
    fun alongDistances(p: StrokePoints): FloatArray {
        val n = p.size
        val along = FloatArray(n)
        for (i in 1 until n) {
            val dx = p.x(i) - p.x(i - 1); val dy = p.y(i) - p.y(i - 1)
            along[i] = along[i - 1] + sqrt(dx * dx + dy * dy)
        }
        return along
    }

    /**
     * Speed at every point, page units per second, over a window of ±[WINDOW_MS] (widened when
     * samples share a timestamp), then smoothed. NaN where the stroke has no usable times.
     */
    fun speeds(p: StrokePoints, along: FloatArray = alongDistances(p)): FloatArray {
        val n = p.size
        val out = FloatArray(n) { Float.NaN }
        if (n < 2 || p.timeMs(n - 1) - p.timeMs(0) <= 0) return out
        for (i in 0 until n) {
            val t = p.timeMs(i)
            var a = i; var b = i
            while (a > 0 && t - p.timeMs(a - 1) <= WINDOW_MS) a--
            while (b < n - 1 && p.timeMs(b + 1) - t <= WINDOW_MS) b++
            // Widen until the window spans some time.
            while (p.timeMs(b) - p.timeMs(a) < 8 && (a > 0 || b < n - 1)) {
                if (a > 0) a--
                if (b < n - 1) b++
            }
            val dt = p.timeMs(b) - p.timeMs(a)
            out[i] = if (dt > 0) (along[b] - along[a]) / dt * 1000f else Float.NaN
        }
        // Fill gaps, then smooth (3-tap, a few passes) so speed noise never makes a ragged edge.
        var last = Float.NaN
        for (i in 0 until n) if (out[i].isNaN()) out[i] = last else last = out[i]
        last = Float.NaN
        for (i in n - 1 downTo 0) if (out[i].isNaN()) out[i] = last else last = out[i]
        if (out[0].isNaN()) return out
        val tmp = FloatArray(n)
        repeat(6) {
            for (i in 0 until n) tmp[i] = (out[maxOf(0, i - 1)] + 2f * out[i] + out[minOf(n - 1, i + 1)]) / 4f
            tmp.copyInto(out)
        }
        return out
    }

    /**
     * Core runs: polylines along the centre with flat ends, each at most a few points long and
     * cut where the density or width changes, so the core follows the outline closely. Each end
     * gets a short square run inside its round cap so the cap is as dark as the line.
     */
    fun runs(p: StrokePoints, w: FloatArray, core: FloatArray): List<BrushMarks.Run> {
        val n = p.size
        val out = ArrayList<BrushMarks.Run>()
        if (n == 0) return out
        fun dot(i: Int, dirX: Float, dirY: Float) {
            val r = w[i] / 2f
            val h = r * 0.7f
            if (core[i] < 0.02f || h <= 0f) return
            out += BrushMarks.Run(floatArrayOf(p.x(i) - dirX * h, p.y(i) - dirY * h, p.x(i) + dirX * h, p.y(i) + dirY * h), 2f * h, core[i])
        }
        if (n == 1) { dot(0, 1f, 0f); return out }
        var s = 0
        while (s < n - 1) {
            var e = s + 1
            var minW = minOf(w[s], w[e])
            while (e < n - 1 && e - s < BrushMarks.RUN_POINTS &&
                abs(core[e + 1] - core[s]) < 0.06f && abs(w[e + 1] - w[s]) < 0.12f * w[s]
            ) {
                e++
                minW = minOf(minW, w[e])
            }
            var sum = 0f
            for (i in s..e) sum += core[i]
            val alpha = sum / (e - s + 1)
            if (alpha >= 0.02f) {
                val pts = FloatArray((e - s + 1) * 2)
                for (i in s..e) { pts[(i - s) * 2] = p.x(i); pts[(i - s) * 2 + 1] = p.y(i) }
                out += BrushMarks.Run(pts, minW * CORE, alpha.coerceIn(0f, 1f))
            }
            s = e
        }
        fun dir(a: Int, b: Int): Pair<Float, Float> {
            val dx = p.x(b) - p.x(a); val dy = p.y(b) - p.y(a)
            val len = sqrt(dx * dx + dy * dy)
            return if (len > 0f) (dx / len) to (dy / len) else 1f to 0f
        }
        dir(0, minOf(n - 1, 2)).let { (x, y) -> dot(0, x, y) }
        dir(maxOf(0, n - 3), n - 1).let { (x, y) -> dot(n - 1, x, y) }
        return out
    }

    /** A seed from the stroke's pressure and timing (unchanged by moving, scaling, recolouring). */
    fun seedOf(p: StrokePoints): Int {
        var h = 0x2545F491 xor p.size
        for (i in 0 until p.size) {
            h = h * 31 + (p.pressure(i) * 10000f).toInt()
            h = h * 31 + p.timeMs(i)
        }
        return h
    }

    /** 0..1, deterministic for (seed, k). */
    fun hash01(seed: Int, k: Int): Float {
        var h = seed xor (k * -0x61c88647)
        h = (h xor (h ushr 16)) * 0x45d9f3b
        h = (h xor (h ushr 16)) * 0x45d9f3b
        h = h xor (h ushr 16)
        return (h ushr 8) / 16777216f
    }

    /** Smooth 1-D value noise in 0..1 with one feature per unit of [x]. */
    fun valueNoise(seed: Int, x: Float): Float {
        val k = floor(x).toInt()
        val f = x - k
        return hash01(seed, k) + (hash01(seed, k + 1) - hash01(seed, k)) * smooth(f)
    }

    private fun smooth(t: Float): Float {
        val x = t.coerceIn(0f, 1f)
        return x * x * (3f - 2f * x)
    }
}
