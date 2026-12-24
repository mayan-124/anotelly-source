package app.anotelly.core.ui

import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.*
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.unit.Density
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Back and the keyboard on a text field (docs/features/desk-shell.md 16.2). */
@OptIn(InternalComposeUiApi::class, ExperimentalComposeUiApi::class)
class FieldBackTest {
    private var focused = false
    private var keyboard by mutableStateOf(false)
    private val field = FocusRequester()

    private fun scene(block: (ImageComposeScene, () -> Unit) -> Unit) {
        val scene = ImageComposeScene(400, 200, Density(1f))
        var t = 0L
        val frames = { repeat(4) { t += 16_000_000L; scene.render(t) } }
        try {
            // A focusable parent, as the writing screen's root is.
            scene.setContent {
                Box(Modifier.focusable()) {
                    BasicTextField("", {}, Modifier.leavesWithKeyboard(keyboard).focusRequester(field).onFocusChanged { focused = it.isFocused })
                }
            }
            frames()
            field.requestFocus(); frames()
            assertTrue(focused)
            block(scene, frames)
        } finally {
            scene.close()
        }
    }

    @Test
    fun closingTheKeyboardLeavesTheField() = scene { _, frames ->
        keyboard = true; frames()
        assertTrue(focused)
        keyboard = false; frames()
        assertFalse(focused)
    }

    @Test
    fun backWithoutAKeyboardLeavesTheFieldAndIsNotUsedUp() = scene { scene, frames ->
        val consumed = scene.sendKeyEvent(KeyEvent(Key.Back, KeyEventType.KeyDown))
        frames()
        assertFalse(consumed, "the press goes on to close the sheet or dialog")
        assertFalse(focused)
    }
}
