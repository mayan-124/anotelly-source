package app.anotelly.windows.input

import app.anotelly.core.ink.PointerKind

/**
 * Chooses between Windows Ink and Wintab when both are listening (input mode "Automatic").
 *
 * - Windows Ink is the main path: its first pen event chooses it at once. From then on Wintab
 *   events are dropped (the caller closes the Wintab context).
 * - Wintab is chosen when it reports the pen over the app window and Windows Ink reports
 *   nothing: after [confirmPackets] packets over the window, or at once on a packet with the
 *   tip down (a pen touching the page that Windows Ink did not report means Windows Ink is not
 *   getting the pen, e.g. the tablet driver has Windows Ink off). Packets held while deciding
 *   are delivered in order once Wintab is chosen, so the start of a stroke is not lost.
 * - If Windows Ink reports a pen later, it takes over (an open Wintab stroke ends with a Leave).
 *
 * Wintab sees the pen anywhere on the tablet, also over other apps; packets outside the app
 * window are not evidence, because Windows Ink only reports the pen over this window. Neither
 * is a contact that started outside the window and was dragged over it: Windows sends that
 * contact's pointer messages to the window where it started, so Windows Ink here stays silent
 * even when it works (seen with the real XP-Pen, 2026-12-07). Out of
 * range packets and proximity messages do not reset the count (the XP-Pen driver's proximity
 * messages are not reliable, see docs/phase4-windows-spike.md).
 *
 * [lastEvidenceNanos] is the time of the last pen sample from either API, delivered or held:
 * while it is recent, the pen's own (promoted) mouse events must not draw.
 *
 * Both backends call from the window's message thread; methods are synchronized anyway.
 */
class AutoSelector(private val confirmPackets: Int = 8, private val maxHeld: Int = 512) {
    enum class Source { None, WindowsInk, Wintab }

    @Volatile
    var chosen = Source.None
        private set

    @Volatile
    var lastEvidenceNanos = 0L
        private set

    /** Called (on the input thread) when [chosen] changes. */
    var onChosen: (Source) -> Unit = {}

    private val held = ArrayList<PenEvent>()
    private var inWindowPackets = 0
    /** True from a Wintab contact that began outside the window until the pen lifts. */
    private var foreignContact = false
    private var inContact = false

    @Synchronized
    fun fromWindowsInk(e: PenEvent, out: (PenEvent) -> Unit) {
        lastEvidenceNanos = e.receivedNanos
        when (chosen) {
            Source.WindowsInk -> out(e)
            Source.Wintab -> {
                out(PenEvent(PenPhase.Leave, PointerKind.Tablet, e.x, e.y, null, receivedNanos = e.receivedNanos, raw = "switch to Windows Ink"))
                choose(Source.WindowsInk)
                out(e)
            }
            Source.None -> {
                held.clear()
                inWindowPackets = 0
                choose(Source.WindowsInk)
                out(e)
            }
        }
    }

    @Synchronized
    fun fromWintab(e: PenEvent, overWindow: Boolean, out: (PenEvent) -> Unit) {
        when (chosen) {
            Source.Wintab -> {
                lastEvidenceNanos = e.receivedNanos
                out(e)
            }
            Source.WindowsInk -> Unit
            Source.None -> {
                if (e.inContact && !inContact) foreignContact = !overWindow // a contact starts here
                if (!e.inContact) foreignContact = false
                inContact = e.inContact
                if (foreignContact) {
                    held.clear()
                    inWindowPackets = 0
                    return
                }
                if (e.phase == PenPhase.Leave) {
                    if (held.isNotEmpty()) held += e
                    return
                }
                if (!overWindow) {
                    // The pen is over another app: whatever was held is not ours to draw.
                    held.clear()
                    inWindowPackets = 0
                    return
                }
                lastEvidenceNanos = e.receivedNanos
                held += e
                if (held.size > maxHeld) held.removeAt(0)
                inWindowPackets++
                if (inWindowPackets >= confirmPackets || e.inContact) {
                    choose(Source.Wintab)
                    val replay = held.toList()
                    held.clear()
                    replay.forEach(out)
                }
            }
        }
    }

    /** Forgets the choice (the input mode changed or the backends restarted). */
    @Synchronized
    fun reset() {
        held.clear()
        inWindowPackets = 0
        foreignContact = false
        inContact = false
        chosen = Source.None
    }

    private fun choose(s: Source) {
        chosen = s
        onChosen(s)
    }
}
