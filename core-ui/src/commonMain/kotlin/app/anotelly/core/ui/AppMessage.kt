package app.anotelly.core.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.anotelly.core.ui.design.DsToast
import kotlinx.coroutines.delay

/** A one-line message at the bottom of the app, with one optional action ("Undo"). */
class AppNote(val text: String, val action: String? = null, val run: (() -> Unit)? = null) {
    /** Long enough to read, and longer when there is something to press. */
    val showMs: Long get() = (3500L + text.length * 55L).coerceAtMost(12_000L).let { if (action != null) it + 4000L else it }
}

/** Shows [AppState.message]. It goes away by itself; OK or the action closes it at once. */
@Composable
fun AppMessage(app: AppState, modifier: Modifier = Modifier) {
    CrashDialog(app)
    val note = app.note ?: return
    LaunchedEffect(note) {
        delay(note.showMs)
        app.dismiss(note)
    }
    Box(
        modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.navigationBars.union(WindowInsets.ime)).padding(16.dp),
        contentAlignment = Alignment.BottomCenter,
    ) {
        DsToast(note.text, actionLabel = note.action ?: "OK", onAction = { app.dismiss(note); note.run?.invoke() })
    }
}
