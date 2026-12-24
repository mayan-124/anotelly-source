package app.anotelly.core.ui.shell

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.anotelly.core.ui.*
import app.anotelly.core.ui.design.*

/** Android's slim bars (docs/features/android-clean-ui.md). The sizes and what fits are pure, so they are tested without a window. */
internal object AndroidBar {
    const val HEIGHT = 56f
    /** Below this width the tools have a bar of their own at the foot, under the thumb. */
    const val SPLIT_BELOW = 600f
    /** A window this short (a phone on its side) has one bar, so the page keeps its height. */
    const val SHORT_BELOW = 480f
    const val CELL = 48f
    /** A tablet's buttons have room for their names at ease. */
    const val WIDE_CELL = 56f
    /** On a phone held upright Back, Undo, Redo, Pages and More are always above the page. */
    private const val EDGE_BUTTONS = 5
    /** Back and More: all that stands beside the tools when the other buttons have a bar of their own. */
    private const val TOP_BUTTONS = 2
    private const val TITLE = 96f
    private const val GAPS = 20f
    /** The tools most people use. One bar is only chosen when they all stand in it. */
    private const val MAIN_TOOLS = 7

    enum class Bars { Foot, TwoRows, One }

    private fun short(height: Float) = height > 0f && height < SHORT_BELOW
    fun cell(width: Float, height: Float) = if (width < SPLIT_BELOW || short(height)) CELL else WIDE_CELL
    fun bars(width: Float, height: Float) = when {
        width < SPLIT_BELOW -> Bars.Foot
        short(height) || width >= (TOP_BUTTONS + MAIN_TOOLS + 3) * WIDE_CELL + TITLE + GAPS -> Bars.One
        else -> Bars.TwoRows
    }

    /** Every window but a phone held upright has room for a bar down the side. */
    fun rail(width: Float) = width >= SPLIT_BELOW

    /** How many of the finger switch and Add page, in that order, a phone held upright also has above the page. */
    fun extras(width: Float): Int = ((width - 8f - 64f) / CELL - EDGE_BUTTONS).toInt().coerceIn(0, 2)

    /** How many tools a bar has room for, beside Add, the ink colour and, with [live], Beautify. */
    fun slots(width: Float, height: Float, live: Boolean): Int {
        val cell = cell(width, height)
        val fixed = 2 + if (live) 1 else 0
        val room = if (bars(width, height) == Bars.One) width - TOP_BUTTONS * cell - GAPS - TITLE else width - 6f
        return ((room / cell).toInt() - fixed).coerceAtLeast(2)
    }

    /** The tools in the bar and the ones under Add, of [tools] with room for [slots]. The tool in hand always has a place. */
    fun fit(tools: List<String>, slots: Int, inHand: String?): Pair<List<String>, List<String>> {
        if (tools.size <= slots) return tools to emptyList()
        var shown = tools.take(slots)
        if (inHand != null && inHand in tools && inHand !in shown) shown = shown.dropLast(1) + inHand
        return shown to tools.filter { it !in shown }
    }

    /** Quick colours that fit a tablet's bar beside [tools] tools; none rather than one or two. */
    fun colours(width: Float, height: Float, tools: Int, live: Boolean, wanted: Int, quickCell: Float): Int {
        val bars = bars(width, height)
        if (bars == Bars.Foot) return 0
        val cell = cell(width, height)
        val beside = if (bars == Bars.One) TOP_BUTTONS * cell + GAPS + TITLE else 8f
        val used = beside + (tools + 2 + if (live) 1 else 0) * cell
        return minOf(wanted, ((width - used) / quickCell).toInt()).let { if (it < 3) 0 else it }
    }
}

/** The short name under each button. */
private val TOOL_NAMES = mapOf(
    "pen" to "Pen", "highlighter" to "Highlight", "eraser" to "Eraser", "lasso" to "Select", "shape" to "Shapes", "text" to "Text",
    "sticker" to "Sticker", "picture" to "Picture", "card" to "Card", "tape" to "Tape", "fill" to "Fill", "laser" to "Laser",
    "eyedropper" to "Dropper", ShellItems.CONTEXT_SLOT to "PDF text",
)

/** A button's name under its picture, so nobody has to guess. Large text grows it only a little: the bar keeps its height. */
@Composable
internal fun ButtonName(word: String, color: Color) = CappedFontScale(1.1f) {
    Text(word, style = DsType.caption.copy(fontSize = 11.sp, lineHeight = 13.sp), color = color, maxLines = 1, softWrap = false)
}

/** A button of the bars: its picture with its name under it, filled behind when it is on. */
@Composable
internal fun BarItem(
    name: String, word: String, cell: Float, onClick: () -> Unit, modifier: Modifier = Modifier, on: Boolean = false, enabled: Boolean = true,
    select: DsSelect = DsSelect.None, role: Role = Role.Button, shortcut: String? = null, onLongClick: (() -> Unit)? = null,
    picture: @Composable (Color) -> Unit,
) {
    val c = Ds.colors
    DsTarget(
        name = name, onClick = onClick, modifier = modifier, onLongClick = onLongClick, enabled = enabled, selected = on, select = select, role = role,
        shortcut = shortcut, shape = DsShape.full, visualHeight = 52.dp, visualMinWidth = (cell - 4).dp, touchHeight = AndroidBar.HEIGHT.dp, touchWidth = cell.dp,
        look = { i -> DsLook(stateColor(if (on) c.accentSoft else Color.Transparent, if (on) c.onAccentSoft else c.onSurface, i)) },
    ) { i ->
        val ink = when { !i.enabled -> c.disabled(c.onSurface); on -> c.onAccentSoft; else -> c.onSurface }
        Column(Modifier.width((cell - 2).dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(2.dp)) {
            picture(ink)
            ButtonName(word, ink)
        }
    }
}

private val TOOL_ICONS = mapOf(
    "pen" to DsIcon.Pen, "highlighter" to DsIcon.Highlighter, "eraser" to DsIcon.Eraser, "lasso" to DsIcon.Lasso, "shape" to DsIcon.Shapes, "text" to DsIcon.Text,
    "sticker" to DsIcon.Sticker, "picture" to DsIcon.Image, "card" to DsIcon.Cards, "tape" to DsIcon.Tape, "fill" to DsIcon.Bucket, "laser" to DsIcon.Laser,
    "eyedropper" to DsIcon.Eyedropper, ShellItems.CONTEXT_SLOT to DsIcon.TextSelect,
)

/** The tools of this window: the shelf's, and the one in hand when it is not among them (taken from Add or More). */
private fun barCandidates(ctx: ShellContext): Pair<List<String>, String?> {
    val t = ctx.editor.tools
    // Pictures are used enough to stand outside, unless the writer arranged the tools their own way.
    val own = ctx.app.settings.shelfTools
    val tools = deskTools(ctx.editor.pdfText != null, if (own == ShelfTools.default) own + "picture" else own)
    tools.firstOrNull { inHand(t, it, tools) }?.let { return tools to it }
    val extra = listOf("fill", "laser", "eyedropper", "sticker", "picture", "tape", "card").filter { it !in tools }.firstOrNull { t.tool in toolsOf(it) }
    return (if (extra == null) tools else tools + extra) to extra
}

/** The oval ground of a bar, as the floating bars have it. */
private fun Modifier.oval(c: DsColors): Modifier {
    val shape = RoundedCornerShape((AndroidBar.HEIGHT / 2).dp)
    return dsShadow(DsElevation.Floating, shape).background(c.surfaceRaised, shape).border(1.dp, c.outline, shape).clip(shape)
}

/** The strip a bar's oval lies in: the desk, in room of its own, so a bar never covers the page. */
@Composable
private fun BarStrip(insets: WindowInsets, content: @Composable ColumnScope.() -> Unit) =
    Column(Modifier.fillMaxWidth().background(LocalPaperColors.current.desk).windowInsetsPadding(insets), horizontalAlignment = Alignment.CenterHorizontally, content = content)

/**
 * The bar above the page: Back, the title and page, and More. A tablet has its tools here too (in a second row when the window
 * is narrow) and its other buttons down the side; a phone held upright has those here and its tools at the foot.
 */
@Composable
internal fun AndroidTopBar(layout: ShellLayout, ctx: ShellContext, acts: List<ShellAction>) {
    val bars = AndroidBar.bars(layout.widthDp, layout.heightDp)
    val cell = AndroidBar.cell(layout.widthDp, layout.heightDp)
    val rail = AndroidBar.rail(layout.widthDp)
    val extras = AndroidBar.extras(layout.widthDp)
    val input = LocalInputModeManager.current
    BarStrip(WindowInsets.statusBars.union(WindowInsets.displayCutout.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 3.dp, vertical = 4.dp).height(AndroidBar.HEIGHT.dp).oval(Ds.colors), verticalAlignment = Alignment.CenterVertically) {
            BarButton(ctx, "back", "Back", DsIcon.Back, acts.by("back"), cell)
            BarTitle(ctx, Modifier.weight(1f))
            if (bars == AndroidBar.Bars.One) {
                ToolItems(layout, ctx, acts).forEach { it() }
                Box(Modifier.padding(horizontal = 6.dp).size(1.dp, 28.dp).background(Ds.colors.outline))
            }
            if (!rail) {
                UndoRedo(ctx, acts, cell)
                if (extras >= 1) FingerSwitch(ctx, acts, cell)
                if (extras >= 2) BarButton(ctx, "addPage", "Add page", DsIcon.AddPage, acts.by("addPage"), AndroidBar.WIDE_CELL)
                PagesButton(ctx, acts, cell)
            }
            val more = acts.by("more")
            Box(Modifier.anchor(ctx.shell.anchors, "more")) {
                BarItem(
                    more.name, "More", cell, { ctx.shell.openMore(fromKeyboard = input.inputMode == InputMode.Keyboard) },
                    Modifier.focusRequester(ctx.shell.moreTriggerFocus), on = ctx.shell.moreOpen, shortcut = more.shortcut,
                ) { DsIconImage(DsIcon.More, it, Modifier.size(24.dp)) }
            }
        }
        if (bars == AndroidBar.Bars.TwoRows) Row(Modifier.padding(bottom = 4.dp).height(AndroidBar.HEIGHT.dp).oval(Ds.colors).padding(horizontal = 3.dp), Arrangement.Center, Alignment.CenterVertically) {
            ToolItems(layout, ctx, acts).forEach { it() }
        }
    }
}

/**
 * The second bar, down the side away from the writing hand's rest: Undo, Redo, what a finger does, Add page, Pages and Share.
 * It stands beside the page, never on it, and starts at the top, clear of a resting palm.
 */
@Composable
internal fun AndroidRail(layout: ShellLayout, ctx: ShellContext, acts: List<ShellAction>) {
    val cell = AndroidBar.WIDE_CELL // "Add page" needs the room, and the side has it
    val c = Ds.colors
    val side = if (layout.mirrored) WindowInsetsSides.Left else WindowInsetsSides.Right
    Box(Modifier.fillMaxHeight().background(LocalPaperColors.current.desk).windowInsetsPadding(WindowInsets.navigationBars.union(WindowInsets.displayCutout).only(side)).padding(horizontal = 4.dp, vertical = 4.dp)) {
        // The oval is as long as its buttons; a window too short for them scrolls it.
        Column(Modifier.width((cell + 8).dp).oval(c).verticalScroll(rememberScrollState()).padding(vertical = DsSpace.sm), horizontalAlignment = Alignment.CenterHorizontally) {
            UndoRedo(ctx, acts, cell)
            Box(Modifier.padding(vertical = 4.dp).size(28.dp, 1.dp).background(c.outline))
            FingerSwitch(ctx, acts, cell)
            BarButton(ctx, "addPage", "Add page", DsIcon.AddPage, acts.by("addPage"), cell)
            PagesButton(ctx, acts, cell)
            // A phone on its side has no height to spare; Share is in More there.
            if (layout.heightDp >= AndroidBar.SHORT_BELOW) BarButton(ctx, "share", "Share", DsIcon.Export, acts.by("share"), cell)
        }
    }
}

@Composable
private fun UndoRedo(ctx: ShellContext, acts: List<ShellAction>, cell: Float) {
    BarButton(ctx, "undo", "Undo", DsIcon.Undo, acts.by("undo"), cell, onLongClick = acts.by("history").run)
    BarButton(ctx, "redo", "Redo", DsIcon.Redo, acts.by("redo"), cell)
}

/** What a finger does is in sight, because it changes what a touch on the page means. */
@Composable
private fun FingerSwitch(ctx: ShellContext, acts: List<ShellAction>, cell: Float) {
    val app = ctx.app
    val draws = app.fingerDraws
    BarItem(inputModeName(app), if (draws) "Write" else "Scroll", cell, acts.by("inputMode").run, on = draws, select = DsSelect.Toggle, role = Role.Switch) {
        DsIconImage(inputDeviceIcon(app), it, Modifier.size(24.dp), solid = draws)
    }
}

@Composable
private fun PagesButton(ctx: ShellContext, acts: List<ShellAction>, cell: Float) {
    val input = LocalInputModeManager.current
    val pages = acts.by("pages")
    BarButton(ctx, "pages", "Pages", DsIcon.Pages, pages, cell) { ctx.editor.pagesKeyboardFocusRequested = input.inputMode == InputMode.Keyboard; pages.run() }
}

/** A narrow window's tools, at the foot. */
@Composable
internal fun AndroidToolBar(layout: ShellLayout, ctx: ShellContext, acts: List<ShellAction>) {
    BarStrip(WindowInsets.navigationBars.union(WindowInsets.displayCutout.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal))) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 3.dp, vertical = 4.dp).height(AndroidBar.HEIGHT.dp).oval(Ds.colors), Arrangement.SpaceEvenly, Alignment.CenterVertically) {
            val items = ToolItems(layout, ctx, acts)
            // A left-handed writer reaches the pens from the other side.
            (if (layout.mirrored) items.asReversed() else items).forEach { it() }
        }
    }
}

/** The tools, Beautify while writing, quick colours, the ink colour and Add, in that order. */
@Composable
private fun ToolItems(layout: ShellLayout, ctx: ShellContext, acts: List<ShellAction>): List<@Composable () -> Unit> {
    val e = ctx.editor
    val live = e.live != null
    val cell = AndroidBar.cell(layout.widthDp, layout.heightDp)
    val (all, hand) = barCandidates(ctx)
    val (shown, rest) = AndroidBar.fit(all, AndroidBar.slots(layout.widthDp, layout.heightDp, live), hand)
    SideEffect { ctx.shell.barOverflow = rest }
    val settings = ctx.app.settings
    val wanted = if (settings.quickInkShown) settings.quickInk(writingTool(e.tools) == Tool.Highlighter).colours.size else 0
    val colours = AndroidBar.colours(layout.widthDp, layout.heightDp, shown.size, live, wanted, DeskLayout.quickCell(true))
    return buildList {
        for (id in shown) add { key(id) { BarTool(ctx, acts, id, all, cell) } }
        if (live) add { BarBeautify(ctx, cell) }
        if (colours > 0) add { Row(verticalAlignment = Alignment.CenterVertically) { QuickInkCells(DeskLayout(ShelfEdge.Bottom, false, false, true, AndroidBar.CELL, 40f, colours, false), ctx) } }
        // With the colours in sight a dot would repeat one of them; the pen in hand opens width and every colour.
        if (colours == 0) add { InkDot(ctx, cell) }
        add {
            Box(Modifier.anchor(ctx.shell.anchors, "insert")) {
                val open = ctx.shell.popover == "insert"
                BarItem("Add", "Add", cell, { ctx.shell.closeMenus(); ctx.shell.popover = if (open) null else "insert" }, on = open) {
                    DsIconImage(DsIcon.Add, it, Modifier.size(24.dp))
                }
            }
        }
    }
}

/** Beautify while I write: on is shown by the highlight, the button opens its settings. */
@Composable
private fun BarBeautify(ctx: ShellContext, cell: Float) {
    val live = ctx.editor.live ?: return
    val shell = ctx.shell
    val c = Ds.colors
    Box(Modifier.anchor(shell.anchors, "live")) {
        BarItem(
            if (live.on) "Beautify while I write, on" else "Beautify while I write", "Beautify", cell,
            { shell.closeMenus(); shell.liveOpen = !shell.liveOpen }, on = live.on, shortcut = "F7",
        ) { DsIconImage(DsIcon.LiveText, it, Modifier.size(24.dp), solid = live.on) }
        LiveMenu(ctx, c)
    }
}

@Composable
private fun BarButton(ctx: ShellContext, id: String, word: String, icon: DsIcon, a: ShellAction, cell: Float, onLongClick: (() -> Unit)? = null, run: () -> Unit = a.run) {
    Box(Modifier.anchor(ctx.shell.anchors, id)) {
        BarItem(a.name, word, cell, run, enabled = a.enabled, shortcut = a.shortcut, onLongClick = onLongClick) { DsIconImage(icon, it, Modifier.size(24.dp)) }
    }
}

/** The notebook's title over the page number; a tap renames the notebook. */
@Composable
private fun BarTitle(ctx: ShellContext, modifier: Modifier) {
    val c = Ds.colors
    val vp = ctx.editor.viewport
    val page by remember(vp) { derivedStateOf { vp.currentPage } }
    val count by remember(vp) { derivedStateOf { vp.layout.size } }
    val title = ctx.editor.title.ifBlank { "Untitled" }
    BoxWithConstraints(modifier) {
        if (maxWidth < 56.dp) return@BoxWithConstraints
        DsTarget(
            name = "Rename ${ctx.editor.title}", onClick = { ctx.shell.closeMenus(); ctx.shell.renameOpen = true }, tooltip = false, fillWidth = true,
            shape = DsShape.small, visualHeight = 48.dp, touchHeight = 48.dp, look = { i -> DsLook(stateColor(Color.Transparent, c.onSurface, i)) },
        ) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 6.dp)) {
                Verbatim(title, style = DsType.bodyStrong, color = c.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (count > 0) Verbatim("${page + 1} / $count", style = DsType.caption, color = c.onSurfaceMuted, maxLines = 1)
            }
        }
    }
}

/** One tool: its picture, the ink it writes with, its name, and a ground behind it when it is in hand. */
@Composable
private fun BarTool(ctx: ShellContext, acts: List<ShellAction>, id: String, tools: List<String>, cell: Float) {
    val c = Ds.colors
    val t = ctx.editor.tools
    val a = acts.by(id)
    val on = inHand(t, id, tools)
    val pen = shelfPen(id)
    Box(Modifier.anchor(ctx.shell.anchors, id)) {
        BarItem(
            a.name, if (pen != null) "Pen" else TOOL_NAMES[id] ?: a.name, cell, { if (on) openTray(ctx, id) else { a.run(); ctx.shell.popover = null } },
            on = on, enabled = a.enabled, select = DsSelect.Radio, role = Role.Tab, shortcut = a.shortcut, onLongClick = { openTray(ctx, id) },
        ) { tint ->
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                if (pen != null) { // A pen with a place of its own is told apart by its drawing.
                    val ink = Color(shelfInk(t, id)).copy(alpha = 1f)
                    Canvas(Modifier.size(24.dp)) { drawToolArt(id, ink, if (c.dark) Color(0x66FFFFFF) else Color.Transparent) }
                } else DsIconImage(TOOL_ICONS[id] ?: DsIcon.Pen, tint, Modifier.size(24.dp), solid = on)
                if (pen != null || id == "pen" || id == "highlighter") Box(Modifier.size(18.dp, 3.dp).background(Color(shelfInk(t, id)).copy(alpha = 1f), DsShape.full))
            }
        }
    }
}

@Composable
private fun InkDot(ctx: ShellContext, cell: Float) {
    val c = Ds.colors
    val t = ctx.editor.tools
    val shell = ctx.shell
    val writing = writingTool(t)
    val colour = Color((if (writing == Tool.Highlighter) t.highlighterConfig else t.penConfig).color).copy(alpha = 1f)
    Box(Modifier.anchor(shell.anchors, "ink")) {
        BarItem(
            "Ink colour and width", "Colour", cell,
            { val id = if (writing == Tool.Highlighter) "highlighter" else "pen"; val was = shell.popover == id; shell.closeMenus(); t.tool = writing; shell.popover = if (was) null else id },
        ) { Box(Modifier.size(24.dp).background(colour, DsShape.full)) { Canvas(Modifier.matchParentSize()) { drawCircle(c.outlineStrong, style = androidx.compose.ui.graphics.drawscope.Stroke(2.dp.toPx())) } } }
    }
}

/** More on Android: a few named pictures; the last unfolds every action of the Desk's More. */
@Composable
internal fun AndroidMoreMenu(ctx: ShellContext, acts: List<ShellAction>, desk: DeskLayout, windowWidth: Float, maxHeight: Dp) {
    var all by remember { mutableStateOf(false) }
    if (all) { DeskMoreMenu(ctx, acts, desk, windowWidth, maxHeight, emptyList()); return }
    val app = ctx.app
    val close = { ctx.shell.moreOpen = false }
    fun item(id: String, icon: DsIcon) = acts.firstOrNull { it.id == id }?.let { a -> IconItem(a.name, shortWord(id, a.name), icon, enabled = a.enabled) { close(); a.run() } }
    val items = listOfNotNull(
        item("share", DsIcon.Export), item("addPage", DsIcon.AddPage), item("pageSetup", DsIcon.Page), item("bookmark", DsIcon.Bookmark),
        if (ctx.editor.canFind) item("find", DsIcon.Search) else null,
        item("ai", DsIcon.Spark), item("web", DsIcon.Language), item("focusMode", DsIcon.Visible),
        acts.firstOrNull { it.id == "inputMode" }?.let { a -> IconItem("${app.pointerName} draws", "Write", inputDeviceIcon(app), selected = app.fingerDraws) { a.run() } },
        item("settings", DsIcon.Settings),
        IconItem("All tools", "All tools", DsIcon.MoreHorizontal) { all = true },
    )
    DsMenuPanel(Modifier.width(304.dp).heightIn(max = maxHeight)) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = DsSpace.xs)) { IconTiles(items, 4) }
    }
}
