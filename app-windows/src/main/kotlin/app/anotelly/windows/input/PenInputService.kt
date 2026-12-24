package app.anotelly.windows.input

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.anotelly.core.ink.PointerKind
import app.anotelly.windows.app.InputMode
import app.anotelly.windows.debug.DebugStats
import javax.swing.SwingUtilities

/** What the pen status bar shows. */
data class PenStatus(
    /** The pen path in use: "Windows Ink", "Wintab", "Mouse only", "Automatic: waiting for the pen"… */
    val path: String,
    val attached: Boolean,
    val inRange: Boolean,
    /** Pressure of the last contact sample from the pen, 0..1, or null if none yet. */
    val pressure: Float?,
    /** How the last stroke was made, e.g. "pen (Windows Ink), pressure 0.31" or "mouse, no pressure". */
    val lastStroke: String?,
)

/**
 * Runs the pen backends for the chosen [InputMode] and sends every pen sample to [target].
 *
 * - Automatic: Windows Ink and Wintab both listen; [AutoSelector] picks one (Windows Ink unless
 *   only Wintab sees the pen). When Windows Ink is picked, the Wintab context is closed.
 * - Windows Ink / Wintab: only that backend.
 * - Mouse only: no backend; the pen works as a mouse.
 *
 * Mouse input does not come through here: Compose delivers it to the canvas, which asks
 * [penRecentlyActive] so that the pen's own promoted mouse events never draw.
 * [attach] and [setMode] run on the Swing thread; samples arrive on the window's message thread.
 */
class PenInputService(
    val stats: DebugStats = DebugStats(),
    private val createBackend: (BackendId) -> PenBackend = ::defaultBackend,
    private val post: (() -> Unit) -> Unit = { SwingUtilities.invokeLater(it) },
) {
    /** Receives pen samples (window pixels) on the input thread. Null while no notebook is open. */
    @Volatile var target: ((PenEvent) -> Unit)? = null

    /** One line for the settings screen: which pen path is listening or in use. */
    var status by mutableStateOf("Pen input starts when the window opens.")
        private set

    var mode = InputMode.Auto
        private set

    /** HWND the hooks are attached to, or 0. */
    @Volatile var attachedHwnd = 0L
        private set

    private var host: PenHost? = null
    private var ink: PenBackend? = null
    private var wintab: PenBackend? = null
    private var wintabStatus: String? = null
    private val selector = AutoSelector().also { it.onChosen = ::onChosen }

    @Volatile private var lastPenNanos = 0L
    @Volatile private var penInRange = false
    @Volatile private var lastPressure: Float? = null
    @Volatile private var lastStroke: String? = null
    @Volatile private var firstFrom: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet()

    fun attach(host: PenHost, mode: InputMode) {
        this.host?.subclass?.remove(promotedFilter)
        this.host = host
        host.subclass.add(promotedFilter)
        attachedHwnd = host.canvasHwnd
        InputLog.log("attach: canvas hwnd=0x${host.canvasHwnd.toString(16)}, mode=${mode.label}")
        setMode(mode)
    }

    fun setMode(mode: InputMode) {
        this.mode = mode
        stopAll()
        selector.reset()
        firstFrom = java.util.concurrent.ConcurrentHashMap.newKeySet()
        val h = host
        if (h == null) {
            InputLog.log("mode ${mode.label} chosen before the window was attached")
            return
        }
        var inkStatus: String? = null
        wintabStatus = null
        if (mode == InputMode.Auto || mode == InputMode.WindowsInk) {
            ink = start(BackendId.WindowsInk, h) { e ->
                firstEvent("Windows Ink", e)
                activity.record(e)
                if (mode == InputMode.Auto) selector.fromWindowsInk(e, ::deliver) else deliver(e)
            }
            inkStatus = if (ink != null) "Windows Ink ready" else "Windows Ink could not start"
        }
        if (mode == InputMode.Auto || mode == InputMode.Wintab) {
            wintab = start(BackendId.Wintab, h) { e ->
                firstEvent("Wintab", e)
                val over = h.contains(e.x, e.y)
                // Wintab also sees the pen over other apps; only activity over this window counts.
                if (over || mode == InputMode.Wintab) activity.record(e)
                if (mode == InputMode.Auto) selector.fromWintab(e, over, ::deliver) else deliver(e)
            }
            if (wintab == null) wintabStatus = "Wintab not available"
        }
        stats.backendStatus = mode.label
        status = when (mode) {
            InputMode.MouseOnly -> "Mouse only: the pen works as a mouse, without pressure."
            InputMode.WindowsInk -> inkStatus ?: "Windows Ink is off"
            InputMode.Wintab -> wintabStatus ?: "Wintab is off"
            InputMode.Auto -> "Waiting for the pen. ${inkStatus ?: ""}; ${wintabStatus ?: ""}"
        }
        InputLog.log("mode ${mode.label}: $status")
    }

    /**
     * True while a pen is in range or was seen in the last [graceMs], including Wintab packets
     * still held while Automatic mode decides. The pen's promoted mouse events are then ignored.
     */
    fun penRecentlyActive(graceMs: Long = PEN_GRACE_MS): Boolean {
        if (mode == InputMode.MouseOnly) return false
        val last = maxOf(lastPenNanos, selector.lastEvidenceNanos)
        return penInRange || (last != 0L && System.nanoTime() - last < graceMs * 1_000_000)
    }

    /**
     * True if a mouse event that happened at [eventTimeMs] (wall clock, Compose's
     * `uptimeMillis`) was made by the pen: the pen was in range then, or reported a sample
     * within [graceMs] of it. Compares event times, not the time the UI thread gets to the
     * event: a busy UI thread handles the pen's promoted mouse events late, and checking "is the
     * pen active now" let them through as a second, constant-width mouse stroke.
     */
    fun isFromPen(eventTimeMs: Long, graceMs: Long = PEN_GRACE_MS): Boolean {
        if (mode == InputMode.MouseOnly) return false
        return promoted.covers(eventTimeMs, PROMOTED_TOLERANCE_MS) || activity.covers(eventTimeMs, graceMs) || penRecentlyActive(graceMs)
    }

    /** True when the point (window px) is on this app's window, with no other window on top. */
    fun ownsPoint(x: Float, y: Float): Boolean = host?.let { runCatching { it.ownsPoint(x, y) }.getOrDefault(true) } ?: true

    private val activity = PenActivity()

    /**
     * Times of the mouse messages Windows made from the pen: they carry the pen signature in
     * GetMessageExtraInfo. Recorded in the window hook, just before AWT turns the same message
     * into the mouse event (and stamps its time), so the two times match within a millisecond
     * or two however late the UI thread handles the event.
     */
    private val promoted = PenActivity()
    @Volatile private var promotedCount = 0L
    private val promotedFilter: (Int, Long, Long) -> Long? = handler@{ msg, _, _ ->
        if (msg !in MOUSE_FIRST..MOUSE_LAST) return@handler null
        val info = runCatching { User32Ex.I.GetMessageExtraInfo() }.getOrDefault(0L)
        if (isPenPromoted(info)) {
            promoted.recordTime()
            if (promotedCount++ == 0L) InputLog.log("Windows sends mouse messages made from the pen (extra info 0x${info.toString(16)}); the canvas ignores them")
        }
        null
    }

    /** Polled by the status bar. */
    fun snapshot(): PenStatus = PenStatus(
        path = pathLabel(),
        attached = attachedHwnd != 0L,
        inRange = penInRange,
        pressure = lastPressure,
        lastStroke = lastStroke,
    )

    /** Called by the canvas when a stroke or erase gesture starts; logged with the AnotellyInput tag. */
    fun strokeStarted(e: PenEvent, what: String, accepted: Boolean, reason: String = "") {
        val kind = when (e.kind) {
            PointerKind.Mouse -> "mouse"
            PointerKind.StylusEraser -> "pen eraser"
            else -> "pen"
        }
        val source = if (e.kind == PointerKind.Mouse) "Compose mouse" else pathLabel()
        val p = e.pressure?.let { "%.3f".format(it) } ?: "none (simulated from speed)"
        InputLog.log(
            "stroke ${if (accepted) "start" else "REJECTED ($reason)"}: $what kind=${e.kind} via $source pressure=$p " +
                "barrel=${e.barrel} eraser=${e.eraser} at %.0f,%.0f".format(e.x, e.y) +
                if (e.kind == PointerKind.Mouse) " (${e.raw})" else "",
        )
        if (accepted) {
            lastStroke = if (e.kind == PointerKind.Mouse) "mouse, no pressure" else
                "$kind ($source), start pressure ${e.pressure?.let { "%.2f".format(it) } ?: "none"}"
        }
    }

    fun dispose() {
        stopAll()
        host?.subclass?.remove(promotedFilter)
        host = null
        attachedHwnd = 0L
    }

    private fun pathLabel(): String = when {
        host == null -> "not attached"
        mode == InputMode.MouseOnly -> "Mouse only"
        mode == InputMode.WindowsInk -> if (ink != null) "Windows Ink" else "Windows Ink (failed)"
        mode == InputMode.Wintab -> if (wintab != null) "Wintab" else "Wintab (not available)"
        else -> when (selector.chosen) {
            AutoSelector.Source.WindowsInk -> "Auto: Windows Ink"
            AutoSelector.Source.Wintab -> "Auto: Wintab"
            AutoSelector.Source.None -> "Auto: waiting for the pen"
        }
    }

    private fun deliver(e: PenEvent) {
        lastPenNanos = e.receivedNanos
        penInRange = e.inRange
        if (e.inContact && e.pressure != null) lastPressure = e.pressure
        stats.onEvent(e)
        target?.invoke(e)
    }

    private fun firstEvent(source: String, e: PenEvent) {
        if (firstFrom.add(source)) {
            InputLog.log("first pen event from $source: ${e.phase} kind=${e.kind} pressure=${e.pressure} at %.0f,%.0f [${e.raw}]".format(e.x, e.y))
        }
    }

    private fun onChosen(s: AutoSelector.Source) {
        InputLog.log("Automatic mode chose $s")
        // On the input thread: close Wintab outside the message handler that is running now.
        post {
            if (mode != InputMode.Auto) return@post
            when (s) {
                AutoSelector.Source.WindowsInk -> {
                    wintab?.let { runCatching { it.stop() } }
                    wintab = null
                    status = "Using Windows Ink."
                }
                AutoSelector.Source.Wintab -> status = "Using Wintab: Windows Ink sees no pen (the tablet driver has Windows Ink off)."
                AutoSelector.Source.None -> Unit
            }
            stats.backendStatus = "Automatic: $s"
        }
    }

    private fun start(id: BackendId, h: PenHost, sink: (PenEvent) -> Unit): PenBackend? {
        val b = createBackend(id)
        return try {
            val s = b.start(h, sink)
            if (id == BackendId.Wintab) wintabStatus = s
            InputLog.log("${id.label} started: $s")
            b
        } catch (t: Throwable) {
            runCatching { b.stop() }
            if (id == BackendId.Wintab) wintabStatus = "Wintab not available (${t.message ?: t})"
            InputLog.log("${id.label} could not start: ${t.message ?: t}")
            null
        }
    }

    private fun stopAll() {
        ink?.let { runCatching { it.stop() } }
        wintab?.let { runCatching { it.stop() } }
        ink = null
        wintab = null
        penInRange = false
    }

    companion object {
        const val PEN_GRACE_MS = 300L
        const val PROMOTED_TOLERANCE_MS = 25L
        private const val MOUSE_FIRST = 0x0200 // WM_MOUSEMOVE
        private const val MOUSE_LAST = 0x0209 // WM_MBUTTONDBLCLK

        /** Mouse messages made from pen or touch input carry MI_WP_SIGNATURE; bit 0x80 means touch. */
        fun isPenPromoted(extraInfo: Long): Boolean =
            (extraInfo and 0xFFFFFF00L) == 0xFF515700L && (extraInfo and 0x80L) == 0L

        fun defaultBackend(id: BackendId): PenBackend = when (id) {
            BackendId.WindowsInk -> WindowsInkBackend()
            BackendId.Wintab -> WintabBackend()
            BackendId.Mouse -> error("Mouse has no backend")
        }
    }
}

/**
 * When the pen was active, in wall-clock milliseconds: the last [size] pen samples (about 35 s
 * at 230 Hz) and the current in-range interval. Written on the input thread, read on the UI
 * thread.
 */
class PenActivity(private val size: Int = 8192, private val clock: () -> Long = System::currentTimeMillis) {
    private val times = LongArray(size)
    private var next = 0
    private var count = 0
    private var rangeStart = -1L

    /** Records a moment of pen activity that is not a sample (a promoted mouse message). */
    @Synchronized
    fun recordTime() {
        times[next] = clock()
        next = (next + 1) % size
        if (count < size) count++
    }

    @Synchronized
    fun record(e: PenEvent) {
        val now = clock()
        times[next] = now
        next = (next + 1) % size
        if (count < size) count++
        rangeStart = when {
            e.phase == PenPhase.Leave -> -1L
            rangeStart < 0 -> now
            else -> rangeStart
        }
    }

    /** True if the pen was in range at [t] (still in range now) or sent a sample within [graceMs] of [t]. */
    @Synchronized
    fun covers(t: Long, graceMs: Long): Boolean {
        if (rangeStart >= 0 && t >= rangeStart - graceMs) return true
        var i = (next - 1 + size) % size
        repeat(count) {
            val x = times[i]
            if (kotlin.math.abs(x - t) <= graceMs) return true
            if (x < t - graceMs) return false // older samples are further away
            i = (i - 1 + size) % size
        }
        return false
    }
}
