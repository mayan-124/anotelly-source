package app.anotelly.windows.spike

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import app.anotelly.core.ink.StrokeOutline
import app.anotelly.core.ink.stamp.DabEmitter
import app.anotelly.core.ink.stamp.StampStyle
import app.anotelly.core.ink.stamp.StampPresets
import app.anotelly.core.model.BrushIds
import app.anotelly.core.model.BrushSpec
import app.anotelly.core.model.Stroke
import app.anotelly.core.model.StrokePoints
import org.jetbrains.skia.Font
import org.jetbrains.skia.Paint
import org.jetbrains.skia.PaintMode
import org.jetbrains.skia.Path
import org.jetbrains.skia.Picture
import org.jetbrains.skia.PictureRecorder
import org.jetbrains.skia.Rect
import org.jetbrains.skia.TextLine
import org.jetbrains.skia.FontMgr
import org.jetbrains.skia.FontStyle
import org.jetbrains.skia.PathBuilder
import java.io.File
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.system.exitProcess

/*
 * SPIKE (docs/brush-engine-spike.md): the stamp brush engine on the real Windows canvas
 * (Compose Desktop / Skia, GPU). Not part of the app. Run with scripts/run-brush-spike.ps1.
 *
 * It replays the same synthetic pen strokes (240 Hz samples with pressure, speed and tilt
 * changes) in several passes and measures, per frame: the CPU time spent preparing and
 * recording the frame, the frame interval, and how old each pen sample is when the frame that
 * first shows it has been drawn ("app-side latency": excludes the GPU, compositor and display).
 */

private enum class Route(val label: String) { Cpu("shared CPU raster"), Skia("Skia dabs"), Vector("current vector outline") }

/** [stress]: one 6 s chalk scribble over the whole canvas instead of four 1.6 s strokes. */
private class Pass(val route: Route, val zoom: Float, val stress: Boolean = false) {
    val name get() = "${route.name.lowercase()}-z${zoom}" + if (stress) "-stress" else ""
    val strokes get() = if (stress) 1 else 4
    fun preset(k: Int) = if (stress) 2 else k
}

private val PASSES = listOf(
    Pass(Route.Cpu, 1f), Pass(Route.Skia, 1f), Pass(Route.Vector, 1f),
    Pass(Route.Cpu, 2.5f), Pass(Route.Skia, 2.5f),
    Pass(Route.Cpu, 2.5f, stress = true), Pass(Route.Skia, 2.5f, stress = true),
)

/** Back-and-forth shading over the whole area for [durMs], at full speed most of the time. */
private fun scribble(w: Float, h: Float, pxPerUnit: Float, durMs: Float = 6000f): Script {
    val n = (durMs / (1000f / 240f)).toInt()
    val x = FloatArray(n); val y = FloatArray(n); val p = FloatArray(n); val tl = FloatArray(n); val az = FloatArray(n); val ms = FloatArray(n)
    for (i in 0 until n) {
        val tau = i / (n - 1f)
        val px = w * (0.1f + 0.8f * (0.5f - 0.5f * cos(2 * PI * 14 * tau).toFloat()))
        val py = h * (0.15f + 0.7f * tau) + 18f * sin(2 * PI * 3 * tau).toFloat()
        x[i] = px / pxPerUnit; y[i] = py / pxPerUnit
        p[i] = 0.55f + 0.35f * sin(2 * PI * 2 * tau).toFloat()
        tl[i] = 0.3f; az[i] = 0.6f; ms[i] = i * (1000f / 240f)
    }
    return Script(x, y, p, tl, az, ms)
}

/** One synthetic stroke: page-unit samples and their arrival times (ms from stroke start). */
private class Script(val x: FloatArray, val y: FloatArray, val p: FloatArray, val tilt: FloatArray, val az: FloatArray, val ms: FloatArray) {
    val size get() = x.size
}

/** Cursive loops across a cell: slow at both ends, fast in the middle; tilt rises in the second half. */
private fun script(l: Float, t: Float, w: Float, h: Float, pxPerUnit: Float): Script {
    val durMs = 1600f
    val n = (durMs / (1000f / 240f)).toInt()
    val r = min(w, h) * 0.16f
    val x = FloatArray(n); val y = FloatArray(n); val p = FloatArray(n); val tl = FloatArray(n); val az = FloatArray(n); val ms = FloatArray(n)
    for (i in 0 until n) {
        val tau = i / (n - 1f)
        val u = tau - sin(2 * PI * tau).toFloat() / (2 * PI.toFloat()) * 0.85f
        val px = l + 0.1f * w + u * 0.8f * w + r * sin(2 * PI * 4.5 * u).toFloat()
        val py = t + h * 0.55f - r * cos(2 * PI * 4.5 * u).toFloat() * 0.9f + 0.12f * h * sin(PI * 1.4 * u).toFloat()
        x[i] = px / pxPerUnit; y[i] = py / pxPerUnit
        p[i] = (0.12f + 0.8f * sin(PI * tau).toFloat().pow(0.6f) + 0.04f * sin(40f * tau)).coerceIn(0f, 1f)
        tl[i] = if (tau < 0.55f) 0f else (tau - 0.55f) / 0.45f * 1.1f
        az[i] = 0.6f
        ms[i] = i * (1000f / 240f)
    }
    return Script(x, y, p, tl, az, ms)
}

private class Stats {
    val v = ArrayList<Double>()
    fun add(d: Double) { v += d }
    fun pct(q: Double): Double { if (v.isEmpty()) return 0.0; val s = v.sorted(); return s[min(s.size - 1, (q * (s.size - 1)).toInt())] }
    fun fmt() = if (v.isEmpty()) "-" else "median %.2f, p95 %.2f, max %.2f".format(pct(0.5), pct(0.95), v.max())
}

private val COLORS = intArrayOf(0xFF1E3A8A.toInt(), 0xFF3A3A3A.toInt(), 0xFF8A3B12.toInt(), 0xFF0F6B4A.toInt())

private class Runner(val autoExit: Boolean, val outDir: File) {
    var w = 0; var h = 0; var density = 1f
    private var passIndex = -1
    private lateinit var pass: Pass
    private var pxPerUnit = 1f
    private val preps = StampPresets.all.map { StampStyle(it) }
    private val skia = preps.mapIndexed { i, pp -> SkiaDabRenderer(pp, COLORS[i]) }

    // Pass state
    private var strokeIndex = 0
    private var scripts: List<Script> = emptyList()
    private var strokeStartNs = 0L
    private var fed = 0
    private var emitter: DabEmitter? = null
    private var drawnDabs = 0
    private var cpu: CpuWetLayer? = null
    private var dry: CpuWetLayer? = null
    private val pictures = ArrayList<Picture>()
    private val vectorDone = ArrayList<Path>()
    private var pendingArrivals = ArrayList<Long>()
    private var passDone = false
    private var donePendingNs = 0L

    // Measurements
    private val prep = Stats(); private val record = Stats(); private val interval = Stats(); private val latency = Stats()
    private val dabsPerFrame = Stats(); private val uploadPx = Stats()
    private var lastFrameNs = 0L
    private var totalDabs = 0
    val report = StringBuilder()

    private val font = Font(FontMgr.default.matchFamilyStyle("Segoe UI", FontStyle.NORMAL), 13f)
    private val labelPaint = Paint().apply { color = 0xFF555555.toInt() }

    fun startNext(): Boolean {
        passIndex++
        if (passIndex >= PASSES.size) return false
        pass = PASSES[passIndex]
        pxPerUnit = density * 96f / 72f * pass.zoom
        scripts = if (pass.stress) listOf(scribble(w.toFloat(), h.toFloat(), pxPerUnit))
        else (0 until 4).map { k -> script((k % 2) * w / 2f, (k / 2) * h / 2f, w / 2f, h / 2f, pxPerUnit) }
        strokeIndex = 0; fed = 0; emitter = null; drawnDabs = 0; passDone = false
        cpu?.surface?.close(); dry?.surface?.close()
        cpu = CpuWetLayer(w, h); dry = CpuWetLayer(w, h)
        pictures.clear(); vectorDone.clear(); pendingArrivals.clear()
        listOf(prep, record, interval, latency, dabsPerFrame, uploadPx).forEach { it.v.clear() }
        lastFrameNs = 0L; totalDabs = 0
        strokeStartNs = System.nanoTime() + 400_000_000L
        return true
    }

    /** Called once per frame from the draw pass. */
    fun draw(c: org.jetbrains.skia.Canvas) {
        val t0 = System.nanoTime()
        if (lastFrameNs != 0L) interval.add((t0 - lastFrameNs) / 1e6)
        lastFrameNs = t0
        c.clear(0xFFFFFFFF.toInt())
        if (passIndex < 0 || passIndex >= PASSES.size) return
        val s = ingest(t0)
        val t1 = System.nanoTime()
        // Committed strokes, then the live one.
        when (pass.route) {
            Route.Cpu -> { c.drawImage(dry!!.image(), 0f, 0f); c.drawImage(cpu!!.image(), 0f, 0f) }
            Route.Skia -> {
                for (p in pictures) c.drawPicture(p, null, null)
                emitter?.let { e -> skia[pass.preset(strokeIndex.coerceAtMost(pass.strokes - 1))].draw(c, e.dabs, 0, e.dabs.size, pxPerUnit, 0f, 0f) }
            }
            Route.Vector -> {
                val paint = Paint().apply { isAntiAlias = true; mode = PaintMode.FILL }
                for ((i, p) in vectorDone.withIndex()) { paint.color = COLORS[i]; c.drawPath(p, paint) }
                if (strokeIndex < 4 && fed > 1) { paint.color = COLORS[strokeIndex]; c.drawPath(vectorPath(strokeIndex, fed), paint) }
            }
        }
        labels(c)
        val t2 = System.nanoTime()
        if (s > 0) {
            prep.add((t1 - t0) / 1e6); record.add((t2 - t1) / 1e6)
            for (a in pendingArrivals) latency.add((t2 - a) / 1e6)
        }
        pendingArrivals.clear()
    }

    /** Feeds the samples that have "arrived" by [now]; returns how many. */
    private fun ingest(now: Long): Int {
        if (passDone || strokeIndex >= pass.strokes) return 0
        val sc = scripts[strokeIndex]
        if (now < strokeStartNs) return 0
        var n = 0
        val prepared = preps[pass.preset(strokeIndex)]
        if (emitter == null && pass.route != Route.Vector) emitter = DabEmitter(prepared.preset, 1000L + strokeIndex)
        while (fed < sc.size && strokeStartNs + (sc.ms[fed] * 1e6).toLong() <= now) {
            pendingArrivals += strokeStartNs + (sc.ms[fed] * 1e6).toLong()
            emitter?.add(sc.x[fed], sc.y[fed], sc.p[fed], sc.tilt[fed], sc.az[fed], sc.ms[fed].toLong())
            fed++; n++
        }
        val e = emitter
        if (e != null) {
            val newDabs = e.dabs.size - drawnDabs
            if (n > 0) dabsPerFrame.add(newDabs.toDouble())
            totalDabs += newDabs
            if (pass.route == Route.Cpu && newDabs > 0) {
                cpu!!.stamp(prepared, e.dabs, drawnDabs, e.dabs.size, pxPerUnit, 0f, 0f)
                uploadPx.add(cpu!!.flush(COLORS[pass.preset(strokeIndex)], prepared.preset.opacity).toDouble())
            }
            drawnDabs = e.dabs.size
        }
        if (fed >= sc.size) finishStroke()
        return n
    }

    private fun vectorPath(k: Int, count: Int): Path {
        val sc = scripts[k]
        val b = StrokePoints.Builder()
        for (i in 0 until count) b.add(sc.x[i], sc.y[i], sc.p[i], sc.tilt[i], sc.az[i], sc.ms[i].toInt())
        val stroke = Stroke("v$k", BrushSpec(BrushIds.PEN, COLORS[k], StampPresets.all[k].size * 0.5f), b.build())
        val poly = StrokeOutline.polygon(stroke)
        val path = PathBuilder()
        if (poly.size >= 6) {
            path.moveTo(poly[0] * pxPerUnit, poly[1] * pxPerUnit)
            var i = 2
            while (i < poly.size) { path.lineTo(poly[i] * pxPerUnit, poly[i + 1] * pxPerUnit); i += 2 }
            path.closePath()
        }
        return path.detach()
    }

    private fun finishStroke() {
        val k = strokeIndex
        when (pass.route) {
            Route.Cpu -> { dry!!.surface.canvas.drawImage(cpu!!.image(), 0f, 0f); dry!!.contentChanged(); cpu!!.clear() }
            Route.Skia -> {
                val rec = PictureRecorder()
                val pc = rec.beginRecording(Rect.makeWH(w.toFloat(), h.toFloat()), null)
                skia[pass.preset(k)].draw(pc, emitter!!.dabs, 0, emitter!!.dabs.size, pxPerUnit, 0f, 0f)
                pictures += rec.finishRecordingAsPicture()
            }
            Route.Vector -> vectorDone += vectorPath(k, scripts[k].size)
        }
        emitter = null; drawnDabs = 0; fed = 0
        strokeIndex++
        strokeStartNs = System.nanoTime() + 250_000_000L
        if (strokeIndex >= pass.strokes) { passDone = true; donePendingNs = System.nanoTime() }
    }

    /** Called each frame from the frame loop; returns true while frames are needed. */
    fun tick(): Boolean {
        if (passIndex >= 0 && passIndex < PASSES.size && passDone && System.nanoTime() - donePendingNs > 500_000_000L) {
            summarize()
            capture(File(outDir, "${pass.name}.png"))
            if (!startNext()) {
                File(outDir, "results.txt").writeText(report.toString())
                println(report)
                if (autoExit) exitProcess(0)
                return false
            }
        }
        return true
    }

    private fun summarize() {
        val line = buildString {
            appendLine("== ${pass.route.label}, zoom ${pass.zoom}${if (pass.stress) ", STRESS 6 s chalk scribble" else ""} (${w}x$h px, density $density, ${"%.2f".format(pxPerUnit)} px per pt)")
            appendLine("  dabs: $totalDabs total; new per frame ${dabsPerFrame.fmt()}")
            appendLine("  prepare (emit + CPU raster + upload) ms: ${prep.fmt()}")
            appendLine("  record draw ms: ${record.fmt()}")
            appendLine("  frame interval ms: ${interval.fmt()}  (frames ${interval.v.size}, >20 ms: ${interval.v.count { it > 20.0 }})")
            appendLine("  sample-to-drawn ms (app side): ${latency.fmt()}")
            if (pass.route == Route.Cpu) appendLine("  dirty px written per frame: ${uploadPx.fmt()}")
        }
        report.append(line)
        println(line)
    }

    /**
     * Saves the finished pass. It replays the canvas's own drawing calls (the committed strokes
     * and labels) on a raster surface instead of grabbing the screen, so other windows can never
     * end up in the image.
     */
    private fun capture(file: File) {
        val surface = org.jetbrains.skia.Surface.makeRasterN32Premul(w, h)
        val c = surface.canvas
        c.clear(0xFFFFFFFF.toInt())
        when (pass.route) {
            Route.Cpu -> c.drawImage(dry!!.image(), 0f, 0f)
            Route.Skia -> for (p in pictures) c.drawPicture(p, null, null)
            Route.Vector -> {
                val paint = Paint().apply { isAntiAlias = true; mode = PaintMode.FILL }
                for ((i, p) in vectorDone.withIndex()) { paint.color = COLORS[i]; c.drawPath(p, paint) }
            }
        }
        labels(c)
        val png = surface.makeImageSnapshot().encodeToData(org.jetbrains.skia.EncodedImageFormat.PNG)
        file.parentFile.mkdirs()
        if (png != null) file.writeBytes(png.bytes)
        surface.close()
    }

    private fun labels(c: org.jetbrains.skia.Canvas) {
        for (k in 0 until pass.strokes) {
            val label = "${StampPresets.all[pass.preset(k)].label} — ${pass.route.label}, zoom ${pass.zoom}" + if (pass.stress) " (stress: 6 s scribble)" else ""
            c.drawTextLine(TextLine.make(label, font), (k % 2) * w / 2f + 12f, (k / 2) * h / 2f + 22f, labelPaint)
        }
    }
}

fun main() {
    val auto = System.getenv("BRUSH_SPIKE_AUTO") == "1"
    val out = File(System.getenv("BRUSH_SPIKE_OUT") ?: "app-windows/build/brush-spike")
    out.mkdirs()
    application {
        Window(onCloseRequest = ::exitApplication, title = "Anotelly — brush engine spike", state = rememberWindowState(width = 1200.dp, height = 800.dp)) {
            val runner = remember { Runner(auto, out) }
            // Keep the window in front during the automatic run so frame pacing is measured
            // on a visible window.
            LaunchedEffect(Unit) { if (auto) window.isAlwaysOnTop = true }
            runner.density = LocalDensity.current.density
            var frame by remember { mutableLongStateOf(0L) }
            LaunchedEffect(Unit) {
                while (true) {
                    withFrameNanos { frame = it }
                    if (!runner.tick()) break
                }
            }
            Canvas(Modifier.fillMaxSize()) {
                @Suppress("UNUSED_EXPRESSION") frame
                if (runner.w == 0) {
                    runner.w = size.width.toInt(); runner.h = size.height.toInt()
                    runner.startNext()
                }
                drawIntoCanvas { runner.draw(it.nativeCanvas) }
            }
        }
    }
}

