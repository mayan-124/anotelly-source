package app.anotelly.windows.canvas

import app.anotelly.core.ink.InkSample
import kotlin.math.sqrt

/**
 * Handwriting prediction for the live layer (batch C pen setting): a short tail drawn ahead of
 * the pen from its recent speed, so ink keeps up with fast writing. Only drawn, never stored;
 * the next real sample replaces it. Pen input itself is not touched.
 */
internal object InkPrediction {
    /** How far ahead to guess, in ms (about one frame at 60 Hz). */
    const val AHEAD_MS = 16f
    /** Speed is measured over at least this much recent input, in ms. */
    private const val WINDOW_MS = 24L

    /**
     * Up to two points ahead of the last of [live] (page units), at most [maxDistance] page
     * units away. Empty when there is too little input or the pen is still.
     */
    fun predict(live: List<InkSample>, maxDistance: Float): List<InkSample> {
        if (live.size < 3) return emptyList()
        val last = live[live.size - 1]
        var k = live.size - 2
        while (k > 0 && last.timeMs - live[k].timeMs < WINDOW_MS) k--
        val from = live[k]
        val dt = (last.timeMs - from.timeMs).toFloat()
        if (dt <= 0f) return emptyList()
        var dx = (last.x - from.x) / dt * AHEAD_MS
        var dy = (last.y - from.y) / dt * AHEAD_MS
        val d = sqrt(dx * dx + dy * dy)
        if (d < 1e-3f) return emptyList()
        if (d > maxDistance) { dx *= maxDistance / d; dy *= maxDistance / d }
        return listOf(0.5f, 1f).map { f ->
            InkSample(last.x + dx * f, last.y + dy * f, last.pressure, last.tiltRad, last.azimuthRad, last.timeMs + (AHEAD_MS * f).toLong())
        }
    }
}
