package app.anotelly.core.ink

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SmoothingTest {
    private fun s(x: Float, y: Float, t: Long, p: Float = 0.5f) = InkSample(x, y, p, 0f, 0f, t)

    @Test
    fun firstSampleIsUnchanged() {
        val sm = StrokeSmoother()
        assertEquals(s(3f, 4f, 0), sm.add(s(3f, 4f, 0)))
    }

    @Test
    fun zeroStreamlinePassesPositionsThrough() {
        val sm = StrokeSmoother(streamline = 0f, pressureSmoothing = 0f)
        sm.add(s(0f, 0f, 0))
        val out = sm.add(s(10f, 5f, 8, 0.9f))
        assertEquals(10f, out.x); assertEquals(5f, out.y); assertEquals(0.9f, out.pressure)
    }

    @Test
    fun slowJitterIsReduced() {
        // A slow horizontal line with ±0.5 unit vertical noise.
        val sm = StrokeSmoother(streamline = 0.6f)
        var inDev = 0f
        var outDev = 0f
        for (i in 0 until 200) {
            val noise = if (i % 2 == 0) 0.5f else -0.5f
            val o = sm.add(s(i * 0.05f, noise, i * 8L))
            if (i > 10) { inDev += abs(noise); outDev += abs(o.y) }
        }
        assertTrue(outDev < inDev * 0.5f, "smoothed deviation $outDev vs raw $inDev")
    }

    @Test
    fun fastMovementLagsLessThanSlow() {
        fun lagAfter(step: Float): Float {
            val sm = StrokeSmoother(streamline = 0.6f)
            var o = s(0f, 0f, 0)
            for (i in 0..20) o = sm.add(s(i * step, 0f, i * 8L))
            return 20 * step - o.x
        }
        val slowLag = lagAfter(0.1f) / 0.1f // in steps
        val fastLag = lagAfter(20f) / 20f
        assertTrue(fastLag < slowLag, "fast lag $fastLag steps vs slow $slowLag steps")
    }

    @Test
    fun finishEndsAtThePenUpPosition() {
        val sm = StrokeSmoother(streamline = 0.8f)
        sm.add(s(0f, 0f, 0)); sm.add(s(5f, 0f, 8)); sm.add(s(10f, 0f, 16))
        val end = sm.finish(s(12f, 1f, 24))
        assertEquals(12f, end.x); assertEquals(1f, end.y)
        // Reset: the next stroke starts fresh.
        assertEquals(s(50f, 50f, 100), sm.add(s(50f, 50f, 100)))
    }
}
