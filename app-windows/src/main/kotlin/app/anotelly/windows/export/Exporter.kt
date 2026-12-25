package app.anotelly.windows.export

import app.anotelly.core.storage.writeWhole
import app.anotelly.core.ui.reviewedText

import app.anotelly.core.model.format.walk
import app.anotelly.core.ink.PressureCurve
import app.anotelly.core.ink.PressureStrength
import app.anotelly.core.ink.StrokeOutline
import app.anotelly.core.model.NotebookState
import app.anotelly.core.model.exportLinks
import app.anotelly.core.model.PageInfo
import app.anotelly.core.model.exportOutline
import app.anotelly.core.model.Template
import app.anotelly.core.storage.Backup
import app.anotelly.core.storage.NoteStore
import app.anotelly.core.storage.NotebookArchive
import app.anotelly.core.ui.TemplateMetrics
import app.anotelly.windows.app.AppFiles
import app.anotelly.windows.canvas.StrokePaths
import app.anotelly.windows.pdf.PdfFiles
import org.apache.pdfbox.multipdf.LayerUtility
import org.apache.pdfbox.pdmodel.PDDocument
import org.apache.pdfbox.pdmodel.PDPage
import org.apache.pdfbox.pdmodel.PDPageContentStream
import org.apache.pdfbox.pdmodel.common.PDRectangle
import org.apache.pdfbox.pdmodel.graphics.state.PDExtendedGraphicsState
import org.apache.pdfbox.rendering.PDFRenderer
import org.apache.pdfbox.util.Matrix
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import javax.imageio.ImageIO

/**
 * File exports, backup and restore on Windows. Every function does blocking I/O: call off the
 * UI thread; the ones taking a [NoteStore] must run on the store thread. Files are written to a
 * temporary file next to the target first and then moved into place, so a failed export never
 * leaves half a file behind.
 */
object Exporter {
    fun exportText(state: NotebookState, target: File) =
        atomically(target) { it.write(state.reviewedText().encodeToByteArray()) }

    /** PNG resolution in px per page unit (2 = 144 dpi). */
    private const val PNG_SCALE = 2f
    /** Resolution of stamp-brush strokes in PDF exports. */
    const val PDF_STAMP_DPI = 300f
    private const val PDF_STAMP_MAX_PX = 16_000_000
    private const val RULE_R = 0xC9 / 255f
    private const val RULE_G = 0xD6 / 255f
    private const val RULE_B = 0xE8 / 255f

    /**
     * Writes every page as a PDF page of the same size. Ink is vector; pages of an imported PDF
     * are embedded as vector forms, so their text stays selectable.
     */
    fun exportPdf(
        files: AppFiles,
        state: NotebookState,
        target: File,
        curve: PressureCurve = PressureCurve.Linear,
        strength: Float = PressureStrength.DEFAULT,
        /** Called after each page with (pages done, pages in all). */
        progress: (Int, Int) -> Unit = { _, _ -> },
        /** Asked before each page; true stops the export: nothing is written and no partial file is left. */
        cancelled: () -> Boolean = { false },
    ) =
        atomically(target) { out ->
            // The PDF's pages are kept in a scratch file, not in memory, so a notebook of any size takes a bounded amount of memory.
            PDDocument(org.apache.pdfbox.io.IOUtils.createTempFileOnlyStreamCache()).use { doc ->
                val src = sourcePdf(files, state)
                try {
                    val layer = LayerUtility(doc)
                    val alphas = HashMap<Int, PDExtendedGraphicsState>()
                    for ((pageNo, page) in state.pages.withIndex()) {
                        if (cancelled()) throw kotlinx.coroutines.CancellationException("Export cancelled")
                        val pd = PDPage(PDRectangle(page.width, page.height))
                        doc.addPage(pd)
                        PDPageContentStream(doc, pd).use { cs ->
                            val idx = page.pdfPageIndex
                            if (idx != null) {
                                cs.saveGraphicsState()
                                placeSourcePage(cs, layer, checkNotNull(src), idx, page)
                                cs.restoreGraphicsState()
                            }
                            val paper = page.background?.takeIf { page.template == Template.Custom }?.let { state.asset(it) }
                            if (paper != null) {
                                runCatching {
                                    val img = org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject.createFromByteArray(doc, paper.bytes, paper.id)
                                    cs.drawImage(img, 0f, 0f, page.width, page.height)
                                }
                            }
                            cs.saveGraphicsState()
                            // Page units have y pointing down; PDF user space points up.
                            cs.transform(Matrix(1f, 0f, 0f, -1f, 0f, page.height))
                            drawTemplate(cs, page)
                            drawElements(doc, cs, state, page, alphas, over = false)
                            for (s in app.anotelly.core.model.PaintOrder.of(state.visibleStrokes(page.id))) {
                                if (app.anotelly.core.model.BrushIds.isStamp(s.brush.brushId)) {
                                    drawStamp(doc, cs, s)
                                    continue
                                }
                                val poly = StrokeOutline.polygon(s, curve, strength)
                                if (poly.size < 6) continue
                                val argb = StrokePaths.colorFor(s.brush)
                                val marks = app.anotelly.core.ink.BrushMarks.marks(s, curve, strength)
                                val a = ((argb ushr 24) * (marks?.baseAlpha ?: 1f)).toInt().coerceIn(0, 255)
                                cs.setGraphicsStateParameters(alphas.getOrPut(a) {
                                    PDExtendedGraphicsState().apply { nonStrokingAlphaConstant = a / 255f; strokingAlphaConstant = a / 255f }
                                })
                                cs.setNonStrokingColor(((argb shr 16) and 0xFF) / 255f, ((argb shr 8) and 0xFF) / 255f, (argb and 0xFF) / 255f)
                                cs.moveTo(poly[0], poly[1])
                                var i = 2
                                while (i < poly.size) { cs.lineTo(poly[i], poly[i + 1]); i += 2 }
                                cs.closePath()
                                cs.fill()
                                if (marks != null) {
                                    // Brush and pencil strands, each run at its own alpha.
                                    cs.setStrokingColor(((argb shr 16) and 0xFF) / 255f, ((argb shr 8) and 0xFF) / 255f, (argb and 0xFF) / 255f)
                                    cs.setLineCapStyle(0); cs.setLineJoinStyle(1)
                                    for (r in marks.runs) {
                                        val ra = ((argb ushr 24) * r.alpha).toInt().coerceIn(0, 255)
                                        cs.setGraphicsStateParameters(alphas.getOrPut(ra) {
                                            PDExtendedGraphicsState().apply { nonStrokingAlphaConstant = ra / 255f; strokingAlphaConstant = ra / 255f }
                                        })
                                        cs.setLineWidth(r.width)
                                        cs.moveTo(r.points[0], r.points[1])
                                        var k = 2
                                        while (k < r.points.size) { cs.lineTo(r.points[k], r.points[k + 1]); k += 2 }
                                        cs.stroke()
                                    }
                                }
                            }
                            drawElements(doc, cs, state, page, alphas, over = true)
                            cs.restoreGraphicsState()
                        }
                        // The page's ink is written: let go of it (a notebook read page by page keeps one page in memory).
                        state.evict(page.id)
                        progress(pageNo + 1, state.pages.size)
                    }
                    if (cancelled()) throw kotlinx.coroutines.CancellationException("Export cancelled")
                    // The source PDF's outline and the user's bookmarks, as the exported PDF's outline.
                    val entries = state.exportOutline(src?.let { app.anotelly.windows.pdf.WindowsPdfReader.outlineOf(it) }.orEmpty())
                    if (entries.isNotEmpty()) writeOutline(doc, entries)
                    val reader = if (src != null) app.anotelly.windows.pdf.WindowsPdfReader(files.pdfFor(state.meta.id)) else null
                    reader.use { r -> writeLinks(doc, state.exportLinks({ n -> r?.links(n).orEmpty() }, ::pdfWordLinks)) }
                    doc.save(out)
                } finally {
                    src?.close()
                }
            }
        }

    /**
     * A stamp-brush stroke as an image with transparency at [PDF_STAMP_DPI] (the same
     * rasteriser as the screen), placed over the stroke's area. [cs] is in page units, y down.
     */
    private fun drawStamp(doc: PDDocument, cs: PDPageContentStream, s: app.anotelly.core.model.Stroke) {
        val px = app.anotelly.core.ink.stamp.StampStrokes.rasterize(
            app.anotelly.core.ink.stamp.StampStrokes.prepare(s), PDF_STAMP_DPI / 72f, maxPixels = PDF_STAMP_MAX_PX,
        ) ?: return
        val img = org.apache.pdfbox.pdmodel.graphics.image.LosslessFactory.createFromImage(doc, PageImages.stampImage(px))
        val r = px.pageRect
        // The image's unit square, its top row at the stroke's top (y points down here).
        cs.drawImage(img, Matrix(r.width, 0f, 0f, -r.height, r.left, r.bottom))
    }

    /**
     * Draws page [index] of [src] filling [page] (same size in points, rotation applied). The
     * form is the page's unrotated content; the rotation is applied here.
     */
    private fun placeSourcePage(cs: PDPageContentStream, layer: LayerUtility, src: PDDocument, index: Int, page: PageInfo) {
        val sp = src.getPage(index)
        val form = layer.importPageAsForm(src, sp)
        form.setMatrix(java.awt.geom.AffineTransform()) // undo LayerUtility's own rotation handling
        val box = sp.cropBox
        val rot = ((sp.rotation % 360) + 360) % 360
        // Rotate the crop box clockwise by `rot` (as viewers show it) into the page's frame.
        val m = when (rot) {
            90 -> Matrix(0f, -1f, 1f, 0f, 0f, page.height)
            180 -> Matrix(-1f, 0f, 0f, -1f, page.width, page.height)
            270 -> Matrix(0f, 1f, -1f, 0f, page.width, 0f)
            else -> Matrix()
        }
        cs.transform(m)
        cs.transform(Matrix.getTranslateInstance(-box.lowerLeftX, -box.lowerLeftY))
        cs.drawForm(form)
    }

    /**
     * Text, images and stickers in page units (the content stream is already flipped so y points
     * down). Text uses the standard Helvetica font; characters it cannot encode print as "?".
     */
    private fun drawElements(doc: PDDocument, cs: PDPageContentStream, state: NotebookState, page: PageInfo, alphas: HashMap<Int, PDExtendedGraphicsState>, over: Boolean = false) {
        for (e in state.drawnElements(page.id)) {
            if ((e.over == true) != over) continue
            cs.saveGraphicsState()
            if (e.rotation != 0f) {
                cs.transform(Matrix.getTranslateInstance(e.centerX, e.centerY))
                cs.transform(Matrix.getRotateInstance(e.rotation.toDouble(), 0f, 0f))
                cs.transform(Matrix.getTranslateInstance(-e.centerX, -e.centerY))
            }
            if ((e.type == app.anotelly.core.model.ElementKind.Image || e.type == app.anotelly.core.model.ElementKind.Sticker) && (e.flipX == true || e.flipY == true)) {
                val fx = if (e.flipX == true) -1f else 1f
                val fy = if (e.flipY == true) -1f else 1f
                cs.transform(Matrix(fx, 0f, 0f, fy, e.centerX - fx * e.centerX, e.centerY - fy * e.centerY))
            }
            fun color(argb: Int) {
                cs.setGraphicsStateParameters(alphas.getOrPut(argb ushr 24) { PDExtendedGraphicsState().apply { nonStrokingAlphaConstant = (argb ushr 24) / 255f } })
                cs.setNonStrokingColor(((argb shr 16) and 0xFF) / 255f, ((argb shr 8) and 0xFF) / 255f, (argb and 0xFF) / 255f)
            }
            when (e.type) {
                app.anotelly.core.model.ElementKind.Image -> e.assetId?.let { state.asset(it) }?.let { a ->
                    runCatching {
                        val img = org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject.createFromByteArray(doc, a.bytes, a.id)
                        // Flipped space: draw the image upside down so it shows the right way up.
                        cs.drawImage(img, Matrix(e.w, 0f, 0f, -e.h, e.x, e.y + e.h))
                    }
                }
                app.anotelly.core.model.ElementKind.Sticker -> app.anotelly.core.model.Stickers.get(e.name)?.let { st ->
                    for (layer in st.layers) {
                        color(if (layer.light) -1 else e.color)
                        val pts = layer.points
                        cs.moveTo(e.x + pts[0] * e.w, e.y + pts[1] * e.h)
                        var i = 2
                        while (i < pts.size) { cs.lineTo(e.x + pts[i] * e.w, e.y + pts[i + 1] * e.h); i += 2 }
                        cs.closePath()
                        cs.fill()
                    }
                }
                app.anotelly.core.model.ElementKind.InkText -> e.outlineAsset?.let { state.asset(it) }
                    ?.let { app.anotelly.core.model.format.OutlineCodec.decode(it.bytes) }?.let { outline ->
                        color(e.color)
                        outline.walk(e.x, e.y, e.w, e.h, PdfPathSink(cs))
                        cs.fill()
                    }
                app.anotelly.core.model.ElementKind.Text -> {
                    val size = e.fontSize ?: 14f
                    val font = pdfFont(e)
                    fun widthOf(t: String) = pdfWidth(font, t, size)
                    val range = pdfRange(e)
                    if ((e.fill ?: 0) != 0) {
                        color(e.fill!!)
                        cs.addRect(e.x, e.y, e.w, e.h)
                        cs.fill()
                    }
                    color(e.color)
                    val pad = app.anotelly.core.model.TextLines.padding(e)
                    val lh = app.anotelly.core.model.TextLines.lineHeight(e)
                    for ((i, row) in app.anotelly.core.model.TextLines.layout(e, range, ::widthOf).withIndex()) {
                        val baseline = e.y + pad + i * lh + size * 0.93f
                        fun show(t: String, x: Float, own: org.apache.pdfbox.pdmodel.font.PDType1Font = font) {
                            cs.beginText()
                            cs.setFont(own, size)
                            cs.setTextMatrix(Matrix(1f, 0f, 0f, -1f, x, baseline))
                            cs.showText(pdfSafe(own, t))
                            cs.endText()
                        }
                        row.marker?.let { show(it, e.x + pad) }
                        if (e.list == app.anotelly.core.model.Checklist.LIST && row.first) {
                            val at = app.anotelly.core.model.TextLines.checkBox(e, i)
                            val line = at.width / 9f
                            val x = e.x + at.left
                            val y = e.y + at.top
                            if (!row.done) {
                                // The outline as four thin bars: fills only, so it shares the page's fill transparency.
                                color(e.color)
                                cs.addRect(x, y, at.width, line); cs.addRect(x, y + at.height - line, at.width, line)
                                cs.addRect(x, y + line, line, at.height - 2 * line); cs.addRect(x + at.width - line, y + line, line, at.height - 2 * line)
                                cs.fill()
                            } else {
                                color(app.anotelly.core.model.TextLines.doneColor(e.color))
                                cs.addRect(x, y, at.width, at.height)
                                cs.fill()
                                val t = app.anotelly.core.model.TextLines.tick(at)
                                val white = if (app.anotelly.core.ui.design.prefersDarkOn(e.color)) 0f else 1f
                                cs.setGraphicsStateParameters(PDExtendedGraphicsState().apply { strokingAlphaConstant = 1f })
                                cs.setStrokingColor(white, white, white)
                                cs.setLineWidth(line * 1.4f)
                                cs.setLineCapStyle(1); cs.setLineJoinStyle(1)
                                cs.moveTo(e.x + t[0], e.y + t[1]); cs.lineTo(e.x + t[2], e.y + t[3]); cs.lineTo(e.x + t[4], e.y + t[5])
                                cs.stroke()
                            }
                        }
                        color(if (row.done) app.anotelly.core.model.TextLines.doneColor(e.color) else e.color)
                        if (row.text.isEmpty()) continue
                        val left = e.x + pad + app.anotelly.core.model.TextLines.alignOffset(e, row)
                        if (range == null) show(row.text, left) else {
                            var x = left
                            for (r in app.anotelly.core.model.TextSpans.runs(e, row.from, row.from + row.text.length)) {
                                color(if (row.done) app.anotelly.core.model.TextLines.doneColor(r.color) else r.color)
                                show(r.text, x, pdfFont(e, r)); val w = range(r.from, r.to)
                                if (r.underline) { cs.addRect(x, baseline + 1.5f, w, maxOf(0.5f, size / 14f)); cs.fill() }
                                x += w
                            }
                            color(if (row.done) app.anotelly.core.model.TextLines.doneColor(e.color) else e.color)
                        }
                        if (row.done) {
                            cs.addRect(left, e.y + pad + i * lh + app.anotelly.core.model.TextLines.strikeAt(e), row.width, maxOf(0.5f, size / 14f))
                            cs.fill()
                        }
                        if (e.underline == true && range == null) {
                            cs.addRect(left, baseline + 1.5f, row.width, maxOf(0.5f, size / 14f))
                            cs.fill()
                        }
                    }
                }
                app.anotelly.core.model.ElementKind.Shape -> {
                    val width = app.anotelly.core.model.ShapeGeometry.strokeWidth(e)
                    val dash = app.anotelly.core.model.ShapeGeometry.dashPattern(e)
                    for ((i, poly) in app.anotelly.core.model.ShapeGeometry.outline(e).withIndex()) {
                        val pts = poly.points
                        if (pts.size < 4) continue
                        fun trace() {
                            cs.moveTo(pts[0], pts[1])
                            var k = 2
                            while (k < pts.size) { cs.lineTo(pts[k], pts[k + 1]); k += 2 }
                            if (poly.closed) cs.closePath()
                        }
                        if (i == 0 && app.anotelly.core.model.ShapeGeometry.filled(e)) { color(e.fill!!); trace(); cs.fill() }
                        cs.setGraphicsStateParameters(alphas.getOrPut(e.color ushr 24) { PDExtendedGraphicsState().apply { nonStrokingAlphaConstant = (e.color ushr 24) / 255f; strokingAlphaConstant = (e.color ushr 24) / 255f } })
                        cs.setStrokingColor(((e.color shr 16) and 0xFF) / 255f, ((e.color shr 8) and 0xFF) / 255f, (e.color and 0xFF) / 255f)
                        cs.setLineWidth(width)
                        cs.setLineCapStyle(1)
                        cs.setLineJoinStyle(1)
                        cs.setLineDashPattern(if (i == 0 && dash != null) dash else FloatArray(0), 0f)
                        trace()
                        cs.stroke()
                    }
                }
                app.anotelly.core.model.ElementKind.Table, app.anotelly.core.model.ElementKind.Graph -> {
                    val plain = pdfFont(e.copy(bold = null, italic = null, family = null)); val strong = pdfFont(e.copy(bold = true, italic = null, family = null))
                    fun safe(f: org.apache.pdfbox.pdmodel.font.PDType1Font, t: String) = buildString { for (ch in t.replace('−', '-')) append(if (runCatching { f.encode(ch.toString()) }.isSuccess) ch else '?') }
                    fun line(argb: Int, width: Float) {
                        cs.setStrokingColor(((argb shr 16) and 0xFF) / 255f, ((argb shr 8) and 0xFF) / 255f, (argb and 0xFF) / 255f)
                        cs.setLineWidth(width); cs.setLineJoinStyle(1); cs.setLineDashPattern(FloatArray(0), 0f)
                    }
                    cs.setGraphicsStateParameters(alphas.getOrPut(255) { PDExtendedGraphicsState().apply { nonStrokingAlphaConstant = 1f; strokingAlphaConstant = 1f } })
                    for (m in app.anotelly.core.model.DrawnElement.marks(e) { t, size, bold -> (if (bold) strong else plain).let { it.getStringWidth(safe(it, t)) / 1000f * size } }) when (m) {
                        is app.anotelly.core.model.Mark.Fill -> { color(m.color); cs.addRect(m.x, m.y, m.w, m.h); cs.fill() }
                        is app.anotelly.core.model.Mark.Dot -> { color(m.ring); circle(cs, m.x, m.y, m.r * 1.2f); cs.fill(); color(m.color); circle(cs, m.x, m.y, m.r * 0.78f); cs.fill() }
                        is app.anotelly.core.model.Mark.Words -> {
                            val f = if (m.bold) strong else plain
                            color(m.color); cs.beginText(); cs.setFont(f, m.size); cs.setTextMatrix(Matrix(1f, 0f, 0f, -1f, m.x, m.y + m.size * 0.93f)); cs.showText(safe(f, m.text)); cs.endText()
                        }
                        is app.anotelly.core.model.Mark.Line -> { line(m.color, m.width); cs.moveTo(m.points[0], m.points[1]); for (i in 2 until m.points.size step 2) cs.lineTo(m.points[i], m.points[i + 1]); cs.stroke() }
                    }
                }
                else -> Unit
            }
            cs.restoreGraphicsState()
        }
    }

    /** Writes [entries] as the document's outline (bookmarks panel of PDF readers). */
    /** Puts the links of [state] on the pages of [doc]. */
    internal fun writeLinks(doc: org.apache.pdfbox.pdmodel.PDDocument, links: List<app.anotelly.core.model.ExportLink>) {
        for (l in links) {
            if (l.from !in 0 until doc.numberOfPages) continue
            val p = doc.getPage(l.from); val h = p.mediaBox.height; val a = org.apache.pdfbox.pdmodel.interactive.annotation.PDAnnotationLink()
            a.rectangle = org.apache.pdfbox.pdmodel.common.PDRectangle(l.rect.left, h - l.rect.bottom, l.rect.width, l.rect.height); a.borderStyle = org.apache.pdfbox.pdmodel.interactive.annotation.PDBorderStyleDictionary().apply { width = 0f }
            val to = l.toPage
            if (to != null && to < doc.numberOfPages) a.destination = org.apache.pdfbox.pdmodel.interactive.documentnavigation.destination.PDPageFitDestination().also { it.page = doc.getPage(to) } else if (l.url != null) a.action = org.apache.pdfbox.pdmodel.interactive.action.PDActionURI().also { it.uri = l.url } else continue
            p.annotations.add(a)
        }
    }

    private fun writeOutline(doc: PDDocument, entries: List<app.anotelly.core.model.ExportOutlineEntry>) {
        val root = org.apache.pdfbox.pdmodel.interactive.documentnavigation.outline.PDDocumentOutline()
        val parents = ArrayList<org.apache.pdfbox.pdmodel.interactive.documentnavigation.outline.PDOutlineNode>()
        parents += root
        for (e in entries) {
            if (e.pageIndex !in 0 until doc.numberOfPages) continue
            val item = org.apache.pdfbox.pdmodel.interactive.documentnavigation.outline.PDOutlineItem()
            item.title = e.title
            item.destination = org.apache.pdfbox.pdmodel.interactive.documentnavigation.destination.PDPageFitDestination().also { it.page = doc.getPage(e.pageIndex) }
            while (parents.size > e.level + 1) parents.removeAt(parents.size - 1)
            parents.last().addLast(item)
            parents += item
        }
        root.openNode()
        doc.documentCatalog.documentOutline = root
    }

    /** The standard PDF font for a text box's family, bold and italic (Helvetica, Times, Courier). */
    private fun pdfSafe(font: org.apache.pdfbox.pdmodel.font.PDType1Font, t: String) = buildString { for (ch in t) append(if (runCatching { font.encode(ch.toString()) }.isSuccess) ch else '?') }
    private fun pdfWidth(font: org.apache.pdfbox.pdmodel.font.PDType1Font, t: String, size: Float) = font.getStringWidth(pdfSafe(font, t)) / 1000f * size

    /** Measures letters of a box whose words have looks of their own; null for a plain box. */
    private fun pdfRange(e: app.anotelly.core.model.PageElement): ((Int, Int) -> Float)? {
        if (e.spans.isNullOrEmpty()) return null
        val words = app.anotelly.core.model.TextSpans.words(e)
        return { a, b -> app.anotelly.core.model.TextSpans.runs(e, a, b, words).fold(0f) { sum, r -> sum + pdfWidth(pdfFont(e, r), r.text, e.fontSize ?: 14f) } }
    }

    /** Where the linked words of [e] are in the PDF. */
    private fun pdfWordLinks(e: app.anotelly.core.model.PageElement): List<Pair<app.anotelly.core.model.Rect, String>> {
        val range = pdfRange(e) ?: return emptyList()
        return app.anotelly.core.model.TextSpans.links(e, app.anotelly.core.model.TextLines.layout(e, range) { pdfWidth(pdfFont(e), it, e.fontSize ?: 14f) }, range)
    }

    private fun pdfFont(e: app.anotelly.core.model.PageElement, run: app.anotelly.core.model.TextSpans.Run? = null): org.apache.pdfbox.pdmodel.font.PDType1Font {
        val bold = run?.bold ?: (e.bold == true)
        val italic = (run?.italic ?: (e.italic == true)) || e.family == "hand"
        val name = when (e.family) {
            "serif", "hand" -> if (bold && italic) org.apache.pdfbox.pdmodel.font.Standard14Fonts.FontName.TIMES_BOLD_ITALIC else if (bold) org.apache.pdfbox.pdmodel.font.Standard14Fonts.FontName.TIMES_BOLD else if (italic) org.apache.pdfbox.pdmodel.font.Standard14Fonts.FontName.TIMES_ITALIC else org.apache.pdfbox.pdmodel.font.Standard14Fonts.FontName.TIMES_ROMAN
            "mono" -> if (bold && italic) org.apache.pdfbox.pdmodel.font.Standard14Fonts.FontName.COURIER_BOLD_OBLIQUE else if (bold) org.apache.pdfbox.pdmodel.font.Standard14Fonts.FontName.COURIER_BOLD else if (italic) org.apache.pdfbox.pdmodel.font.Standard14Fonts.FontName.COURIER_OBLIQUE else org.apache.pdfbox.pdmodel.font.Standard14Fonts.FontName.COURIER
            else -> if (bold && italic) org.apache.pdfbox.pdmodel.font.Standard14Fonts.FontName.HELVETICA_BOLD_OBLIQUE else if (bold) org.apache.pdfbox.pdmodel.font.Standard14Fonts.FontName.HELVETICA_BOLD else if (italic) org.apache.pdfbox.pdmodel.font.Standard14Fonts.FontName.HELVETICA_OBLIQUE else org.apache.pdfbox.pdmodel.font.Standard14Fonts.FontName.HELVETICA
        }
        return org.apache.pdfbox.pdmodel.font.PDType1Font(name)
    }

    private fun drawTemplate(cs: PDPageContentStream, page: PageInfo) {
        fun part(argb: Int, shift: Int) = ((argb shr shift) and 0xFF) / 255f
        fun rule(argb: Int) = cs.setStrokingColor(part(argb, 16), part(argb, 8), part(argb, 0))
        val tint = page.paper
        if (tint != null && page.pdfPageIndex == null) {
            cs.setNonStrokingColor(part(tint, 16), part(tint, 8), part(tint, 0))
            cs.addRect(0f, 0f, page.width, page.height)
            cs.fill()
        }
        fun major() = if (tint != null) rule(app.anotelly.core.model.PaperTint.rule(tint)) else cs.setStrokingColor(RULE_R, RULE_G, RULE_B)
        major()
        if (tint != null) app.anotelly.core.model.PaperTint.dot(tint).let { cs.setNonStrokingColor(part(it, 16), part(it, 8), part(it, 0)) }
        else cs.setNonStrokingColor(0xB4 / 255f, 0xB9 / 255f, 0xC2 / 255f)
        cs.setLineWidth(0.6f)
        when (page.template) {
            Template.Blank, Template.Custom -> return
            Template.Cornell, Template.Planner, Template.Music, Template.Graph,
        Template.Checklist, Template.Isometric, Template.Meeting,
        Template.Narrow, Template.Practice, Template.Hexagon, Template.Daily, Template.Habit, Template.Storyboard -> {
                val shapes = app.anotelly.core.model.TemplateGeometry.shapes(page.template, page.width, page.height) ?: return
                fun lines(v: FloatArray) { var i = 0; while (i < v.size) { cs.moveTo(v[i], v[i + 1]); cs.lineTo(v[i + 2], v[i + 3]); i += 4 } }
                if (tint != null) rule(app.anotelly.core.model.PaperTint.minorRule(tint)) else cs.setStrokingColor(0xE0 / 255f, 0xE7 / 255f, 0xF1 / 255f)
                lines(shapes.minor)
                cs.stroke()
                major()
                lines(shapes.major)
                cs.stroke()
            }
            Template.Lined -> {
                var y = TemplateMetrics.TOP_MARGIN
                while (y <= page.height) { cs.moveTo(0f, y); cs.lineTo(page.width, y); y += TemplateMetrics.LINE_SPACING }
                cs.stroke()
            }
            Template.Grid -> {
                val s = TemplateMetrics.GRID_SPACING
                var y = 0f
                while (y <= page.height) { cs.moveTo(0f, y); cs.lineTo(page.width, y); y += s }
                var x = 0f
                while (x <= page.width) { cs.moveTo(x, 0f); cs.lineTo(x, page.height); x += s }
                cs.stroke()
            }
            Template.Dotted -> {
                val s = TemplateMetrics.DOT_SPACING
                val r = 1.1f
                var y = s
                while (y < page.height) {
                    var x = s
                    while (x < page.width) { circle(cs, x, y, r); x += s }
                    y += s
                }
                cs.fill()
            }
        }
    }

    private fun circle(cs: PDPageContentStream, cx: Float, cy: Float, r: Float) {
        val k = 0.5523f * r
        cs.moveTo(cx + r, cy)
        cs.curveTo(cx + r, cy + k, cx + k, cy + r, cx, cy + r)
        cs.curveTo(cx - k, cy + r, cx - r, cy + k, cx - r, cy)
        cs.curveTo(cx - r, cy - k, cx - k, cy - r, cx, cy - r)
        cs.curveTo(cx + k, cy - r, cx + r, cy - k, cx + r, cy)
        cs.closePath()
    }

    /** Writes one PNG per page into [folder] (`<title>-p001.png`…). Returns the number of files. */
    fun exportPngs(
        files: AppFiles,
        state: NotebookState,
        title: String,
        folder: File,
        curve: PressureCurve = PressureCurve.Linear,
        strength: Float = PressureStrength.DEFAULT,
        progress: (Int, Int) -> Unit = { _, _ -> },
        cancelled: () -> Boolean = { false },
    ): Int {
        val base = safeName(title)
        val src = sourcePdf(files, state)
        val written = ArrayList<File>()
        try {
            folder.mkdirs()
            val renderer = src?.let { PDFRenderer(it) }
            state.pages.forEachIndexed { i, page ->
                if (cancelled()) throw kotlinx.coroutines.CancellationException("Export cancelled")
                val w = app.anotelly.core.model.PageSizes.pictureWidth(page.width, page.height, PNG_SCALE)
                val idx = page.pdfPageIndex
                val bg = if (idx != null) {
                    try {
                        PdfFiles.render(checkNotNull(src), checkNotNull(renderer), idx, w)
                    } catch (e: IOException) {
                        throw IOException("Page ${i + 1} could not be rendered from its original PDF. Restore the PDF and try again.", e)
                    }
                } else {
                    PageImages.customPaper(state, page)
                }
                val img = PageImages.render(page, app.anotelly.core.model.PaintOrder.of(state.visibleStrokes(page.id)), w, bg, curve, strength, state.drawnElements(page.id)) { state.asset(it)?.bytes }
                val file = unique(File(folder, "%s-p%03d.png".format(base, i + 1)))
                atomically(file) { ImageIO.write(img, "png", it) }
                written += file
                state.evict(page.id)
                progress(i + 1, state.pages.size)
            }
        } catch (e: Exception) {
            // Only remove this export's files; never remove an earlier export or an unrelated file.
            for (file in written) {
                try {
                    Files.deleteIfExists(file.toPath())
                } catch (cleanup: IOException) {
                    e.addSuppressed(cleanup)
                }
            }
            throw e
        } finally {
            src?.close()
        }
        return state.pages.size
    }

    /** Writes the native notebook file. Store thread. */
    fun exportArchive(files: AppFiles, store: NoteStore, notebookId: String, target: File) =
        atomically(target) { out -> NotebookArchive.write(store, notebookId, { pdfStream(files, notebookId) }, out) }

    /** Backs up every notebook. Store thread. Returns the notebook count. */
    fun backup(files: AppFiles, store: NoteStore, target: File): Int {
        var n = 0
        atomically(target) { out -> n = Backup.write(store, { pdfStream(files, it) }, out) }
        return n
    }

    /** Restores a backup. Store thread. */
    fun restore(files: AppFiles, store: NoteStore, source: File): Backup.Result =
        source.inputStream().buffered().use { input ->
            app.anotelly.core.storage.RestorePlan.inspect(store, input, files.home).use {
                it.applyFiles(store, emptyMap(), false, files::pdfFor)
            }
        }

    /** Imports one notebook file (as a copy if it already exists). Store thread. Returns its id. */
    fun importArchive(files: AppFiles, store: NoteStore, source: File): String =
        source.inputStream().buffered().use {
            NotebookArchive.import(store, it, asCopyWhenExists = true) { id, b -> files.pdfFor(id).writeWhole(b) }
        }

    fun safeName(title: String): String =
        title.replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), "_").trim().trimEnd('.').ifEmpty { "notebook" }.take(80)

    /** An export must not silently substitute blank paper for a referenced PDF page. */
    private fun sourcePdf(files: AppFiles, state: NotebookState): PDDocument? {
        val pages = state.pages
        if (pages.none { it.pdfPageIndex != null }) return null
        val file = files.pdfFor(state.meta.id)
        if (state.meta.pdf == null || !file.isFile) {
            throw IOException("The original PDF is missing or inaccessible. Restore it before exporting these pages.")
        }
        val src = try {
            PdfFiles.open(file)
        } catch (e: IOException) {
            throw IOException("The original PDF could not be read. Restore it before exporting these pages.", e)
        }
        try {
            val count = src.numberOfPages
            for (page in pages) {
                val index = page.pdfPageIndex
                if (index != null && index !in 0 until count) {
                    throw IOException("The original PDF is missing a source page needed for this export. Restore it before exporting these pages.")
                }
            }
            return src
        } catch (e: Exception) {
            try {
                src.close()
            } catch (cleanup: IOException) {
                e.addSuppressed(cleanup)
            }
            throw e
        }
    }

    private fun pdfStream(files: AppFiles, id: String): InputStream? = files.pdfFor(id).takeIf { it.exists() }?.inputStream()

    /** A name in [f]'s folder that does not exist yet: `a.png`, `a (2).png`, … */
    private fun unique(f: File): File {
        if (!f.exists()) return f
        val dot = f.name.lastIndexOf('.')
        val stem = if (dot > 0) f.name.substring(0, dot) else f.name
        val ext = if (dot > 0) f.name.substring(dot) else ""
        var n = 2
        while (true) {
            val c = File(f.parentFile, "$stem ($n)$ext")
            if (!c.exists()) return c
            n++
        }
    }

    private inline fun atomically(target: File, write: (OutputStream) -> Unit) {
        val dir = target.absoluteFile.parentFile.also { it.mkdirs() }
        val tmp = File.createTempFile(".anotelly-", ".part", dir)
        try {
            tmp.outputStream().buffered().use(write)
            Files.move(tmp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
        } catch (e: Throwable) {
            tmp.delete()
            throw e
        }
    }
}

/** Glyph outlines as PDF paths (PDF has no quadratic curves, so they become cubics). */
private class PdfPathSink(private val cs: PDPageContentStream) : app.anotelly.core.model.format.PathSink {
    private var x0 = 0f
    private var y0 = 0f
    override fun move(x: Float, y: Float) { cs.moveTo(x, y); x0 = x; y0 = y }
    override fun line(x: Float, y: Float) { cs.lineTo(x, y); x0 = x; y0 = y }
    override fun quad(cx: Float, cy: Float, x: Float, y: Float) =
        cubic(x0 + (cx - x0) * 2 / 3, y0 + (cy - y0) * 2 / 3, x + (cx - x) * 2 / 3, y + (cy - y) * 2 / 3, x, y)
    override fun cubic(c1x: Float, c1y: Float, c2x: Float, c2y: Float, x: Float, y: Float) { cs.curveTo(c1x, c1y, c2x, c2y, x, y); x0 = x; y0 = y }
    override fun close() = cs.closePath()
}
