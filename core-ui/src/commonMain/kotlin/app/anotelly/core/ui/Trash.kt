package app.anotelly.core.ui

import app.anotelly.core.ui.design.DsButton
import app.anotelly.core.ui.design.DsButtonKind
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import app.anotelly.core.ui.design.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import app.anotelly.core.storage.NotebookSummary

@Composable
internal fun TrashSettings(app: AppState) {
    var days by remember { mutableStateOf(30) }
    LaunchedEffect(app) { days = app.onStore { trashDays() } }
    Text("Empty Trash on library refresh after")
    Row(Modifier.horizontalScroll(rememberScrollState())) {
        for (value in listOf(7, 30, 90, 0)) {
            TextButton(onClick = {
                days = value
                app.launch { app.onStore { putSetting("local.trash.days", value.toString()) } }
            }, enabled = value != days) { Text(if (value == 0) "Never" else "$value days") }
        }
    }
    Text("Shortening retention can permanently remove older items on your next visit.")
}

@Composable
internal fun TrashButton(app: AppState, button: @Composable (open: () -> Unit) -> Unit) {
    var items by remember { mutableStateOf<List<NotebookSummary>?>(null) }
    var confirm by remember { mutableStateOf<NotebookSummary?>(null) }
    fun loadTrash() { app.launch { items = app.onStore { trashed() } } }
    button { loadTrash() }
    val books = items ?: return
    CountsAsDialog(app)
    fun change(id: String, permanent: Boolean) {
        app.launch {
            app.onStore {
                require(trashed().any { it.id == id })
                if (permanent) deleteNotebook(id) else untrash(id)
            }
            if (permanent) app.onNotebookDeleted(id)
            app.library.refresh()
            loadTrash()
        }
    }
    val selected = confirm
    if (selected != null) {
        LayerAlertDialog(onDismissRequest = { confirm = null },
            title = { Text("Delete forever?") },
            text = { Text("Permanently delete " + selected.title + " and all its pages? This cannot be undone.") },
            confirmButton = { DsButton("Delete forever", { confirm = null; change(selected.id, true) }, kind = DsButtonKind.Danger) },
            dismissButton = { TextButton(onClick = { confirm = null }) { Text("Cancel") } })
    } else LayerAlertDialog(onDismissRequest = { items = null },
        title = { Text("Trash · " + books.size) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text("Trashed pages and PDFs still use device storage and are included in library backups.")
                if (books.isEmpty()) Text("Trash is empty")
                for (book in books) {
                    Text(book.title + " · " + book.pageCount + " pages")
                    Row {
                        TextButton(onClick = { change(book.id, false) }) { Text("Restore") }
                        TextButton(onClick = { confirm = book }) { Text("Delete forever") }
                    }
                }
            }
        }, confirmButton = { TextButton(onClick = { items = null }) { Text("Close") } })
}
