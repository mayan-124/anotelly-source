package app.anotelly.windows

import app.anotelly.core.ink.stamp.StampMemory
import app.anotelly.core.ink.stamp.StampPresets
import app.anotelly.core.ink.stamp.StampSeed
import app.anotelly.core.model.BrushIds
import app.anotelly.core.model.BrushSpec
import app.anotelly.core.model.Rect
import app.anotelly.core.model.StampSpec
import app.anotelly.core.model.Stroke
import app.anotelly.core.model.StrokePoints
import app.anotelly.windows.canvas.StampCache
import org.jetbrains.skia.Surface
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertTrue

/** Guard: the stamp-stroke cache never holds more than its byte cap, however many strokes are drawn. */
class StampCacheMemoryTest {
    private fun stroke(i: Int, length: Int): Stroke {
        val b = StrokePoints.Builder()
        for (k in 0..length) b.add(10f + k * 2.2f, 40f + 15f * sin(k / 11f + i), 0.5f + 0.4f * sin(k / 7f), 0.3f, 0.5f, k * 6)
        val id = BrushIds.STAMP_ALL[i % BrushIds.STAMP_ALL.size]
        val p = StampPresets.latest(id)
        return Stroke("s$i", BrushSpec(id, 0xFF1E3A8A.toInt(), p.size, stamp = StampSpec(p.label, p.version, StampSeed.fromId("s$i"))), b.build())
    }

    @Test
    fun imagesAndDabsStayUnderTheCapWhileThousandsOfStrokesAreDrawn() {
        val memory = StampMemory(32L shl 20) // the smallest budgets: 12 MB of images, 4 MB of dabs
        val cache = StampCache(syncOnly = true, memory = memory) {}
        val surface = Surface.makeRasterN32Premul(600, 400)
        val everywhere = Rect(-1e6f, -1e6f, 1e6f, 1e6f)
        var worst = 0L
        for (i in 0 until 1500) {
            cache.beginFrame()
            cache.draw(surface.canvas, stroke(i, 60 + i % 120), 3f, everywhere)
            worst = maxOf(worst, cache.heldBytes)
        }
        // One stroke may sit above the cap by itself (it is never evicted the moment it is made).
        val slack = 6L shl 20
        assertTrue(worst <= memory.imageBytes + memory.preparedBytes + slack, "held up to $worst bytes")
        cache.trim(StampMemory.Pressure.Critical)
        assertTrue(cache.heldBytes == 0L, "after a critical memory notice ${cache.heldBytes} bytes are left")
        cache.close()
    }
}
