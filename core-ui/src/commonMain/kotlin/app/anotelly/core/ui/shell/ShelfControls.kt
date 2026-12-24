package app.anotelly.core.ui.shell

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import app.anotelly.core.ui.design.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import app.anotelly.core.ui.*
import app.anotelly.core.ui.design.*

/** The tools a strip item stands for, so the strip can show which one is selected. */
internal fun toolsOf(id: String): Set<Tool> = when (id) {
    "pen" -> setOf(Tool.Pen)
    "highlighter" -> setOf(Tool.Highlighter)
    "eraser" -> setOf(Tool.Eraser)
    "lasso" -> setOf(Tool.Lasso)
    "shape" -> setOf(Tool.Shape)
    "text" -> setOf(Tool.Text)
    "insert" -> setOf(Tool.Image, Tool.Sticker, Tool.Tape, Tool.Card)
    "moreTools" -> setOf(Tool.Bucket, Tool.Laser, Tool.Eyedropper)
    "fill" -> setOf(Tool.Bucket)
    "tape" -> setOf(Tool.Tape)
    "sticker" -> setOf(Tool.Sticker)
    "picture" -> setOf(Tool.Image)
    "card" -> setOf(Tool.Card)
    "laser" -> setOf(Tool.Laser)
    "eyedropper" -> setOf(Tool.Eyedropper)
    ShellItems.CONTEXT_SLOT -> setOf(Tool.PdfText, Tool.Cover)
    else -> if (shelfPen(id) != null) setOf(Tool.Pen) else emptySet()
}

/** Strip items that open a popover: every one, so each selected tool always shows its options button. */
internal fun writingTool(t: ToolState): Tool =
    if (t.tool == Tool.Highlighter || (t.tool != Tool.Pen && t.lastWritingTool == Tool.Highlighter)) Tool.Highlighter else Tool.Pen

/** The strip's groups, separated by thin dividers: writing, selecting and adding, then insert and more. */
@Composable
internal fun InputModeButton(ctx: ShellContext, acts: List<ShellAction>, size: androidx.compose.ui.unit.Dp) {
    val c = Ds.colors
    val app = ctx.app
    val a = acts.by("inputMode")
    val sz = size
    DsTarget(
        name = inputModeName(app), onClick = a.run, selected = app.fingerDraws, select = DsSelect.Toggle, role = Role.Switch,
        shape = DsShape.tool, visualHeight = sz, visualMinWidth = sz, touchHeight = sz, touchWidth = sz, tooltip = true,
        look = { i -> DsLook(stateColor(Color.Transparent, c.onSurface, i)) },
    ) {
        val draws = app.fingerDraws
        val badge = if (sz >= 44.dp) 18.dp else 14.dp
        Box(Modifier.size(sz), contentAlignment = Alignment.Center) {
            DsIconImage(inputDeviceIcon(app), c.onSurface, Modifier.size(DsSize.iconChrome))
            Box(
                Modifier.align(Alignment.BottomEnd).padding(1.dp).size(badge).background(if (draws) c.accent else c.surfaceSunken, DsShape.full)
                    .border(1.5.dp, if (draws) c.accent else c.outlineStrong, DsShape.full),
                contentAlignment = Alignment.Center,
            ) { DsIconImage(if (draws) DsIcon.Pen else DsIcon.Pan, if (draws) c.onAccent else c.onSurface, Modifier.size(badge - 5.dp)) }
        }
    }
}

/** "Mouse draws", "Mouse pans", "Finger draws" or "Finger pans". */
internal fun inputModeName(app: AppState): String = "${app.pointerName} ${if (app.fingerDraws) "draws" else "pans"}"

internal fun inputDeviceIcon(app: AppState): DsIcon = if (app.pointerName.equals("Mouse", ignoreCase = true)) DsIcon.Mouse else DsIcon.Finger

/**
 * The current colour and width: one round chip, the colour in an accent ring with the width number under it (11 sp).
 * Tap: the colour sheet (full picker, saved colours, hex, eyedropper); the pen's popover holds the width and the quick colours. [horizontal] puts the number beside the ring (compact bar).
 */
@Composable
internal fun ColourWidthChip(ctx: ShellContext, writing: Tool, cfg: app.anotelly.core.ink.PenConfig, horizontal: Boolean, sz: androidx.compose.ui.unit.Dp) {
    val c = Ds.colors
    val id = if (writing == Tool.Highlighter) "highlighter" else "pen"
    val tips = LocalDeskTips.current
    DsTarget(
        shortcut = if (tips) "Ctrl+Shift+C" else null,
        name = "${if (writing == Tool.Highlighter) "Highlighter" else "Pen"} colour and width: ${ColorNames.nameOf(cfg.color)}, ${formatWidthLabel(cfg.width)}",
        onClick = { ctx.shell.closeMenus(); ctx.editor.tools.tool = writing; ctx.shell.openSheet(ShellSheetPage.Colour) },
        shape = DsShape.tool, visualHeight = if (horizontal) sz else sz + 12.dp, visualMinWidth = if (horizontal) 72.dp else sz,
        touchHeight = if (horizontal) sz else sz + 12.dp, touchWidth = sz,
        look = { i -> DsLook(stateColor(Color.Transparent, c.onSurface, i)) },
    ) {
        @Composable fun ring() = Box(
            Modifier.size(26.dp).border(2.dp, c.accent, DsShape.full).padding(4.dp)
                .background(Color(cfg.color).copy(alpha = if (writing == Tool.Highlighter) 0.6f else 1f), DsShape.full)
                .border(1.dp, c.outlineStrong, DsShape.full),
        )
        @Composable fun width() = Text(formatWidthLabel(cfg.width), style = DsType.caption, color = c.onSurfaceMuted, maxLines = 1)
        if (horizontal) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(DsSpace.sm)) { ring(); width() }
        else Column(horizontalAlignment = Alignment.CenterHorizontally) { ring(); width() }
    }
}
