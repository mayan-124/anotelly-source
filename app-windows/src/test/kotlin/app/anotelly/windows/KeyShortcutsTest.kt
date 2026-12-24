package app.anotelly.windows

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import app.anotelly.core.model.Template
import app.anotelly.core.storage.JvmStore
import app.anotelly.core.ui.AppState
import app.anotelly.core.ui.EditorState
import app.anotelly.core.ui.Selection
import app.anotelly.core.ui.Screen
import app.anotelly.core.ui.Tool
import app.anotelly.windows.app.handleKey
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@OptIn(androidx.compose.ui.InternalComposeUiApi::class)
class KeyShortcutsTest {
    private fun press(key: Key, ctrl: Boolean = false, shift: Boolean = false): KeyEvent =
        KeyEvent(key = key, type = KeyEventType.KeyDown, isCtrlPressed = ctrl, isShiftPressed = shift)

    @Test
    fun ctrlHTogglesHistoryButCtrlShiftHDoesNot() = runTest {
        val store = JvmStore.open(null) { 1L }
        val app = AppState(store, StandardTestDispatcher(testScheduler), this, { 1L }, pointerName = "Mouse", pointerDrawsDefault = true)
        val id = store.createNotebook("T", pageCount = 1, template = Template.Blank)
        app.openNotebook(id)
        advanceUntilIdle()
        assertTrue(app.screen is Screen.Notebook, "screen=${app.screen} message=${app.message} busy=${app.busy}")
        val editor = app.editor!!
        assertFalse(editor.historyOpen)

        // Ctrl+Shift+H is "highlight the picked PDF text". With nothing picked it does nothing; it must not open the history.
        handleKey(app, press(Key.H, ctrl = true, shift = true))
        assertFalse(editor.historyOpen, "Ctrl+Shift+H opened the history panel")

        assertTrue(handleKey(app, press(Key.H, ctrl = true)))
        assertTrue(editor.historyOpen)
        assertTrue(handleKey(app, press(Key.H, ctrl = true)))
        assertEquals(false, editor.historyOpen)
        // The session's save timer would keep the test scope busy.
        kotlin.coroutines.coroutineContext.cancelChildren()
    }

    @Test
    fun toolLettersDoNothingWhileADialogIsOpen() = runTest {
        // Typing "help" into the text box dialog must not switch tools under it.
        val store = JvmStore.open(null) { 1L }
        val app = AppState(store, StandardTestDispatcher(testScheduler), this, { 1L }, pointerName = "Mouse", pointerDrawsDefault = true)
        val id = store.createNotebook("T", pageCount = 1, template = Template.Blank)
        app.openNotebook(id)
        advanceUntilIdle()
        val editor = app.editor!!
        editor.tools.tool = Tool.Text
        editor.overlaysOpen = 1
        for (k in listOf(Key.P, Key.H, Key.E, Key.L, Key.T, Key.S, Key.N, Key.O, Key.G, Key.B, Key.One)) {
            handleKey(app, press(k))
            assertEquals(Tool.Text, editor.tools.tool, "$k changed the tool while a dialog was open")
        }
        // With no dialog open the same keys work.
        editor.overlaysOpen = 0
        handleKey(app, press(Key.H))
        assertEquals(Tool.Highlighter, editor.tools.tool)
        kotlin.coroutines.coroutineContext.cancelChildren()
    }

    @Test
    fun escClosesOneLayerAtATimeAndLeavesTheNotebookOnlyWhenNothingIsOpen() = runTest {
        val store = JvmStore.open(null) { 1L }
        val app = AppState(store, StandardTestDispatcher(testScheduler), this, { 1L }, pointerName = "Mouse", pointerDrawsDefault = true)
        val id = store.createNotebook("T", pageCount = 1, template = Template.Blank)
        app.openNotebook(id)
        advanceUntilIdle()
        val editor = app.editor!!
        val page = editor.state.pages.first().id

        // Layers, outermost to innermost: a selection, a panel (History), a dialog opened from it, a menu on top.
        editor.selection = Selection(page, strokeIds = setOf("s1"))
        editor.historyOpen = true
        val closed = mutableListOf<String>()
        lateinit var panel: EditorState.OverlayEntry
        lateinit var dialog: EditorState.OverlayEntry
        lateinit var menu: EditorState.OverlayEntry
        panel = EditorState.OverlayEntry { { closed += "panel"; editor.historyOpen = false; editor.popOverlay(panel) } }
        dialog = EditorState.OverlayEntry { { closed += "dialog"; editor.popOverlay(dialog) } }
        menu = EditorState.OverlayEntry { { closed += "menu"; editor.popOverlay(menu) } }
        editor.pushOverlay(panel); editor.pushOverlay(dialog); editor.pushOverlay(menu)

        fun esc() = assertTrue(handleKey(app, press(Key.Escape)))
        esc()
        assertEquals(listOf("menu"), closed)
        assertTrue(app.screen is Screen.Notebook)
        esc()
        assertEquals(listOf("menu", "dialog"), closed)
        assertTrue(app.screen is Screen.Notebook)
        esc()
        assertEquals(listOf("menu", "dialog", "panel"), closed)
        assertFalse(editor.historyOpen)
        // The selection is the last layer: it is cleared, the notebook stays open.
        assertTrue(editor.selection != null)
        assertTrue(app.screen is Screen.Notebook)
        esc()
        assertEquals(null, editor.selection)
        assertTrue(app.screen is Screen.Notebook, "Esc with only a selection left must not leave the notebook yet")
        // A layer that closes itself (no callback) still swallows Esc rather than leaving the notebook.
        val selfClosing = EditorState.OverlayEntry { null }
        editor.pushOverlay(selfClosing)
        esc()
        assertTrue(app.screen is Screen.Notebook)
        editor.popOverlay(selfClosing)
        // Nothing open: Esc leaves the notebook.
        esc()
        assertEquals(Screen.Library, app.screen)
        kotlin.coroutines.coroutineContext.cancelChildren()
    }

    @Test
    fun backIsTheSameAsEscAndExitsTheQuietScreenFirst() = runTest {
        val store = JvmStore.open(null) { 1L }
        val app = AppState(store, StandardTestDispatcher(testScheduler), this, { 1L }, pointerName = "Mouse", pointerDrawsDefault = true)
        val id = store.createNotebook("T", pageCount = 1, template = Template.Blank)
        app.openNotebook(id)
        advanceUntilIdle()
        val editor = app.editor!!
        editor.selection = Selection(editor.state.pages.first().id, strokeIds = setOf("s1"))
        app.focus.quiet = true
        assertTrue(app.back())
        assertEquals(null, editor.selection)
        assertTrue(app.focus.quiet, "the selection closes before the quiet screen")
        assertTrue(app.back())
        assertFalse(app.focus.quiet)
        assertTrue(app.screen is Screen.Notebook)
        assertTrue(app.back())
        assertEquals(Screen.Library, app.screen)
        kotlin.coroutines.coroutineContext.cancelChildren()
    }
}
