package app.anotelly.core.ink.stamp

import kotlin.math.atan2
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.sqrt

/**
 * Dabs as flat floats, [STRIDE] per dab: x, y (page units), radius (page units, along the tip's
 * long axis), angle (radians), roundness (0..1), alpha (0..1, one dab's opacity), grain (0..1,
 * how much the paper grain eats into this dab), travel (distance along the stroke, in the
 * stroke's original page units).
 */
class DabBuffer(capacity: Int = 1024) {
    var data = FloatArray(capacity * STRIDE)
        private set
    var size = 0
        private set

    fun clear() { size = 0 }

    /** Gives back the unused end of the array (a finished stroke's buffer starts at 1024 dabs and doubles). */
    fun trimToSize() {
        if (data.size > size * STRIDE) data = data.copyOf(size * STRIDE)
    }

    fun add(x: Float, y: Float, r: Float, angle: Float, roundness: Float, alpha: Float, grain: Float, travel: Float = 0f) {
        if ((size + 1) * STRIDE > data.size) data = data.copyOf(maxOf(data.size * 2, STRIDE * 16))
        val o = size * STRIDE
        data[o] = x; data[o + 1] = y; data[o + 2] = r; data[o + 3] = angle
        data[o + 4] = roundness; data[o + 5] = alpha; data[o + 6] = grain; data[o + 7] = travel
        size++
    }

    fun x(i: Int) = data[i * STRIDE]
    fun y(i: Int) = data[i * STRIDE + 1]
    fun radius(i: Int) = data[i * STRIDE + 2]
    fun angle(i: Int) = data[i * STRIDE + 3]
    fun roundness(i: Int) = data[i * STRIDE + 4]
    fun alpha(i: Int) = data[i * STRIDE + 5]
    fun grain(i: Int) = data[i * STRIDE + 6]
    fun travel(i: Int) = data[i * STRIDE + 7]

    fun copy(): DabBuffer = DabBuffer(0).also { it.data = data.copyOf(); it.size = size }

    companion object {
        const val STRIDE = 8
    }
}

/**
 * Where an emitter carries on from: everything that decides the next dab. A piece of a
 * partly erased stroke stores this, so its dabs are exactly the ones the whole stroke had there.
 */
data class EmitterState(
    /** Random generator state (48 bits). */
    val rng: Long,
    /** Distance still to travel before the next dab, in page units. */
    val toNext: Float,
    /** Smoothed speed, in page units per second. */
    val speed: Float,
    val dirX: Float,
    val dirY: Float,
    /** Distance travelled along the stroke so far. */
    val travel: Float,
)

/**
 * Turns pen samples into dabs, incrementally: each [add] appends only the dabs between the
 * previous sample and this one, so the live stroke never re-places old dabs. Placing the same
 * samples again with the same [seed] gives exactly the same dabs (redraws, exports and the other
 * platform match).
 *
 * Samples are in page units; tilt is radians from vertical (0 = upright), azimuth radians.
 *
 * - [unitScale]: how much the stroke was scaled since it was drawn (lasso). Speeds are divided
 *   by it, the minimum spacing and the travel distance scale with it, so a scaled stroke is
 *   the same marks, larger.
 * - [angleOffset]: how much the stroke was turned since it was drawn; fixed-angle tips turn too.
 * - [start]: carry on from this state instead of starting a new stroke (no dab on the first
 *   sample unless one was due there).
 */
class DabEmitter(
    private val preset: StampPreset,
    seed: Long,
    private val unitScale: Float = 1f,
    private val angleOffset: Float = 0f,
    start: EmitterState? = null,
) {
    val dabs = DabBuffer()

    private var rng = (seed xor 0x5DEECE66DL) and MASK
    private fun rnd(): Float {
        rng = (rng * 0x5DEECE66DL + 0xBL) and MASK
        return (rng ushr 24).toFloat() / (1 shl 24)
    }

    private var has = false
    private var lx = 0f; private var ly = 0f; private var lp = 0f; private var lt = 0f; private var la = 0f
    private var lms = 0L
    private var speed = 0f
    /** Distance still to travel before the next dab. */
    private var toNext = 0f
    private var dirX = 1f; private var dirY = 0f
    private var travel = 0f
    private var resume: EmitterState? = start
    private val minStep = MIN_STEP * unitScale

    /** The state after the samples added so far (see [EmitterState]). */
    fun state(): EmitterState = EmitterState(rng, toNext, speed, dirX, dirY, travel)

    /** An independent copy (for a throw-away predicted tail): same state, separate dabs. */
    fun copy(): DabEmitter {
        val c = DabEmitter(preset, 0L, unitScale, angleOffset)
        c.rng = rng; c.has = has; c.lx = lx; c.ly = ly; c.lp = lp; c.lt = lt; c.la = la; c.lms = lms
        c.speed = speed; c.toNext = toNext; c.dirX = dirX; c.dirY = dirY; c.travel = travel; c.resume = resume
        return c
    }

    /** Adds a sample; returns the index of the first new dab. */
    fun add(x: Float, y: Float, pressure: Float, tilt: Float = 0f, azimuth: Float = 0f, timeMs: Long = 0L): Int {
        val first = dabs.size
        if (!has) {
            has = true
            lx = x; ly = y; lp = pressure; lt = tilt; la = azimuth; lms = timeMs
            val r = resume
            if (r != null) {
                rng = r.rng; toNext = r.toNext; speed = r.speed; dirX = r.dirX; dirY = r.dirY; travel = r.travel
                resume = null
                return first
            }
            dab(x, y, pressure, tilt, azimuth)
            toNext = step(pressure, tilt)
            return first
        }
        val dx = x - lx; val dy = y - ly
        val len = sqrt(dx * dx + dy * dy)
        val dt = (timeMs - lms).coerceAtLeast(1L).toFloat()
        // Smoothed speed in page units per second (exponential, time-based so the sample rate does not matter).
        val k = 1f - exp(-dt / preset.speedSmoothingMs)
        speed += ((len / dt) * 1000f - speed) * k
        if (len > 1e-4f) { dirX = dx / len; dirY = dy / len }
        val travel0 = travel
        var at = toNext
        while (at <= len) {
            val f = at / len
            val p = lp + (pressure - lp) * f
            val t = lt + (tilt - lt) * f
            travel = travel0 + at / unitScale
            dab(lx + dx * f, ly + dy * f, p, t, la + (azimuth - la) * f)
            at += step(p, t)
        }
        toNext = at - len
        travel = travel0 + len / unitScale
        lx = x; ly = y; lp = pressure; lt = tilt; la = azimuth; lms = timeMs
        return first
    }

    private fun sNorm() = (speed / (preset.speedRef * unitScale)).coerceIn(0f, 1f)
    private fun tNorm(tilt: Float) = (tilt / HALF_PI).coerceIn(0f, 1f)

    private fun diameter(pressure: Float, tilt: Float): Float =
        preset.size * preset.sizeDyn.factor(preset.curve(pressure), sNorm(), tNorm(tilt))

    /** Distance to the next dab: spacing × current diameter, never below a floor (no dab storms). */
    private fun step(pressure: Float, tilt: Float): Float =
        max(preset.spacing * diameter(pressure, tilt), minStep)

    private fun dab(x: Float, y: Float, pressure: Float, tilt: Float, azimuth: Float) {
        val p = preset.curve(pressure)
        val s = sNorm()
        val t = tNorm(tilt)
        var d = preset.size * preset.sizeDyn.factor(p, s, t)
        d *= 1f + preset.sizeJitter * (rnd() * 2f - 1f)
        var a = preset.flow * preset.flowDyn.factor(p, s, t)
        a *= 1f - preset.flowJitter * rnd()
        // Scatter: a random offset across and along the stroke.
        val sc = preset.scatter * preset.scatterDyn.factor(p, s, t) * d
        var px = x; var py = y
        if (sc > 0f) {
            val across = (rnd() * 2f - 1f) * sc
            val along = (rnd() * 2f - 1f) * sc
            px += -dirY * across + dirX * along
            py += dirX * across + dirY * along
        }
        var angle = preset.angleDeg * DEG
        angle += if (preset.followDirection) atan2(dirY, dirX) else angleOffset
        angle += (rnd() * 2f - 1f) * preset.angleJitterDeg * DEG
        var round = preset.roundness
        if (preset.tiltFlatten > 0f && t > 0f) {
            // Laid over, the tip touches along the pen's azimuth: flatter and turned that way.
            val flat = preset.tiltFlatten * t
            round *= 1f - 0.8f * flat
            angle = angle * (1f - flat) + (azimuth + HALF_PI) * flat
        }
        val g = preset.grain * (1f - preset.grainPressureFill * p)
        if (d <= 0.01f || a <= 0.002f) return
        dabs.add(px, py, d / 2f, angle, round.coerceIn(0.05f, 1f), a.coerceIn(0f, 1f), g.coerceIn(0f, 1f), travel)
    }

    companion object {
        private const val MASK = (1L shl 48) - 1
        private const val HALF_PI = 1.5707964f
        private const val DEG = 0.017453292f
        /** Smallest distance between dabs, in page units (0.05 pt ≈ 0.02 mm). */
        const val MIN_STEP = 0.05f

        /** All dabs of a finished stroke. Points: x, y, pressure, tilt, azimuth, timeMs per sample. */
        fun place(preset: StampPreset, seed: Long, n: Int, sample: (Int, FloatArray) -> Unit): DabBuffer {
            val e = DabEmitter(preset, seed)
            val tmp = FloatArray(6)
            for (i in 0 until n) {
                sample(i, tmp)
                e.add(tmp[0], tmp[1], tmp[2], tmp[3], tmp[4], tmp[5].toLong())
            }
            return e.dabs
        }
    }
}

/** A stroke's random seed, from its id (64-bit FNV-1a of the id's characters). Taken once, when the stroke is made, and stored with it. */
object StampSeed {
    fun fromId(id: String): Long {
        var h = -0x340d631b7bdddcdbL // FNV offset basis 0xcbf29ce484222325
        for (ch in id) {
            h = h xor ch.code.toLong()
            h *= 0x100000001b3L
        }
        return h
    }
}
