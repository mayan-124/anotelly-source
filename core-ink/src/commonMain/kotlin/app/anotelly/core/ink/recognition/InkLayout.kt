package app.anotelly.core.ink.recognition

import app.anotelly.core.model.Rect
import app.anotelly.core.model.Stroke
import app.anotelly.core.model.union
import kotlin.math.abs
import kotlin.math.hypot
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
     * Where most of a stroke's ink lies from top to bottom: the middle 80 % of its length. Tall loops and tails reach into
     * the next line; this part does not, so lines written close together stay apart.
     */
    private fun core(s: Stroke, step: Float): Pair<Float, Float> {
        val p = s.points; val ys = ArrayList<Float>()
        var walked = 0f; var next = 0f
        for (i in 0 until p.size - 1) {
            val length = hypot(p.x(i + 1) - p.x(i), p.y(i + 1) - p.y(i))
            while (next <= walked + length && length > 0f) { ys += p.y(i) + (p.y(i + 1) - p.y(i)) * (next - walked) / length; next += step }
            walked += length
        }
        if (ys.isEmpty()) ys += p.y(0)
        ys.sort()
        fun at(q: Float): Float { val x = q * (ys.size - 1); val i = x.toInt(); return if (i + 1 < ys.size) ys[i] + (ys[i + 1] - ys[i]) * (x - i) else ys[i] }
        return at(0.1f) to at(0.9f)
    }

    private fun mid(v: List<Float>) = v.sorted()[v.size / 2]

    /**
     * Strokes are taken in the order they were written. Each joins the line whose letters are level with its own, the line
     * being written first; going back far to the left and lower starts a new one. Pieces of a line that climbs are joined,
     * a tall letter or tail left alone goes to the line it stands in, and dots, commas and bars go to the nearest line.
     * The numbers were chosen on real handwriting set in pages of 1.8 to 4 letter heights per line (docs/features/live-beautify.md).
     */
    private fun lines(strokes: List<Stroke>): List<List<Stroke>> {
        val b = strokes.map { box(it) }
        val h = b.map { it.height }.filter { it > 3f }.let { if (it.isEmpty()) 12f else mid(it) }
        val cores = strokes.map { core(it, max(h * 0.08f, 0.5f)) }
        fun top(i: Int) = cores[i].first
        fun bottom(i: Int) = cores[i].second
        val (body, small) = strokes.indices.partition { b[it].height > 0.45f * h || b[it].width > 0.9f * h }
        val tallOnes = body.map { bottom(it) - top(it) }.filter { it > 0.2f * h }
        /** A letter height as the cores show it. */
        val letter = max(if (tallOnes.isEmpty()) 0.6f * h else mid(tallOnes), 0.35f * h)

        fun apart(i: Int, j: Int) = max(max(b[j].left - b[i].right, b[i].left - b[j].right), 0f)
        fun near(line: List<Int>, i: Int, most: Int) = if (line.size <= most) line else line.sortedBy { apart(i, it) }.take(most)
        fun left(line: List<Int>) = line.minOf { b[it].left }
        fun right(line: List<Int>) = line.maxOf { b[it].right }
        /** How far [i] is off to the side of [line], in the unit [tall]. */
        fun aside(line: List<Int>, i: Int, tall: Float) = max(max(left(line) - b[i].right, b[i].left - right(line)), 0f) / tall

        val lines = ArrayList<ArrayList<Int>>()
        var last: ArrayList<Int>? = null
        for (i in body) {
            var best: ArrayList<Int>? = null; var least = Float.MAX_VALUE
            for (l in lines) {
                val n = near(l, i, 5)
                val t = mid(n.map { top(it) }); val u = mid(n.map { bottom(it) }); val tall = max(u - t, letter)
                val middle = (top(i) + bottom(i)) / 2
                val shared = (minOf(u, bottom(i)) - max(t, top(i))) / max(minOf(u - t, bottom(i) - top(i)), 1e-3f)
                var far = abs(middle - (t + u) / 2) / tall - 0.5f * max(shared, 0f) + 0.3f * max(aside(l, i, tall) - 3f, 0f)
                if (l === last) {
                    far -= 0.6f
                    val reached = l.takeLast(2).maxOf { b[it].right }; val under = middle - (t + u) / 2
                    // Back to where the line began, clearly lower: the next line, however short the words are.
                    if (under > tall && b[i].left < left(l) + tall && (b[i].right < reached - 0.3f * tall || b[i].left < reached - 1.5f * tall)) far += 1f
                    if (under > 0.7f * tall && b[i].right < reached - 3 * tall) far += 1f
                }
                if (far < least) { least = far; best = l }
            }
            last = if (best != null && least < 1.3f) best.also { it += i } else arrayListOf(i).also { lines += it }
        }

        // Pieces of one line that climbs or was left and taken up again: end to end, and level where they meet.
        fun band(line: List<Int>, x: Float): Pair<Float, Float> {
            val n = line.sortedBy { max(max(b[it].left - x, x - b[it].right), 0f) }.take(4)
            return mid(n.map { top(it) }) to mid(n.map { bottom(it) })
        }
        while (lines.size > 1) {
            var from: ArrayList<Int>? = null; var into: ArrayList<Int>? = null; var least = 0.6f
            for (p in lines) for (q in lines) {
                if (p === q) continue
                val p0 = left(p); val p1 = right(p); val q0 = left(q); val q1 = right(q)
                if (p0 > q0 || minOf(p1, q1) - max(p0, q0) > 0.35f * max(minOf(p1 - p0, q1 - q0), 1f)) continue
                val (pt, pb) = band(p, q0); val (qt, qb) = band(q, p1)
                val tall = max(minOf(pb - pt, qb - qt), letter)
                val off = abs((pt + pb) / 2 - (qt + qb) / 2) / tall
                if (q0 - p1 < 6 * tall && off < least) { least = off; into = p; from = q }
            }
            if (into == null || from == null) break
            into += from; lines.remove(from)
        }

        for (l in lines.sortedBy { it.size }) {
            if (l.size > 2 || lines.size < 2) continue
            for (i in l.toList()) {
                var best: ArrayList<Int>? = null; var most = 0.6f
                for (m in lines) {
                    if (m === l || m.size < l.size) continue
                    val n = near(m, i, 5)
                    val t = mid(n.map { b[it].top }); val u = mid(n.map { b[it].bottom }); val tall = max(u - t, 0.6f * h)
                    if (aside(m, i, tall) > 3f) continue
                    val shared = (minOf(u, bottom(i)) - max(t, top(i))) / max(bottom(i) - top(i), 1e-3f)
                    if (shared > most) { most = shared; best = m }
                }
                if (best != null) { best += i; l.remove(i) }
            }
            if (l.isEmpty()) lines.remove(l)
        }

        for (i in small) {
            val c = (b[i].top + b[i].bottom) / 2; var best: ArrayList<Int>? = null; var least = 2f
            for (l in lines) {
                val n = near(l, i, 5)
                val t = mid(n.map { top(it) }); val u = mid(n.map { bottom(it) }); val tall = max(u - t, letter)
                // Dots and bars stand above their letters far more often than below them.
                val far = (if (c < t) (t - c) / tall * 0.8f else if (c > u) (c - u) / tall * 1.8f else 0f) + 0.25f * max(aside(l, i, tall) - 1.5f, 0f)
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
