package app.anotelly.windows.input

import com.sun.jna.Callback
import com.sun.jna.Library
import com.sun.jna.Memory
import com.sun.jna.Native
import com.sun.jna.Pointer
import com.sun.jna.platform.win32.WinDef
import com.sun.jna.ptr.IntByReference
import com.sun.jna.ptr.LongByReference
import java.awt.Canvas
import java.awt.Component
import java.awt.Container
import java.awt.Window
import java.util.concurrent.CopyOnWriteArrayList

/**
 * Minimal Win32 bindings for the spike. x64 only: handles, WPARAM and LPARAM are passed as
 * Long. All functions exist on Windows 8+; the synthetic-pointer ones need Windows 10 1809+.
 */
@Suppress("FunctionName")
internal interface User32Ex : Library {
    fun SetWindowLongPtrW(hwnd: Long, index: Int, proc: WndProc): Long
    fun SetWindowLongPtrW(hwnd: Long, index: Int, proc: Long): Long
    fun GetWindowLongPtrW(hwnd: Long, index: Int): Long
    fun CallWindowProcW(prev: Long, hwnd: Long, msg: Int, wParam: Long, lParam: Long): Long
    fun GetPointerType(pointerId: Int, type: IntByReference): Boolean
    fun GetPointerPenInfo(pointerId: Int, info: Pointer): Boolean
    fun GetPointerPenInfoHistory(pointerId: Int, entries: IntByReference, info: Pointer): Boolean
    fun GetPointerDeviceRects(device: Long, deviceRect: WinDef.RECT, displayRect: WinDef.RECT): Boolean
    fun ClientToScreen(hwnd: Long, point: WinDef.POINT): Boolean
    fun GetClientRect(hwnd: Long, rect: WinDef.RECT): Boolean
    fun CreateSyntheticPointerDevice(type: Int, maxCount: Int, mode: Int): Long
    fun InjectSyntheticPointerInput(device: Long, info: Pointer, count: Int): Boolean
    fun DestroySyntheticPointerDevice(device: Long)
    fun SetForegroundWindow(hwnd: Long): Boolean
    fun GetAncestor(hwnd: Long, flags: Int): Long
    fun IsWindow(hwnd: Long): Boolean
    fun GetMessageExtraInfo(): Long
    fun WindowFromPoint(point: WinDef.POINT.ByValue): Long

    companion object {
        val I: User32Ex by lazy { Native.load("user32", User32Ex::class.java) }
    }
}

@Suppress("FunctionName")
internal interface Kernel32Ex : Library {
    fun QueryPerformanceCounter(count: LongByReference): Boolean
    fun QueryPerformanceFrequency(freq: LongByReference): Boolean
    fun GetTickCount(): Int
    fun GetLastError(): Int

    companion object {
        val I: Kernel32Ex by lazy { Native.load("kernel32", Kernel32Ex::class.java) }
    }
}

internal interface WndProc : Callback {
    fun callback(hwnd: Long, msg: Int, wParam: Long, lParam: Long): Long
}

internal object Qpc {
    private val freq: Long by lazy { LongByReference().also { Kernel32Ex.I.QueryPerformanceFrequency(it) }.value }
    fun now(): Long = LongByReference().also { Kernel32Ex.I.QueryPerformanceCounter(it) }.value
    /** Milliseconds from QPC tick [then] to now. */
    fun msSince(then: Long): Float = (now() - then) * 1000f / freq
}

/**
 * Subclasses a window procedure so backends see its messages first. Every message is passed on
 * to the original procedure unless a handler returns a value, so AWT and Compose keep working
 * (the pen's promoted mouse messages still click buttons).
 */
internal class HwndSubclass(private val hwnd: Long) : WindowMessageHook {
    private val handlers = CopyOnWriteArrayList<(Int, Long, Long) -> Long?>()
    private var previous = 0L
    private val proc = object : WndProc {
        override fun callback(hwnd: Long, msg: Int, wParam: Long, lParam: Long): Long {
            try {
                for (h in handlers) h(msg, wParam, lParam)?.let { return it }
            } catch (t: Throwable) {
                System.err.println("[spike] message handler failed: $t")
            }
            return User32Ex.I.CallWindowProcW(previous, hwnd, msg, wParam, lParam)
        }
    }

    @Synchronized
    override fun add(handler: (msg: Int, wParam: Long, lParam: Long) -> Long?) {
        if (previous == 0L) {
            previous = User32Ex.I.SetWindowLongPtrW(hwnd, GWLP_WNDPROC, proc)
            check(previous != 0L) { "SetWindowLongPtr failed (error ${Kernel32Ex.I.GetLastError()})" }
        }
        handlers += handler
    }

    @Synchronized
    override fun remove(handler: (msg: Int, wParam: Long, lParam: Long) -> Long?) {
        handlers -= handler
        // The procedure stays installed (another subclass may sit on top of it); with no
        // handlers it only forwards.
    }

    companion object {
        const val GWLP_WNDPROC = -4
    }
}

/**
 * Resolves the HWND that receives input in a Compose window: skiko's heavyweight canvas. If
 * the window holds several heavyweight canvases, the largest one that is showing is used (pen
 * messages go to the window under the pen, which for the page is the main canvas).
 */
class AwtPenHost(window: Window) : PenHost {
    override val canvasHwnd: Long
    override val subclass: WindowMessageHook

    init {
        val canvas = mainCanvas(window) ?: error("No heavyweight canvas in the Compose window")
        canvasHwnd = Native.getComponentID(canvas)
        check(canvasHwnd != 0L) { "Canvas has no HWND yet" }
        subclass = HwndSubclass(canvasHwnd)
    }

    private val rect = WinDef.RECT()

    override fun contains(x: Float, y: Float): Boolean = synchronized(rect) {
        User32Ex.I.GetClientRect(canvasHwnd, rect) && x >= 0 && y >= 0 && x < rect.right && y < rect.bottom
    }

    private val root = User32Ex.I.GetAncestor(canvasHwnd, GA_ROOT)
    private val pt = WinDef.POINT.ByValue()

    override fun ownsPoint(x: Float, y: Float): Boolean = synchronized(pt) {
        val o = clientOrigin()
        pt.x = o.x + x.toInt()
        pt.y = o.y + y.toInt()
        val under = User32Ex.I.WindowFromPoint(pt)
        under != 0L && User32Ex.I.GetAncestor(under, GA_ROOT) == root
    }

    /** Screen position (physical px) of the canvas client area's top-left corner. */
    fun clientOrigin(): WinDef.POINT = WinDef.POINT(0, 0).also { User32Ex.I.ClientToScreen(canvasHwnd, it) }

    companion object {
        private const val GA_ROOT = 2

        fun canvases(c: Component, out: MutableList<Canvas> = ArrayList()): List<Canvas> {
            if (c is Canvas) out += c
            if (c is Container) for (child in c.components) canvases(child, out)
            return out
        }

        fun mainCanvas(window: Window): Canvas? =
            canvases(window).filter { it.isShowing }.maxByOrNull { it.width.toLong() * it.height }
                ?: canvases(window).firstOrNull()

        /** HWND of the canvas [AwtPenHost] would use now, or 0. */
        fun currentHwnd(window: Window): Long = mainCanvas(window)?.let { runCatching { Native.getComponentID(it) }.getOrDefault(0L) } ?: 0L

        /** One line per heavyweight canvas, for the input log. */
        fun describe(window: Window): String = canvases(window).joinToString("; ") { c ->
            val h = runCatching { Native.getComponentID(c) }.getOrDefault(0L)
            "${c.javaClass.simpleName} hwnd=0x${h.toString(16)} ${c.width}x${c.height} showing=${c.isShowing}"
        }.ifEmpty { "no heavyweight canvas" }
    }
}

/** Raw native memory reads, little-endian, as Win32 structs are laid out on x64. */
internal fun Memory.i32(offset: Long) = getInt(offset)
internal fun Memory.i64(offset: Long) = getLong(offset)
