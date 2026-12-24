package app.anotelly.windows

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import app.anotelly.core.model.Template
import app.anotelly.core.storage.JvmStore
import app.anotelly.core.ui.AppState
import app.anotelly.core.ui.EditorState
import app.anotelly.core.ui.Screen
import app.anotelly.windows.app.handleKey
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The Windows keys of the new shell: Ctrl+K, Alt+Left (Back), F11, F2 (docs/features/desk-shell.md). */
@OptIn(androidx.compose.ui.InternalComposeUiApi::class)
class ShellKeysTest {
    private fun press(key: Key, ctrl: Boolean = false, alt: Boolean = false) =
        KeyEvent(key = key, type = KeyEventType.KeyDown, isCtrlPressed = ctrl, isAltPressed = alt)

    private suspend fun kotlinx.coroutines.test.TestScope.open(): AppState {
        val store = JvmStore.open(null) { 1L }
        val app = AppState(store, StandardTestDispatcher(testScheduler), this, { 1L }, pointerName = "Mouse", pointerDrawsDefault = true)
        app.settings.load()
        advanceUntilIdle()
        app.openNotebook(store.createNotebook("T", pageCount = 1, template = Template.Blank))
        advanceUntilIdle()
        assertTrue(app.screen is Screen.Notebook)
        return app
    }

    @Test
    fun ctrlKTogglesSearchInDesk() = runTest {
        val app = open()
        assertTrue(handleKey(app, press(Key.K, ctrl = true)))
        assertTrue(app.shell.searchOpen)
        assertTrue(handleKey(app, press(Key.K, ctrl = true)))
        assertFalse(app.shell.searchOpen)
        kotlin.coroutines.coroutineContext.cancelChildren()
    }

    @Test
    fun altLeftIsBackOneLayerAtATime() = runTest {
        val app = open()
        val editor = app.editor!!
        // A layer registered like the shell's menus do: Alt+Left closes it first, then Focus mode, then the notebook.
        var closed = false
        lateinit var entry: EditorState.OverlayEntry
        entry = EditorState.OverlayEntry(counted = false) { { closed = true; editor.popOverlay(entry) } }
        editor.pushOverlay(entry)
        app.focus.quiet = true
        assertTrue(handleKey(app, press(Key.DirectionLeft, alt = true)))
        assertTrue(closed); assertTrue(app.focus.quiet); assertTrue(app.screen is Screen.Notebook)
        assertTrue(handleKey(app, press(Key.DirectionLeft, alt = true)))
        assertFalse(app.focus.quiet); assertTrue(app.screen is Screen.Notebook)
        assertTrue(handleKey(app, press(Key.DirectionLeft, alt = true)))
        assertEquals(Screen.Library, app.screen)
        kotlin.coroutines.coroutineContext.cancelChildren()
    }

    @Test
    fun f11TogglesFocusModeAndEscBringsTheBarsBack() = runTest {
        val app = open()
        assertTrue(handleKey(app, press(Key.F11)))
        assertTrue(app.focus.quiet)
        assertTrue(handleKey(app, press(Key.Escape)))
        assertFalse(app.focus.quiet)
        assertTrue(app.screen is Screen.Notebook)
        assertTrue(handleKey(app, press(Key.F2)))
        assertTrue(app.shell.renameOpen)
        kotlin.coroutines.coroutineContext.cancelChildren()
    }
}
