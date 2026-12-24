package app.anotelly.core.ui.shell

import app.anotelly.core.ui.design.ConfirmButton
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenuItem
import app.anotelly.core.ui.design.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.anotelly.core.ui.*
import app.anotelly.core.ui.design.*
import kotlin.math.abs

/** Quick ink in the shelf: colours and widths of the pen in hand, one tap each; hold one to change it (docs/features/look-and-toolbar.md 1). */
@Composable
internal fun QuickInkCells(d: DeskLayout, ctx: ShellContext) {
    if (d.quickColours == 0) return
    val t = ctx.editor.tools
    val settings = ctx.app.settings
    val writing = writingTool(t)
    val marker = writing == Tool.Highlighter
    val cfg = if (marker) t.highlighterConfig else t.penConfig
    val quick = settings.quickInk(marker)
    val finger = LocalFingerSized.current
    val cell = DeskLayout.quickCell(finger).dp
    fun use(next: app.anotelly.core.ink.PenConfig) { t.tool = writing; t.updateConfig(next); ctx.shell.popover = null }

    val colours: List<@Composable () -> Unit> = quick.colours.take(d.quickColours).mapIndexed { i, argb ->
        {
            QuickSlot(
                "Quick colour ${ColorNames.nameOf(argb)}", cell, cell, selected = t.tool == writing && cfg.color == argb, onClick = { use(cfg.copy(color = argb)) },
                menu = { close ->
                    val mine = ColorNames.nameOf(cfg.color)
                    if (cfg.color != argb) DropdownMenuItem(text = { Text("Change to $mine, the colour in use") }, onClick = { close(); settings.updateQuickInk(marker, quick.withColour(i, cfg.color)) })
                    DropdownMenuItem(text = { Text("Choose a colour…") }, onClick = { close(); t.tool = writing; ctx.shell.openSheet(ShellSheetPage.Colour) })
                    if (quick.colours.size > QuickInk.MIN) DropdownMenuItem(text = { Text("Remove") }, onClick = { close(); settings.updateQuickInk(marker, quick.without(i)) })
                    if (quick.colours.size < QuickInk.MAX && cfg.color !in quick.colours) DropdownMenuItem(text = { Text("Add $mine") }, onClick = { close(); settings.updateQuickInk(marker, quick.plus(cfg.color)) })
                },
            ) {
                val c = Ds.colors
                Box(Modifier.size(if (finger) 24.dp else 20.dp).background(Color(argb).copy(alpha = if (marker) 0.75f else 1f), DsShape.full).border(1.dp, c.outlineStrong, DsShape.full))
            }
        }
    }
    val widest = quick.widths.max()
    val widths: List<@Composable (Dp) -> Unit> = if (!d.quickWidths) emptyList() else quick.widths.mapIndexed { i, w ->
        { along ->
            QuickSlot(
                "Quick width ${formatWidthLabel(w)}", along, cell, selected = t.tool == writing && abs(cfg.width - w) < 0.05f, onClick = { use(cfg.copy(width = w)) },
                menu = { close ->
                    DropdownMenuItem(text = { Text("Change to ${formatWidthLabel(cfg.width)}, the width in use") }, enabled = abs(cfg.width - w) >= 0.05f, onClick = { close(); settings.updateQuickInk(marker, quick.withWidth(i, cfg.width)) })
                    DropdownMenuItem(text = { Text("Choose a width…") }, onClick = { close(); t.tool = writing; ctx.shell.popover = if (marker) "highlighter" else "pen" })
                },
            ) { Box(Modifier.width(16.dp).height((2f + 8f * w / widest).dp).background(Ds.colors.onSurface, DsShape.full)) }
        }
    }
    if (d.edge.horizontal) Row(verticalAlignment = Alignment.CenterVertically) {
        for (c in colours) c()
        for (w in widths) w(cell)
    } else Column(horizontalAlignment = Alignment.CenterHorizontally) {
        if (finger) for (c in colours) c() else for (pair in colours.chunked(2)) Row { for (c in pair) c() }
        for (pair in widths.chunked(2)) Row { for (w in pair) w(cell) }
    }
}

/** One cell of quick ink with the menu that holding it (or a right-click's long press) opens. */
@Composable
private fun QuickSlot(name: String, w: Dp, h: Dp, selected: Boolean, onClick: () -> Unit, menu: @Composable ColumnScope.(() -> Unit) -> Unit, content: @Composable () -> Unit) {
    val c = Ds.colors
    var open by remember { mutableStateOf(false) }
    Box {
        DsTarget(
            name = name, onClick = onClick, onLongClick = { open = true }, selected = selected, select = DsSelect.Radio, shape = DsShape.full,
            visualHeight = minOf(h, w), visualMinWidth = minOf(w, h), touchHeight = h, touchWidth = w,
            look = { i -> DsLook(if (i.selected) c.accentSoft else stateColor(Color.Transparent, c.onSurface, i), if (i.selected) c.accent else null, 2.dp) },
        ) { content() }
        LayerMenu(open, { open = false }) { menu { open = false } }
    }
}

/** Chooses which tools stand in the shelf and in what order. The shelf behind follows at once (docs/features/look-and-toolbar.md 2). */
@Composable
internal fun ArrangeToolsDialog(settings: AppSettings, onDismiss: () -> Unit) {
    val c = Ds.colors
    val on = settings.shelfTools
    LayerAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Arrange the tools") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(DsSpace.xs)) {
                Text("In the shelf", style = DsType.bodyStrong, color = c.onSurface)
                for ((i, id) in on.withIndex()) ToolRow(id) {
                    fun swap(to: Int) = settings.updateShelfTools(on.toMutableList().also { it.add(to, it.removeAt(i)) })
                    DsIconButton(DsIcon.ChevronUp, { swap(i - 1) }, name = "Move ${toolLabel(id)} earlier", enabled = i > 0)
                    DsIconButton(DsIcon.ChevronDown, { swap(i + 1) }, name = "Move ${toolLabel(id)} later", enabled = i < on.lastIndex)
                    DsIconButton(DsIcon.Remove, { settings.updateShelfTools(on - id) }, name = "Take ${toolLabel(id)} out", enabled = id != "pen")
                }
                Text("Tools can also be dragged in the toolbar itself. Drag one out to take it away.", style = DsType.caption, color = c.onSurfaceMuted)
                val rest = ShelfTools.all - on.toSet()
                var more by remember { mutableStateOf(false) }
                if (rest.isNotEmpty()) Text("Not in the shelf", style = DsType.bodyStrong, color = c.onSurface, modifier = Modifier.padding(top = DsSpace.sm))
                DsChip("More pens, each with its own colour and width", selected = more, onClick = { more = !more }, checkMark = false, choice = false, hasMenu = true)
                if (more) for (id in ShelfTools.pens - on.toSet()) ToolRow(id) { DsIconButton(DsIcon.Add, { settings.updateShelfTools(on + id) }, name = "Add ${toolLabel(id)}", enabled = on.size < ShelfTools.MAX) }
                for (id in rest) ToolRow(id) { DsIconButton(DsIcon.Add, { settings.updateShelfTools(on + id) }, name = "Add ${toolLabel(id)}", enabled = on.size < ShelfTools.MAX) }
                Text(
                    if (on.size >= ShelfTools.MAX) "The shelf holds ${ShelfTools.MAX} tools. Take one out to add another." else "Tools you take out stay in Insert, More tools and Search actions.",
                    style = DsType.caption, color = c.onSurfaceMuted,
                )
                DsToggleRow("Quick colours and widths", settings.quickInkShown, { settings.updateQuickInkShown(it) }, help = "Hold a colour or width in the shelf to change it.", flush = true)
            }
        },
        confirmButton = { ConfirmButton(onClick = onDismiss) { Text("Done") } },
        dismissButton = { TextButton(onClick = { settings.updateShelfTools(ShelfTools.default) }, enabled = on != ShelfTools.default) { Text("Reset") } },
    )
}

@Composable
private fun ToolRow(id: String, buttons: @Composable RowScope.() -> Unit) = Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
    DsIconImage(toolIcon(id), Ds.colors.onSurface, Modifier.size(20.dp))
    Text(toolLabel(id), style = DsType.body, color = Ds.colors.onSurface, modifier = Modifier.weight(1f).padding(start = DsSpace.sm + 4.dp))
    buttons()
}

internal fun toolLabel(id: String) = when (id) {
    "pen" -> "Pen"; "highlighter" -> "Highlighter"; "eraser" -> "Eraser"; "lasso" -> "Lasso"; "shape" -> "Shapes"; "text" -> "Text"
    "tape" -> "Tape"; "sticker" -> "Stickers"; "picture" -> "Picture"; "card" -> "Card"; "fill" -> "Fill"; "laser" -> "Laser"; "eyedropper" -> "Pick"
    else -> shelfPen(id)?.let { app.anotelly.core.ink.PenPresets.forBrush(it).label } ?: "Select"
}

internal fun toolIcon(id: String) = when (id) {
    "highlighter" -> DsIcon.Highlighter; "eraser" -> DsIcon.Eraser; "lasso" -> DsIcon.Lasso; "shape" -> DsIcon.Shapes; "text" -> DsIcon.Text
    "tape" -> DsIcon.Tape; "sticker" -> DsIcon.Sticker; "picture" -> DsIcon.Image; "card" -> DsIcon.Cards; "fill" -> DsIcon.Bucket; "laser" -> DsIcon.Laser
    "eyedropper" -> DsIcon.Eyedropper; ShellItems.CONTEXT_SLOT -> DsIcon.TextSelect; else -> DsIcon.Pen
}
