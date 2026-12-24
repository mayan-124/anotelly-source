package app.anotelly.core.ui

import app.anotelly.core.ink.RegionFill
import app.anotelly.core.model.BrushIds
import app.anotelly.core.model.ElementKind
import app.anotelly.core.model.PageElement
import app.anotelly.core.model.RegionShape
import app.anotelly.core.model.ShapeGeometry
import app.anotelly.core.model.ShapeType
import app.anotelly.core.model.inside
import app.anotelly.core.model.newId
import app.anotelly.core.model.oplog.HistoryKind
import app.anotelly.core.model.oplog.Operation
import app.anotelly.core.model.outlineTurned
import kotlin.math.abs

/**
 * The paint bucket's saved settings. [gap] is how wide a hole in a loop of ink may be and still
 * count as closed, in page units. [strength] is the fill's opacity (alpha, 0..255).
 */
data class BucketConfig(
    val gap: Float = 6f,
    val strength: Int = 0xFF,
    /** A tap inside a closed shape (rectangle, circle, …) fills that shape. */
    val fillShapes: Boolean = true,
    /** A tap inside a closed loop of ink (or between lines) fills that area. */
    val fillInk: Boolean = true,
    /** The edge of the page counts as a line, so an area between ink and the page edge can be filled. */
    val pageEdge: Boolean = false,
) {
    fun clamped() = copy(
        gap = if (gap.isFinite()) gap.coerceIn(0f, 60f) else 6f,
        strength = strength.coerceIn(0x10, 0xFF),
    )

    fun encode() = "gap=$gap;a=${strength.toString(16)};sh=$fillShapes;ink=$fillInk;edge=$pageEdge"

    companion object {
        /** Gap choices on offer: page units and label. */
        val GAPS = listOf(0f to "Off", 6f to "Small", 14f to "Medium", 28f to "Large")

        fun decode(text: String?): BucketConfig {
            val m = parseKeyValues(text)
            val d = BucketConfig()
            return BucketConfig(
                gap = m["gap"]?.toFloatOrNull() ?: d.gap,
                strength = m["a"]?.toIntOrNull(16) ?: d.strength,
                fillShapes = m["sh"]?.let { it == "true" } ?: d.fillShapes,
                fillInk = m["ink"]?.let { it == "true" } ?: d.fillInk,
                pageEdge = m["edge"]?.let { it == "true" } ?: d.pageEdge,
            ).clamped()
        }
    }
}

/** What the explanation in the toolbar says. */
const val BUCKET_HELP =
    "Tap inside a closed shape or a closed loop of ink to fill it with the current colour. The fill goes under the ink, so lines stay on top. " +
        "If the loop has a small gap, raise Gap closing. Tap a filled area again to change its colour. One undo step per fill."

/** The colour the bucket fills with: the pen colour at the bucket's strength. */
fun EditorState.bucketColor(): Int = withAlpha(tools.penColor, tools.bucket.strength)

/** Lines on [pageId] that stop the bucket: ink (not the highlighter) and the outlines of shapes (not filled areas). */
internal fun EditorState.bucketWalls(pageId: String): List<RegionFill.Wall> {
    val out = ArrayList<RegionFill.Wall>()
    for (s in state.visibleStrokes(pageId)) {
        if (s.brush.brushId == BrushIds.HIGHLIGHTER || s.points.size == 0) continue
        val p = FloatArray(s.points.size * 2)
        for (i in 0 until s.points.size) { p[2 * i] = s.points.x(i); p[2 * i + 1] = s.points.y(i) }
        out += RegionFill.Wall(p, false, s.brush.baseWidth)
    }
    for (e in state.drawnElements(pageId)) {
        if (e.type != ElementKind.Shape || e.shape == ShapeType.Region.id) continue
        for (poly in ShapeGeometry.outlineTurned(e)) out += RegionFill.Wall(poly.points, poly.closed, ShapeGeometry.strokeWidth(e))
    }
    return out
}

/**
 * Paint bucket tap at ([x], [y]) page units on [pageId]. A filled area is re-coloured; otherwise
 * a closed shape gets its fill, or a closed loop of ink gets a new filled area (a shape element
 * of the "region" kind, under the ink). Returns true if something was filled; otherwise a hint
 * says why. One undo step.
 */
fun EditorState.bucketFillAt(pageId: String, x: Float, y: Float): Boolean {
    val page = state.page(pageId) ?: return false
    val cfg = tools.bucket
    val color = bucketColor()
    val shapes = state.drawnElements(pageId).filter { it.type == ElementKind.Shape && ShapeGeometry.inside(it, x, y) }
    val top = shapes.lastOrNull()
    // Tapping an area the bucket already filled just changes its colour.
    if (top != null && top.shape == ShapeType.Region.id) {
        recolor(pageId, top, color, "Change fill")
        return true
    }
    if (cfg.fillInk || (top != null && cfg.fillShapes)) {
        val result = RegionFill.fill(page.width, page.height, bucketWalls(pageId), x, y, cfg.gap, cfg.pageEdge)
        if (result is RegionFill.Result.Found && cfg.fillInk) {
            val shapeArea = top?.let { areaOf(it) }
            // The tap is in a shape, and ink or another shape cuts it up: fill only the piece.
            if (top == null || !cfg.fillShapes || (shapeArea != null && result.area < shapeArea * 0.85f)) {
                putRegion(pageId, result.polygon, color)
                return true
            }
        }
        if (top != null && cfg.fillShapes) {
            recolor(pageId, top, color, "Fill shape")
            return true
        }
        hint = when (result) {
            is RegionFill.Result.Open -> "That area is not closed. Close the gap, or raise Gap closing in the bucket options."
            is RegionFill.Result.OnLine -> "Tap inside the area, not on a line."
            is RegionFill.Result.Tiny -> "That area is too small to fill."
            is RegionFill.Result.Found -> "Nothing to fill there."
        }
        return false
    }
    hint = if (top == null && cfg.fillShapes) "Tap inside a closed shape. Loops of ink are switched off in the bucket options."
    else "Turn on Closed shapes or Loops of ink in the bucket options (More)."
    return false
}

private fun areaOf(e: PageElement): Float? {
    val p = ShapeGeometry.outline(e).firstOrNull()?.points ?: return null
    var s = 0f
    val n = p.size / 2
    for (i in 0 until n) { val j = (i + 1) % n; s += p[2 * i] * p[2 * j + 1] - p[2 * j] * p[2 * i + 1] }
    return abs(s) / 2f
}

private fun EditorState.recolor(pageId: String, e: PageElement, color: Int, label: String) {
    val n = if (e.shape == ShapeType.Region.id) e.copy(fill = color, color = color) else e.copy(fill = color)
    if (n != e) perform(listOf(Operation.PutElement(pageId, n)), HistoryKind.Style, label)
}

private fun EditorState.putRegion(pageId: String, polygon: FloatArray, color: Int) {
    var l = Float.MAX_VALUE; var t = Float.MAX_VALUE; var r = -Float.MAX_VALUE; var b = -Float.MAX_VALUE
    for (i in polygon.indices step 2) {
        l = minOf(l, polygon[i]); r = maxOf(r, polygon[i]); t = minOf(t, polygon[i + 1]); b = maxOf(b, polygon[i + 1])
    }
    val w = maxOf(r - l, 1f); val h = maxOf(b - t, 1f)
    val e = PageElement(
        newId(), ElementKind.Shape.id, l, t, w, h,
        color = color, shape = ShapeType.Region.id, fill = color, strokeW = 0.25f,
        text = RegionShape.encode(polygon, l, t, w, h),
    )
    perform(listOf(Operation.PutElement(pageId, e)), HistoryKind.Object, "Fill area")
}
