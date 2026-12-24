package app.anotelly.core.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import app.anotelly.core.ui.design.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.anotelly.core.storage.NotebookSummary
import app.anotelly.core.ui.design.*

/** The bar at the foot of the library while notebooks are being selected (docs/features/home-shelf.md 5). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ShelfSelectBar(app: AppState, shown: List<NotebookSummary>, onMove: (Set<String>) -> Unit, onTag: (Set<String>) -> Unit, modifier: Modifier = Modifier) {
    val shelf = app.shelf
    val lib = app.library
    val ids = shelf.selected
    val some = ids.isNotEmpty()
    val all = shown.isNotEmpty() && shown.all { it.id in ids }
    val allStarred = some && shown.filter { it.id in ids }.all { it.favorite }
    /** Runs a job on the selection and ends selecting. */
    fun done(job: (Set<String>) -> Unit) { shelf.stopSelecting(); job(ids) }
    Column(
        modifier.widthIn(max = 720.dp).padding(DsSpace.sm).floatingPanel(DsShape.large).semantics { paneTitle = Words.say("Selected notebooks") }.padding(horizontal = DsSpace.sm, vertical = DsSpace.xs),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(if (ids.isEmpty()) "Tap notebooks to select them" else "${ids.size} selected", style = DsType.bodyStrong, color = Ds.colors.onSurface, modifier = Modifier.weight(1f).padding(start = DsSpace.xs))
            DsButton(if (all) "None" else "All", { shelf.select(if (all) emptySet() else shown.map { it.id }) }, kind = DsButtonKind.Quiet)
            DsButton("Done", { shelf.stopSelecting() }, kind = DsButtonKind.Quiet)
        }
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(DsSpace.xs)) {
            DsChip("Move", false, { onMove(ids) }, leadingIcon = DsIcon.Folder, choice = false, enabled = some)
            DsChip(if (allStarred) "Unfavourite" else "Favourite", false, { done { lib.favouriteAll(it, !allStarred) } }, leadingIcon = DsIcon.Star, choice = false, enabled = some)
            DsChip("Tag", false, { onTag(ids) }, leadingIcon = DsIcon.Bookmark, choice = false, enabled = some)
            DsChip("Duplicate", false, { done(lib::duplicateAll) }, leadingIcon = DsIcon.Duplicate, choice = false, enabled = some)
            DsChip("Delete", false, { done(lib::trashAll) }, leadingIcon = DsIcon.Delete, choice = false, enabled = some)
        }
    }
}

/** Chooses a folder for one or more notebooks. [current] is where they all are now (null is "No folder"), or [NO_PLACE]. */
@Composable
internal fun MoveDialog(lib: LibraryState, title: String, current: String?, onDismiss: () -> Unit, onMove: (String?) -> Unit) {
    LayerAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                val choices = listOf<Pair<String?, String>>(null to "No folder") + lib.folders.map { it.id to lib.path(it.id).joinToString(" › ") { p -> p.name } }.sortedBy { it.second.lowercase() }
                for ((id, name) in choices) {
                    val here = current == id
                    TextButton(onClick = { onMove(id) }, enabled = !here) { Text(if (here) "$name (current)" else name) }
                }
                if (lib.folders.isEmpty()) Text("Create a folder first with + Folder.")
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** Passed to [MoveDialog] when the notebooks are not all in one place. */
internal const val NO_PLACE = "\u0000"
