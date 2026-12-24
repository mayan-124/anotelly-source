package app.anotelly.core.ui.shell

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.OutlinedTextField
import app.anotelly.core.ui.design.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import app.anotelly.core.ui.pasteAtView
import app.anotelly.core.ui.*
import app.anotelly.core.ui.design.*
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.Constraints

/** A modal layer in the shell's own composition: a scrim that closes on a tap, and a panel. Esc and Back close it too. */
@Composable
private fun BoxScope.MenuLayer(editor: EditorState, onClose: () -> Unit, alignment: Alignment, panelModifier: Modifier = Modifier, content: @Composable () -> Unit) {
    TrackOverlay(editor, onClose)
    Box(Modifier.matchParentSize().pointerInput(Unit) { detectTapGestures { onClose() } })
    Box(Modifier.align(alignment).then(panelModifier)) { content() }
}

@Composable
private fun MenuLabel(text: String) {
    Text(text, style = DsType.caption, color = Ds.colors.onSurfaceMuted, modifier = Modifier.padding(start = DsSpace.md, top = DsSpace.sm, bottom = DsSpace.xs))
}

@Composable
private fun ColumnScope.ActionRows(ids: List<String>, acts: List<ShellAction>, after: () -> Unit = {}) {
    for (id in ids) {
        val a = acts.by(id)
        DsMenuItem(a.name, { a.run(); after() }, icon = a.icon, shortcut = a.shortcut, enabled = a.enabled, hint = a.disabledReason)
    }
}

/** On the Desk, a chip's menu opens next to the chip, on the side away from the shelf. */
@Composable
private fun BoxScope.ChipMenu(ctx: ShellContext, key: String, edge: ShelfEdge, onClose: () -> Unit, content: @Composable () -> Unit) {
    TrackOverlay(ctx.editor, onClose)
    Box(Modifier.matchParentSize().pointerInput(Unit) { detectTapGestures { onClose() } })
    var origin by remember { mutableStateOf(Offset.Zero) }
    val rect = ctx.shell.anchors.rects[key]
    Layout(modifier = Modifier.matchParentSize().onGloballyPositioned { origin = it.positionInRoot() }, content = { Box { content() } }) { measurables, c ->
        val margin = 8.dp.toPx()
        val a = rect?.translate(-origin.x, -origin.y)
        // Above a Bottom chip (or under a Top one) the menu gets only the room on that side, so it never covers the shelf.
        val room = when {
            a == null -> c.maxHeight - 2 * margin
            edge == ShelfEdge.Bottom -> a.top - 2 * margin
            edge == ShelfEdge.Top -> c.maxHeight - a.bottom - 2 * margin
            else -> c.maxHeight - 2 * margin
        }
        val panel = measurables.first().measure(Constraints(maxWidth = c.maxWidth, maxHeight = room.toInt().coerceAtLeast(120)))
        val spot = AnchorPlacement.place(edge, a, panel.width.toFloat(), panel.height.toFloat(), c.maxWidth.toFloat(), c.maxHeight.toFloat(), margin)
        layout(c.maxWidth, c.maxHeight) { panel.place(spot.x.toInt(), spot.y.toInt()) }
    }
}

/** More, the page pill's menu and the zoom chip's menu. */
@Composable
internal fun BoxScope.ShellMenus(layout: ShellLayout, ctx: ShellContext, acts: List<ShellAction>, maxHeight: androidx.compose.ui.unit.Dp, desk: DeskLayout) {
    val shell = ctx.shell
    val editor = ctx.editor
    val vp = editor.viewport
    val statusPad = if (layout.compact) 128.dp else 56.dp
    // More is the last top-bar button for either hand. Its card follows the same logical end.
    if (shell.moreOpen) {
        val simple = LocalAndroidUi.current && ctx.app.settings.simpleBar
        val top = if (simple) AndroidBar.HEIGHT.dp else if (ctx.app.settings.floatingBar) (FloatingLayout.HEIGHT + 2 * FloatingLayout.MARGIN).dp else (if (desk.mergedTopBar) (DeskLayout.ROW + 8).dp else topBarHeight(layout))
        val dismiss: () -> Unit = {
            // Return keyboard focus on dismissal, not when a row opens a different surface.
            if (shell.moreOpenedByKeyboard) runCatching { shell.moreTriggerFocus.requestFocus() }
            shell.moreOpen = false
        }
        // Where the tools float at the foot, their More button is there too: the menu opens beside it, not at the far end of the screen.
        val foot = !simple && ctx.app.settings.floatingBar && shell.toolsAtFoot
        val place = if (foot) Modifier.windowInsetsPadding(WindowInsets.navigationBars).padding(bottom = (FloatingLayout.HEIGHT + 2 * FloatingLayout.MARGIN).dp, start = DsSpace.sm, end = DsSpace.sm)
        else Modifier.windowInsetsPadding(WindowInsets.statusBars).padding(top = top, start = DsSpace.sm, end = DsSpace.sm)
        MenuLayer(editor, dismiss, if (foot) Alignment.BottomEnd else Alignment.TopEnd, place) {
            val overflow = layout.topBarOverflow(!desk.undoRedoInShelf, editor.canFind, shell.dockAllowed, editor.live != null, desk.mergedTopBar)
            val room = (maxHeight - top - DsSpace.md).coerceAtLeast(160.dp)
            if (simple) AndroidMoreMenu(ctx, acts, desk, layout.widthDp, room) else DeskMoreMenu(ctx, acts, desk, layout.widthDp, room, overflow)
        }
    }
    @Composable fun pageRows() {
        DsMenuPanel(Modifier.heightIn(max = (maxHeight - statusPad - DsSpace.md).coerceAtLeast(160.dp))) {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                ActionRows(listOf("goToPage", "previousPage", "nextPage", "firstPage", "lastPage", "addPage"), acts) { shell.pageMenuOpen = false }
                MenuLabel("This page")
                ActionRows(listOf("pageSetup", "paste", "picture", "selectAll"), acts) { shell.pageMenuOpen = false }
            }
        }
    }
    @Composable fun zoomRows() {
        DsMenuPanel(Modifier.heightIn(max = (maxHeight - statusPad - DsSpace.md).coerceAtLeast(160.dp))) {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                ActionRows(listOf("fitWidth", "fitPage"), acts) { shell.zoomMenuOpen = false }
                for (p in ZOOM_PRESETS) DsMenuItem("$p%", { shell.zoomMenuOpen = false; vp.zoomTo(p / 100f) })
                DsMenuItem("Type a value", { shell.zoomMenuOpen = false; shell.zoomValueOpen = true })
            }
        }
    }
    // Chips in the status row open upwards; chips in the shelf open away from it.
    val chipEdge = if (desk.chipsInShelf) desk.edge else ShelfEdge.Bottom
    if (shell.pageMenuOpen) {
        ChipMenu(ctx, "pageChip", chipEdge, { shell.pageMenuOpen = false }) { pageRows() }
    }
    if (shell.zoomMenuOpen) {
        ChipMenu(ctx, "zoomChip", chipEdge, { shell.zoomMenuOpen = false }) { zoomRows() }
    }
}

/** The page's right-click (or page menu) list: Paste, Insert, Add page, Page setup, Select all. */
@Composable
internal fun BoxScope.PageContextMenu(ctx: ShellContext, acts: List<ShellAction>) {
    val shell = ctx.shell
    val at = shell.pageContextAt ?: return
    val close = { shell.pageContextAt = null }
    TrackOverlay(ctx.editor, close)
    var parent by remember { mutableStateOf(IntSize.Zero) }
    var panel by remember { mutableStateOf(IntSize.Zero) }
    Box(Modifier.matchParentSize().onSizeChanged { parent = it }.pointerInput(Unit) { detectTapGestures { close() } })
    // Opens at the pointer, kept inside the page area.
    val x = at.x.toInt().coerceIn(0, (parent.width - panel.width).coerceAtLeast(0))
    val y = at.y.toInt().coerceIn(0, (parent.height - panel.height).coerceAtLeast(0))
    Box(Modifier.offset { IntOffset(x, y) }.onSizeChanged { panel = it }) {
        val rows = listOf("paste", "picture", "addPage", "pageSetup", "selectAll")
        // Paste here puts things where the menu was opened, not in the middle of the view.
        val menu = acts.map { a ->
            if (a.id != "paste") a
            else ShellAction(a.id, a.name, a.group, a.synonyms, a.shortcut, a.icon, a.disabledReason) { ctx.editor.pasteAtView(at) }
        }
        // The Desk's card: the shelf's radius and shadow, one icon and shortcut to a row.
        Column(
            Modifier.width(260.dp).deskCard(RoundedCornerShape(DeskRadius.panel)).pointerInput(Unit) { detectTapGestures { } }
                .semantics { paneTitle = Words.say("Page menu") }.arrowKeyFocus().padding(DsSpace.xs),
        ) { ActionRows(rows, menu, after = close) }
    }
}

// ---- Action search ----

/** Ctrl+K: type a feature's name or a synonym; Up and Down choose, Enter runs, Esc closes. */
@Composable
internal fun BoxScope.ActionSearchPanel(layout: ShellLayout, ctx: ShellContext, acts: List<ShellAction>) {
    val c = Ds.colors
    val shell = ctx.shell
    val close = { shell.searchOpen = false }
    TrackOverlay(ctx.editor, close)
    var query by remember { mutableStateOf("") }
    var sel by remember { mutableStateOf(0) }
    val results = ActionSearch.search(acts, query)
    LaunchedEffect(query) { sel = 0 }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    val list = rememberLazyListState()
    LaunchedEffect(sel) { if (results.isNotEmpty()) list.animateScrollToItem(sel.coerceIn(0, results.lastIndex)) }
    fun run(a: ShellAction) { if (!a.enabled) return; close(); a.run() }
    // The Desk draws the same palette larger, on its own card, with the keys named under the list.
    val card = RoundedCornerShape(22.dp)
    val row = DsShape.medium
    Box(Modifier.matchParentSize().background(c.scrim).pointerInput(Unit) { detectTapGestures { close() } })
    Column(
        // imePadding: the list ends above the on-screen keyboard, so its last rows can be scrolled to.
        Modifier.align(Alignment.TopCenter).imePadding().windowInsetsPadding(WindowInsets.statusBars).padding(top = 64.dp, start = DsSpace.sm, end = DsSpace.sm, bottom = DsSpace.sm)
            .widthIn(max = 580.dp).fillMaxWidth()
            .deskCard(card).padding(12.dp)
            .semantics { paneTitle = Words.say("Search actions") },
        verticalArrangement = Arrangement.spacedBy(DsSpace.xs),
    ) {
        BasicTextField(
            value = query, onValueChange = { query = it }, singleLine = true,
            textStyle = DsType.section.copy(color = c.onSurface), cursorBrush = SolidColor(c.accent),
            modifier = Modifier.leavesWithKeyboard().fillMaxWidth().focusRequester(focus).semantics { contentDescription = Words.say("Search actions") }
                .onPreviewKeyEvent { e ->
                    if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                    when (e.key) {
                        Key.DirectionDown -> { if (results.isNotEmpty()) sel = (sel + 1).coerceAtMost(results.lastIndex); true }
                        Key.DirectionUp -> { sel = (sel - 1).coerceAtLeast(0); true }
                        Key.Enter, Key.NumPadEnter -> { results.getOrNull(sel)?.let { run(it) }; true }
                        // Android: once the keyboard is down, Back would only drop the text cursor. Close the card instead.
                        Key.Back -> { close(); true }
                        else -> false
                    }
                },
            decorationBox = { inner ->
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 52.dp)
                        .padding(horizontal = 14.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    DsIconImage(DsIcon.Search, c.onSurfaceMuted, Modifier.size(DsSize.iconChrome))
                    Box(Modifier.weight(1f)) {
                        if (query.isEmpty()) Text("Search actions: type a feature, like \"eraser\" or \"export\"", style = DsType.body, color = c.onSurfaceMuted, maxLines = 1)
                        inner()
                    }
                    if (LocalShowShortcuts.current) Text("Ctrl+K", style = DsType.caption, color = c.onSurfaceMuted)
                }
            },
        )
        Box(Modifier.fillMaxWidth().height(1.dp).background(c.outline))
        if (results.isEmpty()) {
            Text("Nothing matches \"$query\".", style = DsType.body, color = c.onSurfaceMuted, modifier = Modifier.padding(DsSpace.md))
        // On the Desk the list gives up height in a short window, so the key names under it stay in view.
        } else LazyColumn(Modifier.weight(1f, fill = false).heightIn(max = 48.dp * 8), state = list) {
            itemsIndexed(results, key = { _, a -> a.id }) { i, a ->
                val dim = if (a.enabled) 1f else 0.5f
                Row(
                    Modifier.fillMaxWidth().heightIn(min = DsSize.touch)
                        .background(if (i == sel) c.accentSoft else androidx.compose.ui.graphics.Color.Transparent, row)
                        .clickable(enabled = a.enabled) { run(a) }
                        .semantics(mergeDescendants = true) { contentDescription = Words.say(a.name) }
                        .padding(horizontal = 14.dp).alpha(dim),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(DsSpace.sm + 4.dp),
                ) {
                    Box(Modifier.size(DsSize.iconBox)) { if (a.icon != null) DsIconImage(a.icon, if (i == sel) c.onAccentSoft else c.onSurface) }
                    Column(Modifier.weight(1f)) {
                        Text(a.name, style = DsType.body, color = if (i == sel) c.onAccentSoft else c.onSurface, maxLines = 1)
                        if (a.disabledReason != null) Text(a.disabledReason, style = DsType.caption, color = c.onSurfaceMuted, maxLines = 1)
                    }
                    Text(a.group.label, style = DsType.caption, color = c.onSurfaceMuted)
                    // On the Desk the shortcuts stand in their own column, so the groups line up.
                    if (LocalShowShortcuts.current) Text(a.shortcut.orEmpty(), style = DsType.caption, color = c.onSurfaceMuted, textAlign = TextAlign.End, modifier = Modifier.widthIn(min = 88.dp))
                    else if (a.shortcut != null && LocalShowShortcuts.current) Text(a.shortcut, style = DsType.caption, color = c.onSurfaceMuted)
                }
            }
        }
        if (LocalShowShortcuts.current) Row(Modifier.padding(start = 14.dp, top = DsSpace.xs), horizontalArrangement = Arrangement.spacedBy(18.dp)) {
            for (hint in listOf("Up and down to choose", "Enter to run", "Esc to close")) Text(hint, style = DsType.caption, color = c.onSurfaceMuted)
        }
    }
}

// ---- Dialogs the shell opens ----

/** The dialogs and panels the old top bar and tool row used to host, now opened from the shell. */
@Composable
internal fun ShellDialogs(ctx: ShellContext) {
    val e = ctx.editor
    val app = ctx.app
    val shell = ctx.shell
    val t = e.tools
    if (shell.zoomValueOpen) {
        TrackOverlay(e) { shell.zoomValueOpen = false }
        ZoomValueDialog(e) { shell.zoomValueOpen = false }
    }
}

/** A typed zoom, in percent of the page width. */
@Composable
private fun ZoomValueDialog(editor: EditorState, onDismiss: () -> Unit) {
    val vp = editor.viewport
    var text by remember { mutableStateOf((vp.relativeZoom * 100).toInt().toString()) }
    val value = text.trim().removeSuffix("%").toFloatOrNull()
    val valid = value != null && value >= Viewport.MIN_RELATIVE * 100 && value <= Viewport.MAX_RELATIVE * 100
    DsDialog(
        "Zoom", onDismiss, confirmLabel = "Zoom", onConfirm = { if (valid) { vp.zoomTo(value!! / 100f); onDismiss() } },
        message = "Percent of the page width, from ${(Viewport.MIN_RELATIVE * 100).toInt()}% to ${(Viewport.MAX_RELATIVE * 100).toInt()}%. 100% fills the width with the widest page.",
    ) {
        OutlinedTextField(text, { text = it }, singleLine = true, isError = !valid, modifier = Modifier.leavesWithKeyboard(), label = { Text("Percent") })
    }
}
