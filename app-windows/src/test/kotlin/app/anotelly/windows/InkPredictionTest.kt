package app.anotelly.windows

import app.anotelly.core.ink.InkSample
import app.anotelly.windows.canvas.InkPrediction
import kotlin.math.hypot
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class InkPredictionTest {
    private fun moving(n: Int, vx: Float, vy: Float) = List(n) { i -> InkSample(i * vx * 8f, i * vy * 8f, 0.5f, 0.1f, 0.2f, i * 8L) }

    @Test
    fun predictsAheadAlongTheCurrentDirection() {
        val live = moving(10, vx = 0.5f, vy = 0f) // 0.5 units per ms
        val p = InkPrediction.predict(live, maxDistance = 100f)
        assertEquals(2, p.size)
        val last = live.last()
        assertEquals(last.x + 0.5f * InkPrediction.AHEAD_MS, p[1].x, 1e-3f)
        assertEquals(last.y, p[1].y, 1e-3f)
        assertEquals(last.pressure, p[1].pressure)
        assertTrue(p[0].x > last.x && p[0].x < p[1].x)
    }

    @Test
    fun staysShortAndQuietWhenItShould() {
        assertTrue(InkPrediction.predict(moving(2, 1f, 0f), 100f).isEmpty())
        assertTrue(InkPrediction.predict(moving(10, 0f, 0f), 100f).isEmpty())
        val fast = InkPrediction.predict(moving(10, 10f, 10f), maxDistance = 5f)
        val last = moving(10, 10f, 10f).last()
        assertEquals(5f, hypot(fast[1].x - last.x, fast[1].y - last.y), 1e-3f)
    }
}
