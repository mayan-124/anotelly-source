package app.anotelly.core.ink.stamp

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.sin
import kotlin.math.sqrt

/** A square alpha image (0..1), row-major. Sampled with u, v in -1..1. */
class Mask(val size: Int, val alpha: FloatArray) {
    /** Bilinear sample at u, v in -1..1 (0 outside). */
    fun sample(u: Float, v: Float): Float {
        if (u <= -1f || u >= 1f || v <= -1f || v >= 1f) return 0f
        val fx = (u + 1f) * 0.5f * (size - 1)
        val fy = (v + 1f) * 0.5f * (size - 1)
        val x0 = fx.toInt(); val y0 = fy.toInt()
        val x1 = minOf(x0 + 1, size - 1); val y1 = minOf(y0 + 1, size - 1)
        val tx = fx - x0; val ty = fy - y0
        val a = alpha[y0 * size + x0]; val b = alpha[y0 * size + x1]
        val c = alpha[y1 * size + x0]; val d = alpha[y1 * size + x1]
        val top = a + (b - a) * tx
        return top + ((c + (d - c) * tx) - top) * ty
    }

    /** Half the size, each texel the mean of four (a mip level). */
    fun half(): Mask {
        val n = size / 2
        val out = FloatArray(n * n)
        for (y in 0 until n) for (x in 0 until n) {
            val i = (2 * y) * size + 2 * x
            out[y * n + x] = (alpha[i] + alpha[i + 1] + alpha[i + size] + alpha[i + size + 1]) * 0.25f
        }
        return Mask(n, out)
    }
}

/** Deterministic value noise; tileable with [period] cells. Pure integer hashing, so every platform gets the same values. */
internal object Noise {
    fun hash(x: Int, y: Int, seed: Int): Float {
        var h = x * 374761393 + y * 668265263 + seed * 1274126177
        h = (h xor (h ushr 13)) * 1274126177
        h = h xor (h ushr 16)
        return (h and 0xFFFFFF) / 16777215f
    }

    private fun smooth(t: Float) = t * t * (3f - 2f * t)

    fun value(x: Float, y: Float, period: Int, seed: Int): Float {
        val xi = floor(x).toInt(); val yi = floor(y).toInt()
        val tx = smooth(x - xi); val ty = smooth(y - yi)
        val x0 = Math2.mod(xi, period); val x1 = Math2.mod(xi + 1, period)
        val y0 = Math2.mod(yi, period); val y1 = Math2.mod(yi + 1, period)
        val a = hash(x0, y0, seed); val b = hash(x1, y0, seed); val c = hash(x0, y1, seed); val d = hash(x1, y1, seed)
        val top = a + (b - a) * tx
        return top + ((c + (d - c) * tx) - top) * ty
    }

    /** Octaves of [value], normalised to about 0..1. */
    fun fbm(x: Float, y: Float, period: Int, seed: Int, octaves: Int): Float {
        var sum = 0f; var amp = 1f; var norm = 0f; var f = 1
        repeat(octaves) { o ->
            sum += value(x * f, y * f, period * f, seed + o) * amp
            norm += amp; amp *= 0.5f; f *= 2
        }
        return sum / norm
    }
}

internal object Math2 {
    fun mod(a: Int, m: Int): Int { val r = a % m; return if (r < 0) r + m else r }
    fun smoothstep(e0: Float, e1: Float, x: Float): Float {
        val t = ((x - e0) / (e1 - e0)).coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }
}

/**
 * Procedural tip images: original shapes made from noise, so no image assets ship. Every shape is
 * a function of u, v in -1..1, so it can be made at any resolution ([TipPyramid]).
 */
object TipMasks {
    /** The size the spike used; kept for tools that want a single mask. */
    const val SIZE = 64

    fun make(shape: TipShape, hardness: Float, size: Int = SIZE, supersample: Int = 1): Mask {
        val a = FloatArray(size * size)
        val n = supersample.coerceAtLeast(1)
        val inv = 1f / (n * n)
        for (y in 0 until size) for (x in 0 until size) {
            var sum = 0f
            for (sy in 0 until n) for (sx in 0 until n) {
                val u = (x + (sx + 0.5f) / n) / size * 2f - 1f
                val v = (y + (sy + 0.5f) / n) / size * 2f - 1f
                sum += value(shape, hardness, u, v)
            }
            a[y * size + x] = sum * inv
        }
        return Mask(size, a)
    }

    fun value(shape: TipShape, hardness: Float, u: Float, v: Float): Float = when (shape) {
        TipShape.Round -> round(u, v, hardness)
        TipShape.Graphite -> graphite(u, v, hardness)
        TipShape.Chalk -> chalk(u, v)
        TipShape.Bristles -> bristles(u, v)
        TipShape.Spray -> spray(u, v, hardness)
        TipShape.Wash -> wash(u, v, hardness)
    }

    private fun round(u: Float, v: Float, hardness: Float): Float {
        val r = sqrt(u * u + v * v)
        val h = hardness.coerceIn(0f, 0.98f)
        return 1f - Math2.smoothstep(h, 1f, r)
    }

    /**
     * A graphite point: a disc whose edge is slightly ragged, filled with two scales of speckle
     * (fine crystals and a few larger gaps), denser towards the middle where the lead presses.
     */
    private fun graphite(u: Float, v: Float, hardness: Float): Float {
        val r = sqrt(u * u + v * v)
        val ang = (atan2(v, u) / (2f * PI.toFloat()) + 0.5f) * 10f
        val edge = 0.82f + 0.12f * Noise.value(ang, 1.5f, 10, 13)
        val disc = 1f - Math2.smoothstep(edge * hardness.coerceIn(0.5f, 0.95f), edge + 0.08f, r)
        val fine = Noise.fbm((u + 1f) * 9f, (v + 1f) * 9f, 64, 11, 2)
        val gaps = Noise.value((u + 1f) * 3.5f, (v + 1f) * 3.5f, 64, 17)
        val core = 0.8f + 0.2f * (1f - r)
        return disc * core * Math2.smoothstep(0.12f, 0.5f, fine) * (0.7f + 0.3f * Math2.smoothstep(0.2f, 0.5f, gaps))
    }

    private fun chalk(u: Float, v: Float): Float {
        val r = sqrt(u * u + v * v)
        // Ragged outline: the edge radius wobbles with the angle.
        val ang = (atan2(v, u) / (2f * PI.toFloat()) + 0.5f) * 12f
        val edge = 0.72f + 0.25f * Noise.value(ang, 0.5f, 12, 5)
        val body = 1f - Math2.smoothstep(edge - 0.08f, edge, r)
        val speck = Noise.fbm((u + 1f) * 5f, (v + 1f) * 5f, 64, 23, 3)
        return body * Math2.smoothstep(0.35f, 0.65f, speck)
    }

    private fun bristles(u: Float, v: Float): Float {
        // u runs along the brush's width (across the bristles), v along a bristle.
        // Bristles of uneven thickness and load: clumps and fine hairs mix instead of a regular comb.
        val bristle = Noise.fbm((u + 1f) * 11f, 0.5f, 22, 41, 2)
        val length = 0.55f + 0.45f * Noise.value((u + 1f) * 17f, 3.5f, 34, 43)
        val ends = 1f - Math2.smoothstep(length - 0.25f, length, abs(v))
        val sides = 1f - Math2.smoothstep(0.8f, 1f, abs(u))
        return sides * ends * (0.62f + 0.38f * Math2.smoothstep(0.3f, 0.75f, bristle))
    }

    /** An airbrush cone: a Gaussian-like falloff broken into fine droplets towards its rim. */
    private fun spray(u: Float, v: Float, hardness: Float): Float {
        val r2 = u * u + v * v
        if (r2 >= 1f) return 0f
        val falloff = exp(-r2 * (3.2f - 1.6f * hardness.coerceIn(0f, 1f))) * (1f - Math2.smoothstep(0.85f, 1f, sqrt(r2)))
        val drops = Noise.hash(((u + 1f) * 80f).toInt(), ((v + 1f) * 80f).toInt(), 61)
        // Solid in the centre, droplets near the rim.
        val dropKeep = Math2.smoothstep(0.55f * sqrt(r2), 0.55f * sqrt(r2) + 0.25f, drops)
        return falloff * (0.35f + 0.65f * (1f - sqrt(r2) + sqrt(r2) * dropKeep)).coerceAtMost(1f)
    }

    /**
     * A wet ink blot: an irregular outline, pigment pooling into a darker rim, and soft
     * blooms inside.
     */
    private fun wash(u: Float, v: Float, hardness: Float): Float {
        val r = sqrt(u * u + v * v)
        val ang = (atan2(v, u) / (2f * PI.toFloat()) + 0.5f) * 8f
        val edge = 0.78f + 0.18f * Noise.fbm(ang, 2.5f, 8, 71, 2)
        val soft = 0.05f + 0.15f * (1f - hardness.coerceIn(0f, 1f))
        val body = 1f - Math2.smoothstep(edge - soft, edge, r)
        val rim = Math2.smoothstep(edge - 0.5f, edge - 0.06f, r)
        val bloom = Noise.fbm((u + 1f) * 2.5f, (v + 1f) * 2.5f, 64, 73, 2)
        return body * (0.3f + 0.5f * rim + 0.2f * bloom)
    }
}

/**
 * Mip levels of one tip (16 to 512 px). The 128 px level is made procedurally with 4× super
 * sampling and halved down to 16 px, so small dabs read the averaged tip instead of aliasing;
 * 256 and 512 are made only when a dab that large is first drawn (high zoom, big brushes).
 */
class TipPyramid(val shape: TipShape, val hardness: Float) {
    private val base by lazy { TipMasks.make(shape, hardness, 128, supersample = 2) }
    private val small by lazy { val m64 = base.half(); val m32 = m64.half(); arrayOf(m32.half(), m32, m64) }
    private val l256 by lazy { TipMasks.make(shape, hardness, 256) }
    private val l512 by lazy { TipMasks.make(shape, hardness, 512) }

    /** The smallest level at least [diameterPx] wide (the largest for bigger dabs). */
    fun forDiameter(diameterPx: Float): Mask = when {
        diameterPx <= 16f -> small[0]
        diameterPx <= 32f -> small[1]
        diameterPx <= 64f -> small[2]
        diameterPx <= 128f -> base
        diameterPx <= 256f -> l256
        else -> l512
    }

    companion object {
        val LEVELS = intArrayOf(16, 32, 64, 128, 256, 512)
    }
}

/**
 * Paper grain fixed to the page: four octaves of tileable noise with cell sizes S, S/2, S/4 and
 * S/8 page units. Each octave is a [size]² texture, sampled bilinearly in page units.
 *
 * Which octaves are drawn depends on how big their cells are on screen ([lod]): an octave whose
 * cells are under about 1.5 px is replaced by its average and its spread is folded into a
 * softer threshold, so far-out zoom keeps the same tone without shimmering, and at 800 % the
 * finest octave adds paper tooth where a single texture would turn into blotches.
 */
class PaperGrain(val size: Int = 128, seed: Int = 7) {
    private val octaves = Array(OCTAVES) { k ->
        FloatArray(size * size).also { g ->
            // Features about two texels wide.
            for (y in 0 until size) for (x in 0 until size) g[y * size + x] = Noise.fbm(x / 2f, y / 2f, size / 2, seed + 101 * k, 2)
            var lo = 1f; var hi = 0f
            for (v in g) { if (v < lo) lo = v; if (v > hi) hi = v }
            for (i in g.indices) g[i] = (g[i] - lo) / (hi - lo)
        }
    }
    private val means = FloatArray(OCTAVES) { k -> octaves[k].average().toFloat() }
    private val sigmas = FloatArray(OCTAVES) { k ->
        val m = means[k]; var s = 0.0
        for (v in octaves[k]) s += (v - m) * (v - m)
        sqrt(s / octaves[k].size).toFloat()
    }
    /** Each octave turned a little so the noise grids do not line up. */
    private val cosA = FloatArray(OCTAVES) { cos(it * 0.61f) }
    private val sinA = FloatArray(OCTAVES) { sin(it * 0.61f) }
    /** Spread of the combined grain with every octave in, for normalising. */
    private val fullSigma: Float = run {
        var v = 0f; var w = 0f
        for (k in 0 until OCTAVES) { v += WEIGHTS[k] * WEIGHTS[k] * sigmas[k] * sigmas[k]; w += WEIGHTS[k] }
        sqrt(v) / w
    }
    private val baseSigma = sigmas[0]

    /**
     * How the grain is drawn for a cell size of [cellUnits] page units at [pxPerUnit] pixels per
     * page unit. Make one per stamped stroke (or per frame), not per pixel.
     */
    fun lod(cellUnits: Float, pxPerUnit: Float): GrainLod {
        val fade = FloatArray(OCTAVES)
        val inv = FloatArray(OCTAVES)
        var hidden = 0f
        var w = 0f
        for (k in 0 until OCTAVES) w += WEIGHTS[k]
        for (k in 0 until OCTAVES) {
            val cell = cellUnits / (1 shl k)
            val px = cell * pxPerUnit
            val f = Math2.smoothstep(FADE_FROM_PX, FADE_TO_PX, px)
            fade[k] = f
            // Two texels per cell.
            inv[k] = 2f / cell
            val ws = WEIGHTS[k] / w * sigmas[k]
            hidden += ws * ws * (1f - f * f)
        }
        // Contrast so the full-detail grain spreads like one octave did (strength means the same).
        val gain = baseSigma / fullSigma
        // The threshold's soft edge spans about a pixel of grain: crisp tooth when zoomed in,
        // smooth (not aliased) when the cells are small.
        val edge = BASE_EDGE * (EDGE_CELL_PX / (cellUnits * pxPerUnit)).coerceIn(0.25f, 1f)
        return GrainLod(this, fade, inv, w, gain, sqrt(hidden) * gain, edge)
    }

    /** Raw octave [k] at texel coordinates. */
    internal fun octave(k: Int, tx: Float, ty: Float): Float {
        val x = tx * cosA[k] - ty * sinA[k] + k * 37.3f
        val y = tx * sinA[k] + ty * cosA[k] + k * 91.7f
        val ix = floor(x).toInt(); val iy = floor(y).toInt()
        val fx = x - ix; val fy = y - iy
        val x0 = Math2.mod(ix, size); val x1 = if (x0 + 1 == size) 0 else x0 + 1
        val y0 = Math2.mod(iy, size); val y1 = if (y0 + 1 == size) 0 else y0 + 1
        val g = octaves[k]
        val a = g[y0 * size + x0]; val b = g[y0 * size + x1]; val c = g[y1 * size + x0]; val d = g[y1 * size + x1]
        val top = a + (b - a) * fx
        return top + ((c + (d - c) * fx) - top) * fy
    }

    internal fun mean(k: Int) = means[k]

    /** Grain at page point x, y with cells of [scale] page units, every octave in (tests and tools). */
    fun at(x: Float, y: Float, scale: Float): Float = lod(scale, 1000f).at(x, y)

    /** How much of a dab survives at grain value [g] for grain strength [strength] (0..1). */
    fun keep(g: Float, strength: Float): Float = GrainLod.keep(g, strength, 0f)

    companion object {
        const val OCTAVES = 4
        internal val WEIGHTS = floatArrayOf(1f, 0.8f, 0.65f, 0.5f)
        /** Soft edge of the grain threshold when cells are small on screen. */
        internal const val BASE_EDGE = 0.15f
        /** Cells at least this wide on screen (px) get a proportionally sharper edge. */
        internal const val EDGE_CELL_PX = 3f
        /** An octave fades in between these cell sizes on screen. */
        const val FADE_FROM_PX = 1.2f
        const val FADE_TO_PX = 3f
    }
}

/** The grain as drawn at one zoom level (see [PaperGrain.lod]). Immutable; safe across threads. */
class GrainLod internal constructor(
    private val grain: PaperGrain,
    private val fade: FloatArray,
    private val invTexel: FloatArray,
    private val weightSum: Float,
    private val gain: Float,
    /** Spread of the octaves that are faded out; widens the threshold in [keep]. */
    val hiddenSigma: Float,
    /** Soft edge of the threshold at this zoom. */
    private val edge: Float = PaperGrain.BASE_EDGE,
) {
    /** Octaves that contribute anything at this zoom. */
    private val active = (0 until PaperGrain.OCTAVES).filter { fade[it] > 0f }.toIntArray()

    /** True when no octave is drawn (the grain is its average everywhere). */
    val isFlat: Boolean get() = active.isEmpty()

    /**
     * Grain at page point x, y, about 0..1 (0.5 on average). Octaves too fine to draw count as
     * their average.
     */
    fun at(x: Float, y: Float): Float {
        var s = 0f
        for (k in active) {
            val v = grain.octave(k, x * invTexel[k], y * invTexel[k])
            s += PaperGrain.WEIGHTS[k] * fade[k] * (v - grain.mean(k))
        }
        return 0.5f + s / weightSum * gain
    }

    /** How much of a dab survives here for grain strength [strength]. */
    fun keep(g: Float, strength: Float): Float = keep(g, strength, hiddenSigma, edge)

    companion object {
        /**
         * Grain thresholding: only grain above a level set by [strength] takes colour. [hidden]
         * is the spread of detail too fine to draw; the threshold is widened by it, which gives
         * the average of the finer grain instead of its middle value.
         */
        fun keep(g: Float, strength: Float, hidden: Float, edge: Float = PaperGrain.BASE_EDGE): Float {
            if (strength <= 0f) return 1f
            val th = 0.3f + strength * 0.4f
            val w = sqrt(edge * edge + (1.8f * hidden) * (1.8f * hidden))
            val peaks = Math2.smoothstep(th - w, th + w, g)
            return 1f + (peaks - 1f) * strength
        }
    }
}
