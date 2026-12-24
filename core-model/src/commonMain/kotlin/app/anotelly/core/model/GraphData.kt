package app.anotelly.core.model

import app.anotelly.core.model.math.Expr
import app.anotelly.core.model.math.MathException
import app.anotelly.core.model.math.MathParser
import app.anotelly.core.model.math.MathSolver
import app.anotelly.core.model.math.eval
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.pow

@Serializable
data class GraphFn(val text: String, val color: Int, val shown: Boolean = true)

/** What a graph element holds, stored as JSON in its text: the curves, the letters with their values and the part of the plane shown. */
@Serializable
data class GraphData(
    val fns: List<GraphFn>,
    val x0: Double = -10.0, val x1: Double = 10.0, val y0: Double = -10.0, val y1: Double = 10.0,
    val letters: Map<String, Double> = emptyMap(),
    val degrees: Boolean = false,
    /** Marks zeros, peaks, dips and crossings. */
    val marks: Boolean = true,
) {
    fun encode(): String = json.encodeToString(serializer(), this)

    /** Letters other than x used by the curves, which the user can slide. */
    fun freeLetters(): List<String> = fns.flatMap { f -> expr(f.text)?.vars().orEmpty() }.distinct().filter { it != "x" && it != "y" }.sorted()

    fun at(fn: GraphFn, x: Double): Double {
        val e = expr(fn.text) ?: return Double.NaN
        return try { e.eval(degrees) { if (it == "x") x else letters[it] ?: 1.0 } } catch (_: MathException) { Double.NaN }
    }

    fun zoomed(factor: Double, cx: Double = (x0 + x1) / 2, cy: Double = (y0 + y1) / 2): GraphData {
        val w = (x1 - x0) * factor; val h = (y1 - y0) * factor
        if (w !in 1e-6..1e9 || h !in 1e-6..1e9) return this
        return copy(x0 = cx - (cx - x0) * factor, x1 = cx + (x1 - cx) * factor, y0 = cy - (cy - y0) * factor, y1 = cy + (y1 - cy) * factor)
    }

    fun panned(dx: Double, dy: Double) = copy(x0 = x0 + dx, x1 = x1 + dx, y0 = y0 + dy, y1 = y1 + dy)

    /** The curve in graph units, in pieces that do not jump. */
    fun curve(fn: GraphFn, samples: Int = 480): List<List<Pair<Double, Double>>> {
        val out = ArrayList<List<Pair<Double, Double>>>(); var run = ArrayList<Pair<Double, Double>>()
        val h = (x1 - x0) / samples; val tall = y1 - y0
        fun end() { if (run.size > 1) out += run; run = ArrayList() }
        for (k in 0..samples) {
            val x = x0 + k * h; val y = at(fn, x)
            if (!y.isFinite()) { end(); continue }
            run.lastOrNull()?.let { (px, py) ->
                // Across a pole the two ends are far apart and the middle is not between them.
                if (abs(y - py) > tall * 0.5) {
                    val m = at(fn, (px + x) / 2)
                    if (!m.isFinite() || m < minOf(py, y) - tall * 0.01 || m > maxOf(py, y) + tall * 0.01 || abs(y - py) > tall * 20) end()
                }
            }
            // Far outside the picture a point near the edge says enough.
            run += x to y.coerceIn(y0 - tall * 4, y1 + tall * 4)
        }
        end()
        return out
    }

    enum class MarkKind { Zero, Peak, Dip, Crossing }
    data class Mark(val x: Double, val y: Double, val kind: MarkKind, val fn: Int)

    /** The places worth reading off, inside the picture. */
    fun findMarks(): List<Mark> {
        if (!marks) return emptyList()
        val out = ArrayList<Mark>()
        val live = fns.withIndex().filter { it.value.shown && expr(it.value.text) != null }
        fun add(x: Double, y: Double, kind: MarkKind, n: Int) {
            if (x in x0..x1 && y in y0..y1 && out.count { it.fn == n } < 8 && out.none { abs(it.x - x) < (x1 - x0) * 1e-4 && abs(it.y - y) < (y1 - y0) * 1e-4 }) out += Mark(x, y, kind, n)
        }
        for ((n, f) in live) {
            val flat = (0..20).map { at(f, x0 + (x1 - x0) * it / 20) }
            if (flat.filter { it.isFinite() }.let { v -> v.isEmpty() || v.max() - v.min() < 1e-9 }) continue
            for (z in MathSolver.zeros(x0, x1, 1200) { at(f, it) }) add(z, 0.0, MarkKind.Zero, n)
            val h = (x1 - x0) / 600
            var a = at(f, x0); var b = at(f, x0 + h)
            for (k in 2..600) {
                val c = at(f, x0 + k * h)
                if (a.isFinite() && b.isFinite() && c.isFinite() && (b - a) * (c - b) < 0 || a.isFinite() && b.isFinite() && c.isFinite() && b != a && b == c) {
                    val up = b > a
                    var lo = x0 + (k - 2) * h; var hi = x0 + k * h
                    repeat(60) { val p = lo + (hi - lo) / 3; val q = hi - (hi - lo) / 3; if ((at(f, p) < at(f, q)) == up) lo = p else hi = q }
                    val x = ((lo + hi) / 2).let { v -> kotlin.math.round(v * 1e6) / 1e6 }
                    val y = at(f, x)
                    if (y.isFinite() && abs(y - b) < (y1 - y0) * 0.05) add(x, if (abs(y) < 1e-9) 0.0 else y, if (up) MarkKind.Peak else MarkKind.Dip, n)
                }
                a = b; b = c
            }
        }
        for (i in live.indices) for (j in i + 1 until live.size) {
            val f = live[i].value; val g = live[j].value
            for (x in MathSolver.zeros(x0, x1, 1200) { at(f, it) - at(g, it) }.take(8)) add(x, at(f, x), MarkKind.Crossing, live[i].index)
        }
        return out
    }

    companion object {
        const val MAX_FNS = 6
        val COLOURS = listOf(0xFF2F3E9E, 0xFFD6453D, 0xFF2B8A57, 0xFFD98A12, 0xFF8A4FC4, 0xFF1D8FA6).map { it.toInt() }
        private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

        fun of(e: PageElement): GraphData? = e.text?.let(::decode)
        fun decode(t: String): GraphData? = try {
            json.decodeFromString(serializer(), t).takeIf { g -> g.fns.size <= MAX_FNS && listOf(g.x0, g.x1, g.y0, g.y1).all { it.isFinite() } && g.x1 > g.x0 && g.y1 > g.y0 }
        } catch (_: Exception) { null }

        /** The part after "y =" or "f(x) =", read; null when it cannot be. */
        fun expr(text: String): Expr? = cache.getOrPut(text) {
            if (cache.size > 200) cache.clear()
            Parsed(runCatching { MathParser(text.substringAfter('=')).parse() }.getOrNull())
        }.e
        private class Parsed(val e: Expr?)
        private val cache = HashMap<String, Parsed>()

        /** Steps of 1, 2 or 5 that give about [want] lines. */
        fun step(span: Double, want: Int = 8): Double {
            val raw = span / want; val p = 10.0.pow(floor(log10(raw)))
            return p * when { raw / p < 1.5 -> 1.0; raw / p < 3.5 -> 2.0; raw / p < 7.5 -> 5.0; else -> 10.0 }
        }
        fun ticks(a: Double, b: Double, step: Double): List<Double> = (ceil(a / step).toLong()..floor(b / step).toLong()).map { it * step }
    }
}
