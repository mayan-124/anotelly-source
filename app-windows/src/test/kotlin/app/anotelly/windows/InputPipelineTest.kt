package app.anotelly.windows

import app.anotelly.core.ink.PointerKind
import app.anotelly.core.ink.PressureCurve
import app.anotelly.core.model.Rect
import app.anotelly.core.model.Template
import app.anotelly.core.storage.JvmStore
import app.anotelly.core.storage.NotebookSession
import app.anotelly.core.ui.EditorState
import app.anotelly.core.ui.Tool
import app.anotelly.windows.app.WindowsSettings
import app.anotelly.windows.canvas.CanvasInk
import app.anotelly.windows.canvas.InkPrefs
import app.anotelly.windows.input.AutoSelector
import app.anotelly.windows.input.PenEvent
import app.anotelly.windows.input.PenPhase
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class AutoSelectorTest {
    private fun ev(phase: PenPhase, x: Float = 10f, t: Long = 1L) = PenEvent(phase, PointerKind.Tablet, x, 10f, 0.5f, receivedNanos = t)

    @Test
    fun windowsInkWinsAtOnceAndWintabIsDropped() {
        val s = AutoSelector()
        val out = ArrayList<PenEvent>()
        s.fromWintab(ev(PenPhase.Hover), overWindow = true, out::add)
        s.fromWindowsInk(ev(PenPhase.Hover), out::add)
        repeat(20) { s.fromWintab(ev(PenPhase.Move), overWindow = true, out::add) }
        assertEquals(AutoSelector.Source.WindowsInk, s.chosen)
        assertEquals(1, out.size)
    }

    @Test
    fun wintabIsChosenAfterEnoughHoverPacketsAndHeldPacketsAreReplayed() {
        val s = AutoSelector(confirmPackets = 8)
        val out = ArrayList<PenEvent>()
        var chosen: AutoSelector.Source? = null
        s.onChosen = { chosen = it }
        repeat(7) { s.fromWintab(ev(PenPhase.Hover, 1f + it), true, out::add) }
        assertEquals(0, out.size, "held while deciding")
        assertEquals(null, chosen)
        s.fromWintab(ev(PenPhase.Hover, 8f), true, out::add)
        assertEquals(AutoSelector.Source.Wintab, chosen)
        assertEquals((1..8).map { it.toFloat() }, out.map { it.x }, "nothing lost, in order")
        s.fromWintab(ev(PenPhase.Down), true, out::add)
        assertEquals(9, out.size)
    }

    @Test
    fun aWintabContactWithNoWindowsInkEventPicksWintabAtOnce() {
        // The pen touches the page and Windows Ink reported nothing: Windows Ink is not getting the pen.
        val s = AutoSelector(confirmPackets = 8)
        val out = ArrayList<PenEvent>()
        s.fromWintab(ev(PenPhase.Hover, 1f), true, out::add)
        s.fromWintab(ev(PenPhase.Down, 2f), true, out::add)
        assertEquals(AutoSelector.Source.Wintab, s.chosen)
        assertEquals(listOf(PenPhase.Hover, PenPhase.Down), out.map { it.phase })
    }

    @Test
    fun outOfRangeAndProximityMessagesDoNotResetTheDecision() {
        val s = AutoSelector(confirmPackets = 4)
        val out = ArrayList<PenEvent>()
        repeat(3) { s.fromWintab(ev(PenPhase.Hover), true, out::add) }
        s.fromWintab(ev(PenPhase.Leave), true, out::add) // WT_PROXIMITY from a driver that sends them oddly
        s.fromWintab(ev(PenPhase.Hover), true, out::add)
        assertEquals(AutoSelector.Source.Wintab, s.chosen)
    }

    @Test
    fun wintabPacketsOutsideTheWindowAreNotEvidence() {
        val s = AutoSelector(confirmPackets = 4)
        val out = ArrayList<PenEvent>()
        repeat(3) { s.fromWintab(ev(PenPhase.Hover), true, out::add) }
        s.fromWintab(ev(PenPhase.Down, t = 99), false, out::add) // pen over another app, even touching
        assertEquals(AutoSelector.Source.None, s.chosen)
        assertEquals(1L, s.lastEvidenceNanos, "packets over other apps do not count as pen activity here")
        repeat(3) { s.fromWintab(ev(PenPhase.Hover), true, out::add) }
        assertEquals(AutoSelector.Source.None, s.chosen)
        s.fromWintab(ev(PenPhase.Hover), true, out::add)
        assertEquals(AutoSelector.Source.Wintab, s.chosen)
        assertEquals(4, out.size, "only the packets since the pen came back over the window")
    }

    @Test
    fun aContactThatStartedOverAnotherWindowIsNotEvidence() {
        // Real XP-Pen log: the pen touched down over another app and was dragged over this
        // window. Windows Ink sends that contact to the other window, so it is silent here.
        val s = AutoSelector(confirmPackets = 4)
        val out = ArrayList<PenEvent>()
        s.fromWintab(ev(PenPhase.Down, 2164f), overWindow = false, out::add)
        repeat(10) { s.fromWintab(ev(PenPhase.Move, 500f), overWindow = true, out::add) }
        s.fromWintab(ev(PenPhase.Up, 500f), overWindow = true, out::add)
        assertEquals(AutoSelector.Source.None, s.chosen)
        assertTrue(out.isEmpty())
        // A new contact that starts over this window with no Windows Ink event is evidence again.
        s.fromWintab(ev(PenPhase.Hover, 500f), overWindow = true, out::add)
        s.fromWintab(ev(PenPhase.Down, 500f), overWindow = true, out::add)
        assertEquals(AutoSelector.Source.Wintab, s.chosen)
    }

    @Test
    fun heldPacketsCountAsPenActivity() {
        val s = AutoSelector(confirmPackets = 8)
        s.fromWintab(ev(PenPhase.Hover, t = 12345), true) {}
        assertEquals(AutoSelector.Source.None, s.chosen)
        assertEquals(12345L, s.lastEvidenceNanos)
    }

    @Test
    fun windowsInkTakesOverFromWintabAndEndsItsStroke() {
        val s = AutoSelector(confirmPackets = 1)
        val out = ArrayList<PenEvent>()
        s.fromWintab(ev(PenPhase.Down), true, out::add)
        assertEquals(AutoSelector.Source.Wintab, s.chosen)
        s.fromWindowsInk(ev(PenPhase.Hover, 50f), out::add)
        assertEquals(AutoSelector.Source.WindowsInk, s.chosen)
        assertEquals(listOf(PenPhase.Down, PenPhase.Leave, PenPhase.Hover), out.map { it.phase })
    }
}

class CanvasInkTest {
    private var now = 1_700_000_000_000L
    private val clock = { now++ }
    private val posted = ArrayList<() -> Unit>()
    private var otherWindowOnTop = false

    private fun TestScope.setup(prefs: InkPrefs = InkPrefs()): Pair<EditorState, CanvasInk> {
        val store = JvmStore.open(null, clock)
        val id = store.createNotebook("T", pageCount = 2, template = Template.Blank)
        val session = NotebookSession(store, store.load(id), backgroundScope, StandardTestDispatcher(testScheduler), clock)
        val editor = EditorState(session, backgroundScope)
        editor.viewport.setViewSize(800f, 1000f)
        val ink = CanvasInk(editor, prefs, density = 1f, post = { posted += it }, ownsPoint = { _, _ -> !otherWindowOnTop })
        // The canvas sits 100 px below the window's top edge (toolbars above it).
        ink.left = 0f; ink.top = 100f; ink.width = 800f; ink.height = 1000f
        return editor to ink
    }

    private fun runPosted() { while (posted.isNotEmpty()) posted.removeAt(0)() }

    private fun pen(phase: PenPhase, x: Float, y: Float, p: Float? = 0.5f, barrel: Boolean = false, kind: PointerKind = PointerKind.Tablet, t: Long = 0) =
        PenEvent(phase, kind, x, y, p, barrel = barrel, receivedNanos = 1_000_000_000L + t * 4_000_000L)

    private fun EditorState.strokeCount() = pages.sumOf { strokes(it.id).size }

    private fun CanvasInk.line(y: Float, x0: Float = 200f, x1: Float = 500f, barrel: Boolean = false, kind: PointerKind = PointerKind.Tablet) {
        val p = if (kind == PointerKind.Mouse) null else 0.5f
        onEvent(pen(PenPhase.Hover, x0, y, null, kind = kind))
        onEvent(pen(PenPhase.Down, x0, y, p, barrel, kind, 1))
        for (i in 1..20) onEvent(pen(PenPhase.Move, x0 + (x1 - x0) * i / 20, y, p, barrel, kind, 1L + i))
        onEvent(pen(PenPhase.Up, x1, y, p, barrel, kind, 22))
    }

    @Test
    fun penStrokeReachesTheEditorInPageUnits() = runTest {
        val (e, ink) = setup()
        ink.line(300f)
        assertEquals(0, e.strokeCount(), "handed over on the UI thread")
        runPosted()
        assertEquals(1, e.strokeCount())
        val s = e.strokes(e.pages[0].id).single()
        val vp = e.viewport
        // Window y 300 is canvas y 200; page units = (screen - page origin) / scale.
        val expectedY = (200f - vp.pageOriginY(0)) / vp.scale
        assertTrue(abs(s.points.y(0) - expectedY) < 0.01f, "y ${s.points.y(0)} vs $expectedY")
        assertTrue(abs(s.points.pressure(5) - 0.5f) < 0.01f, "raw pressure is stored")
        e.undo()
        assertEquals(0, e.strokeCount())
    }

    @Test
    fun tabletStartsInThePaperGapButNotInsideEitherFloatingControl() = runTest {
        val (e, ink) = setup()
        e.tools.tool = Tool.Pen
        e.setBlocked("popover", Rect(100f, 100f, 300f, 170f))
        e.setBlocked("bookmarkTabs", Rect(660f, 340f, 719f, 550f))

        // Owner rectangles are in canvas pixels; the native-style events include the 100 px top bar.
        // A contact that starts inside either actual control must stay rejected after it moves away.
        ink.line(230f, x0 = 150f, x1 = 400f)
        ink.line(500f, x0 = 680f, x1 = 520f)
        runPosted()
        assertEquals(0, e.strokeCount(), "neither visible control should start or leak a tablet stroke")

        // Canvas (450, 250) is usable paper, outside both controls yet inside their enclosing box.
        ink.line(350f, x0 = 450f, x1 = 520f)
        runPosted()
        assertEquals(1, e.strokeCount(), "the empty gap between floating controls must accept a tablet stroke")
    }

    @Test
    fun sideButtonErasesWhenOnAndDrawsWhenOff() = runTest {
        val (e, ink) = setup()
        ink.line(300f)
        runPosted()
        ink.line(300f, barrel = true)
        runPosted()
        assertEquals(0, e.strokeCount(), "barrel stroke erased")
        e.undo()
        assertEquals(1, e.strokeCount(), "one erase gesture is one undo step")
        ink.prefs = InkPrefs(sideButtonErases = false)
        ink.line(400f, barrel = true)
        runPosted()
        assertEquals(2, e.strokeCount())
    }

    @Test
    fun sideButtonCanDrawWithThePreviousPen() = runTest {
        val (e, ink) = setup()
        e.tools.stampBrushes = true
        e.tools.selectPen(app.anotelly.core.model.BrushIds.STAMP_PENCIL)
        e.tools.selectPen(app.anotelly.core.model.BrushIds.INK_FOUNTAIN)
        ink.prefs = InkPrefs(sideButtonErases = false, sideButtonPreviousPen = true)
        ink.line(300f, barrel = true)
        runPosted()
        ink.line(400f)
        runPosted()
        val strokes = e.strokes(e.pages[0].id)
        assertEquals(listOf(app.anotelly.core.model.BrushIds.STAMP_PENCIL, app.anotelly.core.model.BrushIds.INK_FOUNTAIN), strokes.map { it.brush.brushId })
        // The stamp stroke drawn through the button has its preset and a seed from its id.
        val st = strokes[0].brush.stamp!!
        assertEquals(app.anotelly.core.ink.stamp.StampSeed.fromId(strokes[0].id), st.seed)
        // With the option off, the button draws with the current pen.
        ink.prefs = InkPrefs(sideButtonErases = false)
        ink.line(500f, barrel = true)
        runPosted()
        assertEquals(app.anotelly.core.model.BrushIds.INK_FOUNTAIN, e.strokes(e.pages[0].id).last().brush.brushId)
    }

    @Test
    fun eraserToolErases() = runTest {
        val (e, ink) = setup()
        ink.line(300f)
        runPosted()
        e.tools.tool = Tool.Eraser
        ink.line(300f, kind = PointerKind.Mouse)
        runPosted()
        assertEquals(0, e.strokeCount())
    }

    @Test
    fun penDownOutsideTheCanvasUnderADialogOrUnderAnotherWindowIsIgnored() = runTest {
        val (e, ink) = setup()
        ink.line(50f) // above the canvas (toolbar)
        e.overlaysOpen = 1 // a dialog or menu is open over the page
        ink.line(500f)
        e.overlaysOpen = 0
        otherWindowOnTop = true // Wintab reports the pen over another app's window
        ink.line(600f)
        runPosted()
        assertEquals(0, e.strokeCount())
        otherWindowOnTop = false
        ink.line(700f)
        runPosted()
        assertEquals(1, e.strokeCount(), "no stale state after rejected strokes")
        ink.line(300f, kind = PointerKind.Mouse).also { e.overlaysOpen = 0 }
    }

    @Test
    fun aPenDownReplacesAMouseStrokeAndMouseIsIgnoredDuringAPenStroke() = runTest {
        val (e, ink) = setup()
        // The pen's promoted mouse press starts a mouse stroke a moment before the pen hook reports.
        ink.onEvent(pen(PenPhase.Down, 200f, 300f, null, kind = PointerKind.Mouse))
        ink.onEvent(pen(PenPhase.Down, 200f, 300f, 0.4f, t = 1))
        ink.onEvent(pen(PenPhase.Move, 260f, 300f, null, kind = PointerKind.Mouse, t = 2))
        for (i in 2..10) ink.onEvent(pen(PenPhase.Move, 200f + i * 20, 300f, 0.6f, t = i.toLong()))
        ink.onEvent(pen(PenPhase.Up, 400f, 300f, 0.6f, t = 11))
        runPosted()
        val s = e.strokes(e.pages[0].id).single()
        for (i in 0 until s.points.size) assertTrue(s.points.pressure(i) > 0.3f, "only pen samples")
    }

    @Test
    fun mouseGetsSimulatedPressure() = runTest {
        val (e, ink) = setup()
        ink.line(300f, kind = PointerKind.Mouse)
        runPosted()
        val p = e.strokes(e.pages[0].id).single().points
        assertTrue((0 until p.size).all { p.pressure(it) in 0.2f..1f })
    }

    @Test
    fun strokeOnTheSecondPageIsStoredThere() = runTest {
        val (e, ink) = setup()
        val vp = e.viewport
        vp.pan(0f, -(vp.pageOriginY(1) - 200f)) // scroll page 2 into view
        ink.line(vp.pageOriginY(1) + 50f + 100f) // window px: the canvas top is at 100
        runPosted()
        assertEquals(0, e.strokes(e.pages[0].id).size)
        assertEquals(1, e.strokes(e.pages[1].id).size)
    }

    @Test
    fun pressureCurveSliderMapsToExponents() {
        assertTrue(abs(WindowsSettings.exponentFor(0.5f) - 1f) < 1e-5f)
        assertTrue(abs(WindowsSettings.exponentFor(0f) - 1f / 3f) < 1e-5f)
        assertTrue(abs(WindowsSettings.exponentFor(1f) - 3f) < 1e-5f)
        assertTrue(PressureCurve(WindowsSettings.exponentFor(0.2f)).apply(0.5f) > 0.5f, "soft curve widens light strokes")
    }
}
