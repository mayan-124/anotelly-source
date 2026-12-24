package app.anotelly.core.ui

import app.anotelly.core.ink.stamp.StampMemory
import app.anotelly.core.model.BrushSpec
import app.anotelly.core.model.Rect
import app.anotelly.core.model.Stroke
import app.anotelly.core.model.StrokePoints
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Phase 2 guard tests for big notebooks: they count work (strokes handed to the renderer, caches freed), not time. */
class MemoryGuardTest {
    private val undo = ArrayList<() -> Unit>()

    @AfterTest fun cleanup() { undo.forEach { it() } }

    private fun stroke(id: String, x: Float, y: Float): Stroke {
        val b = StrokePoints.Builder()
        for (i in 0..10) b.add(x + i * 3f, y + i, 0.5f, 0.3f, 0.5f, i * 8)
        return Stroke(id, BrushSpec("pen", 0xFF000000.toInt(), 2f), b.build())
    }

    /** 20 rows of 20 strokes over a 600 x 800 page: 400 strokes. */
    private val page: List<Stroke> = (0 until 400).map { stroke("s$it", 10f + (it % 20) * 28f, 10f + (it / 20) * 38f) }

    @Test
    fun aFrameHandsOnlyTheStrokesOnScreenToTheRendererAtEveryZoom() {
        // A 1200 x 1900 px view; the page's corner at the view's top-left, then zoomed in on the centre.
        val whole = InkCulling.count(page, InkCulling.onScreen(0f, 0f, 2f, 1200f, 1900f))
        assertEquals(400, whole, "at 200 % the whole 600 x 800 page is in view")
        var previous = whole
        for (scale in listOf(3f, 4f, 6f, 8f)) {
            val left = 600f - 300f * scale // the page's centre stays at the view's centre
            val top = 950f - 400f * scale
            val n = InkCulling.count(page, InkCulling.onScreen(left, top, scale, 1200f, 1900f))
            assertTrue(n <= previous, "zoom $scale: $n strokes after $previous")
            previous = n
        }
        assertTrue(previous < 100, "at 800 % only a fraction of the page's strokes is in view, not $previous")
        // Scrolled away entirely: none.
        assertEquals(0, InkCulling.count(page, InkCulling.onScreen(0f, 5000f, 1f, 1200f, 1900f)))
    }

    @Test
    fun cullingNeverDropsAStrokeThatTouchesTheScreen() {
        for (scale in listOf(0.5f, 1f, 2.5f, 6f)) for (offset in listOf(-900f, -300f, 0f, 250f)) {
            val visible = InkCulling.onScreen(offset, offset / 2f, scale, 800f, 1000f)
            val kept = page.filter { InkCulling.touches(it, InkCulling.near(visible)) }.toSet()
            for (s in page) if (s.bounds().intersects(visible)) assertTrue(s in kept, "${s.id} touches the screen at $scale, $offset but was culled")
        }
    }

    @Test
    fun noRectMeansEverythingIsDrawn() {
        assertEquals(400, InkCulling.count(page, null))
    }

    @Test
    fun memoryNoticesFreeCachesInAFixedOrderAndOnlyThose() {
        val order = ArrayList<String>()
        undo += MemoryTrim.register(MemoryTrim.Layer.SettledPages) { order += "pictures:$it" }
        undo += MemoryTrim.register(MemoryTrim.Layer.StampImages) { order += "stamps:$it" }
        MemoryTrim.trim(StampMemory.Pressure.None)
        assertEquals(emptyList(), order)
        MemoryTrim.trim(StampMemory.Pressure.Moderate)
        assertEquals(listOf("stamps:Moderate", "pictures:Moderate"), order, "stamp images go before the page pictures")
        MemoryTrim.trim(StampMemory.Pressure.Critical)
        assertEquals(4, order.size)
    }

    @Test
    fun aClosedCacheIsNotFreedAgain() {
        val before = MemoryTrim.registered
        var calls = 0
        val unregister = MemoryTrim.register(MemoryTrim.Layer.StampImages) { calls++ }
        unregister()
        MemoryTrim.trim(StampMemory.Pressure.Critical)
        assertEquals(0, calls)
        assertEquals(before, MemoryTrim.registered)
    }

    @Test
    fun theHeapWatchTrimsOnlyWhenTheHeapStaysNearlyFullAfterCollections() {
        val max = 256L shl 20
        assertEquals(StampMemory.Pressure.None, MemoryTrim.pressureFor(max / 2, max))
        assertEquals(StampMemory.Pressure.None, MemoryTrim.pressureFor((max * 0.84).toLong(), max))
        assertEquals(StampMemory.Pressure.Moderate, MemoryTrim.pressureFor((max * 0.88).toLong(), max))
        assertEquals(StampMemory.Pressure.Critical, MemoryTrim.pressureFor((max * 0.95).toLong(), max))
        assertEquals(StampMemory.Pressure.None, MemoryTrim.pressureFor(10, 0))
    }

    @Test
    fun pagePicturesAreFreedByHalfThenAllAndNeverTheOnesJustUsed() {
        val freed = ArrayList<String>()
        val c = SettledPages<String>(8) { freed += it }; val ink = emptyList<app.anotelly.core.model.Stroke>()
        repeat(SettledPages.SETTLE_FRAMES + 1) { c.beginFrame(1f) }
        for (i in 0 until 6) { c.put("p$i", 1f, ink, "P$i"); c.beginFrame(1f) }
        c.plan("p0", ink, 1f) // p0 used last
        c.trim(StampMemory.Pressure.None)
        assertEquals(6, c.count)
        c.trim(StampMemory.Pressure.Moderate)
        assertEquals(3, c.count)
        assertTrue("P0" !in freed, "the picture used last survives a moderate notice")
        c.trim(StampMemory.Pressure.Critical)
        assertEquals(0, c.count)
        assertEquals(6, freed.size, "every dropped picture is released")
    }
}
