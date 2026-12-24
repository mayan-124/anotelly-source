package app.anotelly.core.model

/**
 * Line layout of a text box, shared by the canvases and both PDF/image exporters so the text
 * wraps in the same places everywhere. The caller supplies [measure], the width of a string in
 * the box's font and size.
 */
object TextLines {
    /**
     * One laid-out line: [text] drawn [indent] from the box's left padding edge. [paragraph] is the line of the stored text
     * it belongs to and [first] its first row. In a to-do list [done] is set on every row of a finished item.
     */
    class Row(
        val text: String, val indent: Float, val marker: String?, val width: Float,
        val paragraph: Int = 0, val first: Boolean = true, val done: Boolean = false,
        /** Where [text] begins in the words as shown. */
        val from: Int = 0,
    )

    const val PAD = 6f
    private const val LINE = 1.25f

    /** Space around the text: a filled box has some, plain text none. */
    fun padding(e: PageElement) = if ((e.fill ?: 0) != 0) PAD else 0f

    fun lineHeight(e: PageElement) = (e.fontSize ?: 14f) * LINE * (e.lineGap ?: 1f).coerceIn(0.8f, 3f)

    /** The marker of paragraph [index] (from 0) in list style [list], or null. */
    fun marker(list: String?, index: Int): String? = when (list) {
        "bullet" -> "\u2022"
        "dash" -> "-"
        "number" -> "${index + 1}."
        else -> null
    }

    /** Side of a to-do box, and the space from it to the words, as fractions of the text size. */
    private const val BOX = 0.78f
    private const val BOX_GAP = 0.45f

    /** The to-do box of the row at [index], relative to the text box's top left. Drawn when the row is the item's first. */
    fun checkBox(e: PageElement, index: Int): Rect {
        val size = e.fontSize ?: 14f
        val side = size * BOX
        val top = padding(e) + index * lineHeight(e) + (size * LINE - side) / 2f
        return Rect(padding(e), top, padding(e) + side, top + side)
    }

    /** The tick inside [box]: three points, x0, y0, x1, y1, x2, y2. */
    fun tick(box: Rect): FloatArray = floatArrayOf(
        box.left + box.width * .22f, box.top + box.height * .53f, box.left + box.width * .43f, box.top + box.height * .74f,
        box.left + box.width * .80f, box.top + box.height * .28f,
    )

    /** Height of the line through a finished item's words, below the row's top. */
    fun strikeAt(e: PageElement): Float = (e.fontSize ?: 14f) * 0.68f

    /** Colour of a finished item: the text's own, fainter. */
    fun doneColor(argb: Int): Int = ((argb ushr 24) * 55 / 100 shl 24) or (argb and 0xFFFFFF)

    fun layout(e: PageElement, measure: (String) -> Float): List<Row> = layout(e, null, measure)

    /** [range] measures letters from..to of the shown words in their own looks; needed when the box has [PageElement.spans]. */
    fun layout(e: PageElement, range: ((Int, Int) -> Float)?, measure: (String) -> Float): List<Row> {
        val check = e.list == Checklist.LIST
        val text = if (check) Checklist.words(e.text.orEmpty()) else e.text.orEmpty()
        val done = if (check) Checklist.done(e.text.orEmpty()) else null
        val avail = e.w - 2 * padding(e)
        val out = ArrayList<Row>()
        val paras = text.split('\n')
        val markerW = if (check) (e.fontSize ?: 14f) * (BOX + BOX_GAP) else if (e.list == null) 0f else {
            val widest = paras.indices.maxOfOrNull { measure(marker(e.list, it).orEmpty()) } ?: 0f
            widest + measure(" ") * 1.5f
        }
        val own = range?.takeIf { !e.spans.isNullOrEmpty() }
        fun width(a: Int, b: Int) = if (a >= b) 0f else own?.invoke(a, b) ?: measure(text.substring(a, b))
        var at = 0
        for ((pi, para) in paras.withIndex()) {
            val room = (avail - markerW).coerceAtLeast(8f)
            // The line so far is letters a until b of the whole text.
            var a = at; var b = at
            var first = true
            fun flush() {
                out += Row(text.substring(a, b), markerW, if (first) marker(e.list, pi) else null, if (a == b && own == null) measure("") else width(a, b), pi, first, done?.get(pi) == true, a)
                first = false
            }
            var w = at
            for (word in para.split(' ')) {
                val end = w + word.length
                // A word wider than the line is broken where it must be.
                while (end - w > 1 && width(w, end) > room) {
                    var cut = end - 1
                    while (cut - w > 1 && width(w, cut) > room) cut--
                    if (b > a) flush()
                    a = w; b = cut
                    flush()
                    w = cut; a = w; b = w
                }
                if (a == b) { a = w; b = end } else if (width(a, end) > room) { flush(); a = w; b = end } else b = end
                w = end + 1
            }
            flush()
            at += para.length + 1
        }
        return out
    }

    /** Height of the laid-out text plus padding. */
    fun height(e: PageElement, rows: List<Row>) = rows.size * lineHeight(e) + 2 * padding(e)

    /** x offset of [row] inside the box content area (after padding) for the box's alignment. */
    fun alignOffset(e: PageElement, row: Row): Float {
        val room = e.w - 2 * padding(e) - row.indent - row.width
        return row.indent + when (e.align) {
            "center" -> room / 2
            "end" -> room
            else -> 0f
        }.coerceAtLeast(0f)
    }
}
