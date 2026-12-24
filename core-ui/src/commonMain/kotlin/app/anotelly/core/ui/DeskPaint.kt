package app.anotelly.core.ui

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.unit.dp
import app.anotelly.core.model.Rect
import app.anotelly.core.ui.design.DsElevation
import app.anotelly.core.ui.design.softShadow
import kotlin.math.ceil
import kotlin.math.floor

/**
 * The surface behind the pages, shared by both platforms' canvases. With plain [PaperColors] it is the
 * flat desk colour and a page with a 2 px shadow, as before. With the Desk layout's colours
 * ([PaperColors.stacked]) the desk has a soft light from above and each page lies on two sheets.
 *
 * What a page will cover ([covered], whole pixels) is left out: a tablet's graphics chip pays for every pixel it paints, also for those
 * painted over a moment later (docs/features/post-stroke-frame.md).
 */
fun DrawScope.drawDesk(paper: PaperColors, covered: List<Rect> = emptyList()) = outside(Rect(0f, 0f, size.width, size.height), covered) {
    drawRect(paper.desk)
    if (paper.stacked) {
        // The light fades out before the area's edges, so the canvas meets the bars around it in the same flat colour.
        val reach = maxOf(minOf(size.width / 2f, size.height * 0.45f), 1f)
        drawRect(Brush.radialGradient(listOf(paper.deskGlow, paper.deskGlow.copy(alpha = 0f)), center = Offset(size.width / 2f, size.height * 0.45f), radius = reach))
    }
}

/** The desk behind the pages of [editor] that are in view. */
fun DrawScope.drawDesk(editor: EditorState, paper: PaperColors) {
    val vp = editor.viewport; val s = vp.scale; val covered = ArrayList<Rect>()
    for (i in vp.rowsToDraw(size.height)) { val page = editor.pages.getOrNull(i) ?: continue; if (i < vp.layout.size) sheetInside(paper.forPage(page), vp.pageOriginX(i), vp.pageOriginY(i), vp.layout.widths[i] * s, vp.layout.heights[i] * s)?.let { covered += it } }
    drawDesk(paper, covered)
}

/** The part of the view that the sheet at ([left], [top]) covers for sure, in whole pixels; null when it covers none. */
fun DrawScope.sheetInside(paper: PaperColors, left: Float, top: Float, width: Float, height: Float): Rect? {
    if (paper.paper.alpha < 1f) return null
    // Far enough in that the strips around it end beside straight edges only, never within a rounded corner of the sheets.
    val inset = if (paper.stacked) DeskRadius.paper.toPx() + 10.dp.toPx() else 6f
    val r = Rect(maxOf(0f, ceil(left + inset)), maxOf(0f, ceil(top + inset)), minOf(ceil(size.width), floor(left + width - inset)), minOf(ceil(size.height), floor(top + height - inset)))
    return r.takeIf { it.right - it.left >= 8f && it.bottom - it.top >= 8f }
}

/** Draws [what] only in [area] without [covered]: in strips, which a graphics chip can cut off before it paints. */
private inline fun DrawScope.outside(area: Rect, covered: List<Rect>, crossinline what: DrawScope.() -> Unit) {
    if (covered.isEmpty()) { what(); return }
    for (r in uncovered(area, covered)) clipRect(r.left, r.top, r.right, r.bottom) { what() }
}

/** [area] without [covered], as rectangles that never overlap. */
internal fun uncovered(area: Rect, covered: List<Rect>): List<Rect> {
    val ys = (covered.flatMap { listOf(it.top, it.bottom) } + area.top + area.bottom).filter { it in area.top..area.bottom }.distinct().sorted(); val out = ArrayList<Rect>()
    for (k in 0 until ys.size - 1) {
        val a = ys[k]; val b = ys[k + 1]; var x = area.left
        for (c in covered.filter { it.top <= a && it.bottom >= b }.sortedBy { it.left }) { if (c.left > x) out += Rect(x, a, minOf(c.left, area.right), b); x = maxOf(x, c.right) }
        if (x < area.right) out += Rect(x, a, area.right, b)
    }
    return out
}

/** One page's sheet (and, on the desk, the sheets under it) at screen position ([left], [top]). */
fun DrawScope.drawSheet(paper: PaperColors, left: Float, top: Float, width: Float, height: Float) {
    val size = Size(width, height); val inside = sheetInside(paper, left, top, width, height)
    if (!paper.stacked) {
        outside(Rect(floor(left) - 1f, floor(top) - 1f, ceil(left + width) + 4f, ceil(top + height) + 5f), listOfNotNull(inside)) { drawRect(paper.pageShadow, Offset(left + 2f, top + 3f), size) }
        drawRect(paper.paper, Offset(left, top), size)
        return
    }
    val radius = DeskRadius.paper.toPx()
    val round = CornerRadius(radius)
    val step = 4.dp.toPx()
    val edge = 1.dp.toPx()
    val e = DsElevation.Sheet.dp.toPx(); val reach = ceil(2 * step + 2 * edge + 2 * e) + 1f
    outside(Rect(floor(left) - reach, floor(top) - reach, ceil(left + width) + reach, ceil(top + height) + reach), listOfNotNull(inside)) {
        fun under(by: Float, color: Color) {
            // As in a real notebook lying open: bound at the left, the pages below look out at the right and the foot.
            drawRoundRect(paper.sheetEdge, Offset(left + by, top + by + edge), size, round)
            drawRoundRect(color, Offset(left + by, top + by), size, round)
        }
        under(2 * step, paper.sheetBottom)
        under(step, paper.sheetMiddle)
        // The design system's one soft shadow: no blur, so it costs nothing while writing.
        softShadow(RoundRect(left, top, left + width, top + height, round), e)
    }
    drawRoundRect(paper.paper, Offset(left, top), size, round)
}
