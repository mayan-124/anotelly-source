package app.anotelly.core.ui

import app.anotelly.core.ui.design.Words
import app.anotelly.core.ui.design.ConfirmButton
import app.anotelly.core.ui.design.FilterChip
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import app.anotelly.core.ui.design.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.anotelly.core.storage.NoteStore
import app.anotelly.core.storage.RestoreChoice
import app.anotelly.core.storage.RestoreItem
import app.anotelly.core.storage.RestoreOutcome
import app.anotelly.core.storage.RestoreState

class RestorePreview(
    val items: List<RestoreItem>, val settings: List<String>,
    val discard: () -> Unit,
    val restore: (NoteStore, Map<String,RestoreChoice>, Boolean) -> RestoreOutcome,
)

fun AppState.previewBackup(plan: RestorePreview) {
    message = null
    if (screen != Screen.Settings || editor != null || restorePreview != null) {
        plan.discard()
        message = "Open Settings and close the notebook before restoring."
    } else restorePreview = plan
}

/** Everything a backup's settings touch, read again. */
internal suspend fun AppState.reloadSettings() { settings.load(); shelf.load(); study.load(); library.refresh(); library.loadFolderColours() }

/** The wording of the preview, the same on every platform and layout. */
object RestoreText {
    const val SKIP = "Skip"
    const val FROM_TRASH = "Restore from Trash"
    const val REPLACE_TRASH = "Replace Trash copy"
    const val KEEP = "Keep mine"
    const val REPLACE = "Replace with backup"

    /** The choices for [item], the default first. Empty for a notebook that is not here. */
    fun choices(item: RestoreItem): List<Pair<RestoreChoice,String>> = when (item.state) {
        RestoreState.New -> emptyList()
        RestoreState.InLibrary -> listOf(RestoreChoice.Skip to KEEP, RestoreChoice.Replace to REPLACE)
        RestoreState.InTrash -> listOf(RestoreChoice.Skip to SKIP,
            RestoreChoice.MoveFromTrash to FROM_TRASH, RestoreChoice.Replace to REPLACE_TRASH)
    }

    /** The title on this device, made distinct with the end of the ID when two notebooks share it. */
    fun name(item: RestoreItem, all: List<RestoreItem>): String {
        val title = item.localTitle ?: item.title
        return if (all.count { (it.localTitle ?: it.title) == title } > 1) "$title · ${item.id.takeLast(8)}" else title
    }

    const val BACKUP_NEWER = "Backup is newer"
    const val LIBRARY_NEWER = "Library is newer"
    const val SAME = "Same"
    const val APPLY_ALL = "Apply to all"

    /** Which copy was edited later, or null for a notebook that is not here. */
    fun newer(item: RestoreItem): String? = item.localEditedAt?.let {
        when {
            item.backupEditedAt > it -> BACKUP_NEWER
            item.backupEditedAt < it -> LIBRARY_NEWER
            else -> SAME
        }
    }

    fun edited(item: RestoreItem, format: (Long) -> String): String = listOfNotNull(
        item.localEditedAt?.let {
            val copy = if (item.state == RestoreState.InTrash) "Library copy (in Trash)" else "Library copy"
            "$copy edited ${format(it)}"
        },
        "Backup copy edited ${format(item.backupEditedAt)}",
    ).joinToString("\n")

    /** The bulk actions that fit at least one of [items]. Offered only when there are several to choose for. */
    fun bulkChoices(items: List<RestoreItem>): List<Pair<RestoreChoice,String>> {
        val here = items.filter { it.state != RestoreState.New }
        if (here.size < 2) return emptyList()
        return listOf(
            RestoreChoice.MoveFromTrash to FROM_TRASH,
            RestoreChoice.Replace to "Replace",
            RestoreChoice.Skip to SKIP,
        ).filter { (choice, _) -> here.any { fits(it, choice) } }
    }

    private fun fits(item: RestoreItem, choice: RestoreChoice) = choices(item).any { it.first == choice }

    /** [current] with [choice] set wherever it fits, except on the notebooks in [byHand]. */
    fun applyToAll(
        items: List<RestoreItem>, current: Map<String,RestoreChoice>, byHand: Set<String>, choice: RestoreChoice,
    ): Map<String,RestoreChoice> =
        current + items.filter { it.id !in byHand && fits(it, choice) }.associate { it.id to choice }

    /** A plain name for a preference key. The key itself is never shown. */
    fun preference(key: String): String = when (key) {
        AppSettings.THEME, AppSettings.DESK_THEME -> "Theme"
        AppSettings.DARK_PAPER -> "Dark paper in dark mode"
        AppSettings.TEMPLATE, AppSettings.PAGE_SIZE -> "Paper for new notebooks"
        AppSettings.PALETTES, AppSettings.PALETTE, AppSettings.SAVED_COLORS, AppSettings.RECENT_COLORS -> "Colours and palettes"
        "ui.language" -> "Language"
        "ui.textSize", "ui.contrast" -> "Text size and contrast"
        "study.plan.v1", "study.activity.v1", "focus.config", "focus.log", "review.full", "shelf.today", "shelf.streak" -> "Study plan, streak and timer"
        "handwriting" -> "Handwriting: language, font and own words"
        "web.favourites" -> "Favourite web pages"
        AppSettings.QUICK_PEN, AppSettings.QUICK_HIGHLIGHTER, AppSettings.QUICK_SHOWN, AppSettings.SHELF_TOOLS, AppSettings.SHELF_EDGE, AppSettings.FLOATING, AppSettings.LEFT_HANDED -> "Toolbar"
        else -> when {
            key.startsWith("shelf.") -> "Library view and folder colours"
            key.startsWith("pens.") || key.startsWith("ink.") || key.startsWith("laser.") -> "Pens"
            key.startsWith("history.") || key.startsWith("hints.") || key.startsWith("view.") -> "Undo, zoom and hints"
            key.substringBefore('.') in setOf("eraser", "shape", "bucket", "text", "pdf", "pictures", "insert", "lasso", "select") -> "Tools"
            else -> OTHER_PREFERENCE
        }
    }

    const val OTHER_PREFERENCE = "Other app preference"

    fun preferences(keys: List<String>): String = keys.map(::preference).distinct().joinToString()

    fun summary(items: List<RestoreItem>): String {
        fun count(state: RestoreState) = items.count { it.state == state }
        return listOfNotNull(
            "${books(items.size)} in this backup",
            count(RestoreState.New).takeIf { it > 0 }?.let { "$it new" },
            count(RestoreState.InLibrary).takeIf { it > 0 }?.let { "$it already here" },
            count(RestoreState.InTrash).takeIf { it > 0 }?.let { "$it in Trash" },
        ).joinToString(" · ")
    }

    /** How many notebooks Restore would change with these [choices]. */
    fun changes(items: List<RestoreItem>, choices: Map<String,RestoreChoice>) =
        items.count { it.state == RestoreState.New || (choices[it.id] ?: RestoreChoice.Skip) != RestoreChoice.Skip }

    fun done(outcome: RestoreOutcome, items: List<RestoreItem>, choices: Map<String,RestoreChoice>): String {
        val inTrash = items.count {
            when (it.state) {
                RestoreState.New -> it.trashedInBackup
                RestoreState.InTrash -> choices[it.id] == RestoreChoice.Replace
                RestoreState.InLibrary -> false
            }
        }
        return listOfNotNull(
            outcome.restored.takeIf { it > 0 }?.let { "Restored ${books(it)}." },
            outcome.moved.takeIf { it > 0 }?.let { "Moved ${books(it)} back from Trash." },
            inTrash.takeIf { it > 0 }?.let { "$it of them ${if (it == 1) "is" else "are"} in Trash." },
        ).joinToString(" ").ifEmpty { "Restored preferences." }
    }

    private fun books(n: Int) = "$n notebook${if (n == 1) "" else "s"}"
}

@Composable
internal fun RestoreDialog(app: AppState, plan: RestorePreview) {
    var choices by remember(plan) { mutableStateOf(emptyMap<String,RestoreChoice>()) }
    var byHand by remember(plan) { mutableStateOf(emptySet<String>()) }
    var preferences by remember(plan) { mutableStateOf(false) }
    var confirm by remember(plan) { mutableStateOf(false) }
    val reviewScroll = rememberScrollState()
    val visibleScroll = if (confirm) rememberScrollState() else reviewScroll
    val items = plan.items
    val replacing = items.filter { choices[it.id] == RestoreChoice.Replace }
    val total = RestoreText.changes(items, choices)
    fun cancel() {
        app.restorePreview = null
        plan.discard()
    }
    fun apply() {
        val chosen = choices.filterValues { it != RestoreChoice.Skip }
        app.restorePreview = null
        app.message = "Restoring…"
        app.launch {
            try {
                check(app.editor == null) { "Close the open notebook before restoring." }
                val outcome = app.onStore { plan.restore(this, chosen, preferences) }
                app.inkIndex.reset()
                if (preferences) app.reloadSettings()
                app.library.refresh()
                app.message = RestoreText.done(outcome, items, chosen)
            } finally { plan.discard() }
        }
    }
    LayerAlertDialog(
        onDismissRequest = { cancel() },
        title = {
            Text(if (!confirm) "Review backup" else "Replace ${replacing.size} notebook${if (replacing.size == 1) "" else "s"}?")
        },
        text = {
            Column(Modifier.verticalScroll(visibleScroll), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (confirm) {
                    Text("These copies on this device are overwritten with the backup version. Newer edits are lost and this cannot be undone.")
                    for (item in replacing) {
                        val place = if (item.state == RestoreState.InTrash) "Trash copy" else "Library"
                        Text("$place: ${RestoreText.name(item, items)}")
                    }
                } else {
                    Text(RestoreText.summary(items))
                    val select: (String, RestoreChoice) -> Unit = { id, choice ->
                        choices = choices + (id to choice)
                        byHand = byHand + id
                    }
                    ApplyToAll(items) { choices = RestoreText.applyToAll(items, choices, byHand, it) }
                    Matches(items, RestoreState.InTrash, "In Trash",
                        "These are in Trash on this device. Nothing changes unless you choose. A replaced copy stays in Trash.",
                        choices, select)
                    Matches(items, RestoreState.InLibrary, "Already in your library",
                        "Your copies stay as they are unless you choose to replace them.", choices, select)
                    val added = items.filter { it.state == RestoreState.New }
                    if (added.isNotEmpty()) {
                        Heading("Will be added")
                        for (item in added) {
                            Column {
                                Text(RestoreText.name(item, items) +
                                    if (item.trashedInBackup) " (goes to Trash, where it was when backed up)" else "")
                                Text(RestoreText.edited(item, ::formatDateTime), style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                    if (plan.settings.isNotEmpty()) {
                        FilterChip(preferences, { preferences = !preferences }, label = { Text("Restore settings, pens and colours") })
                        Text(RestoreText.preferences(plan.settings), style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        },
        confirmButton = {
            ConfirmButton(
                onClick = { if (replacing.isNotEmpty() && !confirm) confirm = true else apply() },
                enabled = total > 0 || preferences,
            ) { Text(if (confirm) "Replace and restore" else "Restore $total") }
        },
        dismissButton = {
            TextButton(onClick = { if (confirm) confirm = false else cancel() }) {
                Text(if (confirm) "Back to review" else "Cancel")
            }
        },
    )
}

@Composable
private fun Heading(text: String) =
    Text(text, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleSmall)

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ApplyToAll(items: List<RestoreItem>, apply: (RestoreChoice) -> Unit) {
    val actions = RestoreText.bulkChoices(items)
    if (actions.isEmpty()) return
    Heading(RestoreText.APPLY_ALL)
    Text("Notebooks you have already set yourself are not changed.", style = MaterialTheme.typography.bodySmall)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for ((choice, label) in actions) {
            OutlinedButton(
                onClick = { apply(choice) },
                modifier = Modifier.semantics { contentDescription = Words.say("${RestoreText.APPLY_ALL}: $label") },
            ) { Text(label) }
        }
    }
}

@Composable
private fun Matches(
    items: List<RestoreItem>, state: RestoreState, heading: String, explanation: String,
    choices: Map<String,RestoreChoice>, select: (String, RestoreChoice) -> Unit,
) {
    val group = items.filter { it.state == state }
    if (group.isEmpty()) return
    Heading(heading)
    Text(explanation, style = MaterialTheme.typography.bodySmall)
    for (item in group) {
        val name = RestoreText.name(item, items)
        Column(Modifier.fillMaxWidth()) {
            Text(name, style = MaterialTheme.typography.bodyLarge)
            if (item.localTitle != null && item.localTitle != item.title) {
                Text("Called \"${item.title}\" in the backup", style = MaterialTheme.typography.bodySmall)
            }
            Text(RestoreText.edited(item, ::formatDateTime), style = MaterialTheme.typography.bodySmall)
            RestoreText.newer(item)?.let { Text(it, style = MaterialTheme.typography.labelLarge) }
            for ((choice, label) in RestoreText.choices(item)) {
                val selected = (choices[item.id] ?: RestoreChoice.Skip) == choice
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 48.dp)
                        .selectable(selected, role = Role.RadioButton) { select(item.id, choice) }
                        .semantics { contentDescription = Words.say("$label: $name") },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RadioButton(selected, onClick = null)
                    Spacer(Modifier.width(8.dp))
                    Text(label)
                }
            }
        }
    }
}
