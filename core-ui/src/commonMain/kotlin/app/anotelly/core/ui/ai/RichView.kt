package app.anotelly.core.ui.ai

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.BaselineShift
import androidx.compose.ui.unit.*
import app.anotelly.core.ui.design.*
import kotlin.math.max

/** A set formula: [w] wide, [up] above and [down] below its base line. */
internal class TexBox(val w: Float, val up: Float, val down: Float, val draw: DrawScope.(x: Float, base: Float) -> Unit)

/** Sets formulas with the system's serif letters. */
internal class TexSetter(private val m: TextMeasurer, private val color: Color, private val px: Float, private val density: Density) {
    private fun word(t: String, size: Float, slant: Boolean = false): TexBox {
        val l = m.measure(t, TextStyle(color = color, fontSize = with(density) { size.toSp() }, fontFamily = FontFamily.Serif, fontStyle = if (slant) FontStyle.Italic else FontStyle.Normal), softWrap = false, maxLines = 1)
        // The line's own room is larger than its letters: capitals reach about 0.72, tails about 0.22 of the size.
        return TexBox(l.size.width.toFloat(), size * .74f, size * .23f) { x, b -> drawText(l, topLeft = Offset(x, b - l.firstBaseline)) }
    }
    private fun line(s: Float) = max(1f, s * .055f)
    private fun empty(w: Float) = TexBox(w, 0f, 0f) { _, _ -> }
    private fun row(l: List<TexBox>) = TexBox(l.sumOf { it.w.toDouble() }.toFloat(), l.maxOfOrNull { it.up } ?: 0f, l.maxOfOrNull { it.down } ?: 0f) { x, b -> var at = x; for (i in l) { i.draw(this, at, b); at += i.w } }
    private fun wide(b: TexBox, gap: Float) = TexBox(b.w + 2 * gap, b.up, b.down) { x, y -> b.draw(this, x + gap, y) }

    fun set(t: Tex, s: Float = px, small: Int = 0): TexBox = when (t) {
        is Tex.Row -> row(t.items.mapIndexed { i, x -> // A sign in front, as in −x, stands close.
            if (x is Tex.Sym && x.gap && (i == 0 || (t.items[i - 1] as? Tex.Sym)?.gap == true)) word(x.text, s) else set(x, s, small) })
        is Tex.Sym -> when { t.big -> word(t.text, s * 1.5f).let { b -> val low = s * .28f; TexBox(b.w, s * 1.02f, s * .5f) { x, y -> b.draw(this, x, y + low) } }; t.gap -> wide(word(t.text, s), if (small > 0) s * .06f else s * .24f); else -> word(t.text, s, t.slant) }
        is Tex.Space -> empty(t.em * s)
        is Tex.Frac -> {
            val k = if (small == 0) s * .92f else s * .8f; val a = set(t.top, k, small + 1); val b = set(t.bottom, k, small + 1); val w = max(a.w, b.w) + s * .24f; val axis = s * .27f; val gap = s * .16f; val th = line(s)
            TexBox(w + s * .12f, axis + gap + a.down + a.up, max(0f, gap + b.up + b.down - axis)) { x, y -> a.draw(this, x + s * .06f + (w - a.w) / 2, y - axis - gap - a.down); b.draw(this, x + s * .06f + (w - b.w) / 2, y - axis + gap + b.up); if (t.line) drawLine(color, Offset(x + s * .06f, y - axis), Offset(x + s * .06f + w, y - axis), th) }
        }
        is Tex.Root -> {
            val b = set(t.body, s, small); val n = t.index?.let { set(it, s * .55f, small + 1) }; val th = line(s); val up = b.up + s * .14f; val d = b.down + s * .04f; val h = up + d; val pre = max(0f, (n?.w ?: 0f) - s * .28f); val hook = s * .52f
            TexBox(pre + hook + b.w + s * .1f, max(up + th, (n?.let { h * .55f - d + it.up + it.down } ?: 0f)), d) { x, y ->
                val p = Path(); p.moveTo(x + pre + s * .04f, y + d - h * .42f); p.lineTo(x + pre + s * .16f, y + d - h * .48f); p.lineTo(x + pre + s * .3f, y + d); p.lineTo(x + pre + hook - s * .04f, y - up); p.lineTo(x + pre + hook + b.w + s * .08f, y - up)
                drawPath(p, color, style = Stroke(th, join = StrokeJoin.Round)); b.draw(this, x + pre + hook, y); n?.draw?.invoke(this, x, y + d - h * .55f)
            }
        }
        is Tex.Script -> {
            val b = set(t.base, s, small); val k = max(s * .7f, px * .5f); val u = t.up?.let { set(it, k, small + 1) }; val d = t.down?.let { set(it, k, small + 1) }; val base = t.base as? Tex.Sym
            if (small == 0 && base != null && (base.big && base.text !in "∫∬∮" || base.text == "lim" || base.text == "max" || base.text == "min")) {
                // Limits stand over and under a sum.
                val w = maxOf(b.w, u?.w ?: 0f, d?.w ?: 0f); val g = s * .1f; TexBox(w + s * .12f, b.up + (u?.let { it.up + it.down + g } ?: 0f), b.down + (d?.let { it.up + it.down + g } ?: 0f)) { x, y -> b.draw(this, x + (w - b.w) / 2, y); u?.let { it.draw(this, x + (w - it.w) / 2, y - b.up - g - it.down) }; d?.let { it.draw(this, x + (w - it.w) / 2, y + b.down + g + it.up) } }
            } else {
                val high = max(s * .38f, b.up - s * .36f); val low = max(s * .18f, b.down - s * .02f); val over = s * .04f
                TexBox(b.w + over + max(u?.w ?: 0f, d?.w ?: 0f) + s * .04f, max(b.up, (u?.let { high + it.up } ?: 0f)), max(b.down, (d?.let { low + it.down } ?: 0f))) { x, y -> b.draw(this, x, y); u?.draw?.invoke(this, x + b.w + over, y - high); d?.draw?.invoke(this, x + b.w + over, y + low) }
            }
        }
        is Tex.Fence -> { val b = set(t.body, s, small); val l = fence(t.left, b, s, true); val r = fence(t.right, b, s, false); row(listOf(l, b, r)).let { TexBox(it.w, max(it.up, l.up), max(it.down, l.down), it.draw) } }
        is Tex.Grid -> {
            val c = t.rows.map { r -> r.map { set(it, s, small) } }; val n = c.maxOfOrNull { it.size } ?: 0; val ws = List(n) { k -> c.maxOf { it.getOrNull(k)?.w ?: 0f } }; val ups = c.map { r -> max(s * .74f, r.maxOfOrNull { it.up } ?: 0f) }; val downs = c.map { r -> max(s * .23f, r.maxOfOrNull { it.down } ?: 0f) }; val gx = s * .8f; val gy = s * .3f
            val h = ups.sum() + downs.sum() + gy * (c.size - 1).coerceAtLeast(0); val w = ws.sum() + gx * (n - 1).coerceAtLeast(0); val axis = s * .27f
            TexBox(w, h / 2 + axis, h / 2 - axis) { x, y -> var top = y - h / 2 - axis; for ((i, r) in c.withIndex()) { val base = top + ups[i]; var at = x; for ((k, b) in r.withIndex()) { b.draw(this, at + (ws[k] - b.w) / 2, base); at += ws[k] + gx }; top = base + downs[i] + gy } }
        }
        is Tex.Mark -> {
            val b = set(t.body, s, small); val th = line(s); val top = b.up + s * .1f
            TexBox(b.w, top + s * .16f, b.down) { x, y -> b.draw(this, x, y); val a = x + b.w * .08f; val e = x + b.w; val h = y - top; val mid = (a + e) / 2
                when (t.mark) { "bar" -> drawLine(color, Offset(a, h), Offset(e, h), th); "vec" -> { drawLine(color, Offset(a, h), Offset(e, h), th); drawLine(color, Offset(e, h), Offset(e - s * .14f, h - s * .09f), th); drawLine(color, Offset(e, h), Offset(e - s * .14f, h + s * .09f), th) }
                    "hat" -> { drawLine(color, Offset(mid - s * .16f, h + s * .05f), Offset(mid, h - s * .08f), th); drawLine(color, Offset(mid, h - s * .08f), Offset(mid + s * .16f, h + s * .05f), th) }; "dot" -> drawCircle(color, s * .06f, Offset(mid, h)); "ddot" -> { drawCircle(color, s * .06f, Offset(mid - s * .12f, h)); drawCircle(color, s * .06f, Offset(mid + s * .12f, h)) }
                    else -> { val p = Path(); p.moveTo(mid - s * .18f, h + s * .04f); p.cubicTo(mid - s * .08f, h - s * .12f, mid + s * .08f, h + s * .12f, mid + s * .18f, h - s * .04f); drawPath(p, color, style = Stroke(th)) } } }
        }
    }

    /** A bracket as high as what it holds. */
    private fun fence(f: String, b: TexBox, s: Float, left: Boolean): TexBox {
        if (f.isEmpty()) return empty(s * .08f)
        val up = max(b.up, s * .74f) + s * .06f; val d = max(b.down, s * .23f) + s * .06f; val th = line(s); val h = up + d
        if (h < s * 1.35f) return word(f, s)
        val w = when (f) { "|" -> s * .22f; "‖" -> s * .36f; else -> s * .36f + minOf(h * .04f, s * .2f) }
        return TexBox(w, up, d) { x, y ->
            val t = y - up; val e = y + d; val a = if (left) x + w - s * .06f else x + s * .06f; val o = if (left) x + s * .08f else x + w - s * .08f; val p = Path(); val st = Stroke(th * 1.25f, cap = StrokeCap.Round, join = StrokeJoin.Round); val m = (t + e) / 2
            when (f) {
                "(", ")" -> { p.moveTo(a, t); p.cubicTo(o, t + h * .22f, o, e - h * .22f, a, e) }
                "[", "]", "⌊", "⌋", "⌈", "⌉" -> { if (f in "[]⌈⌉") { p.moveTo(a, t); p.lineTo(o, t) } else p.moveTo(o, t); p.lineTo(o, e); if (f in "[]⌊⌋") p.lineTo(a, e) }
                "{", "}" -> { val c = (a + o) / 2; p.moveTo(a, t); p.cubicTo(c, t, c, t, c, t + h * .12f); p.lineTo(c, m - h * .1f); p.cubicTo(c, m - h * .02f, o, m, o, m); p.cubicTo(o, m, c, m + h * .02f, c, m + h * .1f); p.lineTo(c, e - h * .12f); p.cubicTo(c, e, c, e, a, e) }
                "⟨", "⟩" -> { p.moveTo(a, t); p.lineTo(o, m); p.lineTo(a, e) }
                "‖" -> { p.moveTo(x + w * .32f, t); p.lineTo(x + w * .32f, e); p.moveTo(x + w * .68f, t); p.lineTo(x + w * .68f, e) }
                else -> { p.moveTo(x + w / 2, t); p.lineTo(x + w / 2, e) }
            }
            drawPath(p, color, style = st)
        }
    }
}

/** True when a formula fits into a line of words: letters, signs, and raised or lowered ones. */
private fun flat(t: Tex): Boolean = when (t) { is Tex.Row -> t.items.all(::flat); is Tex.Sym -> !t.big; is Tex.Space -> true; is Tex.Script -> (t.up == null || t.down == null) && flat(t.base) && listOfNotNull(t.up, t.down).all { it !is Tex.Script && flat(it) }; is Tex.Fence -> flat(t.body); else -> false }

private fun AnnotatedString.Builder.setFlat(t: Tex) {
    when (t) {
        is Tex.Row -> t.items.forEachIndexed { i, x -> if (x is Tex.Sym && x.gap && (i == 0 || (t.items[i - 1] as? Tex.Sym)?.gap == true)) append(x.text) else setFlat(x) }
        is Tex.Sym -> if (t.gap) append("\u2009${t.text}\u2009") else if (t.slant) withStyle(SpanStyle(fontStyle = FontStyle.Italic, fontFamily = FontFamily.Serif)) { append(t.text) } else append(t.text)
        is Tex.Space -> if (t.em > .2f) append(' '); is Tex.Fence -> { append(t.left); setFlat(t.body); append(t.right) }
        is Tex.Script -> { setFlat(t.base); t.up?.let { withStyle(SpanStyle(baselineShift = BaselineShift.Superscript, fontSize = .72.em)) { setFlat(it) } }; t.down?.let { withStyle(SpanStyle(baselineShift = BaselineShift(-.22f), fontSize = .72.em)) { setFlat(it) } } }
        else -> append(Tex.plain(t))
    }
}

/** An answer with its headings, lists, tables and formulas. */
@Composable
internal fun RichText(text: String, color: Color, modifier: Modifier = Modifier) {
    val blocks = remember(text) { Rich.parse(text) }; val c = Ds.colors
    Column(modifier, Arrangement.spacedBy(6.dp)) {
        for ((i, b) in blocks.withIndex()) when (b) {
            is Block.Words -> Runs(b.text, DsType.body, color); is Block.Head -> Runs(b.text, if (b.level <= 2) DsType.section else DsType.bodyStrong, color, Modifier.padding(top = if (i == 0) 0.dp else 6.dp))
            is Block.Item -> Row(Modifier.padding(start = (b.deep * 14).dp)) { Verbatim(b.mark, style = DsType.body, color = c.onSurfaceMuted, modifier = Modifier.widthIn(min = 18.dp).padding(end = 6.dp)); Runs(b.text, DsType.body, color, Modifier.weight(1f)) }
            is Block.Formula -> Box(Modifier.fillMaxWidth().padding(vertical = 4.dp), Alignment.Center) { Box(Modifier.horizontalScroll(rememberScrollState())) { FormulaView(b.tex, color, 1.15f) } }
            is Block.Code -> Verbatim(b.text, style = DsType.body.copy(fontFamily = FontFamily.Monospace, fontSize = 12.sp), color = color, modifier = Modifier.fillMaxWidth().background(c.surfaceSunken, DsShape.small).horizontalScroll(rememberScrollState()).padding(DsSpace.sm))
            Block.Line -> Box(Modifier.fillMaxWidth().height(1.dp).background(c.outline))
            is Block.Table -> Box(Modifier.horizontalScroll(rememberScrollState())) { TableView(b.rows, color) }
        }
    }
}

@Composable
private fun TableView(rows: List<List<List<Run>>>, color: Color) {
    val c = Ds.colors; val line = c.outline
    androidx.compose.ui.layout.Layout(content = { for ((r, row) in rows.withIndex()) for (cell in row) Box(Modifier.background(if (r == 0) c.surfaceSunken else Color.Transparent).border(.5.dp, line).padding(horizontal = 8.dp, vertical = 5.dp)) { Runs(cell, if (r == 0) DsType.bodyStrong else DsType.body, color) } }, modifier = Modifier.border(.5.dp, line)) { ms, _ ->
        // Every column as wide as its widest cell, up to 220 dp; then its rows as high as their highest.
        val n = rows[0].size; val most = 220.dp.roundToPx(); val ws = IntArray(n) { k -> rows.indices.maxOf { r -> ms[r * n + k].maxIntrinsicWidth(Constraints.Infinity) }.coerceIn(36.dp.roundToPx(), most) }
        val hs = IntArray(rows.size) { r -> (0 until n).maxOf { k -> ms[r * n + k].minIntrinsicHeight(ws[k]) } }; val ps = ms.mapIndexed { i, m -> m.measure(Constraints.fixed(ws[i % n], hs[i / n])) }
        layout(ws.sum(), hs.sum()) { var y = 0; for (r in rows.indices) { var x = 0; for (k in 0 until n) { ps[r * n + k].place(x, y); x += ws[k] }; y += hs[r] } }
    }
}

@Composable
internal fun FormulaView(t: Tex, color: Color, size: Float = 1f, modifier: Modifier = Modifier) {
    val m = rememberTextMeasurer(); val d = LocalDensity.current; val box = remember(t, color, d, size) { TexSetter(m, color, with(d) { (DsType.body.fontSize * 1.1f * size).toPx() }, d).let { s -> s.set(t) } }
    Canvas(modifier.size(with(d) { box.w.toDp() + 2.dp }, with(d) { (box.up + box.down).toDp() + 4.dp }).semantics { contentDescription = Tex.plain(t) }) { box.draw(this, 1.dp.toPx(), box.up + 2.dp.toPx()) }
}

@Composable
private fun Runs(l: List<Run>, style: TextStyle, color: Color, modifier: Modifier = Modifier) {
    val m = rememberTextMeasurer(); val d = LocalDensity.current; val sunken = Ds.colors.surfaceSunken
    val (text, inline) = remember(l, style, color, d) {
        val put = HashMap<String, InlineTextContent>()
        buildAnnotatedString {
            for ((i, r) in l.withIndex()) withStyle(SpanStyle(fontWeight = if (r.bold) FontWeight.SemiBold else null, fontStyle = if (r.italic) FontStyle.Italic else null, fontFamily = if (r.code) FontFamily.Monospace else null, background = if (r.code) sunken else Color.Unspecified)) {
                val t = r.tex
                if (t == null) append(r.text) else if (flat(t)) setFlat(t) else {
                    val b = TexSetter(m, color, with(d) { style.fontSize.toPx() }, d).set(t, small = 1); val id = "f$i"
                    // The formula's own middle lies on the middle of the line.
                    put[id] = InlineTextContent(with(d) { Placeholder((b.w + 4f).toSp(), (b.up + b.down + 2f).toSp(), PlaceholderVerticalAlign.TextCenter) }) { FormulaInline(b, Tex.plain(t)) }; appendInlineContent(id, Tex.plain(t))
                }
            }
        } to put
    }
    androidx.compose.foundation.text.BasicText(text, modifier, style.copy(color = color), inlineContent = inline)
}

@Composable
private fun FormulaInline(b: TexBox, said: String) = Canvas(Modifier.fillMaxSize().semantics { contentDescription = said }) { b.draw(this, 2f, b.up + 1f) }
