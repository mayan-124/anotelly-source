package app.anotelly.core.model

/**
 * The text of one PDF page with where each character sits, in page units (points, y down,
 * the page as shown: crop box and rotation applied). [boxes] holds left, top, right, bottom for
 * every char of [text]; a char with no place (an inserted space or line break) has NaN.
 */
class PdfPageText(val text: String, val boxes: FloatArray, val links: List<PdfLink> = emptyList()) {
    init { require(boxes.size == text.length * 4) { "boxes must hold four numbers per character" } }

    fun box(i: Int): Rect? {
        val l = boxes[4 * i]
        return if (l.isNaN()) null else Rect(l, boxes[4 * i + 1], boxes[4 * i + 2], boxes[4 * i + 3])
    }

    /**
     * The index of the character closest to ([x], [y]) (page units), or -1 when the page has no
     * placed characters. A point is nearer to a character on its own line than to one a line away.
     */
    fun nearestChar(x: Float, y: Float): Int {
        var best = -1
        var bestD = Float.MAX_VALUE
        for (i in text.indices) {
            val b = box(i) ?: continue
            if (text[i].isWhitespace() && b.width <= 0f) continue
            val dx = if (x < b.left) b.left - x else if (x > b.right) x - b.right else 0f
            val dy = if (y < b.top) b.top - y else if (y > b.bottom) y - b.bottom else 0f
            val d = dx * dx + 9f * dy * dy
            if (d < bestD) { bestD = d; best = i }
        }
        return best
    }

    /** The word around character [i] as a range of indices (inclusive), or just [i] when it is not part of a word. */
    fun wordAt(i: Int): IntRange {
        if (i !in text.indices || !text[i].isLetterOrDigit()) return i..i
        var a = i
        var b = i
        while (a > 0 && text[a - 1].isLetterOrDigit()) a--
        while (b < text.length - 1 && text[b + 1].isLetterOrDigit()) b++
        return a..b
    }

    /** The text of characters [from]..[to] (inclusive) with runs of white space squeezed, line breaks kept as one space. */
    fun slice(from: Int, to: Int): String {
        val lo = from.coerceAtLeast(0)
        val hi = to.coerceAtMost(text.length - 1)
        if (lo > hi) return ""
        return text.substring(lo, hi + 1).replace(Regex("\\s+"), " ").trim()
    }

    companion object {
        val Empty = PdfPageText("", FloatArray(0))
    }
}

/** One match of a search: [pdfPage] is the index into the PDF, [rects] its lines in page units. */
class PdfHit(val pdfPage: Int, val start: Int, val end: Int, val rects: List<Rect>, val snippet: String, val pageId: String? = null, val matchRank: Int = 0)

/** An entry of a PDF's outline (table of contents). [pdfPage] is null when it points nowhere. */
data class OutlineItem(val title: String, val pdfPage: Int?, val level: Int)

/** Search over [PdfPageText]. Whitespace of any kind and length matches any whitespace. */
object PdfSearch {
    const val MAX_HITS_PER_PAGE = 500

    /** All matches of [query] on one page, in reading order. An empty or blank query matches nothing. */
    fun find(page: PdfPageText, pdfPage: Int, query: String, matchCase: Boolean = false, wholeWords: Boolean = false): List<PdfHit> {
        val q = normalize(query, matchCase)
        if (q.text.isEmpty()) return emptyList()
        val n = normalize(page.text, matchCase)
        if (n.text.length < q.text.length) return emptyList()
        val out = ArrayList<PdfHit>()
        var from = 0
        while (out.size < MAX_HITS_PER_PAGE) {
            val at = n.text.indexOf(q.text, from)
            if (at < 0) break
            from = at + 1
            val end = at + q.text.length
            if (wholeWords && !(boundary(n.text, at - 1) && boundary(n.text, end))) continue
            val a = n.origin[at]
            val b = n.origin[end - 1] + 1
            out += PdfHit(pdfPage, a, b, rects(page, a, b), snippet(page.text, a, b))
            from = end
        }
        return out
    }

    private fun boundary(s: String, i: Int) = i < 0 || i >= s.length || !s[i].isLetterOrDigit()

    private class Normal(val text: String, val origin: IntArray)

    /** Lowercased (unless [matchCase]) with whitespace runs squeezed to one space; [Normal.origin] maps back. */
    private fun normalize(s: String, matchCase: Boolean): Normal {
        val sb = StringBuilder(s.length)
        val origin = IntArray(s.length)
        var lastSpace = true
        for (i in s.indices) {
            val c = s[i]
            if (c.isWhitespace() || c == '\u00A0') {
                if (!lastSpace) { origin[sb.length] = i; sb.append(' '); lastSpace = true }
            } else {
                origin[sb.length] = i
                sb.append(if (matchCase) c else c.lowercaseChar())
                lastSpace = false
            }
        }
        // A trailing space from the text is not part of any match.
        var len = sb.length
        if (len > 0 && sb[len - 1] == ' ') len--
        return Normal(sb.substring(0, len), origin.copyOf(len))
    }

    /** The boxes of characters [from] until [to], one per line of text. */
    fun rects(page: PdfPageText, from: Int, to: Int): List<Rect> {
        val out = ArrayList<Rect>()
        var cur: Rect? = null
        for (i in from until to) {
            val b = page.box(i) ?: continue
            val c = cur
            cur = if (c == null) b else {
                val h = maxOf(c.height, b.height)
                val sameLine = kotlin.math.abs((c.top + c.bottom) / 2 - (b.top + b.bottom) / 2) < h * 0.6f
                if (sameLine) Rect(minOf(c.left, b.left), minOf(c.top, b.top), maxOf(c.right, b.right), maxOf(c.bottom, b.bottom))
                else { out += c; b }
            }
        }
        cur?.let { out += it }
        return out
    }

    private fun snippet(text: String, from: Int, to: Int): String {
        val lo = maxOf(0, from - 28)
        val hi = minOf(text.length, to + 28)
        return (if (lo > 0) "…" else "") + text.substring(lo, hi).replace(Regex("\\s+"), " ").trim() + (if (hi < text.length) "…" else "")
    }
}

/** A bookmark the user placed on a page of the notebook. */
data class BookmarkInfo(val pageId: String, val elementId: String, val title: String)

/** Bookmarks of the notebook in page order. */
fun NotebookState.bookmarks(): List<BookmarkInfo> = pages.flatMap { p ->
    elements(p.id).filter { it.type == ElementKind.Bookmark }.map { BookmarkInfo(p.id, it.id, it.text.orEmpty()) }
}

/** A new bookmark element for page [pageId]; its box sits in the page's top-right corner. */
fun newBookmark(title: String, pageWidth: Float): PageElement =
    PageElement(newId(), ElementKind.Bookmark.id, pageWidth - 40f, 0f, 24f, 36f, text = title.trim())

/**
 * A copy of the notebook (pages, strokes, elements, assets, cards) that can be changed without
 * touching the original, e.g. to export it with its handwriting converted.
 */
fun NotebookState.copy(): NotebookState {
    val c = NotebookState(meta)
    for (p in pages) {
        c.restorePage(p, strokes(p.id), elements(p.id))
    }
    for (a in assets.values) c.restoreAsset(a)
    c.restoreCards(cards.toList())
    return c
}

/** One entry of the outline written into an exported PDF: [pageIndex] counts the exported pages from 0. */
data class ExportOutlineEntry(val title: String, val level: Int, val pageIndex: Int)

/**
 * The outline of an exported PDF: the source PDF's own outline (entries whose page is still in the
 * notebook keep their level), then the user's bookmarks under a "Bookmarks" heading (or on their
 * own when the PDF has no outline).
 */
fun NotebookState.exportOutline(source: List<OutlineItem>): List<ExportOutlineEntry> {
    val out = ArrayList<ExportOutlineEntry>()
    val byPdfPage = HashMap<Int, Int>()
    pages.forEachIndexed { i, p -> p.pdfPageIndex?.let { byPdfPage.putIfAbsent(it, i) } }
    // Entries whose page was deleted are dropped; their children are lifted so none is orphaned.
    for (item in source) {
        val page = item.pdfPage?.let { byPdfPage[it] } ?: continue
        out += ExportOutlineEntry(item.title.ifBlank { "Page ${page + 1}" }, item.level, page)
    }
    val marks = bookmarks().mapNotNull { b -> pageIndex(b.pageId).takeIf { it >= 0 }?.let { i -> ExportOutlineEntry(b.title.ifBlank { "Page ${i + 1}" }, if (out.isEmpty()) 0 else 1, i) } }
    if (marks.isNotEmpty()) {
        if (out.isNotEmpty()) out += ExportOutlineEntry("Bookmarks", 0, marks.first().pageIndex)
        out += marks
    }
    // A level never jumps by more than one below the entry before it.
    var prev = -1
    return out.map { e ->
        val level = e.level.coerceIn(0, prev + 1)
        prev = level
        e.copy(level = level)
    }
}
