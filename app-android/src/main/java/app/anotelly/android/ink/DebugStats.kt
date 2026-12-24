package app.anotelly.android.ink

import android.view.MotionEvent

/**
 * Plain mutable counters written from the input path (UI thread) with no allocation.
 * The overlay polls [snapshot] a few times per second, so updating stats never
 * triggers recomposition on every input event.
 */
class DebugStats {
    private var tool: PointerKind? = null
    private var pressure = 0f
    private var tiltRad = 0f
    private var orientationRad = 0f
    private var hovering = false
    private var activeStrokes = 0

    private var windowStartMs = 0L
    private var windowEvents = 0
    private var windowSamples = 0
    private var eventsPerSec = 0f
    private var samplesPerSec = 0f

    var fingerRejected = 0
        private set
    var fingerCancelledByPalmRule = 0
        private set

    fun onPointer(event: MotionEvent, index: Int) {
        tool = event.pointerKindAt(index)
        pressure = event.getPressure(index)
        tiltRad = event.getAxisValue(MotionEvent.AXIS_TILT, index)
        orientationRad = event.getOrientation(index)
    }

    /** Counts the event and every batched (historical) sample it carries. */
    fun onMove(event: MotionEvent) {
        onPointer(event, 0)
        val now = event.eventTime
        if (windowStartMs == 0L) windowStartMs = now
        windowEvents += 1
        windowSamples += event.historySize + 1
        val elapsed = now - windowStartMs
        if (elapsed >= 500) {
            eventsPerSec = windowEvents * 1000f / elapsed
            samplesPerSec = windowSamples * 1000f / elapsed
            windowStartMs = now
            windowEvents = 0
            windowSamples = 0
        }
    }

    fun onHover(event: MotionEvent, inRange: Boolean) {
        onPointer(event, 0)
        hovering = inRange
    }

    fun onStrokeCountChanged(count: Int) {
        activeStrokes = count
    }

    fun onFingerRejected() {
        fingerRejected++
    }

    fun onFingerCancelled() {
        fingerCancelledByPalmRule++
    }

    fun resetRateWindow() {
        windowStartMs = 0L
        windowEvents = 0
        windowSamples = 0
    }

    fun snapshot() = Snapshot(
        tool = tool?.name ?: "—",
        pressure = pressure,
        tiltDeg = Math.toDegrees(tiltRad.toDouble()).toFloat(),
        orientationDeg = Math.toDegrees(orientationRad.toDouble()).toFloat(),
        hovering = hovering,
        activeStrokes = activeStrokes,
        eventsPerSec = eventsPerSec,
        samplesPerSec = samplesPerSec,
        fingerRejected = fingerRejected,
        fingerCancelled = fingerCancelledByPalmRule,
    )

    data class Snapshot(
        val tool: String,
        val pressure: Float,
        val tiltDeg: Float,
        val orientationDeg: Float,
        val hovering: Boolean,
        val activeStrokes: Int,
        val eventsPerSec: Float,
        val samplesPerSec: Float,
        val fingerRejected: Int,
        val fingerCancelled: Int,
    )
}
