package app.anotelly.core.model

import app.anotelly.core.model.math.MathText

/** One simple mark, in page units. All four drawers (screen, Android export, Windows picture, Windows PDF) know only these. */
sealed interface Mark {
    data class Fill(val x: Float, val y: Float, val w: Float, val h: Float, val color: Int) : Mark
    /** x, y pairs. */
    class Line(val points: FloatArray, val color: Int, val width: Float) : Mark
    data class Dot(val x: Float, val y: Float, val r: Float, val color: Int, val ring: Int) : Mark
    /** [x] is the left end, [y] the top of a line of [size]. */
    data class Words(val text: String, val x: Float, val y: Float, val size: Float, val color: Int, val bold: Boolean) : Mark
}

/** How wide a text is, in page units. Each drawer measures with the font it draws with. */
fun interface Measure { fun width(text: String, size: Float, bold: Boolean): Float }

/** Tables and graphs as [Mark]s (docs/features/tables-and-maths.md): one picture on the screen and in every export. */
object DrawnElement {
    fun isDrawn(kind: ElementKind) = kind == ElementKind.Table || kind == ElementKind.Graph

    fun marks(e: PageElement, measure: Measure): List<Mark> = when (e.type) {
        ElementKind.Table -> TableData.of(e)?.let { table(e, it, measure) }
        ElementKind.Graph -> GraphData.of(e)?.let { graph(e, it, measure) }
        else -> null
    } ?: emptyList()

    /** Left edges of the columns and top edges of the rows, with the last right and bottom edge. */
    fun columnEdges(e: PageElement, t: TableData): FloatArray = edges(e.x, e.w, t.widths)
    fun rowEdges(e: PageElement, t: TableData): FloatArray = edges(e.y, e.h, t.heights)
    private fun edges(from: Float, size: Float, shares: List<Float>): FloatArray {
        val sum = shares.sum(); var at = from
        return FloatArray(shares.size + 1) { k -> if (k == 0) from else { at += size * shares[k - 1] / sum; at } }
    }

    fun textSize(e: PageElement) = e.fontSize ?: 12f
    private const val PAD = 5f

    private fun table(e: PageElement, t: TableData, m: Measure): List<Mark> {
        val out = ArrayList<Mark>()
        val xs = columnEdges(e, t); val ys = rowEdges(e, t)
        val colour = e.color or 0xFF000000.toInt()
        val size = textSize(e)
        val shown = t.values()
        val paper = e.fill
        if (paper != null && paper != 0) out += Mark.Fill(e.x, e.y, e.w, e.h, paper)
        for (r in 0 until t.rows) {
            val head = t.header && r == 0
            if (head) out += Mark.Fill(e.x, ys[r], e.w, ys[r + 1] - ys[r], mix(colour, 0.84f))
            else if (t.banded && (r - (if (t.header) 1 else 0)) % 2 == 1) out += Mark.Fill(e.x, ys[r], e.w, ys[r + 1] - ys[r], mix(colour, 0.94f))
        }
        if (t.side) out += Mark.Fill(e.x, ys[if (t.header) 1 else 0], xs[1] - xs[0], e.y + e.h - ys[if (t.header) 1 else 0], mix(colour, 0.90f))
        for (r in 0 until t.rows) for (c in 0 until t.cols) {
            val text = shown[r][c]
            if (text.isEmpty()) continue
            val bold = t.header && r == 0 || t.side && c == 0
            val bad = t.cell(r, c).startsWith("=") && text.startsWith("! ")
            val room = xs[c + 1] - xs[c] - 2 * PAD
            val lines = wrap(text, room, size, bold, m)
            val tall = lines.size * size * LINE
            var y = ys[r] + maxOf(2f, (ys[r + 1] - ys[r] - tall) / 2)
            val align = t.aligns.getOrNull(c) ?: if (!bold && TableData.numberOf(text) != null) "end" else "start"
            for (line in lines) {
                if (y + size > ys[r + 1] + 1f) break
                val w = m.width(line, size, bold)
                val x = xs[c] + PAD + when (align) { "end" -> room - w; "center" -> (room - w) / 2; else -> 0f }.coerceAtLeast(0f)
                out += Mark.Words(line, x, y, size, if (bad) 0xFFB3261E.toInt() else if (bold) mix(colour, -0.25f) else INK, bold)
                y += size * LINE
            }
        }
        val rule = mix(colour, 0.45f)
        for (k in 1 until t.rows) out += Mark.Line(floatArrayOf(e.x, ys[k], e.x + e.w, ys[k]), rule, if (k == 1 && t.header) 1.1f else 0.6f)
        for (k in 1 until t.cols) out += Mark.Line(floatArrayOf(xs[k], e.y, xs[k], e.y + e.h), rule, 0.6f)
        out += Mark.Line(floatArrayOf(e.x, e.y, e.x + e.w, e.y, e.x + e.w, e.y + e.h, e.x, e.y + e.h, e.x, e.y), colour, 1.1f)
        return out
    }

    const val LINE = 1.28f
    private const val INK = 0xFF181D2F.toInt()

    /** Words that fit [room]; a word longer than the room is cut. */
    fun wrap(text: String, room: Float, size: Float, bold: Boolean, m: Measure): List<String> {
        val out = ArrayList<String>()
        for (para in text.split('\n')) {
            var line = ""
            for (word in para.split(' ')) {
                val next = if (line.isEmpty()) word else "$line $word"
                if (m.width(next, size, bold) <= room) { line = next; continue }
                if (line.isNotEmpty()) out += line
                var rest = word
                while (rest.length > 1 && m.width(rest, size, bold) > room) {
                    var n = rest.length - 1
                    while (n > 1 && m.width(rest.take(n), size, bold) > room) n--
                    out += rest.take(n); rest = rest.drop(n)
                }
                line = rest
            }
            out += line
        }
        return out
    }

    /** The smallest box that shows all of [t]: columns by their longest words within [maxWidth], rows by their lines. */
    fun fitted(t: TableData, size: Float, maxWidth: Float, m: Measure): Triple<TableData, Float, Float> {
        val shown = t.values()
        val want = List(t.cols) { c -> (0 until t.rows).maxOf { r -> m.width(shown[r][c].substringBefore('\n'), size, t.header && r == 0) }.coerceIn(size * 3, size * 22) + 2 * PAD + 2 }
        val squeeze = minOf(1f, maxWidth / want.sum())
        val widths = want.map { it * squeeze }
        val heights = List(t.rows) { r -> (0 until t.cols).maxOf { c -> wrap(shown[r][c], widths[c] - 2 * PAD, size, t.header && r == 0, m).size } * size * LINE + size * 0.8f }
        return Triple(t.copy(widths = widths, heights = heights), widths.sum(), heights.sum())
    }

    private fun graph(e: PageElement, g: GraphData, m: Measure): List<Mark> {
        val out = ArrayList<Mark>()
        val size = minOf(e.w, e.h) / 30f
        val s = size.coerceIn(5f, 11f)
        fun px(x: Double) = (e.x + (x - g.x0) / (g.x1 - g.x0) * e.w).toFloat()
        fun py(y: Double) = (e.y + (g.y1 - y) / (g.y1 - g.y0) * e.h).toFloat()
        out += Mark.Fill(e.x, e.y, e.w, e.h, e.fill?.takeIf { it != 0 } ?: 0xFFFFFFFF.toInt())
        val sx = GraphData.step(g.x1 - g.x0); val sy = GraphData.step(g.y1 - g.y0)
        val right = e.x + e.w; val foot = e.y + e.h
        for (x in GraphData.ticks(g.x0, g.x1, sx)) out += Mark.Line(floatArrayOf(px(x), e.y, px(x), foot), 0xFFE3E7F0.toInt(), 0.5f)
        for (y in GraphData.ticks(g.y0, g.y1, sy)) out += Mark.Line(floatArrayOf(e.x, py(y), right, py(y)), 0xFFE3E7F0.toInt(), 0.5f)
        // The axes, or the edge nearest to them when they are outside.
        val ax = py(0.0).coerceIn(e.y, foot); val ay = px(0.0).coerceIn(e.x, right)
        if (0.0 in g.y0..g.y1) out += Mark.Line(floatArrayOf(e.x, ax, right, ax), 0xFF6E7588.toInt(), 0.9f)
        if (0.0 in g.x0..g.x1) out += Mark.Line(floatArrayOf(ay, e.y, ay, foot), 0xFF6E7588.toInt(), 0.9f)
        val grey = 0xFF525A70.toInt()
        for (x in GraphData.ticks(g.x0, g.x1, sx)) if (x != 0.0) {
            val t = MathText.number(x, 6); val w = m.width(t, s, false)
            if (px(x) - w / 2 > e.x + 1 && px(x) + w / 2 < right - 1) out += Mark.Words(t, px(x) - w / 2, (ax + 1.5f).coerceAtMost(foot - s * 1.4f), s, grey, false)
        }
        for (y in GraphData.ticks(g.y0, g.y1, sy)) if (y != 0.0 && py(y) - s / 2 > e.y + 1 && py(y) + s < foot - s) {
            val t = MathText.number(y, 6)
            out += Mark.Words(t, (ay + 2f).coerceAtMost(right - m.width(t, s, false) - 2f), py(y) - s * 0.65f, s, grey, false)
        }
        for (f in g.fns) if (f.shown) for (run in g.curve(f)) clipped(run.map { px(it.first) to py(it.second) }, e.y, foot).forEach { out += Mark.Line(it, f.color or 0xFF000000.toInt(), (s * 0.19f).coerceAtLeast(1.1f)) }
        val marks = g.findMarks()
        for (k in marks) {
            val c = (g.fns.getOrNull(k.fn)?.color ?: grey) or 0xFF000000.toInt()
            out += Mark.Dot(px(k.x), py(k.y), s * 0.30f, 0xFFFFFFFF.toInt(), c)
            if (marks.size <= 10) {
                val t = "(${MathText.number(k.x, 4)}, ${MathText.number(k.y, 4)})"; val w = m.width(t, s * 0.92f, false)
                val up = k.kind != GraphData.MarkKind.Dip
                val y = if (up) py(k.y) - s * 1.6f else py(k.y) + s * 0.5f
                out += Mark.Words(t, (px(k.x) + s * 0.3f).coerceIn(e.x + 1, maxOf(e.x + 1, right - w - 1)), y.coerceIn(e.y + 1, foot - s * 1.3f), s * 0.92f, c, false)
            }
        }
        // The names of the curves, top left.
        var y = e.y + 3f
        for (f in g.fns) if (f.shown && GraphData.expr(f.text) != null) { out += Mark.Words(if ('=' in f.text) f.text else "y = ${f.text}", e.x + 4f, y, s * 1.05f, f.color or 0xFF000000.toInt(), true); y += s * 1.45f }
        out += Mark.Line(floatArrayOf(e.x, e.y, right, e.y, right, foot, e.x, foot, e.x, e.y), 0xFFB9C0CC.toInt(), 0.8f)
        return out
    }

    /** Keeps a curve between [top] and [foot], cutting it exactly where it leaves. */
    private fun clipped(p: List<Pair<Float, Float>>, top: Float, foot: Float): List<FloatArray> {
        val out = ArrayList<FloatArray>(); var run = ArrayList<Float>()
        fun end() { if (run.size >= 4) out += run.toFloatArray(); run = ArrayList() }
        for (k in 1 until p.size) {
            val (ax, ay) = p[k - 1]; val (bx, by) = p[k]
            var t0 = 0f; var t1 = 1f; val dy = by - ay
            if (dy == 0f) { if (ay < top || ay > foot) { end(); continue } } else {
                val a = (top - ay) / dy; val b = (foot - ay) / dy
                t0 = maxOf(0f, minOf(a, b)); t1 = minOf(1f, maxOf(a, b))
                if (t0 >= t1) { end(); continue }
            }
            if (t0 > 0f) end()
            if (run.isEmpty()) { run += ax + (bx - ax) * t0; run += ay + dy * t0 }
            run += ax + (bx - ax) * t1; run += ay + dy * t1
            if (t1 < 1f) end()
        }
        end()
        return out
    }

    /** [argb] towards white by [by], or towards black when negative. */
    private fun mix(argb: Int, by: Float): Int {
        fun ch(shift: Int): Int { val v = argb ushr shift and 0xFF; return (if (by >= 0) v + (255 - v) * by else v * (1 + by)).toInt().coerceIn(0, 255) }
        return 0xFF000000.toInt() or (ch(16) shl 16) or (ch(8) shl 8) or ch(0)
    }
}
