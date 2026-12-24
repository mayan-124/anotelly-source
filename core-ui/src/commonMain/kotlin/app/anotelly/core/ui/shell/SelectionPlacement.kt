package app.anotelly.core.ui.shell

import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.IntOffset
import app.anotelly.core.model.Rect
import app.anotelly.core.ui.EditorState
import app.anotelly.core.ui.liveSelection
import app.anotelly.core.ui.selectionBounds
import kotlin.math.roundToInt

/**
 * Where the selection bar goes: above the selection, below it when there is no room above, beside it when
 * there is no room above or below, and never over the selection's own handles (corners and the round
 * rotate handle). All values are pixels in the page area.
 */
object SelectionBarPlacement {
    /** Top-left of the bar. */
    data class Spot(val x: Float, val y: Float)

    /**
     * [obstacle] is the selection box plus its handles. The bar is [barW] x [barH] in an area of [areaW] x [areaH],
     * [gap] clear of the obstacle. When the obstacle fills the whole area the bar sits along the bottom edge.
     */
    fun place(obstacle: Rect, barW: Float, barH: Float, areaW: Float, areaH: Float, gap: Float): Spot {
        val maxX = (areaW - barW).coerceAtLeast(0f)
        val maxY = (areaH - barH).coerceAtLeast(0f)
        val cx = ((obstacle.left + obstacle.right) / 2 - barW / 2).coerceIn(0f, maxX)
        val above = obstacle.top - gap - barH
        if (above >= 0f) return Spot(cx, above)
        val below = obstacle.bottom + gap
        if (below + barH <= areaH) return Spot(cx, below)
        val cy = ((obstacle.top + obstacle.bottom) / 2 - barH / 2).coerceIn(0f, maxY)
        val right = obstacle.right + gap
        if (right + barW <= areaW) return Spot(right, cy)
        val left = obstacle.left - gap - barW
        if (left >= 0f) return Spot(left, cy)
        return Spot(cx, maxY)
    }

    /**
     * Where the panel of the bar at [bar] goes, so that all of it is in the area: on the bar's far side from the selection,
     * else on its other side, else beside the selection, else over it. [obstacle] is null when there is no selection box.
     */
    fun panel(obstacle: Rect?, bar: Spot, barW: Float, barH: Float, w: Float, h: Float, areaW: Float, areaH: Float, gap: Float): Spot {
        val maxX = (areaW - w).coerceAtLeast(0f)
        val maxY = (areaH - h).coerceAtLeast(0f)
        val x = (bar.x + barW / 2 - w / 2).coerceIn(0f, maxX)
        val above = bar.y - gap - h
        val below = bar.y + barH + gap
        val barAbove = obstacle != null && bar.y + barH <= obstacle.top
        fun clear(y: Float) = obstacle == null || y + h <= obstacle.top || y >= obstacle.bottom || x + w <= obstacle.left || x >= obstacle.right
        val sides = if (barAbove) listOf(above, below) else listOf(below, above)
        sides.firstOrNull { it >= 0f && it + h <= areaH && clear(it) }?.let { return Spot(x, it) }
        if (obstacle != null) {
            val y = ((obstacle.top + obstacle.bottom) / 2 - h / 2).coerceIn(0f, maxY)
            // Beside the selection; where that would meet the bar, moved under or over the bar.
            fun meetsBar(left: Float, top: Float) = left < bar.x + barW && left + w > bar.x && top < bar.y + barH && top + h > bar.y
            for (left in listOf(obstacle.right + gap, obstacle.left - gap - w)) {
                if (left < 0f || left + w > areaW) continue
                listOf(y, below, above).firstOrNull { it >= 0f && it + h <= areaH && !meetsBar(left, it) }?.let { return Spot(left, it) }
            }
        }
        sides.firstOrNull { it >= 0f && it + h <= areaH }?.let { return Spot(x, it) }
        // Over the selection, but clear of the bar where the bar leaves room to one of its sides.
        val beside = listOf(bar.x + barW + gap, bar.x - gap - w).firstOrNull { it >= 0f && it + w <= areaW }
        return Spot(beside ?: x, maxY)
    }

    /** The selection's box and handles in screen px (the selection box is padded 6 dp, the rotate handle sits 28 dp above), or null. */
    fun obstacle(editor: EditorState, density: Float): Rect? {
        if (editor.liveSelection() == null) return null
        val h = editor.gestures.handles()
        if (h != null) {
            val r = HANDLE_RADIUS_DP * density
            return Rect(h.left - r, minOf(h.top, h.rotateY) - r, h.right + r, h.bottom + r)
        }
        val b = editor.selectionBounds() ?: return null
        val vp = editor.viewport
        val i = vp.layout.indexOf(editor.liveSelection()!!.pageId)
        if (i < 0) return null
        val r = (6f + 28f + HANDLE_RADIUS_DP) * density
        return Rect(vp.pageToScreenX(i, b.left) - r, vp.pageToScreenY(i, b.top) - r, vp.pageToScreenX(i, b.right) + r, vp.pageToScreenY(i, b.bottom) + r)
    }

    private const val HANDLE_RADIUS_DP = 14f
    const val GAP_DP = 8f
}

/** Puts a child (the selection bar) next to the selection of [editor], inside its parent. Follows pan and zoom. */
internal fun Modifier.anchoredAtSelection(editor: EditorState, density: Float): Modifier = layout { measurable, constraints ->
    val p = measurable.measure(constraints.copy(minWidth = 0, minHeight = 0))
    val w = constraints.maxWidth
    val h = constraints.maxHeight
    val box = SelectionBarPlacement.obstacle(editor, density)
    val spot = if (box == null) SelectionBarPlacement.Spot(((w - p.width) / 2f).coerceAtLeast(0f), 0f)
    else SelectionBarPlacement.place(box, p.width.toFloat(), p.height.toFloat(), w.toFloat(), h.toFloat(), SelectionBarPlacement.GAP_DP * density)
    layout(w, h) { p.place(IntOffset(spot.x.roundToInt(), spot.y.roundToInt())) }
}
