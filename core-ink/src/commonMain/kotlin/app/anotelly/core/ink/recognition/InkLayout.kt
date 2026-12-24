package app.anotelly.core.ink.recognition

import app.anotelly.core.model.Rect
import app.anotelly.core.model.Stroke
import app.anotelly.core.model.union
import kotlin.math.abs
import kotlin.math.max

/** Where a word or line of ink sits: its box, baseline and letter height, in page units. */
data class InkMetrics(val left: Float, val top: Float, val right: Float, val bottom: Float, val baseline: Float, val xHeight: Float) {
    val width get() = right - left
}

class InkWord(val strokes: List<Stroke>, val metrics: InkMetrics)
class InkLine(val words: List<InkWord>, val metrics: InkMetrics)

/** Splits handwriting into lines and words from geometry, with pauses as a second signal. */
object InkSegmenter {
    /**
     * @param gapShare a horizontal gap of this share of the letter height separates words.
     * @param pauseMs a pause longer than this makes a smaller gap enough.
     */
    fun segment(strokes: List<Stroke>, gapShare: Float = 0.9f, pauseMs: Int = 400): List<InkLine> {
        val ink = strokes.filter { it.points.size > 0 }
        if (ink.isEmpty()) return emptyList()
        return lines(ink).map { line ->
            val m = metrics(line)
            val words = words(line, m.xHeight, gapShare, pauseMs).map { InkWord(it, metrics(it, m.xHeight)) }
            InkLine(words, m)
        }.sortedBy { it.metrics.baseline }
    }

    private fun box(s: Stroke): Rect = s.points.bounds()

    private fun median(v: List<Float>): Float {
        val s = v.sorted()
        return if (s.size % 2 == 1) s[s.size / 2] else (s[s.size / 2 - 1] + s[s.size / 2]) / 2
    }

    /** A rough letter height: the median height of the strokes that are not dots or bars. */
    private fun heightGuess(strokes: List<Stroke>): Float {
        val heights = strokes.map { box(it).height }.filter { it > 3f }
        return if (heights.isEmpty()) 12f else median(heights)
    }

    /**
     * From left to right each stroke joins the line in whose band of heights it lies, or opens a new one. What is left alone after that (the bar of
     * an F, a tail, a tall letter) goes to the line that reaches it, and dots and commas to the nearest line. Judged on real words, which must stay
     * in one piece, and on pages of them (scripts/beautify-reader).
     */
    private fun lines(strokes: List<Stroke>): List<List<Stroke>> {
        val b = strokes.map { box(it) }; val h = heightGuess(strokes)
        val (body, small) = strokes.indices.partition { b[it].height > 0.45f * h }
        val lines = ArrayList<ArrayList<Int>>()
        fun mid(v: List<Float>) = v.sorted()[v.size / 2]
        /** The heights the line covers near x0..x1: a line may climb, so only its nearest strokes count. */
        fun band(l: List<Int>, r: Rect): Pair<Float, Float> {
            val near = if (l.size <= 5) l else l.sortedBy { max(max(b[it].left - r.right, r.left - b[it].right), 0f) }.take(5)
            return mid(near.map { b[it].top }) to mid(near.map { b[it].bottom })
        }
        for (i in body.sortedBy { b[it].left }) {
            var best: ArrayList<Int>? = null; var most = 0.25f
            for (l in lines) {
                val (top, bottom) = band(l, b[i])
                val share = (minOf(bottom, b[i].bottom) - max(top, b[i].top)) / max(minOf(bottom - top, b[i].height), 1e-3f)
                if (share > most) { most = share; best = l }
            }
            if (best != null) best += i else lines += arrayListOf(i)
        }
        for (l in lines.sortedBy { it.size }) {
            if (l.size > max(2f, 0.34f * body.size)) continue
            for (i in l.toList()) {
                var best: ArrayList<Int>? = null; var least = Float.MAX_VALUE
                for (m in lines) {
                    if (m === l || m.size < l.size || m.isEmpty()) continue
                    val (top, bottom) = band(m, b[i]); val tall = max(bottom - top, 0.6f * h)
                    if (b[i].left > m.maxOf { b[it].right } + 3 * tall || b[i].right < m.minOf { b[it].left } - 3 * tall) continue
                    val far = max(max(top - b[i].bottom, b[i].top - bottom), 0f) / tall
                    if ((b[i].bottom < bottom && far < 1f || b[i].top > top && far < 0.35f) && far < least) { least = far; best = m }
                }
                if (best != null && !(l.size > 1 && least > 0.6f)) { best += i; l -= i }
            }
        }
        lines.removeAll { it.isEmpty() }
        for (i in small) {
            val c = (b[i].top + b[i].bottom) / 2; var best: ArrayList<Int>? = null; var least = 2.5f
            for (l in lines) {
                val (top, bottom) = band(l, b[i]); val tall = max(bottom - top, 0.6f * h)
                val aside = max(max(l.minOf { b[it].left } - b[i].right, b[i].left - l.maxOf { b[it].right }), 0f) / tall
                val far = (if (c < top) (top - c) / tall else if (c > bottom) (c - bottom) / tall * 1.8f else 0f) + 0.25f * max(aside - 1.5f, 0f)
                if (far < least) { least = far; best = l }
            }
            if (best != null) best += i else lines += arrayListOf(i)
        }
        return lines.map { l -> l.sorted().map { strokes[it] } }
    }

    private fun words(line: List<Stroke>, xHeight: Float, gapShare: Float, pauseMs: Int): List<List<Stroke>> {
        val sorted = line.sortedBy { box(it).left }
        val out = ArrayList<ArrayList<Stroke>>()
        var right = 0f
        var lastEnd = 0L
        for (s in sorted) {
            val b = box(s)
            val word = out.lastOrNull()
            val timed = s.startMs > 0L && lastEnd > 0L
            var split = word == null
            if (word != null) {
                val gap = (b.left - right) / max(xHeight, 1f)
                var score = gap / gapShare
                if (timed) {
                    val pause = s.startMs - lastEnd
                    if (pause > pauseMs) score += 0.5f else if (pause in 0..(pauseMs / 2L)) score -= 0.2f
                }
                split = gap > 0f && score > 1f
            }
            val end = if (s.startMs > 0L) s.startMs + s.points.timeMs(s.points.size - 1) else 0L
            if (split) {
                out += arrayListOf(s)
                right = b.right
                lastEnd = end
            } else {
                word!! += s
                right = max(right, b.right)
                lastEnd = max(lastEnd, end)
            }
        }
        val order = line.withIndex().associate { it.value.id to it.index }
        return out.map { w -> w.sortedBy { order[it.id] } }
    }

    /** Lowest ([sign] 1) or highest (-1) turning points of every stroke (screen y grows downwards). */
    private fun extrema(strokes: List<Stroke>, sign: Float): List<Pair<Float, Float>> {
        val out = ArrayList<Pair<Float, Float>>()
        for (s in strokes) {
            val p = s.points
            if (p.size < 3) continue
            val ys = FloatArray(p.size) { sign * p.y(it) }
            val lo = ys.min()
            val hi = ys.max()
            if (hi - lo < 2.5f) continue
            var last = -10
            for (i in 0 until p.size) {
                var top = ys[i]
                for (k in max(0, i - 3)..minOf(p.size - 1, i + 3)) top = max(top, ys[k])
                if (ys[i] == top && i - last > 3 && ys[i] > (hi + lo) / 2) {
                    out += p.x(i) to p.y(i)
                    last = i
                }
            }
        }
        return out
    }

    /** Median of the densest window: ignores descenders and ascenders. */
    private fun densest(values: List<Float>, width: Float): Float {
        var best = values[0]
        var count = -1
        for (v in values) {
            val n = values.count { abs(it - v) <= width }
            if (n > count) { count = n; best = v }
        }
        return median(values.filter { abs(it - best) <= width })
    }

    /** [lineHeight] is the line's letter height: it steadies words too small to measure alone. */
    fun metrics(strokes: List<Stroke>, lineHeight: Float? = null): InkMetrics {
        val b = union(strokes.map { box(it) })!!
        val guess = lineHeight ?: heightGuess(strokes)
        val low = extrema(strokes, 1f).map { it.second }
        val baseline = if (low.isEmpty()) b.bottom else densest(low, 0.2f * guess)
        val tops = extrema(strokes, -1f).map { baseline - it.second }.filter { it > 0.4f * guess }.sorted()
        var xHeight = if (tops.isEmpty()) guess else densest(tops.take(max(1, (tops.size * 3) / 4)), 0.2f * guess)
        if (lineHeight != null) xHeight = xHeight.coerceIn(0.6f * lineHeight, 1.6f * lineHeight)
        return InkMetrics(b.left, b.top, b.right, b.bottom, baseline, max(xHeight, 2f))
    }
}
