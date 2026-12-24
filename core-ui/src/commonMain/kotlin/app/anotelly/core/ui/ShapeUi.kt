package app.anotelly.core.ui



import app.anotelly.core.ui.design.FilterChip
import app.anotelly.core.ui.design.DsIcon
import app.anotelly.core.ui.design.DsLabel
import androidx.compose.foundation.layout.Arrangement

import androidx.compose.foundation.layout.Box

import androidx.compose.foundation.layout.Column

import androidx.compose.foundation.layout.Row

import androidx.compose.foundation.layout.padding

import androidx.compose.foundation.layout.width

import androidx.compose.material3.DropdownMenu


import androidx.compose.material3.MaterialTheme

import app.anotelly.core.ui.design.Text

import androidx.compose.runtime.Composable

import androidx.compose.runtime.getValue

import androidx.compose.runtime.mutableStateOf

import androidx.compose.runtime.remember

import androidx.compose.runtime.setValue

import androidx.compose.ui.Modifier

import androidx.compose.ui.unit.dp

import androidx.compose.foundation.lazy.items

import app.anotelly.core.ink.BrushCatalog

import app.anotelly.core.model.ElementKind

import app.anotelly.core.model.ShapeType



private val SHAPE_WIDTHS = listOf(1f, 2f, 3f, 5f, 8f, 12f)



/** [c]'s colour with alpha [a] (0..255). */

internal fun withAlpha(c: Int, a: Int): Int = ((a and 0xFF) shl 24) or (c and 0xFFFFFF)



/** Fill strengths on offer: alpha and label. */

internal val FILL_STRENGTHS = listOf(0x33 to "Light", 0x66 to "Soft", 0xB3 to "Strong", 0xFF to "Solid")



/** Menu to change the type of the picked shape(s): a separate, explicit action. Lines turn into lines, closed shapes into closed shapes. */

@Composable

private fun ChangePickedShapeType(editor: EditorState, picked: List<app.anotelly.core.model.PageElement>) {

    var open by remember { mutableStateOf(false) }

    val line = ShapeType.fromId(picked.first().shape).line

    val regionOnly = picked.all { it.shape == ShapeType.Region.id }

    Box {

        FilterChip(false, { open = true }, enabled = !regionOnly, label = { DsLabel("Change picked shape to", trailing = DsIcon.ChevronDown) })

        LayerMenu(expanded = open, onDismissRequest = { open = false }) {

            for (type in ShapeType.entries.filter { it.line == line && it != ShapeType.Region }) {

                androidx.compose.material3.DropdownMenuItem(text = { Text(type.label) }, onClick = {

                    open = false

                    editor.changeSelectedShapeType(type)

                })

            }

        }

    }

}



/**

 * Shape tool options, and the same controls for picked shapes: a change applies to the shapes

 * that are picked (one undo step) and becomes the default for the next shape.

 */

@Composable

internal fun ShapeOptions(editor: EditorState) {

    val t = editor.tools

    val picked = editor.selectedShapes()

    // Choosing a type here only decides the NEXT shape. A picked shape keeps its type; to change

    // it, use "Change picked shape to" below.

    Text("Next shape", style = MaterialTheme.typography.labelMedium)

    for (type in ShapeType.entries.filter { it != ShapeType.Region }) {

        FilterChip(t.shape.type == type, { editor.chooseNextShapeType(type) }, label = { Text(type.label) })

    }

    if (picked.isNotEmpty()) {

        ChangePickedShapeType(editor, picked)

        androidx.compose.material3.TextButton(onClick = { editor.deleteSelection("Delete shape") }) { Text("Delete", color = MaterialTheme.colorScheme.error) }

    }

    Divider()

    ShapeStyleControls(editor)

    Divider()

    ShapeAdvanced(editor)

    Text(

        if (picked.isEmpty()) "Drag to draw; tap for a standard size. Pick a shape to change it: drag its handles to resize or turn it."

        else "Drag the round handles to resize, the top handle to turn. Line, fill, width and style changes apply to the picked shape; a shape type chosen above is only for the next one. Delete removes it (Windows: Delete key). The eraser removes shapes too. Windows: S picks this tool.",

        style = MaterialTheme.typography.bodySmall,

        color = MaterialTheme.colorScheme.onSurfaceVariant,

    )

}



/** Colour, fill, width and line style. Applies to picked shapes and the tool's defaults. */

@Composable

internal fun ShapeStyleControls(editor: EditorState) {

    val t = editor.tools

    val shapes = editor.selectedShapes()

    val cfg = t.shape

    val shown = shapes.firstOrNull()

    val color = shown?.color ?: cfg.color

    val fill = shown?.let { it.fill ?: 0 } ?: cfg.fill

    val width = shown?.strokeW ?: cfg.width

    val dash = if (shown != null) shown.dash else cfg.dash

    Text("Line", style = MaterialTheme.typography.labelMedium)

    for (c in BrushCatalog.colors) Swatch(c, color == c, size = 26) {

        t.shape = t.shape.copy(color = c)

        editor.editSelectedElements("Change shape colour", setOf(ElementKind.Shape)) { it.copy(color = c) }

    }

    Divider()

    Text("Fill colour", style = MaterialTheme.typography.labelMedium)

    FilterChip(fill == 0, {

        t.shape = t.shape.copy(fill = 0)

        editor.editSelectedElements("Remove fill", setOf(ElementKind.Shape)) { it.copy(fill = null) }

    }, label = { Text("No fill") })

    // The fill is its own colour (not tied to the line) with its own strength.

    val alpha = if (fill != 0) (fill ushr 24) else cfg.fillAlpha

    for (c in BrushCatalog.colors) Swatch(withAlpha(c, alpha), fill != 0 && (fill and 0xFFFFFF) == (c and 0xFFFFFF), size = 26) {

        val f = withAlpha(c, alpha)

        t.shape = t.shape.copy(fill = f)

        editor.editSelectedElements("Change fill", setOf(ElementKind.Shape)) { if (ShapeType.fromId(it.shape).line) it else it.copy(fill = f) }

    }

    Text("Fill strength", style = MaterialTheme.typography.labelMedium)

    for ((a, label) in FILL_STRENGTHS) FilterChip(alpha == a, {

        t.shape = t.shape.copy(fillAlpha = a, fill = if (cfg.fill != 0) withAlpha(cfg.fill, a) else 0)

        editor.editSelectedElements("Change fill strength", setOf(ElementKind.Shape)) { e ->

            if (ShapeType.fromId(e.shape).line || (e.fill ?: 0) == 0) e else e.copy(fill = withAlpha(e.fill!!, a))

        }

    }, label = { Text(label) })

    Divider()

    for (w in SHAPE_WIDTHS) FilterChip(width == w, {

        t.shape = t.shape.copy(width = w)

        editor.editSelectedElements("Change line width", setOf(ElementKind.Shape)) { it.copy(strokeW = w) }

    }, label = { Text("${w.toInt()}") })

    Divider()

    for ((id, label) in listOf<Pair<String?, String>>(null to "Solid", "dashed" to "Dashed", "dotted" to "Dotted")) {

        FilterChip(dash == id, {

            t.shape = t.shape.copy(dash = id)

            editor.editSelectedElements("Change line style", setOf(ElementKind.Shape)) { it.copy(dash = id) }

        }, label = { Text(label) })

    }

}



/** Snapping settings: angle, grid, other shapes, equal sides. */

@Composable

private fun ShapeAdvanced(editor: EditorState) {

    val t = editor.tools

    val c = t.shape

    var open by remember { mutableStateOf(false) }

    Box {

        FilterChip(false, { open = true }, label = { DsLabel("Snap and more", trailing = DsIcon.ChevronDown) })

        LayerMenu(expanded = open, onDismissRequest = { open = false }) {

            Column(Modifier.padding(horizontal = 14.dp, vertical = 6.dp).width(300.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {

                Text("Snapping", style = MaterialTheme.typography.labelMedium)

                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {

                    FilterChip(c.snapAngle, { t.shape = c.copy(snapAngle = !c.snapAngle) }, label = { Text("Angles") })

                    FilterChip(c.snapObjects, { t.shape = c.copy(snapObjects = !c.snapObjects) }, label = { Text("Other items") })

                    FilterChip(c.snapGrid, { t.shape = c.copy(snapGrid = !c.snapGrid) }, label = { Text("Grid") })

                }

                Text("Angle step", style = MaterialTheme.typography.labelMedium)

                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {

                    for (a in listOf(5f, 15f, 30f, 45f)) FilterChip(c.angleStep == a, { t.shape = c.copy(angleStep = a) }, label = { Text("${a.toInt()}°") })

                }

                Text("Grid size", style = MaterialTheme.typography.labelMedium)

                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {

                    for (g in listOf(10f, 20f, 40f, 80f)) FilterChip(c.grid == g, { t.shape = c.copy(grid = g) }, label = { Text("${g.toInt()}") })

                }

                FilterChip(c.equalSides, { t.shape = c.copy(equalSides = !c.equalSides) }, label = { Text("Equal sides (square, circle)") })

                Text(

                    "Hold Shift on the keyboard for equal sides, or to keep a picture's shape while resizing. Snapping pulls edges and centres to the page's other items and to the page middle; guides show what it lined up with.",

                    style = MaterialTheme.typography.bodySmall,

                    color = MaterialTheme.colorScheme.onSurfaceVariant,

                )

            }

        }

    }

}



/**

 * Text style controls for the picked text boxes (or the defaults of new ones when nothing is

 * picked): bold, italic, underline, alignment, list, family and spacing. Each change is one undo step.

 */

@Composable

internal fun TextStyleControls(editor: EditorState) {

    val t = editor.tools

    val picked = editor.selectedTexts()

    val s = t.textStyle

    val first = picked.firstOrNull()

    val bold = first?.bold ?: s.bold

    val italic = first?.italic ?: s.italic

    val underline = first?.underline ?: s.underline

    val align = first?.align ?: s.align

    val list = if (first != null) first.list else s.list

    val family = first?.family ?: s.family

    fun change(label: String, cfg: TextStyleConfig, el: (app.anotelly.core.model.PageElement) -> app.anotelly.core.model.PageElement) {

        t.textStyle = cfg

        editor.editSelectedElements(label, setOf(ElementKind.Text)) { e -> el(e).let { n -> n.copy(h = editor.textHeightOf?.invoke(n)?.takeIf { it > 0f }?.let { h -> maxOf(h, 8f) } ?: n.h) } }

    }

    FilterChip(bold, { change("Bold", s.copy(bold = !bold)) { it.copy(bold = (!bold).takeIf { v -> v }) } }, label = { Text("B") })

    FilterChip(italic, { change("Italic", s.copy(italic = !italic)) { it.copy(italic = (!italic).takeIf { v -> v }) } }, label = { Text("I") })

    FilterChip(underline, { change("Underline", s.copy(underline = !underline)) { it.copy(underline = (!underline).takeIf { v -> v }) } }, label = { Text("U") })

    Divider()

    for ((id, label) in listOf("start" to "Left", "center" to "Centre", "end" to "Right")) {

        FilterChip(align == id, { change("Align text", s.copy(align = id)) { it.copy(align = id.takeIf { v -> v != "start" }) } }, label = { Text(label) })

    }

    Divider()

    for ((id, label) in listOf<Pair<String?, String>>(null to "No list", "bullet" to "• List", "dash" to "- List", "number" to "1. List")) {

        FilterChip(list == id, { change("Change list", s.copy(list = id)) { it.copy(list = id) } }, label = { Text(label) })

    }

    Divider()

    for ((id, label) in TEXT_FAMILIES) {

        FilterChip(family == id, { change("Change font", s.copy(family = id)) { it.copy(family = id.takeIf { v -> v != "sans" }) } }, label = { Text(label) })

    }

}



/** Chooses the page the selection is copied or moved to. */

@Composable

fun SendToPageDialog(editor: EditorState, move: Boolean) {

    val from = editor.selection?.pageId

    val pages = editor.pages.map { it.id }

    LayerAlertDialog(

        onDismissRequest = { editor.sendToPage = null },

        title = { Text(if (move) "Move to page" else "Copy to page") },

        text = {

            androidx.compose.foundation.lazy.LazyColumn(Modifier.width(240.dp).padding(0.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {

                itemsIndexedPages(pages) { index, id ->

                    androidx.compose.material3.TextButton(

                        onClick = { editor.sendToPage = null; editor.sendSelectionToPage(id, move) },

                        enabled = !(move && id == from),

                    ) { Text("Page ${index + 1}${if (id == from) " (this page)" else ""}") }

                }

            }

        },

        confirmButton = {},

        dismissButton = { androidx.compose.material3.TextButton(onClick = { editor.sendToPage = null }) { Text("Cancel") } },

    )

}



private inline fun androidx.compose.foundation.lazy.LazyListScope.itemsIndexedPages(

    pages: List<String>,

    crossinline content: @Composable (Int, String) -> Unit,

) {

    items(pages.size) { content(it, pages[it]) }

}

