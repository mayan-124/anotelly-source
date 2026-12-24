package app.anotelly.windows

import app.anotelly.core.ink.PointerKind
import app.anotelly.windows.app.InputMode
import app.anotelly.windows.input.BackendId
import app.anotelly.windows.input.PenBackend
import app.anotelly.windows.input.PenEvent
import app.anotelly.windows.input.PenHost
import app.anotelly.windows.input.PenInputService
import app.anotelly.windows.input.PenPhase
import app.anotelly.windows.input.WindowMessageHook
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Mode selection in [PenInputService], with fake backends instead of the Win32 hooks. */
class InputModeTest {
    private class FakeBackend(override val id: BackendId, private val available: Boolean = true) : PenBackend {
        var sink: ((PenEvent) -> Unit)? = null
        var running = false
        override fun start(host: PenHost, sink: (PenEvent) -> Unit): String {
            if (!available) error("not installed")
            this.sink = sink
            running = true
            return "fake ${id.label}"
        }
        override fun stop() { running = false; sink = null }
        fun send(e: PenEvent) = sink?.invoke(e)
    }

    private object Host : PenHost {
        override val canvasHwnd = 0x1234L
        override val subclass = object : WindowMessageHook {
            override fun add(handler: (Int, Long, Long) -> Long?) {}
            override fun remove(handler: (Int, Long, Long) -> Long?) {}
        }
        override fun contains(x: Float, y: Float) = x in 0f..1000f && y in 0f..800f
    }

    private class Rig(wintabAvailable: Boolean = true) {
        val created = ArrayList<FakeBackend>()
        val posted = ArrayList<() -> Unit>()
        val received = ArrayList<PenEvent>()
        val service = PenInputService(
            createBackend = { id -> FakeBackend(id, id != BackendId.Wintab || wintabAvailable).also { created += it } },
            post = { posted += it },
        ).also { it.target = { e -> received += e } }
        fun running(id: BackendId) = created.lastOrNull { it.id == id }?.takeIf { it.running }
        fun flush() { while (posted.isNotEmpty()) posted.removeAt(0)() }
    }

    private fun pen(phase: PenPhase, p: Float? = 0.6f, x: Float = 100f) =
        PenEvent(phase, PointerKind.Tablet, x, 100f, p, receivedNanos = System.nanoTime())

    @Test
    fun automaticStartsBothAndClosesWintabWhenWindowsInkSeesThePen() {
        val r = Rig()
        r.service.attach(Host, InputMode.Auto)
        assertEquals("Auto: waiting for the pen", r.service.snapshot().path)
        val ink = r.running(BackendId.WindowsInk)!!
        assertTrue(r.running(BackendId.Wintab) != null)
        ink.send(pen(PenPhase.Hover, null))
        ink.send(pen(PenPhase.Down, 0.3f))
        r.flush()
        assertEquals(null, r.running(BackendId.Wintab), "Wintab context closed")
        assertEquals(listOf(PenPhase.Hover, PenPhase.Down), r.received.map { it.phase })
        val s = r.service.snapshot()
        assertEquals("Auto: Windows Ink", s.path)
        assertTrue(s.inRange)
        assertEquals(0.3f, s.pressure)
    }

    @Test
    fun automaticFallsBackToWintabWhenOnlyWintabSeesThePen() {
        val r = Rig()
        r.service.attach(Host, InputMode.Auto)
        val wintab = r.running(BackendId.Wintab)!!
        wintab.send(pen(PenPhase.Hover, null))
        assertTrue(r.service.penRecentlyActive(), "the pen's mouse events are ignored while Automatic decides")
        assertTrue(r.received.isEmpty())
        wintab.send(pen(PenPhase.Down, 0.4f))
        r.flush()
        assertEquals("Auto: Wintab", r.service.snapshot().path)
        assertEquals(listOf(PenPhase.Hover, PenPhase.Down), r.received.map { it.phase })
        assertTrue(r.running(BackendId.WindowsInk) != null, "Windows Ink keeps listening and would take over")
    }

    @Test
    fun forcedModesStartOnlyTheirBackend() {
        val r = Rig()
        r.service.attach(Host, InputMode.WindowsInk)
        assertTrue(r.running(BackendId.WindowsInk) != null)
        assertNull(r.running(BackendId.Wintab))
        assertEquals("Windows Ink", r.service.snapshot().path)

        r.service.setMode(InputMode.Wintab)
        assertNull(r.running(BackendId.WindowsInk), "switching mode stops the old backend")
        val wintab = r.running(BackendId.Wintab)!!
        wintab.send(pen(PenPhase.Down, 0.7f))
        assertEquals(1, r.received.size, "forced Wintab delivers at once, no deciding")
        assertEquals("Wintab", r.service.snapshot().path)

        r.service.setMode(InputMode.MouseOnly)
        assertNull(r.running(BackendId.WindowsInk))
        assertNull(r.running(BackendId.Wintab))
        assertFalse(r.service.penRecentlyActive(), "in mouse-only mode the mouse always draws")
        assertEquals("Mouse only", r.service.snapshot().path)
    }

    @Test
    fun missingWintabLeavesAutomaticOnWindowsInk() {
        val r = Rig(wintabAvailable = false)
        r.service.attach(Host, InputMode.Auto)
        assertTrue(r.running(BackendId.WindowsInk) != null)
        assertTrue("Wintab not available" in r.service.status, r.service.status)
        r.service.setMode(InputMode.Wintab)
        assertEquals("Wintab (not available)", r.service.snapshot().path)
    }

    @Test
    fun penActivitySuppressesMouseForTheGracePeriodOnly() {
        val r = Rig()
        r.service.attach(Host, InputMode.WindowsInk)
        assertFalse(r.service.penRecentlyActive())
        val ink = r.running(BackendId.WindowsInk)!!
        ink.send(pen(PenPhase.Hover, null))
        assertTrue(r.service.penRecentlyActive())
        ink.send(pen(PenPhase.Leave, null))
        assertTrue(r.service.penRecentlyActive(graceMs = 10_000))
        assertFalse(r.service.penRecentlyActive(graceMs = 0))
    }

    @Test
    fun penPromotedMouseMessagesAreRecognisedByTheirSignature() {
        assertTrue(PenInputService.isPenPromoted(0xFF515700L))
        assertTrue(PenInputService.isPenPromoted((-1L shl 32) or 0xFF515701L), "sign-extended LPARAM")
        assertFalse(PenInputService.isPenPromoted(0xFF515780L), "touch, not pen")
        assertFalse(PenInputService.isPenPromoted(0L), "a real mouse")
    }

    @Test
    fun aLateHandledMouseEventIsMatchedByItsOwnTimeNotByNow() {
        var now = 10_000L
        val a = app.anotelly.windows.input.PenActivity(clock = { now })
        a.record(pen(PenPhase.Hover, null))
        now = 10_400
        a.record(pen(PenPhase.Down))
        now = 10_800
        a.record(pen(PenPhase.Leave, null))
        // Handled 2 s later, but it happened while the pen was drawing:
        assertTrue(a.covers(10_500, 300))
        assertTrue(a.covers(11_050, 300), "within the grace after the pen left")
        assertFalse(a.covers(11_500, 300), "a real mouse used after the pen")
        assertFalse(a.covers(9_000, 300), "a real mouse used before the pen")
        now = 20_000
        a.record(pen(PenPhase.Hover, null))
        assertTrue(a.covers(25_000, 300), "while the pen stays in range")
    }

    @Test
    fun beforeAttachingNothingIsListening() {
        val r = Rig()
        r.service.setMode(InputMode.Auto)
        assertTrue(r.created.isEmpty())
        assertEquals("not attached", r.service.snapshot().path)
        assertFalse(r.service.snapshot().attached)
    }
}
