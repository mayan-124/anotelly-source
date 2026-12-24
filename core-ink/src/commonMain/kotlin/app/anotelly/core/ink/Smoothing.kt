package app.anotelly.core.ink

import kotlin.math.min
import kotlin.math.sqrt

/**
 * Live-input smoothing for platforms that draw their own wet ink (Windows; Android uses Jetpack
 * Ink's own). An adaptive moving average ("streamline"): slow, careful movement, where sensor
 * jitter shows, is smoothed most; fast movement, where lag would show, is smoothed least.
 * Pressure gets a lighter average of its own. Tilt and azimuth pass through.
 *
 * Use one instance per stroke: [reset] on pen down, [add] for each sample, and [finish] with
 * the pen-up sample so the stroke ends exactly where the pen lifted.
 */
class StrokeSmoother(
    /** 0 = off, 0.9 = heavy. Weight kept from the previous point at low speed. */
    var streamline: Float = 0.4f,
    /** 0 = off. Weight kept from the previous pressure. */
    var pressureSmoothing: Float = 0.25f,
    /** Speed (page units per ms) at and above which smoothing drops to a quarter. */
    private val fastSpeed: Float = 1.5f,
) {
    private var last: InkSample? = null
    private var lastRawX = 0f
    private var lastRawY = 0f

    fun reset() {
        last = null
    }

    fun add(s: InkSample): InkSample {
        val prev = last
        if (prev == null) {
            last = s; lastRawX = s.x; lastRawY = s.y
            return s
        }
        val dt = (s.timeMs - prev.timeMs).coerceAtLeast(1).toFloat()
        val dx = s.x - lastRawX
        val dy = s.y - lastRawY
        val speed = sqrt(dx * dx + dy * dy) / dt
        val keep = streamline.coerceIn(0f, 0.95f) * (1f - 0.75f * min(1f, speed / fastSpeed))
        val pKeep = pressureSmoothing.coerceIn(0f, 0.95f)
        val out = InkSample(
            x = prev.x + (s.x - prev.x) * (1f - keep),
            y = prev.y + (s.y - prev.y) * (1f - keep),
            pressure = prev.pressure + (s.pressure - prev.pressure) * (1f - pKeep),
            tiltRad = s.tiltRad,
            azimuthRad = s.azimuthRad,
            timeMs = s.timeMs,
        )
        last = out; lastRawX = s.x; lastRawY = s.y
        return out
    }

    /** The last point of a stroke: the raw position, with smoothed pressure. Resets. */
    fun finish(s: InkSample): InkSample {
        val prev = last
        reset()
        if (prev == null) return s
        val pKeep = pressureSmoothing.coerceIn(0f, 0.95f)
        return s.copy(pressure = prev.pressure + (s.pressure - prev.pressure) * (1f - pKeep))
    }
}
