package app.anotelly.core.ui

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties

/**
 * The notebook whose page the composition below is drawn over; set by [NotebookScreen]. Null in the
 * Library and Settings, where layers are not tracked (they have no editor).
 */
val LocalEditorLayers = compositionLocalOf<EditorState?> { null }

/**
 * Registers a menu, popup or dialog as the newest open layer of the notebook, so that Esc and Back
 * ([EditorState.closeTopLayer]) close it before anything under it. It does not count as an overlay
 * for the pen (see [TrackOverlay], which does). Does nothing outside a notebook.
 */
@Composable
fun TrackLayer(onDismiss: () -> Unit) {
    val editor = LocalEditorLayers.current ?: return
    val latest = rememberUpdatedState(onDismiss)
    DisposableEffect(editor) {
        val entry = EditorState.OverlayEntry(counted = false) { latest.value }
        editor.pushOverlay(entry)
        onDispose { editor.popOverlay(entry) }
    }
}

/** [AlertDialog] that Esc and Back can close (see [TrackLayer]). */
@Composable
fun LayerAlertDialog(
    onDismissRequest: () -> Unit,
    confirmButton: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    dismissButton: @Composable (() -> Unit)? = null,
    icon: @Composable (() -> Unit)? = null,
    title: @Composable (() -> Unit)? = null,
    text: @Composable (() -> Unit)? = null,
) {
    TrackLayer(onDismissRequest)
    AlertDialog(onDismissRequest, confirmButton, modifier, dismissButton, icon, title, text)
}

/** [androidx.compose.ui.window.Dialog] that Esc and Back can close (see [TrackLayer]). */
@Composable
fun LayerDialog(
    onDismissRequest: () -> Unit,
    properties: DialogProperties = DialogProperties(),
    content: @Composable () -> Unit,
) {
    TrackLayer(onDismissRequest)
    androidx.compose.ui.window.Dialog(onDismissRequest, properties, content)
}

/** [DropdownMenu] that Esc and Back can close while it is open (see [TrackLayer]). */
@Composable
fun LayerMenu(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    offset: DpOffset = DpOffset(0.dp, 0.dp),
    content: @Composable ColumnScope.() -> Unit,
) {
    if (expanded) TrackLayer(onDismissRequest)
    DropdownMenu(expanded, onDismissRequest, modifier, offset, content = content)
}
