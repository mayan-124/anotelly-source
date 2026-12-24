package app.anotelly.core.ink.stamp

import app.anotelly.core.ink.BrushQuality
import app.anotelly.core.model.BrushIds
import app.anotelly.core.model.BrushSpec
import app.anotelly.core.model.StampSpec
import app.anotelly.core.model.Stroke
import app.anotelly.core.model.StrokePoints
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LiveStampStrokeTest {
    private fun brush(id: String) = BrushSpec(id, 0xFF203060.toInt(), 12f, stamp = StampSpec(id, 1, 12345L))

    private fun points(): StrokePoints {
        val b = StrokePoints.Builder(60)
        for (i in 0 until 60) b.add(10f + i * 2f, 40f + 12f * sin(i / 9f), 0.2f + 0.7f * (i / 59f), 0.3f, 1f, i * 8)
        return b.build()
    }

    /** The live stroke, sample by sample, ends with the pixels the saved stroke renders to. */
    @Test
    fun liveMatchesSavedStroke() {
        for (id in BrushIds.STAMP_ALL) {
            val spec = brush(id)
            val stroke = Stroke("s", spec, points())
            val scale = 2f
            val live = LiveStampStroke(spec, 320, 200, scale, 0f, 0f)
            val p = stroke.points
            var changed: PixelRect? = null
            for (i in 0 until p.size) {
                live.add(p.x(i), p.y(i), p.pressure(i), p.tilt(i), p.azimuth(i), p.timeMs(i).toLong())
                live.stampNew()?.let { changed = it.union(changed) }
            }
            assertNotNull(changed, id)
            val all = PixelRect(0, 0, 320, 200)
            val wet = IntArray(320 * 200).also { live.pixels(all, it) }

            val prepared = StampStrokes.prepare(stroke)
            val raster = DabRaster(320, 200)
            raster.stamp(prepared.dabs, 0, prepared.dabs.size, prepared.style, scale, 0f, 0f)
            val dry = IntArray(320 * 200)
            raster.writeArgb(dry, 320, 0, 0, 0, 0, 320, 200, prepared.argb, prepared.opacity)

            assertEquals(prepared.dabs.size, live.dabCount, id)
            assertContentEquals(dry, wet, id)
            assertTrue(wet.any { it != 0 }, id)
        }
    }

    @Test
    fun predictedTailNeverEntersTheStroke() {
        val live = LiveStampStroke(brush(BrushIds.STAMP_ALL[0]), 200, 100, 1f, 0f, 0f)
        live.add(20f, 50f, 0.6f, 0f, 0f, 0)
        live.add(40f, 50f, 0.6f, 0f, 0f, 8)
        live.stampNew()
        val before = IntArray(200 * 100).also { live.pixels(PixelRect(0, 0, 200, 100), it) }
        val dabs = live.dabCount
        val tail = live.tail(listOf(floatArrayOf(70f, 50f, 0.6f, 0f, 0f, 16f)))
        assertNotNull(tail)
        assertEquals(dabs, live.dabCount)
        assertNull(live.stampNew())
        assertContentEquals(before, IntArray(200 * 100).also { live.pixels(PixelRect(0, 0, 200, 100), it) })
        assertNull(live.tail(emptyList()))
    }

    @Test
    fun rectsUnionAndClip() {
        val a = PixelRect(5, 5, 10, 10)
        assertEquals(PixelRect(0, 5, 10, 20), a.union(PixelRect(0, 8, 6, 20)))
        assertEquals(a, a.union(null))
        assertTrue(PixelRect(-9, -9, -1, -1).clipTo(10, 10).isEmpty)
    }

    @Test
    fun qualitySettingIsReadSafely() {
        assertEquals(BrushQuality.Balanced, BrushQuality.fromName(null))
        assertEquals(BrushQuality.Balanced, BrushQuality.fromName("nonsense"))
        for (q in BrushQuality.entries) assertEquals(q, BrushQuality.fromName(q.name))
    }
}
