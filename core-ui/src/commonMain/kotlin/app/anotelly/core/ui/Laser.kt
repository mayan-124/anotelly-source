package app.anotelly.core.ui

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.DrawScope
import kotlin.time.TimeSource

/** Laser pointer: a fading trail, or only a dot. */
enum class LaserMode(val label: String) { Trail("Trail"), Dot("Dot only") }

/** Laser colours (ARGB): red, orange, yellow, green, blue, magenta. */
val LASER_COLORS = listOf(
    0xFFFF1744.toInt(), 0xFFFF9100.toInt(), 0xFFFFEA00.toInt(), 0xFF00E676.toInt(), 0xFF2979FF.toInt(), 0xFFF50057.toInt(),
)

/** Laser sizes in screen dp, with their labels. */
val LASER_SIZES = listOf(2.5f to "S", 3.5f to "M", 6f to "L")

/** Fade-time choices in ms. */
val LASER_FADES = listOf(500, 1000, 1500, 2000, 3000, 5000)

const val DEFAULT_LASER_FADE_MS = 1500

/** Points per drawn chunk of the trail. */
private const val CHUNK = 12

/**
 * The laser pointer (batch C). Its trail is kept here, in memory only: it is never put on a page,
 * never saved and never enters undo. Points are in document coordinates (see [Viewport.toDocX]),
 * so the trail stays on the content it points at while the view scrolls or zooms. Every point
 * fades out [fadeMs] after it was drawn; while the pen rests, the dot under it stays lit.
 * UI thread only.
 */
@Stable
class LaserState(private val now: () -> Long = monotonicMs()) {
    var color by mutableStateOf(LASER_COLORS[0])
    var sizeDp by mutableStateOf(LASER_SIZES[1].first)
    var fadeMs by mutableStateOf(DEFAULT_LASER_FADE_MS)
    var mode by mutableStateOf(LaserMode.Trail)

    /** Bumped on every change and every animation tick, so the layer redraws. */
    var frame by mutableLongStateOf(0L)
        private set

    /** True from a press until the trail has fully faded; the layer animates while it is. */
    var animating by mutableStateOf(false)
        private set

    class Point(val x: Float, val y: Float, val timeMs: Long)

    private val trails = ArrayList<ArrayList<Point>>()
    private var down = false

    /** The trails being shown, oldest first (read-only view for drawing and tests). */
    val visibleTrails: List<List<Point>> get() = trails

    val isPressed: Boolean get() = down

    fun begin(x: Float, y: Float) {
        down = true
        trails += arrayListOf(Point(x, y, now()))
        animating = true
        frame++
    }

    fun move(x: Float, y: Float) {
        if (!down) return
        val t = trails.lastOrNull() ?: return
        val p = Point(x, y, now())
        if (mode == LaserMode.Dot) { t.clear(); t += p } else t += p
        frame++
    }

    fun end(x: Float, y: Float) {
        if (!down) return
        move(x, y)
        down = false
        // The head starts fading now, not when it was drawn.
        val t = trails.lastOrNull()
        if (t != null && t.isNotEmpty()) { val h = t.last(); t[t.size - 1] = Point(h.x, h.y, now()) }
        frame++
    }

    /** Removes everything at once (tool change, notebook closed). */
    fun clear() {
        trails.clear()
        down = false
        animating = false
        frame++
    }

    /** 1 for a point drawn just now, falling to 0 at [fadeMs]; the held head stays at 1. */
    fun alpha(p: Point, trail: List<Point>): Float {
        if (down && trail === trails.lastOrNull() && p === trail.last()) return 1f
        val age = (now() - p.timeMs).toFloat() / fadeMs.coerceAtLeast(1)
        if (age >= 1f) return 0f
        // Stays bright for the first part, then eases out.
        val k = ((age - 0.35f) / 0.65f).coerceIn(0f, 1f)
        return 1f - k * k
    }

    /**
     * One animation step: drops faded points and trails, then reports whether anything is still
     * showing (the layer keeps animating while it is).
     */
    fun tick(): Boolean {
        val t = now()
        val limit = fadeMs.coerceAtLeast(1)
        val it = trails.iterator()
        while (it.hasNext()) {
            val trail = it.next()
            val held = down && trail === trails.last()
            val head = if (held) trail.lastOrNull() else null
            trail.removeAll { p -> p !== head && t - p.timeMs >= limit }
            if (trail.isEmpty()) it.remove()
        }
        frame++
        val active = down || trails.isNotEmpty()
        if (!active) animating = false
        return active
    }

    companion object {
        fun monotonicMs(): () -> Long {
            val origin = TimeSource.Monotonic.markNow()
            return { origin.elapsedNow().inWholeMilliseconds }
        }
    }
}

/**
 * Draws the laser over the page (screen px) as a thin neon line: a soft glow, a line in the laser
 * colour and a white core. The trail is rounded into a smooth curve (corner cutting) so a
 * quickly drawn zig-zag still looks like one flowing line.
 */
fun DrawScope.drawLaser(editor: EditorState, density: Float) {
    val laser = editor.laser
    @Suppress("UNUSED_EXPRESSION") laser.frame
    val vp = editor.viewport
    val core = Color(laser.color)
    val w = laser.sizeDp * density
    for (trail in laser.visibleTrails) {
        if (trail.isEmpty()) continue
        val n = trail.size
        val xs = FloatArray(n) { vp.toScreenX(trail[it].x) }
        val ys = FloatArray(n) { vp.toScreenY(trail[it].y) }
        val al = FloatArray(n) { laser.alpha(trail[it], trail) }
        val (sx, sy, sa) = smoothTrail(xs, ys, al)
        if (sx.size == 1) {
            if (sa[0] > 0f) neonCap(core, w, Offset(sx[0], sy[0]), sa[0])
            continue
        }
        // Chunks of a few points, each at its points' average fade; chunks share their end points.
        var start = 0
        while (start < sx.size - 1) {
            val end = minOf(sx.size - 1, start + CHUNK)
            var sum = 0f
            val path = Path()
            for (k in start..end) {
                sum += sa[k]
                if (k == start) path.moveTo(sx[k], sy[k]) else path.lineTo(sx[k], sy[k])
            }
            val a = sum / (end - start + 1)
            if (a > 0.01f) neonPath(path, core, w, a)
            start = end
        }
        // Flat joins between chunks (round ones overlap into beads); round off the real ends.
        if (sa[0] > 0.01f) neonCap(core, w, Offset(sx[0], sy[0]), sa[0])
        val l = sx.size - 1
        if (sa[l] > 0.01f) neonCap(core, w, Offset(sx[l], sy[l]), sa[l])
    }
}

private fun DrawScope.neonPath(path: Path, core: Color, w: Float, a: Float) {
    fun line(c: Color, width: Float) = drawPath(path, c, style = Stroke(width, cap = StrokeCap.Butt, join = StrokeJoin.Round))
    // Glow: wide and faint, then narrower and stronger.
    line(core.copy(alpha = GLOW_OUTER * a), w * 4.2f)
    line(core.copy(alpha = GLOW_INNER * a), w * 2.4f)
    // The coloured line, then its white core.
    line(core.copy(alpha = a), w)
    line(Color.White.copy(alpha = a), w * CORE)
}

/** A round end for [neonPath]: half-discs of each layer. */
private fun DrawScope.neonCap(core: Color, w: Float, o: Offset, a: Float) {
    drawCircle(core.copy(alpha = GLOW_OUTER * a), w * 2.1f, o)
    drawCircle(core.copy(alpha = GLOW_INNER * a), w * 1.2f, o)
    drawCircle(core.copy(alpha = a), w / 2f, o)
    drawCircle(Color.White.copy(alpha = a), w * CORE / 2f, o)
}

private const val GLOW_OUTER = 0.08f
private const val GLOW_INNER = 0.18f
private const val CORE = 0.5f

/**
 * Two rounds of corner cutting (each segment's 1/4 and 3/4 points), keeping both ends. Returns the
 * smoothed x, y and fade values.
 */
internal fun smoothTrail(xs: FloatArray, ys: FloatArray, alpha: FloatArray): Triple<FloatArray, FloatArray, FloatArray> {
    var x = xs; var y = ys; var a = alpha
    repeat(2) {
        val n = x.size
        if (n < 3) return Triple(x, y, a)
        val ox = FloatArray(2 * (n - 1)); val oy = FloatArray(2 * (n - 1)); val oa = FloatArray(2 * (n - 1))
        for (i in 0 until n - 1) {
            val q = 2 * i
            ox[q] = 0.75f * x[i] + 0.25f * x[i + 1]; oy[q] = 0.75f * y[i] + 0.25f * y[i + 1]; oa[q] = 0.75f * a[i] + 0.25f * a[i + 1]
            ox[q + 1] = 0.25f * x[i] + 0.75f * x[i + 1]; oy[q + 1] = 0.25f * y[i] + 0.75f * y[i + 1]; oa[q + 1] = 0.25f * a[i] + 0.75f * a[i + 1]
        }
        // Keep the real ends so the line starts and stops where the pen did.
        ox[0] = x[0]; oy[0] = y[0]; oa[0] = a[0]
        ox[ox.size - 1] = x[n - 1]; oy[oy.size - 1] = y[n - 1]; oa[oa.size - 1] = a[n - 1]
        x = ox; y = oy; a = oa
    }
    return Triple(x, y, a)
}
