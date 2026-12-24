package app.anotelly.core.ink.recognition

import app.anotelly.core.model.Stroke
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/** Ink turned into the numbers the network was trained on (scripts/beautify-reader/feat.py does the same; a test compares them). */
class StrokeFeatures(
    /** [SIZE] numbers for each point. */
    val values: FloatArray,
    /** The stroke each point belongs to. */
    val stroke: IntArray,
) {
    val points: Int get() = stroke.size

    companion object {
        const val SIZE = 9
        private const val STEP = 0.09
        /** A line longer than this is cut before it is read. */
        const val MAX_POINTS = 12_000

        private class Path(val x: DoubleArray, val y: DoubleArray)

        /** Points at even distances along the path, both ends kept. */
        private fun even(p: Path, step: Double): Path {
            val n = p.x.size
            val along = DoubleArray(n)
            for (i in 1 until n) { val dx = p.x[i] - p.x[i - 1]; val dy = p.y[i] - p.y[i - 1]; along[i] = along[i - 1] + sqrt(dx * dx + dy * dy) }
            val length = along[n - 1]
            if (n < 2 || length < 1e-6) return Path(doubleArrayOf(p.x[0], p.x[0]), doubleArrayOf(p.y[0], p.y[0]))
            val m = max(2, (length / step + 0.5).toInt() + 1)
            val x = DoubleArray(m); val y = DoubleArray(m)
            var k = 0
            for (i in 0 until m) {
                val at = length * i / (m - 1)
                while (k < n - 2 && along[k + 1] < at) k++
                val span = along[k + 1] - along[k]
                val t = if (span <= 0.0) 0.0 else ((at - along[k]) / span).coerceIn(0.0, 1.0)
                x[i] = p.x[k] + (p.x[k + 1] - p.x[k]) * t; y[i] = p.y[k] + (p.y[k + 1] - p.y[k]) * t
            }
            return Path(x, y)
        }

        /** [strokes] in the order they were written. Null when there is nothing to read. */
        fun of(strokes: List<Stroke>): StrokeFeatures? {
            val ink = strokes.filter { it.points.size > 0 }.map { s -> Path(DoubleArray(s.points.size) { s.points.x(it).toDouble() }, DoubleArray(s.points.size) { s.points.y(it).toDouble() }) }
            if (ink.isEmpty()) return null
            val minX = ink.minOf { it.x.min() }; val maxX = ink.maxOf { it.x.max() }
            val height = max(max(ink.maxOf { it.y.max() } - ink.minOf { it.y.min() }, (maxX - minX) * 0.02), 1e-3)
            // The size of the writing: how far the ink spreads around its line, whatever is written.
            val coarse = ink.map { even(it, height / 30) }
            val count = coarse.sumOf { it.x.size }
            var slope = 0.0
            val mx = coarse.sumOf { it.x.sum() } / count; val my = coarse.sumOf { it.y.sum() } / count
            if (coarse.maxOf { it.x.max() } - coarse.minOf { it.x.min() } > 3 * height) {
                var up = 0.0; var down = 0.0
                for (p in coarse) for (i in p.x.indices) { val d = p.x[i] - mx; up += d * (p.y[i] - my); down += d * d }
                slope = (up / max(down, 1e-9)).coerceIn(-0.15, 0.15)
            }
            val middle = my - slope * mx
            var spread = 0.0
            for (p in coarse) for (i in p.x.indices) { val r = p.y[i] - slope * p.x[i] - middle; spread += r * r }
            val unit = max(sqrt(spread / count), height * 0.12) * 1.7

            val paths = ink.map { p -> even(Path(DoubleArray(p.x.size) { p.x[it] / unit }, DoubleArray(p.x.size) { (p.y[it] - slope * p.x[it] - middle) / unit }), STEP) }
            val total = min(paths.sumOf { it.x.size }, MAX_POINTS)
            val out = FloatArray(total * SIZE); val owner = IntArray(total)
            var at = 0; var far = -1e9; var lastX = 0.0; var lastY = 0.0
            fun put(k: Int, v: Double, limit: Double, by: Double = 1.0) { out[at * SIZE + k] = (v.coerceIn(-limit, limit) * by).toFloat() }
            for ((s, p) in paths.withIndex()) {
                val n = p.x.size
                for (i in 0 until n) {
                    if (at == total) return StrokeFeatures(out, owner)
                    val a = if (i == 0) 1 else i
                    put(0, (p.x[a] - p.x[a - 1]) / STEP, 2.0); put(1, (p.y[a] - p.y[a - 1]) / STEP, 2.0); put(2, p.y[i], 4.0)
                    if (i == 0) { out[at * SIZE + 3] = 1f; if (s > 0) { put(5, p.x[0] - lastX, 6.0, 0.5); put(6, p.y[0] - lastY, 4.0, 0.5) } }
                    if (i == n - 1) out[at * SIZE + 4] = 1f
                    far = max(far, p.x[i])
                    out[at * SIZE + 7] = ((p.x[i] - far).coerceIn(-6.0, 0.0) * 0.5).toFloat()
                    out[at * SIZE + 8] = (min(n * STEP, 6.0) * 0.3).toFloat()
                    owner[at] = s
                    at++
                }
                lastX = p.x[n - 1]; lastY = p.y[n - 1]
            }
            return StrokeFeatures(out, owner)
        }
    }
}
