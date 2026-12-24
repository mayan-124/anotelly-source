package app.anotelly.core.ui

import app.anotelly.core.model.BrushIds
import app.anotelly.core.model.BrushSpec
import app.anotelly.core.model.PageInfo
import app.anotelly.core.model.Stroke
import app.anotelly.core.model.StrokePoints
import app.anotelly.core.model.Template
import app.anotelly.core.model.format.StrokeCodec
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * A stroke drawn at known screen points must come back at the same screen points after it is
 * converted to page space, saved, loaded and converted back for drawing.
 */
class PageTransformTest {
    private val pages = List(3) { PageInfo("p$it", Template.Lined, 595f, 842f) }

    private fun viewport(zoom: Float, panX: Float, panY: Float, page: Int) = Viewport().apply {
        setLayout(pages)
        setViewSize(1200f, 1800f)
        // Put [page] in view, then pan by a non-zero amount at the requested zoom.
        setTransform(fitScale * zoom, panX, -(layout.tops[page] * fitScale * zoom) + panY)
    }

    private fun roundTrip(zoom: Float) {
        val page = 1
        val vp = viewport(zoom, panX = -37f, panY = 83f, page = page)
        // Vertical pan is always non-zero here; horizontal pan exists only when the page is
        // wider than the view (zoom > 1) or centred with a margin (zoom < 1).
        assertTrue(vp.offsetY != 0f, "vertical pan must be non-zero (zoom $zoom)")
        if (zoom != 1f) assertTrue(vp.offsetX != 0f, "horizontal pan must be non-zero (zoom $zoom)")
        assertEquals(zoom, vp.relativeZoom, 0.001f)

        // Screen points inside page 1, as the live ink layer reports them.
        val ox = vp.pageOriginX(page)
        val oy = vp.pageOriginY(page)
        val screen = List(20) { i -> (ox + 40f + i * 13.7f) to (oy + 60f + i * 9.1f) }
        assertEquals(page, vp.pageAtScreenY(screen[0].second))

        // Save: screen -> page space.
        val b = StrokePoints.Builder()
        for ((sx, sy) in screen) b.add(vp.screenToPageX(page, sx), vp.screenToPageY(page, sy), 0.5f, timeMs = 0)
        val stroke = Stroke("s", BrushSpec(BrushIds.PEN, -16777216, 1.6f), b.build())
        val loaded = StrokeCodec.decode(StrokeCodec.encode(listOf(stroke))).strokes.single()

        // Render: page -> screen with the current zoom/pan.
        val tolerance = 0.006f * vp.scale + 0.01f // half a quantisation step, in px
        loaded.points.let { p ->
            for (i in 0 until p.size) {
                val (sx, sy) = screen[i]
                val rx = vp.pageToScreenX(page, p.x(i))
                val ry = vp.pageToScreenY(page, p.y(i))
                assertTrue(abs(rx - sx) <= tolerance && abs(ry - sy) <= tolerance, "zoom $zoom point $i: ($sx,$sy) -> ($rx,$ry)")
            }
        }

        // Page coordinates are independent of zoom: the same stroke is at the same place on
        // the paper after zooming, i.e. it follows the page rather than staying on screen.
        val px = loaded.points.x(0)
        val py = loaded.points.y(0)
        vp.zoomBy(1.5f, 100f, 200f)
        assertEquals(vp.toScreenX(vp.layout.left(page) + px), vp.pageToScreenX(page, px), 0.01f)
        assertEquals(vp.toScreenY(vp.layout.tops[page] + py), vp.pageToScreenY(page, py), 0.01f)
    }

    @Test fun zoomOne() = roundTrip(1.0f)
    @Test fun zoomHalf() = roundTrip(0.5f)
    @Test fun zoomTwo() = roundTrip(2.0f)

    @Test
    fun pageSpaceIsNotScreenSpace() {
        // The bug this guards: a page-space stroke drawn as if it were screen px lands near the
        // view's top-left and shrinks by the zoom factor. With pan and zoom != 1 the two differ.
        val vp = viewport(2.0f, -37f, 83f, page = 1)
        val sx = vp.pageOriginX(1) + 300f
        val sy = vp.pageOriginY(1) + 400f
        val px = vp.screenToPageX(1, sx)
        val py = vp.screenToPageY(1, sy)
        assertTrue(abs(px - sx) > 50f && abs(py - sy) > 50f)
        assertEquals(sx, vp.pageToScreenX(1, px), 0.01f)
        assertEquals(sy, vp.pageToScreenY(1, py), 0.01f)
    }
}
