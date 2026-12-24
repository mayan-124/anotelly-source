package app.anotelly.core.model.audio

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlin.math.abs
import kotlin.math.sqrt

/** Sound in notebooks (docs/features/audio-notes.md): 16 kHz, one channel, 16-bit samples packed to 4 bits. */
object Sound {
    const val RATE = 16_000
    const val MIME = "audio/x-anotelly-adpcm"
    /** Samples in one stored piece: 30 seconds. */
    const val PIECE = RATE * 30
    fun isSound(mime: String) = mime == MIME
    fun ms(samples: Long) = samples * 1000 / RATE
    fun samples(ms: Long) = ms * RATE / 1000
}

/**
 * IMA ADPCM: each sample is a 4-bit step from the one before, a quarter of the size, and simple enough to be the same everywhere.
 * A piece starts with its own first sample, so any piece can be played by itself.
 */
object Adpcm {
    private val STEPS = intArrayOf(7, 8, 9, 10, 11, 12, 13, 14, 16, 17, 19, 21, 23, 25, 28, 31, 34, 37, 41, 45, 50, 55, 60, 66, 73, 80, 88, 97, 107, 118, 130, 143, 157, 173, 190, 209, 230, 253, 279,
        307, 337, 371, 408, 449, 494, 544, 598, 658, 724, 796, 876, 963, 1060, 1166, 1282, 1411, 1552, 1707, 1878, 2066, 2272, 2499, 2749, 3024, 3327, 3660, 4026, 4428, 4871, 5358, 5894, 6484, 7132, 7845,
        8630, 9493, 10442, 11487, 12635, 13899, 15289, 16818, 18500, 20350, 22385, 24623, 27086, 29794, 32767)
    private val MOVES = intArrayOf(-1, -1, -1, -1, 2, 4, 6, 8)
    private const val HEAD = 8

    /** version, step, first sample (2), number of samples (4), then two samples a byte. */
    fun encode(pcm: ShortArray, n: Int = pcm.size): ByteArray {
        var value = if (n > 0) pcm[0].toInt() else 0
        // Start with a step that suits how fast the sound begins, not from silence.
        val rise = (1 until minOf(n, 32)).maxOfOrNull { abs(pcm[it] - pcm[it - 1]) } ?: 0
        var at = STEPS.indexOfFirst { it >= rise }.let { if (it < 0) STEPS.lastIndex else it }
        val out = ByteArray(HEAD + (n + 1) / 2)
        out[0] = 1; out[1] = at.toByte(); out[2] = value.toByte(); out[3] = (value shr 8).toByte()
        for (k in 0..3) out[4 + k] = (n ushr (8 * k)).toByte()
        for (i in 0 until n) {
            val step = STEPS[at]
            var diff = pcm[i] - value
            var code = 0
            if (diff < 0) { code = 8; diff = -diff }
            var s = step
            for (bit in intArrayOf(4, 2, 1)) { if (diff >= s) { code = code or bit; diff -= s }; s = s shr 1 }
            value = next(value, code, step); at = (at + MOVES[code and 7]).coerceIn(0, STEPS.lastIndex)
            val b = HEAD + i / 2
            out[b] = (out[b].toInt() or if (i % 2 == 0) code else code shl 4).toByte()
        }
        return out
    }

    /** The samples of a piece; empty for anything that is not one. */
    fun decode(b: ByteArray): ShortArray {
        if (b.size < HEAD || b[0].toInt() != 1) return ShortArray(0)
        val said = (0..3).sumOf { (b[4 + it].toInt() and 0xFF).toLong() shl (8 * it) }
        val n = minOf(said, (b.size - HEAD) * 2L).coerceAtLeast(0).toInt()
        var at = b[1].toInt().coerceIn(0, STEPS.lastIndex)
        var value = (b[2].toInt() and 0xFF) or (b[3].toInt() shl 8)
        return ShortArray(n) { i ->
            val byte = b[HEAD + i / 2].toInt()
            val code = if (i % 2 == 0) byte and 15 else byte shr 4 and 15
            value = next(value, code, STEPS[at]); at = (at + MOVES[code and 7]).coerceIn(0, STEPS.lastIndex)
            value.toShort()
        }
    }

    private fun next(value: Int, code: Int, step: Int): Int {
        var d = step shr 3
        if (code and 4 != 0) d += step
        if (code and 2 != 0) d += step shr 1
        if (code and 1 != 0) d += step shr 2
        return (if (code and 8 != 0) value - d else value + d).coerceIn(-32768, 32767)
    }
}

/** One stored piece of a recording: [asset] holds [samples] samples that began at wall time [at] (epoch ms). [loud]: a figure 0 to z for each half second. */
@Serializable
data class SoundPiece(val asset: String, val at: Long, val samples: Int, val loud: String = "")

@Serializable
data class SoundMark(val ms: Long, val label: String)

/**
 * A recording. The pieces lie end to end in play time; their wall times have gaps where the recording was paused. Ink knows its own wall
 * time, so the two times are all that is needed to link sound and writing.
 */
@Serializable
data class Recording(val id: String, val title: String, val startedAt: Long, val pieces: List<SoundPiece> = emptyList(), val marks: List<SoundMark> = emptyList()) {
    val samples: Long get() = pieces.sumOf { it.samples.toLong() }
    val lengthMs: Long get() = Sound.ms(samples)

    /** Play time of something that happened at [wall]; null when it was not recorded. */
    fun playTimeAt(wall: Long): Long? {
        var before = 0L
        for (p in pieces) { val len = Sound.ms(p.samples.toLong()); if (wall in p.at..p.at + len) return before + (wall - p.at); before += len }
        return null
    }

    /** When the sound at play time [ms] was heard. */
    fun wallTimeAt(ms: Long): Long {
        var left = ms.coerceAtLeast(0)
        for (p in pieces) { val len = Sound.ms(p.samples.toLong()); if (left < len || p === pieces.last()) return p.at + minOf(left, len); left -= len }
        return startedAt
    }

    /** The piece that holds sample [at], and the first sample of it; null at the end. */
    fun pieceAt(at: Long): Pair<Int, Long>? { var from = 0L; pieces.forEachIndexed { i, p -> if (at < from + p.samples) return i to from; from += p.samples }; return null }

    /** Loudness 0..1 for [n] bars across the whole recording. */
    fun bars(n: Int): FloatArray {
        val all = pieces.joinToString("") { it.loud }
        if (all.isEmpty() || n <= 0) return FloatArray(maxOf(0, n))
        return FloatArray(n) { k -> val a = k * all.length / n; val b = maxOf(a + 1, (k + 1) * all.length / n); (a until minOf(b, all.length)).maxOf { LEVELS.indexOf(all[it]).coerceAtLeast(0) } / LEVELS.lastIndex.toFloat() }
    }

    fun encode(): String = json.encodeToString(serializer(), this)

    companion object {
        const val META = "audio:"
        private const val LEVELS = "0123456789abcdefghijklmnopqrstuvwxyz"
        private val json = Json { ignoreUnknownKeys = true; encodeDefaults = false }
        fun decode(t: String): Recording? = try { json.decodeFromString(serializer(), t) } catch (_: Exception) { null }

        /** One figure for each half second of [pcm]. Speech is quiet most of the time, so the scale is a root. */
        fun loudness(pcm: ShortArray, n: Int = pcm.size): String = buildString {
            val win = Sound.RATE / 2
            for (from in 0 until n step win) append(LEVELS[(sqrt(level(pcm, from, minOf(n, from + win))) * LEVELS.lastIndex).toInt().coerceIn(0, LEVELS.lastIndex)])
        }

        /** How loud [from] until [to] is, 0..1. */
        fun level(pcm: ShortArray, from: Int, to: Int): Float { if (to <= from) return 0f; var s = 0.0; for (i in from until to) s += pcm[i].toDouble() * pcm[i]; return (sqrt(s / (to - from)) / 12000).toFloat().coerceIn(0f, 1f) }
    }
}

/**
 * Plays faster or slower without changing the pitch: short stretches of sound are laid over each other at a new spacing, each moved a little to where it
 * fits the one before best. Feed [push] any amount; it returns what is ready.
 */
class SpeedChanger(speed: Float) {
    private val speed = speed.coerceIn(0.5f, 3f)
    private var held = ShortArray(0)
    private var tail: FloatArray? = null

    fun push(pcm: ShortArray, n: Int = pcm.size): ShortArray {
        if (speed == 1f) return pcm.copyOf(n)
        held = held.copyOf(held.size + n).also { pcm.copyInto(it, held.size, 0, n) }
        val out = ArrayList<ShortArray>()
        val hop = (HALF * speed).toInt()
        var at = 0
        while (at + SEEK + 2 * HALF + maxOf(0, hop - HALF) <= held.size) {
            val before = tail
            val best = if (before == null) 0 else bestShift(at, before)
            val block = ShortArray(HALF)
            for (i in 0 until HALF) {
                val v = held[at + best + i]
                // Fade from the tail of the last stretch into this one.
                val k = i / HALF.toFloat()
                block[i] = if (before == null) v else (before[i] * (1 - k) + v * k).toInt().coerceIn(-32768, 32767).toShort()
            }
            out += block
            tail = FloatArray(HALF) { held[at + best + HALF + it].toFloat() }
            at += hop
        }
        held = held.copyOfRange(minOf(at, held.size), held.size)
        val all = ShortArray(out.sumOf { it.size }); var k = 0
        for (b in out) { b.copyInto(all, k); k += b.size }
        return all
    }

    private fun bestShift(at: Int, before: FloatArray): Int {
        var best = 0; var most = Double.NEGATIVE_INFINITY
        for (d in 0..SEEK step 2) {
            var dot = 0.0; var own = 1.0
            for (i in 0 until HALF step 4) { val v = held[at + d + i].toDouble(); dot += v * before[i]; own += v * v }
            val fit = dot / sqrt(own)
            if (fit > most) { most = fit; best = d }
        }
        return best
    }

    private companion object {
        const val HALF = 240 // 15 ms
        const val SEEK = 200 // one period of a deep voice
    }
}

/** Leaves out long silences: more than [KEEP_MS] of quiet is cut to that. Reports how many samples it swallowed, so the place in the recording stays right. */
class SilenceSkipper {
    private var quiet = 0
    var skipped = 0L
        private set

    fun push(pcm: ShortArray): ShortArray {
        val out = ShortArray(pcm.size); var n = 0
        for (from in pcm.indices step WIN) {
            val to = minOf(pcm.size, from + WIN)
            if (Recording.level(pcm, from, to) < 0.012f) quiet += to - from else quiet = 0
            if (quiet > Sound.RATE * KEEP_MS / 1000) skipped += to - from else { pcm.copyInto(out, n, from, to); n += to - from }
        }
        return out.copyOf(n)
    }

    private companion object { const val WIN = 320; const val KEEP_MS = 350 }
}

/** A plain WAV file any player opens: the pieces one after another. */
object Wav {
    fun header(samples: Long): ByteArray {
        val data = samples * 2
        val b = ByteArray(44)
        fun text(at: Int, t: String) = t.forEachIndexed { i, c -> b[at + i] = c.code.toByte() }
        fun num(at: Int, v: Long, n: Int) { for (k in 0 until n) b[at + k] = (v ushr (8 * k)).toByte() }
        text(0, "RIFF"); num(4, 36 + data, 4); text(8, "WAVEfmt "); num(16, 16, 4); num(20, 1, 2); num(22, 1, 2)
        num(24, Sound.RATE.toLong(), 4); num(28, Sound.RATE * 2L, 4); num(32, 2, 2); num(34, 16, 2); text(36, "data"); num(40, data, 4)
        return b
    }
    fun bytes(pcm: ShortArray): ByteArray = ByteArray(pcm.size * 2) { i -> (pcm[i / 2].toInt() shr (if (i % 2 == 0) 0 else 8)).toByte() }
}
