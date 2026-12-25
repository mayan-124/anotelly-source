package app.anotelly.core.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.rotateRad
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.text.drawText
import app.anotelly.core.model.Checklist
import app.anotelly.core.model.ElementKind
import app.anotelly.core.model.PageElement
import app.anotelly.core.model.ShapeGeometry
import app.anotelly.core.model.TapeMarks
import app.anotelly.core.model.TapePattern
import app.anotelly.core.model.TextLines
import app.anotelly.core.model.TextSpans
import app.anotelly.core.model.Rect
import app.anotelly.core.model.newId
import app.anotelly.core.model.oplog.Operation
import kotlinx.coroutines.launch

/** Tape colours offered by the Tape tool (opaque, so the tape hides what is under it). */
val TAPE_COLORS = listOf(
    0xFFF6C344.toInt(), 0xFF7FC8A9.toInt(), 0xFF8AB6F9.toInt(), 0xFFF29CA3.toInt(), 0xFFB79CED.toInt(), 0xFF9E9E9E.toInt(),
)

/** Smallest tape or hidden area, in page units, so a slip of the pen does not leave a sliver. */
const val MIN_AREA_SIDE = 6f

/**
 * Side of a sticker placed with a tap, in screen dp: it looks the same size at every zoom (about
 * 1 cm on A4 at the fit-width zoom of a laptop screen). Resize it afterwards with the lasso.
 */
const val STICKER_TAP_DP = 40f

/**
 * A dragged sticker or image box is never thinner than this on screen, in dp, so a drag along a
 * line still gives something visible. Taps are decided by [ToolGestures] (movement under 6 dp).
 */
const val MIN_BOX_SIDE_DP = 6f

/** Which elements a draw call paints: under the ink (text, images, stickers) or over it (tape, hidden areas). */
enum class ElementLayer { Below, Above }

/** What drawing elements needs from the composition (text layout, decoded images). */
class ElementPainter internal constructor(
    val text: androidx.compose.ui.text.TextMeasurer?,
    val images: ImageCache?,
) {
    private val layouts = HashMap<PageElement, RichLayout>()

    /** The lines of text box [e] laid out (cached while its text and style stay the same). */
    fun richLayout(e: PageElement): RichLayout? {
        val m = text ?: return null
        // Position, turn and mirroring do not change the layout: one entry serves them all.
        val key = e.copy(id = "", x = 0f, y = 0f, h = 0f, rotation = 0f, flipX = null, flipY = null)
        layouts[key]?.let { return it }
        if (layouts.size > 400) layouts.clear()
        return richTextLayout(m, e).also { layouts[key] = it }
    }

    private val marks = HashMap<PageElement, List<app.anotelly.core.model.Mark>>()
    private val words = HashMap<Triple<String, Float, Boolean>, androidx.compose.ui.text.TextLayoutResult>()

    internal fun word(t: String, size: Float, bold: Boolean): androidx.compose.ui.text.TextLayoutResult? {
        val m = text ?: return null
        words[Triple(t, size, bold)]?.let { return it }
        if (words.size > 1500) words.clear()
        val style = androidx.compose.ui.text.TextStyle(
            fontSize = androidx.compose.ui.unit.TextUnit(size, androidx.compose.ui.unit.TextUnitType.Sp), fontFamily = androidx.compose.ui.text.font.FontFamily.SansSerif,
            fontWeight = if (bold) androidx.compose.ui.text.font.FontWeight.Bold else null,
        )
        return m.measure(t, style, density = UNIT_DENSITY, softWrap = false, maxLines = 1).also { words[Triple(t, size, bold)] = it }
    }

    /** How wide words are in tables and graphs, with the screen's own font. */
    val measure = app.anotelly.core.model.Measure { t, size, bold -> word(t, size, bold)?.size?.width?.toFloat() ?: (t.length * size * 0.5f) }

    /** A table or graph as simple marks, kept while the element stays the same. */
    internal fun marksOf(e: PageElement): List<app.anotelly.core.model.Mark> {
        marks[e]?.let { return it }
        if (marks.size > 60) marks.clear()
        return app.anotelly.core.model.DrawnElement.marks(e, measure).also { marks[e] = it }
    }

    /** The linked words of text box [e] and where they are in its box. */
    fun wordLinks(e: PageElement): List<Pair<app.anotelly.core.model.Rect, String>> {
        if (e.spans.orEmpty().none { it.link != null }) return emptyList()
        val lay = richLayout(e) ?: return emptyList()
        return TextSpans.links(e, lay.rows) { a, b ->
            val i = lay.rows.indexOfLast { it.from <= a }; val g = lay.glyphs.getOrNull(i); if (g == null) 0f else kotlin.math.abs(g.getHorizontalPosition(b - lay.rows[i].from, true) - g.getHorizontalPosition(a - lay.rows[i].from, true))
        }
    }

    /** Height of text box [e] laid out at its width, in page units (0 without a measurer). */
    fun textHeight(e: PageElement): Float = richLayout(e)?.let { TextLines.height(e, it.rows) } ?: 0f
}

@Composable
fun rememberElementPainter(editor: EditorState): ElementPainter {
    val measurer = androidx.compose.ui.text.rememberTextMeasurer()
    val images = remember(editor) { ImageCache(editor) }
    val painter = remember(measurer, images) { ElementPainter(measurer, images) }
    androidx.compose.runtime.SideEffect { editor.textHeightOf = painter::textHeight; editor.textRowsOf = { e -> painter.richLayout(e)?.rows.orEmpty() }; editor.wordLinksOf = painter::wordLinks }
    return painter
}

/** A painter for a notebook that is only shown: it does not become that notebook's own measure. */
@Composable
internal fun rememberElementPainterFor(editor: EditorState): ElementPainter {
    val measurer = androidx.compose.ui.text.rememberTextMeasurer()
    val images = remember(editor) { ImageCache(editor) }
    return remember(measurer, images) { ElementPainter(measurer, images) }
}

/** A text box's lines with their measured glyphs, in page units (density 1). */
class RichLayout(
    val rows: List<TextLines.Row>,
    val glyphs: List<androidx.compose.ui.text.TextLayoutResult?>,
    val markers: List<androidx.compose.ui.text.TextLayoutResult?>,
)

internal fun fontFamilyOf(id: String?): androidx.compose.ui.text.font.FontFamily = when (id) {
    "serif" -> androidx.compose.ui.text.font.FontFamily.Serif
    "mono" -> androidx.compose.ui.text.font.FontFamily.Monospace
    "hand" -> androidx.compose.ui.text.font.FontFamily.Cursive
    else -> androidx.compose.ui.text.font.FontFamily.SansSerif
}

internal fun textStyleOf(e: PageElement) = androidx.compose.ui.text.TextStyle(
    color = Color(e.color),
    fontSize = androidx.compose.ui.unit.TextUnit(e.fontSize ?: 14f, androidx.compose.ui.unit.TextUnitType.Sp),
    fontWeight = if (e.bold == true) androidx.compose.ui.text.font.FontWeight.Bold else null,
    fontStyle = if (e.italic == true) androidx.compose.ui.text.font.FontStyle.Italic else null,
    fontFamily = fontFamilyOf(e.family),
)

private val UNIT_DENSITY = androidx.compose.ui.unit.Density(1f, 1f)

/** The letters [from] until [to] of [e] in their own weights, slants and colours. Lines under words are drawn apart, as for a whole box. */
private fun spanned(e: PageElement, from: Int, to: Int, words: String, done: Boolean) = androidx.compose.ui.text.buildAnnotatedString {
    for (r in TextSpans.runs(e, from, to, words)) {
        pushStyle(androidx.compose.ui.text.SpanStyle(
            color = if (r.color == e.color) Color.Unspecified else Color(if (done) TextLines.doneColor(r.color) else r.color),
            fontWeight = if (r.bold) androidx.compose.ui.text.font.FontWeight.Bold else androidx.compose.ui.text.font.FontWeight.Normal,
            fontStyle = if (r.italic) androidx.compose.ui.text.font.FontStyle.Italic else androidx.compose.ui.text.font.FontStyle.Normal,
        ))
        append(r.text); pop()
    }
}

/** Lays out [e]'s text with the shared line breaking ([TextLines]) and measures each line. */
fun richTextLayout(m: androidx.compose.ui.text.TextMeasurer, e: PageElement): RichLayout {
    val style = textStyleOf(e)
    fun glyphs(t: String) = m.measure(t, style, density = UNIT_DENSITY, softWrap = false, maxLines = 1)
    if (!e.spans.isNullOrEmpty()) {
        val words = TextSpans.words(e)
        fun own(a: Int, b: Int, done: Boolean = false) = m.measure(spanned(e, a, b, words, done), style, density = UNIT_DENSITY, softWrap = false, maxLines = 1)
        val rows = TextLines.layout(e, { a, b -> own(a, b).size.width.toFloat() }) { glyphs(it).size.width.toFloat() }
        return RichLayout(rows, rows.map { if (it.text.isEmpty()) null else own(it.from, it.from + it.text.length, it.done) }, rows.map { it.marker?.let { mk -> glyphs(mk) } })
    }
    val rows = TextLines.layout(e) { glyphs(it).size.width.toFloat() }
    return RichLayout(
        rows,
        rows.map { if (it.text.isEmpty()) null else glyphs(it.text) },
        rows.map { it.marker?.let { mk -> glyphs(mk) } },
    )
}

/**
 * Draws page [pageId]'s elements of [layer] with the page's top-left at ([left], [top]) screen
 * px and [scale] px per page unit. Both platforms call this from their page drawing, below and
 * above the strokes. Flashcard crops opt out of Recall covers and live PDF editing marks.
 */
fun DrawScope.drawPageElements(
    editor: EditorState,
    painter: ElementPainter?,
    pageId: String,
    left: Float,
    top: Float,
    scale: Float,
    layer: ElementLayer,
    includeEditorOverlays: Boolean = true,
) {
    val elements = editor.elements(pageId)
    val page = editor.state.page(pageId) ?: return
    val drawPdfOverlays = includeEditorOverlays && layer == ElementLayer.Below
    val matches = if (drawPdfOverlays) editor.pdfSearch.onPage(page.pdfPageIndex, pageId) else emptyList()
    val picked = if (drawPdfOverlays) editor.pdfSelection?.takeIf { it.pageId == pageId && editor.tools.tool == Tool.PdfText } else null
    // With Select text in hand the PDF's own links are marked: a tap follows them.
    val links = if (drawPdfOverlays && editor.tools.tool == Tool.PdfText) page.pdfPageIndex?.let { editor.pdfTexts.cached(it)?.links }.orEmpty() else emptyList()
    if (elements.isEmpty() && matches.isEmpty() && picked == null && links.isEmpty()) return
    clipRect(left, top, left + page.width * scale, top + page.height * scale) {
        withTransform({ translate(left, top); scale(scale, scale, Offset.Zero) }) {
            // Search matches of the PDF's text, under the text boxes and the ink.
            for ((hit, current) in matches) for (r in hit.rects) {
                drawRect(if (current) Color(0x99FF9800) else Color(0x66FFEB3B), Offset(r.left, r.top), Size(r.width, r.height))
            }
            for (l in links) { drawRect(Color(0x142196F3), Offset(l.rect.left, l.rect.top), Size(l.rect.width, l.rect.height)); drawRect(Color(0xCC2196F3), Offset(l.rect.left, l.rect.bottom), Size(l.rect.width, 0.8f)) }
            // The text picked with Select text.
            if (picked != null) for (r in picked.rects) drawRect(Color(0x662196F3), Offset(r.left, r.top), Size(r.width, r.height))
            for (e in elements) {
                val recallCover = e.type == ElementKind.Tape || e.type == ElementKind.Mask
                if (recallCover && !includeEditorOverlays) continue
                val above = recallCover || e.over == true
                if (above != (layer == ElementLayer.Above)) continue
                if (editor.isHiddenElement(e.id)) continue
                if (e.type == ElementKind.InkText && !editor.state.isInkTextDrawn(pageId, e)) continue
                drawElement(editor, painter, e, scale)
            }
        }
    }
}

/** True while [id] is being dragged (the tool layer draws its preview). */
fun EditorState.isHiddenElement(id: String): Boolean =
    (selectionPreview != null && selection?.elementIds?.contains(id) == true) || draft?.replaces == id || textEditing == id

/** One element in page units (the caller has applied the page transform). [scale] is px per unit. */
fun DrawScope.drawElement(editor: EditorState?, painter: ElementPainter?, e: PageElement, scale: Float) {
    withTransform({ rotateRad(e.rotation, Offset(e.centerX, e.centerY)) }) {
        when (e.type) {
            ElementKind.Tape -> {
                drawTape(e, lifted = editor != null && e.id in editor.revealed, scale)
                // The selected tape (its bar is showing): a clear outline.
                if (editor != null && editor.selectedTape?.id == e.id && editor.tools.tool == Tool.Tape) {
                    drawRect(Color(0xFF1E88E5), Offset(e.x, e.y), Size(e.w, e.h), style = Stroke(2.5f / scale))
                }
            }
            ElementKind.Mask -> drawMask(e, covered = editor != null && editor.recallMode && e.id !in editor.revealed, scale)
            ElementKind.Text -> drawContentElement(painter, e, scale)
            ElementKind.Image, ElementKind.Sticker -> withTransform({ if (e.flipX == true || e.flipY == true) scale(if (e.flipX == true) -1f else 1f, if (e.flipY == true) -1f else 1f, Offset(e.centerX, e.centerY)) }) {
                drawContentElement(painter, e, scale)
            }
            ElementKind.Shape -> drawShape(e)
            ElementKind.Table, ElementKind.Graph -> drawMarks(painter, e)
            ElementKind.InkText -> if (editor != null) drawInkText(e, editor.state.asset(e.outlineAsset.orEmpty()))
            ElementKind.Bookmark -> drawRibbon(e)
            ElementKind.InkHeading, ElementKind.Unknown -> Unit
        }
    }
}

/** A table or graph, from the marks all drawers share ([app.anotelly.core.model.DrawnElement]). */
internal fun DrawScope.drawMarks(painter: ElementPainter?, e: PageElement) {
    if (painter == null) return
    for (m in painter.marksOf(e)) when (m) {
        is app.anotelly.core.model.Mark.Fill -> drawRect(Color(m.color), Offset(m.x, m.y), Size(m.w, m.h))
        is app.anotelly.core.model.Mark.Dot -> { drawCircle(Color(m.color), m.r, Offset(m.x, m.y)); drawCircle(Color(m.ring), m.r, Offset(m.x, m.y), style = Stroke(m.r * 0.45f)) }
        is app.anotelly.core.model.Mark.Words -> painter.word(m.text, m.size, m.bold)?.let { drawText(it, color = Color(m.color), topLeft = Offset(m.x, m.y)) }
        is app.anotelly.core.model.Mark.Line -> {
            val p = androidx.compose.ui.graphics.Path().apply { moveTo(m.points[0], m.points[1]); for (i in 2 until m.points.size step 2) lineTo(m.points[i], m.points[i + 1]) }
            drawPath(p, Color(m.color), style = Stroke(m.width, join = androidx.compose.ui.graphics.StrokeJoin.Round))
        }
    }
}

/** A bookmark's ribbon in the page's corner (not part of exports). */
private fun DrawScope.drawRibbon(e: PageElement) {
    val p = androidx.compose.ui.graphics.Path().apply {
        moveTo(e.x, e.y); lineTo(e.x + e.w, e.y); lineTo(e.x + e.w, e.y + e.h)
        lineTo(e.x + e.w / 2, e.y + e.h * 0.72f); lineTo(e.x, e.y + e.h); close()
    }
    drawPath(p, Color(0xFFE53935))
}

/** A shape: fill, then the outline (and arrow heads) in the element's colour, width and line style. */
internal fun DrawScope.drawShape(e: PageElement) {
    val color = Color(e.color)
    val width = ShapeGeometry.strokeWidth(e)
    val dash = ShapeGeometry.dashPattern(e)
    for ((i, poly) in ShapeGeometry.outline(e).withIndex()) {
        val p = poly.points
        if (p.size < 4) continue
        val path = androidx.compose.ui.graphics.Path()
        path.moveTo(p[0], p[1])
        var k = 2
        while (k < p.size) { path.lineTo(p[k], p[k + 1]); k += 2 }
        if (poly.closed) path.close()
        if (i == 0 && ShapeGeometry.filled(e)) drawPath(path, Color(e.fill!!))
        drawPath(
            path, color,
            style = Stroke(width, cap = androidx.compose.ui.graphics.StrokeCap.Round, join = androidx.compose.ui.graphics.StrokeJoin.Round,
                pathEffect = if (i == 0 && dash != null) PathEffect.dashPathEffect(dash) else null),
        )
    }
}

private fun DrawScope.drawTape(e: PageElement, lifted: Boolean, scale: Float) {
    val color = Color(e.color)
    val corner = CornerRadius(1.5f, 1.5f)
    if (lifted) {
        // A faint outline where the tape sits, so it can be put back.
        drawRoundRect(color.copy(alpha = 0.12f), Offset(e.x, e.y), Size(e.w, e.h), corner)
        drawRoundRect(color.copy(alpha = 0.6f), Offset(e.x, e.y), Size(e.w, e.h), corner, style = Stroke(1f / scale * 1.5f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(4f / scale, 3f / scale))))
        return
    }
    drawRoundRect(color, Offset(e.x, e.y), Size(e.w, e.h), corner)
    val pattern = TapePattern.of(e)
    if (pattern == TapePattern.Plain) return
    if (pattern != TapePattern.Paper) {
        // Lighter marks on dark tape, darker on light, so every pattern shows on every colour.
        val mark = if (app.anotelly.core.ui.design.prefersDarkOn(e.color)) Color.Black.copy(alpha = 0.13f) else Color.White.copy(alpha = 0.3f)
        val path = androidx.compose.ui.graphics.Path()
        for (m in TapeMarks.of(pattern, e.w, e.h)) {
            path.moveTo(e.x + m[0], e.y + m[1])
            var i = 2
            while (i < m.size) { path.lineTo(e.x + m[i], e.y + m[i + 1]); i += 2 }
            path.close()
        }
        clipRect(e.x, e.y, e.x + e.w, e.y + e.h) { drawPath(path, mark) }
        return
    }
    // Faint diagonal stripes give it a paper-tape look.
    clipRect(e.x, e.y, e.x + e.w, e.y + e.h) {
        val step = 7f
        var d = -e.h
        while (d < e.w) {
            drawLine(Color.White.copy(alpha = 0.18f), Offset(e.x + d, e.y + e.h), Offset(e.x + d + e.h, e.y), 2.2f)
            d += step
        }
    }
}

private fun DrawScope.drawMask(e: PageElement, covered: Boolean, scale: Float) {
    val ink = Color(0xFF5C6BC0)
    if (covered) {
        drawRect(Color(0xFFE8EAF6), Offset(e.x, e.y), Size(e.w, e.h))
        clipRect(e.x, e.y, e.x + e.w, e.y + e.h) {
            var d = -e.h
            while (d < e.w) {
                drawLine(ink.copy(alpha = 0.35f), Offset(e.x + d, e.y + e.h), Offset(e.x + d + e.h, e.y), 1f)
                d += 5f
            }
        }
        drawRect(ink, Offset(e.x, e.y), Size(e.w, e.h), style = Stroke(1.2f))
    } else {
        drawRect(ink.copy(alpha = 0.06f), Offset(e.x, e.y), Size(e.w, e.h))
        drawRect(ink.copy(alpha = 0.55f), Offset(e.x, e.y), Size(e.w, e.h), style = Stroke(1.5f / scale, pathEffect = PathEffect.dashPathEffect(floatArrayOf(5f / scale, 4f / scale))))
    }
}

/** A to-do box at [box], ticked when [done]; also drawn by the box being typed in. */
internal fun DrawScope.drawCheckBox(box: Rect, done: Boolean, argb: Int) {
    val line = box.width / 9f
    val color = Color(argb)
    val round = CornerRadius(box.width / 5f, box.width / 5f)
    if (!done) {
        drawRoundRect(color, Offset(box.left + line / 2, box.top + line / 2), Size(box.width - line, box.height - line), round, style = Stroke(line))
        return
    }
    drawRoundRect(color.copy(alpha = color.alpha * 0.55f), Offset(box.left, box.top), Size(box.width, box.height), round)
    val t = TextLines.tick(box)
    val mark = if (app.anotelly.core.ui.design.prefersDarkOn(argb)) Color.Black else Color.White
    drawLine(mark, Offset(t[0], t[1]), Offset(t[2], t[3]), line * 1.4f, androidx.compose.ui.graphics.StrokeCap.Round)
    drawLine(mark, Offset(t[2], t[3]), Offset(t[4], t[5]), line * 1.4f, androidx.compose.ui.graphics.StrokeCap.Round)
}

/** Text, images and stickers, in page units. */
internal fun DrawScope.drawContentElement(painter: ElementPainter?, e: PageElement, scale: Float) {
    when (e.type) {
        ElementKind.Text -> {
            val lay = painter?.richLayout(e) ?: return
            if ((e.fill ?: 0) != 0) drawRoundRect(Color(e.fill!!), Offset(e.x, e.y), Size(e.w, e.h), CornerRadius(4f, 4f))
            val pad = TextLines.padding(e)
            val lh = TextLines.lineHeight(e)
            val size = e.fontSize ?: 14f
            for ((i, row) in lay.rows.withIndex()) {
                val top = e.y + pad + i * lh
                lay.markers[i]?.let { drawText(it, topLeft = Offset(e.x + pad, top)) }
                if (e.list == Checklist.LIST && row.first) drawCheckBox(TextLines.checkBox(e, i).let { it.copy(left = it.left + e.x, right = it.right + e.x, top = it.top + e.y, bottom = it.bottom + e.y) }, row.done, e.color)
                val g = lay.glyphs[i] ?: continue
                val left = e.x + pad + TextLines.alignOffset(e, row)
                val ink = if (row.done) Color(TextLines.doneColor(e.color)) else Color(e.color)
                drawText(g, color = ink, topLeft = Offset(left, top))
                if (row.done) drawLine(ink, Offset(left, top + TextLines.strikeAt(e)), Offset(left + row.width, top + TextLines.strikeAt(e)), size / 14f)
                if (!e.spans.isNullOrEmpty()) {
                    for (r in TextSpans.runs(e, row.from, row.from + row.text.length)) if (r.underline) {
                        val ends = listOf(r.from, r.to).map { g.getHorizontalPosition(it - row.from, true) }
                        drawLine(Color(if (row.done) TextLines.doneColor(r.color) else r.color), Offset(left + ends.min(), top + size * 1.08f), Offset(left + ends.max(), top + size * 1.08f), size / 14f)
                    }
                } else if (e.underline == true) drawLine(Color(e.color), Offset(left, top + size * 1.08f), Offset(left + row.width, top + size * 1.08f), size / 14f)
            }
        }
        ElementKind.Image -> {
            val img = e.assetId?.let { painter?.images?.get(it) }
            if (img == null) {
                drawRect(Color(0x22000000), Offset(e.x, e.y), Size(e.w, e.h))
                return
            }
            withTransform({ translate(e.x, e.y); scale(e.w / img.width, e.h / img.height, Offset.Zero) }) {
                drawImage(img)
            }
        }
        ElementKind.Sticker -> {
            val st = app.anotelly.core.model.Stickers.get(e.name) ?: return
            for (layer in st.layers) {
                val path = androidx.compose.ui.graphics.Path()
                val pts = layer.points
                path.moveTo(e.x + pts[0] * e.w, e.y + pts[1] * e.h)
                var i = 2
                while (i < pts.size) { path.lineTo(e.x + pts[i] * e.w, e.y + pts[i + 1] * e.h); i += 2 }
                path.close()
                drawPath(path, if (layer.light) Color.White else Color(e.color))
            }
        }
        else -> Unit
    }
}

/** Lays out a text element in page units (density 1: one sp is one page unit). */
fun measureText(m: androidx.compose.ui.text.TextMeasurer, e: PageElement): androidx.compose.ui.text.TextLayoutResult =
    m.measure(
        e.text.orEmpty(),
        style = androidx.compose.ui.text.TextStyle(color = Color(e.color), fontSize = androidx.compose.ui.unit.TextUnit((e.fontSize ?: 14f), androidx.compose.ui.unit.TextUnitType.Sp)),
        constraints = androidx.compose.ui.unit.Constraints(maxWidth = e.w.toInt().coerceAtLeast(1)),
        density = androidx.compose.ui.unit.Density(1f, 1f),
    )

/** Draws [draft] on top of everything else while it is dragged (the original is hidden). */
fun DrawScope.drawDraftElement(editor: EditorState, painter: ElementPainter?, scale: Float) {
    val d = editor.draft ?: return
    val vp = editor.viewport
    val i = vp.layout.indexOf(d.pageId)
    if (i < 0) return
    val ox = vp.pageOriginX(i)
    val oy = vp.pageOriginY(i)
    clipRect(ox, oy, ox + vp.layout.widths[i] * scale, oy + vp.layout.heights[i] * scale) {
        withTransform({ translate(ox, oy); scale(scale, scale, Offset.Zero) }) {
            drawElement(editor, painter, d.element, scale)
        }
    }
}

/** A text box being written ([isNew]) or edited. */
data class TextDraft(val pageId: String, val element: PageElement, val isNew: Boolean)

/**
 * Stores [img] and places it on [pageId]: inside [box] (fitted, keeping its shape, from the box's
 * top-left corner) when the user dragged one, otherwise centred on ([x], [y]) and at most 240
 * units wide.
 */
fun EditorState.placeImage(pageId: String, img: PickedImage, x: Float, y: Float, box: Rect? = null) {
    placePictures(Placement(pageId,x,y), listOf(img), box)
}

/** Saves a text draft: empty text deletes the box. [height] is the laid-out height in page units. */
fun EditorState.saveText(draft: TextDraft, text: String, fontSize: Float, color: Int, height: Float) =
    saveTextBox(draft, draft.element.copy(text = text, fontSize = fontSize, color = color), height)

/** Saves text box [box] (text, size, colour and style as the user set them); empty text removes it. */
fun EditorState.saveTextBox(draft: TextDraft, box: PageElement, height: Float) {
    // Another box may already be open (a tap elsewhere): only this one is closed.
    if (textDraft == draft) textDraft = null
    if (box.text.isNullOrBlank()) {
        if (!draft.isNew) perform(listOf(Operation.RemoveElement(draft.pageId, box.id)))
        return
    }
    // A new box keeps the height the user dragged if the text is shorter.
    val h = if (draft.isNew) maxOf(height, draft.element.h) else height
    // An address typed on the page becomes the box's link when it has none (docs/features/links-and-outline.md 4).
    val link = box.link ?: app.anotelly.core.model.PageLink.firstIn(box.text.orEmpty())?.encode()
    perform(listOf(Operation.PutElement(draft.pageId, box.copy(h = h, link = link))))
}

/**
 * Decoded notebook images (custom paper, image elements), by asset id. Decoding runs off the
 * UI thread; until it is done [get] returns null and the page redraws when it is ready.
 */
class ImageCache internal constructor(private val editor: EditorState) {
    private class Kept(val image: androidx.compose.ui.graphics.ImageBitmap?) {
        var used = kotlin.time.TimeSource.Monotonic.markNow()
        val bytes get() = (image?.width ?: 0).toLong() * (image?.height ?: 0) * 4
    }

    /** The one drawn longest ago first. */
    private val decoded = LinkedHashMap<String, Kept>()
    private val pending = HashSet<String>()

    fun get(assetId: String): androidx.compose.ui.graphics.ImageBitmap? {
        decoded.remove(assetId)?.let { it.used = kotlin.time.TimeSource.Monotonic.markNow(); decoded[assetId] = it; return it.image }
        if (assetId in pending) return null
        val asset = editor.state.asset(assetId) ?: return null
        pending += assetId
        editor.scope.launch {
            val img = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                runCatching { decodeImage(asset.bytes) }.getOrNull()
            }
            val new = Kept(img)
            // Pictures drawn a moment ago stay even past the limit: dropped while on screen, they would be decoded again and again.
            var held = decoded.values.sumOf { it.bytes } + new.bytes
            val old = decoded.entries.iterator()
            while (held > MOST_BYTES && old.hasNext()) { val e = old.next().value; if (e.used.elapsedNow().inWholeMilliseconds > 3000) { held -= e.bytes; old.remove() } }
            decoded[assetId] = new
            pending -= assetId
            editor.requestRedraw()
        }
        return null
    }

    private companion object { const val MOST_BYTES = 128L * 1024 * 1024 }
}

// ---- Page tools ----

/**
 * A rectangle drag or a tap by a page tool, in page units of page [pageId]. Tape tool: a tap
 * lifts or puts back the tape under it (or uncovers a hidden area in recall mode); a drag lays
 * new tape, or marks a hidden area.
 *
 * [unitsPerDp] is the page units one screen dp covers at the current zoom (1 / scale × density):
 * sizes that should look the same on screen at every zoom use it. Whether the input was a tap
 * is decided on screen by the caller, never from the box's size in page units, because a box
 * that looks big when zoomed in is only a few page units wide.
 */
/** Ticks or clears the to-do item whose box is at page point ([x], [y]); false when there is none there. One undo step. */
internal fun EditorState.tickAt(pageId: String, e: PageElement, x: Float, y: Float, unitsPerDp: Float = 1f): Boolean {
    if (e.list != Checklist.LIST || e.locked == true) return false
    val rows = textRowsOf?.invoke(e) ?: return false
    // The point in the box's own space, before it was turned.
    val c = kotlin.math.cos(-e.rotation)
    val s = kotlin.math.sin(-e.rotation)
    val dx = x - e.centerX
    val dy = y - e.centerY
    val px = dx * c - dy * s + e.w / 2
    val py = dx * s + dy * c + e.h / 2
    // A little room round the box for a finger, but never past the start of the words or into the next line.
    val reach = TICK_REACH_DP * unitsPerDp
    for ((i, row) in rows.withIndex()) {
        if (!row.first) continue
        val b = TextLines.checkBox(e, i)
        val top = TextLines.padding(e) + i * TextLines.lineHeight(e)
        if (px < b.left - reach || px > TextLines.padding(e) + row.indent || py < top || py > top + TextLines.lineHeight(e)) continue
        val next = e.copy(text = Checklist.toggle(e.text.orEmpty(), row.paragraph))
        perform(listOf(Operation.PutElement(pageId, next)), app.anotelly.core.model.oplog.HistoryKind.Object, if (row.done) "Clear to-do" else "Tick to-do")
        return true
    }
    return false
}

private const val TICK_REACH_DP = 10f

fun EditorState.onPageTool(tool: Tool, pageId: String, rect: Rect, tap: Boolean, x: Float, y: Float, unitsPerDp: Float = 1f) {
    when (tool) {
        // Paint bucket: a tap fills the closed shape or loop of ink under it.
        Tool.Bucket -> { if (tap) bucketFillAt(pageId, x, y) }
        Tool.Cover -> coverPdfText(pageId, rect, tap, x, y)
        Tool.Tape -> {
            if (tap) {
                // A tap on tape lifts or covers it and selects it (its bar shows Delete, colour
                // and width). A tap elsewhere closes the bar (and uncovers a hidden area in recall mode).
                val tape = tapeAt(pageId, x, y)
                selectedTape = tape?.let { TapeRef(pageId, it.id) }
                toggleRevealAt(pageId, x, y)
                return
            }
            if (rect.width < MIN_AREA_SIDE || rect.height < MIN_AREA_SIDE) return
            val kind = if (tools.tapeHides) ElementKind.Mask else ElementKind.Tape
            val e = PageElement(newId(), kind.id, rect.left, rect.top, rect.width, rect.height, color = if (kind == ElementKind.Tape) tools.tapeColor else 0, name = tools.tapePattern.takeIf { kind == ElementKind.Tape })
            perform(listOf(Operation.PutElement(pageId, e)))
            if (kind == ElementKind.Tape) onTapeLaid(pageId, e.id)
        }
        Tool.Text -> {
            val existing = elements(pageId).lastOrNull { it.type == ElementKind.Text && it.contains(x, y) }
            if (tap && existing != null && tickAt(pageId, existing, x, y, unitsPerDp)) return
            textDraft = if (existing != null) {
                TextDraft(pageId, existing, isNew = false)
            } else {
                val page = state.page(pageId) ?: return
                val drag = !tap && rect.width >= 40f
                // A dragged box: the text goes in that box, starting at its top-left corner. A tap:
                // the text starts where the pen touched.
                val left = (if (drag) rect.left else x).coerceIn(0f, maxOf(0f, page.width - 60f))
                val top = (if (drag) rect.top else y).coerceIn(0f, maxOf(0f, page.height - tools.textSize))
                val w = if (drag) rect.width else minOf(240f, page.width - left - 8f).coerceAtLeast(60f)
                val h = if (drag) maxOf(rect.height, tools.textSize * 1.4f) else tools.textSize * 1.4f
                TextDraft(pageId, newTextBox(left, top, w, h), isNew = true)
            }
        }
        Tool.Image -> {
            if (tap && selectPicture(Placement(pageId,x,y))) return
            val pick = imagePicker ?: return
            val box = if (tap) null else atLeast(rect, MIN_BOX_SIDE_DP * unitsPerDp)
            pick { img -> placeImage(pageId, img, x, y, box) }
        }
        Tool.Sticker -> {
            val page = state.page(pageId) ?: return
            // A dragged box is filled exactly, however small; a tap places one of a fixed on-screen size.
            val e = if (!tap) {
                val r = atLeast(rect, MIN_BOX_SIDE_DP * unitsPerDp)
                PageElement(newId(), ElementKind.Sticker.id, r.left, r.top, r.width, r.height, color = tools.stickerColor, name = tools.stickerName)
            } else {
                val size = minOf(STICKER_TAP_DP * unitsPerDp, page.width, page.height)
                val left = (x - size / 2).coerceIn(0f, maxOf(0f, page.width - size))
                val top = (y - size / 2).coerceIn(0f, maxOf(0f, page.height - size))
                PageElement(newId(), ElementKind.Sticker.id, left, top, size, size, color = tools.stickerColor, name = tools.stickerName)
            }
            perform(listOf(Operation.PutElement(pageId, e)))
        }
        Tool.Card -> {
            if (rect.width < MIN_AREA_SIDE || rect.height < MIN_AREA_SIDE) return
            val side = app.anotelly.core.model.CardSide(pageId, rect.left, rect.top, rect.width, rect.height)
            val front = cardFront
            if (front == null) {
                cardFront = side
            } else {
                cardFront = null
                addCard(front, side)
            }
        }
        else -> Unit
    }
}

/** A new empty text box at the saved text style and size. */
fun EditorState.newTextBox(left: Float, top: Float, w: Float, h: Float): PageElement {
    val st = tools.textStyle
    return PageElement(
        newId(), ElementKind.Text.id, left, top, w, h, color = tools.textColor, text = "", fontSize = tools.textSize,
        bold = st.bold.takeIf { it }, italic = st.italic.takeIf { it }, underline = st.underline.takeIf { it },
        align = st.align.takeIf { it != "start" }, list = st.list, family = st.family.takeIf { it != "sans" },
        lineGap = st.lineGap.takeIf { it != 1f }, fill = st.fill.takeIf { it != 0 }, heading = st.heading.takeIf { it > 0 },
    )
}

/** [r] grown about its centre so neither side is under [min] (a drag along a line). */
internal fun atLeast(r: Rect, min: Float): Rect {
    val w = maxOf(r.width, min)
    val h = maxOf(r.height, min)
    val cx = (r.left + r.right) / 2
    val cy = (r.top + r.bottom) / 2
    return if (w == r.width && h == r.height) r else Rect(cx - w / 2, cy - h / 2, cx + w / 2, cy + h / 2)
}

/** Lifts or puts back the topmost tape at ([x], [y]); in recall mode, also hidden areas. Returns whether one was hit. */
fun EditorState.toggleRevealAt(pageId: String, x: Float, y: Float): Boolean {
    val hit = elements(pageId).lastOrNull {
        (it.type == ElementKind.Tape || (it.type == ElementKind.Mask && recallMode)) && it.contains(x, y)
    } ?: return false
    revealed = if (hit.id in revealed) revealed - hit.id else revealed + hit.id
    requestRedraw()
    return true
}

/** Covers (or lifts) every tape and hidden area of [pageId]. */
fun EditorState.setAllRevealed(pageId: String, reveal: Boolean) {
    val ids = elements(pageId).filter { it.type == ElementKind.Tape || it.type == ElementKind.Mask }.map { it.id }
    revealed = if (reveal) revealed + ids else revealed - ids.toSet()
    requestRedraw()
}

/** Removes every tape (or every hidden area) of [pageId] as one undo step. */
fun EditorState.removeAll(pageId: String, kind: ElementKind) {
    val ops = elements(pageId).filter { it.type == kind }.map { Operation.RemoveElement(pageId, it.id) }
    if (ops.isNotEmpty()) perform(ops)
}
