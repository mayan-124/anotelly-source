package app.anotelly.windows.app

import app.anotelly.core.model.PageSize
import app.anotelly.core.model.Template
import app.anotelly.core.ui.AppState
import app.anotelly.core.ui.Screen
import app.anotelly.core.ui.Tool
import app.anotelly.windows.canvas.CanvasProbe
import app.anotelly.core.ui.addPage
import app.anotelly.windows.input.AwtPenHost
import app.anotelly.windows.input.Kernel32Ex
import app.anotelly.windows.input.PenInputService
import app.anotelly.windows.input.User32Ex
import com.sun.jna.Memory
import java.awt.Robot
import java.awt.Window
import java.awt.event.InputEvent
import java.io.File
import javax.imageio.ImageIO
import javax.swing.SwingUtilities
import kotlin.math.roundToInt
import kotlin.system.exitProcess

/**
 * End-to-end self-test of the Windows app without a tablet (`ANOTELLY_SELFTEST=1`, run by
 * `scripts/run-windows.ps1 -SelfTest`). It drives the real window: Windows' own synthetic pen
 * (InjectSyntheticPointerInput, reaches the Windows Ink path), the real mouse (java.awt.Robot)
 * and the app state, then checks the notebook and saves a screenshot per step. Do not touch
 * the mouse while it runs. Wintab cannot be reached this way (it reads the tablet driver).
 */
class AppSelfTest(
    private val app: AppState,
    val pen: PenInputService,
    val window: Window,
    private val out: File,
    private val extraSteps: List<Pair<String, AppSelfTest.() -> Unit>> = emptyList(),
) {
    private val report = StringBuilder()
    private var failures = 0
    private val robot = Robot()
    private val started = System.currentTimeMillis()
    private val watch = SelfTestWatch { log("      [%.1f s] %s".format((System.currentTimeMillis() - started) / 1000f, it)) }

    /** Also called from the window listeners and the input watch, so synchronized. */
    @Synchronized
    fun log(s: String) { println("[selftest] $s"); report.appendLine(s) }

    fun check(name: String, ok: Boolean, detail: String = "") {
        watch.takeReport()?.let { log("      $it") }
        if (!ok) failures++
        log("${if (ok) "PASS" else "FAIL"}  $name${if (detail.isNotEmpty()) "  ($detail)" else ""}")
        if (!ok) log("      state: ${state()}")
    }

    /** Window, view and focus, for explaining a failure. */
    fun state(): String = runCatching {
        onEdt {
            val vp = app.editor?.viewport
            "window ${window.bounds.let { "${it.x},${it.y} ${it.width}x${it.height}" }} focused=${window.isFocused} " +
                (if (vp == null) "no notebook" else "view %.0fx%.0f scale=%.3f offset=%.0f,%.0f tool=${app.editor!!.tools.tool}".format(vp.viewWidth, vp.viewHeight, vp.scale, vp.offsetX, vp.offsetY)) +
                " mouse=${java.awt.MouseInfo.getPointerInfo()?.location?.let { "${it.x},${it.y}" }}"
        }
    }.getOrElse { "unavailable: $it" }

    fun <T> onEdt(block: () -> T): T {
        var r: Result<T>? = null
        SwingUtilities.invokeAndWait { r = runCatching(block) }
        return r!!.getOrThrow()
    }

    fun waitFor(what: String, timeoutMs: Long = 8000, cond: () -> Boolean): Boolean {
        val end = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < end) {
            if (onEdt(cond)) return true
            Thread.sleep(50)
        }
        log("timed out waiting for: $what")
        return false
    }

    fun shot(name: String) {
        Thread.sleep(250)
        val img = robot.createScreenCapture(window.bounds)
        ImageIO.write(img, "png", File(out, "selftest-$name.png"))
    }

    fun strokeCount(): Int = onEdt { app.editor?.let { e -> e.pages.sumOf { e.strokes(it.id).size } } ?: -1 }

    /** Screen position of a point given as fractions of the window's client area. */
    fun at(fx: Float, fy: Float): Pair<Int, Int> {
        val host = AwtPenHost(window)
        val o = host.clientOrigin()
        val r = com.sun.jna.platform.win32.WinDef.RECT()
        User32Ex.I.GetClientRect(host.canvasHwnd, r)
        return (o.x + (r.right * fx).toInt()) to (o.y + (r.bottom * fy).toInt())
    }

    /** Screen position of canvas-local px ([x], [y]) of the notebook canvas. */
    fun canvasToScreen(x: Float, y: Float): Pair<Int, Int> {
        val o = AwtPenHost(window).clientOrigin()
        return (o.x + CanvasProbe.left + x).roundToInt() to (o.y + CanvasProbe.top + y).roundToInt()
    }

    /** Screen capture of a rectangle in screen px. */
    fun capture(x: Int, y: Int, w: Int, h: Int): java.awt.image.BufferedImage = robot.createScreenCapture(java.awt.Rectangle(x, y, w, h))

    fun start() = Thread({
        try {
            out.mkdirs()
            waitUntilReady()
            // ANOTELLY_SELFTEST_ONLY=<text>: skip the core steps and run only the steps whose name contains it.
            val only = System.getenv("ANOTELLY_SELFTEST_ONLY")?.takeIf { it.isNotBlank() }
            if (only == null || only == "core") core()
            for ((name, step) in extraSteps) {
                if (only != null && !name.contains(only, ignoreCase = true)) continue
                log("== $name")
                try { step() } catch (t: Throwable) { failures++; log("FAIL  $name threw $t"); t.printStackTrace() }
            }
        } catch (t: Throwable) {
            failures++
            log("self-test failed: $t")
            t.printStackTrace()
        } finally {
            watch.takeReport()?.let { log(it) }
            if (failures > 0 && watch.total > 0) {
                log("The mouse or keyboard was used during this run: rerun without touching them before reading the failures as app bugs.")
            }
            log(if (failures == 0) "ALL PASSED" else "$failures FAILED")
            File(out, "selftest.txt").writeText(report.toString())
            println("[selftest] report written to ${File(out, "selftest.txt").absolutePath}")
            Runtime.getRuntime().halt(if (failures == 0) 0 else 1)
        }
    }, "app-selftest").apply { isDaemon = true }.start()

    /**
     * Waits until the window can take input: pen hooks attached, window in the foreground. A
     * fixed pause was not enough to know either. Logs how long it took and what was missing.
     */
    private fun waitUntilReady() {
        onEdt {
            (window as? java.awt.Frame)?.let { it.extendedState = java.awt.Frame.NORMAL; it.isAlwaysOnTop = true }
            window.toFront()
            window.requestFocus()
        }
        val attached = waitFor("pen hooks attached", 20_000) { pen.attachedHwnd != 0L }
        if (!waitFor("window focus", 3000) { window.isFocused }) {
            // Windows may refuse to bring a new process to the front; a click on the title bar does it.
            val b = onEdt { window.bounds }
            robot.mouseMove(b.x + b.width / 3, b.y + 12)
            robot.mousePress(InputEvent.BUTTON1_DOWN_MASK)
            robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK)
        }
        val focused = waitFor("window focus after a click on the title bar", 5000) { window.isFocused }
        Thread.sleep(1500) // first frames and first-use class loading
        watch.start(window)
        Thread.sleep(200)
        log("ready after %.1f s: ${state()}".format((System.currentTimeMillis() - started) / 1000f))
        check("window ready for input", attached && focused, "pen hooks attached=$attached, focused=$focused")
    }

    private fun core() {
        log("== library and notebooks")
        log("pen: ${onEdt { pen.status }}")
        onEdt { app.library.createNotebook("Self-test notebook", Template.Lined, PageSize.A4) }
        check("notebook opens", waitFor("editor") { app.editor != null && app.screen is Screen.Notebook })
        Thread.sleep(800)
        // ANOTELLY_SELFTEST_RESIZE=WxH: resize the window after the notebook opened (to reproduce
        // a window that was snapped or resized during the run).
        System.getenv("ANOTELLY_SELFTEST_RESIZE")?.split("x")?.takeIf { it.size == 2 }?.let { (w, h) ->
            onEdt { window.setBounds(0, 0, w.toInt(), h.toInt()) }
            Thread.sleep(800)
            log("resized: ${state()}")
        }
        shot("1-empty")

        log("== pen (Windows Ink, synthetic)")
        val (x0, y) = at(0.35f, 0.45f)
        val (x1, _) = at(0.65f, 0.45f)
        injectPenStroke(x0, y, x1, y, barrel = false)
        Thread.sleep(400)
        check("pen stroke stored", strokeCount() == 1, "strokes=${strokeCount()}")
        val p = onEdt { app.editor!!.let { e -> e.strokes(e.pages[0].id).firstOrNull()?.points } }
        if (p != null) {
            var min = 1f; var max = 0f
            for (i in 0 until p.size) { min = minOf(min, p.pressure(i)); max = maxOf(max, p.pressure(i)) }
            check("pressure recorded from the pen", max - min > 0.5f, "pressure %.2f..%.2f, %d points".format(min, max, p.size))
        }
        val st = pen.snapshot()
        check("status bar shows the pen path, pressure and last stroke",
            st.path == "Auto: Windows Ink" && st.pressure != null && st.lastStroke?.startsWith("pen (Auto: Windows Ink), start pressure") == true, st.toString())
        val snap = pen.stats.snapshot()
        log("live ink, receive → drawn: ${snap.latency}; os → app: ${snap.osDelay}; source: ${snap.backendStatus}")
        shot("2-pen-stroke")
        // Warm: three more strokes with stats reset before each, then undo them.
        repeat(3) { k ->
            pen.stats.resetLatency()
            val (wx0, wy) = at(0.3f, 0.25f + k * 0.04f)
            val (wx1, _) = at(0.7f, 0.25f + k * 0.04f)
            injectPenStroke(wx0, wy, wx1, wy, barrel = false)
            Thread.sleep(300)
            log("warm stroke ${k + 1}, receive → drawn: ${pen.stats.snapshot().latency}")
        }
        repeat(3) { onEdt { app.editor!!.undo() } }
        check("warm strokes undone", strokeCount() == 1)

        log("== pen while the UI thread is busy (the pen's own mouse events arrive late)")
        repeat(3) { k ->
            val before = strokeCount()
            // Block the UI thread while the pen draws: its promoted mouse events are handled
            // after the pen stroke, long after the pen left. They must not draw a mouse stroke.
            SwingUtilities.invokeLater { Thread.sleep(1500) }
            val (bx0, by) = at(0.3f, 0.6f + k * 0.03f)
            val (bx1, _) = at(0.7f, 0.6f + k * 0.03f)
            injectPenStroke(bx0, by, bx1, by, barrel = false)
            Thread.sleep(2000)
            val added = onEdt { app.editor!!.let { e -> e.strokes(e.pages[0].id).drop(before) } }
            val pressures = added.map { s -> (0 until s.points.size).map { s.points.pressure(it) } }
            check("busy UI ${k + 1}: one stroke, from the pen, with pressure",
                added.size == 1 && pressures.single().let { it.max() - it.min() > 0.5f },
                "${added.size} new: " + pressures.joinToString { "%.2f..%.2f".format(it.min(), it.max()) })
            repeat(added.size) { onEdt { app.editor!!.undo() } }
        }

        log("== side button erases")
        // ANOTELLY_SELFTEST_SCROLL=<px>: scroll the page here, as a stray wheel would (to reproduce
        // the failures in docs/startup-flakiness.md).
        System.getenv("ANOTELLY_SELFTEST_SCROLL")?.toFloatOrNull()?.let { dy -> onEdt { app.editor!!.viewport.pan(0f, dy) }; Thread.sleep(300) }
        val (ex, ey0) = at(0.5f, 0.38f)
        val (_, ey1) = at(0.5f, 0.52f)
        log("      before: ${state()}")
        injectPenStroke(ex, ey0, ex, ey1, barrel = true)
        Thread.sleep(400)
        log("      after:  ${state()}")
        check("barrel stroke erased the line", strokeCount() == 0, "strokes=${strokeCount()}")

        log("== undo / redo")
        onEdt { app.editor!!.undo() }
        check("undo brings the stroke back", strokeCount() == 1)
        onEdt { app.editor!!.redo() }
        check("redo erases it again", strokeCount() == 0)
        onEdt { app.editor!!.undo() }

        log("== mouse (simulated pressure)")
        Thread.sleep(600) // past the pen grace period
        val (mx0, my) = at(0.35f, 0.6f)
        val (mx1, _) = at(0.65f, 0.62f)
        mouseStroke(mx0, my, mx1, my + 30)
        Thread.sleep(400)
        check("mouse stroke stored", strokeCount() == 2, "strokes=${strokeCount()}")
        shot("3-mouse-stroke")

        log("== eraser tool with the mouse")
        onEdt { app.editor!!.tools.tool = Tool.Eraser }
        val (mx, mya) = at(0.5f, 0.55f)
        val (_, myb) = at(0.5f, 0.68f)
        mouseStroke(mx, mya, mx, myb)
        Thread.sleep(300)
        check("eraser removed the mouse stroke", strokeCount() == 1, "strokes=${strokeCount()}")
        onEdt { app.editor!!.tools.tool = Tool.Pen }

        log("== zoom and pan")
        val before = onEdt { app.editor!!.viewport.scale }
        val (cx, cy) = at(0.5f, 0.5f)
        robot.mouseMove(cx, cy)
        robot.keyPress(java.awt.event.KeyEvent.VK_CONTROL)
        robot.mouseWheel(-3)
        robot.keyRelease(java.awt.event.KeyEvent.VK_CONTROL)
        Thread.sleep(300)
        val after = onEdt { app.editor!!.viewport.scale }
        check("Ctrl+wheel zooms in", after > before * 1.2f, "scale %.3f -> %.3f".format(before, after))
        val oy = onEdt { app.editor!!.viewport.offsetY }
        robot.mouseWheel(3)
        Thread.sleep(300)
        check("wheel scrolls", onEdt { app.editor!!.viewport.offsetY } < oy)
        shot("4-zoomed")
        onEdt { app.editor!!.viewport.resetZoom() }

        log("== pages and templates")
        onEdt { app.editor!!.let { e -> e.addPage(0) } }
        check("page added", onEdt { app.editor!!.pages.size } == 2)

        log("== persistence")
        onEdt { app.closeNotebook() }
        waitFor("library") { app.screen == Screen.Library && app.editor == null }
        Thread.sleep(800)
        val id = onEdt { app.library.notebooks.firstOrNull()?.id }
        check("notebook listed in the library", id != null)
        shot("5-library")
        onEdt { app.openNotebook(id!!) }
        waitFor("editor") { app.editor != null }
        check("strokes and pages survive close and reopen", strokeCount() == 1 && onEdt { app.editor!!.pages.size } == 2,
            "strokes=${strokeCount()} pages=${onEdt { app.editor!!.pages.size }}")

        log("== title search")
        onEdt { app.closeNotebook() }
        waitFor("library") { app.screen == Screen.Library }
        Thread.sleep(800) // let the search field settle (it debounces its own text into the query)
        onEdt { app.library.search("self-TEST") }
        waitFor("search") { app.library.notebooks.size == 1 }
        onEdt { app.library.search("nothing like this") }
        check("search filters by title", waitFor("search empty") { app.library.notebooks.isEmpty() })
        onEdt { app.library.search("") }
        waitFor("search cleared") { app.library.notebooks.isNotEmpty() }
        Thread.sleep(400)
        check("clearing the search lists every notebook again", onEdt { app.library.query.isEmpty() && app.library.notebooks.size == 1 })
    }

    /** A hover â†’ contact â†’ hover stroke with rising pressure, optionally with the barrel button held. */
    fun injectPenStroke(x0: Int, y0: Int, x1: Int, y1: Int, barrel: Boolean) {
        val u = User32Ex.I
        val dev = u.CreateSyntheticPointerDevice(PT_PEN, 1, POINTER_FEEDBACK_NONE)
        check(dev != 0L) { "CreateSyntheticPointerDevice failed" }
        try {
            val pf = if (barrel) PEN_FLAG_BARREL else 0
            fun send(x: Int, y: Int, flags: Int, pressure: Int = 0, change: Int = 0) {
                val m = Memory(152).also { it.clear() }
                m.setInt(0, PT_PEN)
                val b = 8L
                m.setInt(b + 0, PT_PEN)
                m.setInt(b + 12, flags)
                m.setInt(b + 32, x)
                m.setInt(b + 36, y)
                m.setInt(b + 88, change)
                m.setInt(b + 96, pf)
                m.setInt(b + 100, PEN_MASK_PRESSURE)
                m.setInt(b + 104, pressure)
                if (!u.InjectSyntheticPointerInput(dev, m, 1)) log("inject failed, error ${Kernel32Ex.I.GetLastError()}")
                Thread.sleep(8)
            }
            for (i in 0 until 6) send(x0 - 30 + i * 5, y0 - 10, INRANGE or UPDATE)
            send(x0, y0, INRANGE or INCONTACT or FIRSTBUTTON or DOWN, 100, change = 1)
            val n = 40
            for (i in 1..n) {
                send(x0 + (x1 - x0) * i / n, y0 + (y1 - y0) * i / n, INRANGE or INCONTACT or FIRSTBUTTON or UPDATE, 100 + i * 23)
            }
            send(x1, y1, INRANGE or UP, change = 2)
            for (i in 0 until 4) send(x1 + i * 5, y1 - i * 5, INRANGE or UPDATE)
            send(x1 + 20, y1 - 20, UPDATE) // out of range
        } finally {
            u.DestroySyntheticPointerDevice(dev)
        }
    }

    /**
     * A synthetic pen contact along [points] (screen px), at constant pressure; [holdMs] keeps the
     * pen resting on the last point before lifting (batch B: hold-to-snap).
     */
    fun injectPenPath(points: List<Pair<Int, Int>>, holdMs: Int = 0) {
        val u = User32Ex.I
        val dev = u.CreateSyntheticPointerDevice(PT_PEN, 1, POINTER_FEEDBACK_NONE)
        check(dev != 0L) { "CreateSyntheticPointerDevice failed" }
        try {
            fun send(x: Int, y: Int, flags: Int, pressure: Int = 0, change: Int = 0) {
                val m = Memory(152).also { it.clear() }
                m.setInt(0, PT_PEN)
                val b = 8L
                m.setInt(b + 0, PT_PEN)
                m.setInt(b + 12, flags)
                m.setInt(b + 32, x)
                m.setInt(b + 36, y)
                m.setInt(b + 88, change)
                m.setInt(b + 100, PEN_MASK_PRESSURE)
                m.setInt(b + 104, pressure)
                if (!u.InjectSyntheticPointerInput(dev, m, 1)) log("inject failed, error ${Kernel32Ex.I.GetLastError()}")
                Thread.sleep(8)
            }
            val (fx, fy) = points.first()
            for (i in 0 until 4) send(fx - 20 + i * 5, fy - 10, INRANGE or UPDATE)
            send(fx, fy, INRANGE or INCONTACT or FIRSTBUTTON or DOWN, 600, change = 1)
            // Interpolate so each segment has samples a few px apart.
            for (k in 1 until points.size) {
                val (ax, ay) = points[k - 1]
                val (bx, by) = points[k]
                val n = maxOf(1, maxOf(kotlin.math.abs(bx - ax), kotlin.math.abs(by - ay)) / 6)
                for (i in 1..n) send(ax + (bx - ax) * i / n, ay + (by - ay) * i / n, INRANGE or INCONTACT or FIRSTBUTTON or UPDATE, 600)
            }
            val (lx, ly) = points.last()
            var held = 0
            while (held < holdMs) { send(lx, ly, INRANGE or INCONTACT or FIRSTBUTTON or UPDATE, 600); Thread.sleep(40); held += 48 }
            send(lx, ly, INRANGE or UP, change = 2)
            send(lx + 20, ly - 20, UPDATE) // out of range
        } finally {
            u.DestroySyntheticPointerDevice(dev)
        }
    }

    /** One synthetic pen sample: screen px, pressure 0..1024, tilt in degrees (x, y). */
    class PenSample(val x: Int, val y: Int, val pressure: Int, val tiltX: Int = 0, val tiltY: Int = 0)

    /** A synthetic pen contact through [samples] (each sent as is, [stepMs] apart), with pressure and tilt. */
    fun injectPenSamples(samples: List<PenSample>, stepMs: Long = 8) {
        val u = User32Ex.I
        val dev = u.CreateSyntheticPointerDevice(PT_PEN, 1, POINTER_FEEDBACK_NONE)
        check(dev != 0L) { "CreateSyntheticPointerDevice failed" }
        try {
            fun send(p: PenSample, flags: Int, change: Int = 0) {
                val m = Memory(152).also { it.clear() }
                m.setInt(0, PT_PEN)
                val b = 8L
                m.setInt(b + 0, PT_PEN)
                m.setInt(b + 12, flags)
                m.setInt(b + 32, p.x)
                m.setInt(b + 36, p.y)
                m.setInt(b + 88, change)
                m.setInt(b + 100, PEN_MASK_PRESSURE or PEN_MASK_TILT_X or PEN_MASK_TILT_Y)
                m.setInt(b + 104, p.pressure)
                m.setInt(b + 112, p.tiltX)
                m.setInt(b + 116, p.tiltY)
                if (!u.InjectSyntheticPointerInput(dev, m, 1)) log("inject failed, error ${Kernel32Ex.I.GetLastError()}")
                Thread.sleep(stepMs)
            }
            val f = samples.first()
            for (i in 0 until 4) send(PenSample(f.x - 20 + i * 5, f.y - 10, 0), INRANGE or UPDATE)
            send(f, INRANGE or INCONTACT or FIRSTBUTTON or DOWN, change = 1)
            for (k in 1 until samples.size) send(samples[k], INRANGE or INCONTACT or FIRSTBUTTON or UPDATE)
            val l = samples.last()
            send(PenSample(l.x, l.y, 0), INRANGE or UP, change = 2)
            send(PenSample(l.x + 20, l.y - 20, 0), UPDATE) // out of range
        } finally {
            u.DestroySyntheticPointerDevice(dev)
        }
    }

    fun mouseStroke(x0: Int, y0: Int, x1: Int, y1: Int) {
        robot.mouseMove(x0, y0)
        Thread.sleep(60)
        robot.mousePress(InputEvent.BUTTON1_DOWN_MASK)
        val n = 30
        for (i in 1..n) {
            robot.mouseMove(x0 + (x1 - x0) * i / n, y0 + (y1 - y0) * i / n)
            Thread.sleep(10)
        }
        robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK)
        Thread.sleep(60)
    }

    companion object {
        val enabled: Boolean get() = System.getenv("ANOTELLY_SELFTEST") == "1"
        fun outDir() = File(System.getenv("ANOTELLY_SELFTEST_OUT") ?: "selftest")

        private const val PT_PEN = 3
        private const val POINTER_FEEDBACK_NONE = 3
        private const val INRANGE = 0x2
        private const val INCONTACT = 0x4
        private const val FIRSTBUTTON = 0x10
        private const val DOWN = 0x10000
        private const val UPDATE = 0x20000
        private const val UP = 0x40000
        private const val PEN_FLAG_BARREL = 0x1
        private const val PEN_MASK_PRESSURE = 0x1
        private const val PEN_MASK_TILT_X = 0x4
        private const val PEN_MASK_TILT_Y = 0x8
    }
}
