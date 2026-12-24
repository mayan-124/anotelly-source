package app.anotelly.core.ui

import app.anotelly.core.ui.design.ConfirmButton
import app.anotelly.core.ui.design.FilterChip
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import app.anotelly.core.ui.design.Text
import app.anotelly.core.ui.design.Verbatim
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import app.anotelly.core.model.PageSize
import app.anotelly.core.model.Template
import app.anotelly.core.storage.Folder
import app.anotelly.core.ui.design.DsColorSwatch
import app.anotelly.core.storage.LibraryFilter
import app.anotelly.core.storage.NotebookSummary

enum class ExportFormat(val label: String, val detail: String) {
    Pdf("PDF", "Selected pages with vector ink. PDF backgrounds are included as images."),
    Png("PNG images", "One image per page, into a folder you choose."),
    Text("Text file", "Typed text and reviewed Beautify words only. Unconverted ink stays in the notebook."),
    Notebook("Notebook file (.anote)", "The full notebook with its edit history, for backup or another device."),
}

/** Platform hooks the shared UI can call. Each is optional; null hides the action. */
/** A choice that is only read when the app starts. */
class StartSwitch(val on: () -> Boolean, val set: (Boolean) -> Unit)

class PlatformActions(
    /** Drawing without the graphics card, where that saves memory (Windows). */
    val lightDrawing: StartSwitch? = null,
    val importPdf: (() -> Unit)? = null,
    val export: ((id: String, title: String, format: ExportFormat) -> Unit)? = null,
    val importNotebookFile: (() -> Unit)? = null,
    val backupAll: (() -> Unit)? = null,
    val output: OutputHandler? = null,
    val chooseBackupFolder: (() -> Unit)? = null,
    val scheduledBackup: ((app.anotelly.core.storage.NoteStore, String, Int) -> Unit)? = null,
    val restoreBackup: (() -> Unit)? = null,
    /** Reads the newest automatic backup as a restore would; blocks. Null when there is none. */
    val testBackup: ((app.anotelly.core.storage.NoteStore, String) -> app.anotelly.core.storage.BackupTest?)? = null,
    /**
     * Lets the user pick an image (PNG, JPEG) or a PDF (its first page is rendered) and hands it
     * back sized for a page. Used for custom paper and image elements.
     */
    val pickImage: ((onPicked: (PickedImage) -> Unit) -> Unit)? = null,
)

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun LibraryScreen(app: AppState, actions: PlatformActions, extraTopBar: @Composable () -> Unit = {}) {
    val lib = app.library
    LaunchedEffect(Unit) { lib.refresh() }
    LaunchedEffect(lib) { lib.loadFolderColours() }
    BackupSchedule(app, actions)

    var showNew by remember { mutableStateOf(false) }
    var showNewFolder by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf<NotebookSummary?>(null) }
    var moving by remember { mutableStateOf<Set<String>?>(null) }
    var covering by remember { mutableStateOf<NotebookSummary?>(null) }
    var taggingAll by remember { mutableStateOf<Set<String>?>(null) }
    var folderMenu by remember { mutableStateOf<Folder?>(null) }
    var renamingFolder by remember { mutableStateOf<Folder?>(null) }
    var exporting by remember { mutableStateOf<NotebookSummary?>(null) }
    var tagging by remember { mutableStateOf<NotebookSummary?>(null) }
    var movingFolder by remember { mutableStateOf<Folder?>(null) }

    DeskSkin(app) {
    DeskLibrary(
        app, actions,
        LibraryCalls(
            new = { showNew = true }, newFolder = { showNewFolder = true }, folderMenu = { folderMenu = it },
            tags = { tagging = it }, rename = { renaming = it }, move = { moving = setOf(it.id) }, delete = { lib.trashAll(listOf(it.id)) },
            export = actions.export?.let { { nb: NotebookSummary -> exporting = nb } },
            quickNote = { lib.quickNote() }, cover = { covering = it }, duplicate = { lib.duplicateAll(listOf(it.id)) },
            moveAll = { moving = it }, tagAll = { taggingAll = it },
        ),
        extraTopBar,
    )
    VaultDialogs(app)
    SyncWhileHere(app)
    StudyPlanWindow(app)

    if (showNew || showNewFolder || renaming != null || moving != null || covering != null || taggingAll != null || folderMenu != null ||
        renamingFolder != null || exporting != null || tagging != null || movingFolder != null) CountsAsDialog(app)
    if (showNew) {
        NewNotebookDialog(
            settings = app.settings, defaultTemplate = app.settings.defaultTemplate,
            defaultPageSize = app.settings.defaultPageSize,
            onDismiss = { showNew = false },
            onCreate = { title, template, size, paper, cover ->
                showNew = false
                lib.createNotebook(title, template, size, paper, cover)
            },
        )
    }
    exporting?.let { nb ->
        val ex = actions.export
        if (ex != null) ExportDialog(nb.title, onDismiss = { exporting = null }, pageCount = nb.pageCount,
            output = actions.output, notebookId = nb.id) { f, _, pages ->
            exporting = null
            app.launch {
                app.exportStateOverride = null
                if (pages != null && f != ExportFormat.Notebook) {
                    app.exportStateOverride = app.onStore { load(nb.id).state.exportPages(pages) }
                }
                ex(nb.id, nb.title, f)
            }
        }
    }
    tagging?.let { nb ->
        TextInputDialog("Tags for \"${nb.title}\"", "Tags, separated by commas", nb.tags.joinToString(", "), "Save", onDismiss = { tagging = null }, allowEmpty = true) {
            tagging = null
            lib.setTags(nb.id, it.split(',', '#').map { t -> t.trim() }.filter { t -> t.isNotEmpty() })
        }
    }
    movingFolder?.let { f ->
        AlertDialog(
            onDismissRequest = { movingFolder = null },
            title = { Text("Move folder \"${f.name}\"") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    val choices = listOf<Pair<String?, String>>(null to "Top level") +
                        lib.folders.filter { it.id != f.id && lib.path(it.id).none { p -> p.id == f.id } }
                            .map { it.id to lib.path(it.id).joinToString(" › ") { p -> p.name } }.sortedBy { it.second.lowercase() }
                    for ((id, name) in choices) {
                        TextButton(onClick = { movingFolder = null; lib.moveFolder(f.id, id) }, enabled = f.parentId != id) { Text(name) }
                    }
                }
            },
            confirmButton = {},
            dismissButton = { TextButton(onClick = { movingFolder = null }) { Text("Cancel") } },
        )
    }
    if (showNewFolder) {
        TextInputDialog("New folder", "Folder name", "", "Create", onDismiss = { showNewFolder = false }) {
            showNewFolder = false
            lib.createFolder(it)
        }
    }
    renaming?.let { nb ->
        TextInputDialog("Rename notebook", "Title", nb.title, "Rename", onDismiss = { renaming = null }) {
            renaming = null
            lib.rename(nb.id, it)
        }
    }
    renamingFolder?.let { f ->
        TextInputDialog("Rename folder", "Name", f.name, "Rename", onDismiss = { renamingFolder = null }) {
            renamingFolder = null
            lib.renameFolder(f.id, it)
        }
    }
    moving?.let { ids ->
        val books = lib.notebooks.filter { it.id in ids }
        val places = books.map { it.folderId }.distinct()
        MoveDialog(
            lib, if (books.size == 1) "Move \"${books[0].title}\"" else "Move ${ids.size} notebooks",
            current = if (places.size == 1) places[0] else NO_PLACE, onDismiss = { moving = null },
        ) { folder -> moving = null; app.shelf.stopSelecting(); lib.moveAll(ids, folder) }
    }
    covering?.let { nb -> CoverDialog(nb, { covering = null }) { look -> covering = null; lib.setCover(nb.id, look) } }
    taggingAll?.let { ids ->
        TextInputDialog("Add tags to ${ids.size} notebooks", "Tags, separated by commas", "", "Add", onDismiss = { taggingAll = null }) {
            taggingAll = null
            app.shelf.stopSelecting()
            lib.tagAll(ids, it.split(',', '#').map { t -> t.trim() }.filter { t -> t.isNotEmpty() })
        }
    }
    folderMenu?.let { f ->
        AlertDialog(
            onDismissRequest = { folderMenu = null },
            title = { Verbatim(f.name) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("Colour", style = MaterialTheme.typography.labelLarge)
                    androidx.compose.foundation.layout.FlowRow {
                        for ((name, rgb) in COVER_COLOURS) DsColorSwatch(0xFF000000.toInt() or rgb, lib.folderColours[f.id] == rgb,
                            { lib.setFolderColour(f.id, rgb.takeIf { lib.folderColours[f.id] != rgb }) }, name = "$name folder")
                    }
                    Text("Deleting a folder keeps its notebooks and subfolders; they move up one level.")
                }
            },
            confirmButton = {
                Row {
                    TextButton(onClick = { folderMenu = null; renamingFolder = f }) { Text("Rename") }
                    TextButton(onClick = { folderMenu = null; movingFolder = f }) { Text("Move") }
                    TextButton(onClick = { folderMenu = null; lib.deleteFolder(f.id) }) {
                        Text("Delete folder", color = MaterialTheme.colorScheme.error)
                    }
                }
            },
            dismissButton = { TextButton(onClick = { folderMenu = null }) { Text("Close") } },
        )
    }
    }
}

/** Loads the saved first-page thumbnail for a notebook's cover inset. */
val LocalCoverLoader = androidx.compose.runtime.staticCompositionLocalOf<(@Composable (String, Long, Modifier) -> Unit)?> { null }

/** Keep a wide first page visible inside the tall cover mat; portraits retain their top crop. */
@Composable
fun NotebookCoverThumbnail(image: ImageBitmap, modifier: Modifier = Modifier) {
    val landscape = image.width > image.height
    Image(
        image, contentDescription = null, modifier = modifier,
        contentScale = if (landscape) ContentScale.Fit else ContentScale.Crop,
        alignment = if (landscape) Alignment.Center else Alignment.TopCenter,
    )
}

/** What a new notebook starts as, with the book and its first page drawn as they will look. */
@Composable
fun NewNotebookDialog(
    onDismiss: () -> Unit,
    onCreate: (title: String, template: Template, size: PageSize, paper: Int?, cover: app.anotelly.core.model.CoverLook?) -> Unit,
    defaultTemplate: Template = Template.Lined,
    defaultPageSize: PageSize = PageSize.A4,
    /** For the colour picker (saved and recent colours); without it only the ready paper colours are offered. */
    settings: AppSettings? = null,
) {
    var title by remember { mutableStateOf("") }
    var template by remember { mutableStateOf(defaultTemplate) }
    var size by remember { mutableStateOf(defaultPageSize) }
    var paper by remember { mutableStateOf<Int?>(null) }
    // A different cover each time, and the one shown is the one the notebook gets.
    var look by remember { mutableStateOf(defaultLook(kotlin.random.Random.nextInt().toString())) }
    var board by remember { mutableStateOf(false) }
    val boards = listOf(Template.Dotted, Template.Grid, Template.Blank)
    val book = NotebookSummary("new", title.ifBlank { "Untitled" }, null, 0, 0, 1)
    LayerAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("New notebook") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                app.anotelly.core.ui.design.DsSegmented(listOf("Pages", "Whiteboard"), if (board) 1 else 0, { board = it == 1; if (board && template !in boards) template = Template.Dotted }, fill = true)
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    androidx.compose.runtime.CompositionLocalProvider(LocalCoverLoader provides { _, _, m -> PagePreview(template, paper, if (board) PageSize(420f, 560f) else size, m) }) {
                        NotebookCover(book, look, names = false, modifier = Modifier.width(104.dp).height(140.dp))
                    }
                    OutlinedTextField(title, { title = it }, modifier = Modifier.weight(1f).leavesWithKeyboard(), label = { Text("Title") }, singleLine = true)
                }
                Text("Paper", style = MaterialTheme.typography.labelLarge)
                if (board) Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (t in boards) app.anotelly.core.ui.design.DsChip(t.label, template == t, { template = t }, checkMark = false)
                } else TemplatePicker(template, paper) { template = it }
                app.anotelly.core.ui.shell.PaperColourRow(paper, settings) { paper = it }
                Text("Cover", style = MaterialTheme.typography.labelLarge)
                CoverPicker(look) { look = it }
                if (board) Text("One large sheet without page edges. It grows as you fill it.", style = MaterialTheme.typography.bodySmall)
                else {
                    Text("Page size", style = MaterialTheme.typography.labelLarge)
                    PageSizePicker(size) { size = it }
                }
            }
        },
        confirmButton = {
            ConfirmButton(onClick = { onCreate(title.ifBlank { "Untitled" }, template, if (board) PageSize(app.anotelly.core.model.Board.WIDTH, app.anotelly.core.model.Board.HEIGHT) else size, paper, look) }) { Text("Create") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** An empty page of [template] on its paper, scaled to the width it is given. */
@Composable
internal fun PagePreview(template: Template, paper: Int?, size: PageSize, modifier: Modifier) {
    val colours = LocalPaperColors.current.forPage(app.anotelly.core.model.PageInfo("p", template, size.width, size.height, paper = paper))
    androidx.compose.foundation.Canvas(modifier) {
        drawRect(colours.paper)
        drawTemplate(template, size.width, size.height, 0f, 0f, this.size.width / size.width, colours)
    }
}

/** Every built-in paper, a row for each kind. */
@Composable
fun TemplatePicker(selected: Template, tint: Int? = null, onSelect: (Template) -> Unit) {
    if (selected == Template.Meeting) Text("Title and date at the top, attendees below, notes in the middle and actions at the bottom.")
    val paper = LocalPaperColors.current.forPage(app.anotelly.core.model.PageInfo("p", selected, 1f, 1f, paper = tint))
    var group by remember { mutableStateOf(Template.groups.indexOfFirst { selected in it.second }.coerceAtLeast(0)) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
            Template.groups.forEachIndexed { i, (name, _) -> app.anotelly.core.ui.design.DsChip(name, group == i, { group = i }, checkMark = false) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
            for (t in Template.groups[group].second) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Surface(
                        modifier = Modifier.width(52.dp).height(68.dp).clickable { onSelect(t) },
                        shape = RoundedCornerShape(4.dp),
                        color = paper.paper,
                        border = androidx.compose.foundation.BorderStroke(
                            if (t == selected) 2.dp else 1.dp,
                            if (t == selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                        ),
                    ) {
                        androidx.compose.foundation.Canvas(Modifier.fillMaxSize()) {
                            drawPaperTemplatePreview(t, paper, patternHeight = 160f)
                        }
                    }
                    Text(t.label, style = MaterialTheme.typography.labelSmall)
                }
            }
        }
    }
}

@Composable
fun ExportDialog(
    title: String,
    onDismiss: () -> Unit,
    /** Offer to convert handwriting to typeset text in the export (PDF and PNG). */
    canConvert: Boolean = false,
    pageCount: Int? = null,
    output: OutputHandler? = null, notebookId: String = "",
    onChoose: (ExportFormat, convert: Boolean, pages: Set<Int>?) -> Unit,
) {
    var convert by remember { mutableStateOf(false) }
    var range by remember { mutableStateOf("") }
    val pages = if (range.isBlank() || pageCount == null) null else pageSelection(range, pageCount)
    val invalid = range.isNotBlank() && pages == null
    LayerAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Export \"$title\"") },
        text = {
            Column(Modifier.verticalScroll(androidx.compose.foundation.rememberScrollState()), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (pageCount != null) {
                    androidx.compose.material3.OutlinedTextField(range, { range = it }, singleLine = true,
                        label = { Text("Pages (1-3, 5) · blank for all") }, isError = invalid)
                    if (invalid) Text("Enter pages from 1 to $pageCount. Notebook files always include all pages.")
                }
                for (f in ExportFormat.entries) {
                    Column(Modifier.fillMaxWidth().clickable(enabled = !invalid || f == ExportFormat.Notebook) { onChoose(f, convert && f in listOf(ExportFormat.Pdf, ExportFormat.Png), pages) }.padding(vertical = 8.dp)) {
                        Text(f.label, style = MaterialTheme.typography.titleSmall)
                        Text(f.detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                OutputChoices(output, notebookId, pages, !invalid, onDismiss)
                if (canConvert) {
                    FilterChip(convert, { convert = !convert }, label = { Text("Convert handwriting to text (PDF and PNG)") })
                    Text(
                        "Reads your handwriting like Beautify and typesets it in the export. Your notebook is not changed. Numbers, drawings and anything unclear stay as ink.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
fun TextInputDialog(
    title: String,
    label: String,
    initial: String,
    confirm: String,
    onDismiss: () -> Unit,
    allowEmpty: Boolean = false,
    onConfirm: (String) -> Unit,
) {
    var text by remember { mutableStateOf(initial) }
    LayerAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { OutlinedTextField(text, { text = it }, modifier = Modifier.leavesWithKeyboard(), label = { Text(label) }, singleLine = true) },
        confirmButton = { ConfirmButton(onClick = { onConfirm(text) }, enabled = allowEmpty || text.isNotBlank()) { Text(confirm) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
internal fun OutputChoices(output: OutputHandler?, id: String, pages: Set<Int>?, valid: Boolean, close: () -> Unit) {
    if (output == null) return
    Text("Print or share selected pages as written. Typed text omits unconverted ink.",
        style = MaterialTheme.typography.bodySmall)
    for (action in OutputAction.entries) {
        TextButton(enabled = valid, onClick = { close(); output(id, action, pages) }) { Text(action.label) }
    }
}
