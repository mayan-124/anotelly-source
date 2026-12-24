package app.anotelly.core.ui.shell

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.anotelly.core.ui.*
import app.anotelly.core.ui.design.*

/** Where the two floating bars go for a window's width. Pure (docs/features/floating-toolbar.md). */
data class FloatingLayout(/** The tools have a bar of their own at the foot of the page. */ val split: Boolean, /** The most each bar may take, in dp. */ val actions: Float, val tools: Float) {
    companion object {
        const val HEIGHT = 52f; const val MARGIN = 8f; const val SPLIT_BELOW = 900f
        /** [wantActions] and [wantTools]: what the bars would like. The tools give way last. */
        fun of(width: Float, wantActions: Float, wantTools: Float): FloatingLayout {
            val room = width - 2 * MARGIN
            if (width < SPLIT_BELOW) return FloatingLayout(true, room, room)
            val both = room - MARGIN
            if (wantActions + wantTools <= both) return FloatingLayout(false, wantActions, wantTools)
            val a = (both - wantTools).coerceIn(minOf(wantActions, both * 0.36f), wantActions)
            return FloatingLayout(false, a, both - a)
        }
    }
}

/** Tools that stand in the bar as line icons; the others stand up as drawn tools. */
private val FLAT_TOOLS = mapOf("lasso" to DsIcon.Lasso, "shape" to DsIcon.Shapes, "text" to DsIcon.Text, "sticker" to DsIcon.Sticker, "picture" to DsIcon.Image, "card" to DsIcon.Cards, "tape" to DsIcon.Tape, "fill" to DsIcon.Bucket, "laser" to DsIcon.Laser, "eyedropper" to DsIcon.Eyedropper, ShellItems.CONTEXT_SLOT to DsIcon.TextSelect)

/**
 * The page's two floating bars: actions left, tools right, the page running under them (docs/features/floating-toolbar.md). They tell the
 * pen to stay off them and the page how much of its top they cover.
 */
@Composable
internal fun BoxScope.FloatingBars(ctx: ShellContext, acts: List<ShellAction>, /** The page stands between the bars, so they cover none of it. */ docked: Boolean = false) {
    val e = ctx.editor; val finger = LocalFingerSized.current; val cell = if (finger) 48f else 40f
    val insets = WindowInsets.statusBars.union(WindowInsets.displayCutout)
    BoxWithConstraints(Modifier.matchParentSize()) {
        val tools = deskTools(e.pdfText != null, ctx.app.settings.shelfTools); val flat = tools.count { it in FLAT_TOOLS }; val quick = ctx.app.settings.quickInk(writingTool(e.tools) == Tool.Highlighter).colours.size.takeIf { ctx.app.settings.quickInkShown } ?: 0
        val left = leftActions(ctx, acts)
        val dot = DeskLayout.quickCell(finger); val base = (5 + flat) * cell + (tools.size - flat) * STAND + 126f; val acting = left.size * cell + 16f
        // Colours give way before any tool or button does: they are one tap away in the ink dot too.
        val spare = maxWidth.value - 2 * FloatingLayout.MARGIN - base - if (maxWidth.value < FloatingLayout.SPLIT_BELOW) 0f else acting + FloatingLayout.MARGIN
        val dots = minOf(quick, (spare / dot).toInt()).let { if (it < 3) 0 else it }
        val f = FloatingLayout.of(maxWidth.value, acting, base + dots * dot)
        // The title has a place when nothing else needs it.
        val left0 = maxWidth.value - 2 * FloatingLayout.MARGIN - f.actions - if (f.split) 0f else f.tools + FloatingLayout.MARGIN
        val named = if (left0 < 84f) 0f else minOf(left0, 200f)
        Row(Modifier.align(Alignment.TopCenter).fillMaxWidth().windowInsetsPadding(insets).padding(FloatingLayout.MARGIN.dp), Arrangement.SpaceBetween) {
            Pill(ctx, "actions", f.actions + named) { for (a in left) { Action(ctx, acts, a, cell.dp); if (a.first == "back" && named > 0f) BookTitle(ctx, named) } }
            if (!f.split) Pill(ctx, "tools", f.tools, pinned = { MoreButton(ctx, acts, cell.dp) }) { Tools(ctx, acts, tools, cell.dp, dots) }
        }
        SoundBar(ctx, floating = true, Modifier.align(Alignment.TopCenter).windowInsetsPadding(insets).padding(top = (FloatingLayout.HEIGHT + 2 * FloatingLayout.MARGIN).dp).padding(horizontal = FloatingLayout.MARGIN.dp))
        if (f.split) Box(Modifier.align(Alignment.BottomCenter).windowInsetsPadding(WindowInsets.navigationBars).padding(FloatingLayout.MARGIN.dp)) { Pill(ctx, "tools", f.tools, pinned = { MoreButton(ctx, acts, cell.dp) }) { Tools(ctx, acts, tools, cell.dp, dots) } }
        val d = LocalDensity.current; val sound = ctx.app.sound.active(e)
        val top = (if (docked) 0 else insets.getTop(d)) + with(d) { ((if (docked) 0f else FloatingLayout.HEIGHT + 2 * FloatingLayout.MARGIN) + if (sound) DsSize.touch.value + FloatingLayout.MARGIN else 0f).dp.toPx() }; val foot = if (f.split && !docked) WindowInsets.navigationBars.getBottom(d) + with(d) { (FloatingLayout.HEIGHT + 2 * FloatingLayout.MARGIN).dp.toPx() } else 0f
        DisposableEffect(e.viewport, top) { e.viewport.topCover = top; onDispose { e.viewport.topCover = 0f } }
        SideEffect { ctx.shell.toolsAtFoot = f.split; ctx.shell.footCover = foot }
    }
}

private const val STAND = 40f

/** Always in the bar: what a page is written with. */
private val LEAN = setOf("back", "pages", "undo", "redo", "insert", "web", "ai", "share")

/** The rest is in Insert and More, one tap away, unless the whole bar is wanted (Settings, Layout). */
private fun leftActions(ctx: ShellContext, acts: List<ShellAction>): List<Pair<String, DsIcon>> = listOf(
    "back" to DsIcon.ChevronLeft, "pages" to DsIcon.Pages, "undo" to DsIcon.Undo, "redo" to DsIcon.Redo, "insert" to DsIcon.Add, "addPage" to DsIcon.AddPage, "find" to DsIcon.Search, "scan" to DsIcon.Scan,
    "record" to DsIcon.Mic, "recordings" to DsIcon.Play, "atlas" to DsIcon.Cube, "ai" to DsIcon.Spark, "web" to DsIcon.Language, "share" to DsIcon.Export,
).filter { (id, _) -> acts.any { it.id == id } && (id != "find" || ctx.editor.canFind) && (id in LEAN || ctx.app.settings.fullBar || id == "record" && ctx.app.sound.recording) }

/** The rarer tool in hand (Fill, Laser, Cover) shows itself, so its options are one tap away. */
private fun extraTool(tool: Tool): DsIcon? = when (tool) { Tool.Bucket -> DsIcon.Bucket; Tool.Laser -> DsIcon.Laser; Tool.Eyedropper -> DsIcon.Eyedropper; Tool.Cover -> DsIcon.Text; else -> null }

/** A rounded bar that floats; what does not fit scrolls sideways. */
@Composable
private fun Pill(ctx: ShellContext, name: String, most: Float, /** Always in sight at the end, whatever is scrolled. */ pinned: @Composable () -> Unit = {}, content: @Composable RowScope.() -> Unit) {
    val c = Ds.colors; val shape = RoundedCornerShape((FloatingLayout.HEIGHT / 2).dp)
    Row(
        Modifier.blocksPen(ctx.editor, "float-$name").widthIn(max = most.dp).height(FloatingLayout.HEIGHT.dp).dsShadow(DsElevation.Floating, shape).background(c.surfaceRaised, shape).border(1.dp, c.outline, shape).clip(shape)
            .padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically,
    ) { Row(Modifier.weight(1f, fill = false).horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically, content = content); pinned() }
}

@Composable
private fun Action(ctx: ShellContext, acts: List<ShellAction>, item: Pair<String, DsIcon>, cell: Dp) {
    val (id, icon) = item; val a = acts.by(id); val shell = ctx.shell; val app = ctx.app
    val on = when (id) { "ai" -> shell.aiOpen; "web" -> shell.webOpen; "atlas" -> shell.atlasOpen; "record" -> app.sound.recording; "insert" -> shell.popover == "insert"; else -> false }
    val input = LocalInputModeManager.current
    Box(Modifier.size(cell, FloatingLayout.HEIGHT.dp).anchor(shell.anchors, id), contentAlignment = Alignment.Center) {
        DsIconButton(
            icon, {
                if (id == "insert") { val was = shell.popover == "insert"; shell.closeMenus(); shell.popover = if (was) null else "insert" }
                else { if (id == "pages") ctx.editor.pagesKeyboardFocusRequested = input.inputMode == InputMode.Keyboard; a.run() }
            }, name = a.name, enabled = a.enabled, shortcut = a.shortcut, selected = on, toggle = false, iconSize = DsSize.iconChrome, shape = DsShape.full, onLongClick = if (id == "undo") acts.by("history").run else null,
        )
    }
}

@Composable
private fun RowScope.Tools(ctx: ShellContext, acts: List<ShellAction>, tools: List<String>, cell: Dp, dots: Int) {
    val t = ctx.editor.tools; val c = Ds.colors; val shell = ctx.shell
    InputModeButton(ctx, acts, cell)
    if (ctx.editor.live != null) LiveButton(ctx, c, bare = true)
    @Composable fun line() = Box(Modifier.padding(horizontal = 5.dp).size(1.dp, 26.dp).background(c.outline))
    val flat = tools.filter { it in FLAT_TOOLS }; val standing = tools.filter { it !in FLAT_TOOLS }
    for (id in flat) key(id) { Tool(ctx, acts, id, cell, FLAT_TOOLS.getValue(id), tools, flat) }
    line()
    for (id in standing) key(id) { Tool(ctx, acts, id, STAND.dp, null, tools, standing) }
    line()
    if (dots > 0) QuickInkCells(DeskLayout(ShelfEdge.Bottom, false, false, true, cell.value, STAND, dots, false), ctx)
    Box(Modifier.size(cell, FloatingLayout.HEIGHT.dp).anchor(shell.anchors, "ink"), contentAlignment = Alignment.Center) {
        val writing = writingTool(t); val colour = Color((if (writing == Tool.Highlighter) t.highlighterConfig else t.penConfig).color).copy(alpha = 1f)
        DsTarget(name = "Ink colour and width", onClick = { val id = if (writing == Tool.Highlighter) "highlighter" else "pen"; val was = shell.popover == id; shell.closeMenus(); t.tool = writing; shell.popover = if (was) null else id }, shape = DsShape.full, visualHeight = 34.dp, visualMinWidth = 34.dp, touchHeight = FloatingLayout.HEIGHT.dp, touchWidth = cell, look = { i -> DsLook(stateColor(Color.Transparent, c.onSurface, i)) }) { Box(Modifier.size(24.dp).background(colour, DsShape.full).border(2.dp, c.outlineStrong, DsShape.full)) }
    }
    val m = acts.by("moreTools"); val extra = extraTool(t.tool)
    if (extra != null || ctx.app.settings.fullBar) Box(Modifier.size(cell, FloatingLayout.HEIGHT.dp).anchor(shell.anchors, "moreTools"), contentAlignment = Alignment.Center) {
        DsIconButton(extra ?: DsIcon.Sliders, { val open = if (t.tool == Tool.Bucket) "fill" else "moreTools"; val was = shell.popover == open; shell.closeMenus(); shell.popover = if (was) null else open }, name = m.name, selected = extra != null || shell.popover == "moreTools", toggle = false, iconSize = DsSize.iconChrome, shape = DsShape.full)
    }
    PageChip(ctx, height = 34.dp)
}

@Composable
private fun MoreButton(ctx: ShellContext, acts: List<ShellAction>, cell: Dp) {
    val shell = ctx.shell; val input = LocalInputModeManager.current
    Box(Modifier.size(cell, FloatingLayout.HEIGHT.dp).anchor(shell.anchors, "more"), contentAlignment = Alignment.Center) {
        val a = acts.by("more")
        DsIconButton(DsIcon.MoreHorizontal, { shell.openMore(fromKeyboard = input.inputMode == InputMode.Keyboard) }, name = a.name, shortcut = a.shortcut, selected = shell.moreOpen, toggle = false, iconSize = DsSize.iconChrome, shape = DsShape.full, modifier = Modifier.focusRequester(shell.moreTriggerFocus))
    }
}

/** The notebook's title; a tap renames it. */
@Composable
private fun BookTitle(ctx: ShellContext, most: Float) = DsTarget(
    name = "Rename ${ctx.editor.title}", onClick = { ctx.shell.closeMenus(); ctx.shell.renameOpen = true }, tooltip = false, shape = DsShape.full, visualHeight = 36.dp, touchHeight = FloatingLayout.HEIGHT.dp,
    look = { i -> DsLook(stateColor(Color.Transparent, Ds.colors.onSurface, i)) },
) { Verbatim(ctx.editor.title.ifBlank { "Untitled" }, style = DsType.bodyStrong, color = Ds.colors.onSurface, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = (most - 20f).dp).padding(horizontal = 10.dp)) }

/** One tool: a line icon ([icon]) or the drawn tool standing up out of the bar's lower edge, higher when it is in hand. */
@Composable
private fun Tool(ctx: ShellContext, acts: List<ShellAction>, id: String, width: Dp, icon: DsIcon?, tools: List<String>, group: List<String>) {
    val c = Ds.colors; val t = ctx.editor.tools; val a = acts.by(id); val on = inHand(t, id, tools); val h = FloatingLayout.HEIGHT.dp
    Box(Modifier.movesInShelf(ctx, id, group).size(width, h).anchor(ctx.shell.anchors, id)) {
        DsTarget(
            name = a.name, onClick = { if (on) openTray(ctx, id) else { a.run(); ctx.shell.popover = null } }, onLongClick = { openTray(ctx, id) }, enabled = a.enabled, selected = on, select = DsSelect.Radio, role = Role.Tab, shortcut = a.shortcut,
            shape = if (icon != null) DsShape.full else DsShape.tool, visualHeight = if (icon != null) 36.dp else h, visualMinWidth = if (icon != null) 36.dp else width, touchHeight = h, touchWidth = width,
            look = { i -> DsLook(stateColor(if (on && icon != null) c.accentSoft else Color.Transparent, if (on) c.onAccentSoft else c.onSurface, i)) },
        ) {
            if (icon != null) DsIconImage(icon, if (on) c.onAccentSoft else c.onSurface, Modifier.size(DsSize.iconChrome))
            else {
                val sink by animateDpAsState(if (on) 5.dp else 17.dp, DsMotion.spec(DsMotion.FAST_MS)); val ink = Color(shelfInk(t, id)).copy(alpha = 1f); val edge = if (c.dark) Color(0x66FFFFFF) else Color.Transparent
                Box(Modifier.size(width, h).clipToBounds(), contentAlignment = Alignment.TopCenter) { Canvas(Modifier.offset(y = sink).requiredSize(58.dp)) { drawToolArt(id, ink, edge) } }
            }
        }
    }
}
