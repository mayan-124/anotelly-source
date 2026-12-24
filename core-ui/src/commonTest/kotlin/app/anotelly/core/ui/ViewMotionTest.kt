package app.anotelly.core.ui

import app.anotelly.core.model.PageInfo
import app.anotelly.core.model.Template
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ViewMotionTest {
    private val a4 = List(6) { PageInfo("p$it", Template.Lined, 595f, 842f) }

    private fun vp(pages: List<PageInfo> = a4, w: Float = 1000f, h: Float = 800f) = Viewport().apply {
        setLayout(pages)
        setViewSize(w, h)
    }

    private fun Viewport.finish(from: Long = 0L) {
        var t = from
        var guard = 0
        while (tick(t) && guard++ < 2000) t += 16
    }

    // ---- velocity and fling ----

    @Test
    fun velocityIsDistanceOverTimeInTheLastWindow() {
        val v = VelocityTracker()
        for (i in 0..10) v.add(i * 10L, i * 5f, i * -2f) // 500 px/s right, 200 px/s up
        val (vx, vy) = v.velocity(100L)
        assertEquals(500f, vx, 1f)
        assertEquals(-200f, vy, 1f)
    }

    @Test
    fun velocityIsZeroWhenTheFingerRestedBeforeReleaseOrHasTooFewSamples() {
        val v = VelocityTracker()
        assertEquals(0f to 0f, v.velocity(0L))
        v.add(0L, 0f, 0f)
        assertEquals(0f to 0f, v.velocity(10L))
        v.add(50L, 100f, 0f)
        assertEquals(0f to 0f, v.velocity(500L))
        v.reset()
        assertEquals(0f to 0f, v.velocity(0L))
    }

    @Test
    fun velocityIgnoresOldSamplesAndOutOfOrderOnesAndIsCapped() {
        val v = VelocityTracker()
        v.add(0L, 0f, 0f); v.add(10L, 1000f, 0f) // fast long ago
        for (i in 0..10) v.add(500L + i * 10, 1000f + i, 0f) // slow now
        val (vx, _) = v.velocity(600L)
        assertEquals(100f, vx, 2f)
        v.add(10L, 99999f, 0f) // out of order: ignored
        assertEquals(100f, v.velocity(600L).first, 2f)
        val fast = VelocityTracker()
        fast.add(0L, 0f, 0f); fast.add(10L, 100000f, 0f)
        assertEquals(VelocityTracker.MAX_V, fast.velocity(10L).first)
    }

    @Test
    fun flingDecaysAndStopsAndCoversTheSameDistanceAtAnyFrameRate() {
        fun total(frameMs: Long): Float {
            val f = Fling(1000f, 0f)
            var t = 0L
            var x = 0f
            f.step(t)
            while (true) { t += frameMs; val (dx, _, going) = f.step(t); x += dx; if (!going || t > 20000) break }
            return x
        }
        // Distance is about velocity × time constant (1000 × 0.325), whether frames are 8 or 33 ms.
        assertEquals(325f, total(16), 25f)
        assertEquals(total(8), total(33), 15f)
    }

    @Test
    fun viewportFlingMovesThenStopsAtTheEdgeAndStopsOnTouch() {
        val v = vp()
        v.pan(0f, -2000f)
        val before = v.offsetY
        v.startFling(0f, 3000f) // back up
        assertTrue(v.isMoving)
        v.tick(0L); v.tick(16L); v.tick(32L)
        assertTrue(v.offsetY > before)
        v.pan(0f, 0f) // a touch
        assertFalse(v.isMoving)
        // Into the top edge: it stops there.
        val w = vp()
        w.startFling(0f, 20000f)
        w.finish()
        assertFalse(w.isMoving)
        assertTrue(w.offsetY <= w.viewHeight * 0.3f + 0.01f)
    }

    @Test
    fun slowReleasesAndDisabledFlingDoNothing() {
        val v = vp()
        v.startFling(0f, 50f)
        assertFalse(v.isMoving)
        v.flingEnabled = false
        v.startFling(0f, 5000f)
        assertFalse(v.isMoving)
        v.flingEnabled = true; v.animationsEnabled = false
        v.startFling(0f, 5000f)
        assertFalse(v.isMoving)
    }

    // ---- animated zoom ----

    @Test
    fun zoomToAnimatesAndEndsOnTargetKeepingTheFocusPoint() {
        val v = vp()
        v.scrollToPage(2)
        val fx = 400f; val fy = 300f
        val docX = v.toDocX(fx); val docY = v.toDocY(fy)
        v.zoomTo(3f, fx, fy)
        assertTrue(v.isMoving)
        var last = v.scale
        var t = 0L
        var monotonic = true
        while (v.tick(t)) { if (v.scale < last - 1e-4f) monotonic = false; last = v.scale; t += 16 }
        assertTrue(monotonic)
        assertEquals(3f, v.relativeZoom, 0.001f)
        assertEquals(fx, v.toScreenX(docX), 1.5f)
        assertEquals(fy, v.toScreenY(docY), 1.5f)
        assertFalse(v.isMoving)
    }

    @Test
    fun animationTakesAboutTheSetTimeAndDirectInputCancelsIt() {
        val v = vp()
        v.zoomTo(2f)
        v.tick(1000L) // clock starts here
        v.tick(1000L + Viewport.ANIMATION_MS / 2)
        assertTrue(v.isMoving)
        assertTrue(v.relativeZoom > 1f && v.relativeZoom < 2f)
        v.tick(1000L + Viewport.ANIMATION_MS)
        assertFalse(v.isMoving)
        assertEquals(2f, v.relativeZoom, 0.001f)
        // Cancelled midway by a pan.
        val w = vp()
        w.zoomTo(4f); w.tick(0L); w.tick(60L)
        val mid = w.scale
        w.pan(5f, 5f)
        assertFalse(w.isMoving)
        w.tick(500L)
        assertEquals(mid, w.scale, 1e-4f)
    }

    @Test
    fun animationsOffMakesEveryMoveImmediate() {
        val v = vp()
        v.animationsEnabled = false
        v.zoomTo(2.5f)
        assertFalse(v.isMoving)
        assertEquals(2.5f, v.relativeZoom, 0.001f)
        v.fitWidth()
        assertEquals(1f, v.relativeZoom, 0.001f)
        v.animateToPage(3)
        assertEquals(3, v.currentPage)
    }

    @Test
    fun zoomIsLimitedAtEveryLevelAndNeverNaN() {
        val v = vp()
        v.animationsEnabled = false
        for (rel in listOf(0.001f, 0.1f, 0.5f, 1f, 7.9f, 8f, 100f)) {
            v.zoomTo(rel)
            assertTrue(v.relativeZoom >= Viewport.MIN_RELATIVE - 1e-4f && v.relativeZoom <= Viewport.MAX_RELATIVE + 1e-4f, "rel $rel -> ${v.relativeZoom}")
            assertTrue(v.offsetX.isFinite() && v.offsetY.isFinite())
        }
        v.zoomTo(Float.NaN); v.zoomTo(Float.POSITIVE_INFINITY)
        assertTrue(v.scale.isFinite())
    }

    // ---- fit width, fit page, mixed sizes ----

    @Test
    fun fitPageShowsTheWholeCurrentPageCentred() {
        val v = vp(w = 1000f, h = 700f)
        v.animationsEnabled = false
        v.scrollToPage(3)
        v.fitPage(3)
        val l = v.layout
        val top = v.toScreenY(l.tops[3]); val bottom = v.toScreenY(l.tops[3] + l.heights[3])
        assertTrue(top >= -0.5f && bottom <= 700.5f, "page $top..$bottom")
        assertEquals((top + bottom) / 2, 350f, 3f)
        assertEquals(500f, v.toScreenX(l.left(3) + l.widths[3] / 2), 1f)
    }

    @Test
    fun fitPageWorksForLandscapeSquareAndTinyPagesAndPicksTheLimitingSide() {
        val pages = listOf(
            PageInfo("a", Template.Blank, 842f, 595f), // landscape
            PageInfo("b", Template.Blank, 400f, 400f),
            PageInfo("c", Template.Blank, 100f, 150f),
            PageInfo("d", Template.Blank, 595f, 3000f), // very tall
        )
        val v = vp(pages, 1200f, 800f)
        v.animationsEnabled = false
        for (i in pages.indices) {
            v.fitPage(i)
            val l = v.layout
            val s = v.scale
            val fits = l.widths[i] * s <= 1200.5f && l.heights[i] * s <= 800.5f
            assertTrue(fits || s <= v.minScale + 1e-4f, "page $i scale $s")
            assertTrue(s.isFinite() && s > 0f)
        }
        // A landscape page in a landscape view is limited by height or width, whichever is smaller.
        v.fitPage(0)
        val expected = minOf(1200f / (842f + PageLayout.GAP), 800f / (595f + PageLayout.GAP))
        assertEquals(expected, v.scale, 0.01f)
    }

    @Test
    fun fitWidthFillsTheWidestPageAndKeepsTheMiddleOfTheView() {
        val pages = listOf(PageInfo("a", Template.Blank, 400f, 500f), PageInfo("b", Template.Blank, 842f, 595f), PageInfo("c", Template.Blank, 400f, 500f))
        val v = vp(pages, 900f, 700f)
        v.animationsEnabled = false
        v.zoomTo(3f)
        val mid = v.toDocY(350f)
        v.fitWidth()
        assertEquals(1f, v.relativeZoom, 0.001f)
        assertEquals(900f / (842f + 2 * PageLayout.GAP), v.scale, 0.001f)
        assertEquals(mid, v.toDocY(350f), 2f)
    }

    @Test
    fun relativeZoomSurvivesAResizeOrATurnOfTheTablet() {
        val v = vp(w = 1000f, h = 800f)
        v.animationsEnabled = false
        v.zoomTo(2f)
        v.setViewSize(800f, 1000f)
        assertEquals(2f, v.relativeZoom, 0.001f)
        v.setViewSize(1600f, 900f)
        assertEquals(2f, v.relativeZoom, 0.001f)
    }

    @Test
    fun animateToPageEndsWithThePageAtTheTop() {
        val v = vp()
        v.animateToPage(4)
        v.finish()
        assertEquals(4, v.pageAtScreenY(2f))
        val expectedTop = -(v.layout.tops[4] - PageLayout.GAP / 2) * v.scale
        assertEquals(expectedTop.coerceAtLeast(v.viewHeight - v.layout.totalHeight * v.scale - v.viewHeight * 0.3f), v.offsetY, 1f)
    }

    // ---- double tap ----

    @Test
    fun doubleTapZoomsToTheLevelAboutTheTapAndBackToFitWidth() {
        val v = vp()
        v.animationsEnabled = false
        val s = ZoomSettings(level = 250)
        val dx = v.toDocX(300f); val dy = v.toDocY(200f)
        assertTrue(v.doubleTap(300f, 200f, s))
        assertEquals(2.5f, v.relativeZoom, 0.001f)
        assertEquals(300f, v.toScreenX(dx), 1.5f)
        assertEquals(200f, v.toScreenY(dy), 1.5f)
        assertTrue(v.doubleTap(300f, 200f, s))
        assertEquals(1f, v.relativeZoom, 0.001f)
    }

    @Test
    fun doubleTapCanToggleFitPageAndCanBeTurnedOff() {
        val v = vp(h = 700f)
        v.animationsEnabled = false
        val s = ZoomSettings(doubleTap = DoubleTapAction.FitWidthOrFitPage)
        v.doubleTap(500f, 350f, s)
        assertTrue(v.relativeZoom < 1f)
        assertEquals(v.fitPageScale(v.currentPage), v.scale, 0.001f)
        v.doubleTap(500f, 350f, s)
        assertEquals(1f, v.relativeZoom, 0.001f)
        val before = v.scale
        assertFalse(v.doubleTap(10f, 10f, ZoomSettings(doubleTap = DoubleTapAction.Off)))
        assertEquals(before, v.scale)
    }

    // ---- remembered view ----

    @Test
    fun rememberedViewComesBackAfterTheViewSizeIsKnown() {
        val a = vp()
        a.animationsEnabled = false
        a.zoomTo(2.5f)
        a.pan(-120f, 0f)
        a.scrollToPage(3)
        a.pan(0f, -300f)
        val m = assertNotNull(a.memory())
        val decoded = assertNotNull(ViewMemory.decode(m.encode()))
        assertEquals(m, decoded)

        val b = Viewport()
        b.setLayout(a4)
        b.restore(decoded) // before the first layout
        b.setViewSize(1000f, 800f)
        assertEquals(a.relativeZoom, b.relativeZoom, 0.01f)
        assertEquals(a.offsetY, b.offsetY, 2f)
        assertEquals(a.offsetX, b.offsetX, 2f)
        assertEquals(a.currentPage, b.currentPage)
    }

    @Test
    fun rememberedViewFallsBackToThePageNumberWhenThePageIsGoneAndIgnoresJunk() {
        val v = vp()
        v.animationsEnabled = false
        v.restore(ViewMemory(2f, "deleted", 4, 100f, 0f))
        assertEquals(4, v.pageAtScreenY(1f))
        assertEquals(2f, v.relativeZoom, 0.01f)
        v.restore(ViewMemory(1f, "p0", 99, 1e9f, 1e9f)) // way out: clamped, still sane
        assertTrue(v.offsetX.isFinite() && v.offsetY.isFinite())
        assertNull(ViewMemory.decode(null))
        assertNull(ViewMemory.decode("junk"))
        assertNull(ViewMemory.decode("v1;NaN;p;1;2;3"))
        assertNull(ViewMemory.decode("v1;1;p;x;2;3"))
        assertNull(ViewMemory.decode("v2;1;p;1;2;3"))
        assertNull(Viewport().memory())
    }

    // ---- settings ----

    @Test
    fun zoomSettingsRoundTripAndAreClamped() {
        val s = ZoomSettings(DoubleTapAction.FitWidthOrFitPage, 400, animate = false, fling = false, remember = false, scaleOnResize = true)
        assertEquals(s, ZoomSettings.decode(s.encode()))
        assertEquals(ZoomSettings(), ZoomSettings.decode(null))
        assertEquals(ZoomSettings(), ZoomSettings.decode(""))
        assertEquals(ZoomSettings.MAX_LEVEL, ZoomSettings.decode("FitWidthOrLevel|99999|true|true|true|false").level)
        assertEquals(ZoomSettings.MIN_LEVEL, ZoomSettings.decode("FitWidthOrLevel|-5|true|true|true|false").level)
        assertEquals(DoubleTapAction.FitWidthOrLevel, ZoomSettings.decode("Nonsense|200").doubleTap)
        assertEquals(200, ZoomSettings.decode("x").level)
    }
}
