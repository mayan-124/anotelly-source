package app.anotelly.windows.app

import app.anotelly.windows.input.PenInputService
import com.sun.jna.Library
import com.sun.jna.Memory
import com.sun.jna.Native
import com.sun.jna.Pointer
import com.sun.jna.win32.StdCallLibrary
import java.awt.Window
import java.awt.event.ComponentAdapter
import java.awt.event.ComponentEvent
import java.awt.event.WindowEvent
import java.awt.event.WindowFocusListener
import java.util.concurrent.atomic.AtomicInteger

/**
 * Explains self-test failures caused by the desktop and not by the app. The self-test drives the
 * real mouse, keyboard and window, so a touch of the mouse, wheel or keyboard, a window snap or
 * another window taking focus changes what its fixed positions hit. While the self-test runs,
 * this counts real (not injected) mouse and keyboard input with low-level hooks and reports
 * window moves, resizes and focus changes. Which keys were pressed is never recorded.
 */
internal class SelfTestWatch(private val log: (String) -> Unit) {
    private val moves = AtomicInteger()
    private val buttons = AtomicInteger()
    private val wheel = AtomicInteger()
    private val keys = AtomicInteger()
    private var reported = 0

    /** Real input events seen so far. */
    val total: Int get() = moves.get() + buttons.get() + wheel.get() + keys.get()

    /** A line describing real input since the last call, or null if there was none. */
    fun takeReport(): String? {
        val t = total
        if (t == reported) return null
        reported = t
        return "REAL INPUT during the self-test (so far: ${moves.get()} mouse moves, ${buttons.get()} buttons, ${wheel.get()} wheel, ${keys.get()} keys)"
    }

    fun start(window: Window) {
        window.addComponentListener(object : ComponentAdapter() {
            override fun componentResized(e: ComponentEvent) = log("window resized to ${window.width}x${window.height}")
            override fun componentMoved(e: ComponentEvent) = log("window moved to ${window.x},${window.y}")
        })
        window.addWindowFocusListener(object : WindowFocusListener {
            override fun windowGainedFocus(e: WindowEvent) = log("window gained focus")
            override fun windowLostFocus(e: WindowEvent) = log("window LOST focus")
        })
        Thread(::hookLoop, "selftest-input-watch").apply { isDaemon = true }.start()
    }

    private fun hookLoop() {
        runCatching {
            val u = Hooks.I
            val mouse = object : HookProc {
                override fun callback(code: Int, wParam: Long, data: Pointer): Long {
                    // MSLLHOOKSTRUCT on x64: flags at 12, dwExtraInfo at 24.
                    if (code >= 0 && isReal(data.getInt(12), MOUSE_INJECTED, data.getLong(24))) {
                        when (wParam.toInt()) {
                            WM_MOUSEMOVE -> moves
                            WM_MOUSEWHEEL, WM_MOUSEHWHEEL -> wheel
                            else -> buttons
                        }.incrementAndGet()
                    }
                    return u.CallNextHookEx(0, code, wParam, data)
                }
            }
            val keyboard = object : HookProc {
                override fun callback(code: Int, wParam: Long, data: Pointer): Long {
                    // KBDLLHOOKSTRUCT on x64: flags at 8, dwExtraInfo at 16.
                    if (code >= 0 && isReal(data.getInt(8), KEY_INJECTED, data.getLong(16))) keys.incrementAndGet()
                    return u.CallNextHookEx(0, code, wParam, data)
                }
            }
            val module = com.sun.jna.platform.win32.Kernel32.INSTANCE.GetModuleHandle(null).pointer
            val m = u.SetWindowsHookExW(WH_MOUSE_LL, mouse, module, 0)
            val k = u.SetWindowsHookExW(WH_KEYBOARD_LL, keyboard, module, 0)
            log(if (m != 0L && k != 0L) "watching for real mouse and keyboard input" else "could not watch for real input")
            val msg = Memory(48)
            // Low-level hooks are called while this thread waits for messages.
            while (u.GetMessageW(msg, 0, 0, 0) > 0) Unit
            // Keep the callbacks reachable for as long as the hooks are installed.
            java.lang.ref.Reference.reachabilityFence(mouse)
            java.lang.ref.Reference.reachabilityFence(keyboard)
        }.onFailure { log("could not watch for real input: $it") }
    }

    private interface HookProc : StdCallLibrary.StdCallCallback {
        fun callback(code: Int, wParam: Long, data: Pointer): Long
    }

    @Suppress("FunctionName")
    private interface Hooks : Library {
        fun SetWindowsHookExW(id: Int, proc: HookProc, module: Pointer, thread: Int): Long
        fun CallNextHookEx(hook: Long, code: Int, wParam: Long, data: Pointer): Long
        fun GetMessageW(msg: Pointer, hwnd: Long, min: Int, max: Int): Int

        companion object {
            val I: Hooks by lazy { Native.load("user32", Hooks::class.java) }
        }
    }

    companion object {
        private const val WH_KEYBOARD_LL = 13
        private const val WH_MOUSE_LL = 14
        private const val WM_MOUSEMOVE = 0x0200
        private const val WM_MOUSEWHEEL = 0x020A
        private const val WM_MOUSEHWHEEL = 0x020E
        const val MOUSE_INJECTED = 0x1
        const val KEY_INJECTED = 0x10

        /** False for injected input (Robot) and for mouse messages Windows makes from a pen. */
        fun isReal(flags: Int, injectedBit: Int, extraInfo: Long): Boolean =
            flags and injectedBit == 0 && !PenInputService.isPenPromoted(extraInfo)
    }
}
