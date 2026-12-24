package app.anotelly.core.ui

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager

/**
 * On every text field (docs/features/desk-shell.md 16.2): the first Back closes the keyboard and leaves the field, the
 * next one closes what the field is in. Without this the field kept the focus, and a Back was spent on dropping it.
 *
 * The keyboard going away (by Back or otherwise) drops the focus. A Back that reaches a focused field (no keyboard up)
 * drops it too and is not consumed, so the same press goes on to close the sheet, dialog or screen.
 */
@Composable
internal fun Modifier.leavesWithKeyboard(keyboardUp: Boolean = WindowInsets.ime.getBottom(LocalDensity.current) > 0): Modifier {
    val focus = LocalFocusManager.current
    var focused by remember { mutableStateOf(false) }
    var wasUp by remember { mutableStateOf(false) }
    LaunchedEffect(focused, keyboardUp) {
        val closed = focused && wasUp && !keyboardUp
        wasUp = focused && keyboardUp
        if (closed) focus.clearFocus(force = true)
    }
    return onFocusChanged { focused = it.hasFocus }.onPreviewKeyEvent { e ->
        if (e.key == Key.Back && e.type == KeyEventType.KeyDown) focus.clearFocus(force = true)
        false
    }
}
