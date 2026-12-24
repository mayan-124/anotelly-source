package app.anotelly.core.ui.shell

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import app.anotelly.core.ui.design.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import app.anotelly.core.model.oplog.HistoryStep
import app.anotelly.core.ui.*
import app.anotelly.core.ui.design.*

/**
 * The History sheet: the steps, newest first, beside the page so that the page can be looked at (and written on) while going back
 * and forth. Undone steps are dimmed; a tap on a step takes the page to how it was right after it.
 */
@Composable
internal fun HistorySheet(layout: ShellLayout, ctx: ShellContext, modifier: Modifier, maxHeight: Dp) {
    val editor = ctx.editor
    @Suppress("UNUSED_EXPRESSION") editor.version
    val undo = editor.undoSteps()
    val redo = editor.redoSteps()
    val now = editor.session.clock()
    var confirmClear by remember { mutableStateOf(false) }
    // Docked, the panel is not a dialog: undo, redo and page keys keep working (see [EditorState.dialogsOpen]).
    DisposableEffect(editor) { editor.historyDocked = true; onDispose { editor.historyDocked = false } }

    SheetFrame("History", layout, ctx, modifier, maxHeight, onClose = { editor.historyOpen = false }, fraction = 0.6f) {
        // Only Undo and Redo stay put: everything else scrolls with the steps, so a short window still shows them.
        Row(Modifier.fillMaxWidth().padding(horizontal = DsSpace.md, vertical = DsSpace.xs), horizontalArrangement = Arrangement.spacedBy(DsSpace.sm)) {
            DsButton("Undo", { editor.undo() }, enabled = editor.canUndo, icon = DsIcon.Undo, modifier = Modifier.weight(1f))
            DsButton("Redo", { editor.redo() }, enabled = editor.canRedo, icon = DsIcon.Redo, modifier = Modifier.weight(1f))
        }
        LazyColumn(Modifier.weight(1f, fill = false).padding(horizontal = DsSpace.sm)) {
            if (undo.isEmpty() && redo.isEmpty()) item {
                Text(
                    "No steps yet. Write, erase or move something and it appears here.",
                    style = DsType.body, color = Ds.colors.onSurface, modifier = Modifier.padding(DsSpace.sm),
                )
            } else {
                // Undone steps first (the farthest in the future at the top), then now, then the past.
                itemsIndexed(redo.asReversed()) { i, s ->
                    val position = editor.undoCount + (redo.size - i)
                    Step(s, position, now, dimmed = true, current = false) { editor.jumpTo(position) }
                }
                itemsIndexed(undo.asReversed()) { i, s ->
                    val position = undo.size - i
                    Step(s, position, now, dimmed = false, current = i == 0) { editor.jumpTo(position) }
                }
                item {
                    DsMenuItem(
                        if (undo.size >= editor.historyLimit) "Oldest kept step" else "Start of the history",
                        { editor.jumpTo(0) }, icon = DsIcon.History,
                    )
                }
            }
            item {
                Column(Modifier.fillMaxWidth().padding(horizontal = DsSpace.sm, vertical = DsSpace.xs), verticalArrangement = Arrangement.spacedBy(DsSpace.xs)) {
                    Explain(historySummary(undo.size, redo.size, editor.historyLimit))
                    if (confirmClear) InlineConfirm(
                        "Undo and Redo will start empty. Your notebook is not changed.", "Clear", onCancel = { confirmClear = false },
                    ) { editor.clearHistory(); confirmClear = false }
                    else DsButton("Clear history", { confirmClear = true }, enabled = editor.canUndo || editor.canRedo, kind = DsButtonKind.Quiet)
                    PopDisclosure("About history") {
                        Help(listOfNotNull(HISTORY_EXPLAIN, HISTORY_SAVED_NOTE, HISTORY_KEYS.takeIf { ctx.app.historyShortcuts }).joinToString("\n") { Words.say(it) })
                    }
                }
            }
        }
    }
}

@Composable
private fun Step(step: HistoryStep, position: Int, now: Long, dimmed: Boolean, current: Boolean, onClick: () -> Unit) {
    val c = Ds.colors
    val ago = agoText(now, step.timestampMs)
    val note = listOfNotNull(if (dimmed) "undone" else if (current) "now" else null, ago.ifEmpty { null }).joinToString(" · ")
    DsTarget(
        name = "Step $position: ${step.label}", onClick = onClick, selected = current, select = DsSelect.Radio, fillWidth = true, shape = DsShape.small,
        tooltip = false, touchHeight = DsSize.touch,
        look = { i -> DsLook(stateColor(if (i.selected) c.accentSoft else Color.Transparent, c.onSurface, i)) },
    ) {
        val fg = if (current) c.onAccentSoft else if (dimmed) c.onSurfaceMuted else c.onSurface
        Row(Modifier.fillMaxWidth().padding(horizontal = DsSpace.sm, vertical = DsSpace.xs), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(DsSpace.sm)) {
            HistoryIcon(step.kind, if (dimmed) fg.copy(alpha = 0.6f) else fg)
            Column(Modifier.weight(1f)) {
                Text(step.label, style = DsType.body, color = fg, maxLines = 1)
                if (note.isNotEmpty()) Text(note, style = DsType.caption, color = if (current) c.onAccentSoft else c.onSurfaceMuted, maxLines = 1)
            }
        }
    }
}

/**
 * Share: a small card under the Share button (a bottom sheet in a compact window) with the three file kinds and the
 * handwriting switch. It closes on a choice, a tap outside or Esc.
 */
