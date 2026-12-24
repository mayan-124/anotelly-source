package app.anotelly.core.ink

import app.anotelly.core.model.BrushSpec
import app.anotelly.core.model.Stroke
import app.anotelly.core.model.StrokePoints
import app.anotelly.core.model.newId
import kotlin.math.sqrt

/** Kind of pointer that produced input. Names fixed by the build plan. */
enum class PointerKind { Stylus, Finger, Tablet, Mouse, StylusEraser }

val PointerKind.isPen: Boolean
    get() = this == PointerKind.Stylus || this == PointerKind.StylusEraser || this == PointerKind.Tablet

/** The one stroke-sample format every device is converted to. Coordinates in page units. */
data class InkSample(
    val x: Float,
    val y: Float,
    val pressure: Float,
    val tiltRad: Float,
    val azimuthRad: Float,
    val timeMs: Long,
)

/** A raw sample as a platform delivers it, before normalisation. */
data class RawPenEvent(
    val kind: PointerKind,
    val x: Float,
    val y: Float,
    /** Raw device pressure, or null when the device has none (finger, mouse). */
    val pressure: Float?,
    val tiltRad: Float = 0f,
    val azimuthRad: Float = 0f,
    val timeMs: Long,
    /** True for the first sample of a stroke. */
    val down: Boolean = false,
)

interface InputNormalizer {
    fun onRaw(event: RawPenEvent): List<InkSample>
}

/**
 * Default normalizer: passes real pressure through (clamped 0..1) and simulates pressure from
 * speed for devices without it (perfect_freehand style: faster = thinner).
 */
class DefaultInputNormalizer : InputNormalizer {
    private val simulated = SimulatedPressure()

    override fun onRaw(event: RawPenEvent): List<InkSample> {
        if (event.down) simulated.reset()
        val p = event.pressure?.coerceIn(0f, 1f) ?: simulated.next(event.x, event.y, event.timeMs)
        return listOf(InkSample(event.x, event.y, p, event.tiltRad, event.azimuthRad, event.timeMs))
    }
}

/** Speed-based pressure for inputs without a sensor. Smoothed so width changes gently. */
class SimulatedPressure(
    private val maxSpeed: Float = 2.0f, // page units per ms at which pressure bottoms out
    private val minPressure: Float = 0.25f,
    private val smoothing: Float = 0.3f,
) {
    private var lastX = 0f
    private var lastY = 0f
    private var lastT = Long.MIN_VALUE
    private var value = 0.5f

    fun reset() { lastT = Long.MIN_VALUE; value = 0.5f }

    fun next(x: Float, y: Float, t: Long): Float {
        if (lastT != Long.MIN_VALUE) {
            val dt = (t - lastT).coerceAtLeast(1).toFloat()
            val dx = x - lastX
            val dy = y - lastY
            val speed = sqrt(dx * dx + dy * dy) / dt
            val target = 1f - (speed / maxSpeed).coerceIn(0f, 1f) * (1f - minPressure)
            value += (target - value) * smoothing
        }
        lastX = x; lastY = y; lastT = t
        return value
    }
}

/**
 * A display layer for live ink. Each platform implements it so the display can be swapped
 * without touching notebook logic. (Android's Jetpack Ink view consumes MotionEvents
 * directly for latency; see docs/phase1-pen-spike.md.)
 */
interface InkSurface {
    fun beginStroke(brush: BrushSpec, first: InkSample)
    fun extendStroke(samples: List<InkSample>)
    /** Hands the dry stroke to core-model. */
    fun finishStroke(): Stroke
    fun cancelStroke()
}

/** Collects samples into a model [Stroke]; shared by [InkSurface] implementations. */
class StrokeRecorder {
    private var brush: BrushSpec? = null
    private var startMs = 0L
    private var builder = StrokePoints.Builder()

    val isActive get() = brush != null

    fun begin(brush: BrushSpec, first: InkSample) {
        this.brush = brush
        startMs = first.timeMs
        builder = StrokePoints.Builder()
        add(first)
    }

    fun add(s: InkSample) {
        builder.add(s.x, s.y, s.pressure, s.tiltRad, s.azimuthRad, (s.timeMs - startMs).toInt())
    }

    fun finish(id: String = newId()): Stroke {
        val b = checkNotNull(brush) { "No stroke in progress" }
        brush = null
        return Stroke(id, b, builder.build())
    }

    fun cancel() { brush = null }
}
