package app.anotelly.windows.input

import app.anotelly.core.ink.PointerKind
import com.sun.jna.Memory
import com.sun.jna.platform.win32.WinDef
import com.sun.jna.ptr.IntByReference

/**
 * Approach B: own JNA hook on the Windows Ink pointer API. Subclasses the canvas HWND, reads
 * WM_POINTER* messages for pen pointers and pulls every coalesced sample with
 * GetPointerPenInfoHistory. Messages are always passed on, so Windows still promotes the pen
 * to mouse for the rest of the UI. Positions use the HIMETRIC location mapped through the
 * device rectangles, which keeps sub-pixel precision.
 *
 * Needs the driver in "Windows Ink" mode (Wacom: "Use Windows Ink" on). With Windows Ink off,
 * Windows sees only a mouse and this backend receives nothing.
 */
class WindowsInkBackend : PenBackend {
    override val id = BackendId.WindowsInk
    private var hook: WindowMessageHook? = null
    private var hwnd = 0L
    private var sink: ((PenEvent) -> Unit)? = null
    private val handler: (Int, Long, Long) -> Long? = ::onMessage
    private val one = Memory(PEN_INFO_SIZE)
    private var history = Memory(PEN_INFO_SIZE * 32)
    private val typeRef = IntByReference()
    private val countRef = IntByReference()
    private val deviceRects = HashMap<Long, Pair<WinDef.RECT, WinDef.RECT>>()
    private val origin = WinDef.POINT()
    private var lastX = 0f
    private var lastY = 0f
    /** Last pointer frame delivered; frames can arrive twice (ENTER then UPDATE, DOWN then UPDATE history). */
    private var lastFrame = -1

    override fun start(host: PenHost, sink: (PenEvent) -> Unit): String {
        this.sink = sink
        hwnd = host.canvasHwnd
        hook = host.subclass.also { it.add(handler) }
        return "Windows Ink pointer API (WM_POINTER) on HWND 0x${hwnd.toString(16)}"
    }

    override fun stop() {
        hook?.remove(handler)
        hook = null
        sink = null
    }

    private fun onMessage(msg: Int, wParam: Long, lParam: Long): Long? {
        when (msg) {
            WM_TABLET_QUERYSYSTEMGESTURESTATUS ->
                // No press-and-hold right-click, no flicks, no tap feedback: they delay pen input.
                return (TABLET_DISABLE_PRESSANDHOLD or TABLET_DISABLE_PENTAPFEEDBACK or
                    TABLET_DISABLE_PENBARRELFEEDBACK or TABLET_DISABLE_FLICKS).toLong()
            WM_POINTERUPDATE, WM_POINTERDOWN, WM_POINTERUP, WM_POINTERENTER, WM_POINTERLEAVE,
            WM_POINTERCAPTURECHANGED -> handlePointer(msg, (wParam and 0xFFFF).toInt())
        }
        return null
    }

    private fun handlePointer(msg: Int, pointerId: Int) {
        val out = sink ?: return
        val u = User32Ex.I
        if (!u.GetPointerType(pointerId, typeRef) || typeRef.value != PT_PEN) return
        val received = System.nanoTime()
        if (msg == WM_POINTERLEAVE || msg == WM_POINTERCAPTURECHANGED) {
            lastFrame = -1
            out(PenEvent(PenPhase.Leave, PointerKind.Tablet, lastX, lastY, null, receivedNanos = received, raw = "msg=0x${msg.toString(16)}"))
            return
        }
        if (!u.GetPointerPenInfo(pointerId, one)) return
        val historyCount = one.getInt(68).coerceAtLeast(1)
        origin.x = 0; origin.y = 0
        u.ClientToScreen(hwnd, origin)
        if (historyCount == 1) {
            deliver(out, one, 0, msg, received, historical = false)
            return
        }
        if (history.size() < historyCount.toLong() * PEN_INFO_SIZE) history = Memory(historyCount.toLong() * PEN_INFO_SIZE)
        countRef.value = historyCount
        if (!u.GetPointerPenInfoHistory(pointerId, countRef, history)) {
            deliver(out, one, 0, msg, received, historical = false)
            return
        }
        // Newest first: deliver oldest to newest.
        val n = countRef.value
        for (i in n - 1 downTo 0) deliver(out, history, i.toLong() * PEN_INFO_SIZE, msg, received, historical = i != 0)
    }

    private fun deliver(out: (PenEvent) -> Unit, m: Memory, base: Long, msg: Int, received: Long, historical: Boolean) {
        val frame = m.getInt(base + 8)
        // Frame ids increase per pointer; skip ones already delivered (signed difference handles wrap).
        if (lastFrame != -1 && frame - lastFrame <= 0) return
        lastFrame = frame
        out(parse(m, base, msg, received, historical))
    }

    private fun parse(m: Memory, base: Long, msg: Int, received: Long, historical: Boolean): PenEvent {
        val flags = m.getInt(base + 12)
        val device = m.getLong(base + 16)
        val penFlags = m.getInt(base + 96)
        val mask = m.getInt(base + 100)
        val rawPressure = m.getInt(base + 104)
        val tiltX = m.getInt(base + 112)
        val tiltY = m.getInt(base + 116)
        val qpc = m.getLong(base + 80)

        val (sx, sy) = screenPosition(m, base, device)
        val x = sx - origin.x
        val y = sy - origin.y
        lastX = x; lastY = y
        val phase = when {
            flags and POINTER_FLAG_DOWN != 0 -> PenPhase.Down
            flags and POINTER_FLAG_UP != 0 -> PenPhase.Up
            flags and POINTER_FLAG_INCONTACT != 0 -> PenPhase.Move
            flags and POINTER_FLAG_INRANGE != 0 -> PenPhase.Hover
            else -> PenPhase.Leave
        }
        val eraser = penFlags and (PEN_FLAG_INVERTED or PEN_FLAG_ERASER) != 0
        return PenEvent(
            phase = phase,
            kind = if (eraser) PointerKind.StylusEraser else PointerKind.Tablet,
            x = x,
            y = y,
            pressure = if (mask and PEN_MASK_PRESSURE != 0) rawPressure / 1024f else null,
            tiltXDeg = if (mask and PEN_MASK_TILT_X != 0) tiltX.toFloat() else null,
            tiltYDeg = if (mask and PEN_MASK_TILT_Y != 0) tiltY.toFloat() else null,
            barrel = penFlags and PEN_FLAG_BARREL != 0,
            // WM_POINTER has one barrel flag; a second barrel button is usually mapped by the
            // driver to a mouse button, which arrives as POINTER_FLAG_THIRDBUTTON if at all.
            barrel2 = flags and POINTER_FLAG_THIRDBUTTON != 0,
            eraser = eraser,
            receivedNanos = received,
            osDelayMs = if (qpc != 0L) Qpc.msSince(qpc) else null,
            historical = historical,
            raw = "msg=0x%x flags=0x%x pen=0x%x mask=0x%x p=%d tx=%d ty=%d".format(msg, flags, penFlags, mask, rawPressure, tiltX, tiltY),
        )
    }

    /** Sub-pixel screen position from the HIMETRIC location, falling back to whole pixels. */
    private fun screenPosition(m: Memory, base: Long, device: Long): Pair<Float, Float> {
        val px = m.getInt(base + 32).toFloat()
        val py = m.getInt(base + 36).toFloat()
        if (device == 0L) return px to py
        val rects = deviceRects.getOrPut(device) {
            val d = WinDef.RECT(); val s = WinDef.RECT()
            if (!User32Ex.I.GetPointerDeviceRects(device, d, s)) return px to py
            d to s
        }
        val (d, s) = rects
        val hx = m.getInt(base + 40).toFloat()
        val hy = m.getInt(base + 44).toFloat()
        val dw = (d.right - d.left).toFloat(); val dh = (d.bottom - d.top).toFloat()
        if (dw <= 0f || dh <= 0f) return px to py
        val fx = s.left + (hx - d.left) * (s.right - s.left) / dw
        val fy = s.top + (hy - d.top) * (s.bottom - s.top) / dh
        // Trust the mapping only when it agrees with the pixel location.
        return if (kotlin.math.abs(fx - px) <= 2f && kotlin.math.abs(fy - py) <= 2f) fx to fy else px to py
    }

    companion object {
        /** sizeof(POINTER_PEN_INFO) on x64. */
        const val PEN_INFO_SIZE = 120L
        const val PT_PEN = 3
        const val WM_POINTERUPDATE = 0x0245
        const val WM_POINTERDOWN = 0x0246
        const val WM_POINTERUP = 0x0247
        const val WM_POINTERENTER = 0x0249
        const val WM_POINTERLEAVE = 0x024A
        const val WM_POINTERCAPTURECHANGED = 0x024C
        const val WM_TABLET_QUERYSYSTEMGESTURESTATUS = 0x02CC
        const val TABLET_DISABLE_PRESSANDHOLD = 0x1
        const val TABLET_DISABLE_PENTAPFEEDBACK = 0x8
        const val TABLET_DISABLE_PENBARRELFEEDBACK = 0x10
        const val TABLET_DISABLE_FLICKS = 0x10000
        const val POINTER_FLAG_INRANGE = 0x2
        const val POINTER_FLAG_INCONTACT = 0x4
        const val POINTER_FLAG_THIRDBUTTON = 0x40
        const val POINTER_FLAG_DOWN = 0x10000
        const val POINTER_FLAG_UP = 0x40000
        const val PEN_FLAG_BARREL = 0x1
        const val PEN_FLAG_INVERTED = 0x2
        const val PEN_FLAG_ERASER = 0x4
        const val PEN_MASK_PRESSURE = 0x1
        const val PEN_MASK_TILT_X = 0x4
        const val PEN_MASK_TILT_Y = 0x8
    }
}
