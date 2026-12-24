package app.anotelly.android.export

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import app.anotelly.android.ink.VectorStroke
import app.anotelly.android.ink.drawStampExport
import app.anotelly.core.model.BrushIds
import app.anotelly.core.model.format.walk
import app.anotelly.core.model.PageInfo
import app.anotelly.core.model.PaperTint
import app.anotelly.core.model.Stroke
import android.graphics.BitmapFactory
import android.text.StaticLayout
import android.text.TextPaint
import app.anotelly.core.model.ElementKind
import app.anotelly.core.model.NotebookState
import app.anotelly.core.model.PageElement
import app.anotelly.core.model.Stickers
import app.anotelly.core.model.Template
import app.anotelly.core.model.TemplateGeometry
import app.anotelly.core.ui.TemplateMetrics
import java.io.ByteArrayOutputStream

/**
 * Draws a page with android.graphics only (no Jetpack Ink), so it works on any thread and
 * on a PdfDocument canvas, where pen strokes stay vector paths ([VectorStroke]). Textured
 * brushes are images from the shared stamp raster.
 */
object PageRenderer {
    private const val RULE = 0xFFC9D6E8.toInt()
    private const val DOT = 0xFFB4B9C2.toInt()

    /** Draws [page] at [scale] px per page unit with its top-left at the canvas origin. */
    fun draw(
        canvas: Canvas,
        page: PageInfo,
        strokes: List<Stroke>,
        scale: Float,
        pdfBackground: Bitmap?,
        elements: List<PageElement> = emptyList(),
        asset: (String) -> ByteArray? = { null },
        /** Resolution of textured-brush strokes, px per page unit (PDF pages need more than [scale]). */
        stampScale: Float = scale,
        /** False: no white paper, PDF image or template (a selection picture on a transparent background). */
        paper: Boolean = true,
    ) {
        canvas.save()
        canvas.clipRect(0f, 0f, page.width * scale, page.height * scale)
        canvas.scale(scale, scale)
        if (paper) {
            canvas.drawColor(page.paper?.let { PaperTint.paper(it) } ?: Color.WHITE)
            if (pdfBackground != null) {
                canvas.drawBitmap(pdfBackground, null, RectF(0f, 0f, page.width, page.height), Paint(Paint.FILTER_BITMAP_FLAG))
            }
            drawTemplate(canvas, page)
        }
        drawElements(canvas, elements.filter { it.over != true }, asset)
        val area = app.anotelly.core.model.Rect(0f, 0f, page.width, page.height)
        for (s in strokes) {
            // Textured brushes: the shared raster, as on screen. Everything else stays vector.
            if (BrushIds.isStamp(s.brush.brushId)) drawStampExport(canvas, s, stampScale, area)
            else VectorStroke.of(s)?.draw(canvas, scale)
        }
        // Elements placed "in front of ink".
        drawElements(canvas, elements.filter { it.over == true }, asset)
        canvas.restore()
    }

    private fun drawTemplate(canvas: Canvas, page: PageInfo) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = page.paper?.let { PaperTint.rule(it) } ?: RULE; strokeWidth = 0.6f }
        when (page.template) {
            Template.Blank, Template.Custom -> Unit
            Template.Cornell, Template.Planner, Template.Music, Template.Graph,
        Template.Checklist, Template.Isometric, Template.Meeting,
        Template.Narrow, Template.Practice, Template.Hexagon, Template.Daily, Template.Habit, Template.Storyboard -> {
                val shapes = TemplateGeometry.shapes(page.template, page.width, page.height) ?: return
                paint.alpha = 140
                canvas.drawLines(shapes.minor, paint)
                paint.alpha = 255
                canvas.drawLines(shapes.major, paint)
            }
            Template.Lined -> {
                var y = TemplateMetrics.TOP_MARGIN
                while (y <= page.height) { canvas.drawLine(0f, y, page.width, y, paint); y += TemplateMetrics.LINE_SPACING }
            }
            Template.Grid -> {
                val s = TemplateMetrics.GRID_SPACING
                var y = 0f
                while (y <= page.height) { canvas.drawLine(0f, y, page.width, y, paint); y += s }
                var x = 0f
                while (x <= page.width) { canvas.drawLine(x, 0f, x, page.height, paint); x += s }
            }
            Template.Dotted -> {
                paint.color = page.paper?.let { PaperTint.dot(it) } ?: DOT
                val s = TemplateMetrics.DOT_SPACING
                var y = s
                while (y < page.height) {
                    var x = s
                    while (x < page.width) { canvas.drawCircle(x, y, 1.1f, paint); x += s }
                    y += s
                }
            }
        }
    }

    /**
     * Text, images and stickers, under the ink as on screen. Tape and hidden areas are study
     * aids and are not exported.
     */
    private fun drawElements(canvas: Canvas, elements: List<PageElement>, asset: (String) -> ByteArray?) {
        for (e in elements) {
            canvas.save()
            canvas.rotate(Math.toDegrees(e.rotation.toDouble()).toFloat(), e.centerX, e.centerY)
            if ((e.type == ElementKind.Image || e.type == ElementKind.Sticker) && (e.flipX == true || e.flipY == true)) {
                canvas.scale(if (e.flipX == true) -1f else 1f, if (e.flipY == true) -1f else 1f, e.centerX, e.centerY)
            }
            when (e.type) {
                ElementKind.Image -> {
                    val bytes = e.assetId?.let(asset)
                    val bmp = bytes?.let { BitmapFactory.decodeByteArray(it, 0, it.size) }
                    if (bmp != null) {
                        canvas.drawBitmap(bmp, null, RectF(e.x, e.y, e.x + e.w, e.y + e.h), Paint(Paint.FILTER_BITMAP_FLAG))
                        bmp.recycle()
                    }
                }
                ElementKind.Sticker -> {
                    val st = Stickers.get(e.name)
                    if (st != null) {
                        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
                        for (layer in st.layers) {
                            val path = Path()
                            val pts = layer.points
                            path.moveTo(e.x + pts[0] * e.w, e.y + pts[1] * e.h)
                            var i = 2
                            while (i < pts.size) { path.lineTo(e.x + pts[i] * e.w, e.y + pts[i + 1] * e.h); i += 2 }
                            path.close()
                            paint.color = if (layer.light) Color.WHITE else e.color
                            canvas.drawPath(path, paint)
                        }
                    }
                }
                ElementKind.InkText -> {
                    val outline = e.outlineAsset?.let(asset)?.let { app.anotelly.core.model.format.OutlineCodec.decode(it) }
                    if (outline != null) {
                        val path = Path()
                        outline.walk(e.x, e.y, e.w, e.h, object : app.anotelly.core.model.format.PathSink {
                            override fun move(x: Float, y: Float) = path.moveTo(x, y)
                            override fun line(x: Float, y: Float) = path.lineTo(x, y)
                            override fun quad(cx: Float, cy: Float, x: Float, y: Float) = path.quadTo(cx, cy, x, y)
                            override fun cubic(c1x: Float, c1y: Float, c2x: Float, c2y: Float, x: Float, y: Float) = path.cubicTo(c1x, c1y, c2x, c2y, x, y)
                            override fun close() = path.close()
                        })
                        canvas.drawPath(path, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = e.color })
                    }
                }
                ElementKind.Text -> {
                    val tp = textPaint(e)
                    val range = rangeOf(e, tp)
                    if ((e.fill ?: 0) != 0) canvas.drawRoundRect(RectF(e.x, e.y, e.x + e.w, e.y + e.h), 4f, 4f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = e.fill!! })
                    val pad = app.anotelly.core.model.TextLines.padding(e)
                    val lh = app.anotelly.core.model.TextLines.lineHeight(e)
                    val rows = app.anotelly.core.model.TextLines.layout(e, range) { tp.measureText(it) }
                    for ((i, row) in rows.withIndex()) {
                        val top = e.y + pad + i * lh
                        val baseline = top + (e.fontSize ?: 14f) * 0.93f
                        row.marker?.let { canvas.drawText(it, e.x + pad, baseline, tp) }
                        if (e.list == app.anotelly.core.model.Checklist.LIST && row.first) drawCheckBox(canvas, app.anotelly.core.model.TextLines.checkBox(e, i), e, row.done)
                        if (row.text.isEmpty()) continue
                        val left = e.x + pad + app.anotelly.core.model.TextLines.alignOffset(e, row)
                        tp.color = if (row.done) app.anotelly.core.model.TextLines.doneColor(e.color) else e.color
                        if (range == null) canvas.drawText(row.text, left, baseline, tp) else {
                            var x = left; val ink = tp.color
                            for (r in app.anotelly.core.model.TextSpans.runs(e, row.from, row.from + row.text.length)) {
                                val w = range(r.from, r.to); tp.typeface = face(e, r.bold, r.italic); tp.color = if (row.done) app.anotelly.core.model.TextLines.doneColor(r.color) else r.color
                                canvas.drawText(r.text, x, baseline, tp)
                                if (r.underline) canvas.drawRect(x, baseline + 1.5f, x + w, baseline + 1.5f + (e.fontSize ?: 14f) / 14f, tp)
                                x += w
                            }
                            tp.typeface = face(e, e.bold == true, e.italic == true); tp.color = ink
                        }
                        if (row.done) (top + app.anotelly.core.model.TextLines.strikeAt(e)).let { y -> canvas.drawRect(left, y, left + row.width, y + (e.fontSize ?: 14f) / 14f, tp) }
                        if (e.underline == true && range == null) canvas.drawRect(left, baseline + 1.5f, left + row.width, baseline + 1.5f + (e.fontSize ?: 14f) / 14f, tp)
                    }
                }
                ElementKind.Shape -> drawShape(canvas, e)
                ElementKind.Table, ElementKind.Graph -> drawMarks(canvas, e)
                else -> Unit
            }
            canvas.restore()
        }
    }

    private fun face(e: PageElement, bold: Boolean, italic: Boolean): android.graphics.Typeface {
        val base = when (e.family) {
            "serif" -> android.graphics.Typeface.SERIF
            "mono" -> android.graphics.Typeface.MONOSPACE
            "hand" -> android.graphics.Typeface.create("cursive", android.graphics.Typeface.NORMAL)
            else -> android.graphics.Typeface.SANS_SERIF
        }
        return android.graphics.Typeface.create(base, when {
            bold && italic -> android.graphics.Typeface.BOLD_ITALIC
            bold -> android.graphics.Typeface.BOLD
            italic -> android.graphics.Typeface.ITALIC
            else -> android.graphics.Typeface.NORMAL
        })
    }

    private fun textPaint(e: PageElement) = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = e.color; textSize = e.fontSize ?: 14f; typeface = face(e, e.bold == true, e.italic == true) }

    /** Measures letters of a box whose words have looks of their own; null for a plain box. Leaves [tp] in the box's look. */
    private fun rangeOf(e: PageElement, tp: TextPaint): ((Int, Int) -> Float)? {
        if (e.spans.isNullOrEmpty()) return null
        val words = app.anotelly.core.model.TextSpans.words(e); val own = TextPaint(tp)
        return { a, b -> app.anotelly.core.model.TextSpans.runs(e, a, b, words).fold(0f) { sum, r -> own.typeface = face(e, r.bold, r.italic); sum + own.measureText(r.text) } }
    }

    /** Where the linked words of [e] are, for the links of an exported PDF. */
    fun wordLinks(e: PageElement): List<Pair<app.anotelly.core.model.Rect, String>> {
        val tp = textPaint(e); val range = rangeOf(e, tp) ?: return emptyList()
        return app.anotelly.core.model.TextSpans.links(e, app.anotelly.core.model.TextLines.layout(e, range) { tp.measureText(it) }, range)
    }

    /** A table or graph, from the marks all drawers share. */
    private fun drawMarks(canvas: Canvas, e: PageElement) {
        val tp = TextPaint(Paint.ANTI_ALIAS_FLAG)
        fun font(size: Float, bold: Boolean) { tp.textSize = size; tp.typeface = android.graphics.Typeface.create(android.graphics.Typeface.SANS_SERIF, if (bold) android.graphics.Typeface.BOLD else android.graphics.Typeface.NORMAL) }
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeJoin = Paint.Join.ROUND }
        for (m in app.anotelly.core.model.DrawnElement.marks(e) { t, size, bold -> font(size, bold); tp.measureText(t) }) when (m) {
            is app.anotelly.core.model.Mark.Fill -> { p.style = Paint.Style.FILL; p.color = m.color; canvas.drawRect(m.x, m.y, m.x + m.w, m.y + m.h, p) }
            is app.anotelly.core.model.Mark.Dot -> {
                p.style = Paint.Style.FILL; p.color = m.color; canvas.drawCircle(m.x, m.y, m.r, p)
                p.style = Paint.Style.STROKE; p.color = m.ring; p.strokeWidth = m.r * 0.45f; canvas.drawCircle(m.x, m.y, m.r, p)
            }
            is app.anotelly.core.model.Mark.Words -> { font(m.size, m.bold); tp.color = m.color; canvas.drawText(m.text, m.x, m.y + m.size * 0.93f, tp) }
            is app.anotelly.core.model.Mark.Line -> {
                p.style = Paint.Style.STROKE; p.color = m.color; p.strokeWidth = m.width
                canvas.drawPath(Path().apply { moveTo(m.points[0], m.points[1]); for (i in 2 until m.points.size step 2) lineTo(m.points[i], m.points[i + 1]) }, p)
            }
        }
    }

    /** A to-do box: an outline, or filled with a tick. */
    private fun drawCheckBox(canvas: Canvas, at: app.anotelly.core.model.Rect, e: PageElement, done: Boolean) {
        val line = at.width / 9f
        val r = at.width / 5f
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = if (done) app.anotelly.core.model.TextLines.doneColor(e.color) else e.color; strokeWidth = line; style = if (done) Paint.Style.FILL else Paint.Style.STROKE }
        val m = if (done) 0f else line / 2
        canvas.drawRoundRect(RectF(e.x + at.left + m, e.y + at.top + m, e.x + at.right - m, e.y + at.bottom - m), r, r, p)
        if (!done) return
        val t = app.anotelly.core.model.TextLines.tick(at)
        val path = Path().apply { moveTo(e.x + t[0], e.y + t[1]); lineTo(e.x + t[2], e.y + t[3]); lineTo(e.x + t[4], e.y + t[5]) }
        canvas.drawPath(path, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (app.anotelly.core.ui.design.prefersDarkOn(e.color)) Color.BLACK else Color.WHITE
            style = Paint.Style.STROKE; strokeWidth = line * 1.4f; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
        })
    }

    /** A shape: fill, then the outline in the element's colour, width and line style; arrow heads stay solid. */
    private fun drawShape(canvas: Canvas, e: PageElement) {
        val width = app.anotelly.core.model.ShapeGeometry.strokeWidth(e)
        val dash = app.anotelly.core.model.ShapeGeometry.dashPattern(e)
        for ((i, poly) in app.anotelly.core.model.ShapeGeometry.outline(e).withIndex()) {
            val pts = poly.points
            if (pts.size < 4) continue
            val path = Path()
            path.moveTo(pts[0], pts[1])
            var k = 2
            while (k < pts.size) { path.lineTo(pts[k], pts[k + 1]); k += 2 }
            if (poly.closed) path.close()
            if (i == 0 && app.anotelly.core.model.ShapeGeometry.filled(e)) {
                canvas.drawPath(path, Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL; color = e.fill!! })
            }
            canvas.drawPath(path, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE; color = e.color; strokeWidth = width
                strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
                if (i == 0 && dash != null) pathEffect = android.graphics.DashPathEffect(dash, 0f)
            })
        }
    }

    /** The imported paper image of a custom page, decoded; null for other pages. */
    fun customPaper(state: NotebookState, page: PageInfo): Bitmap? {
        if (page.template != Template.Custom) return null
        val a = page.background?.let { state.asset(it) } ?: return null
        return android.graphics.BitmapFactory.decodeByteArray(a.bytes, 0, a.bytes.size)
    }

    /** Renders a page to a bitmap [widthPx] wide. */
    fun bitmap(
        page: PageInfo,
        strokes: List<Stroke>,
        widthPx: Int,
        pdfBackground: Bitmap?,
        elements: List<PageElement> = emptyList(),
        asset: (String) -> ByteArray? = { null },
    ): Bitmap {
        val scale = widthPx / page.width
        val h = (page.height * scale).toInt().coerceAtLeast(1)
        val bmp = Bitmap.createBitmap(widthPx, h, Bitmap.Config.ARGB_8888)
        draw(Canvas(bmp), page, strokes, scale, pdfBackground, elements, asset)
        return bmp
    }

    fun png(bmp: Bitmap): ByteArray =
        ByteArrayOutputStream().also { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
}
