package app.anotelly.windows

import app.anotelly.core.ink.PointerKind
import app.anotelly.windows.debug.DebugStats
import app.anotelly.windows.ink.InkController
import app.anotelly.windows.input.PenEvent
import app.anotelly.windows.input.PenPhase
import java.util.prefs.Preferences
import kotlin.math.abs
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class PenSettingsTest {
    private val prefs = Preferences.userRoot().node("app/anotelly/windows-spike-test")

    @AfterTest
    fun cleanup() = prefs.removeNode()

    @Test
    fun curveSliderMapsToExponents() {
        assertTrue(abs(PenSettings.exponentFor(0.5f) - 1f) < 1e-5f)
        assertTrue(abs(PenSettings.exponentFor(0f) - 1f / 3f) < 1e-5f)
        assertTrue(abs(PenSettings.exponentFor(1f) - 3f) < 1e-5f)
    }

    @Test
    fun settingsApplyToInkAndPersist() {
        val ink = InkController(DebugStats())
        val s = PenSettings(ink, prefs)
        s.curveSliderPosition = 1f
        s.width = 5f
        assertEquals(3f, ink.curve.exponent, 1e-4f)
        assertEquals(5f, ink.baseWidth)
        val again = PenSettings(InkController(DebugStats()), prefs)
        assertEquals(1f, again.curveSliderPosition)
        assertEquals(5f, again.width)
    }

    @Test
    fun mouseStrokeGetsSimulatedPressureAndPenStrokeKeepsReal() {
        val ink = InkController(DebugStats())
        fun ev(phase: PenPhase, x: Float, kind: PointerKind, p: Float?, t: Long) =
            PenEvent(phase, kind, x, 100f, p, receivedNanos = t * 1_000_000)
        ink.onEvent(ev(PenPhase.Down, 10f, PointerKind.Mouse, null, 0))
        for (i in 1..20) ink.onEvent(ev(PenPhase.Move, 10f + i * 30f, PointerKind.Mouse, null, i * 8L))
        ink.onEvent(ev(PenPhase.Up, 700f, PointerKind.Mouse, null, 200))
        ink.onEvent(ev(PenPhase.Down, 10f, PointerKind.Tablet, 0.8f, 300))
        ink.onEvent(ev(PenPhase.Move, 50f, PointerKind.Tablet, 0.8f, 308))
        ink.onEvent(ev(PenPhase.Up, 60f, PointerKind.Tablet, 0.8f, 316))
        val strokes = ink.strokesForTest()
        assertEquals(2, strokes.size)
        val mouse = strokes[0].points
        // Fast mouse movement: simulated pressure drops below the 0.5 starting value.
        assertTrue((0 until mouse.size).any { mouse.pressure(it) < 0.45f })
        val pen = strokes[1].points
        assertTrue((0 until pen.size).all { abs(pen.pressure(it) - 0.8f) < 0.01f })
    }

    @Test
    fun penDownOnTheToolbarDoesNotDraw() {
        val ink = InkController(DebugStats())
        ink.excludeTopPx = 80f
        ink.onEvent(PenEvent(PenPhase.Down, PointerKind.Tablet, 10f, 40f, 0.5f))
        ink.onEvent(PenEvent(PenPhase.Up, PointerKind.Tablet, 20f, 40f, 0.5f))
        assertEquals(0, ink.strokeCount)
    }

    @Test
    fun penDownReplacesAPromotedMouseStrokeAndMouseCannotEndAPenStroke() {
        val ink = InkController(DebugStats())
        ink.onEvent(PenEvent(PenPhase.Down, PointerKind.Mouse, 300f, 400f, null))
        ink.onEvent(PenEvent(PenPhase.Down, PointerKind.Tablet, 300f, 400f, 0.4f))
        ink.onEvent(PenEvent(PenPhase.Hover, PointerKind.Mouse, 305f, 400f, null))
        ink.onEvent(PenEvent(PenPhase.Up, PointerKind.Mouse, 305f, 400f, null))
        ink.onEvent(PenEvent(PenPhase.Move, PointerKind.Tablet, 320f, 400f, 0.5f))
        ink.onEvent(PenEvent(PenPhase.Up, PointerKind.Tablet, 340f, 400f, 0.5f))
        val strokes = ink.strokesForTest()
        assertEquals(1, strokes.size)
        assertEquals(3, strokes[0].points.size)
    }

    @Test
    fun sideButtonOrEraserEndErasesStrokes() {
        val ink = InkController(DebugStats())
        fun stroke(y: Float) {
            ink.onEvent(PenEvent(PenPhase.Down, PointerKind.Tablet, 100f, y, 0.5f))
            ink.onEvent(PenEvent(PenPhase.Move, PointerKind.Tablet, 300f, y, 0.5f))
            ink.onEvent(PenEvent(PenPhase.Up, PointerKind.Tablet, 500f, y, 0.5f))
        }
        stroke(200f); stroke(400f)
        // Side button held: rub across the first stroke.
        ink.onEvent(PenEvent(PenPhase.Down, PointerKind.Tablet, 300f, 180f, 0.5f, barrel = true))
        ink.onEvent(PenEvent(PenPhase.Move, PointerKind.Tablet, 300f, 220f, 0.5f, barrel = true))
        ink.onEvent(PenEvent(PenPhase.Up, PointerKind.Tablet, 300f, 220f, 0.5f, barrel = true))
        assertEquals(1, ink.strokeCount)
        // Eraser end (or the driver's eraser mode): rub across the second.
        ink.onEvent(PenEvent(PenPhase.Down, PointerKind.StylusEraser, 300f, 380f, 0.5f, eraser = true))
        ink.onEvent(PenEvent(PenPhase.Move, PointerKind.StylusEraser, 300f, 420f, 0.5f, eraser = true))
        ink.onEvent(PenEvent(PenPhase.Up, PointerKind.StylusEraser, 300f, 420f, 0.5f, eraser = true))
        assertEquals(0, ink.strokeCount)
        // Turned off, the side button draws.
        ink.barrelErases = false
        ink.onEvent(PenEvent(PenPhase.Down, PointerKind.Tablet, 100f, 600f, 0.5f, barrel = true))
        ink.onEvent(PenEvent(PenPhase.Up, PointerKind.Tablet, 200f, 600f, 0.5f, barrel = true))
        assertEquals(1, ink.strokeCount)
    }
}
