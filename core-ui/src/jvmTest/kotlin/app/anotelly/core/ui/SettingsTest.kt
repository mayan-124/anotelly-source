package app.anotelly.core.ui

import app.anotelly.core.model.PageSize
import app.anotelly.core.model.Template
import app.anotelly.core.storage.JvmStore
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SettingsTest {
    // The app scope is the test scope itself: advanceUntilIdle() skips backgroundScope work.
    @Test
    fun settingsPersistAcrossRestarts() = runTest {
        val store = JvmStore.open(null) { 1L }
        val io = StandardTestDispatcher(testScheduler)
        val first = AppState(store, io, this, { 1L })
        first.settings.load()
        assertEquals(ThemeMode.System, first.settings.theme)
        first.settings.updateTheme(ThemeMode.Dark)
        first.settings.updateDarkPaper(true)
        first.fingerDraws = true
        first.settings.updateDefaultTemplate(Template.Dotted)
        first.settings.updateDefaultPageSize(PageSize.Letter)
        advanceUntilIdle()
        assertEquals(null, first.message)
        assertEquals("dark", store.getSetting("ui.theme"))

        val second = AppState(store, io, this, { 1L })
        second.settings.load()
        assertEquals(ThemeMode.Dark, second.settings.theme)
        assertTrue(second.settings.darkPaper)
        assertTrue(second.fingerDraws)
        assertEquals(Template.Dotted, second.settings.defaultTemplate)
        assertEquals(PageSize.Letter, second.settings.defaultPageSize)
    }

    @Test
    fun beautifyOptionsAndRestTimePersistAndReachTheEditor() = runTest {
        val store = JvmStore.open(null) { 1L }
        val io = StandardTestDispatcher(testScheduler)
        val first = AppState(store, io, this, { 1L })
        first.settings.load()
        assertEquals(app.anotelly.core.ink.Beautifier.HOLD_MS, first.settings.holdMs)
        first.settings.updateBeautify(true)
        first.settings.updateSnapShapes(false)
        first.settings.updateHoldMs(800)
        advanceUntilIdle()
        val second = AppState(store, io, this, { 1L })
        second.settings.load()
        assertTrue(second.settings.beautify)
        assertEquals(false, second.settings.snapShapes)
        assertEquals(800, second.settings.holdMs)
    }

    @Test
    fun restTimesAreLabelledInSeconds() {
        assertEquals("0.3 s", formatSeconds(300))
        assertEquals("0.45 s", formatSeconds(450))
        assertEquals("1 s", formatSeconds(1000))
    }
}
