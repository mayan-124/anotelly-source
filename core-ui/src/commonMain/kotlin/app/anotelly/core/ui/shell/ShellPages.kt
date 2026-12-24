package app.anotelly.core.ui.shell

import app.anotelly.core.ui.insertWithPdf

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import app.anotelly.core.ui.design.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.anotelly.core.model.NotebookState
import app.anotelly.core.model.PageSize
import app.anotelly.core.model.Template
import app.anotelly.core.storage.NotebookSummary
import app.anotelly.core.ui.*
import app.anotelly.core.ui.design.*

/** What is open inside the Pages sheet under the grid. */
private enum class PagesSection { Insert, Paper, Size, From, Delete }

/**
 * The Pages sheet: thumbnails (tap to go, hold and drag to move), Select for several pages, and Insert page, Paper, Size and
 * Insert from as sections inside the sheet, so no dialog is ever stacked on it.
 */
@Composable
internal fun PagesSheet(layout: ShellLayout, ctx: ShellContext, modifier: Modifier, maxHeight: Dp) {
    val editor = ctx.editor
    val app = ctx.app
    @Suppress("UNUSED_EXPRESSION") editor.version
    var selecting by remember { mutableStateOf(false) }
    var selected by remember { mutableStateOf(emptySet<String>()) }
    var section by remember(editor) { mutableStateOf<PagesSection?>(null) }
    val firstActionFocus = remember(editor) { FocusRequester() }
    LaunchedEffect(editor, editor.pagesKeyboardFocusRequested) {
        if (editor.pagesKeyboardFocusRequested) {
            editor.pagesKeyboardFocusRequested = false
            firstActionFocus.requestFocus()
        }
    }
    var fromPicker by remember(editor) { mutableStateOf<Any?>(null) }
    val live = editor.pages.mapTo(HashSet()) { it.id }
    if (selected.any { it !in live }) selected = selected.filterTo(HashSet()) { it in live }

    var others by remember { mutableStateOf<List<NotebookSummary>?>(null) }
    LaunchedEffect(editor) { others = app.onStore { notebooks() }.filter { it.id != editor.notebookId } }

    val current = editor.viewport.currentPage.coerceIn(0, (editor.pages.size - 1).coerceAtLeast(0))
    // Paper and Size apply to the selected pages, or to the page in view.
    val targets = if (selecting) editor.pagesInOrder(selected).map { it.id } else listOfNotNull(editor.pages.getOrNull(current)?.id)
    val what = if (selecting) "${targets.size} page${if (targets.size == 1) "" else "s"}" else "page ${current + 1}"
    val width = minOf(420f, layout.widthDp * 0.45f).dp
    // Reorder is select mode with only the moves offered.
    // The Desk's chips come in its drawer and in the docked panel; only the drawer lays the pages in one row.
    val row = !LocalDocked.current
    var reordering by remember { mutableStateOf(false) }
    fun select(on: Boolean, reorder: Boolean = false) {
        selecting = on; reordering = on && reorder
        if (!on) { selected = emptySet(); section = null }
    }
    fun toggle(s: PagesSection) {
        section = if (section == s) null else s
        fromPicker = if (section == PagesSection.From) Any() else null
    }
    fun goTo(index: Int) {
        editor.viewport.animateToPage(index)
        if (layout.sheetOverPage) editor.pagesOpen = false
    }

    val count = "${editor.pages.size} page${if (editor.pages.size == 1) "" else "s"}"
    SheetFrame(
        "Pages", layout, ctx, modifier, maxHeight, onClose = { editor.pagesOpen = false }, fraction = 0.8f, width = width,
        drawer = row, subtitle = "· ${editor.title} · $count",
    ) {
        if (selecting) TrackLayer { select(false) }
        FooterRow {
            Action(if (selecting) "Done" else "Select", modifier = Modifier.focusRequester(firstActionFocus)) { select(!selecting) }
            if (!selecting) {
                Action("Reorder") { select(true, reorder = true) }
                Action("Insert page", open = section == PagesSection.Insert) { toggle(PagesSection.Insert) }
                val paper = editor.pages.getOrNull(current)?.template?.label
                Action(if (paper == null) "Paper" else "Paper: $paper", open = section == PagesSection.Paper) { toggle(PagesSection.Paper) }
                Action("Size", open = section == PagesSection.Size) { toggle(PagesSection.Size) }
                Action("Bookmarks") { editor.pagesOpen = false; editor.pdfPanel = PdfTab.Outline }
                Action("Add PDF pages") { app.capture.pickPdf?.invoke() }
                Action("Insert from…", enabled = !others.isNullOrEmpty(), open = section == PagesSection.From) { toggle(PagesSection.From) }
            }
        }
        Explain(
            when {
                reordering -> "Hold and drag a page to move it, or pick pages and use To start and To end."
                !selecting -> "$count. Tap to go to one, or hold and drag to move it." +
                    if (others?.isEmpty() == true) " Insert from… needs another notebook." else ""
                selected.isEmpty() -> "Tap pages to select them."
                else -> "${selected.size} selected"
            },
            Modifier.padding(horizontal = DsSpace.md, vertical = DsSpace.xs),
        )
        val pick = { i: Int, page: app.anotelly.core.model.PageInfo ->
            if (selecting) selected = if (page.id in selected) selected - page.id else selected + page.id else goTo(i)
        }
        if (row) PagesGrid(
            editor, selecting, selected, Modifier.height(DRAWER_ROW).fillMaxWidth().padding(horizontal = DsSpace.sm), cellMin = DRAWER_CELL,
            row = true, trailing = { AddPageCell { goTo(editor.insertBlankPage(editor.pages.size)) } }, onPage = pick,
        ) else PagesGrid(editor, selecting, selected, Modifier.weight(1f).padding(horizontal = DsSpace.sm), cellMin = DRAWER_CELL, onPage = pick)

        section?.let { s ->
            // Esc closes the section first, then the sheet.
            TrackLayer { section = null }
            val title = when (s) {
                PagesSection.Insert -> "Insert page"
                PagesSection.Paper -> "Paper of $what"
                PagesSection.Size -> "Size of $what"
                PagesSection.From -> "Insert pages from another notebook"
                PagesSection.Delete -> "Delete pages"
            }
            val c = Ds.colors
            Column(Modifier.weight(1f, fill = false).fillMaxWidth().semantics { paneTitle = Words.say(title) }) {
                Box(Modifier.fillMaxWidth().height(1.dp).background(c.outline))
                Row(Modifier.fillMaxWidth().padding(start = DsSpace.md, end = DsSpace.xs), verticalAlignment = Alignment.CenterVertically) {
                    Text(title, style = DsType.bodyStrong, color = c.onSurface, modifier = Modifier.weight(1f), maxLines = 1)
                    DsIconButton(DsIcon.Close, { section = null }, name = "Close $title")
                }
                Column(
                    Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(horizontal = DsSpace.md).padding(bottom = DsSpace.sm),
                    verticalArrangement = Arrangement.spacedBy(DsSpace.sm),
                ) {
                    when (s) {
                        PagesSection.Insert -> InsertSection(ctx, current) { idx -> section = null; goTo(idx) }
                        PagesSection.Paper -> PaperSection(ctx, targets) { section = null }
                        PagesSection.Size -> SizeSection(ctx, targets) { section = null }
                        PagesSection.From -> {
                            val picker = fromPicker
                            key(picker) {
                                val mounted = remember { booleanArrayOf(true) }
                                DisposableEffect(Unit) { onDispose { mounted[0] = false } }
                                FromSection(ctx, others.orEmpty(), current) { idx ->
                                    // Insertion can finish before composition has caught up with closing or switching tabs.
                                    val visible = if (row) editor.pagesOpen else {
                                        val tab = app.settings.sidePanelTab
                                        // DeskDock defaults to Pages for an unrecognized saved tab.
                                        ctx.shell.dockAllowed && app.settings.sidePanelOpen && tab != "contents" && tab != "history"
                                    }
                                    if (visible && mounted[0] && section == PagesSection.From && picker === fromPicker) {
                                        section = null
                                        goTo(idx)
                                    }
                                }
                            }
                        }
                        PagesSection.Delete -> {
                            val doomed = if (targets.size >= editor.pages.size) targets.dropLast(1) else targets
                            val name = if (doomed.size == 1) "Delete page ${editor.state.pageIndex(doomed[0]) + 1}" else "Delete ${doomed.size} pages"
                            InlineConfirm(
                                (if (targets.size > doomed.size) "A notebook keeps at least one page, so one stays. " else "") +
                                    "Their writing is removed too. Use Undo to bring them back.",
                                name, onCancel = { section = null },
                            ) { editor.deletePages(targets); selected = emptySet(); section = null }
                        }
                    }
                }
            }
        }

        // The Desk's drawer has its chips on top; only the actions on picked pages sit at its foot.
        if (selecting) Box(Modifier.fillMaxWidth().height(1.dp).background(Ds.colors.outline))
        if (selecting) FooterRow {
            if (selecting && reordering) {
                val n = selected.size
                Action("All") { selected = editor.pages.mapTo(HashSet()) { it.id } }
                Action("None", enabled = n > 0) { selected = emptySet() }
                Action("To start", enabled = n > 0) { editor.movePagesToEdge(selected, toEnd = false) }
                Action("To end", enabled = n > 0) { editor.movePagesToEdge(selected, toEnd = true) }
            } else if (selecting) {
                val n = selected.size
                Action("All") { selected = editor.pages.mapTo(HashSet()) { it.id } }
                Action("None", enabled = n > 0) { selected = emptySet() }
                Action("Duplicate", enabled = n > 0) { editor.duplicatePages(selected) }
                Action("To start", enabled = n > 0) { editor.movePagesToEdge(selected, toEnd = false) }
                Action("To end", enabled = n > 0) { editor.movePagesToEdge(selected, toEnd = true) }
                Action("Paper", enabled = n > 0, open = section == PagesSection.Paper) { toggle(PagesSection.Paper) }
                Action("Size", enabled = n > 0, open = section == PagesSection.Size) { toggle(PagesSection.Size) }
                Action("Delete", enabled = n > 0, open = section == PagesSection.Delete) { toggle(PagesSection.Delete) }
            } else {
                Action("Insert page", open = section == PagesSection.Insert) { toggle(PagesSection.Insert) }
                Action("Add at end") { goTo(editor.insertBlankPage(editor.pages.size)) }
                Action("Paper", open = section == PagesSection.Paper) { toggle(PagesSection.Paper) }
                Action("Size", open = section == PagesSection.Size) { toggle(PagesSection.Size) }
                Action("Add PDF pages") { app.capture.pickPdf?.invoke() }
                Action("Insert from…", enabled = !others.isNullOrEmpty(), open = section == PagesSection.From) { toggle(PagesSection.From) }
            }
        }
    }
}

/** The height of the drawer's row of thumbnails, with their numbers. */
private val DRAWER_ROW = 172.dp

/** Wide enough for "p12, you are here" on one line. */
private val DRAWER_CELL = 120.dp

/** The dashed cell after the last page: a blank page at the end. */
@Composable
private fun AddPageCell(onClick: () -> Unit) {
    val c = Ds.colors
    DsTarget(
        name = "Add at end", onClick = onClick, fillWidth = true, shape = DsShape.small, visualHeight = 136.dp, touchHeight = 136.dp,
        look = { i -> DsLook(stateColor(Color.Transparent, c.onSurface, i)) },
    ) {
        androidx.compose.foundation.Canvas(Modifier.matchParentSize()) {
            drawRoundRect(
                c.outlineStrong, cornerRadius = androidx.compose.ui.geometry.CornerRadius(4.dp.toPx()),
                style = androidx.compose.ui.graphics.drawscope.Stroke(2.dp.toPx(), pathEffect = androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 4.dp.toPx()))),
            )
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            DsIconImage(DsIcon.AddPage, c.onSurfaceMuted, Modifier.size(DsSize.iconChrome))
            Text("Add page", style = DsType.caption, color = c.onSurfaceMuted)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FooterRow(content: @Composable () -> Unit) {
    FlowRow(
        Modifier.fillMaxWidth().padding(horizontal = DsSpace.sm, vertical = DsSpace.xs),
        horizontalArrangement = Arrangement.spacedBy(DsSpace.xs),
    ) { content() }
}

/** One footer button; [open] marks the one whose section shows. */
@Composable
private fun Action(label: String, enabled: Boolean = true, open: Boolean = false, modifier: Modifier = Modifier, onClick: () -> Unit) {
    DsChip(label, selected = open, onClick = onClick, modifier = modifier, enabled = enabled, compact = !LocalFingerSized.current, checkMark = false)
}

/** The built-in papers as drawn tiles. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PaperTiles(selected: Template, onPick: (Template) -> Unit) {
    val paper = LocalPaperColors.current
    val c = Ds.colors
    var group by remember { mutableStateOf(Template.groups.indexOfFirst { selected in it.second }.coerceAtLeast(0)) }
    Column(verticalArrangement = Arrangement.spacedBy(DsSpace.xs)) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(DsSpace.xs)) {
        Template.groups.forEachIndexed { i, (name, _) -> DsChip(name, group == i, { group = i }, compact = !LocalFingerSized.current, checkMark = false) }
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(DsSpace.xs), verticalArrangement = Arrangement.spacedBy(DsSpace.xs)) {
        for (t in Template.groups[group].second) DsTarget(
            name = t.label, onClick = { onPick(t) }, selected = t == selected, select = DsSelect.Radio, role = androidx.compose.ui.semantics.Role.RadioButton,
            shape = DsShape.small, tooltip = false, visualHeight = 84.dp, visualMinWidth = 68.dp, touchWidth = 68.dp, touchHeight = 84.dp,
            look = { i -> if (i.selected) DsLook(stateColor(c.accentSoft, c.onAccentSoft, i), c.accent, 1.5.dp) else DsLook(stateColor(Color.Transparent, c.onSurface, i)) },
        ) { i ->
            Column(Modifier.width(68.dp).padding(4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                androidx.compose.foundation.Canvas(Modifier.size(width = 46.dp, height = 58.dp).border(1.dp, c.outlineStrong)) {
                    drawRect(paper.paper)
                    drawPaperTemplatePreview(t, paper, patternHeight = 152f)
                }
                Text(t.label, style = DsType.caption, color = if (i.selected) c.onAccentSoft else c.onSurface, maxLines = 1)
            }
        }
    }
    }
}

/** The paper colours as swatches; the first is the app's normal paper, the last any colour of one's own. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PaperColourRow(selected: Int?, settings: AppSettings?, onPick: (Int?) -> Unit) {
    var choosing by remember { mutableStateOf(false) }
    val own = selected?.takeIf { app.anotelly.core.model.PaperTint.named(it) == null }
    if (choosing && settings != null) ColorDialog(0xFF000000.toInt() or (selected ?: 0xEAF4E4), settings, { choosing = false }) { onPick(it and 0xFFFFFF); choosing = false }
    val finger = LocalFingerSized.current
    val cell = if (finger) DsSize.touch else DsSize.popoverDotCell
    FlowRow(verticalArrangement = Arrangement.Center) {
        DsChip("Normal", selected == null, { onPick(null) }, compact = !finger, checkMark = false)
        for (p in app.anotelly.core.model.PaperTint.entries) DsColorSwatch(
            0xFF000000.toInt() or p.rgb, selected = selected == p.rgb, onClick = { onPick(p.rgb) }, name = "${p.label} paper", dot = true,
            touchWidth = cell, touchHeight = if (finger) DsSize.touch else 36.dp,
        )
        if (own != null) DsColorSwatch(0xFF000000.toInt() or own, selected = true, onClick = { choosing = true }, name = "Your paper colour", dot = true, touchWidth = cell, touchHeight = if (finger) DsSize.touch else 36.dp)
        if (settings != null) DsChip("Other…", false, { choosing = true }, compact = !finger, checkMark = false, choice = false)
    }
}

/** A blank page: where, which paper, which size. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun InsertSection(ctx: ShellContext, current: Int, onInserted: (Int) -> Unit) {
    val editor = ctx.editor
    val finger = LocalFingerSized.current
    var where by remember { mutableStateOf(1) } // 0 before the page, 1 after it, 2 start, 3 end
    var template by remember { mutableStateOf(editor.state.meta.defaultTemplate) }
    var sizeMode by remember { mutableStateOf(0) } // 0 same as neighbour, 1 notebook, 2 chosen
    var chosen by remember { mutableStateOf(editor.state.meta.pageSize) }
    @Composable fun choices(labels: List<String>, at: Int, onPick: (Int) -> Unit) = FlowRow(horizontalArrangement = Arrangement.spacedBy(DsSpace.xs)) {
        labels.forEachIndexed { i, l -> DsChip(l, selected = at == i, onClick = { onPick(i) }, compact = !finger, checkMark = false) }
    }
    PopLabel("Where")
    choices(listOf("Before ${current + 1}", "After ${current + 1}", "At the start", "At the end"), where) { where = it }
    PopLabel("Paper of the new page")
    PaperTiles(template) { template = it }
    PopLabel("Size of the new page")
    choices(listOf("Same as neighbour", "Notebook size", "Choose…"), sizeMode) { sizeMode = it }
    if (sizeMode == 2) Box(Modifier.tracksTyping(ctx.shell)) { PageSizePicker(chosen) { chosen = it } }
    DsButton("Insert", {
        val at = when (where) { 0 -> current; 1 -> current + 1; 2 -> 0; else -> editor.pages.size }
        val size = when (sizeMode) { 0 -> NewPageSize.SameAsNeighbour; 1 -> NewPageSize.NotebookDefault; else -> NewPageSize.Fixed(chosen) }
        onInserted(editor.insertBlankPage(at, template, size))
    }, kind = DsButtonKind.Primary, modifier = Modifier.fillMaxWidth())
}

@Composable
private fun PaperSection(ctx: ShellContext, ids: List<String>, onDone: () -> Unit) {
    val editor = ctx.editor
    val pickImage = ctx.platform.pickImage
    val first = editor.state.page(ids.firstOrNull() ?: "") ?: return
    var alsoNew by remember(ids) { mutableStateOf(false) }
    PaperTiles(first.template) { t ->
        editor.setPagesTemplate(ids, t, alsoForNewPages = alsoNew)
        onDone()
    }
    if (first.pdfPageIndex == null) {
        PopLabel("Paper colour")
        PaperColourRow(first.paper, ctx.app.settings) { editor.setPagesPaper(ids, it, alsoForNewPages = alsoNew) }
        if (first.paper?.let(app.anotelly.core.model.PaperTint::isDark) == true) Explain("Dark ink is hard to see on dark paper. Ink already on the page keeps its colour.")
    }
    DsToggleRow("Also use for new pages", alsoNew, { alsoNew = it }, flush = true)
    if (pickImage != null && ids.size == 1) DsButton("Use an image or PDF page as paper…", {
        val forNew = alsoNew
        onDone()
        pickImage { img -> editor.setCustomPaper(ids[0], img, forNew) }
    }, modifier = Modifier.fillMaxWidth())
    if (first.pdfPageIndex != null) Explain("A PDF page: the paper pattern is drawn over the PDF.")
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SizeSection(ctx: ShellContext, ids: List<String>, onDone: () -> Unit) {
    val editor = ctx.editor
    val finger = LocalFingerSized.current
    val pages = editor.pagesInOrder(ids)
    val resizable = pages.filter { canResize(it) }
    var size by remember(ids) { mutableStateOf(pages.firstOrNull()?.let { PageSize(it.width, it.height) } ?: editor.state.meta.pageSize) }
    var mode by remember(ids) { mutableStateOf(if (editor.zoomSettings.scaleOnResize) ResizeMode.Scale else ResizeMode.Keep) }
    var alsoNew by remember(ids) { mutableStateOf(false) }
    if (resizable.isEmpty()) {
        Explain("These pages follow their PDF, so their size can not change.")
        return
    }
    if (resizable.size < pages.size) Explain("${pages.size - resizable.size} PDF page(s) keep their size.")
    Box(Modifier.tracksTyping(ctx.shell)) { PageSizePicker(size) { size = it } }
    PopLabel("Writing on the page")
    FlowRow(horizontalArrangement = Arrangement.spacedBy(DsSpace.xs)) {
        for (m in ResizeMode.entries) DsChip(m.label, selected = mode == m, onClick = { mode = m }, compact = !finger, checkMark = false)
    }
    Explain(mode.detail)
    DsToggleRow("Also use for new pages", alsoNew, { alsoNew = it }, flush = true)
    DsButton("Apply size", {
        editor.setPagesSize(ids, size, mode, alsoForNewPages = alsoNew)
        onDone()
    }, kind = DsButtonKind.Primary, modifier = Modifier.fillMaxWidth())
}

/** Pick another notebook, then the pages to copy in after the page in view. */
@Composable
private fun FromSection(ctx: ShellContext, notebooks: List<NotebookSummary>, afterIndex: Int, onInserted: (Int) -> Unit) {
    val app = ctx.app
    val editor = ctx.editor
    var source by remember { mutableStateOf<NotebookState?>(null) }
    var chosen by remember { mutableStateOf(emptySet<String>()) }
    val finish by rememberUpdatedState(onInserted)
    val src = source
    if (src == null) {
        for (nb in notebooks) DsMenuItem(
            "${nb.title} (${nb.pageCount} page${if (nb.pageCount == 1) "" else "s"})",
            { app.launch { source = app.onStore { load(nb.id).state }; chosen = emptySet() } }, icon = DsIcon.Page,
        )
    } else {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(src.meta.title, style = DsType.body, color = Ds.colors.onSurface, modifier = Modifier.weight(1f), maxLines = 1)
            DsButton("Other notebook", { source = null }, kind = DsButtonKind.Quiet)
        }
        src.pages.forEachIndexed { i, p ->
            DsMenuItem(
                "Page ${i + 1} · ${src.strokes(p.id).size} strokes" + if (p.pdfPageIndex != null) " · PDF page, including background" else "",
                { chosen = if (p.id in chosen) chosen - p.id else chosen + p.id }, checked = p.id in chosen,
            )
        }
        val includesPdf = src.pages.any { it.pdfPageIndex != null && it.id in chosen }
        DsButton(
            "Insert ${chosen.size} after page ${afterIndex + 1}",
            { editor.insertWithPdf(src, src.pages.filter { it.id in chosen }, afterIndex) { idx -> finish(idx) } },
            kind = DsButtonKind.Primary, modifier = Modifier.fillMaxWidth(),
            enabled = chosen.isNotEmpty() && (!includesPdf || editor.pendingPdfPageCopy == null),
        )
    }
}
