package app.anotelly.core.ui

import app.anotelly.core.model.PageInfo
import app.anotelly.core.model.Template
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ViewportTest {
    private val pages = List(5) { PageInfo("p$it", Template.Lined, 595f, 842f) }

    private fun vp() = Viewport().apply {
        setLayout(pages)
        setViewSize(1000f, 1600f)
    }

    @Test
    fun fitsPageWidthAndStacksPages() {
        val v = vp()
        assertEquals(1000f / (595f + 2 * PageLayout.GAP), v.scale, 0.001f)
        val l = v.layout
        assertEquals(PageLayout.GAP, l.tops[0])
        assertEquals(PageLayout.GAP * 2 + 842f, l.tops[1])
        assertEquals(0, l.pageAtY(10f))
        assertEquals(1, l.pageAtY(l.tops[1] + 5f))
        assertEquals(4, l.pageAtY(1e9f))
    }

    @Test
    fun zoomKeepsFocusPointFixed() {
        val v = vp()
        val docX = v.toDocX(400f)
        val docY = v.toDocY(700f)
        v.zoomBy(2f, 400f, 700f)
        assertEquals(400f, v.toScreenX(docX), 0.5f)
        assertEquals(700f, v.toScreenY(docY), 0.5f)
        assertEquals(2f, v.relativeZoom, 0.001f)
    }

    @Test
    fun zoomIsClampedAndPanStaysInBounds() {
        val v = vp()
        v.zoomBy(100f, 0f, 0f)
        assertEquals(8f, v.relativeZoom, 0.001f)
        v.pan(1e6f, 1e6f)
        assertTrue(v.offsetX <= 0f)
        assertTrue(v.offsetY <= 1600f * 0.3f + 0.01f)
        v.resetZoom()
        assertEquals(1f, v.relativeZoom, 0.001f)
    }

    @Test
    fun scrollToPageAndCurrentPage() {
        val v = vp()
        v.scrollToPage(3)
        assertEquals(3, v.currentPage)
        v.scrollToPage(0)
        assertEquals(0, v.currentPage)
    }

    /** The maximise / snap bug: a view that grows taller than wider must not push page 1 down. */
    @Test
    fun resizingAtTheTopKeepsThePageAtTheTop() {
        for (size in listOf(1920f to 900f, 960f to 1000f, 700f to 1600f, 2560f to 1300f, 400f to 300f)) {
            val v = Viewport().apply { setLayout(pages); setViewSize(1100f, 600f) }
            v.setViewSize(size.first, size.second)
            assertEquals(0f, v.offsetY, 0.01f, "no band at $size")
            assertEquals(1f, v.relativeZoom, 0.001f)
            v.setViewSize(1100f, 600f)
            assertEquals(0f, v.offsetY, 0.01f)
        }
    }

    @Test
    fun resizingInTheMiddleKeepsTheCentreAndOpensNoBand() {
        val v = vp()
        v.scrollToPage(2)
        val centre = v.toDocY(800f)
        v.setViewSize(1400f, 1500f)
        assertEquals(centre, v.toDocY(750f), 0.5f)
        // Scrolled only a little: a much taller view must not show a gap above page 1.
        val w = vp()
        w.pan(0f, -20f)
        w.setViewSize(600f, 1600f)
        assertTrue(w.offsetY <= 0.01f, "offset ${w.offsetY}")
    }

    @Test
    fun resizingAShortNotebookKeepsItAtTheTop() {
        val v = Viewport().apply { setLayout(pages.take(1)); setViewSize(1200f, 700f) }
        v.setViewSize(700f, 1800f)
        assertEquals(0f, v.offsetY, 0.01f)
    }
}
