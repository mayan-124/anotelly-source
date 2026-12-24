package app.anotelly.core.ui.shell

import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.anotelly.core.ui.*
import app.anotelly.core.ui.design.*

/** The accessible name of an action, shortcut and enabled state in one place for the controls. */
internal fun List<ShellAction>.by(id: String): ShellAction =
    firstOrNull { it.id == id } ?: error("No action '$id' is registered")

/** Two lists of actions that look the same. What they do is looked up at the moment they run ([ShellContent]), so an old list is as good as a new one. */
private object SameLook : SnapshotMutationPolicy<List<ShellAction>> {
    override fun equivalent(a: List<ShellAction>, b: List<ShellAction>) = a.size == b.size && a.indices.all { i -> val x = a[i]; val y = b[i]; x.id == y.id && x.name == y.name && x.shortcut == y.shortcut && x.icon == y.icon && x.disabledReason == y.disabledReason && x.group == y.group }
}

/** Slim top bar height. */
internal val TOP_BAR_HEIGHT = 56.dp

/** Height of the top bar: one row, or two when the title has its own row ([ShellLayout.narrowTopBar]). */
internal fun topBarHeight(layout: ShellLayout) = if (layout.narrowTopBar) TOP_BAR_HEIGHT + 52.dp else TOP_BAR_HEIGHT

/**
 * The Desk writing screen (docs/features/desk-shell.md): top bar, tool shelf, trays, contextual bar,
 * page pill, zoom chip, Focus mode, action search. It only wraps the page canvas ([canvas]); the
 * pen and canvas input are untouched. Chrome that stays on screen sits beside the page area, never
 * over it, so a pen on Windows (which does not go through Compose hit testing) cannot start a stroke under it.
 */
@Composable
fun NotebookShell(
    app: AppState,
    editor: EditorState,
    actions: PlatformActions,
    motion: Modifier,
    canvas: @Composable (Modifier) -> Unit,
) {
    // The Desk colours every chip, popover, menu, sheet and dialog from its own tokens (docs/features/desk-shell.md 6).
    val colors = deskTokens(Ds.colors.dark).colors
    CompositionLocalProvider(LocalDsColors provides colors) {
        MaterialTheme(colorScheme = androidx.compose.runtime.remember(colors) { materialSchemeFor(colors) }) { SplitFrame(app) { ShellContent(app, editor, actions, motion, canvas) } }
    }
}

@Composable
private fun ShellContent(
    app: AppState,
    editor: EditorState,
    actions: PlatformActions,
    motion: Modifier,
    canvas: @Composable (Modifier) -> Unit,
) {
    val shell = app.shell
    val ctx = remember(app, editor, actions) { ShellContext(app, editor, actions, shell) }
    // The registry reads the editor, so it is built again on every edit and every step of a scroll; the bars only hear of it when something in it looks different.
    val acts by remember(ctx) { derivedStateOf(SameLook) { editor.version; buildShellActions(ctx).map { a -> ShellAction(a.id, a.name, a.group, a.synonyms, a.shortcut, a.icon, a.disabledReason) { app.crash?.step(a.id); buildShellActions(ctx).by(a.id).run() } } } }
    val hidden = app.focus.quiet
    val c = Ds.colors
    // Keys (Esc, Ctrl+K, Alt+Left) only reach the window when something in it has keyboard focus. After a bar, menu or
    // popover is removed nothing would, so the shell keeps focus on its root until a control takes it.
    // Where the page area (the canvas) is, so a control drawn over it can tell the pen to stay off its rectangle.
    val pageSpace = remember { PageSpace() }
    SideEffect { shell.pageSpace = pageSpace }
    val rootFocus = remember { androidx.compose.ui.focus.FocusRequester() }
    var rootHasFocus by remember { mutableStateOf(false) }
    PanelExclusivity(ctx)
    TipsOnce(ctx)
    // The sheet is drawn beside the page in a wide window and over it otherwise. It is moved, not rebuilt, between the two, so
    // turning the tablet keeps what is open in it (Pages select mode, the delete question, Insert page).
    val currentCtx by rememberUpdatedState(ctx)
    val sidePanel = remember(editor) {
        movableContentOf { panel: SidePanel, l: ShellLayout, modifier: Modifier, maxHeight: Dp -> SidePanelHost(panel, l, currentCtx, modifier, maxHeight) }
    }
    LaunchedEffect(rootHasFocus, hidden, activePanel(ctx), shell.popover, shell.moreOpen, shell.pageMenuOpen, shell.zoomMenuOpen, shell.searchOpen, shell.pageContextAt) {
        if (!rootHasFocus) runCatching { rootFocus.requestFocus() }
    }
    // The desk behind the page is the design canvas colour in this layout (the page itself stays paper white).
    // A finger (Android, or any pointer that is not a mouse) gets finger-size controls; Windows with a mouse stays compact.
    val finger = !app.pointerName.equals("Mouse", ignoreCase = true)
    // Old requests for the pen settings or the colour picker (a shortcut, the action search) open the sheets in this layout.
    LaunchedEffect(editor.penSettingsFor) { editor.penSettingsFor?.let { shell.openSheet(ShellSheetPage.PenOptions(it)); editor.penSettingsFor = null } }
    LaunchedEffect(editor.colorPickerOpen) { if (editor.colorPickerOpen) { shell.openSheet(ShellSheetPage.Colour); editor.colorPickerOpen = false } }
    // Ctrl+Shift+W: the width control is in the popover (the Desk's tray) of the pen or highlighter in hand.
    LaunchedEffect(editor.widthMenuOpen) {
        if (!editor.widthMenuOpen) return@LaunchedEffect
        editor.widthMenuOpen = false
        if (hidden) return@LaunchedEffect
        shell.closeSheet(); shell.closeMenus()
        shell.popover = if (editor.tools.tool == Tool.Highlighter) "highlighter" else "pen"
    }
    // The pens used lately fill the popover's quick row.
    LaunchedEffect(editor.tools.penBrushId) { app.settings.usePen(editor.tools.penBrushId) }
    val paper = LocalPaperColors.current.onDesk(c.dark)
    CompositionLocalProvider(LocalPaperColors provides paper, LocalFingerSized provides finger, LocalPageSpace provides pageSpace, LocalColours provides app.settings) {
    BoxWithConstraints(
        Modifier.fillMaxSize().background(c.background)
            .onFocusChanged { rootHasFocus = it.hasFocus }.focusRequester(rootFocus).focusable(),
    ) {
        val layout = ShellLayout.of(maxWidth.value, app.settings.leftHanded, maxHeight.value)
        val windowHeight = maxHeight
        // A sheet is docked beside the page in a wide landscape window, and rises over the bottom of the page otherwise.
        // The docked side panel: Windows (a mouse), Desk, a wide window. Another sheet takes its place while open.
        SideEffect { shell.dockAllowed = !finger && maxWidth.value >= DOCK_MIN_WIDTH }
        val dockOn = !finger && maxWidth.value >= DOCK_MIN_WIDTH && app.settings.sidePanelOpen
        val raw = if (hidden) null else activePanel(ctx)
        val dock = dockOn && raw != SidePanel.Study && raw != SidePanel.Beautify && raw != SidePanel.Pen && raw != SidePanel.Ai
        val panel = raw.takeUnless { dock && it in DOCKED_PANELS }
        val edge = app.settings.shelfEdge ?: ShelfEdge.defaultFor(!finger, minOf(maxWidth.value, maxHeight.value), app.settings.leftHanded)
        // The system bars take height from a shelf that stands on a side.
        val bars = WindowInsets.systemBars.union(WindowInsets.displayCutout)
        val barsDp = with(LocalDensity.current) { (bars.getTop(this) + bars.getBottom(this)).toDp() }
        val desk = DeskLayout.of(maxWidth.value, (maxHeight - barsDp).value, edge, finger, deskTools(editor.pdfText != null, app.settings.shelfTools).size, topExtra = if (shell.dockAllowed) 48f else 0f,
            quick = if (app.settings.quickInkShown) app.settings.quickInk(writingTool(editor.tools) == Tool.Highlighter).colours.size else 0)
        DeskBody(desk, layout, ctx, acts, hidden, panel, sidePanel, windowHeight, dock) { m ->
            PageBox(layout, ctx, acts, motion, canvas, sidePanel, m, windowHeight)
        }
        if (!hidden) {
            // Menus stay above the system navigation bar: in landscape the More menu's last item was drawn behind it.
            val windowMax = maxHeight
            Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.navigationBars)) { ShellMenus(layout, ctx, acts, windowMax, desk) }
        }
        ShelfDragGhost(ctx)
        FullReview(ctx)
        if (shell.exportOpen) DeskShareCard(ctx)
        ShellDialogs(ctx)
        WebLinkDialog(ctx)
        BenchHost(ctx)
        RecordingsBench(ctx)
        VaultDialogs(app)
        if (shell.arrangeOpen) ArrangeToolsDialog(app.settings) { shell.arrangeOpen = false }
        if (shell.searchOpen) ActionSearchPanel(layout, ctx, acts)
        if (!hidden && shell.tipsOpen) FirstRunTips(ctx, desk)
    }
    }
}

/** The page canvas and the pieces drawn over it: the popover (wide windows), the context bar, the handle in Focus mode. */
@Composable
private fun PageBox(
    layout: ShellLayout, ctx: ShellContext, acts: List<ShellAction>, motion: Modifier,
    canvas: @Composable (Modifier) -> Unit, sidePanel: @Composable (SidePanel, ShellLayout, Modifier, Dp) -> Unit,
    modifier: Modifier, windowHeight: Dp,
) {
    val app = ctx.app
    val editor = ctx.editor
    val shell = ctx.shell
    val hidden = app.focus.quiet
    val space = LocalPageSpace.current
    val onBoard by remember(editor) { derivedStateOf { editor.version; editor.board != null } }
    Box(modifier.onGloballyPositioned { space.coords = it }.pageContextMenu(shell, enabled = !hidden)) {
        PageArea(Modifier.fillMaxSize(), overlays = { PageOverlays(editor) }, viewport = editor.viewport, motion = motion, canvas = canvas)
        PageReader(ctx)
        SoundInk(ctx)
        if (!hidden && editor.textDraft == null) LinkBadges(ctx)
        if (editor.textDraft == null) { ToDoBoxes(ctx); WordLinks(ctx) }
        if (!hidden) NotebookTabs(ctx)
        // Saving happens beside the page; what is not on the disk yet is said here, also in Focus mode.
        SaveTroubleBar(app, editor, Modifier.align(Alignment.TopCenter).padding(top = with(LocalDensity.current) { editor.viewport.topCover.toDp() }).blocksPen(editor, "saveTrouble"))
        editor.textDraft?.let { d -> key(d) { TextEditLayer(ctx, d) } }
        WayBack(ctx, Modifier.align(Alignment.TopStart))
        if (!hidden && onBoard && shell.popover == null) BoardMap(editor, Modifier.align(if (layout.mirrored) Alignment.BottomEnd else Alignment.BottomStart).blocksPen(editor, "boardMap"))
        if (editor.tools.tool == Tool.Laser && shell.popover == null) LaserHint(ctx)
        if (hidden) {
            DeskFocusExit(layout, ctx)
        } else {
            val pop = shell.popover
            // A tap on the page closes the popover.
            if (pop != null) PopoverScrim { shell.popover = null }
            // The Desk's Pages drawer lies over the page: the bar would sit on it, so it waits (the selection is kept).
            val drawer = activePanel(ctx) == SidePanel.Pages
            if (editor.liveSelection() != null && pop == null && editor.textDraft == null && !drawer) SelectionLayer(ctx, acts)
            if (pop == null && editor.textDraft == null && !drawer) SelectionChips(ctx)
            if (editor.tools.tool == Tool.PdfText && editor.pdfSelection != null && pop == null && editor.textDraft == null) PdfSelectionCard(ctx)
            if (shell.pageContextAt != null) PageContextMenu(ctx, acts)
            WebPanel(ctx)
            AtlasPanel(ctx)
            val panel = activePanel(ctx)
            // The Desk draws its Pages drawer itself, over the bookmark tabs as well.
            if (panel != null && layout.sheetOverPage && panel != SidePanel.Pages) sidePanel(panel, layout, Modifier.align(Alignment.BottomCenter), windowHeight)
        }
    }
}

/** Reads a right-click on the page area without consuming it, so the canvas behaves exactly as before. */
private fun Modifier.pageContextMenu(shell: ShellState, enabled: Boolean): Modifier = if (!enabled) this else pointerInput(shell) {
    awaitPointerEventScope {
        while (true) {
            val ev = awaitPointerEvent(PointerEventPass.Initial)
            if (ev.type == PointerEventType.Press && ev.buttons.isSecondaryPressed) {
                shell.closeMenus()
                shell.popover = null
                shell.pageContextAt = ev.changes.firstOrNull()?.position
            }
        }
    }
}

/** The Desk's status row: the three chips side by side at one end, so they never run into each other in a narrow window. */
@Composable
internal fun StatusRow(layout: ShellLayout, ctx: ShellContext, acts: List<ShellAction>, desk: DeskLayout) {
    val height = DeskLayout.DISC.dp
    BoxWithConstraints(Modifier.fillMaxWidth()) {
    // Quick colours that found no room in the shelf use the free part of this row (a phone).
    val cell = DeskLayout.quickCell(LocalFingerSized.current)
    val writing = writingTool(ctx.editor.tools) == Tool.Highlighter
    val free = ((maxWidth.value - STATUS_CHIPS.dp.forWords().value) / cell).toInt()
    val here = if (desk.quickColours > 0 || !ctx.app.settings.quickInkShown || free < QuickInk.MIN) 0 else minOf(free, ctx.app.settings.quickInk(writing).colours.size)
    if (here > 0) Box(Modifier.align(if (layout.mirrored) Alignment.CenterEnd else Alignment.CenterStart).padding(horizontal = DsSpace.xs)) {
        QuickInkCells(desk.copy(edge = ShelfEdge.Bottom, quickColours = here, quickWidths = false), ctx)
    }
    Row(
        Modifier.fillMaxWidth().heightIn(min = DsSize.touch).padding(horizontal = DsSpace.sm),
        horizontalArrangement = Arrangement.spacedBy(DsSpace.xs, if (layout.mirrored) Alignment.Start else Alignment.End),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PageChip(ctx, height = height)
        ZoomChip(ctx, height = height)
        val f = acts.by("focusMode")
        DsPill(f.name, f.run, text = null, icon = DsIcon.Visible, shortcut = f.shortcut, height = height)
    }
    }
}

/** The width the page chip, zoom chip and Focus take in the status row, with their gaps. */
private const val STATUS_CHIPS = 214f
