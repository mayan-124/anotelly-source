package app.anotelly.core.model

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** Looks of a recall tape, stored in [PageElement.name]; null is [Paper]. Unknown ids look like paper. */
enum class TapePattern(val id: String, val label: String) {
    Paper("paper", "Paper"), Plain("plain", "Plain"), Dots("dots", "Dots"), Checks("checks", "Checks"),
    Waves("waves", "Waves"), Hearts("hearts", "Hearts"), Stars("stars", "Stars");

    companion object { fun of(e: PageElement): TapePattern = entries.firstOrNull { it.id == e.name } ?: Paper }
}

/** The pale marks on a [w] x [h] tape, as filled polygons in tape units (x, y, x, y, ...). Whole marks, spread evenly. */
object TapeMarks {
    private const val MAX = 600

    fun of(p: TapePattern, w: Float, h: Float): List<FloatArray> {
        if (w < 2f || h < 2f) return emptyList()
        val short = minOf(w, h)
        val cell = (short / kotlin.math.round((short / 14f).coerceAtLeast(1f))).coerceAtLeast(maxOf(w, h) / 200f)
        val cols = (w / cell).toInt().coerceAtLeast(1)
        val rows = (h / cell).toInt().coerceAtLeast(1)
        val cw = w / cols
        val ch = h / rows
        val out = ArrayList<FloatArray>()
        fun each(keep: (Int, Int) -> Boolean = { _, _ -> true }, mark: (Float, Float) -> FloatArray) {
            for (r in 0 until rows) for (c in 0 until cols) if (out.size < MAX && keep(r, c)) out += mark((c + .5f) * cw, (r + .5f) * ch)
        }
        val s = minOf(cw, ch) / 2
        when (p) {
            TapePattern.Paper, TapePattern.Plain -> Unit
            TapePattern.Dots -> each { x, y -> ring(x, y, s * .42f) }
            TapePattern.Checks -> each({ r, c -> (r + c) % 2 == 0 }) { x, y -> floatArrayOf(x - cw / 2, y - ch / 2, x + cw / 2, y - ch / 2, x + cw / 2, y + ch / 2, x - cw / 2, y + ch / 2) }
            TapePattern.Hearts -> each { x, y -> place(HEART, x, y, s * 1.3f) }
            TapePattern.Stars -> each { x, y -> place(STAR, x, y, s * 1.4f) }
            TapePattern.Waves -> for (r in 0 until rows) {
                val y = (r + .5f) * ch
                val n = (w / 3f).toInt().coerceIn(4, 400)
                val pts = ArrayList<Float>((n + 1) * 4)
                fun at(i: Int) = y + ch * .2f * sin(2 * PI * (w * i / n) / (cw * 1.6f)).toFloat()
                for (i in 0..n) { pts += w * i / n; pts += at(i) - ch * .09f }
                for (i in n downTo 0) { pts += w * i / n; pts += at(i) + ch * .09f }
                out += pts.toFloatArray()
            }
        }
        return out
    }

    private val HEART get() = Stickers.get("heart")!!.layers[0].points
    private val STAR get() = Stickers.get("star")!!.layers[0].points

    private fun place(unit: FloatArray, x: Float, y: Float, size: Float) = FloatArray(unit.size) { i -> (unit[i] - .5f) * size + if (i % 2 == 0) x else y }
    private fun ring(x: Float, y: Float, r: Float, n: Int = 14) = FloatArray(n * 2) { i ->
        val a = 2 * PI * (i / 2) / n
        if (i % 2 == 0) x + r * cos(a).toFloat() else y + r * sin(a).toFloat()
    }
}
