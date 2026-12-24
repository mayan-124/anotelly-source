package app.anotelly.core.ui.shell

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import app.anotelly.core.ui.design.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import app.anotelly.core.ui.*
import app.anotelly.core.ui.design.*
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.Constraints
import kotlin.math.roundToInt

/**
 * Closes the popover when a stroke is added (a pen-down on the page): a Windows pen does not click through Compose, so a tap
 * cannot reach the page scrim. Not on any other editor change: a redraw request or a background update must not close it.
 */
@Composable
private fun CloseOnStroke(editor: EditorState, close: () -> Unit) {
    val n0 = remember { editor.strokesAdded }
    LaunchedEffect(editor.strokesAdded) { if (editor.strokesAdded != n0) close() }
}

/** Closes the popover when another tool is picked from the keyboard (the popover shows the old tool's options). */
@Composable
private fun CloseOnToolChange(id: String, editor: EditorState, close: () -> Unit) {
    val own = toolsOf(id)
    if (id == "insert" || id == "moreTools" || own.isEmpty()) return
    LaunchedEffect(editor.tools.tool) { if (editor.tools.tool !in own) close() }
}

/**
 * Arrow keys move keyboard focus between the controls of a popover (chips, swatches, buttons), spatially: Right and Left along a
 * row, Up and Down between rows. A control that uses an arrow itself (a slider) gets the key first, so this only sees what is left.
 */
@Composable
internal fun Modifier.arrowKeyFocus(): Modifier {
    val focus = androidx.compose.ui.platform.LocalFocusManager.current
    return onKeyEvent { e ->
        if (e.type != KeyEventType.KeyDown || e.isCtrlPressed || e.isAltPressed || e.isMetaPressed) return@onKeyEvent false
        val dir = when (e.key) {
            Key.DirectionRight -> FocusDirection.Right
            Key.DirectionLeft -> FocusDirection.Left
            Key.DirectionDown -> FocusDirection.Down
            Key.DirectionUp -> FocusDirection.Up
            else -> return@onKeyEvent false
        }
        focus.moveFocus(dir)
    }
}

/** Behind the popover, over the page only: a tap on the page closes it. */
@Composable
internal fun BoxScope.PopoverScrim(close: () -> Unit) {
    Box(Modifier.matchParentSize().pointerInput(Unit) { detectTapGestures { close() } })
}

/** The popover next to the strip (medium and expanded). It covers part of the page, so its rectangle blocks pen-downs. */
@Composable
private fun Modifier.notch(edge: ShelfEdge, along: () -> Float): Modifier {
    val fill = Ds.colors.surfaceRaised
    val line = Ds.colors.outline
    return drawWithContent {
        drawContent()
        val half = 9.dp.toPx()
        val out = 7.dp.toPx()
        val a = along()
        // The base lies 1.5 px inside the tray, so the fill covers the tray's border there.
        fun pt(across: Float, depth: Float) = when (edge) {
            ShelfEdge.Bottom -> Offset(across, size.height - depth)
            ShelfEdge.Top -> Offset(across, depth)
            ShelfEdge.Left -> Offset(depth, across)
            ShelfEdge.Right -> Offset(size.width - depth, across)
        }
        val s = pt(a - half, 1.5f)
        val tip = pt(a, -out)
        val e = pt(a + half, 1.5f)
        drawPath(Path().apply { moveTo(s.x, s.y); lineTo(tip.x, tip.y); lineTo(e.x, e.y); close() }, fill)
        drawLine(line, s, tip, 1.dp.toPx())
        drawLine(line, tip, e, 1.dp.toPx())
    }
}

/**
 * The Desk's tray: the tool's popover next to it on the shelf's [edge], with a notch pointing at it. It fills the page
 * area and is clamped inside, so it never covers the shelf; its rectangle blocks pen-downs.
 */
@Composable
internal fun BoxScope.DeskPopover(id: String, edge: ShelfEdge, ctx: ShellContext, acts: List<ShellAction>) {
    val editor = ctx.editor
    val shell = ctx.shell
    val close = { shell.popover = null }
    TrackLayer(close)
    CloseOnStroke(editor, close)
    CloseOnToolChange(id, editor, close)
    var origin by remember { mutableStateOf(Offset.Zero) }
    var notchAt by remember { mutableStateOf(0f) }
    val anchorRect = shell.anchors.rects[if (id == "fill" || id == "moreTools") (if ("moreTools" in shell.anchors.rects) "moreTools" else "more") else if (id == "pen" && shell.penAnchor in shell.anchors.rects) shell.penAnchor else id]
    Layout(
        modifier = Modifier.matchParentSize().imePadding().onGloballyPositioned { origin = it.positionInRoot() },
        content = {
            BoxWithConstraints(Modifier.appear(if (edge == ShelfEdge.Top) (-6).dp else 6.dp, id).notch(edge) { notchAt }) {
                val finger = LocalFingerSized.current
                val panel = Modifier.heightIn(max = maxHeight).arrowKeyFocus().blocksPen(editor, "popover")
                // The bucket's options are part of More tools.
                val name = acts.by(if (id == "fill") "moreTools" else id).name
                if (id in DeskTrays.ids) {
                    val wanted = if (finger) DeskTrays.FINGER_WIDTH else DeskTrays.MOUSE_WIDTH
                    DeskToolTray(id, name, minOf(wanted, maxWidth), panel, ctx, acts)
                } else {
                    val wanted = if (finger) 9 * DsSize.touch.value + 24f else DsSize.popoverWidth.value
                    DsPopover(name, onClose = null, scroll = true, width = minOf(wanted, maxWidth.value).dp, modifier = panel) {
                        SelectTextBody(ctx)
                    }
                }
            }
        },
    ) { measurables, c ->
        val margin = 10.dp.toPx()
        val panel = measurables.first().measure(
            Constraints(maxWidth = (c.maxWidth - 2 * margin).toInt().coerceAtLeast(0), maxHeight = (c.maxHeight - 2 * margin).toInt().coerceAtLeast(0)),
        )
        val anchor = anchorRect?.translate(-origin.x, -origin.y)
        val spot = AnchorPlacement.place(edge, anchor, panel.width.toFloat(), panel.height.toFloat(), c.maxWidth.toFloat(), c.maxHeight.toFloat(), margin)
        notchAt = spot.notch
        layout(c.maxWidth, c.maxHeight) { panel.place(spot.x.roundToInt(), spot.y.roundToInt()) }
    }
}

/** A collapsed group inside a popover: a row with a chevron, the same left edge as the rest. */
@Composable
internal fun PopDisclosure(title: String, content: @Composable ColumnScope.() -> Unit) {
    val c = Ds.colors
    var open by remember { mutableStateOf(false) }
    DsTarget(
        name = if (open) "Hide $title" else "Show $title", onClick = { open = !open }, selected = open, select = DsSelect.Toggle, fillWidth = true,
        shape = DsShape.small, tooltip = false, touchHeight = if (LocalFingerSized.current) DsSize.touch else DsSize.control,
        look = { i -> DsLook(stateColor(Color.Transparent, c.onSurface, i)) },
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(title, style = DsType.bodyStrong, color = c.onSurface, modifier = Modifier.weight(1f))
            DsIconImage(if (open) DsIcon.ChevronUp else DsIcon.ChevronDown, c.onSurfaceMuted, Modifier.size(DsSize.iconChrome))
        }
    }
    if (open) Column(verticalArrangement = Arrangement.spacedBy(DsSpace.sm), content = content)
}
