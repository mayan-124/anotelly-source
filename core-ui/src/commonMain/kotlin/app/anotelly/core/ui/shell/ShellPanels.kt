package app.anotelly.core.ui.shell

import androidx.compose.ui.semantics.heading
import app.anotelly.core.ui.leavesWithKeyboard
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.verticalScroll
import app.anotelly.core.ui.design.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.anotelly.core.ui.DeskRadius
import app.anotelly.core.ui.PdfTab
import app.anotelly.core.ui.TrackLayer
import app.anotelly.core.ui.design.*

/**
 * The sheets beside (or, in a narrow window, over) the page: docs/features/panels-in-shell.md. Only one is open. The flags that
 * open them are shared with the keyboard shortcuts.
 */
internal enum class SidePanel { History, Pages, Contents, Study, Beautify, Pen, Ai }

/** Whether [panel] is drawn over the page instead of beside it: in a narrow window, and always for the Desk's Pages drawer. */
internal fun overPage(layout: ShellLayout, panel: SidePanel): Boolean =
    layout.sheetOverPage || panel == SidePanel.Pages

private fun contentsOpen(ctx: ShellContext) = ctx.editor.pdfPanel.let { it == PdfTab.Outline || it == PdfTab.Bookmarks }

/** The sheet to draw, or null. */
internal fun activePanel(ctx: ShellContext): SidePanel? = when {
    ctx.editor.beautifyRequest != null -> SidePanel.Beautify
    ctx.editor.historyOpen -> SidePanel.History
    ctx.editor.pagesOpen -> SidePanel.Pages
    contentsOpen(ctx) -> SidePanel.Contents
    studyOpen(ctx) -> SidePanel.Study
    ctx.shell.sheet != null -> SidePanel.Pen
    ctx.shell.aiOpen -> SidePanel.Ai
    else -> null
}

/** Closes every sheet but [keep], and the popover and menus over it. */
private fun closePanels(ctx: ShellContext, keep: SidePanel) {
    val e = ctx.editor
    val s = ctx.shell
    if (keep != SidePanel.Beautify) e.beautifyRequest = null
    if (keep != SidePanel.History) e.historyOpen = false
    if (keep != SidePanel.Pages) e.pagesOpen = false
    if (keep != SidePanel.Contents && contentsOpen(ctx)) e.pdfPanel = null
    if (keep != SidePanel.Study) closeStudy(ctx)
    if (keep != SidePanel.Pen) s.closeSheet()
    if (keep != SidePanel.Ai) s.aiOpen = false
    s.popover = null
    s.closeMenus()
}

/** The sheets the docked side panel shows itself (docs/features/desk-shell.md 15.3). */
internal val DOCKED_PANELS = setOf(SidePanel.History, SidePanel.Pages, SidePanel.Contents)

/** True inside the docked side panel: a sheet there has no title row or close button and is not a layer for Esc. */
internal val LocalDocked = staticCompositionLocalOf { false }

/** Opening one sheet closes the others. */
@Composable
internal fun PanelExclusivity(ctx: ShellContext) {
    val e = ctx.editor
    LaunchedEffect(e.beautifyRequest) { if (e.beautifyRequest != null) closePanels(ctx, SidePanel.Beautify) }
    // With the side panel docked, asking for one of its three shows that tab there instead of a second copy.
    val docked = ctx.shell.dockAllowed && ctx.app.settings.sidePanelOpen
    fun toDock(tab: String) { if (docked) { ctx.app.settings.updateSidePanelTab(tab); e.historyOpen = false; e.pagesOpen = false; if (contentsOpen(ctx)) e.pdfPanel = null } }
    LaunchedEffect(e.historyOpen, docked) { if (e.historyOpen) { closePanels(ctx, SidePanel.History); toDock("history") } }
    LaunchedEffect(e.pagesOpen, docked) { if (e.pagesOpen) { closePanels(ctx, SidePanel.Pages); toDock("pages") } }
    LaunchedEffect(contentsOpen(ctx), docked) { if (contentsOpen(ctx)) { closePanels(ctx, SidePanel.Contents); toDock("contents") } }
    LaunchedEffect(studyOpen(ctx)) { if (studyOpen(ctx)) closePanels(ctx, SidePanel.Study) }
    // One tab at a time, whichever way its flag was set (a shortcut, the action search).
    LaunchedEffect(e.recallOpen) { if (e.recallOpen) openStudy(ctx, 0) }
    LaunchedEffect(e.cardsOpen) { if (e.cardsOpen) openStudy(ctx, 1) }
    LaunchedEffect(ctx.shell.timerOpen) { if (ctx.shell.timerOpen) openStudy(ctx, 2) }
    LaunchedEffect(ctx.shell.aiOpen) { if (ctx.shell.aiOpen) closePanels(ctx, SidePanel.Ai) }
    LaunchedEffect(ctx.shell.sheet != null) { if (ctx.shell.sheet != null) closePanels(ctx, SidePanel.Pen) }
}

@Composable
internal fun SidePanelHost(panel: SidePanel, layout: ShellLayout, ctx: ShellContext, modifier: Modifier = Modifier, maxHeight: Dp = Dp.Unspecified) {
    when (panel) {
        SidePanel.History -> HistorySheet(layout, ctx, modifier, maxHeight)
        SidePanel.Pages -> PagesSheet(layout, ctx, modifier, maxHeight)
        SidePanel.Contents -> ContentsSheet(layout, ctx, modifier, maxHeight)
        SidePanel.Study -> StudySheet(layout, ctx, modifier, maxHeight)
        SidePanel.Beautify -> ctx.editor.beautifyRequest?.let { BeautifySheet(it, layout, ctx, modifier, maxHeight) }
        SidePanel.Ai -> AiSheet(layout, ctx, modifier, maxHeight)
        SidePanel.Pen -> ctx.shell.sheet?.let { ShellSheet(it, layout, ctx, modifier, maxHeight) }
    }
}

/**
 * The frame every sheet shares: a side panel beside the page in a wide landscape window, otherwise a bottom sheet over at most
 * [fraction] of it ([ShellLayout.sheetOverPage]). It is not modal: the rest of the page stays visible and drawable, and no
 * pen-down can start under it. Esc or Back calls [onBack] when given, else [onClose].
 */
@Composable
internal fun SheetFrame(
    title: String,
    layout: ShellLayout,
    ctx: ShellContext,
    modifier: Modifier = Modifier,
    maxHeight: Dp = Dp.Unspecified,
    onClose: () -> Unit,
    onBack: (() -> Unit)? = null,
    fraction: Float = 0.5f,
    width: Dp = sheetWidth(layout),
    headerActions: @Composable RowScope.() -> Unit = {},
    /** The Desk's drawer: the full width over the foot of the page, at any window size. */
    drawer: Boolean = false,
    /** Words after the title, in the header. */
    subtitle: String? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val c = Ds.colors
    if (LocalDocked.current) {
        // The dock names it in its tabs and closes as a whole; only what is open inside it is a layer.
        Column(modifier.fillMaxSize().semantics { paneTitle = Words.say(title) }.arrowKeyFocus()) {
            if (subtitle != null) Text(subtitle.removePrefix("· "), style = DsType.caption, color = c.onSurfaceMuted, modifier = Modifier.padding(horizontal = DsSpace.md, vertical = DsSpace.xs), maxLines = 1)
            content()
        }
        return
    }
    TrackLayer { (onBack ?: onClose)() }
    val over = drawer || layout.sheetOverPage
    val shape = if (over && !drawer) RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp) else RoundedCornerShape(0.dp)
    val sized = if (over) Modifier.widthIn(max = if (drawer) Dp.Unspecified else 640.dp).fillMaxWidth()
        .then(if (maxHeight != Dp.Unspecified) Modifier.heightIn(max = maxHeight * fraction) else Modifier)
        // Taps on the sheet's own empty space must not reach the page under it.
        .pointerInput(Unit) { detectTapGestures { } }
        .blocksPen(ctx.editor, "sheet")
    else Modifier.width(width).fillMaxHeight()
    // imePadding: an on-screen keyboard shrinks the panel, so the field being typed in scrolls into view.
    Column(modifier.imePadding().then(sized).appear(if (over) 20.dp else 0.dp, ms = DsMotion.SLOW_MS).background(if (drawer) c.surface else c.surfaceRaised, shape).border(1.dp, c.outline, shape).semantics { paneTitle = Words.say(title) }.arrowKeyFocus()) {
        Row(Modifier.fillMaxWidth().padding(start = DsSpace.xs, end = DsSpace.xs, top = DsSpace.xs), verticalAlignment = Alignment.CenterVertically) {
            if (onBack != null) DsIconButton(DsIcon.Back, onBack, name = "Back", shortcut = "Esc")
            val lead = Modifier.padding(start = if (onBack == null) DsSpace.sm else 0.dp)
            if (subtitle == null) Text(title, style = DsType.section, color = c.onSurface, modifier = Modifier.weight(1f).then(lead).semantics { heading() }, maxLines = 1)
            else Row(Modifier.weight(1f).then(lead), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(DsSpace.sm)) {
                Text(title, style = DsType.section, color = c.onSurface, maxLines = 1)
                Text(subtitle, style = DsType.body, color = c.onSurfaceMuted, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
            }
            headerActions()
            DsIconButton(DsIcon.Close, onClose, name = "Close $title", shortcut = "Esc")
        }
        content()
    }
}

/** The scrolling body of a sheet. */
@Composable
internal fun ColumnScope.SheetScroll(
    /** A soft fade at the foot while there is more below (the Desk's sheets). */
    fade: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    val scroll = rememberScrollState()
    val surface = Ds.colors.surfaceRaised
    val faded = if (!fade) Modifier else Modifier.drawWithContent {
        drawContent()
        if (scroll.canScrollForward) {
            val h = DeskTrays.FADE.toPx()
            drawRect(Brush.verticalGradient(listOf(surface.copy(alpha = 0f), surface), size.height - h, size.height), Offset(0f, size.height - h), Size(size.width, h))
        }
    }
    Column(
        Modifier.weight(1f, fill = false).then(faded).verticalScroll(scroll).padding(horizontal = DsSpace.md).padding(top = DsSpace.xs, bottom = DsSpace.md),
        verticalArrangement = Arrangement.spacedBy(DsSpace.sm + 4.dp), content = content,
    )
}

/** On the Desk, related controls of a sheet stand together in a card; elsewhere they stay in the sheet as they are. */
@Composable
internal fun DeskGroup(content: @Composable () -> Unit) {
    val c = Ds.colors
    val shape = RoundedCornerShape(DeskRadius.panel)
    Column(
        Modifier.fillMaxWidth().background(c.surface, shape).border(1.dp, c.outline, shape).padding(DsSpace.sm + 4.dp),
        verticalArrangement = Arrangement.spacedBy(DsSpace.sm + 4.dp),
    ) { content() }
}

/**
 * A question inside a sheet, in place of a second dialog: what will happen, then Cancel and the action. Esc cancels.
 */
@Composable
internal fun InlineConfirm(message: String, confirm: String, onCancel: () -> Unit, onConfirm: () -> Unit) {
    val c = Ds.colors
    TrackLayer(onCancel)
    Column(
        Modifier.fillMaxWidth().background(c.surfaceSunken, DsShape.small).border(1.dp, c.outline, DsShape.small).padding(DsSpace.sm)
            .semantics { paneTitle = Words.say("Confirm") },
        verticalArrangement = Arrangement.spacedBy(DsSpace.xs),
    ) {
        Text(message, style = DsType.body, color = c.onSurface)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(DsSpace.sm, Alignment.End)) {
            DsButton("Cancel", onCancel, kind = DsButtonKind.Quiet)
            DsButton(confirm, onConfirm, kind = DsButtonKind.Danger)
        }
    }
}

/** While a text field inside has the focus, single-key shortcuts are off (the letters are being typed). */
@Composable
internal fun Modifier.tracksTyping(shell: ShellState): Modifier {
    val token = remember { Any() }
    DisposableEffect(token) { onDispose { shell.typingIn.remove(token) } }
    return onFocusChanged { if (it.hasFocus) shell.typingIn.add(token) else shell.typingIn.remove(token) }
}

/** A one-line field of a sheet or the find bar: 40 dp (48 for a finger). [label] is its accessible name and placeholder. */
@Composable
internal fun ShellField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    shell: ShellState,
    modifier: Modifier = Modifier,
    fieldModifier: Modifier = Modifier,
    leading: DsIcon? = null,
    onDone: (() -> Unit)? = null,
) {
    val c = Ds.colors
    val finger = LocalFingerSized.current
    BasicTextField(
        value = value, onValueChange = onValueChange, singleLine = true, textStyle = DsType.body.copy(color = c.onSurface), cursorBrush = SolidColor(c.accent),
        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(imeAction = androidx.compose.ui.text.input.ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { onDone?.invoke() }),
        modifier = modifier.leavesWithKeyboard().tracksTyping(shell).then(fieldModifier).semantics { contentDescription = Words.say(label) },
        decorationBox = { inner ->
            Row(
                Modifier.fillMaxWidth().heightIn(min = if (finger) DsSize.touch else DsSize.control).background(c.surfaceSunken, DsShape.small)
                    .border(1.dp, c.outline, DsShape.small).padding(horizontal = DsSpace.sm),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(DsSpace.sm),
            ) {
                if (leading != null) DsIconImage(leading, c.onSurfaceMuted, Modifier.size(DsSize.iconChrome))
                Box(Modifier.weight(1f)) {
                    if (value.isEmpty()) Text(label, style = DsType.body, color = c.onSurfaceMuted, maxLines = 1)
                    inner()
                }
            }
        },
    )
}
