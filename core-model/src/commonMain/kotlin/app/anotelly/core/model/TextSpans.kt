package app.anotelly.core.model

import kotlinx.serialization.Serializable

/**
 * A part of a text box with a look or a link of its own. [from] and [to] count letters of the words as shown (a to-do list without
 * its marks). What is null is as in the rest of the box. Older apps skip this and show the words plainly.
 */
@Serializable
data class TextSpan(val from: Int, val to: Int, val bold: Boolean? = null, val italic: Boolean? = null, val underline: Boolean? = null, val color: Int? = null, val link: String? = null) {
    internal val plain get() = bold == null && italic == null && underline == null && color == null && link == null
    internal fun sameLook(o: TextSpan) = copy(from = 0, to = 0) == o.copy(from = 0, to = 0)
}

/** The parts of text boxes that differ from the rest (docs/features/links-and-outline.md). Lists are sorted and do not overlap. */
object TextSpans {
    /** Linked words without a colour of their own: readable on white and on black. */
    const val LINK_COLOR = 0xFF2F6FDB.toInt()

    /** Letters [from] until [to] that look the same. */
    class Run(val text: String, val from: Int, val to: Int, val bold: Boolean, val italic: Boolean, val underline: Boolean, val color: Int, val link: String?)

    /** The words of [e] as they are shown. */
    fun words(e: PageElement): String = if (e.list == Checklist.LIST) Checklist.words(e.text.orEmpty()) else e.text.orEmpty()

    /** The letters [from] until [to] of [e], cut where the look changes. A damaged list can not break anything. */
    fun runs(e: PageElement, from: Int, to: Int, words: String = words(e)): List<Run> {
        val out = ArrayList<Run>(); var at = from.coerceIn(0, words.length); val end = to.coerceIn(at, words.length)
        fun add(until: Int, s: TextSpan?) {
            if (until <= at) return
            out += Run(words.substring(at, until), at, until, s?.bold ?: (e.bold == true), s?.italic ?: (e.italic == true), s?.underline ?: (e.underline == true || s?.link != null), s?.color ?: if (s?.link != null) LINK_COLOR else e.color, s?.link)
            at = until
        }
        for (s in e.spans.orEmpty()) { if (s.to <= at || s.to <= s.from) continue; if (s.from >= end) break; add(s.from.coerceAtMost(end), null); add(s.to.coerceAtMost(end), s) }
        add(end, null)
        return out
    }

    /** Sorted, inside the [length] letters, without empty or plain parts; equal neighbours are one. */
    fun clean(list: List<TextSpan>, length: Int): List<TextSpan>? {
        val out = ArrayList<TextSpan>()
        for (s in list.sortedBy { it.from }) {
            val a = maxOf(s.from, out.lastOrNull()?.to ?: 0); val b = minOf(s.to, length)
            if (b <= a || s.plain) continue
            val last = out.lastOrNull()
            if (last != null && last.to == a && last.sameLook(s)) out[out.size - 1] = last.copy(to = b) else out += s.copy(from = a, to = b)
        }
        return out.takeIf { it.isNotEmpty() }
    }

    /** [change] on the letters [from] until [to] of a text of [length] letters. */
    fun set(list: List<TextSpan>?, length: Int, from: Int, to: Int, change: (TextSpan) -> TextSpan): List<TextSpan>? {
        val a = from.coerceIn(0, length); val b = to.coerceIn(a, length); if (a == b) return list
        val out = ArrayList<TextSpan>(); var at = a
        for (s in list.orEmpty()) {
            if (s.to <= a || s.from >= b) { out += s; continue }
            if (s.from < a) out += s.copy(to = a)
            val x = maxOf(s.from, a); val y = minOf(s.to, b)
            if (x > at) out += change(TextSpan(at, x))
            out += change(s.copy(from = x, to = y)); at = y
            if (s.to > b) out += s.copy(from = b)
        }
        if (at < b) out += change(TextSpan(at, b))
        return clean(out, length)
    }

    /** The parts after the words changed from [old] to [new]: they stay on their letters. Typing at the end of a part goes on in its look, but not in a link. */
    fun edited(list: List<TextSpan>?, old: String, new: String): List<TextSpan>? {
        if (list == null || old == new) return list
        var a = 0; val most = minOf(old.length, new.length); while (a < most && old[a] == new[a]) a++
        var tail = 0; while (tail < most - a && old[old.length - 1 - tail] == new[new.length - 1 - tail]) tail++
        val b = old.length - tail; val d = new.length - old.length
        return clean(list.mapNotNull { s ->
            if (a < b && s.from >= a && s.to <= b && !(s.from == a && s.to == b)) return@mapNotNull null
            val from = when { s.from < a -> s.from; s.from >= b -> s.from + d; s.from == a && s.to >= b -> a; else -> b + d }
            val to = when { s.to > b -> s.to + d; s.to == b -> if (a < b || s.link == null) s.to + d else s.to; s.to <= a -> s.to; else -> a }
            s.copy(from = from, to = to)
        }, new.length)
    }

    /** [after] with what was changed for the whole box since [before] also changed on the words that had it their own way. */
    fun wholeBox(before: PageElement, after: PageElement): PageElement {
        val l = after.spans ?: return after
        return after.copy(spans = clean(l.map { it.copy(
            bold = it.bold.takeIf { before.bold == after.bold }, italic = it.italic.takeIf { before.italic == after.italic }, underline = it.underline.takeIf { before.underline == after.underline }, color = it.color.takeIf { before.color == after.color },
        ) }, words(after).length))
    }

    /** Whether every letter from [from] until [to] passes [test]. */
    fun all(e: PageElement, from: Int, to: Int, test: (Run) -> Boolean): Boolean = runs(e, from, to).let { r -> r.isNotEmpty() && r.all(test) }

    /** The linked words of [e] and where they lie in its box (before it is turned). [width] measures letters from..to of the shown words. */
    fun links(e: PageElement, rows: List<TextLines.Row>, width: (Int, Int) -> Float): List<Pair<Rect, String>> {
        if (e.type != ElementKind.Text || e.spans.orEmpty().none { it.link != null }) return emptyList()
        val words = words(e); val pad = TextLines.padding(e); val h = TextLines.lineHeight(e); val out = ArrayList<Pair<Rect, String>>()
        for ((i, row) in rows.withIndex()) for (r in runs(e, row.from, row.from + row.text.length, words)) {
            val link = r.link ?: continue
            val x = pad + TextLines.alignOffset(e, row) + if (r.from > row.from) width(row.from, r.from) else 0f
            out += Rect(x, pad + i * h, x + width(r.from, r.to), pad + (i + 1) * h) to link
        }
        return out
    }
}
