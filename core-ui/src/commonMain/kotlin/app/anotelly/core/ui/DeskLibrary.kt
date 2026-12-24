package app.anotelly.core.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import app.anotelly.core.ui.design.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.anotelly.core.storage.LibraryFilter
import app.anotelly.core.storage.NotebookSummary
import app.anotelly.core.ui.design.*
import app.anotelly.core.ui.shell.StudyTimer

/*
 * The Desk library (docs/features/desk-shell.md 14.2).
 */

/**
 * Colours the screen with the Desk's tokens to match the writing screen.
 */
@Composable
internal fun DeskSkin(app: AppState, content: @Composable () -> Unit) {
    val colors = deskTokens(Ds.colors.dark).colors
    val finger = !app.pointerName.equals("Mouse", ignoreCase = true)
    CompositionLocalProvider(LocalDsColors provides colors, LocalFingerSized provides (finger || LocalFingerSized.current)) {
        MaterialTheme(colorScheme = androidx.compose.runtime.remember(colors) { materialSchemeFor(colors) }) { CompositionLocalProvider(androidx.compose.material3.LocalContentColor provides colors.onSurface, content = content) }
    }
}

/** What a notebook on the shelf can ask for. */
internal class LibraryCalls(
    val new: () -> Unit,
    val newFolder: () -> Unit,
    val folderMenu: (app.anotelly.core.storage.Folder) -> Unit,
    val tags: (NotebookSummary) -> Unit,
    val rename: (NotebookSummary) -> Unit,
    val move: (NotebookSummary) -> Unit,
    val delete: (NotebookSummary) -> Unit,
    val export: ((NotebookSummary) -> Unit)?,
    val quickNote: () -> Unit = {},
    val cover: (NotebookSummary) -> Unit = {},
    val duplicate: (NotebookSummary) -> Unit = {},
    val moveAll: (Set<String>) -> Unit = {},
    val tagAll: (Set<String>) -> Unit = {},
)

/** From this width the places (folders, tags, favourites) stand in a sidebar; below it they are chips over the books. */
internal const val SIDEBAR_FROM = 900f
private val SIDEBAR = 248.dp
internal fun recentBook(books: List<NotebookSummary>) = books.filter { it.openedAt > 0 }.maxByOrNull { it.openedAt }

internal enum class ShelfSort(val label: String) {
    Default("Default"), Edited("Last edited"), Opened("Last opened"), Title("Title");

    fun order(books: List<NotebookSummary>) = when (this) {
        Default -> books
        Edited -> books.sortedWith(compareByDescending<NotebookSummary> { it.modifiedAt }.thenBy { it.id })
        Opened -> books.sortedWith(compareByDescending<NotebookSummary> { it.openedAt }.thenBy { it.id })
        Title -> books.sortedWith(compareBy<NotebookSummary> { it.title.lowercase() }.thenBy { it.id })
    }
}

/** From this width a row of the list view has columns for the folder, pages and date. */
private val LIST_COLUMNS = 620.dp

/**
 * The library (docs/features/home-shelf.md): one scrolling grid whose first item is everything above the books, so a small
 * window gives its height to the shelf. The grid stays while the library reloads, so its place is kept.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun DeskLibrary(app: AppState, actions: PlatformActions, calls: LibraryCalls, extraTopBar: @Composable () -> Unit) {
    val lib = app.library
    val shelf = app.shelf
    val c = Ds.colors
    var searchText by remember(lib) { mutableStateOf(lib.query) }
    val requested = searchText.trim()
    val pendingSearchText = requested != lib.query
    fun clearSearch() {
        searchText = ""
        if (lib.query.isNotBlank()) lib.search("")
    }
    var reviews by remember { mutableStateOf(false) }
    var week by remember { mutableStateOf(false) }
    var timerOpen by remember { mutableStateOf(false) }
    LaunchedEffect(app) { shelf.load() }
    if (reviews) DueBooks(app) { reviews = false }
    if (week) ActivityDialog(app) { week = false }
    if (timerOpen) LayerAlertDialog(
        onDismissRequest = { timerOpen = false },
        title = { Text("Study timer") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(DsSpace.sm + 4.dp)) {
                StudyTimer(app, onFocusMode = null)
            }
        },
        confirmButton = { TextButton(onClick = { timerOpen = false }) { Text("Close") } },
    )
    if (reviews || week || timerOpen) CountsAsDialog(app)

    val ordered = remember(lib.notebooks, shelf.sort) { shelf.sort.order(lib.notebooks) }
    LaunchedEffect(ordered) { shelf.keep(ordered.mapTo(HashSet()) { it.id }) }
    val grid = rememberLazyGridState()
    LaunchedEffect(lib.filter, lib.query.isBlank()) { if (grid.firstVisibleItemIndex > 0) grid.scrollToItem(0) }
    val searchFocus = remember { FocusRequester() }
    var wantSearch by remember { mutableStateOf(false) }
    // The header is an item of the grid: it has to be on screen before its field can take the focus.
    LaunchedEffect(wantSearch) { if (wantSearch) { grid.scrollToItem(0); withFrameNanos { }; runCatching { searchFocus.requestFocus() }; wantSearch = false } }
    val keys = rememberUpdatedState { k: ShelfKey ->
        when (k) {
            ShelfKey.New -> calls.new()
            ShelfKey.QuickNote -> calls.quickNote()
            ShelfKey.Search -> wantSearch = true
            ShelfKey.SelectAll -> shelf.select(ordered.map { it.id })
            ShelfKey.Delete -> if (shelf.selected.isNotEmpty()) shelf.selected.let { shelf.stopSelecting(); lib.trashAll(it) }
            ShelfKey.Escape -> if (shelf.selecting) shelf.stopSelecting() else if (searchText.isNotEmpty()) clearSearch() else return@rememberUpdatedState false
        }
        true
    }
    DisposableEffect(shelf) {
        shelf.onKey = { keys.value(it) }
        onDispose { shelf.onKey = null; shelf.stopSelecting() }
    }

    // Android: search and one menu above the books, two buttons below (docs/features/android-clean-ui.md).
    val android = LocalAndroidUi.current
    val due = if (android) rememberDueCards(app, lib.notebooks) else null
    BoxWithConstraints(Modifier.fillMaxSize().background(c.surface)) {
        val band = deskTokens(c.dark).band
        val wide = maxWidth.value >= SIDEBAR_FROM
        val home = requested.isBlank() && lib.query.isBlank() && lib.filter == LibraryFilter.All
        val hasBooks = ordered.isNotEmpty() && lib.loadPhase != LibraryLoadPhase.Loading && lib.loadPhase != LibraryLoadPhase.Error
        val list = shelf.view == ShelfView.List
        val insets = WindowInsets.systemBars.union(WindowInsets.displayCutout)
        val side = if (wide) DsSpace.lg else DsSpace.md
        val onText = { it: String -> if (it.isEmpty()) clearSearch() else searchText = it }
        Row(Modifier.fillMaxSize()) {
            if (wide) LibrarySidebar(app, actions, calls, insets, extraTopBar)
            // In a narrow window the strip behind the status bar is the band's too.
            Box(Modifier.weight(1f).fillMaxHeight().drawBehind { if (!wide && !android) drawRect(band.background, size = Size(size.width, insets.getTop(this).toFloat())) }
                .windowInsetsPadding(if (wide) insets.only(WindowInsetsSides.Vertical + WindowInsetsSides.End) else insets)) {
                LazyVerticalGrid(
                    state = grid,
                    columns = if (list) GridCells.Fixed(1) else GridCells.Adaptive(shelf.size.cell.dp),
                    modifier = Modifier.fillMaxSize(),
                    horizontalArrangement = Arrangement.spacedBy(if (list) 0.dp else DsSpace.md + 4.dp),
                    verticalArrangement = Arrangement.spacedBy(if (list) 0.dp else DsSpace.lg),
                    contentPadding = PaddingValues(start = side, end = side, bottom = if (shelf.selecting) 168.dp else if (wide) DsSpace.xl else 96.dp),
                ) {
                    item(key = "header", span = { GridItemSpan(maxLineSpan) }) {
                        Column(Modifier.fillMaxWidth()) {
                            if (android) {
                                AndroidShelfHeader(app, actions, wide, hasBooks, placeName(lib), { m -> LibrarySearch(lib, searchText, searchFocus, m, onText) }, { timerOpen = true }, { week = true }, { reviews = true })
                                if (home && hasBooks && !shelf.selecting) StudyToday(app)
                                if (!wide && requested.isBlank()) AndroidShelfFilters(app, lib, calls, due?.total ?: 0) { reviews = true }
                            } else {
                                ShelfHeader(app, wide, search = { m -> LibrarySearch(lib, searchText, searchFocus, m, onText) }) { timerOpen = true }
                                if (home && hasBooks && shelf.today && !shelf.selecting) {
                                    TodayRow(app, lib.notebooks, { reviews = true }, { week = true })
                                    StudyToday(app)
                                }
                                if (!wide && requested.isBlank()) ShelfFilters(app, lib, calls)
                                if (hasBooks) ShelfTools(app, if (requested.isBlank()) ordered.size else null)
                            }
                        }
                    }
                    if (pendingSearchText || !hasBooks) item(key = "status", span = { GridItemSpan(maxLineSpan) }) {
                        Box(Modifier.fillMaxWidth().padding(top = if (wide) DsSpace.xxl else 0.dp), contentAlignment = Alignment.Center) {
                            LibraryStatus(lib, requested, pendingSearchText, calls.new, ::clearSearch)
                        }
                    } else {
                        items(ordered, key = { it.id }) { nb ->
                            val folder = lib.folders.firstOrNull { it.id == nb.folderId }?.name
                            if (list) BookRow(app, nb, folder, calls) else Book(app, nb, folder, calls)
                        }
                        if (requested.isBlank() && !shelf.selecting && !list && !android) item(key = "new") { NewBook(calls.new) }
                    }
                }
                if (shelf.selecting) ShelfSelectBar(app, ordered, calls.moveAll, calls.tagAll, Modifier.align(Alignment.BottomCenter))
                else if (!wide) {
                    if (android) AndroidStartButtons(actions, calls, Modifier.align(Alignment.BottomEnd)) else StartBar(actions, calls, Modifier.align(Alignment.BottomCenter), extraTopBar)
                }
            }
        }
        DragGhost(app)
    }
}

/** The name of the place shown: a folder's, a tag's, or the list's. */
private fun placeName(lib: LibraryState): String = when (val f = lib.filter) {
    LibraryFilter.All -> "All notebooks"
    LibraryFilter.Recent -> "Recent"
    LibraryFilter.Favorites -> "Favourites"
    LibraryFilter.Unfiled -> "No folder"
    is LibraryFilter.InFolder -> lib.folders.firstOrNull { it.id == f.folderId }?.name ?: "Folder"
    is LibraryFilter.Tagged -> "#${f.tag}"
}

/** The wide window's sidebar: what you can start, then every place in the library, then Trash and Settings. */
@Composable
private fun LibrarySidebar(app: AppState, actions: PlatformActions, calls: LibraryCalls, insets: WindowInsets, extraTopBar: @Composable () -> Unit) {
    val c = Ds.colors
    val band = deskTokens(c.dark).band
    val lib = app.library
    val f = lib.filter
    val current = (f as? LibraryFilter.InFolder)?.folderId
    val open = if (current == null) emptyList() else lib.path(current).map { it.id }
    @Composable fun heading(text: String, add: (@Composable () -> Unit)? = null) = Row(
        Modifier.fillMaxWidth().padding(start = 12.dp, top = DsSpace.md).heightIn(min = 32.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text, style = DsType.caption, color = band.onSurfaceMuted, modifier = Modifier.weight(1f).semantics { heading() })
        add?.invoke()
    }
    @Composable fun folders(parent: String?, depth: Int) {
        for (child in lib.childFolders(parent)) {
            val here = child.id == current
            Row(verticalAlignment = Alignment.CenterVertically) {
                NavRow(
                    child.name, DsIcon.Folder, here, { lib.selectFilter(LibraryFilter.InFolder(child.id)) }, Modifier.weight(1f).takesBooks(app, child.id) { lib.moveAll(it, child.id) }, indent = (depth * 14).dp,
                    tile = lib.folderColours[child.id]?.let { folderTint(it, true) } ?: Hue.of(child.id).tile,
                )
                if (here) DsIconButton(DsIcon.More, { calls.folderMenu(child) }, name = "Folder options", iconSize = DsSize.iconChrome, shape = DsShape.full)
            }
            if (child.id in open) folders(child.id, depth + 1)
        }
    }
    Column(
        Modifier.background(band.background).windowInsetsPadding(insets.only(WindowInsetsSides.Vertical + WindowInsetsSides.Start)).width(SIDEBAR).fillMaxHeight()
            .padding(horizontal = 12.dp),
    ) {
        // Trash opens a dialog of its own, so it stays out of the band's colours; its row does not.
        OnBand { Row(Modifier.padding(start = 8.dp, top = DsSpace.md + 2.dp, bottom = DsSpace.md), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            // On white, so the blue book stands out from the band.
            Box(Modifier.size(36.dp).background(Color.White, DsShape.small), contentAlignment = Alignment.Center) { AppMark(Modifier.size(29.dp)) }
            Text("Anotelly", style = DsType.section, color = band.onSurface)
        } }
        OnBand { Box(Modifier.fillMaxWidth()) { WideButton("New notebook", DsIcon.Add, "Ctrl+N", calls.new) } }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(top = DsSpace.xs, bottom = DsSpace.sm)) { OnBand { Column {
            NavRow("Quick note", DsIcon.Pen, false, calls.quickNote, tile = Hue.Green.tile, shortcut = "Ctrl+Shift+N", place = false)
            actions.importPdf?.let { NavRow("Import PDF", DsIcon.Export, false, it, tile = Hue.Rose.tile, place = false) }
            NavRow("Study plan", DsIcon.Calendar, false, { app.study.open = true }, tile = Hue.Teal.tile, place = false)
            extraTopBar()
            heading("Library")
            NavRow("All", DsIcon.Library, f == LibraryFilter.All, { lib.selectFilter(LibraryFilter.All) }, tile = Hue.Blue.tile)
            NavRow("Recent", DsIcon.History, f == LibraryFilter.Recent, { lib.selectFilter(LibraryFilter.Recent) }, tile = Hue.Coral.tile)
            NavRow("Favourites", DsIcon.Star, f == LibraryFilter.Favorites, { lib.selectFilter(LibraryFilter.Favorites) }, Modifier.takesBooks(app, "favourites") { lib.favouriteAll(it, true) }, tile = Hue.Yellow.tile)
            NavRow("No folder", DsIcon.Page, f == LibraryFilter.Unfiled, { lib.selectFilter(LibraryFilter.Unfiled) }, Modifier.takesBooks(app, "unfiled") { lib.moveAll(it, null) }, tile = Hue.Grey.tile)
            heading("Folders") { DsIconButton(DsIcon.Add, calls.newFolder, name = if (current == null) "+ Folder" else "+ Subfolder", iconSize = DsSize.iconChrome, shape = DsShape.full) }
            folders(null, 0)
            if (lib.tags.isNotEmpty()) {
                heading("Tags")
                for (tag in lib.tags) {
                    val on = (f as? LibraryFilter.Tagged)?.tag.equals(tag, ignoreCase = true)
                    NavRow("#$tag", DsIcon.Bookmark, on, { lib.selectFilter(if (on) LibraryFilter.All else LibraryFilter.Tagged(tag)) }, tile = Hue.of(tag).tile)
                }
            }
        } } }
        Box(Modifier.fillMaxWidth().height(1.dp).background(band.outline))
        Column(Modifier.padding(vertical = DsSpace.sm)) {
            TrashButton(app) { show -> OnBand { NavRow("Trash", DsIcon.Delete, false, show, tile = Hue.Grey.tile, place = false) } }
            OnBand {
                NavRow("Settings", DsIcon.Settings, false, { app.openSettings() }, tile = Hue.Violet.tile, place = false)
                Box(Modifier.clip(DsShape.small).clickable(role = androidx.compose.ui.semantics.Role.Button) { app.openSafety() }.padding(horizontal = 12.dp, vertical = DsSpace.xs)) { BackupAge(app) }
            }
        }
    }
}

/** The sidebar's one filled button. */
@Composable
private fun WideButton(label: String, icon: DsIcon, shortcut: String, run: () -> Unit) {
    val c = Ds.colors
    DsTarget(
        name = label, onClick = run, fillWidth = true, shortcut = shortcut, shape = DsShape.small, visualHeight = 44.dp,
        look = { i -> DsLook(stateColor(c.accent, c.onAccent, i)) },
    ) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            DsIconImage(icon, c.onAccent, Modifier.size(DsSize.iconChrome))
            Text(label, style = DsType.bodyStrong, color = c.onAccent, maxLines = 1)
        }
    }
}

/** The app's logo, as a picture beside its name. */
@Composable
private fun AppMark(modifier: Modifier) = Canvas(modifier.clearAndSetSemantics {}) { drawAppMark(size.minDimension) }

/** The narrow window's way to start: a bar under the thumb. */
@Composable
private fun StartBar(actions: PlatformActions, calls: LibraryCalls, modifier: Modifier, extraTopBar: @Composable () -> Unit) {
    val c = Ds.colors
    val shape = RoundedCornerShape(DeskRadius.shelf)
    BoxWithConstraints(modifier.padding(DsSpace.sm)) {
        val tight = maxWidth < 372.dp * LocalDensity.current.fontScale.coerceAtLeast(1f)
        Row(
            Modifier.dsShadow(DsElevation.Sheet, shape).background(c.surfaceRaised, shape).border(1.dp, c.outline, shape).padding(horizontal = DsSpace.sm, vertical = DsSpace.xs),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(DsSpace.xs),
        ) {
            extraTopBar()
            actions.importPdf?.let { DsIconButton(DsIcon.Export, it, name = "Import PDF", iconSize = DsSize.iconChrome) }
            if (tight) DsIconButton(DsIcon.Pen, calls.quickNote, name = "Quick note", iconSize = DsSize.iconChrome)
            else DsButton("Quick note", calls.quickNote, kind = DsButtonKind.Quiet, icon = DsIcon.Pen)
            DsButton("New notebook", calls.new, kind = DsButtonKind.Primary, icon = DsIcon.Add)
        }
    }
}

/** Marks a dialog as open over the library while it is composed, so the library's keys leave it alone. */
@Composable
internal fun CountsAsDialog(app: AppState) = DisposableEffect(app) {
    app.shelf.dialogs++
    onDispose { app.shelf.dialogs-- }
}

/** Where you are, the search field, and in a narrow window the buttons the sidebar has otherwise. */
@Composable
private fun ShelfHeader(app: AppState, wide: Boolean, search: @Composable (Modifier) -> Unit, openTimer: () -> Unit) {
    val c = Ds.colors
    @Composable fun title(modifier: Modifier) = Text(
        placeName(app.library), style = if (wide) DsType.display else DsType.title, color = Ds.colors.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis,
        modifier = modifier.semantics { heading() },
    )
    @Composable fun round(icon: DsIcon, name: String, run: () -> Unit) = DsIconButton(icon, run, name = name, iconSize = DsSize.iconChrome, shape = DsShape.full)
    @Composable fun timer() {
        val f = app.focus
        @Suppress("UNUSED_EXPRESSION") f.now
        if (f.active) DsButton("${if (f.running) "" else "⏸ "}${PomodoroTimer.format(f.remaining)}", openTimer, icon = DsIcon.Timer)
        else round(DsIcon.Timer, "Focus", openTimer)
    }
    if (wide) Row(
        Modifier.fillMaxWidth().padding(top = DsSpace.md, bottom = DsSpace.sm), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(DsSpace.sm),
    ) {
        title(Modifier.weight(1f))
        Column(Modifier.width(320.dp)) { search(Modifier.fillMaxWidth()) }
        timer()
    } else {
        val band = deskTokens(c.dark).band
        val reach = with(LocalDensity.current) { DsSpace.md.toPx() + 2f }
        Column(Modifier.fillMaxWidth().drawBehind { drawRect(band.background, Offset(-reach, 0f), Size(size.width + 2 * reach, size.height)) }.padding(bottom = DsSpace.sm)) {
            Row(Modifier.fillMaxWidth().padding(top = DsSpace.sm), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) { OnBand { Column { title(Modifier); BackupAge(app) } } }
                OnBand { timer() }
                TrashButton(app) { open -> OnBand { round(DsIcon.Delete, "Trash", open) } }
                OnBand { round(DsIcon.Settings, "Settings") { app.openSettings() } }
            }
            OnBand { Column { search(Modifier.fillMaxWidth()) } }
        }
        Spacer(Modifier.height(DsSpace.xs))
    }
}

/** How many books there are, then Sort, View and Select, just above the books they act on. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ShelfTools(app: AppState, count: Int?) {
    val shelf = app.shelf
    var sorting by remember { mutableStateOf(false) }
    var viewing by remember { mutableStateOf(false) }
    FlowRow(Modifier.fillMaxWidth().padding(top = DsSpace.sm, bottom = DsSpace.xs), itemVerticalAlignment = Alignment.CenterVertically) {
        Text(when (count) { null -> ""; 1 -> "1 notebook"; else -> "$count notebooks" }, style = DsType.body, color = Ds.colors.onSurfaceMuted, modifier = Modifier.weight(1f), maxLines = 1)
        Box {
            ToolIcon("Sort · ${shelf.sort.label}", DsIcon.Sort, shelf.sort != ShelfSort.Default) { sorting = true }
            DropdownMenu(sorting, { sorting = false }) {
                for (choice in ShelfSort.entries) MenuChoice(choice.label, shelf.sort == choice) { shelf.updateSort(choice); sorting = false }
            }
        }
        Box {
            ToolIcon("View", if (shelf.view == ShelfView.Grid) DsIcon.Grid else DsIcon.Menu, false) { viewing = true }
            DropdownMenu(viewing, { viewing = false }) {
                for (v in ShelfView.entries) MenuChoice(v.label, shelf.view == v) { shelf.updateView(v); viewing = false }
                HorizontalDivider()
                if (shelf.view == ShelfView.Grid) {
                    for (z in CoverSize.entries) MenuChoice("${z.label} covers", shelf.size == z) { shelf.updateSize(z); viewing = false }
                    MenuChoice("Titles on covers", shelf.names) { shelf.updateNames(!shelf.names); viewing = false }
                    HorizontalDivider()
                }
                MenuChoice("Show Today", shelf.today) { shelf.updateToday(!shelf.today); viewing = false }
                if (shelf.today) MenuChoice("Show streak", shelf.streak) { shelf.updateStreak(!shelf.streak); viewing = false }
            }
        }
        if (!shelf.selecting) ToolIcon("Select", DsIcon.Tick, false) { shelf.startSelecting() }
    }
}

/** A picture that opens a menu or a mode; tinted while its choice is not the usual one. */
@Composable
private fun ToolIcon(name: String, icon: DsIcon, on: Boolean, run: () -> Unit) = DsIconButton(icon, run, name = name, selected = on, toggle = false, iconSize = DsSize.iconChrome, shape = DsShape.full)

@Composable
private fun MenuChoice(label: String, on: Boolean, run: () -> Unit) = DropdownMenuItem(
    text = { Text(label) }, onClick = run,
    leadingIcon = { if (on) DsIconImage(DsIcon.Check, Ds.colors.accent, Modifier.size(20.dp)) else Spacer(Modifier.size(20.dp)) },
    modifier = Modifier.semantics { selected = on },
)

/** A search field, with Clear. */
@Composable
internal fun DeskSearchPill(text: String, onText: (String) -> Unit, label: String, modifier: Modifier = Modifier) {
    val c = Ds.colors
    BasicTextField(
        value = text, onValueChange = onText, singleLine = true,
        textStyle = DsType.body.copy(color = c.onSurface), cursorBrush = SolidColor(c.accent),
        modifier = modifier.leavesWithKeyboard().semantics { contentDescription = Words.say(label) },
        decorationBox = { inner ->
            Row(
                Modifier.fillMaxWidth().heightIn(min = DsSize.touch).background(c.surfaceSunken, DsShape.small).border(1.dp, c.outline, DsShape.small)
                    .padding(start = DsSpace.md, end = DsSpace.xs),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                DsIconImage(DsIcon.Search, c.onSurfaceMuted, Modifier.size(DsSize.iconChrome))
                Box(Modifier.weight(1f)) {
                    if (text.isEmpty()) Text(label, style = DsType.body, color = c.onSurfaceMuted, maxLines = 1)
                    inner()
                }
                if (text.isNotEmpty()) DsButton("Clear", { onText("") }, kind = DsButtonKind.Quiet)
            }
        },
    )
}

@Composable
private fun LibrarySearch(lib: LibraryState, text: String, focus: FocusRequester, modifier: Modifier, onText: (String) -> Unit) {
    val requested = text.trim()
    LaunchedEffect(requested) {
        kotlinx.coroutines.delay(150)
        if (requested != lib.query) lib.search(requested)
    }
    DeskSearchPill(text, onText, "Search titles and notes", modifier.padding(vertical = DsSpace.xs).focusRequester(focus))
    val phase = lib.loadPhase
    if (requested.isBlank() || requested != lib.query || !lib.loaded || lib.notebooks.isEmpty() ||
        phase == LibraryLoadPhase.Loading || phase == LibraryLoadPhase.Error) return
    val count = lib.notebooks.size
    val noun = if (count == 1) "match" else "matches"
    val label = when (phase) {
        LibraryLoadPhase.Searching -> "$count $noun so far. ${lib.searchStatus.ifBlank { "Searching notes." }}"
        LibraryLoadPhase.Partial -> "$count $noun. ${lib.searchStatus}"
        else -> "$count $noun in all folders"
    }
    Text(label, style = DsType.caption, color = Ds.colors.onSurfaceMuted, modifier = Modifier.padding(horizontal = DsSpace.sm)
        .semantics { if (phase != LibraryLoadPhase.Searching) liveRegion = LiveRegionMode.Polite })
}

@Composable
private fun LibraryStatus(lib: LibraryState, requested: String, pending: Boolean, createNotebook: () -> Unit, clearSearch: () -> Unit) {
    val phase = lib.loadPhase
    val showAll = { lib.selectFilter(LibraryFilter.All) }
    when {
        pending || phase == LibraryLoadPhase.Loading || phase == LibraryLoadPhase.Searching -> {
            if (requested.isNotBlank()) ShelfStatus(DsIcon.Search, "Searching notes", "Checking titles and notebook contents across all folders.", announce = true)
            else ShelfStatus(DsIcon.Timer, "Loading notebooks", "Getting your shelf ready.", announce = true)
        }
        phase == LibraryLoadPhase.Error -> ShelfStatus(DsIcon.Warning, "Couldn't load notebooks", "Try loading the library again.",
            action = "Try again", onAction = { lib.refresh() }, announce = true)
        requested.isNotBlank() && phase == LibraryLoadPhase.Partial -> ShelfStatus(DsIcon.Warning, "Search incomplete",
            "Some pages were unavailable. Try again or check language and power saving.", action = "Clear search", onAction = clearSearch, announce = true)
        requested.isNotBlank() -> ShelfStatus(DsIcon.Search, "No matches", "Try a different word or clear the search to return to your shelf.",
            action = "Clear search", onAction = clearSearch, announce = true)
        else -> when (val filter = lib.filter) {
            LibraryFilter.All -> ShelfStatus(DsIcon.Page, "Your shelf is empty", "Create a notebook to start writing, drawing, or studying.",
                action = "Create a notebook", onAction = createNotebook, artwork = true, second = "Try the sample notebook", onSecond = { lib.openSample() })
            LibraryFilter.Recent -> ShelfStatus(DsIcon.Timer, "No recent notebooks", "Notebooks you open will show up here.", action = "Show all notebooks", onAction = showAll)
            LibraryFilter.Favorites -> ShelfStatus(DsIcon.Star, "No favourites yet", "Open a notebook's menu to add it to your favourites.",
                action = "Show all notebooks", onAction = showAll)
            LibraryFilter.Unfiled -> ShelfStatus(DsIcon.Folder, "No notebooks without a folder", "Unfiled notebooks will show up here.",
                action = "Show all notebooks", onAction = showAll)
            is LibraryFilter.InFolder -> ShelfStatus(DsIcon.Folder, "This folder is empty", "Create a notebook here or move one from your library.",
                action = "Create a notebook", onAction = createNotebook)
            is LibraryFilter.Tagged -> ShelfStatus(DsIcon.Folder, "No notebooks with this tag", "Notebooks tagged \"${filter.tag}\" will show up here.",
                action = "Show all notebooks", onAction = showAll)
        }
    }
}

@Composable
private fun ShelfStatus(icon: DsIcon, title: String, message: String, action: String? = null, onAction: (() -> Unit)? = null,
                       artwork: Boolean = false, announce: Boolean = false, second: String? = null, onSecond: () -> Unit = {}) {
    val c = Ds.colors
    Column(
        Modifier.widthIn(max = 460.dp).fillMaxWidth().padding(horizontal = DsSpace.lg, vertical = DsSpace.md)
            .semantics { if (announce) liveRegion = LiveRegionMode.Polite },
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(DsSpace.sm),
    ) {
        if (artwork) ShelfIllustration()
        else Box(Modifier.size(56.dp).background(c.accentSoft, DsShape.full), contentAlignment = Alignment.Center) {
            DsIconImage(icon, c.onAccentSoft, Modifier.size(26.dp))
        }
        Text(title, Modifier.semantics { heading() }, style = DsType.section, color = c.onSurface, textAlign = TextAlign.Center)
        Text(message, style = DsType.body, color = c.onSurfaceMuted, textAlign = TextAlign.Center)
        if (action != null && onAction != null) DsButton(action, onAction, kind = DsButtonKind.Primary)
        if (second != null) DsButton(second, onSecond, kind = DsButtonKind.Quiet)
    }
}

/** Original decorative vector inspired by Anotelly's cloth shelf and notebook launcher mark. */
@Composable
private fun ShelfIllustration() {
    val c = Ds.colors
    Canvas(Modifier.size(112.dp, 76.dp).clearAndSetSemantics {}) {
        val factor = minOf(size.width / 112f, size.height / 76f)
        scale(factor, factor, Offset.Zero) {
            drawRoundRect(c.accentSoft, Offset(6f, 6f), Size(100f, 64f), CornerRadius(28f))
            drawRoundRect(c.surfaceRaised, Offset(54f, 12f), Size(32f, 48f), CornerRadius(5f))
            drawRoundRect(c.onAccentSoft, Offset(59f, 12f), Size(3f, 48f), CornerRadius(1.5f))
            drawRoundRect(c.accent, Offset(26f, 17f), Size(42f, 48f), CornerRadius(5f))
            drawRoundRect(c.onAccent, Offset(32f, 17f), Size(3f, 48f), CornerRadius(1.5f))
            drawRoundRect(c.onAccent, Offset(41f, 29f), Size(19f, 2f), CornerRadius(1f))
            drawRoundRect(c.onAccent, Offset(41f, 36f), Size(14f, 2f), CornerRadius(1f))
            drawPath(Path().apply {
                moveTo(53f, 51f)
                lineTo(60f, 51f)
                lineTo(60f, 65f)
                lineTo(56.5f, 62f)
                lineTo(53f, 65f)
                close()
            }, DeskArtColors.gold)
        }
    }
}

/** A folder colour that can be seen on the chip: lighter at night. */
internal fun folderTint(rgb: Int, dark: Boolean): Color = Color(0xFF000000.toInt() or rgb).let { if (dark) androidx.compose.ui.graphics.lerp(it, Color.White, 0.45f) else it }

/** All, Recent, Favourites, No folder and the tags; under them the folder path and subfolders. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ShelfFilters(app: AppState, lib: LibraryState, calls: LibraryCalls) {
    val f = lib.filter
    val current = (f as? LibraryFilter.InFolder)?.folderId
    @Composable fun row(content: @Composable RowScope.() -> Unit) = Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(DsSpace.sm), content = content,
    )
    @Composable fun builtInFilters() {
        DsChip("All", f == LibraryFilter.All, { lib.selectFilter(LibraryFilter.All) }, checkMark = false)
        DsChip("Recent", f == LibraryFilter.Recent, { lib.selectFilter(LibraryFilter.Recent) }, checkMark = false)
        DsChip("Favourites", f == LibraryFilter.Favorites, { lib.selectFilter(LibraryFilter.Favorites) }, leadingIcon = DsIcon.Star, checkMark = false)
        DsChip("No folder", f == LibraryFilter.Unfiled, { lib.selectFilter(LibraryFilter.Unfiled) }, checkMark = false)
    }
    @Composable fun tagFilters() {
        for (tag in lib.tags) {
            val sel = (f as? LibraryFilter.Tagged)?.tag.equals(tag, ignoreCase = true)
            DsChip("#$tag", sel, { lib.selectFilter(if (sel) LibraryFilter.All else LibraryFilter.Tagged(tag)) }, checkMark = false)
        }
    }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val oneRowWidth = 360.dp * LocalDensity.current.fontScale.coerceAtLeast(1f)
        if (maxWidth < oneRowWidth) {
            // Keep the four main filters visible; an arbitrary number of tags still scrolls.
            Column(Modifier.fillMaxWidth()) {
                FlowRow(
                    Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(DsSpace.sm),
                    verticalArrangement = Arrangement.spacedBy(DsSpace.xs),
                ) { builtInFilters() }
                if (lib.tags.isNotEmpty()) row { tagFilters() }
            }
        } else row {
            builtInFilters()
            tagFilters()
        }
    }
    row {
        if (current != null) {
            DsButton("Folders", { lib.selectFilter(LibraryFilter.All) }, kind = DsButtonKind.Quiet)
            for (pf in lib.path(current)) {
                DsIconImage(DsIcon.Forward, Ds.colors.onSurfaceMuted, Modifier.size(16.dp))
                val here = pf.id == current
                DsChip(
                    if (here) "${pf.name}  ⋯" else pf.name, here,
                    { if (here) calls.folderMenu(pf) else lib.selectFilter(LibraryFilter.InFolder(pf.id)) }, checkMark = false,
                )
            }
        }
        for (child in lib.childFolders(current)) DsChip(child.name, false, { lib.selectFilter(LibraryFilter.InFolder(child.id)) }, Modifier.takesBooks(app, child.id) { lib.moveAll(it, child.id) }, leadingIcon = DsIcon.Folder, choice = false,
            iconTint = lib.folderColours[child.id]?.let { folderTint(it, Ds.colors.dark) } ?: Hue.of(child.id).tile)
        DsButton(if (current == null) "+ Folder" else "+ Subfolder", calls.newFolder, kind = DsButtonKind.Quiet)
    }
}

/** Opens [nb], or ticks it while several are being selected. Holding it down starts selecting. */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
private fun Modifier.bookTouch(app: AppState, nb: NotebookSummary, named: Boolean): Modifier {
    val shelf = app.shelf
    val on = nb.id in shelf.selected
    return combinedClickable(
        onLongClickLabel = "Select", onLongClick = { if (shelf.selecting) shelf.toggle(nb.id) else shelf.startSelecting(nb.id) },
        onClick = { if (shelf.selecting) shelf.toggle(nb.id) else app.openNotebook(nb.id) },
    ).semantics {
        if (named) contentDescription = Words.say(if (shelf.selecting) "Select ${nb.title}" else "Open ${nb.title}")
        if (shelf.selecting) selected = on
    }
}

private fun pages(nb: NotebookSummary) = if (nb.pageCount == 1) "1 page" else "${nb.pageCount} pages"

/** Under a cover: how many pages, and when. The year only when it is another one; folder and tags are in the list view. */
private fun shortDetails(nb: NotebookSummary, locked: Boolean, now: Long): String = if (locked) Words.say("Locked") else
    Words.say(pages(nb)) + "  " + formatDate(nb.modifiedAt).removeSuffix(", " + formatDate(now).takeLast(4))

private fun bookDetails(nb: NotebookSummary, folderName: String?, locked: Boolean): String = if (locked) listOfNotNull(Words.say("Locked"), folderName).joinToString("  ") else
    // No-break spaces inside each part, so a line only ever ends between parts.
    (listOf(Words.say(pages(nb)), formatDate(nb.modifiedAt)) + listOfNotNull(folderName) + nb.tags.map { "#$it" }).joinToString("  ") { it.replace(' ', '\u00A0') }

/** A notebook: its cover, then its name and what is known about it. */
@Composable
private fun Book(app: AppState, nb: NotebookSummary, folderName: String?, calls: LibraryCalls) {
    val c = Ds.colors
    val shelf = app.shelf
    val on = nb.id in shelf.selected
    Column(Modifier.fillMaxWidth()) {
        NotebookCover(
            nb, lookOf(nb), shelf.names,
            locked = app.vault.isLocked(nb.id), modifier = Modifier.fillMaxWidth().aspectRatio(COVER_RATIO).then(if (on) Modifier.border(3.dp, c.accent, RoundedCornerShape(7.dp)) else Modifier).dragsToFolder(app, nb).bookTouch(app, nb, named = true),
        ) {
            if (shelf.selecting) SelectMark(on, Modifier.align(Alignment.TopEnd).padding(8.dp))
        }
        Row(Modifier.fillMaxWidth().padding(top = 10.dp), verticalAlignment = Alignment.Top) {
            Column(Modifier.weight(1f).bookTouch(app, nb, named = false).padding(vertical = DsSpace.xs)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(DsSpace.xs)) {
                    Verbatim(nb.title, Modifier.weight(1f, fill = false), style = DsType.bodyStrong, color = c.onSurface, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    if (nb.favorite) DsIconImage(DsIcon.StarFilled, Color(0xFFF4B400), Modifier.size(16.dp), description = "Favourite")
                }
                Verbatim(shortDetails(nb, app.vault.isLocked(nb.id), app.clock()), style = DsType.caption, color = c.onSurfaceMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (!shelf.selecting) BookMenu(app, nb, calls)
        }
    }
}

/** A notebook as one line of the list view; a wide one has columns. */
@Composable
private fun BookRow(app: AppState, nb: NotebookSummary, folderName: String?, calls: LibraryCalls) {
    val c = Ds.colors
    val shelf = app.shelf
    val on = nb.id in shelf.selected
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val columns = maxWidth >= LIST_COLUMNS
        @Composable fun cell(text: String, width: androidx.compose.ui.unit.Dp) =
            Text(text, style = DsType.body, color = c.onSurfaceMuted, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.width(width))
        Column {
            Row(
                Modifier.fillMaxWidth().clip(DsShape.small).background(if (on) c.accentSoft else Color.Transparent).dragsToFolder(app, nb).bookTouch(app, nb, named = true)
                    .padding(horizontal = DsSpace.sm, vertical = DsSpace.sm),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(DsSpace.md),
            ) {
                if (shelf.selecting) SelectMark(on)
                NotebookCover(nb, lookOf(nb), names = false, small = true, locked = app.vault.isLocked(nb.id), modifier = Modifier.height(48.dp).aspectRatio(COVER_RATIO))
                Column(Modifier.weight(1f)) {
                    Verbatim(nb.title, style = DsType.bodyStrong, color = c.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    val under = if (columns) nb.tags.joinToString("  ") { "#$it" } else bookDetails(nb, folderName, app.vault.isLocked(nb.id))
                    if (under.isNotEmpty()) Text(under, style = DsType.caption, color = c.onSurfaceMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                if (nb.favorite) DsIconImage(DsIcon.StarFilled, Color(0xFFF4B400), Modifier.size(18.dp), description = "Favourite")
                if (columns) { cell(folderName.orEmpty(), 120.dp); cell(if (app.vault.isLocked(nb.id)) "Locked" else pages(nb), 72.dp); cell(formatDate(nb.modifiedAt), 96.dp) }
                if (!shelf.selecting) BookMenu(app, nb, calls)
            }
            Box(Modifier.fillMaxWidth().height(1.dp).background(c.outline))
        }
    }
}

@Composable
private fun BookMenu(app: AppState, nb: NotebookSummary, calls: LibraryCalls) {
    var menu by remember { mutableStateOf(false) }
    Box {
        DsIconButton(DsIcon.More, { menu = true }, name = "More actions", iconSize = DsSize.iconChrome, shape = DsShape.full)
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
            @Composable fun row(label: String, danger: Boolean = false, run: () -> Unit) = DropdownMenuItem(
                text = { if (danger) Text(label, color = MaterialTheme.colorScheme.error) else Text(label) }, onClick = { menu = false; run() },
            )
            row("Rename") { calls.rename(nb) }
            row("Cover…") { calls.cover(nb) }
            row("Move to folder") { calls.move(nb) }
            row(if (nb.favorite) "Remove from favourites" else "Add to favourites") { app.library.setFavorite(nb.id, !nb.favorite) }
            val locked = app.vault.isLocked(nb.id)
            if (!locked) {
                row("Tags…") { calls.tags(nb) }
                row("Duplicate") { calls.duplicate(nb) }
                calls.export?.let { export -> row("Export…") { export(nb) } }
            }
            if (app.vault.engine != null) { if (locked) row("Remove the lock…") { app.vault.unlock(nb.id, nb.title) } else row("Lock…") { app.vault.lock(listOf(nb.id)) } }
            row("Delete", danger = true) { calls.delete(nb) }
        }
    }
}

/** An empty place after the last book, for the next one. */
@Composable
private fun NewBook(run: () -> Unit) {
    val c = Ds.colors
    val shape = RoundedCornerShape(topStart = 4.dp, bottomStart = 4.dp, topEnd = 10.dp, bottomEnd = 10.dp)
    Column(
        Modifier.fillMaxWidth().aspectRatio(COVER_RATIO).clip(shape).background(c.accentSoft).border(1.dp, c.accent.copy(alpha = 0.35f), shape)
            .clickable(onClick = run).semantics(mergeDescendants = true) { contentDescription = Words.say("Add a notebook") },
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
    ) {
        DsIconImage(DsIcon.Add, c.accent, Modifier.size(28.dp))
        Text("New", style = DsType.bodyStrong, color = c.accent)
    }
}

/** Every notebook with cards due. Start goes to the first; the end of each review offers the next (docs/features/study-flow.md). */
@Composable
private fun DueBooks(app: AppState, close: () -> Unit) {
    val due = rememberDueCards(app, app.library.notebooks)
    fun start(id: String) { app.openNotebook(id, reviewCards = true); close() }
    LayerAlertDialog(
        onDismissRequest = close,
        title = { Text("Ready to review · ${due?.total ?: 0} due") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(DsSpace.xs)) {
                if (due == null) Text("Checking cards…")
                else {
                    for ((book, n) in due.books) DsButton("${book.title} · $n due", { start(book.id) })
                    if (due.books.isEmpty() && due.unavailable == 0) {
                        Text("No cards due")
                        Text("Make a card in a notebook: open Study, choose Cards, then circle a question and its answer.", style = DsType.caption, color = Ds.colors.onSurfaceMuted)
                    }
                    if (due.unavailable > 0) Text("${due.unavailable} unavailable")
                }
            }
        },
        confirmButton = {
            val first = due?.books?.firstOrNull()
            if (first != null) TextButton(onClick = { start(first.first.id) }) { Text("Start") }
            else TextButton(onClick = close) { Text("Close") }
        },
        dismissButton = if (due?.books.isNullOrEmpty()) null else ({ TextButton(onClick = close) { Text("Close") } }),
    )
}
