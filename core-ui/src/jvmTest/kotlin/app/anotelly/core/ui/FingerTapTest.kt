package app.anotelly.core.ui

import kotlinx.coroutines.test.advanceUntilIdle
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The two- and three-finger tap recogniser: what counts as a tap and what must never undo. */
class FingerTapTest {
    private val taps = ArrayList<Int>()
    private var starts = 0
    private val d = FingerTapDetector({ starts++ }, { taps += it })

    private fun f(id: Int, x: Float = id * 100f, y: Float = 50f) = TapPointer(id, x, y, finger = true)
    private fun pen(id: Int) = TapPointer(id, 10f, 10f, finger = false)

    @Test
    fun twoFingersTappingTogetherIsATap() {
        d.update(1000, listOf(f(1)), false)
        d.update(1020, listOf(f(1), f(2)), false)
        d.update(1100, listOf(f(1)), false) // one lifts
        d.update(1110, emptyList(), false)
        assertEquals(listOf(2), taps)
        assertEquals(1, starts)
    }

    @Test
    fun threeFingersTappingTogetherIsATap() {
        d.update(0, listOf(f(1)), false)
        d.update(30, listOf(f(1), f(2)), false)
        d.update(60, listOf(f(1), f(2), f(3)), false)
        d.update(150, listOf(f(1), f(2)), false)
        d.update(160, listOf(f(1)), false)
        d.update(170, emptyList(), false)
        assertEquals(listOf(3), taps)
    }

    @Test
    fun oneFingerAFourthFingerAndASlowTouchAreNotTaps() {
        d.update(0, listOf(f(1)), false); d.update(80, emptyList(), false)
        assertTrue(taps.isEmpty(), "one finger")

        d.update(1000, listOf(f(1), f(2), f(3), f(4)), false); d.update(1050, emptyList(), false)
        assertTrue(taps.isEmpty(), "four fingers: a hand resting")

        d.update(2000, listOf(f(1), f(2)), false); d.update(2400, emptyList(), false)
        assertTrue(taps.isEmpty(), "held for 400 ms: not a tap with the normal speed")
        d.maxDurationMs = TapSpeed.Relaxed.maxMs
        d.update(3000, listOf(f(1), f(2)), false); d.update(3400, emptyList(), false)
        assertEquals(listOf(2), taps, "the relaxed speed accepts it")
    }

    @Test
    fun movingFingersArePansAndPinchesNotTaps() {
        d.update(0, listOf(f(1), f(2)), false)
        d.update(50, listOf(f(1, y = 90f), f(2, y = 90f)), false)
        d.update(100, emptyList(), false)
        assertTrue(taps.isEmpty())
        // A small wobble inside the slop is still a tap.
        d.update(1000, listOf(f(1), f(2)), false)
        d.update(1050, listOf(f(1, y = 55f), f(2, x = 203f)), false)
        d.update(1100, emptyList(), false)
        assertEquals(listOf(2), taps)
    }

    @Test
    fun aFingerLandingLateIsNotPartOfTheTap() {
        d.update(0, listOf(f(1)), false)
        d.update(260, listOf(f(1), f(2)), false)
        d.update(280, emptyList(), false)
        assertTrue(taps.isEmpty())
    }

    @Test
    fun aFingerThatLiftsAndComesBackIsNotATap() {
        d.update(0, listOf(f(1), f(2)), false)
        d.update(50, listOf(f(1)), false)
        d.update(80, listOf(f(1), f(3)), false)
        d.update(120, emptyList(), false)
        assertTrue(taps.isEmpty())
    }

    @Test
    fun fingersLiftingFarApartAreNotATap() {
        d.update(0, listOf(f(1), f(2)), false)
        d.update(40, listOf(f(1)), false)
        d.update(280, emptyList(), false)
        assertTrue(taps.isEmpty())
    }

    @Test
    fun aStylusNearOrDownCancelsTheTapSoPalmsNeverUndo() {
        // The stylus is hovering (or was just seen): fingers resting on the screen are not a tap.
        d.update(0, listOf(f(1), f(2)), stylusNear = true); d.update(60, emptyList(), stylusNear = true)
        assertTrue(taps.isEmpty())
        // The stylus touches down in the middle of the tap.
        d.update(1000, listOf(f(1), f(2)), false)
        d.update(1020, listOf(f(1), f(2), pen(9)), false)
        d.update(1050, emptyList(), false)
        assertTrue(taps.isEmpty())
        // A mouse or eraser end counts as not a finger too.
        d.update(2000, listOf(f(1), pen(5)), false); d.update(2050, emptyList(), false)
        assertTrue(taps.isEmpty())
    }

    @Test
    fun aCancelledTouchIsNotATap() {
        d.update(0, listOf(f(1), f(2)), false)
        d.cancel()
        d.update(50, emptyList(), false)
        assertTrue(taps.isEmpty())
        // The detector is ready for the next touch.
        d.update(500, listOf(f(1), f(2)), false); d.update(560, emptyList(), false)
        assertEquals(listOf(2), taps)
    }

    @Test
    fun settingsDefaultToOnAndAreSavedAndShownToTheEditor() = kotlinx.coroutines.test.runTest {
        val store = app.anotelly.core.storage.JvmStore.open(null) { 1L }
        val io = kotlinx.coroutines.test.StandardTestDispatcher(testScheduler)
        val first = AppState(store, io, this, { 1L }, fingerTapGestures = true)
        first.settings.load()
        assertEquals(FingerTapSettings(), first.settings.fingerTaps)
        assertTrue(first.settings.fingerTaps.twoFingerUndo && first.settings.fingerTaps.threeFingerRedo)
        assertEquals(UndoHistory.DEFAULT_LIMIT, first.settings.historyDepth)
        assertTrue(first.settings.keepHistory)
        first.settings.updateFingerTaps(FingerTapSettings(twoFingerUndo = false, threeFingerRedo = true, speed = TapSpeed.Relaxed))
        first.settings.updateHistoryDepth(500)
        first.settings.updateKeepHistory(false)
        advanceUntilIdle()
        assertEquals(null, first.message)

        val second = AppState(store, io, this, { 1L }, fingerTapGestures = true)
        second.settings.load()
        assertEquals(FingerTapSettings(false, true, TapSpeed.Relaxed), second.settings.fingerTaps)
        assertEquals(500, second.settings.historyDepth)
        assertEquals(false, second.settings.keepHistory)
    }

    @Test
    fun theTextsSayHowManyStepsAreKeptAndWhatTheLimitIs() {
        assertEquals("0 steps kept (the most is 200)", historySummary(0, 0, 200))
        assertEquals("1 step kept (the most is 50), 3 can be redone", historySummary(1, 3, 50))
        assertEquals("", agoText(10_000, 0))
        assertEquals("just now", agoText(70_000, 40_000))
        assertEquals("5 min ago", agoText(1_000_000, 700_000))
        assertEquals("2 h ago", agoText(8_000_000, 600_000))
        assertEquals("3 d ago", agoText(3 * 86_400_000L + 5, 0L + 1))
    }
}
