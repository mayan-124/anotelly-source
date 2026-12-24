package app.anotelly.core.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.anotelly.core.model.ElementKind
import app.anotelly.core.model.PageElement
import app.anotelly.core.model.PdfPageText
import app.anotelly.core.model.PdfSearch
import app.anotelly.core.model.Rect
import app.anotelly.core.model.ShapeType
import app.anotelly.core.model.newId
import app.anotelly.core.model.oplog.HistoryKind
import app.anotelly.core.model.oplog.Operation
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs

/**
 * What the PDF text tools can and cannot do. Shown in the tools' options and in the docs.
 * The PDF file itself is never changed: its own text cannot be rewritten.
 */
const val PDF_TEXT_HELP =
    "Drag across the PDF's text to select it, or tap a word. Copy it, or mark it with a highlight, underline or strikethrough. " +
        "Marks are your own notes drawn on top of the page, one per line of text; they can be moved, recoloured and undone. " +
        "The PDF's own text cannot be edited or deleted. To change wording, use Cover & retype."

const val PDF_COVER_HELP =
    "The PDF's own text cannot be rewritten. Cover & retype hides text under a patch (tap a line, or drag a box around it) and puts a text box on top, with the covered words filled in for you to change. " +
        "The original text is still in the PDF under the patch: it can still be found and copied, so this is not a way to remove private information. " +
        "Cancel the text box to keep only the patch. Undo removes the patch."

/** Saved settings of the PDF text tools. */
data class PdfMarkupConfig(
    val highlight: Int = 0xFFFFEB3B.toInt(),
    /** Highlight opacity (alpha 0..255): the PDF's text stays readable under it. */
    val highlightAlpha: Int = 0x66,
    val underline: Int = 0xFFE53935.toInt(),
    val strike: Int = 0xFFE53935.toInt(),
    /** Thickness of underline and strikethrough lines, page units. */
    val lineWidth: Float = 1.5f,
    /** Colour of the cover patch: white matches most pages. */
    val cover: Int = 0xFFFFFFFF.toInt(),
    /** How far the patch reaches beyond the text, page units. */
    val coverPad: Float = 1.5f,
    /** Open a text box after covering. */
    val retype: Boolean = true,
) {
    fun clamped() = copy(
        highlightAlpha = highlightAlpha.coerceIn(0x20, 0xFF),
        lineWidth = if (lineWidth.isFinite()) lineWidth.coerceIn(0.5f, 8f) else 1.5f,
        coverPad = if (coverPad.isFinite()) coverPad.coerceIn(0f, 12f) else 1.5f,
        cover = cover or (0xFF shl 24),
    )

    private fun hex(c: Int) = (c.toLong() and 0xFFFFFFFFL).toString(16)

    fun encode() = "hl=${hex(highlight)};ha=${highlightAlpha.toString(16)};ul=${hex(underline)};st=${hex(strike)};lw=$lineWidth;cv=${hex(cover)};pad=$coverPad;rt=$retype"

    companion object {
        fun decode(text: String?): PdfMarkupConfig {
            val m = parseKeyValues(text)
            val d = PdfMarkupConfig()
            fun color(k: String, def: Int) = m[k]?.toLongOrNull(16)?.toInt() ?: def
            return PdfMarkupConfig(
                highlight = color("hl", d.highlight),
                highlightAlpha = m["ha"]?.toIntOrNull(16) ?: d.highlightAlpha,
                underline = color("ul", d.underline),
                strike = color("st", d.strike),
                lineWidth = m["lw"]?.toFloatOrNull() ?: d.lineWidth,
                cover = color("cv", d.cover),
                coverPad = m["pad"]?.toFloatOrNull() ?: d.coverPad,
                retype = m["rt"]?.let { it == "true" } ?: d.retype,
            ).clamped()
        }
    }
}

/** Text picked on notebook page [pageId] (PDF page [pdfPage]): characters [from]..[to], their line boxes and the text. */
class PdfSelection(val pageId: String, val pdfPage: Int, val from: Int, val to: Int, val rects: List<Rect>, val text: String)

enum class PdfMark(val label: String, val undoLabel: String) {
    Highlight("Highlight", "Highlight text"),
    Underline("Underline", "Underline text"),
    Strikethrough("Strikethrough", "Strike through text"),
}

/**
 * The text of the PDF's pages, read when first needed and kept for the last few pages. Each load
 * opens a reader, reads one page and closes it again, so nothing stays open while the user writes.
 */
class PdfPageTexts internal constructor(private val editor: EditorState) {
    private val cache = LinkedHashMap<Int, PdfPageText>()

    fun cached(pdfPage: Int): PdfPageText? = synchronized(cache) { cache[pdfPage] }

    /** Forgets the pages read so far (the PDF changed). */
    fun invalidate() = synchronized(cache) { cache.clear() }

    /** The page's text, or null when there is no PDF or it cannot be read. */
    suspend fun load(pdfPage: Int): PdfPageText? {
        cached(pdfPage)?.let { return it }
        val source = editor.pdfText ?: return null
        val t = withContext(Dispatchers.Default) {
            var reader: PdfTextReader? = null
            try {
                reader = source.open()
                if (pdfPage in 0 until reader.pageCount) reader.pageText(pdfPage) else null
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Throwable) {
                null
            } finally {
                runCatching { reader?.close() }
            }
        } ?: return null
        synchronized(cache) {
            cache[pdfPage] = t
            while (cache.size > MAX_PAGES) cache.remove(cache.keys.first())
        }
        return t
    }

    private companion object { const val MAX_PAGES = 8 }
}

private const val NO_TEXT_HINT = "This page has no text to select. It may be a scan or a picture. Cover & retype still works."

/**
 * Selects the PDF text between ([x0], [y0]) and ([x1], [y1]) on [pageId], page units. A [tap] picks the
 * word under the point instead; a tap away from any text clears the selection. Runs at once when the
 * page's text is already read, otherwise after reading it.
 */
fun EditorState.selectPdfText(pageId: String, x0: Float, y0: Float, x1: Float, y1: Float, tap: Boolean) {
    val pdf = state.page(pageId)?.pdfPageIndex
    if (pdf == null) { hint = "This page is not from the PDF."; pdfSelection = null; return }
    val ready = pdfTexts.cached(pdf)
    if (ready != null) { applyPdfSelection(pageId, pdf, ready, x0, y0, x1, y1, tap); return }
    if (pdfText == null) { hint = "This notebook has no PDF text."; return }
    scope.launch {
        val t = pdfTexts.load(pdf)
        if (t == null) hint = "The PDF's text could not be read." else applyPdfSelection(pageId, pdf, t, x0, y0, x1, y1, tap)
    }
}

private fun EditorState.applyPdfSelection(pageId: String, pdf: Int, t: PdfPageText, x0: Float, y0: Float, x1: Float, y1: Float, tap: Boolean) {
    // A tap on a link of the PDF follows it.
    if (tap) t.links.lastOrNull { it.rect.contains(x0, y0) }?.let { l -> onPdfLink?.let { follow -> pdfSelection = null; follow(l); return } }
    if (t.text.isBlank()) { hint = NO_TEXT_HINT; pdfSelection = null; requestRedraw(); return }
    val a = t.nearestChar(x0, y0)
    val b = if (tap) a else t.nearestChar(x1, y1)
    if (a < 0 || b < 0) { pdfSelection = null; requestRedraw(); return }
    val from: Int
    val to: Int
    if (tap) {
        // A tap must land on or right next to the word it picks.
        val box = t.box(a)
        val near = box != null && x0 >= box.left - TAP_SLOP && x0 <= box.right + TAP_SLOP && y0 >= box.top - TAP_SLOP && y0 <= box.bottom + TAP_SLOP
        if (!near) { pdfSelection = null; requestRedraw(); return }
        val w = t.wordAt(a)
        from = w.first; to = w.last
    } else {
        from = minOf(a, b); to = maxOf(a, b)
    }
    val text = t.slice(from, to)
    val rects = PdfSearch.rects(t, from, to + 1)
    pdfSelection = if (rects.isEmpty() || text.isEmpty()) null else PdfSelection(pageId, pdf, from, to, rects, text)
    requestRedraw()
}

private const val TAP_SLOP = 4f

fun EditorState.clearPdfSelection() {
    if (pdfSelection == null) return
    pdfSelection = null
    requestRedraw()
}

/** Puts the selected text on the clipboard. Returns whether there was something to copy. */
fun EditorState.copyPdfSelection(): Boolean {
    val s = pdfSelection ?: return false
    val clip = textClipboard
    if (clip == null) { hint = "Copying is not available here."; return false }
    clip(s.text)
    hint = "Copied ${s.text.length} characters."
    return true
}

/**
 * Marks the selected text with [kind]: one shape per line of text, all in one undo step. The PDF
 * itself is not changed. The selection is cleared so the mark shows.
 */
fun EditorState.markPdfSelection(kind: PdfMark): Boolean {
    val s = pdfSelection ?: return false
    val page = state.page(s.pageId) ?: return false
    val cfg = tools.markup
    val ops = ArrayList<Operation>()
    for (r in s.rects) {
        val left = r.left.coerceIn(0f, page.width)
        val right = r.right.coerceIn(0f, page.width)
        val top = r.top.coerceIn(0f, page.height)
        val bottom = r.bottom.coerceIn(0f, page.height)
        if (right - left < 0.5f || bottom - top < 0.5f) continue
        val e = when (kind) {
            // No outline (a fully transparent stroke), only the see-through fill.
            PdfMark.Highlight -> PageElement(
                "pdf-cover-" + newId(), ElementKind.Shape.id, left, top, right - left, bottom - top,
                color = 0, shape = ShapeType.Rectangle.id, fill = withAlpha(cfg.highlight, cfg.highlightAlpha), strokeW = 0.25f,
            )
            PdfMark.Underline -> lineMark(left, right, bottom - (bottom - top) * 0.12f, cfg.underline, cfg.lineWidth)
            PdfMark.Strikethrough -> lineMark(left, right, top + (bottom - top) * 0.55f, cfg.strike, cfg.lineWidth)
        }
        ops += Operation.PutElement(s.pageId, e)
    }
    if (ops.isEmpty()) return false
    perform(ops, HistoryKind.Object, kind.undoLabel)
    pdfSelection = null
    requestRedraw()
    return true
}

private fun lineMark(left: Float, right: Float, y: Float, color: Int, width: Float) =
    PageElement(newId(), ElementKind.Shape.id, left, y, right - left, 0f, color = color, shape = ShapeType.Line.id, strokeW = width)

/**
 * Cover & retype on [pageId]. A [tap] covers the run of text under the point ([x], [y]); a drag
 * covers [rect]. The patch is one undo step; when the tool's Retype option is on, a text box with
 * the covered words opens on top of it (saving it is a second step, cancelling keeps only the patch).
 */
fun EditorState.coverPdfText(pageId: String, rect: Rect, tap: Boolean, x: Float, y: Float) {
    val pdf = state.page(pageId)?.pdfPageIndex
    if (pdf == null) { hint = "This page is not from the PDF."; return }
    val ready = pdfTexts.cached(pdf)
    if (ready != null || pdfText == null) { applyCover(pageId, ready ?: PdfPageText.Empty, rect, tap, x, y); return }
    scope.launch {
        val t = pdfTexts.load(pdf)
        if (t == null) hint = "The PDF's text could not be read." else applyCover(pageId, t, rect, tap, x, y)
    }
}

private fun EditorState.applyCover(pageId: String, t: PdfPageText, rect: Rect, tap: Boolean, x: Float, y: Float) {
    val page = state.page(pageId) ?: return
    val cfg = tools.markup
    val area: Rect
    var covered = ""
    var fontSize = tools.textSize
    if (tap) {
        val i = t.nearestChar(x, y)
        val b = i.takeIf { it >= 0 }?.let { t.box(it) }
        if (b == null || x < b.left - TAP_SLOP || x > b.right + TAP_SLOP || y < b.top - TAP_SLOP || y > b.bottom + TAP_SLOP) {
            hint = "No text here. Tap a line of text, or drag a box around what to cover."
            return
        }
        // The run of characters on the line of the tapped one, stopping at a line break or at a gap wider than a line is tall.
        var lo = i
        var hi = i
        val h = b.height
        val midY = (b.top + b.bottom) / 2
        fun extend(step: Int, start: Int): Int {
            var at = start
            var edge: Rect = b
            var k = start + step
            while (k in t.text.indices) {
                val c = t.box(k)
                if (c == null) {
                    // A space without a place continues the run; a line break ends it.
                    if (t.text[k] == '\n' || t.text[k] == '\r') break
                    k += step; continue
                }
                val sameLine = abs((c.top + c.bottom) / 2 - midY) < h * 0.6f
                val gap = if (step > 0) c.left - edge.right else edge.left - c.right
                if (!sameLine || gap > h * 1.5f) break
                edge = c; at = k; k += step
            }
            return at
        }
        lo = extend(-1, lo)
        hi = extend(1, hi)
        val boxes = (lo..hi).mapNotNull { t.box(it) }
        area = Rect(boxes.minOf { it.left }, boxes.minOf { it.top }, boxes.maxOf { it.right }, boxes.maxOf { it.bottom })
        covered = t.slice(lo, hi)
        fontSize = h * 0.85f
    } else {
        area = rect
        val inside = t.text.indices.filter { k -> t.box(k)?.let { cb -> (cb.left + cb.right) / 2 in rect.left..rect.right && (cb.top + cb.bottom) / 2 in rect.top..rect.bottom } == true }
        if (inside.isNotEmpty()) {
            covered = t.slice(inside.first(), inside.last())
            fontSize = inside.mapNotNull { t.box(it)?.height }.average().toFloat() * 0.85f
        }
    }
    val pad = cfg.coverPad
    val left = (area.left - pad).coerceIn(0f, page.width)
    val top = (area.top - pad).coerceIn(0f, page.height)
    val right = (area.right + pad).coerceIn(0f, page.width)
    val bottom = (area.bottom + pad).coerceIn(0f, page.height)
    if (area.width < MIN_COVER || area.height < MIN_COVER) { hint = "That area is too small to cover."; return }
    val patch = PageElement(
        "pdf-cover-" + newId(), ElementKind.Shape.id, left, top, right - left, bottom - top,
        color = 0, shape = ShapeType.Rectangle.id, fill = cfg.cover, strokeW = 0.25f,
    )
    perform(listOf(Operation.PutElement(pageId, patch)), HistoryKind.Object, "Cover text")
    if (cfg.retype) {
        val box = newTextBox(left, top, right - left, bottom - top)
        textDraft = TextDraft(pageId, box.copy(id = patch.id + "-text", text = covered, fontSize = fontSize.coerceIn(6f, 72f)), isNew = true)
    }
}

private const val MIN_COVER = 3f

/** The "Remove last cover and retyped text" button of every layout: the page in view, or a hint saying why not. */
internal fun EditorState.removeLastCoverHere() {
    val page = pages.getOrNull(viewport.currentPage)
    if (page == null || !removeLastPdfCover(page.id)) hint = "No linked cover here. Remove older patches with the selection tool."
}

internal fun EditorState.removeLastPdfCover(pageId: String): Boolean {
    if (textDraft != null || pages.none { it.id == pageId && it.pdfPageIndex != null }) return false
    val elements = elements(pageId)
    val patch = elements.lastOrNull {
        it.type == ElementKind.Shape && it.shape == ShapeType.Rectangle.id && it.id.startsWith("pdf-cover-")
    } ?: return false
    val pair = elements.filter { it == patch || (it.id == patch.id + "-text" && it.type == ElementKind.Text) }
    perform(pair.map { Operation.RemoveElement(pageId, it.id) }, HistoryKind.Object, "Remove PDF cover")
    return true
}
