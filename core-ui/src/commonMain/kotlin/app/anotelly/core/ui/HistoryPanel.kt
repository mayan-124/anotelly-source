package app.anotelly.core.ui

import app.anotelly.core.ui.design.FilterChip
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import app.anotelly.core.ui.design.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.unit.dp
import app.anotelly.core.model.oplog.HistoryKind

// ---- Texts the panel and the settings show (also checked by the tests) ----

/** The line under the history list: how many steps are kept and what the limit is. */
fun historySummary(undo: Int, redo: Int, limit: Int): String {
    val kept = if (undo == 1) "1 step kept" else "$undo steps kept"
    val tail = if (redo > 0) ", $redo can be redone" else ""
    return "$kept (the most is $limit)$tail"
}

/** What the history is and how long it lasts. */
const val HISTORY_EXPLAIN =
    "Every change is a step. Tap a step to take the page back (or forward) to how it was right after that step. " +
        "Nothing is lost by going back: Redo, or the steps shown dimmed, bring it forward again, until you make a new change."

/** Where the history is kept. */
const val HISTORY_SAVED_NOTE =
    "The history is saved inside the notebook, so Undo and Redo still work after you close and reopen it. " +
        "Steps beyond the limit can no longer be undone, but nothing is removed from the notebook itself."

/** Windows keys, shown in the panel and in Settings. */
const val HISTORY_KEYS = "Keys: Ctrl+Z undo · Ctrl+Y or Ctrl+Shift+Z redo · Ctrl+H this panel."

/** "just now", "5 min ago", "3 h ago", "2 days ago"; empty when [thenMs] is unknown. */
fun agoText(nowMs: Long, thenMs: Long): String {
    if (thenMs <= 0L) return ""
    val minutes = ((nowMs - thenMs) / 60_000L).coerceAtLeast(0L)
    return when {
        minutes < 1 -> "just now"
        minutes < 60 -> "$minutes min ago"
        minutes < 60 * 24 -> "${minutes / 60} h ago"
        else -> "${minutes / (60 * 24)} d ago"
    }
}

/** A small drawn icon for what a step did (no icon font needed, so it looks the same on both platforms). */
@Composable
fun HistoryIcon(kind: HistoryKind, tint: Color, modifier: Modifier = Modifier) {
    Canvas(modifier.size(22.dp)) { drawHistoryIcon(kind, tint) }
}

private fun DrawScope.drawHistoryIcon(kind: HistoryKind, c: Color) {
    val w = size.width
    val line = Stroke(width = w * 0.09f, cap = androidx.compose.ui.graphics.StrokeCap.Round, join = androidx.compose.ui.graphics.StrokeJoin.Round)
    fun p(x: Float, y: Float) = Offset(x * w, y * w)
    when (kind) {
        HistoryKind.Stroke -> drawPath(Path().apply {
            moveTo(0.12f * w, 0.7f * w); cubicTo(0.3f * w, 0.1f * w, 0.5f * w, 0.95f * w, 0.88f * w, 0.3f * w)
        }, c, style = line)
        HistoryKind.Erase -> {
            drawPath(Path().apply {
                moveTo(0.18f * w, 0.62f * w); lineTo(0.5f * w, 0.18f * w); lineTo(0.86f * w, 0.42f * w)
                lineTo(0.56f * w, 0.84f * w); close()
            }, c, style = line)
            drawLine(c, p(0.34f, 0.4f), p(0.7f, 0.64f), line.width)
        }
        HistoryKind.Move -> {
            drawLine(c, p(0.5f, 0.1f), p(0.5f, 0.9f), line.width); drawLine(c, p(0.1f, 0.5f), p(0.9f, 0.5f), line.width)
            drawLine(c, p(0.5f, 0.1f), p(0.38f, 0.24f), line.width); drawLine(c, p(0.5f, 0.1f), p(0.62f, 0.24f), line.width)
            drawLine(c, p(0.5f, 0.9f), p(0.38f, 0.76f), line.width); drawLine(c, p(0.5f, 0.9f), p(0.62f, 0.76f), line.width)
            drawLine(c, p(0.1f, 0.5f), p(0.24f, 0.38f), line.width); drawLine(c, p(0.1f, 0.5f), p(0.24f, 0.62f), line.width)
            drawLine(c, p(0.9f, 0.5f), p(0.76f, 0.38f), line.width); drawLine(c, p(0.9f, 0.5f), p(0.76f, 0.62f), line.width)
        }
        HistoryKind.Paste -> {
            drawRect(c, p(0.2f, 0.22f), androidx.compose.ui.geometry.Size(0.6f * w, 0.7f * w), style = line)
            drawRect(c, p(0.36f, 0.1f), androidx.compose.ui.geometry.Size(0.28f * w, 0.16f * w))
        }
        HistoryKind.Style -> {
            drawCircle(c, 0.3f * w, p(0.5f, 0.5f))
            drawCircle(c, 0.42f * w, p(0.5f, 0.5f), style = line)
        }
        HistoryKind.Text -> {
            drawLine(c, p(0.18f, 0.22f), p(0.82f, 0.22f), line.width); drawLine(c, p(0.5f, 0.22f), p(0.5f, 0.84f), line.width)
        }
        HistoryKind.Object -> drawRect(
            c, p(0.14f, 0.26f), androidx.compose.ui.geometry.Size(0.72f * w, 0.48f * w),
            style = Stroke(line.width, pathEffect = PathEffect.dashPathEffect(floatArrayOf(w * 0.14f, w * 0.1f))),
        )
        HistoryKind.Page -> drawPath(Path().apply {
            moveTo(0.24f * w, 0.1f * w); lineTo(0.6f * w, 0.1f * w); lineTo(0.8f * w, 0.3f * w); lineTo(0.8f * w, 0.9f * w)
            lineTo(0.24f * w, 0.9f * w); close(); moveTo(0.6f * w, 0.1f * w); lineTo(0.6f * w, 0.3f * w); lineTo(0.8f * w, 0.3f * w)
        }, c, style = line)
        HistoryKind.Notebook -> {
            drawRect(c, p(0.2f, 0.12f), androidx.compose.ui.geometry.Size(0.6f * w, 0.76f * w), style = line)
            drawLine(c, p(0.34f, 0.12f), p(0.34f, 0.88f), line.width)
        }
        HistoryKind.Card -> {
            drawRect(c, p(0.1f, 0.3f), androidx.compose.ui.geometry.Size(0.56f * w, 0.4f * w), style = line)
            drawRect(c, p(0.34f, 0.5f), androidx.compose.ui.geometry.Size(0.56f * w, 0.4f * w), style = line)
        }
        HistoryKind.Other -> drawCircle(c, 0.3f * w, p(0.5f, 0.5f), style = line)
    }
}

// ---- Settings ----

/** Settings → Undo and redo: how long the history is, saved history, and the finger taps. */
@Composable
fun UndoSettingsSection(app: AppState) {
    val s = app.settings
    Column {
        Text(HISTORY_SAVED_NOTE, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        SwitchRow(
            "Keep the history after closing",
            "On: Undo and Redo come back when you open the notebook again. Off: every notebook starts with an empty history, and what was saved is forgotten.",
            s.keepHistory,
        ) { s.updateKeepHistory(it) }
        Label("Steps kept")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (n in UndoHistory.CHOICES) FilterChip(s.historyDepth == n, { s.updateHistoryDepth(n) }, label = { Text("$n") })
        }
        Text(
            "How far back Undo reaches in each notebook. A longer history uses a little more memory while a notebook is open. " +
                "Lowering it hides the oldest steps; raising it again brings them back, because the notebook keeps them.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (app.fingerTapGestures) {
            val t = s.fingerTaps
            SwitchRow(
                "Two-finger tap undoes",
                "Tap the page with two fingers at once. Ignored while the stylus is near, and when the fingers move or stay down (panning, zooming).",
                t.twoFingerUndo,
            ) { s.updateFingerTaps(t.copy(twoFingerUndo = it)) }
            SwitchRow(
                "Three-finger tap redoes",
                "Tap with three fingers at once. A resting palm or a fourth finger never counts.",
                t.threeFingerRedo,
            ) { s.updateFingerTaps(t.copy(threeFingerRedo = it)) }
            if (t.any) {
                Label("Tap speed")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (m in TapSpeed.entries) FilterChip(t.speed == m, { s.updateFingerTaps(t.copy(speed = m)) }, label = { Text(m.label) })
                }
                Text(t.speed.detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        } else {
            Text(
                "Finger taps for Undo and Redo need a screen that reports each finger. Windows reports touch as a mouse, so use the keyboard.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 8.dp),
            )
        }
        if (app.historyShortcuts) {
            Text(HISTORY_KEYS, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp))
        }
    }
}
