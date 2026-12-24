package app.anotelly.windows

import app.anotelly.core.storage.JvmStore
import app.anotelly.core.ui.AppState
import app.anotelly.windows.app.InputMode
import app.anotelly.windows.app.WindowsSettings
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class WindowsSettingsTest {
    @Test
    fun defaultsThenPersistAcrossRestarts() = runTest {
        val store = JvmStore.open(null) { 1L }
        val io = StandardTestDispatcher(testScheduler)
        fun appState() = AppState(store, io, this, { 1L }, pointerName = "Mouse", pointerDrawsDefault = true)

        val app = appState().also { it.settings.load() }
        val win = WindowsSettings(app).also { it.load() }
        assertEquals(InputMode.Auto, win.inputMode)
        assertTrue(app.fingerDraws, "the mouse draws by default on Windows")
        assertTrue(win.sideButtonErases)
        assertFalse(win.penStatusPill, "the pen status pill is off by default (new layout)")
        assertEquals(1f, win.curve.exponent)
        assertEquals(1f, win.strength, "pressure strength defaults to the brushes' own range")

        win.updateInputMode(InputMode.Wintab)
        win.updateCurvePosition(1f)
        win.updateSideButtonErases(false)
        win.updateSmoothing(0.7f)
        win.updateDebugOverlay(true)
        win.updatePenStatusPill(true)
        win.updateStrength(0.5f)
        app.fingerDraws = false
        advanceUntilIdle()

        val again = appState().also { it.settings.load() }
        val win2 = WindowsSettings(again).also { it.load() }
        assertEquals(InputMode.Wintab, win2.inputMode)
        assertTrue(abs(win2.curve.exponent - 3f) < 1e-4f)
        assertFalse(win2.sideButtonErases)
        assertEquals(0.7f, win2.smoothing)
        assertTrue(win2.debugOverlay)
        assertTrue(win2.penStatusPill)
        assertEquals(0.5f, win2.strength)
        assertFalse(again.fingerDraws)
    }

    @Test
    fun androidDefaultIsUnchanged() = runTest {
        val app = AppState(JvmStore.open(null) { 1L }, StandardTestDispatcher(testScheduler), this, { 1L })
        app.settings.load()
        assertFalse(app.fingerDraws, "fingers pan by default on Android")
        assertEquals("Finger", app.pointerName)
    }
}
