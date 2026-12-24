package app.anotelly.windows.canvas

import androidx.compose.foundation.layout.size
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import app.anotelly.core.ui.design.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import app.anotelly.core.ui.EditorState
import app.anotelly.core.ui.TrackOverlay
import app.anotelly.windows.app.InputMode
import app.anotelly.windows.input.PenInputService
import app.anotelly.windows.input.PenStatus
import kotlinx.coroutines.delay

/**
 * A small status line in the corner of the page canvas: the pen path in use, whether the pen is
 * in range, the live pressure, and how the last stroke was made. Click it to force Windows Ink,
 * Wintab or the mouse (also in Settings → Input). Polled 10 times a second, so the input
 * thread never waits on the UI.
 */
@Composable
fun PenStatusBar(pen: PenInputService, editor: EditorState, mode: InputMode, onMode: (InputMode) -> Unit, modifier: Modifier = Modifier) {
    var s by remember { mutableStateOf<PenStatus?>(null) }
    LaunchedEffect(pen) {
        while (true) {
            s = pen.snapshot()
            delay(100)
        }
    }
    val st = s ?: return
    var menu by remember { mutableStateOf(false) }
    Box(modifier) {
        Surface(
            shape = RoundedCornerShape(6.dp),
            tonalElevation = 3.dp,
            shadowElevation = 2.dp,
            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f),
            modifier = Modifier.clickable { menu = true },
        ) {
            Row(Modifier.padding(horizontal = 10.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(statusText(st), style = MaterialTheme.typography.labelMedium, color = if (st.attached) Color.Unspecified else MaterialTheme.colorScheme.error)
            }
        }
        if (menu) TrackOverlay(editor)
        DropdownMenu(menu, onDismissRequest = { menu = false }) {
            for (m in InputMode.entries) {
                DropdownMenuItem(
                    text = { Text(m.label) },
                    leadingIcon = { if (m == mode) app.anotelly.core.ui.design.DsIconImage(app.anotelly.core.ui.design.DsIcon.Check, androidx.compose.material3.LocalContentColor.current, description = "Current") else androidx.compose.foundation.layout.Spacer(Modifier.size(24.dp)) },
                    onClick = { menu = false; onMode(m) },
                )
            }
        }
    }
}

internal fun statusText(s: PenStatus): String = buildString {
    append("Pen: ").append(s.path)
    if (s.attached && !s.path.startsWith("Mouse")) {
        append(if (s.inRange) " · in range" else " · out of range")
        append(" · pressure ").append(s.pressure?.let { "%.2f".format(it) } ?: "–")
    }
    s.lastStroke?.let { append(" · last stroke: ").append(it) }
}
