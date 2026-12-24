package app.anotelly.core.ui.shell

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import app.anotelly.core.ui.design.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import app.anotelly.core.ui.*
import app.anotelly.core.ui.design.*

/** A top bar button on its own disc. */
@Composable
private fun TopButton(id: String, icon: DsIcon, ctx: ShellContext, acts: List<ShellAction>) {
    val a = acts.by(id)
    val shell = ctx.shell
    val input = LocalInputModeManager.current
    val onClick: () -> Unit = when (id) {
        "more" -> { { shell.openMore(fromKeyboard = input.inputMode == InputMode.Keyboard) } }
        "pages" -> { {
            ctx.editor.pagesKeyboardFocusRequested = input.inputMode == InputMode.Keyboard
            a.run()
        } }
        else -> a.run
    }
    DeskDisc(DsSize.touch, deskTokens(Ds.colors.dark).barDisc) {
        // The first-run tips point at these.
        DsIconButton(
            icon, onClick, name = a.name, enabled = a.enabled || id == "more", shortcut = a.shortcut,
            selected = id == "more" && ctx.shell.moreOpen || id == "sidePanel" && ctx.app.settings.sidePanelOpen, toggle = false, iconSize = DsSize.iconChrome,
            onLongClick = if (id == "undo") acts.by("history").run else null, shape = DsShape.full,
            modifier = when (id) {
                "more" -> Modifier.anchor(shell.anchors, id).focusRequester(shell.moreTriggerFocus)
                "undo" -> Modifier.anchor(shell.anchors, id)
                else -> Modifier
            },
        )
    }
}

@Composable
private fun DeskTitle(ctx: ShellContext, acts: List<ShellAction>, modifier: Modifier) {
    val rename = acts.by("rename")
    Box(
        modifier.heightIn(min = DsSize.touch).clickable(role = Role.Button, onClick = rename.run)
            .semantics { contentDescription = rename.name; stateDescription = ctx.editor.title }.padding(horizontal = DsSpace.sm),
        contentAlignment = Alignment.CenterStart,
    ) { Text(ctx.editor.title, style = DsType.section, color = Ds.colors.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis) }
}

/** Back, title, Find, Pages, Share, More on the desk; Undo and Redo only when [history] (the shelf has no room for them). With [shelf] the two share one row. */
@Composable
private fun DeskTopBar(layout: ShellLayout, ctx: ShellContext, acts: List<ShellAction>, history: Boolean, shelf: (@Composable RowScope.() -> Unit)?) {
    val page = Ds.colors
    OnBand { TopBarOnBand(page, layout, ctx, acts, history, if (shelf == null) null else ({ val row = this; CompositionLocalProvider(LocalDsColors provides page) { row.shelf() } })) }
}

@Composable
private fun TopBarOnBand(page: DsColors, layout: ShellLayout, ctx: ShellContext, acts: List<ShellAction>, history: Boolean, shelf: (@Composable RowScope.() -> Unit)?) {
    val overflow = layout.topBarOverflow(history, ctx.editor.canFind, ctx.shell.dockAllowed, ctx.editor.live != null, shelf != null)
    Column(Modifier.fillMaxWidth().zIndex(1f).background(Ds.colors.background).windowInsetsPadding(WindowInsets.statusBars.union(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal)))) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = if (shelf != null) (DeskLayout.ROW + 8).dp else TOP_BAR_HEIGHT).padding(horizontal = DeskLayout.MARGIN.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TopButton("back", DsIcon.Back, ctx, acts)
            when {
                shelf != null -> DeskTitle(ctx, acts, Modifier.widthIn(max = 160.dp))
                layout.narrowTopBar -> Spacer(Modifier.weight(1f))
                else -> DeskTitle(ctx, acts, Modifier.weight(1f))
            }
            if (history && "undo" !in overflow) TopButton("undo", DsIcon.Undo, ctx, acts)
            if (history && "redo" !in overflow) TopButton("redo", DsIcon.Redo, ctx, acts)
            shelf?.invoke(this)
            if (ctx.editor.canFind && "find" !in overflow) TopButton("find", DsIcon.Search, ctx, acts)
            LiveButton(ctx, page)
            if ("pages" !in overflow) TopButton("pages", DsIcon.Pages, ctx, acts)
            if ("share" !in overflow) TopButton("share", DsIcon.Export, ctx, acts)
            if (ctx.shell.dockAllowed && "sidePanel" !in overflow) TopButton("sidePanel", DsIcon.SidePanel, ctx, acts)
            TopButton("more", DsIcon.MoreHorizontal, ctx, acts)
        }
        if (layout.narrowTopBar) DeskTitle(ctx, acts, Modifier.fillMaxWidth())
    }
}

/**
 * Keeps tabs beside the current page as it moves: they stay at the top of the window while the page is there too, start lower with a page
 * that starts lower, and leave upwards with a page that ends. [top] is where they would stand, in the canvas's own pixels.
 */
internal fun Modifier.besidePage(vp: Viewport, top: Float) = layout { measurable, c ->
    val p = measurable.measure(c)
    layout(p.width, p.height) {
        val page = vp.currentPage
        var y = 0f
        if (page in 0 until vp.layout.size) {
            val from = vp.pageOriginY(page); val to = from + vp.layout.heights[page] * vp.scale
            y = minOf(maxOf(top, from), to - p.height) - top
        }
        p.place(0, y.toInt())
    }
}

/** A tab's words: "p2 Exam", or "Page 2" for a bookmark without a title of its own. */
internal fun bookmarkLabel(title: String, page: Int): String =
    // A title the app made ("Page 2", stale after pages move) says nothing the number does not.
    if (title.isBlank() || Regex("Page \\d+").matches(title)) "Page $page" else "p$page $title"

/**
 * One tab per real bookmark, attached to the current page's right edge and never over the paper: when the page reaches
 * past the page area the tabs stay in the column beside it. Nothing at all without bookmarks.
 */
@Composable
internal fun BoxScope.BookmarkTabs(ctx: ShellContext, /** Moves the tabs' area down with the page area, where that does not start at the top. */ clear: Modifier = Modifier) {
    val editor = ctx.editor
    @Suppress("UNUSED_EXPRESSION") editor.version
    val marks = editor.bookmarkRows()
    if (marks.isEmpty()) return
    val skin = deskTokens(Ds.colors.dark)
    val vp = editor.viewport
    val shape = RoundedCornerShape(topEnd = DeskRadius.paper, bottomEnd = DeskRadius.paper)
    BoxWithConstraints(Modifier.matchParentSize().then(clear)) {
        val room = constraints.maxWidth
        val column = with(LocalDensity.current) { DsSize.touch.roundToPx() }
        Column(
            Modifier.offset {
                val page = vp.currentPage
                val right = if (page in 0 until vp.layout.size) vp.pageOriginX(page) + vp.layout.widths[page] * vp.scale else room.toFloat()
                IntOffset(right.toInt().coerceIn(0, (room - column).coerceAtLeast(0)), 0)
            }.padding(top = DsSpace.xl + DsSpace.sm, bottom = DsSpace.lg).besidePage(vp, with(LocalDensity.current) { (DsSpace.xl + DsSpace.sm).toPx() }).verticalScroll(rememberScrollState()).blocksPen(editor, "bookmarkTabs"),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            for ((n, m) in marks.withIndex()) {
                Box(
                    Modifier.width(DsSize.touch).height(108.dp)
                        .clickable(role = Role.Button) { vp.animateToPage(m.pageNumber - 1) }
                        .semantics(mergeDescendants = true) { contentDescription = Words.say("Bookmark: ${m.title}, page ${m.pageNumber}") },
                ) {
                    Box(
                        Modifier.width(40.dp).fillMaxHeight().dsShadow(DsElevation.Sheet, shape).background(skin.tabs[n % skin.tabs.size], shape),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            bookmarkLabel(m.title, m.pageNumber), style = DsType.bodyStrong, color = skin.onTab, maxLines = 1,
                            overflow = TextOverflow.Ellipsis, modifier = Modifier.sideways().padding(horizontal = 6.dp),
                        )
                    }
                }
            }
        }
    }
}

/** Turns text a quarter turn, reading top to bottom ([up]: bottom to top): it is measured with the width and height swapped. */
internal fun Modifier.sideways(up: Boolean = false) = layout { measurable, c ->
    val p = measurable.measure(Constraints(maxWidth = c.maxHeight, maxHeight = c.maxWidth))
    layout(p.height, p.width) { p.place((p.height - p.width) / 2, (p.width - p.height) / 2) }
}.graphicsLayer { rotationZ = if (up) -90f else 90f }

/**
 * The Desk layout around the page (docs/features/desk-shell.md): top bar, shelf on one of four edges, bookmark tabs, the
 * sheets beside the page and the tool trays. The shelf and bars sit beside the page area, never over it.
 */
@Composable
internal fun DeskBody(
    d: DeskLayout,
    layout: ShellLayout,
    ctx: ShellContext,
    acts: List<ShellAction>,
    hidden: Boolean,
    panel: SidePanel?,
    sidePanel: @Composable (SidePanel, ShellLayout, Modifier, Dp) -> Unit,
    windowHeight: Dp,
    dock: Boolean,
    pageBox: @Composable (Modifier) -> Unit,
) {
    val editor = ctx.editor
    val edge = d.edge
    val marked by remember(editor) { derivedStateOf { editor.version; editor.bookmarkRows().isNotEmpty() } }
    // The bars on the sides the shelf is not on still keep clear of the system's navigation bar.
    val sides = when (edge) {
        ShelfEdge.Bottom -> WindowInsetsSides.Horizontal
        ShelfEdge.Left -> WindowInsetsSides.Bottom + WindowInsetsSides.Right
        ShelfEdge.Right -> WindowInsetsSides.Bottom + WindowInsetsSides.Left
        ShelfEdge.Top -> WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal
    }
    Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.navigationBars.only(sides))) {
        val find = editor.pdfPanel == PdfTab.Search && editor.canFind
        // Android's own bars take the place of the floating bars and the shelf (docs/features/android-clean-ui.md).
        val simple = LocalAndroidUi.current && ctx.app.settings.simpleBar
        val split = simple && AndroidBar.bars(layout.widthDp, layout.heightDp) == AndroidBar.Bars.Foot
        val rail = simple && AndroidBar.rail(layout.widthDp)
        if (simple) SideEffect { ctx.shell.toolsAtFoot = split; ctx.shell.footCover = 0f }
        val float = !simple && ctx.app.settings.floatingBar
        val shelved = !simple && !float
        val merged = d.mergedTopBar && !find
        if (!hidden && float) { if (find) DeskFindBar(layout, ctx) }
        else if (!hidden) {
            if (find) DeskFindBar(layout, ctx)
            else if (simple) AndroidTopBar(layout, ctx, acts)
            else DeskTopBar(layout, ctx, acts, !d.undoRedoInShelf, if (merged) ({ DeskShelf(d, ctx, acts, Modifier.weight(1f).padding(horizontal = DsSpace.xs), merged = true) }) else null)
            if (shelved && edge == ShelfEdge.Top && !merged) DeskShelf(d, ctx, acts, Modifier.fillMaxWidth())
        }
        if (hidden || !float) SoundBar(ctx, modifier = if (float) Modifier.windowInsetsPadding(WindowInsets.statusBars) else Modifier)
        Row(Modifier.weight(1f).fillMaxWidth()) {
            if (!hidden && shelved && edge == ShelfEdge.Left) DeskShelf(d, ctx, acts)
            if (!hidden && rail && layout.mirrored) AndroidRail(layout, ctx, acts)
            val panelLeft = edge == ShelfEdge.Right
            // The docked panel stands on the side away from the shelf, beside the page area and never over it.
            val dockLeft = edge == ShelfEdge.Right || (edge != ShelfEdge.Left && layout.mirrored)
            if (!hidden && dock && dockLeft) DeskDock(layout, ctx)
            if (panel != null && !overPage(layout, panel) && panelLeft) sidePanel(panel, layout, Modifier, Dp.Unspecified)
            // The tray is drawn in this box only, so it can never cover the shelf or leave the window.
            Box(Modifier.weight(1f).fillMaxHeight()) {
                Column(Modifier.fillMaxSize()) {
                    Box(Modifier.weight(1f).fillMaxWidth()) {
                        // On a phone the floating bars must not lie on the page: it gets the room between them.
                        val docked = !hidden && float && layout.phone
                        val clear = if (!docked) Modifier else Modifier.windowInsetsPadding(WindowInsets.statusBars.union(WindowInsets.displayCutout.only(WindowInsetsSides.Top)))
                            .padding(top = (FloatingLayout.HEIGHT + 2 * FloatingLayout.MARGIN).dp, bottom = if (ctx.shell.toolsAtFoot) (FloatingLayout.HEIGHT + 2 * FloatingLayout.MARGIN).dp else 0.dp)
                        Row(Modifier.fillMaxSize().then(clear)) {
                            pageBox(Modifier.weight(1f).fillMaxHeight())
                            // Room beside the page area for the tabs when the page reaches its edge.
                            if (!hidden && marked) Spacer(Modifier.width(DsSize.touch))
                        }
                        if (!hidden) BookmarkTabs(ctx, clear)
                        if (!hidden && float) FloatingBars(ctx, acts, docked = layout.phone)
                        // The Pages drawer takes the full width, over the tabs and their column.
                        if (panel == SidePanel.Pages) sidePanel(panel, layout, Modifier.align(Alignment.BottomCenter), windowHeight)
                    }
                    if (!hidden && editor.pageStudy) PageStudyBar(ctx)
                    else if (!hidden && shelved && !d.chipsInShelf) StatusRow(layout, ctx, acts, d)
                }
                val pop = ctx.shell.popover
                if (!hidden && pop != null) DeskPopover(pop, if (simple) { if (split) ShelfEdge.Bottom else ShelfEdge.Top } else if (!float) edge else if (ctx.shell.toolsAtFoot && pop != "insert") ShelfEdge.Bottom else ShelfEdge.Top, ctx, acts)
            }
            if (panel != null && !overPage(layout, panel) && !panelLeft) sidePanel(panel, layout, Modifier, Dp.Unspecified)
            if (!hidden && dock && !dockLeft) DeskDock(layout, ctx)
            if (!hidden && shelved && edge == ShelfEdge.Right) DeskShelf(d, ctx, acts)
            if (!hidden && rail && !layout.mirrored) AndroidRail(layout, ctx, acts)
        }
        if (!hidden && shelved && edge == ShelfEdge.Bottom) DeskShelf(d, ctx, acts, Modifier.fillMaxWidth())
        if (!hidden && split) AndroidToolBar(layout, ctx, acts)
    }
}
