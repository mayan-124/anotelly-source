package app.anotelly.core.ink.recognition

import app.anotelly.core.model.BrushSpec
import app.anotelly.core.model.Stroke
import app.anotelly.core.model.StrokePoints
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** A word somebody wrote and what it says. Only its shape is kept, 100 units high: it fits every reader, also one that comes later. */
class HandWord(
    val text: String, val ink: List<IntArray>,
    /** The user said so themself; the others the reader was sure about. */
    val taught: Boolean,
    /** Where it came from (its first stroke), so it can be taken back. */
    val from: String = "",
) {
    fun strokes(): List<Stroke> = ink.mapIndexed { i, p -> val b = StrokePoints.Builder(); for (k in 0 until p.size / 2) b.add(p[2 * k].toFloat(), p[2 * k + 1].toFloat(), .5f); Stroke("h$i", BrushSpec("ballpoint", 0, 1f), b.build()) }

    companion object {
        fun of(text: String, strokes: List<Stroke>, taught: Boolean): HandWord? {
            val ink = strokes.filter { it.points.size > 0 }; val clean = text.trim()
            if (ink.isEmpty() || clean.isEmpty() || clean.length > 24 || clean.any { it.isWhitespace() }) return null
            val b = ink.map { it.points.bounds() }; val left = b.minOf { it.left }; val top = b.minOf { it.top }
            val k = 100f / max(max(b.maxOf { it.bottom } - top, (b.maxOf { it.right } - left) * 0.05f), 1e-3f)
            val parts = ink.map { s ->
                val out = ArrayList<Int>(); val n = s.points.size
                for (i in 0 until n) {
                    val x = ((s.points.x(i) - left) * k).roundToInt(); val y = ((s.points.y(i) - top) * k).roundToInt()
                    if (out.isEmpty() || i == n - 1 || (x - out[out.size - 2]).let { it * it } + (y - out[out.size - 1]).let { it * it } >= 9) { out += x; out += y }
                }
                out.toIntArray()
            }
            return if (parts.sumOf { it.size } > 1600) null else HandWord(clean, parts, taught, strokes.first().id)
        }
    }
}

/** What the reader remembers of one person's handwriting, the newest last. It never leaves the device by itself. */
class HandMemory(val words: List<HandWord> = emptyList()) {
    /** With [w] added. The same word is kept a few times only, and what the user taught stays longest. */
    fun with(w: HandWord): HandMemory {
        val l = (words.filter { it.from.isEmpty() || it.from != w.from } + w).toMutableList()
        val same = l.filter { it.text == w.text }
        if (same.size > SAME) l.remove(same.firstOrNull { !it.taught } ?: same.first())
        while (l.size > MOST) l.remove(l.firstOrNull { !it.taught } ?: l.first())
        return HandMemory(l)
    }
    fun without(from: String): HandMemory = if (words.none { it.from == from }) this else HandMemory(words.filter { it.from != from })

    /** One word a line: how it was learned, where from, the word, its strokes. */
    fun encode(): String = words.joinToString("\n") { w -> (if (w.taught) "t" else "s") + "\t" + w.from + "\t" + w.text + "\t" + w.ink.joinToString(";") { it.joinToString(",") } }

    companion object {
        const val MOST = 320; const val SAME = 4
        fun decode(text: String?): HandMemory = HandMemory(text.orEmpty().lines().mapNotNull { l ->
            val v = l.split('\t'); if (v.size != 4 || v[2].isBlank()) return@mapNotNull null
            val ink = v[3].split(';').map { s -> val n = s.split(',').mapNotNull { it.toIntOrNull() }; if (n.isEmpty() || n.size % 2 != 0) return@mapNotNull null; n.toIntArray() }
            HandWord(v[2], ink, v[0] == "t", v[1])
        }.takeLast(MOST))
    }
}

/**
 * The letters of one person as a network sees them. When a letter is read, the twelve most alike of theirs have a say: measured on people the
 * network never saw, that reads their next words better, also words they never wrote before (docs/features/live-beautify.md).
 */
internal class LetterMemory(private val size: Int) {
    class Word(val seen: FloatArray, val letters: IntArray)

    /** What the network saw at [steps], each made one long. */
    fun word(o: InkNet.Output, steps: IntArray, letters: IntArray): Word = Word(FloatArray(steps.size * size).also { v -> for ((i, t) in steps.withIndex()) unit(o.seen, t * size, v, i * size) }, letters)

    private fun unit(from: FloatArray, a: Int, to: FloatArray, b: Int) { var s = 0f; for (k in 0 until size) s += from[a + k] * from[a + k]; s = 1f / (sqrt(s) + 1e-9f); for (k in 0 until size) to[b + k] = from[a + k] * s }

    fun apply(o: InkNet.Output, words: List<Word>): InkNet.Output {
        if (words.sumOf { it.letters.size } < LEAST) return o
        val log = o.log.copyOf(); val me = FloatArray(size); val best = FloatArray(NEAR); val which = IntArray(NEAR); val says = FloatArray(o.width)
        for (t in 0 until o.steps) {
            val row = t * o.width; val nothing = exp(log[row])
            if (nothing > 0.9f) continue
            unit(o.seen, t * size, me, 0); best.fill(-2f)
            for (w in words) for (i in w.letters.indices) {
                var s = 0f; val at = i * size; val v = w.seen; var k = 0
                while (k < size) { s += v[at + k] * me[k] + v[at + k + 1] * me[k + 1] + v[at + k + 2] * me[k + 2] + v[at + k + 3] * me[k + 3]; k += 4 }
                if (s <= best[NEAR - 1]) continue
                var j = NEAR - 1; while (j > 0 && best[j - 1] < s) { best[j] = best[j - 1]; which[j] = which[j - 1]; j-- }
                best[j] = s; which[j] = w.letters[i]
            }
            val say = ((best[0] - 0.4f) / 0.4f).coerceIn(0f, 1f) * SAY
            if (say <= 0f) continue
            says.fill(0f); var sum = 0f
            for (j in 0 until NEAR) if (best[j] > -2f) { val e = exp((best[j] - best[0]) / SHARP); says[which[j]] += e; sum += e }
            for (k in 1 until o.width) log[row + k] = ln((1 - say) * exp(log[row + k]) + say * (1 - nothing) * says[k] / sum + 1e-9f)
        }
        return InkNet.Output(o.steps, o.width, log, o.seen)
    }

    companion object { private const val NEAR = 12; private const val SAY = 0.7f; private const val SHARP = 0.05f; private const val LEAST = 24 }
}
