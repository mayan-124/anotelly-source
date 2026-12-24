package app.anotelly.windows.debug

import app.anotelly.windows.input.PenEvent
import app.anotelly.windows.input.PenPhase

/**
 * Counters for the debug overlay. Written from input threads, read by the overlay 10× a
 * second, so the input path never waits on recomposition. All methods are synchronized;
 * each call is a few field writes.
 */
class DebugStats {
    data class Snapshot(
        val last: PenEvent?,
        val inRange: Boolean,
        val samplesPerSec: Int,
        val contactSamplesPerSec: Int,
        val historicalPerSec: Int,
        val latency: Latency?,
        val osDelay: Latency?,
        val maxPressureSeen: Float,
        val drawMs: Float,
        val strokes: Int,
        val backendStatus: String,
        val seen: Seen,
    )

    /** What has been seen from the pen since the last reset, for the tablet report. */
    data class Seen(
        var tiltXMin: Float = Float.NaN, var tiltXMax: Float = Float.NaN,
        var tiltYMin: Float = Float.NaN, var tiltYMax: Float = Float.NaN,
        var hover: Boolean = false, var leave: Boolean = false,
        var barrel: Boolean = false, var barrel2: Boolean = false, var eraser: Boolean = false,
        var minContactPressure: Float = Float.NaN,
        var maxContactSamplesPerSec: Int = 0,
    )

    data class Latency(val count: Int, val avg: Float, val p50: Float, val p95: Float, val max: Float)

    private val window = RateWindow()
    private val contactWindow = RateWindow()
    private val historicalWindow = RateWindow()
    private val latencies = Ring(600)
    private val osDelays = Ring(600)
    private var last: PenEvent? = null
    private var lastPen: PenEvent? = null
    private var lastPenNanos = 0L
    private var explicitLeave = false
    private var maxPressure = 0f
    private var seen = Seen()
    private var drawMs = 0f
    private var strokes = 0
    var backendStatus = ""
        @Synchronized set
        @Synchronized get

    @Synchronized
    fun onEvent(e: PenEvent) {
        val now = e.receivedNanos
        window.hit(now)
        if (e.inContact) contactWindow.hit(now)
        if (e.historical) historicalWindow.hit(now)
        last = e
        if (e.kind != app.anotelly.core.ink.PointerKind.Mouse) {
            lastPen = e
            lastPenNanos = now
            explicitLeave = e.phase == PenPhase.Leave
        }
        e.pressure?.let { if (e.inContact && it > maxPressure) maxPressure = it }
        if (e.kind != app.anotelly.core.ink.PointerKind.Mouse) {
            e.tiltXDeg?.let { seen.tiltXMin = minOf(seen.tiltXMin.orInf(), it); seen.tiltXMax = maxOf(seen.tiltXMax.orNegInf(), it) }
            e.tiltYDeg?.let { seen.tiltYMin = minOf(seen.tiltYMin.orInf(), it); seen.tiltYMax = maxOf(seen.tiltYMax.orNegInf(), it) }
            if (e.phase == PenPhase.Hover) seen.hover = true
            if (e.phase == PenPhase.Leave) seen.leave = true
            if (e.barrel) seen.barrel = true
            if (e.barrel2) seen.barrel2 = true
            if (e.eraser) seen.eraser = true
            if (e.inContact) e.pressure?.let { seen.minContactPressure = minOf(seen.minContactPressure.orInf(), it) }
            if (e.inContact) seen.maxContactSamplesPerSec = maxOf(seen.maxContactSamplesPerSec, contactWindow.rate(now))
        }
        e.osDelayMs?.let { if (it in 0f..1000f) osDelays.add(it) }
    }

    /** True if a pen (not mouse) event arrived within [graceMs] and no leave followed. */
    @Synchronized
    fun penRecentlyActive(graceMs: Long, nowNanos: Long = System.nanoTime()): Boolean {
        val l = lastPen ?: return false
        if (explicitLeave) return (nowNanos - lastPenNanos) < graceMs * 1_000_000
        return (nowNanos - lastPenNanos) < graceMs * 1_000_000 || l.inContact
    }

    /** Called from draw with the receive times of samples that reached the screen this frame. */
    @Synchronized
    fun onFrameDrawn(drawNanos: Long, receivedNanos: LongArray, count: Int, drawCostMs: Float, strokeCount: Int) {
        for (i in 0 until count) latencies.add((drawNanos - receivedNanos[i]) / 1_000_000f)
        drawMs = drawCostMs
        strokes = strokeCount
    }

    @Synchronized
    fun resetLatency() {
        latencies.clear(); osDelays.clear(); maxPressure = 0f; seen = Seen()
    }

    @Synchronized
    fun snapshot(nowNanos: Long = System.nanoTime()): Snapshot {
        val l = last
        // APIs without a leave event: treat 250 ms of silence as out of range.
        val p = lastPen
        val inRange = p != null && !explicitLeave && (p.inContact || nowNanos - lastPenNanos < 250_000_000)
        return Snapshot(
            last = l,
            inRange = inRange,
            samplesPerSec = window.rate(nowNanos),
            contactSamplesPerSec = contactWindow.rate(nowNanos),
            historicalPerSec = historicalWindow.rate(nowNanos),
            latency = latencies.summary(),
            osDelay = osDelays.summary(),
            maxPressureSeen = maxPressure,
            drawMs = drawMs,
            strokes = strokes,
            backendStatus = backendStatus,
            seen = seen.copy(),
        )
    }

    /** Events in the last second. */
    private class RateWindow {
        private val times = LongArray(4096)
        private var head = 0
        private var size = 0
        fun hit(t: Long) {
            times[(head + size) % times.size] = t
            if (size < times.size) size++ else head = (head + 1) % times.size
        }
        fun rate(now: Long): Int {
            while (size > 0 && now - times[head] > 1_000_000_000L) { head = (head + 1) % times.size; size-- }
            return size
        }
    }

    internal class Ring(cap: Int) {
        private val v = FloatArray(cap)
        private var n = 0
        private var i = 0
        fun add(x: Float) { v[i] = x; i = (i + 1) % v.size; if (n < v.size) n++ }
        fun clear() { n = 0; i = 0 }
        fun summary(): Latency? {
            if (n == 0) return null
            val s = v.copyOf(n).also { it.sort() }
            return Latency(n, s.average().toFloat(), s[n / 2], s[((n - 1) * 95) / 100], s[n - 1])
        }
    }
}

private fun Float.orInf() = if (isNaN()) Float.POSITIVE_INFINITY else this
private fun Float.orNegInf() = if (isNaN()) Float.NEGATIVE_INFINITY else this
