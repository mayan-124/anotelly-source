package app.anotelly.windows.canvas

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import app.anotelly.core.ink.DefaultInputNormalizer
import app.anotelly.core.ink.InkSample
import app.anotelly.core.ink.PointerKind
import app.anotelly.core.ink.PressureCurve
import app.anotelly.core.ink.RawPenEvent
import app.anotelly.core.ink.StrokeRecorder
import app.anotelly.core.ink.StrokeSmoother
import app.anotelly.core.ink.stamp.DabEmitter
import app.anotelly.core.ink.stamp.DabRaster
import app.anotelly.core.ink.stamp.StampSeed
import app.anotelly.core.ink.stamp.StampStrokes
import app.anotelly.core.ink.stamp.StampStyle
import app.anotelly.core.model.BrushIds
import app.anotelly.core.model.BrushSpec
import app.anotelly.core.model.Quantization
import app.anotelly.core.model.StampSpec
import app.anotelly.core.model.Stroke
import app.anotelly.core.model.StrokePoints
import app.anotelly.core.ui.EditorState
import app.anotelly.core.ui.Tool
import app.anotelly.windows.debug.DebugStats
import app.anotelly.windows.input.PenEvent
import app.anotelly.windows.input.PenPhase
import java.util.concurrent.atomic.AtomicLong

/** What the ink pipeline reads from the settings at the start of each stroke. */
data class InkPrefs(
    val smoothing: Float = 0.4f,
    val sideButtonErases: Boolean = true,
    val curve: PressureCurve = PressureCurve.Linear,
    /** How much pressure changes width (core-ink PressureStrength); 1 = the brush's range. */
    val strength: Float = app.anotelly.core.ink.PressureStrength.DEFAULT,
    /** When the side button does not erase: holding it draws with the previously picked pen. */
    val sideButtonPreviousPen: Boolean = false,
    /** When the side button does not erase: touching down with it picks a colour from the page. */
    val sideButtonPicksColor: Boolean = false,
)

/**
 * The live (wet) layer of the Windows canvas. Pen samples arrive on the window's message thread
 * (Windows Ink, Wintab), mouse samples on the Swing thread; both come here in window pixels.
 * Samples go through the shared core-ink pipeline (normalizer with simulated pressure for the
 * mouse → [StrokeSmoother] → [StrokeRecorder]) and are stored in page units of the page the
 * stroke started on, as the note format expects.
 *
 * Finished strokes and eraser moves are handed to the [EditorState] on the Swing thread via
 * [post], which logs and autosaves them like on Android. A finished stroke stays on the live layer
 * until the editor has it, so nothing flickers on pen-up.
 *
 * One lock guards the stroke data; the input thread and the draw call each hold it briefly.
 */
class CanvasInk(
    private val editor: EditorState,
    @Volatile var prefs: InkPrefs,
    private val density: Float,
    private val stats: DebugStats? = null,
    /** Runs a block on the Swing thread, in order. */
    private val post: (() -> Unit) -> Unit,
    /** False once the notebook has closed: late posts are dropped. */
    private val isOpen: () -> Boolean = { true },
    /** Told about every stroke start (what, accepted, reason if not), for the input log and status. */
    private val onStrokeStart: (e: PenEvent, what: String, accepted: Boolean, reason: String) -> Unit = { _, _, _, _ -> },
    /**
     * True when the window point under a pen-down belongs to this app (Win32 WindowFromPoint), so
     * Wintab, which sees the pen over every app, does not draw under another window.
     */
    private val ownsPoint: (x: Float, y: Float) -> Boolean = { _, _ -> true },
    /** Dry stamp-stroke images: a finished stamp stroke hands its live pixels over here. */
    private val stamps: StampCache? = null,
) {
    private val lock = Any()

    /** The canvas's bounds in window pixels (set by the canvas when it is laid out). */
    @Volatile var left = 0f
    @Volatile var top = 0f
    @Volatile var width = 0f
    @Volatile var height = 0f


    /** Bumped on every change; the canvas redraws on the next frame when it moves. */
    val version = AtomicLong()
    /** Rung after every change, from any thread: the canvas may be asleep. */
    @Volatile var bell: (() -> Unit)? = null
    private fun changed() { version.incrementAndGet(); bell?.invoke() }

    private class Active(
        val pageIndex: Int,
        val pageId: String,
        val originX: Float,
        val originY: Float,
        val scale: Float,
        val brush: BrushSpec,
        val fromMouse: Boolean,
        val id: String,
        val stamp: LiveStamp?,
    ) {
        /** Wall-clock time of the pen-down, saved with the stroke (used to group words). */
        val startedAt = System.currentTimeMillis()
    }

    /** A stamp brush's live state: its emitter is fed the same (quantised) samples the stroke stores. */
    private class LiveStamp(val emitter: DabEmitter, val style: StampStyle, val argb: Int, val opacity: Float) {
        /** Live samples given to the emitter so far. */
        var fed = 0
        /** Dabs stamped into the wet layer so far. */
        var drawn = 0
    }

    private class Pending(val pageId: String, val stroke: Stroke, val pixels: StampStrokes.Pixels? = null) {
        var image: org.jetbrains.skia.Image? = null
    }

    private val wet = StampLiveLayer()
    private var lastStrokeFrameNanos = 0L

    private val normalizer = DefaultInputNormalizer()
    private val smoother = StrokeSmoother()
    private val recorder = StrokeRecorder()
    private val live = ArrayList<InkSample>(1024)
    private var active: Active? = null
    private var erasing = false
    private var erasingFromMouse = false
    private var lastEraseX = 0f
    private var lastEraseY = 0f
    /** A contact that started outside the canvas: ignore its moves until the next lift. */
    private var rejectedContact = false
    private val pending = ArrayList<Pending>()
    private var received = LongArray(1024)
    private var receivedCount = 0

    val isBusy: Boolean get() = synchronized(lock) { active != null || erasing || toolContact }

    /** From any thread. [e] is in window pixels. */
    fun onEvent(e: PenEvent) {
        synchronized(lock) {
            val fromMouse = e.kind == PointerKind.Mouse
            val busyFromMouse = when {
                active != null -> active!!.fromMouse
                erasing -> erasingFromMouse
                else -> null
            }
            if (busyFromMouse != null && busyFromMouse != fromMouse) {
                // The pen's own promoted mouse events can start a mouse stroke a moment before the
                // pen hook reports the pen. A pen-down replaces that stroke; anything else from the
                // other source waits until the current stroke ends.
                if (fromMouse || e.phase != PenPhase.Down) return
                cancel()
            }
            val lx = e.x - left
            val ly = e.y - top
            if (routeToTool(e, lx, ly, fromMouse)) return@synchronized
            when (e.phase) {
                PenPhase.Down -> {
                    end(null)
                    val why = rejection(e, lx, ly, fromMouse)
                    if (why == null) begin(e, lx, ly, fromMouse) else {
                        rejectedContact = true
                        onStrokeStart(e, "stroke", false, why)
                    }
                }
                PenPhase.Move -> when {
                    active != null || erasing -> extend(e, lx, ly)
                    // A lost pen-down (Wintab can drop one): start on the first contact sample.
                    !fromMouse && !rejectedContact && rejection(e, lx, ly, false) == null -> begin(e, lx, ly, false)
                }
                PenPhase.Up -> { end(e, lx, ly); rejectedContact = false }
                PenPhase.Leave, PenPhase.Hover -> { end(null); rejectedContact = false }
            }
            if (e.inContact && (active != null || erasing)) {
                if (receivedCount == received.size) received = received.copyOf(received.size * 2)
                received[receivedCount++] = e.receivedNanos
            }
        }
        changed()
    }

    /** A pen contact driving the shared tool gestures (lasso and page tools) instead of ink. */
    private var toolContact = false

    /**
     * Pen input while a non-ink tool is selected goes to [EditorState.gestures] on the Swing
     * thread. Returns true when the event was taken. The eraser end and side button still erase.
     */
    private fun routeToTool(e: PenEvent, lx: Float, ly: Float, fromMouse: Boolean): Boolean {
        if (fromMouse) return false // the mouse reaches the gestures through the canvas's pointer handler
        if (!toolContact) {
            val picks = e.barrel && prefs.sideButtonPicksColor && !prefs.sideButtonErases
            if (e.phase != PenPhase.Down || (editor.tools.tool.isInk && !picks) || e.eraser || (prefs.sideButtonErases && e.barrel)) return false
            if (active != null || erasing) return false
            val why = rejection(e, lx, ly, false)
            if (why != null) { onStrokeStart(e, "tool ${editor.tools.tool}", false, why); return true }
            toolContact = true
            onStrokeStart(e, if (picks) "pick colour (side button)" else "tool ${editor.tools.tool}", true, "")
            post {
                if (isOpen()) {
                    if (picks) editor.tools.tool = Tool.Eyedropper
                    editor.gestures.down(lx, ly)
                }
            }
            return true
        }
        when (e.phase) {
            PenPhase.Move, PenPhase.Down -> post { if (isOpen()) editor.gestures.move(lx, ly) }
            PenPhase.Up, PenPhase.Leave, PenPhase.Hover -> {
                toolContact = false
                post { if (isOpen()) editor.gestures.up(lx, ly) }
            }
        }
        return true
    }

    /** Drops the stroke in progress (the notebook closed or the input mode changed). */
    fun cancel() {
        synchronized(lock) {
            recorder.cancel()
            live.clear()
            active = null
            wet.clear()
            if (erasing) {
                erasing = false
                post { if (isOpen()) editor.endErase() }
            }
        }
        changed()
    }

    /**
     * Why a pen-down here must not start a stroke, or null. Pen input bypasses Compose's hit
     * testing, so this checks the canvas bounds (the toolbars are outside them), open dialogs
     * and menus, and other windows on top. None of it depends on the UI thread keeping up.
     */
    private fun rejection(e: PenEvent, lx: Float, ly: Float, fromMouse: Boolean): String? = when {
        lx < 0f || ly < 0f || lx >= width || ly >= height -> "outside the page canvas (%.0f,%.0f in %.0fx%.0f)".format(lx, ly, width, height)
        fromMouse -> null
        editor.overlaysOpen > 0 -> "a dialog or menu is open"
        editor.isBlocked(lx, ly) -> "on a floating control"
        !ownsPoint(e.x, e.y) -> "another window is on top"
        else -> null
    }

    private fun begin(e: PenEvent, lx: Float, ly: Float, fromMouse: Boolean) {
        val vp = editor.viewport
        val layout = vp.layout
        if (layout.size == 0) return
        val p = prefs
        if (e.eraser || (p.sideButtonErases && e.barrel) || editor.tools.tool == Tool.Eraser) {
            erasing = true
            erasingFromMouse = fromMouse
            onStrokeStart(e, if (e.eraser) "erase (eraser end)" else if (e.barrel && p.sideButtonErases) "erase (side button)" else "erase (eraser tool)", true, "")
            lastEraseX = lx
            lastEraseY = ly
            post { if (isOpen()) { editor.beginErase(); eraseAlong(lx, ly, lx, ly) } }
            return
        }
        val i = vp.pageAtScreenY(ly)
        val id = app.anotelly.core.model.newId()
        val t = editor.tools
        // Pen button: with "draw with the previous pen" on, the held side button swaps pens for this stroke.
        var brush = if (e.barrel && p.sideButtonPreviousPen && !p.sideButtonErases && t.tool == Tool.Pen) t.brushFor(t.config(t.previousPenId)) else t.brush()
        var ls: LiveStamp? = null
        if (BrushIds.isStamp(brush.brushId)) {
            // The seed comes from the stroke's id, chosen now so the live dabs are the stored ones.
            val spec = (brush.stamp ?: StampSpec(brush.brushId)).copy(seed = StampSeed.fromId(id))
            brush = brush.copy(stamp = spec)
            val preset = StampStrokes.preset(brush)
            ls = LiveStamp(StampStrokes.emitter(brush, spec.seed, preset), StampStyle(preset), brush.colorArgb, preset.opacity)
            wet.ensure(kotlin.math.ceil(width).toInt(), kotlin.math.ceil(height).toInt())
        }
        val a = Active(i, layout.ids[i], vp.pageOriginX(i), vp.pageOriginY(i), vp.scale, brush, fromMouse, id, ls)
        active = a
        onStrokeStart(e, "stroke ${a.brush.brushId}", true, "")
        smoother.streamline = p.smoothing
        smoother.reset()
        val s = smoother.add(sample(a, e, lx, ly, down = true))
        recorder.begin(a.brush, s)
        live.clear()
        live += s
    }

    private fun extend(e: PenEvent, lx: Float, ly: Float) {
        if (erasing) {
            val x0 = lastEraseX
            val y0 = lastEraseY
            lastEraseX = lx
            lastEraseY = ly
            post { if (isOpen()) eraseAlong(x0, y0, lx, ly) }
            return
        }
        val a = active ?: return
        val s = smoother.add(sample(a, e, lx, ly, down = false))
        recorder.add(s)
        live += s
    }

    private fun end(e: PenEvent?, lx: Float = 0f, ly: Float = 0f) {
        if (erasing) {
            erasing = false
            post { if (isOpen()) editor.endErase() }
            return
        }
        val a = active ?: return
        var last: InkSample? = null
        if (e != null) {
            val s = smoother.finish(sample(a, e, lx, ly, down = false))
            recorder.add(s)
            last = s
        } else {
            smoother.reset()
        }
        val stroke = recorder.finish(a.id).copy(startMs = a.startedAt)
        var pixels: StampStrokes.Pixels? = null
        a.stamp?.let { ls ->
            // Finish the wet layer with every stored sample, then hand its pixels to the dry layer.
            feedStamp(a, ls, last)
            pixels = wet.crop(ls.argb, ls.opacity, a.scale, a.originX, a.originY)
            wet.clear()
        }
        active = null
        live.clear()
        val item = Pending(a.pageId, stroke, pixels)
        pending += item
        post {
            item.pixels?.let { stamps?.handOff(item.stroke, it) }
            if (isOpen()) editor.addStroke(item.pageId, item.stroke)
            synchronized(lock) { pending.remove(item) }
            item.image?.close()
            changed()
        }
    }

    private fun sample(a: Active, e: PenEvent, lx: Float, ly: Float, down: Boolean): InkSample {
        val raw = RawPenEvent(
            kind = e.kind,
            x = (lx - a.originX) / a.scale,
            y = (ly - a.originY) / a.scale,
            pressure = e.pressure,
            tiltRad = e.tiltRad,
            azimuthRad = e.azimuthRad,
            timeMs = e.receivedNanos / 1_000_000,
            down = down,
        )
        return normalizer.onRaw(raw).first()
    }

    /** Swing thread. Canvas-local screen pixels, as Android's router hands them to the editor. */
    private fun eraseAlong(x0: Float, y0: Float, x1: Float, y1: Float) {
        val vp = editor.viewport
        val layout = vp.layout
        editor.eraserCursor = x1 to y1
        if (layout.size == 0) return
        val i = vp.pageAtScreenY(y0)
        val radius = editor.tools.eraserRadiusDp * density / vp.scale
        editor.eraseAlong(
            layout.ids[i],
            vp.screenToPageX(i, x0), vp.screenToPageY(i, y0),
            vp.screenToPageX(i, x1), vp.screenToPageY(i, y1),
            radius,
        )
    }

    /** Draws the stroke in progress and finished strokes the editor does not have yet. Swing thread. */
    fun draw(scope: DrawScope, paths: StrokePaths) {
        val start = System.nanoTime()
        if (active != null) {
            val gap = start - lastStrokeFrameNanos
            if (gap in 1..100_000_000L) StampStats.frameIntervalMs.add(gap / 1e6f)
            lastStrokeFrameNanos = start
        }
        val vp = editor.viewport
        val layout = vp.layout
        val times: LongArray
        val count: Int
        synchronized(lock) {
            for (p in pending) {
                val i = layout.indexOf(p.pageId)
                if (i < 0) continue
                val px = p.pixels
                if (px != null) {
                    val img = p.image ?: SkiaPixels.image(px).also { p.image = it }
                    drawImageOnPage(scope, i, img, px.pageRect)
                } else if (!BrushIds.isStamp(p.stroke.brush.brushId)) {
                    drawOnPage(scope, paths, i, p.stroke)
                }
            }
            val a = active
            val ls = a?.stamp
            if (a != null && ls != null && a.pageIndex < layout.size) {
                val t0 = System.nanoTime()
                val before = ls.drawn
                feedStamp(a, ls, null)
                wet.flush(ls.argb, ls.opacity)
                if (ls.drawn > before) {
                    StampStats.liveFrameMs.add((System.nanoTime() - t0) / 1e6f)
                    StampStats.liveDabs.add((ls.drawn - before).toFloat())
                }
                val r = wet.raster
                val img = wet.image()
                if (r != null && img != null) {
                    drawImageOnPage(scope, a.pageIndex, img, app.anotelly.core.model.Rect(-a.originX / a.scale, -a.originY / a.scale, (r.width - a.originX) / a.scale, (r.height - a.originY) / a.scale))
                }
                if (editor.tools.config(a.brush.brushId).prediction && live.size >= 2) drawPredictedStamp(scope, a, ls)
            } else if (a != null && live.isNotEmpty()) {
                val b = StrokePoints.Builder(live.size)
                val t0 = live[0].timeMs
                for (s in live) b.add(s.x, s.y, s.pressure, s.tiltRad, s.azimuthRad, (s.timeMs - t0).toInt())
                // Handwriting prediction (per pen): a short guessed tail, drawn only.
                if (editor.tools.config(a.brush.brushId).prediction) {
                    for (s in InkPrediction.predict(live, PREDICT_MAX_DP * density / a.scale)) {
                        b.add(s.x, s.y, s.pressure, s.tiltRad, s.azimuthRad, (s.timeMs - t0).toInt())
                    }
                }
                if (a.pageIndex < layout.size) drawOnPage(scope, paths, a.pageIndex, Stroke("live", a.brush, b.build()), cache = false)
            }
            times = received.copyOf(receivedCount)
            count = receivedCount
            receivedCount = 0
        }
        val now = System.nanoTime()
        stats?.onFrameDrawn(now, times, count, (now - start) / 1_000_000f, 0)
    }

    /** Gives the emitter the live samples it has not seen (and [last], the stroke's final one), quantised as stored, and stamps the new dabs. */
    private fun feedStamp(a: Active, ls: LiveStamp, last: InkSample?) {
        if (live.isEmpty()) return
        val t0 = live[0].timeMs
        fun feed(s: InkSample) {
            ls.emitter.add(
                q(s.x, Quantization.POSITION), q(s.y, Quantization.POSITION), q(s.pressure.coerceIn(0f, 1f), Quantization.PRESSURE),
                q(s.tiltRad, Quantization.ANGLE), q(s.azimuthRad, Quantization.ANGLE), (s.timeMs - t0).toInt().toLong(),
            )
        }
        while (ls.fed < live.size) feed(live[ls.fed++])
        if (last != null) feed(last)
        val d = ls.emitter.dabs
        if (d.size > ls.drawn) {
            wet.stamp(d, ls.drawn, d.size, ls.style, a.scale, -a.originX / a.scale, -a.originY / a.scale)
            ls.drawn = d.size
        }
    }

    private fun q(v: Float, step: Float) = Quantization.q(v, step) / step

    /** The predicted tail of a stamp stroke: dabs from a throw-away copy of the emitter, drawn once, never in the stroke's coverage. */
    private fun drawPredictedStamp(scope: DrawScope, a: Active, ls: LiveStamp) {
        val predicted = InkPrediction.predict(live, PREDICT_MAX_DP * density / a.scale)
        if (predicted.isEmpty()) return
        val c = ls.emitter.copy()
        val t0 = live[0].timeMs
        for (s in predicted) c.add(s.x, s.y, s.pressure, s.tiltRad, s.azimuthRad, s.timeMs - t0)
        val d = c.dabs
        if (d.size == 0) return
        val b = StampStrokes.dabBounds(d)
        val l = kotlin.math.floor(b.left * a.scale).toInt() - 1; val t = kotlin.math.floor(b.top * a.scale).toInt() - 1
        val w = kotlin.math.ceil(b.right * a.scale).toInt() + 1 - l; val h = kotlin.math.ceil(b.bottom * a.scale).toInt() + 1 - t
        if (w <= 0 || h <= 0 || w * h > 4_000_000) return
        val r = DabRaster(w, h)
        r.stamp(d, 0, d.size, ls.style, a.scale, l / a.scale, t / a.scale)
        val out = IntArray(w * h)
        r.writeArgb(out, w, 0, 0, 0, 0, w, h, ls.argb, ls.opacity)
        val img = SkiaPixels.image(out, w, h)
        drawImageOnPage(scope, a.pageIndex, img, app.anotelly.core.model.Rect(l / a.scale, t / a.scale, (l + w) / a.scale, (t + h) / a.scale))
        img.close()
    }

    /** Draws [img] over page [i]'s area [pageRect] (page units), clipped to the page. */
    private fun drawImageOnPage(scope: DrawScope, i: Int, img: org.jetbrains.skia.Image, pageRect: app.anotelly.core.model.Rect) {
        val vp = editor.viewport
        val layout = vp.layout
        val s = vp.scale
        val left = vp.pageOriginX(i)
        val top = vp.pageOriginY(i)
        scope.clipRect(left, top, left + layout.widths[i] * s, top + layout.heights[i] * s) {
            withTransform({
                translate(left, top)
                scale(s, s, androidx.compose.ui.geometry.Offset.Zero)
            }) {
                drawIntoCanvas { c ->
                    c.nativeCanvas.drawImageRect(
                        img, org.jetbrains.skia.Rect.makeWH(img.width.toFloat(), img.height.toFloat()),
                        org.jetbrains.skia.Rect.makeLTRB(pageRect.left, pageRect.top, pageRect.right, pageRect.bottom),
                        SkiaPixels.sampling, SkiaPixels.paint, true,
                    )
                }
            }
        }
    }

    /** Frees the wet layer (the canvas is going away). */
    fun release() {
        synchronized(lock) { wet.release() }
    }

    private fun drawOnPage(scope: DrawScope, paths: StrokePaths, i: Int, stroke: Stroke, cache: Boolean = true) {
        val vp = editor.viewport
        val layout = vp.layout
        val s = vp.scale
        val left = vp.pageOriginX(i)
        val top = vp.pageOriginY(i)
        // Not cached = the stroke in progress: ink pens apply their end effects only at pen-up.
        val path = if (cache) paths.path(stroke) else paths.build(stroke, live = true)
        scope.clipRect(left, top, left + layout.widths[i] * s, top + layout.heights[i] * s) {
            withTransform({
                translate(left, top)
                scale(s, s, androidx.compose.ui.geometry.Offset.Zero)
            }) {
                StrokePaths.drawStroke(this, path, stroke.brush, paths.soft(stroke, cache, live = !cache))
            }
        }
    }
}

/** The predicted tail is never longer than this on screen, in dp. */
private const val PREDICT_MAX_DP = 24f
