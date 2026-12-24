package app.anotelly.core.ui.shell

import app.anotelly.core.ui.removeLastCoverHere
import app.anotelly.core.ui.design.DsButton
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.LinearProgressIndicator
import app.anotelly.core.ui.design.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import app.anotelly.core.model.OutlineItem
import app.anotelly.core.model.headings
import androidx.compose.foundation.verticalScroll
import app.anotelly.core.ui.*
import app.anotelly.core.ui.design.*
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

// ---- Contents and bookmarks ----

/**
 * The PDF's outline and the notebook's bookmarks, beside the page. Titled "Contents" (with the two tabs) only when the PDF
 * has an outline; otherwise it is "Bookmarks". A bookmark is renamed in its row.
 */
@Composable
internal fun ContentsSheet(layout: ShellLayout, ctx: ShellContext, modifier: Modifier, maxHeight: Dp) {
    val editor = ctx.editor
    @Suppress("UNUSED_EXPRESSION") editor.version
    val source = editor.pdfText
    var outline by remember(editor) { mutableStateOf<List<OutlineItem>?>(if (source == null) emptyList() else null) }
    var failed by remember(editor) { mutableStateOf(false) }
    LaunchedEffect(editor, source) {
        if (source == null) { outline = emptyList(); return@LaunchedEffect }
        outline = try {
            withContext(Dispatchers.Default) { source.open().use { it.outline() } }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Throwable) {
            failed = true
            emptyList()
        }
    }
    val headings = editor.state.headings().isNotEmpty()
    val hasOutline = !outline.isNullOrEmpty() || headings
    // In the docked panel the choice is its own: the editor's flag would open the sheet.
    val docked = LocalDocked.current
    var dockTab by remember(editor) { mutableStateOf(PdfTab.Outline) }
    val showOutline = hasOutline && (if (docked) dockTab else editor.pdfPanel) == PdfTab.Outline
    val close = { editor.pdfPanel = null }
    // Over the page a jump closes the sheet, so the place can be seen.
    val jumped = { if (layout.sheetOverPage) close() }

    SheetFrame(if (hasOutline) "Contents" else "Bookmarks", layout, ctx, modifier, maxHeight, onClose = close, fraction = 0.55f) {
        if (hasOutline) DsSegmented(
            listOf("Outline", "Bookmarks"), if (showOutline) 0 else 1, { val t = if (it == 0) PdfTab.Outline else PdfTab.Bookmarks; if (docked) dockTab = t else editor.pdfPanel = t },
            Modifier.padding(horizontal = DsSpace.md, vertical = DsSpace.xs), fill = true,
        )
        if (outline == null) LinearProgressIndicator(Modifier.fillMaxWidth().padding(DsSpace.md))
        if (failed) Explain("The PDF's outline could not be read.", Modifier.padding(horizontal = DsSpace.md))
        if (!showOutline) BookmarkRows(ctx, jumped)
        else if (outline.isNullOrEmpty()) Column(Modifier.weight(1f, fill = false).verticalScroll(androidx.compose.foundation.rememberScrollState())) { HeadingRows(ctx, jumped) }
        else {
            // A PDF with headings of the reader's own: theirs first, then the document's.
            if (headings) {
                Column(Modifier.heightIn(max = 220.dp).verticalScroll(androidx.compose.foundation.rememberScrollState())) { PopLabel("Your headings", Modifier.padding(horizontal = DsSpace.md)); HeadingRows(ctx, jumped) }
                PopLabel("In the PDF", Modifier.padding(horizontal = DsSpace.md))
            }
            OutlineRows(ctx, outline.orEmpty(), jumped)
        }
    }
}

private val OUTLINE_COMPACT_LABEL_WIDTH = 340.dp

@Composable
private fun ColumnScope.OutlineRows(ctx: ShellContext, outline: List<OutlineItem>, jumped: () -> Unit) {
    val editor = ctx.editor
    val c = Ds.colors
    val rows = remember(outline, editor.viewport.layout) { editor.outlineRows(outline) }
    BoxWithConstraints(Modifier.weight(1f, fill = false).fillMaxWidth()) {
        // The outline can be in a narrow drawer or dock even in a wide window.
        // Preserve every nesting step, but give the title more room in small or large-type panels.
        val needsTitleRoom = maxWidth < OUTLINE_COMPACT_LABEL_WIDTH * LocalDensity.current.fontScale.coerceAtLeast(1f)
        val indentStep = if (needsTitleRoom) 8.dp else 16.dp
        LazyColumn(Modifier.padding(horizontal = DsSpace.sm, vertical = DsSpace.xs)) {
            items(rows.size) { i ->
                val r = rows[i]
                val title = r.item.title.ifBlank { "(untitled)" }
                DsTarget(
                    name = title, onClick = { editor.goToOutline(r.item); jumped() }, enabled = r.pageNumber != null, fillWidth = true,
                    shape = DsShape.small, tooltip = false, look = { it2 -> DsLook(stateColor(Color.Transparent, c.onSurface, it2)) },
                ) { s ->
                    val fg = if (s.enabled) c.onSurface else c.onSurfaceMuted
                    Row(
                        Modifier.fillMaxWidth().padding(start = DsSpace.sm + indentStep * r.item.level.coerceIn(0, 6),
                            end = DsSpace.sm, top = DsSpace.xs, bottom = DsSpace.xs),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(title, style = DsType.body, color = fg, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                        Text(r.pageNumber?.toString() ?: "–", style = DsType.caption, color = c.onSurfaceMuted, modifier = Modifier.padding(start = DsSpace.sm))
                    }
                }
            }
        }
    }
}

@Composable
private fun ColumnScope.BookmarkRows(ctx: ShellContext, jumped: () -> Unit) {
    val editor = ctx.editor
    val c = Ds.colors
    val rows = editor.bookmarkRows()
    var renaming by remember { mutableStateOf<String?>(null) }
    var title by remember { mutableStateOf("") }
    val here = editor.viewport.layout.ids.getOrNull(editor.viewport.currentPage)
    fun rename(pageId: String, from: String) { renaming = pageId; title = from }
    fun save() { val id = renaming ?: return; renaming = null; editor.addBookmark(id, title) }

    if (here != null) DsButton(
        if (editor.isBookmarked(here)) "Rename the bookmark on this page" else "Bookmark this page",
        { if (editor.isBookmarked(here)) rename(here, rows.firstOrNull { it.pageId == here }?.title.orEmpty()) else editor.addBookmark(here, editor.defaultBookmarkTitle(here)) },
        icon = DsIcon.Bookmark, modifier = Modifier.fillMaxWidth().padding(horizontal = DsSpace.md, vertical = DsSpace.xs),
    )
    renaming?.let {
        TrackLayer { renaming = null }
        Column(Modifier.fillMaxWidth().padding(horizontal = DsSpace.md).semantics { paneTitle = Words.say("Rename bookmark") }, verticalArrangement = Arrangement.spacedBy(DsSpace.xs)) {
            val focus = remember { FocusRequester() }
            LaunchedEffect(it) { focus.requestFocus() }
            ShellField(title, { v -> title = v }, "Bookmark title", ctx.shell, Modifier.fillMaxWidth(), Modifier.focusRequester(focus), onDone = ::save)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(DsSpace.sm, Alignment.End)) {
                DsButton("Cancel", { renaming = null }, kind = DsButtonKind.Quiet)
                DsButton("Save title", ::save, kind = DsButtonKind.Primary)
            }
        }
    }
    if (rows.isEmpty()) Text("No bookmarks yet.", style = DsType.body, color = c.onSurfaceMuted, modifier = Modifier.padding(DsSpace.md))
    LazyColumn(Modifier.weight(1f, fill = false).padding(horizontal = DsSpace.sm, vertical = DsSpace.xs)) {
        items(rows.size) { i ->
            val r = rows[i]
            val name = r.title.ifBlank { "Page ${r.pageNumber}" }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                DsTarget(
                    name = name, onClick = { editor.viewport.animateToPage(r.pageNumber - 1); jumped() }, modifier = Modifier.weight(1f), fillWidth = true,
                    shape = DsShape.small, tooltip = false, look = { s -> DsLook(stateColor(Color.Transparent, c.onSurface, s)) },
                ) {
                    Row(Modifier.fillMaxWidth().padding(horizontal = DsSpace.sm, vertical = DsSpace.xs), verticalAlignment = Alignment.CenterVertically) {
                        Text(name, style = DsType.body, color = c.onSurface, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                        Text("p. ${r.pageNumber}", style = DsType.caption, color = c.onSurfaceMuted, modifier = Modifier.padding(start = DsSpace.sm))
                    }
                }
                DsIconButton(DsIcon.Text, { rename(r.pageId, r.title) }, name = "Rename $name", iconSize = 18.dp)
                DsIconButton(DsIcon.Delete, { editor.removeBookmark(r.pageId) }, name = "Remove $name", iconSize = 18.dp)
            }
        }
    }
    Help("A bookmark is a small red ribbon on the page's top corner. It is saved in the notebook, can be undone, and is written into the exported PDF's outline.", Modifier.padding(horizontal = DsSpace.md).padding(bottom = DsSpace.sm))
}

/** Controls in the Select text / Cover and retype tray. */
@Composable
internal fun ColumnScope.SelectTextBody(ctx: ShellContext) {
    val editor = ctx.editor
    val t = editor.tools
    val cfg = t.markup
    val finger = LocalFingerSized.current
    val cover = t.tool == Tool.Cover
    DsSegmented(listOf("Select text", "Cover and retype"), if (cover) 1 else 0, { t.tool = if (it == 1) Tool.Cover else Tool.PdfText }, fill = true)
    if (cover) {
        PopLabel("Patch colour")
        ColourRow(if (cfg.cover in COVER_COLORS) COVER_COLORS else COVER_COLORS + cfg.cover, { cfg.cover == it }, "Patch") { t.markup = cfg.copy(cover = it) }
        DsToggleRow("Type new text after", cfg.retype, { t.markup = cfg.copy(retype = it) }, flush = true)
        PopLabel("Patch margin")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(DsSpace.xs)) {
            for ((p, label) in listOf(0f to "None", 1.5f to "Small", 4f to "Large")) DsChip(label, cfg.coverPad == p, { t.markup = cfg.copy(coverPad = p) }, compact = !finger, checkMark = false)
        }
        Help(PDF_COVER_HELP)
        DsButton("Remove last cover and retyped text", { editor.removeLastCoverHere() }, modifier = Modifier.fillMaxWidth())
        Explain("The original PDF stays searchable. This does not redact text.")
        return
    }
    val sel = editor.pdfSelection
    Text(
        if (sel == null) "Drag over text on the page, or tap a word." else "“${sel.text.take(60)}${if (sel.text.length > 60) "…" else ""}”",
        style = DsType.caption, color = Ds.colors.onSurfaceMuted, maxLines = 2, overflow = TextOverflow.Ellipsis,
    )
    TextActions(editor)
    PopLabel("Highlight colour")
    ColourRow(if (cfg.highlight in MARK_COLORS) MARK_COLORS else MARK_COLORS + cfg.highlight, { cfg.highlight == it }, "Highlight") { t.markup = cfg.copy(highlight = it) }
    PopLabel("Line colour")
    ColourRow(if (cfg.underline in LINE_COLORS) LINE_COLORS else LINE_COLORS + cfg.underline, { cfg.underline == it }, "Line") { t.markup = cfg.copy(underline = it, strike = it) }
    PopDisclosure("More options") {
        PopLabel("Highlight strength")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(DsSpace.xs)) {
            for ((a, label) in FILL_STRENGTHS) DsChip(label, cfg.highlightAlpha == a, { t.markup = cfg.copy(highlightAlpha = a) }, compact = !finger, checkMark = false)
        }
        PopLabel("Line thickness")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(DsSpace.xs)) {
            for ((w, label) in LINE_WIDTHS) DsChip(label, cfg.lineWidth == w, { t.markup = cfg.copy(lineWidth = w) }, compact = !finger, checkMark = false)
        }
        Help(PDF_TEXT_HELP)
    }
}

/** Copy, the three marks and Clear: off until some text is picked. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TextActions(editor: EditorState) {
    val has = editor.pdfSelection != null
    val compact = !LocalFingerSized.current
    FlowRow(horizontalArrangement = Arrangement.spacedBy(DsSpace.xs)) {
        DsChip("Copy", false, { editor.copyPdfSelection() }, choice = false, enabled = has, compact = compact)
        for (m in PdfMark.entries) DsChip(m.label, false, { editor.markPdfSelection(m) }, choice = false, enabled = has, compact = compact)
        DsChip("Clear", false, { editor.clearPdfSelection() }, choice = false, enabled = has, compact = compact)
    }
}

/** The card at the picked text: the same actions, and a button for the colours and Cover and retype. Esc clears the pick. */
@Composable
internal fun PdfSelectionCard(ctx: ShellContext) {
    val editor = ctx.editor
    val sel = editor.pdfSelection ?: return
    @Suppress("UNUSED_EXPRESSION") editor.version
    val vp = editor.viewport
    val i = vp.layout.indexOf(sel.pageId)
    if (i < 0) return
    TrackLayer { editor.clearPdfSelection() }
    Layout(
        modifier = Modifier.fillMaxSize(),
        content = {
            Row(
                Modifier.blocksPen(editor, "pdfSelection").floatingPanel(DsShape.medium).pointerInput(Unit) { detectTapGestures { } }
                    .semantics { paneTitle = Words.say("Picked text") }.arrowKeyFocus().padding(DsSpace.xs),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.weight(1f, fill = false)) { TextActions(editor) }
                DsIconButton(DsIcon.Palette, { ctx.shell.popover = ShellItems.CONTEXT_SLOT }, name = "Colours and more")
            }
        },
    ) { (card), constraints ->
        val w = constraints.maxWidth
        val h = constraints.maxHeight
        val p = card.measure(Constraints(maxWidth = minOf(w, 560.dp.roundToPx()), maxHeight = h))
        val left = sel.rects.minOf { vp.pageToScreenX(i, it.left) }
        val right = sel.rects.maxOf { vp.pageToScreenX(i, it.right) }
        val top = sel.rects.minOf { vp.pageToScreenY(i, it.top) }
        val bottom = sel.rects.maxOf { vp.pageToScreenY(i, it.bottom) }
        layout(w, h) {
            val x = ((left + right) / 2 - p.width / 2f).coerceIn(0f, (w - p.width).coerceAtLeast(0).toFloat())
            val y = textBarY(top, bottom, p.height.toFloat(), h.toFloat(), 8.dp.toPx())
            p.place(IntOffset(x.roundToInt(), y.roundToInt()))
        }
    }
}
