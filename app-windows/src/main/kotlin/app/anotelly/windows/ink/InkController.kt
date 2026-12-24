package app.anotelly.windows.ink

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import app.anotelly.core.ink.BrushCatalog
import app.anotelly.core.ink.DefaultInputNormalizer
import app.anotelly.core.ink.Eraser
import app.anotelly.core.ink.InkSample
import app.anotelly.core.ink.PointerKind
import app.anotelly.core.ink.PressureCurve
import app.anotelly.core.ink.RawPenEvent
import app.anotelly.core.ink.StrokeOutline
import app.anotelly.core.ink.StrokeRecorder
import app.anotelly.core.ink.StrokeSmoother
import app.anotelly.core.model.BrushSpec
import app.anotelly.core.model.Stroke
import app.anotelly.core.model.StrokePoints
import app.anotelly.windows.debug.DebugStats
import app.anotelly.windows.input.PenEvent
import app.anotelly.windows.input.PenPhase
import java.util.concurrent.atomic.AtomicLong

/**
 * Turns pen events into strokes with the shared core-ink pipeline (normalizer → smoother →
 * recorder, pressure → width through [BrushCatalog] and [PressureCurve], outline through
 * [StrokeOutline]) and draws them on a Compose canvas.
 *
 * [onEvent] runs on whatever thread the backend uses (the Windows message thread for the JNA
 * hooks, the EDT for mouse); [draw] runs on the EDT. One lock
 * guards the stroke data; each side holds it for microseconds.
 *
 * Coordinates: events arrive in window pixels; strokes are stored in page units
 * (pixels / [pxPerUnit]) as the note format expects.
 */
class InkController(private val stats: DebugStats) {
    private val lock = Any()

    @Volatile var pxPerUnit = 1.5f
    @Volatile var curve: PressureCurve = PressureCurve.Linear
    @Volatile var baseWidth = BrushCatalog.pen.defaultWidth * 1.5f
    @Volatile var streamline = 0.4f
    /** A pen-down with the side (barrel) button held erases, as in most note apps. */
    @Volatile var barrelErases = true
    /** Pen-downs above this y (the toolbar) do not start strokes. */
    @Volatile var excludeTopPx = 0f

    /** Bumped on every change; the canvas redraws on the next frame when it moves. */
    val version = AtomicLong()

    private val brush get() = BrushSpec(BrushCatalog.pen.id, 0xFF1A1A1A.toInt(), baseWidth)
    private val normalizer = DefaultInputNormalizer()
    private val smoother = StrokeSmoother()
    private val recorder = StrokeRecorder()
    private val live = ArrayList<InkSample>(1024)
    private var erasing = false
    private var activeFromMouse = false
    private var lastEraseX = 0f
    private var lastEraseY = 0f
    private val dry = ArrayList<Dry>()
    private var pending = LongArray(1024)
    private var pendingCount = 0

    private class Dry(val stroke: Stroke) {
        var path: Path? = null
        var pathScale = 0f
    }

    /** Self-test trace of what the controller did with each event; null = off. */
    @Volatile var trace: MutableList<String>? = null

    fun onEvent(e: PenEvent) {
        synchronized(lock) {
            trace?.add("${e.phase} ${e.kind} %.0f,%.0f active=${recorder.isActive} [${Thread.currentThread().name}]".format(e.x, e.y))
            val fromMouse = e.kind == PointerKind.Mouse
            if ((recorder.isActive || erasing) && fromMouse != activeFromMouse) {
                // Mouse (Compose) and pen (backend thread) events can interleave: the pen's own
                // promoted mouse messages may start a mouse stroke a moment before the backend
                // reports the pen. A pen-down replaces that stroke; anything else from the other
                // source is ignored until the active stroke ends.
                if (fromMouse || e.phase != PenPhase.Down) return
                recorder.cancel(); live.clear(); erasing = false
            }
            if (e.phase == PenPhase.Down) activeFromMouse = fromMouse
            when (e.phase) {
                PenPhase.Down -> if (e.y >= excludeTopPx) begin(e)
                PenPhase.Move -> if (recorder.isActive || erasing) extend(e)
                    else if (e.y >= excludeTopPx) { activeFromMouse = fromMouse; begin(e) }
                PenPhase.Up -> end(e)
                // A lost pen-up (the pen left range or the backend changed): keep what was drawn.
                PenPhase.Leave -> end(null)
                PenPhase.Hover -> if (recorder.isActive || erasing) end(null)
            }
            if (e.inContact && (recorder.isActive || erasing)) {
                if (pendingCount == pending.size) pending = pending.copyOf(pending.size * 2)
                pending[pendingCount++] = e.receivedNanos
            }
        }
        version.incrementAndGet()
    }

    fun clear() {
        synchronized(lock) {
            dry.clear(); live.clear(); recorder.cancel(); erasing = false
        }
        version.incrementAndGet()
    }

    val strokeCount get() = synchronized(lock) { dry.size }

    internal fun strokesForTest(): List<Stroke> = synchronized(lock) { dry.map { it.stroke } }

    private fun sample(e: PenEvent): InkSample {
        val raw = RawPenEvent(
            kind = e.kind,
            x = e.x / pxPerUnit,
            y = e.y / pxPerUnit,
            pressure = e.pressure,
            tiltRad = e.tiltRad,
            azimuthRad = e.azimuthRad,
            timeMs = e.receivedNanos / 1_000_000,
            down = e.phase == PenPhase.Down,
        )
        return normalizer.onRaw(raw).first()
    }

    private fun begin(e: PenEvent) {
        end(null)
        if (e.eraser || (barrelErases && e.barrel)) {
            erasing = true
            lastEraseX = e.x / pxPerUnit; lastEraseY = e.y / pxPerUnit
            erase(lastEraseX, lastEraseY)
            return
        }
        smoother.streamline = streamline
        smoother.reset()
        val s = smoother.add(sample(e.copy(phase = PenPhase.Down)))
        recorder.begin(brush, s)
        live.clear(); live += s
    }

    private fun extend(e: PenEvent) {
        if (erasing) {
            erase(e.x / pxPerUnit, e.y / pxPerUnit)
            return
        }
        val s = smoother.add(sample(e))
        recorder.add(s); live += s
    }

    private fun end(e: PenEvent?) {
        if (erasing) {
            erasing = false
            return
        }
        if (!recorder.isActive) return
        if (e != null) {
            val s = smoother.finish(sample(e))
            recorder.add(s); live += s
        } else {
            smoother.reset()
        }
        dry += Dry(recorder.finish())
        live.clear()
    }

    private fun erase(x: Float, y: Float) {
        val radius = 6f
        val hit = Eraser.strokesHitAlong(dry.map { it.stroke }, lastEraseX, lastEraseY, x, y, radius).toHashSet()
        if (hit.isNotEmpty()) dry.removeAll { it.stroke.id in hit }
        lastEraseX = x; lastEraseY = y
    }

    /** Draws dry strokes (cached paths) and the live stroke. EDT only. */
    fun draw(scope: DrawScope) {
        val start = System.nanoTime()
        val color = Color(0xFF1A1A1A)
        var received: LongArray
        var count: Int
        var strokes: Int
        synchronized(lock) {
            val scale = pxPerUnit
            for (d in dry) {
                val p = d.path?.takeIf { d.pathScale == scale } ?: pathOf(d.stroke, scale).also { d.path = it; d.pathScale = scale }
                scope.drawPath(p, color)
            }
            if (live.isNotEmpty()) {
                val b = StrokePoints.Builder(live.size)
                val t0 = live[0].timeMs
                for (s in live) b.add(s.x, s.y, s.pressure, s.tiltRad, s.azimuthRad, (s.timeMs - t0).toInt())
                scope.drawPath(pathOf(Stroke("live", brush, b.build()), scale), color)
            }
            received = pending.copyOf(pendingCount)
            count = pendingCount
            pendingCount = 0
            strokes = dry.size
        }
        val now = System.nanoTime()
        stats.onFrameDrawn(now, received, count, (now - start) / 1_000_000f, strokes)
    }

    private fun pathOf(stroke: Stroke, scale: Float): Path {
        val poly = StrokeOutline.polygon(stroke, curve)
        val path = Path()
        if (poly.size < 6) return path
        path.moveTo(poly[0] * scale, poly[1] * scale)
        var i = 2
        while (i < poly.size) { path.lineTo(poly[i] * scale, poly[i + 1] * scale); i += 2 }
        path.close()
        return path
    }

    /** Forces dry paths to rebuild (after the pressure curve changes). */
    fun invalidatePaths() {
        synchronized(lock) { dry.forEach { it.path = null } }
        version.incrementAndGet()
    }
}
