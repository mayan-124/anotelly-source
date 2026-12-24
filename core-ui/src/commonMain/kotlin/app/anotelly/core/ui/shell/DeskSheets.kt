package app.anotelly.core.ui.shell

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LinearProgressIndicator
import app.anotelly.core.ui.design.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.anotelly.core.ui.*
import app.anotelly.core.ui.design.*
import kotlinx.coroutines.launch

/*
 * The Desk's More menu, Find bar and Share card (docs/features/desk-shell.md 13). Only the Desk draws these;
 * the other layouts keep theirs. They run the same actions and change the same state.
 */

/** The panel the Desk's cards share: the raised surface, the shelf's radius and the soft shadow. */
@Composable
internal fun Modifier.deskCard(shape: RoundedCornerShape = RoundedCornerShape(DeskRadius.shelf)): Modifier {
    val c = Ds.colors
    return dsShadow(DsElevation.Sheet, shape).background(c.surfaceRaised, shape).border(1.dp, c.outline, shape)
}

// ---- More ----

/** Below this window width the menu is one column. */
internal const val MORE_TWO_COLUMNS = 640f
private val MORE_WIDE = 600.dp
private val MORE_NARROW = 320.dp

@Composable
private fun GroupLabel(text: String) {
    // Android shows pictures: a line is enough between the groups.
    if (LocalAndroidUi.current) Box(Modifier.fillMaxWidth().padding(vertical = DsSpace.xs).height(1.dp).background(Ds.colors.outline))
    else Text(text, style = DsType.caption, color = Ds.colors.onSurfaceMuted, modifier = Modifier.padding(start = DsSpace.sm, top = DsSpace.sm, bottom = 2.dp))
}

/** More: Search actions on top, then the actions as pictures in groups. One column in a narrow window. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun DeskMoreMenu(
    ctx: ShellContext, acts: List<ShellAction>, desk: DeskLayout, windowWidth: Float, maxHeight: Dp,
    topBarOverflow: List<String>,
) {
    val c = Ds.colors
    val two = windowWidth >= MORE_TWO_COLUMNS
    val close = { ctx.shell.moreOpen = false }
    val search = acts.by("searchActions")
    val firstActionFocus = remember { FocusRequester() }
    val openedByKeyboard = ctx.shell.moreOpenedByKeyboard
    LaunchedEffect(openedByKeyboard) {
        if (openedByKeyboard) firstActionFocus.requestFocus()
    }
    Column(
        Modifier.width(if (two) MORE_WIDE else MORE_NARROW).heightIn(max = maxHeight).deskCard()
            .pointerInput(Unit) { detectTapGestures { } }
            .semantics { paneTitle = Words.say("More") }.arrowKeyFocus().verticalScroll(rememberScrollState()).padding(DsSpace.sm + 4.dp),
    ) {
        DsTarget(
            name = search.name, onClick = { close(); search.run() }, shortcut = search.shortcut, tooltip = false, fillWidth = true,
            modifier = Modifier.focusRequester(firstActionFocus),
            shape = DsShape.full, visualHeight = 44.dp, touchHeight = DsSize.touch,
            look = { i -> DsLook(stateColor(c.surfaceSunken, c.onSurface, i)) },
        ) {
            Row(Modifier.fillMaxWidth().padding(horizontal = DsSpace.md), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                DsIconImage(DsIcon.Search, c.onSurfaceMuted, Modifier.size(DsSize.iconChrome))
                Text("Search actions…", style = DsType.body, color = c.onSurfaceMuted, modifier = Modifier.weight(1f), maxLines = 1)
                if (LocalShowShortcuts.current) Text(search.shortcut.orEmpty(), style = DsType.caption, color = c.onSurfaceMuted)
            }
        }
        @Composable fun tiles(ids: List<String>) = IconTiles(ids.mapNotNull { id -> acts.firstOrNull { it.id == id } }.map { a -> a.tile { close(); a.run() } }, 4)
        if (topBarOverflow.isNotEmpty()) tiles(topBarOverflow)
        val finds = if (ctx.editor.canFind && "find" !in topBarOverflow) listOf("find") else emptyList()
        @Composable fun first() {
            GroupLabel("Page")
            tiles(listOf("addPage", "goToPage", "pageSetup", "bookmark", "contents") + finds)
            GroupLabel("View")
            tiles(listOf("focusMode") + (if (ctx.shell.dockAllowed && "sidePanel" !in topBarOverflow) listOf("sidePanel") else emptyList()) + listOf("split", "newTab"))
        }
        @Composable fun second() {
            GroupLabel("Study")
            tiles(listOf("flashcards", "recall", "timer", "record", "recordings", "atlas") + if (ctx.app.capture.encode != null) listOf("scan") else emptyList())
            GroupLabel("App")
            tiles(listOf("fill", "laser", "history", "lockBook", "arrangeTools", "tips", "settings"))
        }
        if (two) Row(horizontalArrangement = Arrangement.spacedBy(DsSpace.md)) {
            Column(Modifier.weight(1f)) { first() }
            Column(Modifier.weight(1f)) { second() }
        } else { first(); second() }
        // The floating bars have one place; only the shelf moves.
        if (!ctx.app.settings.floatingBar && !(LocalAndroidUi.current && ctx.app.settings.simpleBar)) CappedFontScale(1.1f) {
            DsSegmented(
                ShelfEdge.entries.map { it.label }, desk.edge.ordinal, { ctx.app.settings.updateShelfEdge(ShelfEdge.entries[it]) },
                fill = true, modifier = Modifier.padding(horizontal = DsSpace.sm, vertical = DsSpace.sm),
            )
        }
    }
}

// ---- Find in a PDF ----

/** One round button of the bar, on its disc. */
@Composable
private fun FindDisc(icon: DsIcon, name: String, shortcut: String?, enabled: Boolean, onClick: () -> Unit) {
    DeskDisc(DsSize.touch, deskTokens(Ds.colors.dark).barDisc) {
        DsIconButton(icon, onClick, name = name, shortcut = shortcut, enabled = enabled, iconSize = DsSize.iconChrome, shape = DsShape.full)
    }
}

private const val FIND_COMPACT_QUERY_WIDTH = 480f

/** Compact Find keeps the typed query separate from match status/navigation so both remain readable. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun DeskFindBar(layout: ShellLayout, ctx: ShellContext) {
    val c = Ds.colors
    val editor = ctx.editor
    val s = editor.pdfSearch
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    val oneRow = layout.widthDp >= 900f
    val compactQuery = layout.widthDp < FIND_COMPACT_QUERY_WIDTH
    val count = findCount(s)
    val hint = if (editor.pdfText == null) "Search notes" else "Search this PDF"
    val note = s.error ?: "This PDF looks like scanned pictures: it has no text to search.".takeIf { s.noText }

    @Composable fun options() {
        val compact = !LocalFingerSized.current
        DsChip("Match case", s.matchCase, { s.matchCase = !s.matchCase; s.search() }, compact = compact, checkMark = false)
        DsChip("Whole words", s.wholeWords, { s.wholeWords = !s.wholeWords; s.search() }, compact = compact, checkMark = false)
        DsChip("Contents", false, { editor.pdfPanel = PdfTab.Outline }, choice = false, compact = compact)
    }

    @Composable fun matchNavigation() {
        FindDisc(DsIcon.ArrowUp, "Previous match", "Shift+Enter", s.hasHits) { s.previous() }
        FindDisc(DsIcon.ArrowDown, "Next match", "Enter", s.hasHits) { s.next() }
    }

    Column(Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.statusBars).semantics { paneTitle = Words.say("Find") }) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = TOP_BAR_HEIGHT).padding(horizontal = DeskLayout.MARGIN.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(DsSpace.xs),
        ) {
            FindDisc(DsIcon.Back, "Close search", "Esc", true) { editor.closePdfSearch() }
            BasicTextField(
                value = s.query, onValueChange = { s.query = it; s.search() }, singleLine = true,
                textStyle = DsType.body.copy(color = c.onSurface), cursorBrush = SolidColor(c.accent),
                modifier = Modifier.weight(1f).leavesWithKeyboard().tracksTyping(ctx.shell).focusRequester(focus).onPreviewKeyEvent { e ->
                    if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                    when (e.key) {
                        Key.Enter, Key.NumPadEnter -> { if (e.isShiftPressed) s.previous() else s.next(); true }
                        // Android Back too: once the keyboard is down it would only drop the text cursor.
                        Key.Escape, Key.Back -> { editor.closePdfSearch(); true }
                        else -> false
                    }
                }.semantics { contentDescription = hint },
                decorationBox = { inner ->
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = if (compactQuery) DsSize.touch else 44.dp)
                            .background(c.surfaceRaised, DsShape.full).border(1.5.dp, c.accent, DsShape.full).padding(horizontal = DsSpace.md),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        DsIconImage(DsIcon.Search, c.onSurfaceMuted, Modifier.size(DsSize.iconChrome))
                        Box(Modifier.weight(1f)) {
                            if (s.query.isEmpty()) Text(hint, style = DsType.body, color = c.onSurfaceMuted, maxLines = 1)
                            inner()
                        }
                        if (!compactQuery) Text(count, style = DsType.caption, color = c.onSurfaceMuted, maxLines = 1)
                    }
                },
            )
            if (!compactQuery) matchNavigation()
            if (oneRow) options()
        }
        if (compactQuery) Row(
            Modifier.fillMaxWidth().padding(horizontal = DeskLayout.MARGIN.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(DsSpace.xs),
        ) {
            Text(
                count, style = DsType.caption, color = c.onSurfaceMuted, maxLines = 1,
                modifier = Modifier.weight(1f).padding(start = DsSpace.sm),
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
            )
            matchNavigation()
        }
        if (!oneRow) FlowRow(Modifier.fillMaxWidth().padding(horizontal = DsSpace.sm), horizontalArrangement = Arrangement.spacedBy(DsSpace.xs)) { options() }
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = DsSpace.sm),
            horizontalArrangement = Arrangement.spacedBy(DsSpace.xs)) {
            DsChip("Notebook", !s.pageOnly, { s.pageOnly = false; s.search() })
            DsChip("Page", s.pageOnly, { s.pageOnly = true; s.search() })
            val seen = mutableSetOf<Int>()
            s.hits.forEachIndexed { index, hit ->
                val page = s.pageIndex(hit)
                if (page != null && seen.add(page)) DsChip("Page ${page + 1}",
                    s.hits.getOrNull(s.current)?.let { s.pageIndex(it) } == page, { s.select(index) })
            }
            if (editor.searchApp != null) DsButton("Rebuild", { editor.searchApp?.inkIndex?.reset(); s.search() })
        }
        if (note != null) Text(note, style = DsType.caption, color = if (s.error != null) c.danger else c.onSurfaceMuted, modifier = Modifier.padding(horizontal = DsSpace.md, vertical = DsSpace.xs))
        if (s.running && s.pagesTotal > 0) LinearProgressIndicator(progress = { s.pagesDone / s.pagesTotal.toFloat() }, modifier = Modifier.fillMaxWidth())
    }
}

/** What the Find bar says about the matches, in every layout. */
internal fun findCount(s: PdfSearchState): String = when {
    s.query.isBlank() -> ""
    s.hasHits -> "${s.current + 1} of ${s.hits.size}${if (s.running) "+" else ""}"
    s.running -> "Searching…"
    s.noText -> "No text in this PDF"
    s.error != null -> "Error"
    else -> "No matches"
}

// ---- Share ----

/** Runs one export, with the handwriting converted first when [convert] asks for it (never for the notebook file). */
internal fun exportAs(ctx: ShellContext, f: ExportFormat, convert: Boolean, pages: Set<Int>? = null) {
    val e = ctx.editor
    val app = ctx.app
    val export = ctx.platform.export ?: return
    e.session.snapshotNow()
    app.exportStateOverride = null
    val selected = pages?.takeIf { f != ExportFormat.Notebook }?.let { e.state.exportPages(it) }
    if (convert && f in listOf(ExportFormat.Pdf, ExportFormat.Png)) e.scope.launch {
        if (e.prepareBeautifiedExport(app, selected ?: e.state)) export(e.notebookId, e.title, f)
    }
    else { app.exportStateOverride = selected; export(e.notebookId, e.title, f) }
}

private fun exportLabel(f: ExportFormat) = when (f) {
    ExportFormat.Pdf -> "Export PDF"
    ExportFormat.Png -> "Export PNG"
    ExportFormat.Text -> "Export text"
    ExportFormat.Notebook -> "Export .anote"
}

/** Share: a card in the middle of the window. Pick a format, then Export. Tap outside, Close or Esc leaves. */
@Composable
internal fun BoxScope.DeskShareCard(ctx: ShellContext) {
    val c = Ds.colors
    val e = ctx.editor
    val close = { ctx.shell.exportOpen = false }
    var format by remember { mutableStateOf(ExportFormat.Pdf) }
    var range by remember { mutableStateOf("") }
    var convert by remember { mutableStateOf(false) }
    TrackOverlay(e, close)
    Box(Modifier.matchParentSize().background(c.scrim).pointerInput(Unit) { detectTapGestures { close() } })
    Column(
        Modifier.align(Alignment.Center).windowInsetsPadding(WindowInsets.systemBars).padding(DsSpace.md)
            .widthIn(max = 560.dp).fillMaxWidth().deskCard(RoundedCornerShape(24.dp))
            .pointerInput(Unit) { detectTapGestures { } }
            .semantics { paneTitle = Words.say("Share") }.arrowKeyFocus().verticalScroll(rememberScrollState()).padding(DsSpace.lg),
        verticalArrangement = Arrangement.spacedBy(DsSpace.sm),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("Share or export", style = DsType.title, color = c.onSurface, modifier = Modifier.weight(1f), maxLines = 1)
            DsIconButton(DsIcon.Close, close, name = "Close Share", shortcut = "Esc", shape = DsShape.full)
        }
        Text("Format", style = DsType.caption, color = c.onSurfaceMuted)
        for (f in ExportFormat.entries) FormatCard(f, selected = f == format) { format = f }
        val pages = if (range.isBlank()) null else pageSelection(range, e.pages.size)
        val valid = format == ExportFormat.Notebook || range.isBlank() || pages != null
        if (format != ExportFormat.Notebook) {
            Text("Pages · leave blank for all", style = DsType.caption, color = c.onSurfaceMuted)
            ShellField(range, { range = it }, "Pages (1-3, 5)", ctx.shell)
            if (!valid) Text("Enter pages from 1 to ${e.pages.size}", color = c.danger)
        }
        if (e.canBeautify && format in listOf(ExportFormat.Pdf, ExportFormat.Png)) DsToggleRow(
            "Convert handwriting to text", convert, { convert = it }, flush = true,
            help = "PDF and PNG only. Your notebook is not changed; drawings and anything unclear stay as ink.",
        )
        DsButton(exportLabel(format), { close(); exportAs(ctx, format, convert, pages) }, enabled = valid, kind = DsButtonKind.Primary)
        if (format != ExportFormat.Notebook) OutputChoices(ctx.platform.output, e.notebookId, pages, valid, close)
    }
}

@Composable
private fun FormatCard(f: ExportFormat, selected: Boolean, onClick: () -> Unit) {
    val c = Ds.colors
    val shape = RoundedCornerShape(14.dp)
    DsTarget(
        name = f.label, onClick = onClick, selected = selected, select = DsSelect.Radio, role = Role.RadioButton, shape = shape,
        tooltip = false, fillWidth = true, touchHeight = 56.dp,
        look = { i -> DsLook(stateColor(if (selected) c.accentSoft else Color.Transparent, c.onSurface, i), if (selected) c.accent else c.outline, if (selected) 1.5.dp else 1.dp) },
    ) {
        Row(Modifier.fillMaxWidth().padding(horizontal = DsSpace.md, vertical = DsSpace.sm + 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Box(Modifier.size(22.dp).border(2.dp, if (selected) c.accent else c.outlineStrong, DsShape.full), contentAlignment = Alignment.Center) {
                if (selected) Box(Modifier.size(10.dp).background(c.accent, DsShape.full))
            }
            Column(Modifier.weight(1f)) {
                Text(f.label, style = DsType.section, color = c.onSurface)
                Text(f.detail, style = DsType.caption, color = c.onSurfaceMuted)
            }
        }
    }
}
