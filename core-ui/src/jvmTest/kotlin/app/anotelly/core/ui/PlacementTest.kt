package app.anotelly.core.ui

import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.font.createFontFamilyResolver
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import app.anotelly.core.model.ElementKind
import app.anotelly.core.model.Template
import app.anotelly.core.storage.JvmStore
import app.anotelly.core.storage.NotebookSession
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * Text boxes and images land in the box the user dragged, at several zoom levels and pan
 * positions: checked on the model and on the pixels the shared element drawing produces.
 */
class PlacementTest {
    private var now = 1_700_000_000_000L
    private val clock = { now++ }
    private val viewW = 900
    private val viewH = 1000

    @OptIn(androidx.compose.ui.InternalComposeUiApi::class)
    private val skia = androidx.compose.ui.platform.registerSkikoComposeImplementation()

    private fun TestScope.editor(): EditorState {
        val store = JvmStore.open(null, clock)
        val id = store.createNotebook("T", pageCount = 1, template = Template.Blank)
        val e = EditorState(NotebookSession(store, store.load(id), backgroundScope, StandardTestDispatcher(testScheduler), clock), backgroundScope)
        e.viewport.setViewSize(viewW.toFloat(), viewH.toFloat())
        return e
    }

    /** (zoom factor, pan x, pan y) */
    private val views = listOf(Triple(1f, 0f, 0f), Triple(2f, -150f, -200f), Triple(0.6f, 40f, 30f), Triple(3f, -600f, -500f))

    private fun drag(e: EditorState, x0: Float, y0: Float, x1: Float, y1: Float) {
        val g = e.gestures
        g.down(x0, y0); g.move((x0 + x1) / 2, (y0 + y1) / 2); g.move(x1, y1); g.up(x1, y1)
    }

    /** Draws page 0's elements as the platforms do and returns the screen box of what was painted. */
    private fun paintedBox(e: EditorState, painter: ElementPainter): IntArray? {
        val img = ImageBitmap(viewW, viewH)
        val vp = e.viewport
        CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, Canvas(img), Size(viewW.toFloat(), viewH.toFloat())) {
            drawPageElements(e, painter, e.pages[0].id, vp.pageOriginX(0), vp.pageOriginY(0), vp.scale, ElementLayer.Below)
        }
        val px = img.toPixelMap()
        var l = Int.MAX_VALUE; var t = Int.MAX_VALUE; var r = -1; var b = -1
        for (y in 0 until viewH) for (x in 0 until viewW) if (px[x, y].alpha > 0.05f) {
            if (x < l) l = x; if (x > r) r = x; if (y < t) t = y; if (y > b) b = y
        }
        return if (r < 0) null else intArrayOf(l, t, r, b)
    }

    @Test
    fun textAppearsInsideTheDraggedBoxAtAnyZoomAndPan() = runTest {
        val measurer = TextMeasurer(createFontFamilyResolver(), Density(1f), LayoutDirection.Ltr)
        val painter = ElementPainter(measurer, null)
        for ((zoom, dx, dy) in views) {
            val e = editor()
            e.viewport.zoomBy(zoom, 0f, 0f)
            e.viewport.pan(dx, dy)
            e.tools.tool = Tool.Text
            e.tools.textSize = 18f
            val vp = e.viewport
            // A box from 30 %, 30 % to 70 %, 45 % of the view (on the page at these views).
            val x0 = viewW * 0.3f; val y0 = viewH * 0.3f; val x1 = viewW * 0.7f; val y1 = viewH * 0.45f
            drag(e, x0, y0, x1, y1)
            val draft = assertNotNull(e.textDraft, "zoom $zoom")
            assertEquals(vp.screenToPageX(0, x0), draft.element.x, 0.01f, "x at zoom $zoom")
            assertEquals(vp.screenToPageY(0, y0), draft.element.y, 0.01f, "y at zoom $zoom")
            assertEquals((x1 - x0) / vp.scale, draft.element.w, 0.01f, "width at zoom $zoom")
            val laid = measureText(measurer, draft.element.copy(text = "Hello world", fontSize = 18f))
            e.saveText(draft, "Hello world", 18f, 0xFF000000.toInt(), laid.size.height.toFloat())
            val text = e.elements(e.pages[0].id).single { it.type == ElementKind.Text }
            assertEquals(draft.element.x, text.x)
            val box = assertNotNull(paintedBox(e, painter), "nothing painted at zoom $zoom")
            // The glyphs start just inside the box's top-left corner and stay inside it.
            assertTrue(box[0] >= x0 - 1 && box[0] <= x0 + 6 * vp.scale, "left ${box[0]} vs $x0 at zoom $zoom")
            assertTrue(box[1] >= y0 - 1 && box[1] <= y0 + 10 * vp.scale, "top ${box[1]} vs $y0 at zoom $zoom")
            assertTrue(box[2] <= x1 + 1, "right ${box[2]} vs $x1 at zoom $zoom")
            assertTrue(box[3] <= y0 + text.h * vp.scale + 1, "bottom ${box[3]} vs ${y0 + text.h * vp.scale} at zoom $zoom") // grows down when the text wraps
        }
    }

    @Test
    fun imageFitsTheDraggedBoxAtAnyZoomAndPan() = runTest {
        val painter = ElementPainter(null, null) // no decoder: the image's placeholder box is drawn
        for ((zoom, dx, dy) in views) {
            val e = editor()
            e.viewport.zoomBy(zoom, 0f, 0f)
            e.viewport.pan(dx, dy)
            e.tools.tool = Tool.Image
            var picked: ((PickedImage) -> Unit)? = null
            e.imagePicker = { picked = it }
            val vp = e.viewport
            val x0 = viewW * 0.25f; val y0 = viewH * 0.3f; val x1 = viewW * 0.65f; val y1 = viewH * 0.6f
            drag(e, x0, y0, x1, y1)
            picked!!(PickedImage(byteArrayOf(1), "image/png", 400, 200)) // 2:1, wider than the box
            val img = e.elements(e.pages[0].id).single()
            assertEquals(vp.screenToPageX(0, x0), img.x, 0.01f)
            assertEquals(vp.screenToPageY(0, y0), img.y, 0.01f)
            assertEquals((x1 - x0) / vp.scale, img.w, 0.01f) // fills the width
            assertEquals(img.w / 2, img.h, 0.01f) // keeps its shape
            val box = assertNotNull(paintedBox(e, painter))
            assertEquals(x0, box[0].toFloat(), 1.5f, "left at zoom $zoom")
            assertEquals(y0, box[1].toFloat(), 1.5f, "top at zoom $zoom")
            assertEquals(x1, box[2].toFloat(), 1.5f, "right at zoom $zoom")
        }
    }

    @Test
    fun aTapStillPlacesTextWhereThePenTouched() = runTest {
        val e = editor()
        e.viewport.zoomBy(2f, 0f, 0f)
        e.tools.tool = Tool.Text
        val x = 300f; val y = 400f
        e.gestures.down(x, y); e.gestures.up(x, y)
        val d = assertNotNull(e.textDraft)
        assertEquals(e.viewport.screenToPageX(0, x), d.element.x, 0.01f)
        assertEquals(e.viewport.screenToPageY(0, y), d.element.y, 0.01f)
    }

    /**
     * Small boxes on screen at high zoom are only a few page units wide; they used to count as a
     * tap and get the large default sticker. Every drag must fill its box exactly at every zoom,
     * and a tap must give the same on-screen size at every zoom.
     */
    @Test
    fun stickerFillsSmallScreenBoxesAtEveryZoom() = runTest {
        val painter = ElementPainter(null, null)
        val zooms = listOf(1f, 0.4f, 2.5f, 6f)
        for (zoom in zooms) for ((w, h) in listOf(12f to 12f, 30f to 22f, 60f to 40f, 200f to 120f)) {
            val e = editor()
            e.viewport.zoomBy(zoom, 0f, 0f)
            e.tools.tool = Tool.Sticker
            e.tools.stickerName = "bookmark"
            val vp = e.viewport
            val x0 = vp.pageOriginX(0).coerceAtLeast(0f) + 40f
            val y0 = vp.pageOriginY(0).coerceAtLeast(0f) + 40f
            drag(e, x0, y0, x0 + w, y0 + h)
            val s = e.elements(e.pages[0].id).single()
            val tag = "zoom $zoom box ${w}x$h"
            assertEquals(x0, vp.pageToScreenX(0, s.x), 0.5f, tag)
            assertEquals(y0, vp.pageToScreenY(0, s.y), 0.5f, tag)
            assertEquals(w, s.w * vp.scale, 0.5f, tag)
            assertEquals(h, s.h * vp.scale, 0.5f, tag)
            // The painted bookmark (0.22..0.78 wide, 0.04..0.96 tall in its box) stays inside the box.
            val box = assertNotNull(paintedBox(e, painter), tag)
            assertTrue(box[0] >= x0 - 1 && box[1] >= y0 - 1 && box[2] <= x0 + w + 1 && box[3] <= y0 + h + 1, "$tag painted ${box.toList()}")
        }
        // Dragged right-to-left and bottom-to-top gives the same box.
        val e = editor()
        e.viewport.zoomBy(4f, 0f, 0f)
        e.tools.tool = Tool.Sticker
        val vp = e.viewport
        val x0 = vp.pageOriginX(0).coerceAtLeast(0f) + 80f
        val y0 = vp.pageOriginY(0).coerceAtLeast(0f) + 80f
        drag(e, x0 + 30f, y0 + 20f, x0, y0)
        val s = e.elements(e.pages[0].id).single()
        assertEquals(30f, s.w * vp.scale, 0.5f); assertEquals(20f, s.h * vp.scale, 0.5f)
        assertEquals(x0, vp.pageToScreenX(0, s.x), 0.5f)
    }

    @Test
    fun stickerTapIsTheSameSizeOnScreenAtEveryZoom() = runTest {
        for (zoom in listOf(0.4f, 1f, 3f, 6f)) {
            val e = editor()
            e.viewport.zoomBy(zoom, 0f, 0f)
            e.tools.tool = Tool.Sticker
            val vp = e.viewport
            val x = vp.pageOriginX(0).coerceAtLeast(0f) + 100f
            val y = vp.pageOriginY(0).coerceAtLeast(0f) + 100f
            drag(e, x, y, x + 1f, y + 1f)
            val s = e.elements(e.pages[0].id).single()
            assertEquals(STICKER_TAP_DP, s.w * vp.scale, 0.5f, "zoom $zoom")
        }
    }

    @Test
    fun aThinStickerDragStaysVisible() = runTest {
        val e = editor()
        e.tools.tool = Tool.Sticker
        val vp = e.viewport
        val x0 = vp.pageOriginX(0) + 100f; val y0 = vp.pageOriginY(0) + 100f
        drag(e, x0, y0, x0 + 120f, y0 + 2f)
        val s = e.elements(e.pages[0].id).single()
        assertEquals(120f, s.w * vp.scale, 0.5f)
        assertEquals(MIN_BOX_SIDE_DP, s.h * vp.scale, 0.5f)
    }
}
