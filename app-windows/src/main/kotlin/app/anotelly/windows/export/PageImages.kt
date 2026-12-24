package app.anotelly.windows.export

import app.anotelly.core.model.format.walk
import app.anotelly.core.ink.PressureCurve
import app.anotelly.core.ink.PressureStrength
import app.anotelly.core.ink.StrokeOutline
import app.anotelly.core.model.PageInfo
import app.anotelly.core.model.PaperTint
import app.anotelly.core.model.Stroke
import app.anotelly.core.model.Template
import app.anotelly.core.ui.TemplateMetrics
import app.anotelly.windows.canvas.StrokePaths
import java.awt.BasicStroke
import java.awt.Color
import java.awt.Graphics2D
import java.awt.RenderingHints
import java.awt.geom.Ellipse2D
import java.awt.geom.Line2D
import java.awt.geom.Path2D
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import javax.imageio.ImageIO

/**
 * Draws pages with Java2D only, so it runs on any thread: library covers and PNG export. Same
 * look as Android's PageRenderer: white paper, the template, an optional PDF page image and
 * strokes from the shared [StrokeOutline].
 */
object PageImages {
    private val RULE = Color(0xC9, 0xD6, 0xE8)
    private val DOT = Color(0xB4, 0xB9, 0xC2)

    /** Renders [page] [widthPx] wide. [background] is the PDF page image (any size), or null. */
    fun render(
        page: PageInfo,
        strokes: List<Stroke>,
        widthPx: Int,
        background: BufferedImage?,
        curve: PressureCurve = PressureCurve.Linear,
        strength: Float = PressureStrength.DEFAULT,
        elements: List<app.anotelly.core.model.PageElement> = emptyList(),
        asset: (String) -> ByteArray? = { null },
    ): BufferedImage {
        val scale = widthPx / page.width
        val h = (page.height * scale).toInt().coerceAtLeast(1)
        val img = BufferedImage(widthPx, h, BufferedImage.TYPE_INT_RGB)
        val g = img.createGraphics()
        try {
            draw(g, page, strokes, scale, background, curve, strength, elements, asset)
        } finally {
            g.dispose()
        }
        return img
    }

    /** Draws [page] at [scale] px per page unit with its top-left corner at the origin. */
    fun draw(
        g: Graphics2D,
        page: PageInfo,
        strokes: List<Stroke>,
        scale: Float,
        background: BufferedImage?,
        curve: PressureCurve,
        strength: Float = PressureStrength.DEFAULT,
        elements: List<app.anotelly.core.model.PageElement> = emptyList(),
        asset: (String) -> ByteArray? = { null },
        /** False: no white paper, PDF image or template (a selection picture on a transparent background). */
        paper: Boolean = true,
    ) {
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
        g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY)
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR)
        g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE)
        val wPx = (page.width * scale).toInt()
        val hPx = (page.height * scale).toInt()
        g.clipRect(0, 0, wPx, hPx)
        if (paper) {
            g.color = page.paper?.let { Color(it) } ?: Color.WHITE
            g.fillRect(0, 0, wPx, hPx)
            if (background != null) g.drawImage(background, 0, 0, wPx, hPx, null)
        }
        val t = g.transform
        g.scale(scale.toDouble(), scale.toDouble())
        if (paper) drawTemplate(g, page)
        drawElements(g, elements.filter { it.over != true }, asset)
        val path = Path2D.Float()
        for (s in strokes) {
            if (app.anotelly.core.model.BrushIds.isStamp(s.brush.brushId)) {
                drawStamp(g, s, scale)
                continue
            }
            val poly = StrokeOutline.polygon(s, curve, strength)
            if (poly.size < 6) continue
            path.reset()
            path.moveTo(poly[0], poly[1])
            var i = 2
            while (i < poly.size) {
                path.lineTo(poly[i], poly[i + 1])
                i += 2
            }
            path.closePath()
            val argb = StrokePaths.colorFor(s.brush)
            val marks = app.anotelly.core.ink.BrushMarks.marks(s, curve, strength)
            if (marks == null) {
                g.color = Color(argb, true)
                g.fill(path)
                continue
            }
            // Brush and pencil: translucent base plus pressure-shaded strands (as on screen).
            fun withAlpha(a: Float) = Color((((argb ushr 24) * a).toInt().coerceIn(0, 255) shl 24) or (argb and 0xFFFFFF), true)
            g.color = withAlpha(marks.baseAlpha)
            g.fill(path)
            val old = g.stroke
            for (r in marks.runs) {
                val line = Path2D.Float()
                line.moveTo(r.points[0], r.points[1])
                var k = 2
                while (k < r.points.size) { line.lineTo(r.points[k], r.points[k + 1]); k += 2 }
                g.stroke = BasicStroke(r.width, BasicStroke.CAP_BUTT, BasicStroke.JOIN_ROUND)
                g.color = withAlpha(r.alpha)
                g.draw(line)
            }
            g.stroke = old
        }
        // Elements placed "in front of ink".
        drawElements(g, elements.filter { it.over == true }, asset)
        g.transform = t
    }

    /**
     * A stamp-brush stroke through the shared rasteriser at [scale] px per page unit (the same
     * pixels as the screen at that zoom), drawn under [g]'s page transform.
     */
    fun drawStamp(g: Graphics2D, s: Stroke, scale: Float) {
        val px = app.anotelly.core.ink.stamp.StampStrokes.rasterize(app.anotelly.core.ink.stamp.StampStrokes.prepare(s), scale) ?: return
        val img = stampImage(px)
        val r = px.pageRect
        g.drawImage(img, java.awt.geom.AffineTransform(r.width.toDouble() / px.width, 0.0, 0.0, r.height.toDouble() / px.height, r.left.toDouble(), r.top.toDouble()), null)
    }

    /** Premultiplied ARGB pixels as a Java2D image. */
    fun stampImage(px: app.anotelly.core.ink.stamp.StampStrokes.Pixels): BufferedImage {
        val img = BufferedImage(px.width, px.height, BufferedImage.TYPE_INT_ARGB_PRE)
        img.raster.setDataElements(0, 0, px.width, px.height, px.argb)
        return img
    }

    private fun drawTemplate(g: Graphics2D, page: PageInfo) {
        val rule = page.paper?.let { Color(PaperTint.rule(it)) } ?: RULE
        g.color = rule
        g.stroke = BasicStroke(0.6f)
        when (page.template) {
            Template.Blank, Template.Custom -> Unit
            Template.Cornell, Template.Planner, Template.Music, Template.Graph,
        Template.Checklist, Template.Isometric, Template.Meeting,
        Template.Narrow, Template.Practice, Template.Hexagon, Template.Daily, Template.Habit, Template.Storyboard -> {
                val shapes = app.anotelly.core.model.TemplateGeometry.shapes(page.template, page.width, page.height) ?: return
                fun lines(v: FloatArray) { var i = 0; while (i < v.size) { g.draw(Line2D.Float(v[i], v[i + 1], v[i + 2], v[i + 3])); i += 4 } }
                g.color = Color(rule.red, rule.green, rule.blue, 140)
                lines(shapes.minor)
                g.color = rule
                lines(shapes.major)
            }
            Template.Lined -> {
                var y = TemplateMetrics.TOP_MARGIN
                while (y <= page.height) {
                    g.draw(Line2D.Float(0f, y, page.width, y))
                    y += TemplateMetrics.LINE_SPACING
                }
            }
            Template.Grid -> {
                val s = TemplateMetrics.GRID_SPACING
                var y = 0f
                while (y <= page.height) { g.draw(Line2D.Float(0f, y, page.width, y)); y += s }
                var x = 0f
                while (x <= page.width) { g.draw(Line2D.Float(x, 0f, x, page.height)); x += s }
            }
            Template.Dotted -> {
                g.color = page.paper?.let { Color(PaperTint.dot(it)) } ?: DOT
                val s = TemplateMetrics.DOT_SPACING
                val r = 1.1f
                var y = s
                while (y < page.height) {
                    var x = s
                    while (x < page.width) {
                        g.fill(Ellipse2D.Float(x - r, y - r, 2 * r, 2 * r))
                        x += s
                    }
                    y += s
                }
            }
        }
    }

    /** Text, images and stickers under the ink, as on screen (tape and hidden areas are not exported). */
    fun drawElements(g: Graphics2D, elements: List<app.anotelly.core.model.PageElement>, asset: (String) -> ByteArray?) {
        for (e in elements) {
            val saved = g.transform
            g.rotate(e.rotation.toDouble(), e.centerX.toDouble(), e.centerY.toDouble())
            if ((e.type == app.anotelly.core.model.ElementKind.Image || e.type == app.anotelly.core.model.ElementKind.Sticker) && (e.flipX == true || e.flipY == true)) {
                g.translate(e.centerX.toDouble(), e.centerY.toDouble())
                g.scale(if (e.flipX == true) -1.0 else 1.0, if (e.flipY == true) -1.0 else 1.0)
                g.translate(-e.centerX.toDouble(), -e.centerY.toDouble())
            }
            when (e.type) {
                app.anotelly.core.model.ElementKind.Image -> {
                    val img = e.assetId?.let(asset)?.let { runCatching { ImageIO.read(java.io.ByteArrayInputStream(it)) }.getOrNull() }
                    if (img != null) {
                        g.drawImage(img, java.awt.geom.AffineTransform(e.w.toDouble() / img.width, 0.0, 0.0, e.h.toDouble() / img.height, e.x.toDouble(), e.y.toDouble()), null)
                    }
                }
                app.anotelly.core.model.ElementKind.Sticker -> {
                    val st = app.anotelly.core.model.Stickers.get(e.name)
                    if (st != null) for (layer in st.layers) {
                        val p = Path2D.Float()
                        val pts = layer.points
                        p.moveTo(e.x + pts[0] * e.w, e.y + pts[1] * e.h)
                        var i = 2
                        while (i < pts.size) { p.lineTo(e.x + pts[i] * e.w, e.y + pts[i + 1] * e.h); i += 2 }
                        p.closePath()
                        g.color = if (layer.light) Color.WHITE else Color(e.color, true)
                        g.fill(p)
                    }
                }
                app.anotelly.core.model.ElementKind.InkText -> {
                    val outline = e.outlineAsset?.let(asset)?.let { app.anotelly.core.model.format.OutlineCodec.decode(it) }
                    if (outline != null) {
                        val p = Path2D.Float(Path2D.WIND_NON_ZERO)
                        outline.walk(e.x, e.y, e.w, e.h, object : app.anotelly.core.model.format.PathSink {
                            override fun move(x: Float, y: Float) = p.moveTo(x, y)
                            override fun line(x: Float, y: Float) = p.lineTo(x, y)
                            override fun quad(cx: Float, cy: Float, x: Float, y: Float) = p.quadTo(cx, cy, x, y)
                            override fun cubic(c1x: Float, c1y: Float, c2x: Float, c2y: Float, x: Float, y: Float) = p.curveTo(c1x, c1y, c2x, c2y, x, y)
                            override fun close() = p.closePath()
                        })
                        g.color = Color(e.color, true)
                        g.fill(p)
                    }
                }
                app.anotelly.core.model.ElementKind.Text -> {
                    val family = when (e.family) { "serif", "hand" -> java.awt.Font.SERIF; "mono" -> java.awt.Font.MONOSPACED; else -> java.awt.Font.SANS_SERIF }
                    val style = (if (e.bold == true) java.awt.Font.BOLD else 0) or (if (e.italic == true || e.family == "hand") java.awt.Font.ITALIC else 0)
                    g.font = java.awt.Font(family, style, 12).deriveFont(e.fontSize ?: 14f)
                    val fm = g.fontMetrics
                    if ((e.fill ?: 0) != 0) {
                        g.color = Color(e.fill!!, true)
                        g.fill(java.awt.geom.RoundRectangle2D.Float(e.x, e.y, e.w, e.h, 8f, 8f))
                    }
                    g.color = Color(e.color, true)
                    val pad = app.anotelly.core.model.TextLines.padding(e)
                    val lh = app.anotelly.core.model.TextLines.lineHeight(e)
                    val plain = g.font
                    fun fontOf(r: app.anotelly.core.model.TextSpans.Run) = plain.deriveFont((if (r.bold) java.awt.Font.BOLD else 0) or (if (r.italic || e.family == "hand") java.awt.Font.ITALIC else 0))
                    val words = app.anotelly.core.model.TextSpans.words(e)
                    val range: ((Int, Int) -> Float)? = if (e.spans.isNullOrEmpty()) null else { a, b -> app.anotelly.core.model.TextSpans.runs(e, a, b, words).fold(0f) { sum, r -> sum + fontOf(r).getStringBounds(r.text, g.fontRenderContext).width.toFloat() } }
                    val rows = app.anotelly.core.model.TextLines.layout(e, range) { fm.getStringBounds(it, g).width.toFloat() }
                    for ((i, row) in rows.withIndex()) {
                        val baseline = e.y + pad + i * lh + (e.fontSize ?: 14f) * 0.93f
                        row.marker?.let { g.drawString(it, e.x + pad, baseline) }
                        if (e.list == app.anotelly.core.model.Checklist.LIST && row.first) drawCheckBox(g, app.anotelly.core.model.TextLines.checkBox(e, i), e, row.done)
                        if (row.text.isEmpty()) continue
                        val left = e.x + pad + app.anotelly.core.model.TextLines.alignOffset(e, row)
                        g.color = Color(if (row.done) app.anotelly.core.model.TextLines.doneColor(e.color) else e.color, true)
                        if (range == null) g.drawString(row.text, left, baseline) else {
                            var x = left; val ink = g.color
                            for (r in app.anotelly.core.model.TextSpans.runs(e, row.from, row.from + row.text.length, words)) {
                                g.font = fontOf(r); g.color = Color(if (row.done) app.anotelly.core.model.TextLines.doneColor(r.color) else r.color, true); g.drawString(r.text, x, baseline); val w = range(r.from, r.to)
                                if (r.underline) g.fill(java.awt.geom.Rectangle2D.Float(x, baseline + 1.5f, w, maxOf(0.6f, (e.fontSize ?: 14f) / 14f)))
                                x += w
                            }
                            g.font = plain; g.color = ink
                        }
                        if (row.done) g.fill(java.awt.geom.Rectangle2D.Float(left, e.y + pad + i * lh + app.anotelly.core.model.TextLines.strikeAt(e), row.width, maxOf(0.6f, (e.fontSize ?: 14f) / 14f)))
                        if (e.underline == true && range == null) g.fill(java.awt.geom.Rectangle2D.Float(left, baseline + 1.5f, row.width, maxOf(0.6f, (e.fontSize ?: 14f) / 14f)))
                    }
                }
                app.anotelly.core.model.ElementKind.Shape -> {
                    val width = app.anotelly.core.model.ShapeGeometry.strokeWidth(e)
                    val dash = app.anotelly.core.model.ShapeGeometry.dashPattern(e)
                    for ((i, poly) in app.anotelly.core.model.ShapeGeometry.outline(e).withIndex()) {
                        val pts = poly.points
                        if (pts.size < 4) continue
                        val p = Path2D.Float()
                        p.moveTo(pts[0], pts[1])
                        var k = 2
                        while (k < pts.size) { p.lineTo(pts[k], pts[k + 1]); k += 2 }
                        if (poly.closed) p.closePath()
                        if (i == 0 && app.anotelly.core.model.ShapeGeometry.filled(e)) { g.color = Color(e.fill!!, true); g.fill(p) }
                        g.color = Color(e.color, true)
                        g.stroke = java.awt.BasicStroke(width, java.awt.BasicStroke.CAP_ROUND, java.awt.BasicStroke.JOIN_ROUND, 10f, if (i == 0) dash else null, 0f)
                        g.draw(p)
                    }
                    g.stroke = java.awt.BasicStroke(1f)
                }
                app.anotelly.core.model.ElementKind.Table, app.anotelly.core.model.ElementKind.Graph -> drawMarks(g, e)
                else -> Unit
            }
            g.transform = saved
        }
    }

    /** A table or graph, from the marks all drawers share. */
    private fun drawMarks(g: Graphics2D, e: app.anotelly.core.model.PageElement) {
        fun font(size: Float, bold: Boolean) = java.awt.Font(java.awt.Font.SANS_SERIF, if (bold) java.awt.Font.BOLD else 0, 12).deriveFont(size)
        val marks = app.anotelly.core.model.DrawnElement.marks(e) { t, size, bold -> font(size, bold).getStringBounds(t, g.fontRenderContext).width.toFloat() }
        for (m in marks) when (m) {
            is app.anotelly.core.model.Mark.Fill -> { g.color = Color(m.color, true); g.fill(java.awt.geom.Rectangle2D.Float(m.x, m.y, m.w, m.h)) }
            is app.anotelly.core.model.Mark.Dot -> {
                val c = Ellipse2D.Float(m.x - m.r, m.y - m.r, 2 * m.r, 2 * m.r)
                g.color = Color(m.color, true); g.fill(c); g.color = Color(m.ring, true); g.stroke = BasicStroke(m.r * 0.45f); g.draw(c)
            }
            is app.anotelly.core.model.Mark.Words -> { g.font = font(m.size, m.bold); g.color = Color(m.color, true); g.drawString(m.text, m.x, m.y + m.size * 0.93f) }
            is app.anotelly.core.model.Mark.Line -> {
                val p = Path2D.Float(); p.moveTo(m.points[0], m.points[1]); for (i in 2 until m.points.size step 2) p.lineTo(m.points[i], m.points[i + 1])
                g.color = Color(m.color, true); g.stroke = BasicStroke(m.width, BasicStroke.CAP_BUTT, BasicStroke.JOIN_ROUND); g.draw(p)
            }
        }
        g.stroke = BasicStroke(1f)
    }

    /** The imported paper image of a custom page; null for other pages. */
    fun customPaper(state: app.anotelly.core.model.NotebookState, page: app.anotelly.core.model.PageInfo): BufferedImage? {
        if (page.template != Template.Custom) return null
        val a = page.background?.let { state.asset(it) } ?: return null
        return runCatching { ImageIO.read(java.io.ByteArrayInputStream(a.bytes)) }.getOrNull()
    }

    fun png(img: BufferedImage): ByteArray =
        ByteArrayOutputStream().also { ImageIO.write(img, "png", it) }.toByteArray()
}

/** A to-do box: an outline, or filled with a tick (the same shape as on the page). */
private fun drawCheckBox(g: java.awt.Graphics2D, at: app.anotelly.core.model.Rect, e: app.anotelly.core.model.PageElement, done: Boolean) {
    val line = at.width / 9f
    val round = at.width * 0.4f
    val m = if (done) 0f else line / 2
    val box = java.awt.geom.RoundRectangle2D.Float(e.x + at.left + m, e.y + at.top + m, at.width - 2 * m, at.height - 2 * m, round, round)
    g.color = Color(if (done) app.anotelly.core.model.TextLines.doneColor(e.color) else e.color, true)
    val before = g.stroke
    if (!done) {
        g.stroke = java.awt.BasicStroke(line)
        g.draw(box)
    } else {
        g.fill(box)
        val t = app.anotelly.core.model.TextLines.tick(at)
        g.color = if (app.anotelly.core.ui.design.prefersDarkOn(e.color)) Color.BLACK else Color.WHITE
        g.stroke = java.awt.BasicStroke(line * 1.4f, java.awt.BasicStroke.CAP_ROUND, java.awt.BasicStroke.JOIN_ROUND)
        g.draw(Path2D.Float().apply { moveTo(e.x + t[0], e.y + t[1]); lineTo(e.x + t[2], e.y + t[3]); lineTo(e.x + t[4], e.y + t[5]) })
    }
    g.stroke = before
}
