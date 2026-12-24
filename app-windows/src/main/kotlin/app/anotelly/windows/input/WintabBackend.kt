package app.anotelly.windows.input

import app.anotelly.core.ink.PointerKind
import com.sun.jna.Library
import com.sun.jna.Memory
import com.sun.jna.Native
import com.sun.jna.Pointer
import kotlin.math.abs
import kotlin.math.atan
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.tan

/** Wintab 1.4 entry points (wintab32.dll ships with the tablet driver, not with Windows). */
@Suppress("FunctionName")
internal interface Wintab32 : Library {
    fun WTInfoW(category: Int, index: Int, output: Pointer?): Int
    fun WTOpenW(hwnd: Long, logContext: Pointer, enable: Boolean): Long
    fun WTClose(ctx: Long): Boolean
    fun WTPacketsGet(ctx: Long, maxPackets: Int, packets: Pointer): Int
    fun WTEnable(ctx: Long, enable: Boolean): Boolean
    fun WTOverlap(ctx: Long, toTop: Boolean): Boolean
    fun WTQueueSizeSet(ctx: Long, size: Int): Boolean
}

/**
 * The Wintab context fields the spike uses, read from a LOGCONTEXTW. Pure data so the
 * tablet-to-screen mapping can be unit-tested.
 */
data class WintabContext(
    val outOrgX: Int, val outOrgY: Int, val outExtX: Int, val outExtY: Int,
    val sysOrgX: Int, val sysOrgY: Int, val sysExtX: Int, val sysExtY: Int,
) {
    /**
     * Tablet counts to screen pixels (float, sub-pixel). Wintab's y axis points up unless the
     * output extent is negative.
     */
    fun toScreen(x: Int, y: Int): Pair<Float, Float> {
        val fx = (x - outOrgX).toFloat() / abs(outExtX)
        var fy = (y - outOrgY).toFloat() / abs(outExtY)
        if (outExtY > 0) fy = 1f - fy
        return (sysOrgX + fx * sysExtX) to (sysOrgY + fy * sysExtY)
    }
}

/** Converts Wintab orientation (altitude/azimuth in device units) to tiltX/tiltY degrees. */
fun wintabTilt(altitude: Int, azimuth: Int, altitudeMax: Int, azimuthMax: Int): Pair<Float, Float> {
    // Altitude: angle above the tablet (90° = upright). Negative on some devices for the eraser.
    val altDeg = abs(altitude) * 90.0 / altitudeMax
    val azRad = Math.toRadians(azimuth * 360.0 / (azimuthMax + 1))
    val tiltFromVertical = Math.toRadians(90.0 - altDeg)
    // Azimuth is clockwise from the tablet's top: x grows to the right, y grows toward the user.
    val t = tan(tiltFromVertical.coerceAtMost(Math.toRadians(89.0)))
    val tx = Math.toDegrees(atan(t * sin(azRad))).toFloat()
    val ty = Math.toDegrees(atan(-t * cos(azRad))).toFloat()
    return tx to ty
}

/**
 * Approach C: own JNA hook on Wintab, the classic tablet API (works in every driver mode,
 * including Wacom with "Use Windows Ink" off). Opens a system context with messages sent to
 * the canvas HWND, then drains the packet queue on each WT_PACKET. Positions come in full tablet
 * resolution and are mapped to screen pixels with sub-pixel precision.
 */
class WintabBackend : PenBackend {
    override val id = BackendId.Wintab
    private var wt: Wintab32? = null
    private var ctx = 0L
    private var hook: WindowMessageHook? = null
    private var hwnd = 0L
    private var sink: ((PenEvent) -> Unit)? = null
    private val handler: (Int, Long, Long) -> Long? = ::onMessage
    private val packets = Memory(PACKET_SIZE * MAX_PACKETS)
    private val origin = com.sun.jna.platform.win32.WinDef.POINT()
    private var msgBase = WT_DEFBASE
    private lateinit var context: WintabContext
    private var pressureMin = 0
    private var pressureMax = 1
    private var altitudeMax = 0
    private var azimuthMax = 3599
    private var lastX = 0f
    private var lastY = 0f
    private var down = false
    /** WT_PROXIMITY messages seen and the last lParam, shown in the raw field for the tablet report. */
    private var proximityCount = 0
    private var lastProximity = 0L

    override fun start(host: PenHost, sink: (PenEvent) -> Unit): String {
        val lib = try {
            Native.load("wintab32", Wintab32::class.java)
        } catch (e: UnsatisfiedLinkError) {
            error("wintab32.dll not found: no Wintab driver installed")
        }
        if (lib.WTInfoW(0, 0, null) == 0) error("Wintab services are not available")
        wt = lib
        this.sink = sink
        hwnd = host.canvasHwnd

        val name = infoString(lib, WTI_DEVICES, DVC_NAME)
        val ifc = infoString(lib, WTI_INTERFACE, IFC_WINTABID)
        val version = Memory(2).also { lib.WTInfoW(WTI_INTERFACE, IFC_SPECVERSION, it) }.getShort(0).toInt()
        val p = Memory(16).also { lib.WTInfoW(WTI_DEVICES, DVC_NPRESSURE, it) }
        pressureMin = p.getInt(0); pressureMax = p.getInt(4).coerceAtLeast(pressureMin + 1)
        val o = Memory(48).also { it.clear() }
        val hasOrientation = lib.WTInfoW(WTI_DEVICES, DVC_ORIENTATION, o) != 0
        if (hasOrientation) {
            azimuthMax = o.getInt(4).takeIf { it > 0 } ?: 3599
            altitudeMax = o.getInt(16 + 4)
        }

        val lc = Memory(LOGCONTEXT_SIZE).also { it.clear() }
        check(lib.WTInfoW(WTI_DEFSYSCTX, 0, lc) != 0) { "WTInfo(WTI_DEFSYSCTX) failed" }
        val ctxName = "Anotelly pen spike"
        for (i in 0 until 40) lc.setChar(i * 2L, if (i < ctxName.length) ctxName[i] else 0.toChar())
        lc.setInt(LC_OPTIONS, lc.getInt(LC_OPTIONS) or CXO_MESSAGES or CXO_SYSTEM)
        lc.setInt(LC_PKTDATA, PACKETDATA)
        lc.setInt(LC_PKTMODE, 0) // absolute everything; buttons as a bitmask
        lc.setInt(LC_MOVEMASK, PACKETDATA)
        lc.setInt(LC_OUTORGX, 0); lc.setInt(LC_OUTORGY, 0)
        lc.setInt(LC_OUTEXTX, lc.getInt(LC_INEXTX)); lc.setInt(LC_OUTEXTY, lc.getInt(LC_INEXTY))
        msgBase = lc.getInt(LC_MSGBASE).takeIf { it != 0 } ?: WT_DEFBASE

        hook = host.subclass.also { it.add(handler) }
        ctx = lib.WTOpenW(hwnd, lc, true)
        if (ctx == 0L) {
            stop()
            error("WTOpen failed")
        }
        lib.WTQueueSizeSet(ctx, 128)
        lib.WTOverlap(ctx, true)
        context = WintabContext(
            lc.getInt(LC_OUTORGX), lc.getInt(LC_OUTORGY), lc.getInt(LC_OUTEXTX), lc.getInt(LC_OUTEXTY),
            lc.getInt(LC_SYSORGX), lc.getInt(LC_SYSORGY), lc.getInt(LC_SYSEXTX), lc.getInt(LC_SYSEXTY),
        )
        return "Wintab ${version shr 8}.${version and 0xFF} \"$ifc\", device \"$name\", " +
            "pressure $pressureMin..$pressureMax, tilt ${if (altitudeMax > 0) "yes" else "no"}, " +
            "tablet ${context.outExtX}x${context.outExtY} → screen ${context.sysExtX}x${context.sysExtY}"
    }

    override fun stop() {
        hook?.remove(handler)
        hook = null
        if (ctx != 0L) wt?.WTClose(ctx)
        ctx = 0L
        sink = null
    }

    private fun onMessage(msg: Int, wParam: Long, lParam: Long): Long? {
        if (ctx == 0L) return null
        when (msg) {
            // wParam: packet serial, lParam: context.
            msgBase + WT_PACKET_OFF -> if (lParam == ctx) drain() else return null
            // wParam: context, lParam: LOWORD entering the context, HIWORD entering hardware proximity.
            msgBase + WT_PROXIMITY_OFF -> {
                // Only one context is open, so its handle is not checked: the XP-Pen driver never
                // produced a leave with the strict check (tablet test, 2026-12-07).
                proximityCount++
                lastProximity = lParam
                val enteringContext = lParam.toInt() and 0xFFFF != 0
                val inProximity = (lParam.toInt() ushr 16) and 0xFFFF != 0
                if (!inProximity || !enteringContext) {
                    down = false
                    sink?.invoke(PenEvent(PenPhase.Leave, PointerKind.Tablet, lastX, lastY, null, raw = "WT_PROXIMITY lParam=0x%x".format(lParam)))
                }
            }
            else -> return null
        }
        return 0L
    }

    private fun drain() {
        val out = sink ?: return
        val lib = wt ?: return
        val n = lib.WTPacketsGet(ctx, MAX_PACKETS, packets)
        if (n <= 0) return
        val received = System.nanoTime()
        origin.x = 0; origin.y = 0
        User32Ex.I.ClientToScreen(hwnd, origin)
        val tick = Kernel32Ex.I.GetTickCount()
        for (i in 0 until n) {
            val b = i.toLong() * PACKET_SIZE
            val status = packets.getInt(b + 0)
            val time = packets.getInt(b + 4)
            val cursor = packets.getInt(b + 8)
            val buttons = packets.getInt(b + 12)
            val px = packets.getInt(b + 16)
            val py = packets.getInt(b + 20)
            val pressure = packets.getInt(b + 24)
            val azimuth = packets.getInt(b + 28)
            val altitude = packets.getInt(b + 32)
            val (sx, sy) = context.toScreen(px, py)
            val x = sx - origin.x
            val y = sy - origin.y
            val outOfRange = status and TPS_PROXIMITY != 0
            val tip = buttons and 1 != 0
            val phase = when {
                outOfRange -> PenPhase.Leave.also { down = false }
                tip && !down -> PenPhase.Down.also { down = true }
                tip -> PenPhase.Move
                down -> PenPhase.Up.also { down = false }
                else -> PenPhase.Hover
            }
            // TPS_INVERT is the standard eraser flag. Some drivers instead switch to the eraser
            // cursor, which by Wintab convention is index 2 of each group of 3 (puck, pen, eraser).
            val eraser = status and TPS_INVERT != 0 || cursor % 3 == 2
            val tilt = if (altitudeMax > 0) wintabTilt(altitude, azimuth, altitudeMax, azimuthMax) else null
            lastX = x; lastY = y
            val delay = (tick - time).toFloat()
            out(
                PenEvent(
                    phase = phase,
                    kind = if (eraser) PointerKind.StylusEraser else PointerKind.Tablet,
                    x = x,
                    y = y,
                    pressure = ((pressure - pressureMin).toFloat() / (pressureMax - pressureMin)).coerceIn(0f, 1f),
                    tiltXDeg = tilt?.first,
                    tiltYDeg = tilt?.second,
                    barrel = buttons and 2 != 0,
                    barrel2 = buttons and 4 != 0,
                    eraser = eraser,
                    receivedNanos = received,
                    // pkTime is GetTickCount-based on most drivers; drop it when it is not.
                    osDelayMs = delay.takeIf { it in 0f..1000f },
                    historical = i < n - 1,
                    raw = "status=0x%x cursor=%d buttons=0x%x xy=%d,%d p=%d alt=%d az=%d t=%d prox=%d/0x%x"
                        .format(status, cursor, buttons, px, py, pressure, altitude, azimuth, time, proximityCount, lastProximity),
                ),
            )
        }
    }

    private fun infoString(lib: Wintab32, category: Int, index: Int): String {
        val size = lib.WTInfoW(category, index, null)
        if (size <= 0) return "?"
        val m = Memory(size.toLong() + 2).also { it.clear() }
        lib.WTInfoW(category, index, m)
        return m.getWideString(0).trim()
    }

    companion object {
        const val WT_DEFBASE = 0x7FF0
        const val WT_PACKET_OFF = 0
        const val WT_PROXIMITY_OFF = 5
        const val WTI_INTERFACE = 1
        const val IFC_WINTABID = 1
        const val IFC_SPECVERSION = 2
        const val WTI_DEFSYSCTX = 4
        const val WTI_DEVICES = 100
        const val DVC_NAME = 1
        const val DVC_NPRESSURE = 15
        const val DVC_ORIENTATION = 17
        const val CXO_SYSTEM = 0x1
        const val CXO_MESSAGES = 0x4
        const val TPS_PROXIMITY = 0x1
        const val TPS_INVERT = 0x10

        // PK_STATUS | PK_TIME | PK_CURSOR | PK_BUTTONS | PK_X | PK_Y | PK_NORMAL_PRESSURE | PK_ORIENTATION.
        // Packet fields come in bit order: status, time, cursor, buttons, x, y, pressure, orientation.
        const val PACKETDATA = 0x2 or 0x4 or 0x20 or 0x40 or 0x80 or 0x100 or 0x400 or 0x1000
        const val PACKET_SIZE = 40L
        const val MAX_PACKETS = 64

        // LOGCONTEXTW layout: WCHAR lcName[40], then 4-byte fields.
        const val LOGCONTEXT_SIZE = 212L
        const val LC_OPTIONS = 80L
        const val LC_MSGBASE = 92L
        const val LC_PKTDATA = 104L
        const val LC_PKTMODE = 108L
        const val LC_MOVEMASK = 112L
        const val LC_INEXTX = 136L
        const val LC_INEXTY = 140L
        const val LC_OUTORGX = 148L
        const val LC_OUTORGY = 152L
        const val LC_OUTEXTX = 160L
        const val LC_OUTEXTY = 164L
        const val LC_SYSORGX = 188L
        const val LC_SYSORGY = 192L
        const val LC_SYSEXTX = 196L
        const val LC_SYSEXTY = 200L
    }
}
