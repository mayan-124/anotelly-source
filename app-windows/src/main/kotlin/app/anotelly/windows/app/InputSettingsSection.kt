package app.anotelly.windows.app

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import app.anotelly.core.ui.design.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.anotelly.core.ui.AppState
import app.anotelly.core.ui.Label
import app.anotelly.core.ui.SwitchRow
import app.anotelly.windows.input.PenInputService
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import app.anotelly.core.ui.PressureSettings
import app.anotelly.core.ui.PressureTestArea
import app.anotelly.core.ui.PressureTestState
import app.anotelly.windows.input.PenEvent
import app.anotelly.windows.input.PenPhase
import javax.swing.SwingUtilities

/** Settings → Input on Windows: pen path, mouse, side button, pressure curve, smoothing. */
@Composable
fun InputSettingsSection(app: AppState, win: WindowsSettings, pen: PenInputService) {
    Column {
        Label("Pen input")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (m in InputMode.entries) {
                FilterChip(win.inputMode == m, {
                    win.updateInputMode(m)
                    pen.setMode(m)
                }, label = { Text(m.label) })
            }
        }
        Hint(win.inputMode.detail)
        Hint("Now: ${pen.status}")

        SwitchRow(
            "Mouse draws",
            "On: the left mouse button draws, with pressure simulated from speed. Off: it pans. " +
                "The right or middle button always pans; Ctrl + wheel zooms. Touch screens count as a mouse.",
            app.fingerDraws,
        ) { app.fingerDraws = it }
        SwitchRow(
            "Side button erases",
            "Touching down with the pen's side button held erases, whatever the tablet driver maps the button to.",
            win.sideButtonErases,
        ) { win.updateSideButtonErases(it) }
        if (!win.sideButtonErases) {
            SwitchRow(
                "Side button draws with the previous pen",
                "Hold the side button to draw with the pen or brush you picked before this one, for example to switch between a pencil and a shading brush without the toolbar.",
                win.sideButtonPreviousPen,
            ) { win.updateSideButtonPreviousPen(it) }
            SwitchRow(
                "Side button picks a colour",
                "Touch the page with the side button held to take the colour under the pen (eyedropper).",
                win.sideButtonPicksColor,
            ) { win.updateSideButtonPicksColor(it) }
        }

        PressureSettings(win.curvePosition, win.strength, win::updateCurvePosition, win::updateStrength)
        WindowsPressureTest(win, pen)

        Label("Smoothing")
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Slider(win.smoothing, { win.updateSmoothing(it) }, valueRange = 0f..0.9f, modifier = Modifier.width(260.dp))
            Text(if (win.smoothing < 0.05f) "Off" else "%.2f".format(win.smoothing), style = MaterialTheme.typography.bodyMedium)
        }
        Hint("Evens out small wobbles in slow writing. Fast strokes are smoothed less so the ink keeps up.")

        Label("Diagnostics")
        SwitchRow(
            "Show the pen status on the page",
            "A small pill in the corner of the page: the pen path in use, whether the pen is in range, the pressure and the last stroke. " +
                "Click it on the page to force Windows Ink, Wintab or the mouse. Off by default.",
            win.penStatusPill,
        ) { win.updatePenStatusPill(it) }
        SwitchRow(
            "Pen debug overlay",
            "Shows pen values, sample rates and latency on the writing screen.",
            win.debugOverlay,
        ) { win.updateDebugOverlay(it) }
    }
}

@Composable
private fun Hint(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(top = 4.dp),
    )
}

/** The shared pressure test area, fed by the pen hooks (Compose events carry no pen pressure here). */
@Composable
private fun WindowsPressureTest(win: WindowsSettings, pen: PenInputService) {
    val state = remember { PressureTestState() }
    val area = remember { floatArrayOf(0f, 0f, 0f, 0f) }
    DisposableEffect(pen) {
        var drawing = false
        val feed: (PenEvent) -> Unit = { e ->
            SwingUtilities.invokeLater {
                val x = e.x - area[0]
                val y = e.y - area[1]
                val inside = x >= 0f && y >= 0f && x < area[2] && y < area[3]
                if (e.inContact && inside) {
                    state.add(x, y, e.pressure, first = !drawing || e.phase == PenPhase.Down)
                    drawing = true
                } else {
                    drawing = false
                }
            }
        }
        pen.target = feed
        onDispose { if (pen.target === feed) pen.target = null }
    }
    PressureTestArea(
        win.curve, win.strength, state,
        modifier = Modifier.onGloballyPositioned {
            val at = it.positionInWindow()
            area[0] = at.x; area[1] = at.y
            area[2] = it.size.width.toFloat(); area[3] = it.size.height.toFloat()
        },
        ignorePointer = { pen.isFromPen(it) },
    )
}
