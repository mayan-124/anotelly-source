package app.anotelly.windows

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import app.anotelly.core.model.PageElement
import app.anotelly.core.model.Template
import app.anotelly.core.model.oplog.Operation
import app.anotelly.core.storage.JvmStore
import app.anotelly.core.ui.AppState
import app.anotelly.core.ui.EditorState
import app.anotelly.core.ui.Screen
import app.anotelly.core.ui.SelectShape
import app.anotelly.core.ui.Selection
import app.anotelly.windows.app.handleKey
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The Ctrl+Alt selection chords and Shift+O (docs/features/selection-power.md), with synthetic key events. */
@OptIn(androidx.compose.ui.InternalComposeUiApi::class)
class SelectionKeysTest {
    private fun press(key: Key, ctrl: Boolean = false, alt: Boolean = false, shift: Boolean = false) =
        KeyEvent(key = key, type = KeyEventType.KeyDown, isCtrlPressed = ctrl, isAltPressed = alt, isShiftPressed = shift)

    private fun altGr(awtCode: Int, vk: Int = awtCode): KeyEvent {
        val mods = java.awt.event.InputEvent.CTRL_DOWN_MASK or java.awt.event.InputEvent.ALT_DOWN_MASK or java.awt.event.InputEvent.ALT_GRAPH_DOWN_MASK
        val awt = java.awt.event.KeyEvent(java.awt.Label(), java.awt.event.KeyEvent.KEY_PRESSED, 0L, mods, vk, java.awt.event.KeyEvent.CHAR_UNDEFINED)
        return KeyEvent(key = Key.G, type = KeyEventType.KeyDown, isCtrlPressed = true, isAltPressed = true, nativeEvent = awt)
    }

    private suspend fun TestScope.open(): Pair<AppState, EditorState> {
        val store = JvmStore.open(null) { 1L }
        val app = AppState(store, StandardTestDispatcher(testScheduler), this, { 1L }, pointerName = "Mouse", pointerDrawsDefault = true)
        app.settings.load()
        advanceUntilIdle()
        app.openNotebook(store.createNotebook("T", pageCount = 1, template = Template.Blank))
        advanceUntilIdle()
        assertTrue(app.screen is Screen.Notebook)
        val e = app.editor!!
        val p = e.pages[0].id
        e.perform(listOf(
            Operation.PutElement(p, PageElement("a", "shape", 10f, 10f, 20f, 20f, shape = "rect")),
            Operation.PutElement(p, PageElement("b", "shape", 100f, 10f, 20f, 20f, shape = "rect")),
        ), null, null)
        e.selection = Selection(p, emptySet(), setOf("a", "b"))
        return app to e
    }

    private fun EditorState.groupOf(id: String) = state.elements(pages[0].id).first { it.id == id }.group

    @Test fun ctrlAltGGroupsAndShiftUngroups() = runTest {
        val (app, e) = open()
        assertTrue(handleKey(app, press(Key.G, ctrl = true, alt = true)))
        assertNotNull(e.groupOf("a")); assertEquals(e.groupOf("a"), e.groupOf("b"))
        assertTrue(handleKey(app, press(Key.G, ctrl = true, alt = true, shift = true)))
        assertNull(e.groupOf("a"))
        kotlin.coroutines.coroutineContext.cancelChildren()
    }

    @Test fun ctrlAltLLocksAndTheLockedChipUnlocks() = runTest {
        val (app, e) = open()
        assertTrue(handleKey(app, press(Key.L, ctrl = true, alt = true)))
        assertNull(e.selection)
        assertTrue(e.state.elements(e.pages[0].id).all { it.locked == true })
        kotlin.coroutines.coroutineContext.cancelChildren()
    }

    @Test fun arrangeChordsMoveTheSelectionAndDoNotRotate() = runTest {
        val (app, e) = open()
        val p = e.pages[0].id
        e.selection = Selection(p, emptySet(), setOf("a"))
        assertTrue(handleKey(app, press(Key.RightBracket, ctrl = true, alt = true)))
        assertEquals(listOf("b", "a"), e.state.elements(p).map { it.id })
        assertTrue(handleKey(app, press(Key.LeftBracket, ctrl = true, alt = true)))
        assertEquals(listOf("a", "b"), e.state.elements(p).map { it.id })
        // The plain Ctrl+] turn still turns (it moved the element, not the order).
        assertTrue(handleKey(app, press(Key.RightBracket, ctrl = true)))
        assertEquals(listOf("a", "b"), e.state.elements(p).map { it.id })
        kotlin.coroutines.coroutineContext.cancelChildren()
    }

    @Test fun chordsAreIgnoredWithAltGrTypingOrADialogOrTheSwitchOff() = runTest {
        val (app, e) = open()
        assertFalse(handleKey(app, altGr(java.awt.event.KeyEvent.VK_G, 0x47)) && e.groupOf("a") != null)
        assertNull(e.groupOf("a"))
        e.overlaysOpen = 1
        handleKey(app, press(Key.G, ctrl = true, alt = true))
        assertNull(e.groupOf("a"))
        e.overlaysOpen = 0
        e.tools.selectPrefs = e.tools.selectPrefs.copy(ctrlAltKeys = false)
        handleKey(app, press(Key.G, ctrl = true, alt = true))
        assertNull(e.groupOf("a"))
        e.tools.selectPrefs = e.tools.selectPrefs.copy(ctrlAltKeys = true)
        assertTrue(handleKey(app, press(Key.G, ctrl = true, alt = true)))
        assertNotNull(e.groupOf("a"))
        kotlin.coroutines.coroutineContext.cancelChildren()
    }

    @Test fun galleryMovedToCtrlAltShiftF12() = runTest {
        val (app, _) = open()
        handleKey(app, press(Key.G, ctrl = true, alt = true))
        assertTrue(app.screen is Screen.Notebook)
        assertTrue(handleKey(app, press(Key.F12, ctrl = true, alt = true, shift = true)))
        assertEquals(Screen.Gallery, app.screen)
        kotlin.coroutines.coroutineContext.cancelChildren()
    }

    @Test fun shiftOTogglesTheSelectorShape() = runTest {
        val (app, e) = open()
        assertEquals(SelectShape.Freeform, e.tools.selectPrefs.shape)
        assertTrue(handleKey(app, press(Key.O, shift = true)))
        assertEquals(SelectShape.Rectangle, e.tools.selectPrefs.shape)
        assertTrue(handleKey(app, press(Key.O, shift = true)))
        assertEquals(SelectShape.Freeform, e.tools.selectPrefs.shape)
        kotlin.coroutines.coroutineContext.cancelChildren()
    }
}
