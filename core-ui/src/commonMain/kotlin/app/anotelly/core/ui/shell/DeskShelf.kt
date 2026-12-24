package app.anotelly.core.ui.shell

import androidx.compose.ui.unit.Density
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import app.anotelly.core.ui.design.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import app.anotelly.core.ui.*
import app.anotelly.core.ui.design.*

/** The tools that stand in the shelf: the strip's, without Insert and More tools. */
internal fun deskTools(pdf: Boolean, chosen: List<String> = ShelfTools.default): List<String> = chosen + if (pdf) listOf(ShellItems.CONTEXT_SLOT) else emptyList()

/** The insets the shelf keeps clear of on its own edge: system bars, cut-out and the system gesture zone. */
@Composable
internal fun shelfInsets(edge: ShelfEdge): WindowInsets {
    val side = when (edge) {
        ShelfEdge.Top -> return WindowInsets(0, 0, 0, 0) // the top bar above pads for the status bar
        ShelfEdge.Bottom -> WindowInsetsSides.Bottom
        ShelfEdge.Left -> WindowInsetsSides.Left
        ShelfEdge.Right -> WindowInsetsSides.Right
    }
    val gestures = if (edge == ShelfEdge.Bottom) WindowInsets.mandatorySystemGestures else WindowInsets.systemGestures
    return WindowInsets.navigationBars.union(WindowInsets.displayCutout).union(gestures).only(side)
}

/** A button on its round disc: the one button of the Desk, on the top bar and in the shelf. */
@Composable
internal fun DeskDisc(cell: Dp, color: Color, content: @Composable () -> Unit) = Box(Modifier.size(cell), contentAlignment = Alignment.Center) {
    Box(Modifier.size(minOf(cell.value, DeskLayout.DISC).dp).background(color, DsShape.full))
    content()
}

/**
 * The Desk's tool shelf, in a row (Top, Bottom) or a column (Left, Right): Undo, Redo, input toggle | the tools standing in
 * their cup | Insert, More tools | ink dot with width | page chip, zoom chip, Focus. [merged] draws it as a pill inside
 * the top bar's row.
 */
@Composable
internal fun DeskShelf(d: DeskLayout, ctx: ShellContext, acts: List<ShellAction>, modifier: Modifier = Modifier, merged: Boolean = false) {
    val app = ctx.app
    val editor = ctx.editor
    val t = editor.tools
    val colors = deskTokens(Ds.colors.dark).shelf
    val writing = writingTool(t)
    val cfg = if (writing == Tool.Highlighter) t.highlighterConfig else t.penConfig
    val tools = deskTools(editor.pdfText != null, app.settings.shelfTools)
    val insets = if (merged) WindowInsets(0, 0, 0, 0) else shelfInsets(d.edge)
    val shape = RoundedCornerShape(DeskRadius.shelf)
    // The shelf floats as a ledge: a margin from the window's edges, the system's zones kept clear outside it.
    // Drawn after the page area, so the canvas does not paint over the shelf's shadow.
    val outer = modifier.zIndex(1f).windowInsetsPadding(insets)
        .padding(horizontal = if (merged) 0.dp else DeskLayout.MARGIN.dp, vertical = if (merged) 4.dp else if (d.edge == ShelfEdge.Top) 2.dp else DeskLayout.MARGIN.dp)
    fun Modifier.ledge() = dsShadow(DsElevation.Sheet, shape).background(colors.shelf, shape).border(1.dp, colors.line, shape).clip(shape)
    CompositionLocalProvider(LocalDsColors provides colors.colors, LocalDeskTips provides !LocalFingerSized.current) {
        val c = Ds.colors
        @Composable fun divider() = if (d.edge.horizontal) Box(Modifier.padding(horizontal = 4.dp).size(1.dp, 32.dp).background(colors.line))
        else Box(Modifier.padding(vertical = 4.dp).size(32.dp, 1.dp).background(colors.line))

        @Composable fun disc(content: @Composable () -> Unit) = DeskDisc(d.cell.dp, Color.Transparent, content)

        @Composable fun button(id: String, icon: DsIcon) {
            val a = acts.by(id)
            // Holding Undo opens History, as on the top bar. The anchor is what the first-run tips point at.
            Box(if (id == "undo") Modifier.anchor(ctx.shell.anchors, "undo") else Modifier) {
                disc { DsIconButton(icon, a.run, name = a.name, enabled = a.enabled, shortcut = a.shortcut, onLongClick = if (id == "undo") acts.by("history").run else null, iconSize = DsSize.iconChrome, shape = DsShape.full) }
            }
        }

        @Composable fun menu(id: String, icon: DsIcon) {
            val a = acts.by(id)
            Box(Modifier.anchor(ctx.shell.anchors, id)) {
                disc {
                    DsIconButton(
                        icon,
                        {
                            // With the bucket in hand, More tools' options are the bucket's.
                            val open = if (id == "moreTools" && t.tool == Tool.Bucket) "fill" else id
                            val was = ctx.shell.popover == open
                            ctx.shell.closeMenus()
                            ctx.shell.popover = if (was) null else open
                        },
                        name = a.name, selected = t.tool in toolsOf(id) && tools.none { t.tool in toolsOf(it) } || ctx.shell.popover == id, iconSize = DsSize.iconChrome, shape = DsShape.full,
                    )
                }
            }
        }

        @Composable fun history() {
            if (d.undoRedoInShelf) {
                button("undo", DsIcon.Undo)
                button("redo", DsIcon.Redo)
            }
            disc { InputModeButton(ctx, acts, d.cell.dp) }
        }

        @Composable fun toolItems() {
            // The bucket and the dropper hold the colour in use.
            for (id in tools) key(id) { ShelfTool(id, toolLabel(id), d, ctx, acts, Color(shelfInk(t, id)).copy(alpha = 1f), tools) }
        }

        @Composable fun inkDot() = Box(Modifier.anchor(ctx.shell.anchors, "ink"), contentAlignment = Alignment.Center) {
            val sz = minOf(d.cell, if (d.edge.horizontal) 48f else 44f).dp
            // The eraser has no ink: the highlighter's colour and width would read as its own.
            if (t.tool == Tool.Eraser && writing == Tool.Highlighter) NeutralInkDot(d.edge.horizontal, sz)
            else ColourWidthChip(ctx, writing, cfg, horizontal = d.edge.horizontal, sz = sz)
        }

        @Composable fun chips() {
            PageChip(ctx, height = DeskLayout.DISC.dp)
            Spacer(Modifier.width(4.dp))
            ZoomChip(ctx, height = DeskLayout.DISC.dp)
            val f = acts.by("focusMode")
            disc { DsIconButton(DsIcon.Visible, f.run, name = f.name, shortcut = f.shortcut, iconSize = DsSize.iconChrome, shape = DsShape.full) }
        }

        if (d.edge.horizontal) {
            Box(outer.ledge()) {
                BoxWithConstraints {
                    Row(
                        Modifier.horizontalScroll(rememberScrollState()).widthIn(min = maxWidth).height(DeskLayout.ROW.dp).padding(horizontal = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = if (d.chipsInShelf) Arrangement.Start else Arrangement.Center,
                    ) {
                        history()
                        divider()
                        Well(colors) { Row { toolItems() } }
                        divider()
                        menu("insert", DsIcon.Add)
                        menu("moreTools", DsIcon.More)
                        divider()
                        inkDot()
                        QuickInkCells(d, ctx)
                        if (d.chipsInShelf) {
                            Spacer(Modifier.weight(1f))
                            divider()
                            chips()
                        }
                    }
                }
            }
        } else {
            Box(outer.fillMaxHeight().ledge()) {
                // The ink chip is pinned at the foot, always whole; in a short window the rest scrolls above it.
                Column(
                    Modifier.fillMaxHeight().width(DeskLayout.COLUMN.dp).padding(vertical = 6.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    val scroll = rememberScrollState()
                    Column(
                        Modifier.weight(1f, fill = false).fillMaxWidth().drawWithContent {
                            drawContent()
                            if (scroll.canScrollForward) {
                                val h = DeskTrays.FADE.toPx()
                                drawRect(Brush.verticalGradient(listOf(colors.shelf.copy(alpha = 0f), colors.shelf), size.height - h, size.height), Offset(0f, size.height - h), Size(size.width, h))
                            }
                        }.verticalScroll(scroll),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        history()
                        divider()
                        Well(colors) { Column(horizontalAlignment = Alignment.CenterHorizontally) { toolItems() } }
                        divider()
                        menu("insert", DsIcon.Add)
                        menu("moreTools", DsIcon.More)
                    }
                    divider()
                    QuickInkCells(d, ctx)
                    inkDot()
                }
            }
        }
    }
}

/** Takes tool [id] in hand and opens (or closes) its tray. */
internal fun openTray(ctx: ShellContext, id: String) {
    val t = ctx.editor.tools
    shelfPen(id)?.let(t::selectPen)
    if (t.tool !in toolsOf(id)) t.tool = toolsOf(id).first()
    ctx.shell.closeMenus()
    if (id == "pen" || shelfPen(id) != null) ctx.shell.penAnchor = id
    when (id) {
        // Tape's and Card's options are in the Study sheet; the laser, pictures and the colour picker have none.
        "tape" -> openStudy(ctx, 0)
        "card" -> openStudy(ctx, 1)
        "laser", "picture", "eyedropper" -> ctx.shell.popover = null
        else -> { val tray = if (id == "sticker") "insert" else if (shelfPen(id) != null) "pen" else id; ctx.shell.popover = if (ctx.shell.popover == tray) null else tray }
    }
}

private val NO_OPTIONS = setOf("laser", "picture", "eyedropper")

/** The ink chip with no ink: an empty ring in the same space, so nothing in the shelf moves. */
@Composable
private fun NeutralInkDot(horizontal: Boolean, sz: Dp) {
    val c = Ds.colors
    Box(
        Modifier.size(if (horizontal) 72.dp else sz, if (horizontal) sz else sz + 12.dp)
            .semantics { contentDescription = Words.say("Ink colour and width: none for the eraser") },
        contentAlignment = Alignment.Center,
    ) { Box(Modifier.size(26.dp).border(2.dp, c.outlineStrong, DsShape.full)) }
}

/** Text in a slot of fixed width grows with the system font only up to [max], so a name never runs into its neighbour. */
@Composable
internal fun CappedFontScale(max: Float, content: @Composable () -> Unit) {
    val d = LocalDensity.current
    CompositionLocalProvider(LocalDensity provides Density(d.density, minOf(d.fontScale, max)), content = content)
}

/** The width of "Highlighter", the longest tool name, at the normal font size (dp). */
private const val LONGEST_NAME = 54f

/** The group of tools between the shelf's dividers. */
@Composable
private fun Well(colors: ShelfColors, content: @Composable () -> Unit) =
    Box(Modifier.background(colors.well, RoundedCornerShape(DeskRadius.panel))) { content() }

/**
 * One tool in the shelf: its picture with its name, raised towards the page when selected. A tap selects it; a tap on the
 * selected tool, the corner mark or a long-press opens its tray.
 */
@Composable
private fun ShelfTool(id: String, label: String, d: DeskLayout, ctx: ShellContext, acts: List<ShellAction>, ink: Color, tools: List<String>) {
    val c = Ds.colors
    val t = ctx.editor.tools
    val a = acts.by(id)
    val selected = inHand(t, id, tools)
    val finger = LocalFingerSized.current
    val horizontal = d.edge.horizontal
    val w: Dp = if (horizontal) d.toolExtent.dp else (DeskLayout.COLUMN - 8).dp
    val h: Dp = if (horizontal) (DeskLayout.ROW - 4).dp else d.toolExtent.dp
    fun tray() = openTray(ctx, id)
    Box(Modifier.movesInShelf(ctx, id, tools).size(w, h).anchor(ctx.shell.anchors, id)) {
        DsTarget(
            name = a.name,
            onClick = { if (inHand(t, id, tools)) tray() else { a.run(); ctx.shell.popover = null } },
            enabled = a.enabled, selected = selected, select = DsSelect.Radio, role = Role.Tab, shortcut = a.shortcut,
            onLongClick = { tray() }, visualHeight = h, visualMinWidth = w, touchHeight = h, touchWidth = w, shape = DsShape.tool,
            look = { i ->
                if (i.selected) DsLook(stateColor(c.accentSoft, c.onAccentSoft, i), c.accent, 1.dp)
                else DsLook(stateColor(Color.Transparent, c.onSurface, i))
            },
        ) { _ ->
            @Composable fun name() = CappedFontScale(maxOf(1f, (w.value - 2f) / LONGEST_NAME)) {
                Text(
                    label, maxLines = 1, softWrap = false, overflow = TextOverflow.Visible,
                    color = if (selected) c.onAccentSoft else c.onSurfaceMuted,
                    style = if (selected) DsType.tiny.copy(fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold) else DsType.tiny,
                )
            }
            // The tool itself, drawn; the one in hand comes a little closer.
            val grow by animateFloatAsState(if (selected) 1f else 0.88f, DsMotion.spec(DsMotion.FAST_MS))
            val edge = if (c.dark) Color(0x66FFFFFF) else Color.Transparent
            @Composable fun art(modifier: Modifier) = Canvas(modifier.graphicsLayer { scaleX = grow; scaleY = grow }) { drawToolArt(id, ink, edge) }
            if (horizontal) Column(Modifier.size(w, h), horizontalAlignment = Alignment.CenterHorizontally) {
                val top = d.edge == ShelfEdge.Top
                // The name has a row of its own, on the side away from the page, so the picture never runs under it.
                Spacer(Modifier.height(3.dp))
                if (top) Box(Modifier.height(16.dp), contentAlignment = Alignment.Center) { name() }
                if (top) Spacer(Modifier.height(2.dp))
                art(Modifier.width(40.dp).weight(1f))
                if (!top) Spacer(Modifier.height(2.dp))
                if (!top) Box(Modifier.height(16.dp), contentAlignment = Alignment.Center) { name() }
                Spacer(Modifier.height(3.dp))
            } else Column(Modifier.size(w, h), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                art(Modifier.width(w - 16.dp).height(minOf(38f, h.value - 16f).dp))
                name()
            }
        }
        if (!finger && id !in NO_OPTIONS) CornerMark(
            "${a.name} options", if (selected) c.onAccentSoft else c.onSurfaceMuted, a.enabled, { tray() },
            // On the picture's side, so it never sits on the name.
            Modifier.align(if (d.edge == ShelfEdge.Top) Alignment.BottomEnd else Alignment.TopEnd),
        )
    }
}

/** The page chip. [long] writes "Page 3 of 12"; the Desk writes "3 / 12" everywhere. Its name is the long form. */
@Composable
internal fun PageChip(ctx: ShellContext, long: Boolean = false, modifier: Modifier = Modifier, height: Dp = DsSize.pillHeight) {
    val vp = ctx.editor.viewport
    val page by remember(vp) { derivedStateOf { vp.currentPage } }
    val count by remember(vp) { derivedStateOf { vp.layout.size } }
    val name = if (count == 0) "No pages" else "Page ${page + 1} of $count"
    val tips = !LocalFingerSized.current
    DsPill(
        name, hasMenu = true, enabled = count > 0, shortcut = if (tips) "Ctrl+G" else null, modifier = modifier.anchor(ctx.shell.anchors, "pageChip"),
        text = if (long || count == 0) name else "${page + 1} / $count",
        onClick = { ctx.shell.closeMenus(); ctx.shell.popover = null; ctx.shell.pageMenuOpen = true }, height = height,
    )
}

@Composable
internal fun ZoomChip(ctx: ShellContext, modifier: Modifier = Modifier, height: Dp = DsSize.pillHeight) {
    val pct by remember(ctx.editor) { derivedStateOf { (ctx.editor.viewport.relativeZoom * 100).toInt() } }
    val tips = !LocalFingerSized.current
    DsPill(
        "Zoom $pct%", text = "$pct%", hasMenu = true, tooltip = if (tips) "Zoom $pct%" else null, shortcut = if (tips) "Ctrl +/-" else null, modifier = modifier.anchor(ctx.shell.anchors, "zoomChip"),
        onClick = { ctx.shell.closeMenus(); ctx.shell.popover = null; ctx.shell.zoomMenuOpen = true }, height = height,
    )
}
