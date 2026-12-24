package app.anotelly.core.ui

import app.anotelly.core.model.Rect
import app.anotelly.core.model.Stroke

/**
 * Which strokes of a page a frame hands to the renderer: those whose bounds touch the part of the page on
 * screen (grown by [MARGIN] page units). Both canvases and the perf suite use this one rule, so a test of it
 * is a test of what is drawn.
 */
object InkCulling {
    const val MARGIN = 16f

    /** The part of a page on screen, in page units, for a page whose corner is at ([left], [top]) screen px. */
    fun onScreen(left: Float, top: Float, scale: Float, viewWidth: Float, viewHeight: Float): Rect =
        Rect((0f - left) / scale, (0f - top) / scale, (viewWidth - left) / scale, (viewHeight - top) / scale)

    /** [visible] grown by the margin; null (draw everything) stays null. */
    fun near(visible: Rect?): Rect? = visible?.inflate(MARGIN)

    fun touches(stroke: Stroke, near: Rect?): Boolean = near == null || stroke.bounds().intersects(near)

    fun count(strokes: List<Stroke>, visible: Rect?): Int {
        val near = near(visible)
        var n = 0
        for (s in strokes) if (touches(s, near)) n++
        return n
    }
}
