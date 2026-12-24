package app.anotelly.core.ink.stamp

import app.anotelly.core.model.BrushIds
import app.anotelly.core.model.BrushSpec
import app.anotelly.core.model.StampSpec
import app.anotelly.core.model.Stroke
import app.anotelly.core.model.StrokePoints
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Guard tests for the stamp-stroke memory caps. They count bytes, not time, so they do not flake:
 * the cache of images and dabs must never hold more than its cap, however many strokes pass
 * through it (the tablet ran out of memory in this cache with a 256 MB heap).
 */
class StampMemoryTest {
    private class Blob(val bytes: Long)

    private fun lru(evicted: MutableList<Blob> = mutableListOf()) = ByteLru<Blob>({ it.bytes }, { evicted += it })

    @Test
    fun oldestUseIsEvictedFirst() {
        val gone = mutableListOf<Blob>()
        val c = lru(gone)
        val a = Blob(40); val b = Blob(40); val d = Blob(40)
        c.put("a", a, 100); c.put("b", b, 100)
        assertNotNull(c["a"]) // reading a makes b the oldest
        c.put("d", d, 100)
        assertEquals(listOf(b), gone)
        assertNotNull(c["a"]); assertNull(c["b"]); assertNotNull(c["d"])
        assertEquals(80, c.bytes)
    }

    @Test
    fun theNewestValueIsKeptEvenWhenItAloneIsOverTheCap() {
        val c = lru()
        c.put("small", Blob(10), 50)
        c.put("big", Blob(500), 50)
        assertNull(c["small"])
        assertNotNull(c["big"])
        assertEquals(500, c.bytes)
    }

    @Test
    fun replacingAValueFreesTheOldOneAndCountsTheNewOne() {
        val gone = mutableListOf<Blob>()
        val c = lru(gone)
        val old = Blob(30)
        c.put("k", old, 100)
        c.put("k", Blob(20), 100)
        assertEquals(listOf(old), gone)
        assertEquals(20, c.bytes)
        assertEquals(1, c.size)
    }

    @Test
    fun trimAndClearFreeEverythingTheyDrop() {
        val gone = mutableListOf<Blob>()
        val c = lru(gone)
        for (i in 0 until 10) c.put("k$i", Blob(10), 1000)
        c.trimTo(50)
        assertEquals(5, gone.size)
        assertEquals(50, c.bytes)
        c.clear()
        assertEquals(10, gone.size)
        assertEquals(0, c.bytes)
        assertEquals(0, c.size)
    }

    @Test
    fun theCapHoldsAfterEveryOneOfThousandsOfPuts() {
        val cap = 1_000_000L
        val c = lru()
        var seed = 12345L
        for (i in 0 until 5000) {
            seed = seed * 6364136223846793005L + 1442695040888963407L
            val size = 1_000L + ((seed ushr 33) % 60_000)
            c.put("k${i % 700}", Blob(size), cap)
            assertTrue(c.bytes <= cap + 60_000, "cache holds ${c.bytes} bytes")
            // Only the value just added may push it over the cap, and only by itself being too big.
            assertTrue(c.bytes <= cap || c.size == 1)
        }
    }

    @Test
    fun budgetsFollowTheHeapLimitAndStayInsideTheirRange() {
        val tablet = StampMemory(256L shl 20)
        val pc = StampMemory(4352L shl 20)
        val tiny = StampMemory(16L shl 20)
        // 256 MB: images a sixth of the heap, dabs a sixteenth, one render of about 2 M pixels.
        assertEquals((256L shl 20) / 6, tablet.imageBytes)
        assertEquals((256L shl 20) / 16, tablet.preparedBytes)
        assertEquals(2_097_152, tablet.maxImagePixels)
        assertEquals(StampMemory.MAX_IMAGE_BYTES, pc.imageBytes)
        assertEquals(StampMemory.MAX_PREPARED_BYTES, pc.preparedBytes)
        assertEquals(8_000_000, pc.maxImagePixels)
        assertEquals(StampMemory.MIN_IMAGE_BYTES, tiny.imageBytes)
        assertEquals(StampMemory.MIN_PREPARED_BYTES, tiny.preparedBytes)
        assertEquals(1_000_000, tiny.maxImagePixels)
    }

    @Test
    fun aRenderIsAlwaysAdmittedAloneAndSmallOnesRunSideBySide() {
        val m = StampMemory(256L shl 20)
        val q = RenderQueue(maxRunning = 8, scratchBudgetBytes = m.scratchBudgetBytes)
        val big = m.maxImagePixels * StampMemory.SCRATCH_BYTES_PER_PIXEL
        q.request(RenderQueue.Job("big1", 1f, big) { null })
        q.request(RenderQueue.Job("big2", 1f, big) { null })
        val first = q.next()
        assertNotNull(first)
        assertNull(q.next(), "a second render of the largest size must wait for the first")
        q.finished(first)
        assertNotNull(q.next())
        // Strokes a few thousand pixels in size: the whole thread count fits in the budget.
        val q2 = RenderQueue(maxRunning = 8, scratchBudgetBytes = m.scratchBudgetBytes)
        for (i in 0 until 20) q2.request(RenderQueue.Job("s$i", 1f, 50_000L * StampMemory.SCRATCH_BYTES_PER_PIXEL) { null })
        var started = 0
        while (q2.next() != null) started++
        assertEquals(8, started)
    }

    @Test
    fun scratchEstimateFollowsTheClippedAreaAndIsCapped() {
        val m = StampMemory(256L shl 20)
        val b = app.anotelly.core.model.Rect(0f, 0f, 100f, 50f)
        val small = m.scratchBytes(b, null, 2f)
        assertTrue(small in 200 * 100 * 16L..215 * 115 * 16L, "$small")
        val clipped = m.scratchBytes(b, app.anotelly.core.model.Rect(0f, 0f, 10f, 10f), 2f)
        assertTrue(clipped < small / 10)
        assertEquals(m.maxImagePixels * StampMemory.SCRATCH_BYTES_PER_PIXEL, m.scratchBytes(b, null, 500f))
    }

    @Test
    fun lowerPressureKeepsLessAndCriticalKeepsNothing() {
        val m = StampMemory(256L shl 20)
        assertEquals(m.imageBytes, m.imageBytesAfter(StampMemory.Pressure.None))
        assertEquals(m.imageBytes / 2, m.imageBytesAfter(StampMemory.Pressure.Moderate))
        assertEquals(0, m.imageBytesAfter(StampMemory.Pressure.Critical))
        assertEquals(0, m.preparedBytesAfter(StampMemory.Pressure.Critical))
    }

    private fun stampStroke(i: Int): Stroke {
        val b = StrokePoints.Builder()
        for (k in 0..60) b.add(20f + k * 3f, 30f + 12f * sin(k / 9f + i), 0.6f, 0.3f, 0.5f, k * 8)
        val brushId = BrushIds.STAMP_ALL.first()
        val p = StampPresets.latest(brushId)
        return Stroke("s$i", BrushSpec(brushId, 0xFF1E3A8A.toInt(), p.size, stamp = StampSpec(p.label, p.version, StampSeed.fromId("s$i"))), b.build())
    }

    @Test
    fun aPreparedStrokeHoldsNoUnusedArray() {
        val p = StampStrokes.prepare(stampStroke(1))
        assertTrue(p.dabs.size > 0)
        assertEquals(p.dabs.size * DabBuffer.STRIDE, p.dabs.data.size)
        assertEquals(p.dabs.size * DabBuffer.STRIDE * 4L + 256L, StampMemory.bytesOf(p))
    }

    @Test
    fun manyPreparedStrokesStayInsideTheDabBudget() {
        val m = StampMemory(256L shl 20)
        val c = ByteLru<StampStrokes.Prepared>({ StampMemory.bytesOf(it) })
        val one = StampMemory.bytesOf(StampStrokes.prepare(stampStroke(0)))
        for (i in 0 until 4000) {
            c.put("s$i", StampStrokes.prepare(stampStroke(i)), m.preparedBytes)
            assertTrue(c.bytes <= m.preparedBytes + one)
        }
        assertTrue(c.size < 4000)
    }

    @Test
    fun imagesAreCappedAtTheScalesTheBudgetAllows() {
        val m = StampMemory(256L shl 20)
        val p = StampStrokes.prepare(stampStroke(2))
        // A very high zoom asks for far more pixels than a render may use: the image comes out smaller.
        val px = StampStrokes.rasterize(p, 400f, null, m.maxImagePixels)
        assertNotNull(px)
        assertTrue(px.width.toLong() * px.height <= m.maxImagePixels + 4L * (px.width + px.height) + 16)
        assertTrue(px.scale < 400f)
    }

    private fun job(id: String, scale: Float = 1f) = RenderQueue.Job(id, scale) { null }

    @Test
    fun aFastScrollNeverQueuesMoreThanTheStrokesOnScreen() {
        val q = RenderQueue(maxRunning = 1)
        var worstWaiting = 0
        // 100 pages of 200 strokes pass one after another; a frame sees three pages' strokes.
        for (frame in 0 until 100) {
            q.newFrame()
            for (page in frame..minOf(99, frame + 2)) for (k in 0 until 200) q.request(job("p$page-$k"))
            worstWaiting = maxOf(worstWaiting, q.waiting)
            q.next()?.let { q.finished(it) }
        }
        assertTrue(worstWaiting <= 600, "$worstWaiting renders waiting")
    }

    @Test
    fun onlyAsManyRendersRunAsThereAreThreads() {
        val q = RenderQueue(maxRunning = 2)
        for (i in 0 until 5) q.request(job("s$i"))
        val a = q.next(); val b = q.next()
        assertNotNull(a); assertNotNull(b)
        assertNull(q.next())
        assertEquals(2, q.busy)
        assertEquals(3, q.waiting)
        q.finished(a)
        assertNotNull(q.next())
    }

    @Test
    fun aRunningRenderIsNotAskedForAgainAtTheSameScaleButIsAtANewOne() {
        val q = RenderQueue(maxRunning = 1)
        q.request(job("s", 2f))
        val first = q.next()!!
        q.request(job("s", 2f))
        assertEquals(0, q.waiting)
        q.request(job("s", 4f))
        assertEquals(1, q.waiting)
        q.finished(first)
        assertEquals(4f, q.next()!!.scale)
    }

    @Test
    fun jobsNotAskedForInTheNewestFrameAreDropped() {
        val q = RenderQueue(maxRunning = 1)
        q.request(job("gone"))
        q.newFrame()
        q.request(job("still"))
        assertEquals("still", q.next()!!.id)
        assertNull(q.next())
    }
}
