package app.anotelly.core.ui

import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.ln

/**
 * Finger or pen-free pan velocity from recent samples (screen px and a clock in ms). Only the
 * last [WINDOW_MS] count; a pause before release (the finger rested) gives zero.
 */
class VelocityTracker {
    private val ts = LongArray(CAPACITY)
    private val xs = FloatArray(CAPACITY)
    private val ys = FloatArray(CAPACITY)
    private var n = 0

    fun reset() { n = 0 }

    /** Adds the position of the pan at [timeMs]. */
    fun add(timeMs: Long, x: Float, y: Float) {
        if (n > 0 && timeMs < ts[(n - 1) % CAPACITY]) return
        ts[n % CAPACITY] = timeMs; xs[n % CAPACITY] = x; ys[n % CAPACITY] = y
        n++
    }

    /** Velocity in px/s at [nowMs], or (0, 0). */
    fun velocity(nowMs: Long): Pair<Float, Float> {
        if (n < 2) return 0f to 0f
        val last = ts[(n - 1) % CAPACITY]
        if (nowMs - last > REST_MS) return 0f to 0f
        var first = n - 1
        val lowest = maxOf(0, n - CAPACITY)
        while (first > lowest && last - ts[(first - 1) % CAPACITY] <= WINDOW_MS) first--
        val dt = (last - ts[first % CAPACITY]).toFloat()
        if (dt < 1f) return 0f to 0f
        val vx = (xs[(n - 1) % CAPACITY] - xs[first % CAPACITY]) / dt * 1000f
        val vy = (ys[(n - 1) % CAPACITY] - ys[first % CAPACITY]) / dt * 1000f
        return vx.coerceIn(-MAX_V, MAX_V) to vy.coerceIn(-MAX_V, MAX_V)
    }

    companion object {
        const val CAPACITY = 16
        const val WINDOW_MS = 100L
        const val REST_MS = 80L
        const val MAX_V = 12000f
    }
}

/** A running move of the view to a target transform (ease-out), see [Viewport.animateTo]. */
internal class ViewAnimation(
    val docX: Float, val docY: Float,
    val fromScale: Float, val toScale: Float,
    val fromScreenX: Float, val fromScreenY: Float,
    val toScreenX: Float, val toScreenY: Float,
    val durationMs: Long,
) {
    var startMs = -1L

    /** Progress 0..1 at [nowMs] (the first call starts the clock). */
    fun progress(nowMs: Long): Float {
        if (startMs < 0) startMs = nowMs
        return ((nowMs - startMs).toFloat() / durationMs).coerceIn(0f, 1f)
    }

    fun scaleAt(e: Float): Float = exp(ln(fromScale) + (ln(toScale) - ln(fromScale)) * e)
    fun screenXAt(e: Float) = fromScreenX + (toScreenX - fromScreenX) * e
    fun screenYAt(e: Float) = fromScreenY + (toScreenY - fromScreenY) * e

    companion object {
        /** Ease-out cubic. */
        fun ease(t: Float): Float { val u = 1f - t; return 1f - u * u * u }
    }
}

/** Inertia after a pan: velocity in px/s that decays with friction. */
internal class Fling(var vx: Float, var vy: Float) {
    var lastMs = -1L

    /** Moves for the time since the last call; returns (dx, dy) in px and whether it is still going. */
    fun step(nowMs: Long): Triple<Float, Float, Boolean> {
        if (lastMs < 0) { lastMs = nowMs; return Triple(0f, 0f, true) }
        val dt = ((nowMs - lastMs).coerceIn(0L, 64L)) / 1000f
        lastMs = nowMs
        val k = exp(-dt / TAU)
        // Integral of v·e^(-t/τ) over dt, so the distance does not depend on the frame rate.
        val dx = vx * TAU * (1f - k)
        val dy = vy * TAU * (1f - k)
        vx *= k; vy *= k
        val going = hypot(vx, vy) >= STOP_V
        return Triple(dx, dy, going)
    }

    companion object {
        /** Time constant of the friction, seconds. */
        const val TAU = 0.325f
        const val STOP_V = 20f
        /** Slower than this at release gives no fling. */
        const val MIN_START_V = 150f
    }
}

/** What a double tap (or double click) does. */
enum class DoubleTapAction(val label: String, val detail: String) {
    Off("Off", "A double tap does nothing."),
    FitWidthOrLevel("Fit width and zoom level", "Zooms in to the level you set; again, back to fit width."),
    FitWidthOrFitPage("Fit width and fit page", "Switches between filling the width and showing the whole page."),
}

/** The zoom and scroll settings (saved as one value). */
data class ZoomSettings(
    val doubleTap: DoubleTapAction = DoubleTapAction.FitWidthOrLevel,
    /** The zoom a double tap goes to, percent of fit width. */
    val level: Int = 200,
    val animate: Boolean = true,
    val fling: Boolean = true,
    val remember: Boolean = true,
    /** Changing a page's size scales its writing with it (the size dialog's starting choice). */
    val scaleOnResize: Boolean = false,
) {
    fun clamped() = copy(level = level.coerceIn(MIN_LEVEL, MAX_LEVEL))

    fun encode() = "${doubleTap.name}|$level|$animate|$fling|$remember|$scaleOnResize"

    companion object {
        const val MIN_LEVEL = 110
        const val MAX_LEVEL = 800
        val LEVELS = listOf(125, 150, 200, 300, 400)

        fun decode(text: String?): ZoomSettings {
            val p = text.orEmpty().split('|')
            return ZoomSettings(
                DoubleTapAction.entries.firstOrNull { it.name == p.getOrNull(0) } ?: DoubleTapAction.FitWidthOrLevel,
                p.getOrNull(1)?.toIntOrNull() ?: 200,
                p.getOrNull(2) != "false",
                p.getOrNull(3) != "false",
                p.getOrNull(4) != "false",
                p.getOrNull(5) == "true",
            ).clamped()
        }
    }
}

/**
 * Where a notebook was left: zoom relative to fit width, the page at the top of the view, and
 * how far into that page (page units) and sideways from the centre. Saved per notebook.
 */
data class ViewMemory(val relZoom: Float, val pageId: String, val pageIndex: Int, val yInPage: Float, val dxFromCentre: Float) {
    fun encode() = "v1;$relZoom;$pageId;$pageIndex;$yInPage;$dxFromCentre"

    companion object {
        fun decode(text: String?): ViewMemory? {
            val p = text?.split(';') ?: return null
            if (p.size < 6 || p[0] != "v1") return null
            val z = p[1].toFloatOrNull()?.takeIf { it.isFinite() && it > 0f } ?: return null
            val i = p[3].toIntOrNull() ?: return null
            val y = p[4].toFloatOrNull()?.takeIf { it.isFinite() } ?: return null
            val dx = p[5].toFloatOrNull()?.takeIf { it.isFinite() } ?: return null
            return ViewMemory(z, p[2], i, y, dx)
        }

        fun key(notebookId: String) = "view.$notebookId"
    }
}

/** Zoom steps offered by the zoom menu, percent of fit width. */
val ZOOM_PRESETS = listOf(50, 75, 100, 150, 200, 300, 400, 600)
