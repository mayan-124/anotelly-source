package app.anotelly.core.ui.ai

/** A piece of an answer (docs/features/ai-study.md). */
sealed interface Block {
    data class Words(val text: List<Run>) : Block
    data class Head(val level: Int, val text: List<Run>) : Block
    /** [mark]: "•" or "3."; [deep]: how far in. */
    data class Item(val mark: String, val deep: Int, val text: List<Run>) : Block
    data class Table(val rows: List<List<List<Run>>>) : Block
    data class Formula(val tex: Tex) : Block
    data class Code(val text: String) : Block
    data object Line : Block
}

/** Words of one kind inside a line, or a formula in it. */
data class Run(val text: String, val bold: Boolean = false, val italic: Boolean = false, val code: Boolean = false, val tex: Tex? = null)

/** Reads the Markdown and LaTeX an AI writes. Never fails, also not on half an answer that is still coming in. */
object Rich {
    private val head = Regex("^(#{1,6})\\s+(.*?)\\s*#*$"); private val item = Regex("^(\\s*)([-*•+]|\\d{1,3}[.)])\\s+(.*)$"); private val rule = Regex("^\\s*([-*_])(\\s*\\1){2,}\\s*$"); private val bars = Regex("^\\s*\\|?\\s*:?-+:?\\s*(\\|\\s*:?-+:?\\s*)*\\|?\\s*$")

    fun parse(t: String): List<Block> {
        val out = ArrayList<Block>(); val l = t.replace("\r", "").lines(); val para = StringBuilder(); var i = 0
        fun flush() { if (para.isNotBlank()) out += Block.Words(runs(para.toString().trim())); para.clear() }
        while (i < l.size) {
            val s = l[i]; val x = s.trim()
            val open = when { x.startsWith("$$") -> "$$" to "$$"; x.startsWith("\\[") -> "\\[" to "\\]"; else -> null }
            when {
                x.startsWith("```") -> { flush(); val b = StringBuilder(); i++; while (i < l.size && !l[i].trim().startsWith("```")) { b.append(l[i]).append('\n'); i++ }; out += Block.Code(b.toString().trimEnd()) }
                open != null -> {
                    flush(); val b = StringBuilder(x.removePrefix(open.first)); while (open.second !in b && i + 1 < l.size) { i++; b.append(' ').append(l[i]) }
                    out += Block.Formula(Tex.parse(b.toString().substringBefore(open.second))); b.toString().substringAfter(open.second, "").trim().trimStart('.', ',').takeIf { it.isNotBlank() }?.let { para.append(it) }
                }
                x.isEmpty() -> flush()
                head.matches(x) -> { flush(); val m = head.find(x)!!; out += Block.Head(m.groupValues[1].length, runs(m.groupValues[2])) }
                rule.matches(s) -> { flush(); out += Block.Line }
                '|' in x && i + 1 < l.size && '|' in l[i + 1] && bars.matches(l[i + 1]) -> { flush(); val rows = ArrayList<List<List<Run>>>(); rows += cells(x); i += 2; while (i < l.size && '|' in l[i] && l[i].isNotBlank()) { rows += cells(l[i]); i++ }; i--; val w = rows.maxOf { it.size }.coerceAtMost(12); out += Block.Table(rows.map { r -> List(w) { k -> r.getOrElse(k) { emptyList() } } }) }
                item.matches(s) -> { flush(); val m = item.find(s)!!; val b = StringBuilder(m.groupValues[3]); while (i + 1 < l.size && l[i + 1].startsWith("  ") && l[i + 1].isNotBlank() && !item.matches(l[i + 1]) && !l[i + 1].trim().startsWith("$$") && !l[i + 1].trim().startsWith("\\[") && !l[i + 1].trim().startsWith("```")) { i++; b.append(' ').append(l[i].trim()) }
                    out += Block.Item(m.groupValues[2].let { if (it[0].isDigit()) it.dropLast(1) + "." else "•" }, (m.groupValues[1].replace("\t", "    ").length / 2).coerceAtMost(4), runs(b.toString())) }
                else -> { if (para.isNotEmpty()) para.append(if (l[i - 1].endsWith("  ")) '\n' else ' '); para.append(x.removePrefix("> ")) }
            }
            i++
        }
        flush(); return out
    }

    private fun cells(s: String): List<List<Run>> { val x = s.trim().removePrefix("|").removeSuffix("|"); val out = ArrayList<String>(); val b = StringBuilder(); var maths = false; for ((k, c) in x.withIndex()) { if (c == '$' && x.getOrNull(k - 1) != '\\') maths = !maths; if (c == '|' && !maths && x.getOrNull(k - 1) != '\\') { out += b.toString(); b.clear() } else b.append(c) }; out += b.toString(); return out.map { runs(it.trim().replace("\\|", "|")) } }

    /** Bold, slanted, code and formulas inside a line. A mark without its partner stays as it is. */
    fun runs(s: String): List<Run> {
        val out = ArrayList<Run>(); val b = StringBuilder(); var bold = false; var italic = false; var i = 0
        fun flush() { if (b.isNotEmpty()) out += Run(b.toString(), bold, italic); b.clear() }
        fun formula(from: Int, end: Int, next: Int) { flush(); out += Run(s.substring(from, end), bold, italic, tex = Tex.parse(s.substring(from, end))); i = next }
        while (i < s.length) {
            val c = s[i]
            when {
                c == '\\' && s.startsWith("\\(", i) && s.indexOf("\\)", i) > 0 -> formula(i + 2, s.indexOf("\\)", i), s.indexOf("\\)", i) + 2)
                c == '\\' && i + 1 < s.length && s[i + 1] in "*_`#$[]{}|\\" -> { b.append(s[i + 1]); i += 2 }
                c == '$' && maths(s, i) > 0 -> { val two = s.startsWith("$$", i); val e = maths(s, i); formula(i + if (two) 2 else 1, e, e + if (two) 2 else 1) }
                c == '`' && s.indexOf('`', i + 1) > 0 -> { val e = s.indexOf('`', i + 1); flush(); out += Run(s.substring(i + 1, e), bold, italic, code = true); i = e + 1 }
                (s.startsWith("**", i) || s.startsWith("__", i)) && (bold || s.indexOf(s.substring(i, i + 2), i + 2) > 0) -> { flush(); bold = !bold; i += 2 }
                (c == '*' || c == '_') && !s.startsWith("**", i) && (if (italic) i > 0 && !s[i - 1].isWhitespace() else i + 1 < s.length && !s[i + 1].isWhitespace() && (i == 0 || !s[i - 1].isLetterOrDigit()) && closes(s, i, c)) -> { flush(); italic = !italic; i++ }
                c == '[' && s.indexOf("](", i) > 0 && s.indexOf(')', s.indexOf("](", i)) > 0 -> { val m = s.indexOf("](", i); val e = s.indexOf(')', m); b.append(s.substring(i + 1, m)).append(" (").append(s.substring(m + 2, e)).append(')'); i = e + 1 }
                else -> { b.append(c); i++ }
            }
        }
        flush(); return out
    }
    private fun closes(s: String, i: Int, c: Char): Boolean { var k = s.indexOf(c, i + 1); while (k > 0) { if (!s[k - 1].isWhitespace() && s.getOrNull(k + 1)?.isLetterOrDigit() != true) return true; k = s.indexOf(c, k + 1) }; return false }
    /** Where the formula that begins with the dollar at [i] ends, or -1: "5 $ and 7 $" is money. */
    private fun maths(s: String, i: Int): Int {
        if (s.startsWith("$$", i)) return s.indexOf("$$", i + 2)
        if (s.getOrNull(i + 1)?.isWhitespace() != false) return -1
        var k = i + 1; while (k < s.length) { if (s[k] == '\\') { k += 2; continue }; if (s[k] == '$') return if (s[k - 1].isWhitespace() || s.getOrNull(k + 1)?.isDigit() == true) -1 else k; k++ }
        return -1
    }

    private fun plain(r: List<Run>) = r.joinToString("") { x -> x.tex?.let { Tex.plain(it).trim() } ?: x.text }
    /** The answer in ordinary characters, for a text box on the page. */
    fun plain(t: String): String = buildString {
        val l = parse(t)
        for ((i, b) in l.withIndex()) {
            when (b) {
                is Block.Words -> append(plain(b.text)).append(if (l.getOrNull(i + 1) is Block.Item) "\n" else "\n\n"); is Block.Head -> append(plain(b.text)).append('\n'); is Block.Item -> append("  ".repeat(b.deep)).append(if (b.mark == "•") "-" else b.mark).append(' ').append(plain(b.text)).append('\n')
                is Block.Table -> { for (r in b.rows) append(r.joinToString(" | ") { plain(it) }).append('\n'); append('\n') }; is Block.Formula -> append(Tex.plain(b.tex).trim()).append("\n\n"); is Block.Code -> append(b.text).append("\n\n"); Block.Line -> append('\n')
            }
        }
    }.replace(Regex("\n{3,}"), "\n\n").trim()
}
