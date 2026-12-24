package app.anotelly.core.ui.design

import app.anotelly.core.storage.JvmStore
import app.anotelly.core.ui.AppState
import app.anotelly.core.ui.Screen
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The debug design-theme setting and the gallery's place in navigation. */
class DesignThemeSettingTest {
    @Test
    fun designThemeDefaultsToNeutralAndIsSaved() = runTest {
        val store = JvmStore.open(null) { 1L }
        val io = StandardTestDispatcher(testScheduler)
        val first = AppState(store, io, this, { 1L })
        first.settings.load()
        assertEquals(DesignTheme.Neutral, first.settings.designTheme)
        store.putSetting("ui.designTheme", "warm-paper")
        first.settings.load()
        assertEquals(DesignTheme.Neutral, first.settings.designTheme) // a removed theme id falls back
        first.settings.updateDesignTheme(DesignTheme.Neutral)
        advanceUntilIdle()
        assertEquals("neutral", store.getSetting("ui.designTheme"))
        val second = AppState(store, io, this, { 1L })
        second.settings.load()
        assertEquals(DesignTheme.Neutral, second.settings.designTheme)
    }

    @Test
    fun backFromTheGalleryReturnsToSettings() = runTest {
        val store = JvmStore.open(null) { 1L }
        val app = AppState(store, StandardTestDispatcher(testScheduler), this, { 1L })
        app.settings.load()
        app.openSettings()
        app.openGallery()
        assertEquals(Screen.Gallery, app.screen)
        assertTrue(app.back())
        assertEquals(Screen.Settings, app.screen)
    }
}
