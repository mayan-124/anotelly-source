package app.anotelly.windows

import app.anotelly.windows.input.BackendId
import app.anotelly.windows.input.PenEvent
import app.anotelly.windows.input.PenPhase
import app.anotelly.windows.input.User32Ex
import com.sun.jna.Memory
import java.awt.Window
import java.io.File
import java.util.concurrent.ConcurrentLinkedQueue
import javax.swing.SwingUtilities
import kotlin.system.exitProcess

/**
 * Self-test without a tablet: injects synthetic pen input with Windows' own
 * InjectSyntheticPointerInput (Windows 10 1809+) over the canvas, through each backend in turn,
 * and reports what each one received. Run with `ANOTELLY_SELFTEST=1`. The synthetic pen goes
 * through the Windows pointer stack, so it reaches WM_POINTER and (if the stack forwards it)
 * RealTimeStylus; it never reaches Wintab, which reads the tablet driver directly.
 *
 * It moves the real cursor over the spike window for a few seconds; do not touch the mouse.
 */
object SelfTest {
    fun run(state: SpikeState, window: Window, out: File) = Thread({
        val report = StringBuilder()
        fun log(s: String) { println("[selftest] $s"); report.appendLine(s) }
        try {
            Thread.sleep(1500)
            onEdt { window.toFront(); (window as? java.awt.Frame)?.isAlwaysOnTop = true }
            Thread.sleep(500)
            for (id in BackendId.entries) {
                onEdt { state.select(id); state.ink.clear() }
                Thread.sleep(700)
                state.stats.resetLatency()
                log("== ${id.label}")
                log("status: ${state.stats.backendStatus}")
                val got = ConcurrentLinkedQueue<PenEvent>()
                val mouse = ConcurrentLinkedQueue<PenEvent>()
                state.probe = { e, fromMouse -> if (fromMouse) mouse += e else got += e }
                val trace = java.util.Collections.synchronizedList(ArrayList<String>())
                state.ink.trace = trace
                val sentAt = System.nanoTime()
                inject(state)
                Thread.sleep(800)
                state.probe = null
                state.ink.trace = null
                state.ink.strokesForTest().forEach { log("stroke: ${it.points.size} pts from %.0f,%.0f".format(it.points.x(0) * state.ink.pxPerUnit, it.points.y(0) * state.ink.pxPerUnit)) }
                log(summarize(got.toList(), sentAt))
                log("mouse events reaching Compose and drawn: ${mouse.size}")
                val snap = state.stats.snapshot()
                log("strokes kept: ${state.ink.strokeCount}  latency (receive→drawn): ${snap.latency}  os→app: ${snap.osDelay}  draw: ${snap.drawMs} ms")
                onEdt { state.saveReport() }
                shot(window, File(out.parentFile, "selftest-${id.name}.png"))
            }
        } catch (t: Throwable) {
            log("self-test failed: $t")
            t.printStackTrace()
        } finally {
            out.parentFile?.mkdirs()
            out.writeText(report.toString())
            println("[selftest] report written to ${out.absolutePath}")
            onEdt { state.dispose() }
            exitProcess(0)
        }
    }, "selftest").apply { isDaemon = true }.start()

    private fun onEdt(block: () -> Unit) = SwingUtilities.invokeAndWait(block)

    private fun shot(window: Window, file: File) {
        val b = window.bounds
        val img = java.awt.Robot().createScreenCapture(b)
        javax.imageio.ImageIO.write(img, "png", file)
    }

    private fun summarize(ev: List<PenEvent>, sentAt: Long): String {
        if (ev.isEmpty()) return "received: nothing"
        val all = ev
        val ev = ev.filter { it.kind != app.anotelly.core.ink.PointerKind.Mouse }
        if (ev.isEmpty()) return "received: ${all.size} events, all mouse"
        val byPhase = ev.groupingBy { it.phase }.eachCount()
        val contact = ev.filter { it.inContact }
        val p = contact.mapNotNull { it.pressure }
        val tx = contact.mapNotNull { it.tiltXDeg }
        val ty = contact.mapNotNull { it.tiltYDeg }
        return buildString {
            appendLine("received: ${all.size} events, ${all.size - ev.size} of them mouse (dropped below)")
            appendLine("pen: ${ev.size} events $byPhase, kinds=${ev.map { it.kind }.toSet()}")
            appendLine("pressure: ${if (p.isEmpty()) "none" else "%.3f..%.3f".format(p.min(), p.max())} (sent 0.098..0.977)")
            appendLine("tiltX: ${if (tx.isEmpty()) "none" else "%.1f..%.1f".format(tx.min(), tx.max())} (sent -30..30)  tiltY: ${if (ty.isEmpty()) "none" else "%.1f..%.1f".format(ty.min(), ty.max())} (sent 20)")
            appendLine("barrel seen: ${ev.any { it.barrel }}  eraser seen: ${ev.any { it.eraser }}  leave seen: ${ev.any { it.phase == PenPhase.Leave }}  hover seen: ${ev.any { it.phase == PenPhase.Hover }}")
            appendLine("x range: %.0f..%.0f (sent canvas x 300..690)".format(ev.minOf { it.x }, ev.maxOf { it.x }))
            ev.filter { it.x < 1f && it.y < 1f }.take(3).forEach { appendLine("at origin: ${it.phase} ${it.raw}") }
            appendLine("first raw: ${ev.first().raw}")
            ev.take(14).forEach { appendLine("head: ${it.phase} %.1f,%.1f ${it.raw}".format(it.x, it.y)) }
            ev.takeLast(5).forEach { appendLine("tail: ${it.phase} %.1f,%.1f ${it.raw}".format(it.x, it.y)) }
            contact.filterIndexed { i, _ -> i % 10 == 5 }.forEach { appendLine("contact raw: ${it.raw}") }
            ev.filter { it.eraser || it.barrel }.take(2).forEach { appendLine("button raw: ${it.raw}") }
        }
    }

    /** One hover-draw-hover stroke (barrel held mid-stroke), then one eraser stroke. */
    private fun inject(state: SpikeState) {
        val u = User32Ex.I
        val dev = u.CreateSyntheticPointerDevice(PT_PEN, 1, POINTER_FEEDBACK_NONE)
        check(dev != 0L) { "CreateSyntheticPointerDevice failed" }
        try {
            val o = state.canvasOriginOnScreen() ?: error("no canvas")
            fun send(x: Int, y: Int, flags: Int, pressure: Int = 0, tiltX: Int = 0, tiltY: Int = 0, penFlags: Int = 0, change: Int = 0) {
                val m = Memory(152).also { it.clear() }
                m.setInt(0, PT_PEN)
                val b = 8L
                m.setInt(b + 0, PT_PEN)
                m.setInt(b + 4, 0) // pointerId
                m.setInt(b + 12, flags)
                m.setInt(b + 32, o.x + x)
                m.setInt(b + 36, o.y + y)
                m.setInt(b + 88, change)
                m.setInt(b + 96, penFlags)
                m.setInt(b + 100, PEN_MASK_PRESSURE or PEN_MASK_TILT_X or PEN_MASK_TILT_Y)
                m.setInt(b + 104, pressure)
                m.setInt(b + 112, tiltX)
                m.setInt(b + 116, tiltY)
                if (!u.InjectSyntheticPointerInput(dev, m, 1)) {
                    System.err.println("[selftest] inject failed, error ${app.anotelly.windows.input.Kernel32Ex.I.GetLastError()}")
                }
                Thread.sleep(8)
            }
            val y = 420
            for (i in 0 until 6) send(260 + i * 6, y, INRANGE or UPDATE)
            send(300, y, INRANGE or INCONTACT or FIRSTBUTTON or DOWN, 100, -30, 20, change = 1)
            for (i in 1..39) {
                val barrel = if (i in 15..25) PEN_FLAG_BARREL else 0
                send(300 + i * 10, y + ((i % 8) - 4) * 3, INRANGE or INCONTACT or FIRSTBUTTON or UPDATE,
                    100 + i * 23, -30 + (60 * i) / 39, 20, barrel)
            }
            send(690, y, INRANGE or UP, change = 2)
            for (i in 0 until 4) send(690 + i * 5, y - i * 5, INRANGE or UPDATE)
            send(710, y - 20, UPDATE) // out of range
            Thread.sleep(100)
            // Eraser end: inverted pen.
            val ef = PEN_FLAG_INVERTED or PEN_FLAG_ERASER
            send(300, y + 120, INRANGE or UPDATE, penFlags = ef)
            send(300, y + 120, INRANGE or INCONTACT or FIRSTBUTTON or DOWN, 600, 0, 0, ef, change = 1)
            for (i in 1..10) send(300 + i * 20, y + 120, INRANGE or INCONTACT or FIRSTBUTTON or UPDATE, 600, 0, 0, ef)
            send(500, y + 120, INRANGE or UP, penFlags = ef, change = 2)
            send(505, y + 110, UPDATE, penFlags = ef)
        } finally {
            u.DestroySyntheticPointerDevice(dev)
        }
    }

    private const val PT_PEN = 3
    private const val POINTER_FEEDBACK_NONE = 3
    private const val INRANGE = 0x2
    private const val INCONTACT = 0x4
    private const val FIRSTBUTTON = 0x10
    private const val DOWN = 0x10000
    private const val UPDATE = 0x20000
    private const val UP = 0x40000
    private const val PEN_FLAG_BARREL = 0x1
    private const val PEN_FLAG_INVERTED = 0x2
    private const val PEN_FLAG_ERASER = 0x4
    private const val PEN_MASK_PRESSURE = 0x1
    private const val PEN_MASK_TILT_X = 0x4
    private const val PEN_MASK_TILT_Y = 0x8
}
