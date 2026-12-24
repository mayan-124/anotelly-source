package app.anotelly.core.ink.stamp

import app.anotelly.core.model.Affine
import kotlin.concurrent.Volatile
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * One preset ready to draw: its tip at every mip level and the shared paper grain.
 *
 * [frame] maps today's page position of the stroke to where it was drawn (identity until a
 * lasso moves, scales or turns it), so the grain moves with the stroke and a scaled stroke's
 * grain scales with it.
 */
class StampStyle(val preset: StampPreset, val frame: Affine = Affine.Identity, val grain: PaperGrain = SharedGrain.grain) {
    val tips: TipPyramid = TipCache.get(preset.tip, preset.hardness)

    /** How much the stroke was scaled since it was drawn (1 = not). */
    val unitScale: Float = frame.scaleFactor.let { if (it > 1e-6f) 1f / it else 1f }

    /** The grain as drawn at [pxPerUnit] pixels per page unit. */
    fun grainLod(pxPerUnit: Float): GrainLod = grain.lod(preset.grainScale, pxPerUnit * unitScale)
}

/** Tip pyramids shared by every stroke with the same tip shape and hardness. */
object TipCache {
    @Volatile private var map: Map<Long, TipPyramid> = emptyMap()

    fun get(shape: TipShape, hardness: Float): TipPyramid {
        val h = (hardness.coerceIn(0f, 1f) * 1000f).toInt()
        val key = shape.code.toLong() * 10_000L + h
        map[key]?.let { return it }
        val p = TipPyramid(shape, h / 1000f)
        // Two threads may both make one; both are identical, so either may win.
        map = map + (key to p)
        return p
    }
}

object SharedGrain {
    val grain by lazy { PaperGrain() }
}

/**
 * A CPU rasteriser for dabs, in pure Kotlin so Android and Windows produce identical pixels.
 *
 * It keeps one stroke's **coverage** (0..1 per pixel). Each dab adds `a × (1 − c)`, so dabs
 * build up inside a stroke but never pass full coverage; the stroke is then shown in one colour
 * at the preset's opacity cap. Grain is read at each pixel's page position, so it stays fixed to
 * the paper when the view pans or zooms.
 *
 * The view maps page units to pixels: `px = (x − originX) × scale`.
 */
class DabRaster(val width: Int, val height: Int) {
    val coverage = FloatArray(width * height)

    /** Pixels changed since the last [resetDirty], or empty. */
    var dirtyL = Int.MAX_VALUE; private set
    var dirtyT = Int.MAX_VALUE; private set
    var dirtyR = Int.MIN_VALUE; private set
    var dirtyB = Int.MIN_VALUE; private set

    /** Pixels ever touched since the last [clear] (for cropping a finished stroke). */
    var usedL = Int.MAX_VALUE; private set
    var usedT = Int.MAX_VALUE; private set
    var usedR = Int.MIN_VALUE; private set
    var usedB = Int.MIN_VALUE; private set

    private val streakRow = FloatArray(STREAK_BINS)

    fun clear() {
        if (hasUsed()) {
            for (y in usedT until usedB) coverage.fill(0f, y * width + usedL, y * width + usedR)
            dirtyL = min(dirtyL, usedL); dirtyT = min(dirtyT, usedT); dirtyR = max(dirtyR, usedR); dirtyB = max(dirtyB, usedB)
        }
        usedL = Int.MAX_VALUE; usedT = Int.MAX_VALUE; usedR = Int.MIN_VALUE; usedB = Int.MIN_VALUE
    }

    fun hasDirty() = dirtyR > dirtyL && dirtyB > dirtyT
    fun hasUsed() = usedR > usedL && usedB > usedT

    fun resetDirty() {
        dirtyL = Int.MAX_VALUE; dirtyT = Int.MAX_VALUE; dirtyR = Int.MIN_VALUE; dirtyB = Int.MIN_VALUE
    }

    /** Stamps dabs [from] until [to] of [dabs] in [style]. Returns the number of pixels touched. */
    fun stamp(dabs: DabBuffer, from: Int, to: Int, style: StampStyle, scale: Float, originX: Float, originY: Float): Int =
        stamp(dabs, from, to, style, scale, originX, originY, style.grainLod(scale))

    fun stamp(
        dabs: DabBuffer, from: Int, to: Int, style: StampStyle, scale: Float, originX: Float, originY: Float, lod: GrainLod,
    ): Int {
        val preset = style.preset
        val frame = style.frame
        val identity = frame.isIdentity
        val streaks = preset.streaks
        val streakLen = max(preset.streakLength, 0.5f)
        val invScale = 1f / scale
        var touched = 0
        for (i in from until to) {
            val cx = (dabs.x(i) - originX) * scale
            val cy = (dabs.y(i) - originY) * scale
            var r = dabs.radius(i) * scale
            var alpha = dabs.alpha(i)
            // Under about a pixel, keep the dab one pixel wide and lower its alpha by its area,
            // so far-out zoom shows a faint line instead of nothing or sparkles.
            if (r < MIN_RADIUS_PX) { alpha *= (r * r) / (MIN_RADIUS_PX * MIN_RADIUS_PX); r = MIN_RADIUS_PX }
            val round = dabs.roundness(i)
            val ang = dabs.angle(i)
            val ca = cos(ang); val sa = sin(ang)
            // Half extents of the rotated ellipse's bounding box.
            val ry = r * round
            val ex = sqrt((r * ca) * (r * ca) + (ry * sa) * (ry * sa))
            val ey = sqrt((r * sa) * (r * sa) + (ry * ca) * (ry * ca))
            val x0 = max(0, floor(cx - ex).toInt()); val x1 = min(width, ceil(cx + ex).toInt())
            val y0 = max(0, floor(cy - ey).toInt()); val y1 = min(height, ceil(cy + ey).toInt())
            if (x0 >= x1 || y0 >= y1) continue
            val tip = style.tips.forDiameter(2f * r)
            val g = if (lod.isFlat && dabs.grain(i) > 0f) -1f else dabs.grain(i)
            val flatKeep = if (g < 0f) lod.keep(0.5f, dabs.grain(i)) else 1f
            val useStreaks = streaks > 0f
            // About one bin per pixel across the tip (at most STREAK_BINS): small dabs need few.
            val bins = if (useStreaks) min(STREAK_BINS, max(4, ceil(2f * r).toInt())) else 0
            if (useStreaks) {
                // The tip's load across its width at this point of the stroke: bristles run dry and refill.
                val along = dabs.travel(i) / streakLen
                for (b in 0 until bins) {
                    val n = Noise.fbm(12f * (b + 0.5f) / bins, along, 1 shl 14, 97, 2)
                    streakRow[b] = 1f - streaks * (1f - Math2.smoothstep(0.32f, 0.58f, n))
                }
            }
            val binScale = 0.5f * bins
            val invR = 1f / r; val invRy = 1f / ry
            val a0 = alpha * flatKeep
            for (py in y0 until y1) {
                val dy = py + 0.5f - cy
                val row = py * width
                val pageY = (py + 0.5f) * invScale + originY
                for (px in x0 until x1) {
                    val dx = px + 0.5f - cx
                    val u = (dx * ca + dy * sa) * invR
                    val v = (-dx * sa + dy * ca) * invRy
                    if (abs(u) >= 1f || abs(v) >= 1f) continue
                    var a = tip.sample(u, v)
                    if (a <= 0f) continue
                    a *= a0
                    if (useStreaks) a *= streakRow[((u + 1f) * binScale).toInt().coerceIn(0, bins - 1)]
                    if (g > 0f) {
                        val pageX = (px + 0.5f) * invScale + originX
                        val gv = if (identity) lod.at(pageX, pageY) else lod.at(frame.mapX(pageX, pageY), frame.mapY(pageX, pageY))
                        a *= lod.keep(gv, g)
                    }
                    if (a <= 0f) continue
                    val k = row + px
                    val c = coverage[k]
                    coverage[k] = c + a * (1f - c)
                    touched++
                }
            }
            if (x0 < dirtyL) dirtyL = x0; if (y0 < dirtyT) dirtyT = y0
            if (x1 > dirtyR) dirtyR = x1; if (y1 > dirtyB) dirtyB = y1
            if (x0 < usedL) usedL = x0; if (y0 < usedT) usedT = y0
            if (x1 > usedR) usedR = x1; if (y1 > usedB) usedB = y1
        }
        return touched
    }

    /**
     * Writes premultiplied ARGB for the dirty rectangle into [out] (row stride [width]):
     * [argb]'s colour at `coverage × opacity`. Returns false when nothing is dirty.
     */
    fun writeArgb(out: IntArray, argb: Int, opacity: Float): Boolean {
        if (!hasDirty()) return false
        writeArgb(out, width, 0, 0, dirtyL, dirtyT, dirtyR, dirtyB, argb, opacity)
        return true
    }

    /**
     * Writes premultiplied ARGB of the rectangle [l], [t], [r], [b] into [out] at ([ox], [oy])
     * with row stride [stride].
     */
    fun writeArgb(out: IntArray, stride: Int, ox: Int, oy: Int, l: Int, t: Int, r: Int, b: Int, argb: Int, opacity: Float) {
        val ca = ((argb ushr 24) and 0xFF) / 255f * opacity
        val cr = (argb shr 16) and 0xFF; val cg = (argb shr 8) and 0xFF; val cb = argb and 0xFF
        for (y in t until b) {
            val row = y * width
            var o = (oy + y - t) * stride + ox
            for (x in l until r) {
                out[o++] = premul(coverage[row + x] * ca, cr, cg, cb)
            }
        }
    }

    companion object {
        const val MIN_RADIUS_PX = 0.75f
        private const val STREAK_BINS = 48

        /** Premultiplied ARGB of colour [r], [g], [b] at alpha [a] (0..1). The one conversion every renderer uses. */
        fun premul(a: Float, r: Int, g: Int, b: Int): Int {
            val ai = (a * 255f + 0.5f).toInt()
            if (ai <= 0) return 0
            return (min(ai, 255) shl 24) or ((r * a + 0.5f).toInt() shl 16) or ((g * a + 0.5f).toInt() shl 8) or (b * a + 0.5f).toInt()
        }
    }
}
