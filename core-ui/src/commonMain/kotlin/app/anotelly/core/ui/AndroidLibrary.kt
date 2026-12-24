package app.anotelly.core.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.anotelly.core.storage.LibraryFilter
import app.anotelly.core.ui.design.*
import app.anotelly.core.ui.shell.BarItem
import app.anotelly.core.ui.shell.ButtonName
import app.anotelly.core.ui.shell.IconItem
import app.anotelly.core.ui.shell.IconTiles

/*
 * The library on Android (docs/features/android-clean-ui.md): search and one menu, one row of places, the books, and
 * two buttons to start with.
 */

private const val BACKUP_STALE_MS = 7 * 86_400_000L

@Composable
internal fun AndroidShelfHeader(
    app: AppState, actions: PlatformActions, wide: Boolean, hasBooks: Boolean, place: String,
    search: @Composable (Modifier) -> Unit, openTimer: () -> Unit, openWeek: () -> Unit, openReviews: () -> Unit,
) {
    val c = Ds.colors
    Row(Modifier.fillMaxWidth().padding(top = DsSpace.sm, bottom = DsSpace.xs), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(DsSpace.xs)) {
        if (wide) Text(place, style = DsType.title, color = c.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).semantics { heading() })
        Column(if (wide) Modifier.width(320.dp) else Modifier.weight(1f)) { search(Modifier.fillMaxWidth()) }
        val focus = app.focus
        @Suppress("UNUSED_EXPRESSION") focus.now
        // A running timer stays in sight; a stopped one is in the menu.
        if (focus.active) DsButton("${if (focus.running) "" else "⏸ "}${PomodoroTimer.format(focus.remaining)}", openTimer, icon = DsIcon.Timer)
        // Trash asks in a dialog of its own, so it is made outside the menu that closes.
        TrashButton(app) { trash -> LibraryMore(app, actions, wide, hasBooks, trash, openTimer, openWeek, openReviews) }
    }
}

@Composable
private fun LibraryMore(
    app: AppState, actions: PlatformActions, wide: Boolean, hasBooks: Boolean, openTrash: () -> Unit,
    openTimer: () -> Unit, openWeek: () -> Unit, openReviews: () -> Unit,
) {
    val c = Ds.colors
    val shelf = app.shelf
    var open by remember { mutableStateOf(false) }
    var view by remember { mutableStateOf(false) }
    LaunchedEffect(app) { app.lastBackup = app.onStore { lastBackupTime() } }
    val last = app.lastBackup
    val stale = last == null || app.clock() - last > BACKUP_STALE_MS
    Box {
        Box(Modifier.semantics { if (stale) stateDescription = backupAge(last, app.clock()) }) {
            BarItem("More", "More", 52f, { view = false; open = true }) { DsIconImage(DsIcon.More, it, Modifier.size(24.dp)) }
            // A dot: the backup is missing or old, and the menu says which.
            if (stale) Box(Modifier.align(Alignment.TopEnd).padding(6.dp).size(8.dp).background(MaterialTheme.colorScheme.error, DsShape.full))
        }
        DropdownMenu(open, { open = false }) {
            fun tile(label: String, word: String, icon: DsIcon, stays: Boolean = false, run: () -> Unit) = IconItem(label, word, icon) { if (!stays) open = false; run() }
            @Composable fun choice(label: String, on: Boolean, run: () -> Unit) = DropdownMenuItem(
                text = { Text(label) }, onClick = { open = false; run() },
                leadingIcon = { if (on) DsIconImage(DsIcon.Check, c.accent, Modifier.size(20.dp)) else Spacer(Modifier.size(20.dp)) },
            )
            if (view) {
                for (s in ShelfSort.entries) choice(s.label, shelf.sort == s) { shelf.updateSort(s) }
                HorizontalDivider()
                for (v in ShelfView.entries) choice(v.label, shelf.view == v) { shelf.updateView(v) }
                if (shelf.view == ShelfView.Grid) {
                    HorizontalDivider()
                    for (z in CoverSize.entries) choice("${z.label} covers", shelf.size == z) { shelf.updateSize(z) }
                    choice("Titles on covers", shelf.names) { shelf.updateNames(!shelf.names) }
                }
            } else {
                // Pictures with names. A wide window has Trash and Settings in its side bar.
                Box(Modifier.width(264.dp).padding(horizontal = DsSpace.xs)) {
                    IconTiles(listOfNotNull(
                        if (hasBooks && !shelf.selecting) tile("Select", "Select", DsIcon.Tick) { shelf.startSelecting() } else null,
                        tile("Sort and view", "Sort", DsIcon.Sort, stays = true) { view = true },
                        tile("Ready to review", "Review", DsIcon.Cards, run = openReviews),
                        tile("Your week", "Week", DsIcon.Graph, run = openWeek),
                        tile("Study plan", "Plan", DsIcon.Calendar) { app.study.open = true },
                        tile("Study timer", "Timer", DsIcon.Timer, run = openTimer),
                        if (wide) actions.importPdf?.let { tile("Import PDF", "PDF", DsIcon.Page, run = it) } else null,
                        if (wide) null else tile("Trash", "Trash", DsIcon.Delete, run = openTrash),
                        if (wide) null else tile("Settings", "Settings", DsIcon.Settings) { app.openSettings() },
                    ), 4)
                }
                // A warning is said in words.
                if (stale && !wide) DropdownMenuItem(
                    text = { Text(backupAge(last, app.clock()), color = MaterialTheme.colorScheme.error) }, onClick = { open = false; app.openSafety() },
                    leadingIcon = { DsIconImage(DsIcon.Shield, MaterialTheme.colorScheme.error, Modifier.size(20.dp)) },
                )
            }
        }
    }
}

/** One row of places: all, recent and favourites, then the folders and tags; in a folder, the way back and what is in it. */
@Composable
internal fun AndroidShelfFilters(app: AppState, lib: LibraryState, calls: LibraryCalls, due: Int, openReviews: () -> Unit) {
    val f = lib.filter
    val current = (f as? LibraryFilter.InFolder)?.folderId
    @Composable fun folder(id: String, name: String) = DsChip(
        name, false, { lib.selectFilter(LibraryFilter.InFolder(id)) }, Modifier.takesBooks(app, id) { lib.moveAll(it, id) }, leadingIcon = DsIcon.Folder, choice = false,
        iconTint = lib.folderColours[id]?.let { folderTint(it, Ds.colors.dark) } ?: Hue.of(id).tile,
    )
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(bottom = DsSpace.sm),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(DsSpace.xs),
    ) {
        if (current != null) {
            DsChip("All", false, { lib.selectFilter(LibraryFilter.All) }, checkMark = false)
            for (pf in lib.path(current)) {
                DsIconImage(DsIcon.Forward, Ds.colors.onSurfaceMuted, Modifier.size(16.dp))
                val here = pf.id == current
                DsChip(if (here) "${pf.name}  ⋯" else pf.name, here, { if (here) calls.folderMenu(pf) else lib.selectFilter(LibraryFilter.InFolder(pf.id)) }, checkMark = false)
            }
            for (child in lib.childFolders(current)) folder(child.id, child.name)
            NewFolder("+ Subfolder", "Subfolder", calls.newFolder)
        } else {
            if (due > 0) DsChip("$due due", false, openReviews, leadingIcon = DsIcon.Cards, choice = false)
            Place("All", "All", DsIcon.Library, f == LibraryFilter.All) { lib.selectFilter(LibraryFilter.All) }
            Place("Recent", "Recent", DsIcon.History, f == LibraryFilter.Recent) { lib.selectFilter(LibraryFilter.Recent) }
            Place("Favourites", "Favourites", DsIcon.Star, f == LibraryFilter.Favorites) { lib.selectFilter(LibraryFilter.Favorites) }
            if (lib.folders.isNotEmpty()) Place("No folder", "No folder", DsIcon.Page, f == LibraryFilter.Unfiled) { lib.selectFilter(LibraryFilter.Unfiled) }
            for (child in lib.childFolders(null)) folder(child.id, child.name)
            for (tag in lib.tags) {
                val on = (f as? LibraryFilter.Tagged)?.tag.equals(tag, ignoreCase = true)
                DsChip("#$tag", on, { lib.selectFilter(if (on) LibraryFilter.All else LibraryFilter.Tagged(tag)) }, checkMark = false)
            }
            NewFolder("+ Folder", "New folder", calls.newFolder)
        }
    }
}

@Composable
private fun Place(name: String, word: String, icon: DsIcon, on: Boolean, run: () -> Unit) =
    BarItem(name, word, 64f, run, on = on, select = DsSelect.Radio, role = Role.Tab) { DsIconImage(icon, it, Modifier.size(24.dp), solid = on) }

/** A folder with a small plus in it. */
@Composable
private fun NewFolder(name: String, word: String, run: () -> Unit) = BarItem(name, word, 68f, run) { ink ->
    Box(contentAlignment = Alignment.Center) {
        DsIconImage(DsIcon.Folder, ink, Modifier.size(24.dp))
        DsIconImage(DsIcon.Add, ink, Modifier.padding(top = 2.dp).size(12.dp))
    }
}

/** Import PDF, Quick note and New notebook, under the right thumb, each with its name. */
@Composable
internal fun AndroidStartButtons(actions: PlatformActions, calls: LibraryCalls, modifier: Modifier) {
    Row(modifier.padding(DsSpace.md), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(DsSpace.sm + 4.dp)) {
        actions.importPdf?.let { StartButton("Import PDF", "PDF", DsIcon.Page, main = false, it) }
        StartButton("Quick note", "Quick note", DsIcon.Pen, main = false, calls.quickNote)
        StartButton("New notebook", "New", DsIcon.Add, main = true, calls.new)
    }
}

@Composable
private fun StartButton(name: String, word: String, icon: DsIcon, main: Boolean, run: () -> Unit) {
    val c = Ds.colors
    val shape = DsShape.full
    DsTarget(
        name = name, onClick = run, modifier = Modifier.dsShadow(DsElevation.Floating, shape), shape = shape,
        visualHeight = 64.dp, visualMinWidth = 72.dp, touchHeight = 64.dp, touchWidth = 72.dp,
        look = { i -> if (main) DsLook(stateColor(c.accent, c.onAccent, i)) else DsLook(stateColor(c.surfaceRaised, c.onSurface, i), c.outline) },
    ) {
        val ink = if (main) c.onAccent else c.onSurface
        Column(Modifier.padding(horizontal = DsSpace.sm), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(2.dp)) {
            DsIconImage(icon, ink, Modifier.size(DsSize.iconBox))
            ButtonName(word, ink)
        }
    }
}
