package app.anotelly.windows.input

import app.anotelly.core.ink.PointerKind
import kotlin.math.atan
import kotlin.math.atan2
import kotlin.math.sqrt
import kotlin.math.tan

/**
 * The pen input paths. Every one implements [PenBackend]. (The phase 4 spike also compared the
 * compose-stylus library; it was dropped in phase 5, see docs/phase4-windows-spike.md.)
 */
enum class BackendId(val label: String, val detail: String) {
    Mouse("Mouse only", "Compose/AWT pointer events; pressure simulated from speed"),
    WindowsInk("Windows Ink", "Own JNA hook: WM_POINTER pen messages + GetPointerPenInfoHistory"),
    Wintab("Wintab", "Own JNA hook: wintab32.dll from the tablet driver"),
}

enum class PenPhase { Hover, Down, Move, Up, Leave }

/**
 * One pen sample in the shape every backend converts to.
 * Coordinates are window-content pixels (the same space Compose uses for the root).
 */
data class PenEvent(
    val phase: PenPhase,
    val kind: PointerKind,
    val x: Float,
    val y: Float,
    /** 0..1, or null when the device or API reports none. */
    val pressure: Float?,
    /** Degrees, -90..90, positive = leaning right / toward the user. Null when not reported. */
    val tiltXDeg: Float? = null,
    val tiltYDeg: Float? = null,
    val barrel: Boolean = false,
    val barrel2: Boolean = false,
    val eraser: Boolean = false,
    /** System.nanoTime() when this process first saw the sample. */
    val receivedNanos: Long = System.nanoTime(),
    /** OS or driver timestamp to [receivedNanos], in ms, when the API gives a timestamp. */
    val osDelayMs: Float? = null,
    /** True for a coalesced (history) sample delivered with a later one. */
    val historical: Boolean = false,
    /** Backend-specific raw fields, shown in the overlay for the test report. */
    val raw: String = "",
) {
    val inContact get() = phase == PenPhase.Down || phase == PenPhase.Move
    val inRange get() = phase != PenPhase.Leave

    /** Tilt away from vertical (radians) and azimuth (radians, 0 = +x), as core-ink stores them. */
    val tiltRad: Float get() = tiltOf(tiltXDeg, tiltYDeg).first
    val azimuthRad: Float get() = tiltOf(tiltXDeg, tiltYDeg).second
}

/** Converts tiltX/tiltY (degrees) to (tilt from vertical, azimuth), both radians. */
fun tiltOf(tiltXDeg: Float?, tiltYDeg: Float?): Pair<Float, Float> {
    if (tiltXDeg == null || tiltYDeg == null) return 0f to 0f
    val tx = tan(Math.toRadians(tiltXDeg.toDouble().coerceIn(-89.0, 89.0)))
    val ty = tan(Math.toRadians(tiltYDeg.toDouble().coerceIn(-89.0, 89.0)))
    val tilt = atan(sqrt(tx * tx + ty * ty)).toFloat()
    val az = if (tx == 0.0 && ty == 0.0) 0f else atan2(ty, tx).toFloat()
    return tilt to az
}

/** Where a backend attaches. Created on the EDT once the window is showing. */
interface PenHost {
    /** HWND of the heavyweight canvas Compose renders into (input targets this window). */
    val canvasHwnd: Long
    /** Message hook on [canvasHwnd], shared by the backends that need window messages. */
    val subclass: WindowMessageHook
    /** True when ([x], [y]), in the canvas's client pixels, is inside the window's client area. */
    fun contains(x: Float, y: Float): Boolean
    /** True when the screen point under ([x], [y]) belongs to this app's window (no other window on top). */
    fun ownsPoint(x: Float, y: Float): Boolean = contains(x, y)
}

/** Lets backends see a window's messages before the window's own procedure. */
interface WindowMessageHook {
    /** [handler] returns a result to swallow the message, or null to pass it on. */
    fun add(handler: (msg: Int, wParam: Long, lParam: Long) -> Long?)
    fun remove(handler: (msg: Int, wParam: Long, lParam: Long) -> Long?)
}

/**
 * One way of getting pen input. [start] runs on the EDT; [sink] may be called from any thread
 * and must be cheap. A backend that cannot run throws with a message saying why.
 */
interface PenBackend {
    val id: BackendId
    /** Returns a one-line status for the overlay (device name, API version...). */
    fun start(host: PenHost, sink: (PenEvent) -> Unit): String
    fun stop()
}
