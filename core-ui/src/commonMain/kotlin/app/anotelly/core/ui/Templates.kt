package app.anotelly.core.ui

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ImageShader
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.withTransform
import app.anotelly.core.model.PageSize
import app.anotelly.core.model.Template
import app.anotelly.core.model.TemplateGeometry
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.roundToInt

/** Template spacing in page units (points). */
object TemplateMetrics {
    const val LINE_SPACING = 28f
    const val TOP_MARGIN = 72f
    const val GRID_SPACING = 20f
    const val DOT_SPACING = 20f
    /** The margin line of lined paper in the Desk layout, as a part of the page width. */
    const val MARGIN_AT = 0.066f
}

/**
 * Draws a page template. The page occupies [pageWidth] x [pageHeight] page units and is drawn
 * at [originX], [originY] (screen px) with [scale] px per page unit. Only the part inside
 * the visible rows [visibleTop]..[visibleBottom] (screen px) is drawn.
 */
fun DrawScope.drawTemplate(
    template: Template,
    pageWidth: Float,
    pageHeight: Float,
    originX: Float,
    originY: Float,
    scale: Float,
    colors: PaperColors,
    visibleTop: Float = 0f,
    visibleBottom: Float = size.height,
) {
    val stroke = max(1f, 0.6f * scale)
    val right = originX + pageWidth * scale
    fun rowRange(start: Float, spacing: Float): IntRange {
        val first = max(0f, ceil(((visibleTop - originY) / scale - start) / spacing)).toInt()
        val last = floor(((visibleBottom - originY) / scale - start) / spacing).toInt()
        val maxRow = floor((pageHeight - start) / spacing).toInt()
        return first..minOf(last, maxRow)
    }
    when (template) {
        Template.Blank, Template.Custom -> Unit
        Template.Cornell, Template.Planner, Template.Music, Template.Graph,
        Template.Checklist, Template.Isometric, Template.Meeting,
        Template.Narrow, Template.Practice, Template.Hexagon, Template.Daily, Template.Habit, Template.Storyboard -> {
            val shapes = TemplateGeometry.shapes(template, pageWidth, pageHeight) ?: return
            fun lines(v: FloatArray, color: androidx.compose.ui.graphics.Color, width: Float) {
                var i = 0
                while (i < v.size) {
                    val y0 = originY + v[i + 1] * scale
                    val y1 = originY + v[i + 3] * scale
                    if (maxOf(y0, y1) >= visibleTop && minOf(y0, y1) <= visibleBottom) {
                        drawLine(color, Offset(originX + v[i] * scale, y0), Offset(originX + v[i + 2] * scale, y1), width)
                    }
                    i += 4
                }
            }
            lines(shapes.minor, colors.rule.copy(alpha = colors.rule.alpha * 0.55f), stroke)
            lines(shapes.major, colors.rule, if (template == Template.Graph || template == Template.Hexagon) stroke else max(1f, 0.9f * scale))
        }
        Template.Lined -> {
            if (colors.margin.alpha > 0f) {
                val x = originX + pageWidth * TemplateMetrics.MARGIN_AT * scale
                val top = max(originY, visibleTop)
                val bottom = minOf(originY + pageHeight * scale, visibleBottom)
                if (bottom > top) drawLine(colors.margin, Offset(x, top), Offset(x, bottom), max(1f, 1.4f * scale))
            }
            for (i in rowRange(TemplateMetrics.TOP_MARGIN, TemplateMetrics.LINE_SPACING)) {
                val y = originY + (TemplateMetrics.TOP_MARGIN + i * TemplateMetrics.LINE_SPACING) * scale
                drawLine(colors.rule, Offset(originX, y), Offset(right, y), stroke)
            }
        }
        Template.Grid -> {
            // A whiteboard seen from far away: fewer lines, so they do not turn into a grey sheet.
            val s = TemplateMetrics.GRID_SPACING * sparser(pageWidth, TemplateMetrics.GRID_SPACING * scale)
            for (i in rowRange(0f, s)) {
                val y = originY + i * s * scale
                drawLine(colors.rule, Offset(originX, y), Offset(right, y), stroke)
            }
            val top = max(originY, visibleTop)
            val bottom = minOf(originY + pageHeight * scale, visibleBottom)
            if (bottom > top) {
                var x = 0f
                while (x <= pageWidth) {
                    val sx = originX + x * scale
                    if (sx >= -1f && sx <= size.width + 1f) drawLine(colors.rule, Offset(sx, top), Offset(sx, bottom), stroke)
                    x += s
                }
            }
        }
        Template.Dotted -> {
            val s = TemplateMetrics.DOT_SPACING * sparser(pageWidth, TemplateMetrics.DOT_SPACING * scale)
            val r = max(1.2f, 1.1f * scale)
            val rows = rowRange(s, s)
            if (DotTile.fits(rows.count() * pageWidth / s, s * scale)) dotTiles(rows, s, r, pageWidth, originX, originY, scale, colors.dot)
            else for (i in rows) {
                val y = originY + (s + i * s) * scale
                var x = s
                while (x < pageWidth) {
                    val sx = originX + x * scale
                    if (sx >= -r && sx <= size.width + r) drawCircle(colors.dot, r, Offset(sx, y))
                    x += s
                }
            }
        }
    }
}

/**
 * All dots of a page in one step: a picture of a single dot, repeated by the graphics card. Drawn one by one, a dotted page took some
 * 1,500 steps in every frame, which a modest tablet could not do in time (docs/features/light-quiet-fast.md).
 */
private fun DrawScope.dotTiles(rows: IntRange, s: Float, r: Float, pageWidth: Float, originX: Float, originY: Float, scale: Float, color: Color) {
    if (rows.isEmpty()) return
    val step = s * scale; val side = step.roundToInt(); val k = step / side
    val columns = ceil(pageWidth / s).toInt() - 1
    if (columns < 1) return
    // Each dot is in the middle of its tile, so the field starts half a tile before the first dot.
    withTransform({ translate(originX + step / 2, originY + (rows.first + 0.5f) * step); scale(k, k, Offset.Zero) }) {
        drawRect(DotTile.brush(side, r / k, color), Offset.Zero, Size(columns * side.toFloat(), rows.count() * side.toFloat()))
    }
}

/** The dot pictures in use: the last few zooms and colours. */
private object DotTile {
    private data class Key(val side: Int, val radius: Int, val color: Color)
    // Replaced as a whole, so drawing on several threads needs no lock; at worst a dot is made twice.
    @kotlin.concurrent.Volatile private var made: Map<Key, ShaderBrush> = emptyMap()

    /** Few dots, or very small or large tiles, are drawn one by one as before. */
    fun fits(dots: Float, step: Float) = dots > 250f && step >= 6f && step <= 400f

    fun brush(side: Int, r: Float, color: Color): ShaderBrush {
        val key = Key(side, (r * 16).roundToInt(), color)
        return made[key] ?: run {
            val img = ImageBitmap(side, side)
            Canvas(img).drawCircle(Offset(side / 2f, side / 2f), r, Paint().apply { this.color = color; isAntiAlias = true })
            ShaderBrush(ImageShader(img, TileMode.Repeated, TileMode.Repeated)).also { made = (if (made.size >= 6) emptyMap() else made) + (key to it) }
        }
    }
}

/** 1 for a page; for a whiteboard 2, 4, 8… so marks [px] apart stay at least a finger's width of the pen from each other. */
private fun sparser(pageWidth: Float, px: Float): Int { var k = 1; if (app.anotelly.core.model.Board.isBoard(pageWidth)) while (px * k < 14f && k < 64) k *= 2; return k }

/** The picker swatches use enlarged patterns, but the planner needs a real page for all eight boxes to fit. */
internal fun DrawScope.drawPaperTemplatePreview(template: Template, colors: PaperColors, patternHeight: Float) {
    if (template == Template.Planner) {
        val page = PageSize.A4
        val scale = minOf(size.width / page.width, size.height / page.height)
        if (scale <= 0f) return
        drawTemplate(template, page.width, page.height, (size.width - page.width * scale) / 2f,
            (size.height - page.height * scale) / 2f, scale, colors)
    } else {
        drawTemplate(template, 120f, patternHeight, 0f, 0f, size.width / 120f, colors)
    }
}

/**
 * The page's paper: the imported image for a custom page (scaled to the page), otherwise the
 * built-in template. Both platforms draw pages through this.
 */
fun DrawScope.drawPageBackground(
    editor: EditorState,
    painter: ElementPainter?,
    page: app.anotelly.core.model.PageInfo,
    originX: Float,
    originY: Float,
    scale: Float,
    colors: PaperColors,
    visibleTop: Float = 0f,
    visibleBottom: Float = size.height,
) {
    if (page.template == Template.Custom) {
        val img = page.background?.let { painter?.images?.get(it) } ?: return
        drawImage(
            img,
            srcOffset = androidx.compose.ui.unit.IntOffset.Zero,
            srcSize = androidx.compose.ui.unit.IntSize(img.width, img.height),
            dstOffset = androidx.compose.ui.unit.IntOffset(originX.toInt(), originY.toInt()),
            dstSize = androidx.compose.ui.unit.IntSize((page.width * scale).toInt().coerceAtLeast(1), (page.height * scale).toInt().coerceAtLeast(1)),
            filterQuality = androidx.compose.ui.graphics.FilterQuality.Medium,
        )
        return
    }
    drawTemplate(page.template, page.width, page.height, originX, originY, scale, colors, visibleTop, visibleBottom)
}
