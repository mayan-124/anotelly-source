package app.anotelly.windows

import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import app.anotelly.core.model.BrushIds
import app.anotelly.core.storage.JvmStore
import app.anotelly.core.ui.AppState
import app.anotelly.core.ui.Screen
import app.anotelly.core.ui.shell.ReviewKey
import app.anotelly.windows.app.handleKey
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The library's keys and the quick note (docs/features/home-shelf.md 10). The shelf's own answers are tested in HomeShelfTest. */
@OptIn(InternalComposeUiApi::class)
class LibraryKeysTest {
    private fun press(k: Key, ctrl: Boolean = false, shift: Boolean = false) = KeyEvent(key = k, type = KeyEventType.KeyDown, isCtrlPressed = ctrl, isShiftPressed = shift)

    @Test
    fun quickNoteWorksFromTheLibraryAndFromANotebookAndPlainKeysAreLeftAlone() = runTest {
        val store = JvmStore.open(null) { 1L }
        val app = AppState(store, StandardTestDispatcher(testScheduler), this, { 1L })
        app.settings.load(); advanceUntilIdle()
        // Nothing is composed here, so the shelf has no keys of its own to answer: they must fall through, not fail.
        for (k in listOf(Key.N, Key.F, Key.A)) assertFalse(handleKey(app, press(k, ctrl = true)))
        for (k in listOf(Key.Delete, Key.Escape, Key.N, Key.Spacebar)) assertFalse(handleKey(app, press(k)))
        assertTrue(handleKey(app, press(Key.N, ctrl = true, shift = true))); advanceUntilIdle()
        val first = app.editor!!.notebookId
        assertTrue(app.screen is Screen.Notebook)
        assertTrue(handleKey(app, press(Key.N, ctrl = true, shift = true))); advanceUntilIdle()
        assertFalse(app.editor!!.notebookId == first)
        assertEquals(2, store.notebooks().size)
        // Without a review on screen the number keys still pick pens.
        assertFalse(app.shell.reviewKey(ReviewKey.Good))
        handleKey(app, press(Key.Three))
        assertEquals(BrushIds.INK_FOUNTAIN, app.editor!!.tools.penBrushId)
        coroutineContext.cancelChildren()
    }
}
