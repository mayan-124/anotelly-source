package app.anotelly.core.ui.shell

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import app.anotelly.core.ui.design.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.anotelly.core.model.ElementKind
import app.anotelly.core.model.PageElement
import app.anotelly.core.model.ShapeType
import app.anotelly.core.ui.*
import app.anotelly.core.ui.design.*

/** The shapes the Shape tool draws. "Filled area" is made only by the paint bucket. */
internal val DRAWABLE_SHAPES = ShapeType.entries.filter { it != ShapeType.Region }

/** One shape in the grid: its outline, drawn by the same code that draws it on the page, and its name. */
@Composable
internal fun ShapeTile(type: ShapeType, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) = Box(modifier, propagateMinConstraints = true) {
    val c = Ds.colors
    val finger = LocalFingerSized.current
    // A shape is its own picture; its name is in the tooltip.
    DsTarget(
        name = type.label, onClick = onClick, selected = selected, select = DsSelect.Radio, role = Role.RadioButton,
        shape = DsShape.small, fillWidth = true, visualHeight = if (finger) 48.dp else 40.dp, visualMinWidth = 0.dp,
        touchWidth = 0.dp, touchHeight = if (finger) 48.dp else 40.dp,
        look = { i -> if (i.selected) DsLook(stateColor(c.accentSoft, c.onAccentSoft, i), c.accent, 1.5.dp) else DsLook(stateColor(c.surface, c.onSurface, i), c.outlineStrong) },
    ) { i ->
        val ink = if (i.selected) c.onAccentSoft else c.onSurface
        Column(Modifier.fillMaxWidth().padding(3.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Canvas(Modifier.width(if (type.line) 28.dp else 22.dp).height(if (finger) 24.dp else 20.dp).padding(2.dp)) {
                drawShape(PageElement("tile", ElementKind.Shape.id, 0f, 0f, size.width, size.height, color = ink.toArgb(), shape = type.id, strokeW = 1.5.dp.toPx()))
            }
        }
    }
}

/**
 * The line and fill the controls show and change: the first picked shape's, or the next shape's with nothing picked.
 * As in the old layout, a change applies to the picked shapes and becomes the next shape's style.
 */
internal class ShapeStyle(private val editor: EditorState) {
    private val t = editor.tools
    private val shapes = editor.selectedShapes()
    private val shown = shapes.firstOrNull()
    private val closed = shapes.firstOrNull { !ShapeType.fromId(it.shape).line }

    val color = shown?.color ?: t.shape.color
    val width = shown?.strokeW ?: t.shape.width
    val dash = if (shown != null) shown.dash else t.shape.dash
    /** ARGB, or 0 for none. */
    val fill = if (closed != null) closed.fill ?: 0 else t.shape.fill
    val fillAlpha = if (fill != 0) fill ushr 24 else t.shape.fillAlpha
    /** Lines have nothing to fill. */
    val fillable = shapes.isEmpty() || closed != null

    private fun change(label: String, el: (PageElement) -> PageElement) = editor.editSelectedElements(label, setOf(ElementKind.Shape), el)
    private fun changeFill(label: String, el: (PageElement) -> PageElement) =
        change(label) { if (ShapeType.fromId(it.shape).line) it else el(it) }

    fun setColor(c: Int) { t.shape = t.shape.copy(color = c); change("Change shape colour") { it.copy(color = c) } }
    fun setWidth(w: Float) { t.shape = t.shape.copy(width = w); change("Change line width") { it.copy(strokeW = w) } }
    fun setDash(d: String?) { t.shape = t.shape.copy(dash = d); change("Change line style") { it.copy(dash = d) } }
    fun noFill() { t.shape = t.shape.copy(fill = 0); changeFill("Remove fill") { it.copy(fill = null) } }
    fun setFill(c: Int) {
        val f = withAlpha(c, fillAlpha)
        t.shape = t.shape.copy(fill = f)
        changeFill("Change fill") { it.copy(fill = f) }
    }
    fun setStrength(a: Int) {
        val next = t.shape.fill
        t.shape = t.shape.copy(fillAlpha = a, fill = if (next != 0) withAlpha(next, a) else 0)
        changeFill("Change fill strength") { e -> if ((e.fill ?: 0) == 0) e else e.copy(fill = withAlpha(e.fill!!, a)) }
    }
}

/** The Line and Fill groups. */
@Composable
internal fun ShapeStyleGroups(editor: EditorState) {
    val s = ShapeStyle(editor)
    LineGroup(s.color, s.width, s.dash, onColor = s::setColor, onWidth = s::setWidth, onDash = s::setDash)
    if (s.fillable) ShapeFill(editor)
}

/** The Fill group for the picked closed shapes (lines are left alone), or for the next shape. */
@Composable
internal fun ShapeFill(editor: EditorState) {
    @Suppress("UNUSED_EXPRESSION") editor.version
    val s = ShapeStyle(editor)
    FillGroup(s.fill, s.fillAlpha, onNone = s::noFill, onColor = s::setFill, onStrength = s::setStrength)
}

/** Snapping, grid and equal sides: "More options" of the Shape popover and tray. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ShapeMoreOptions(editor: EditorState) {
    val t = editor.tools
    val c = t.shape
    val finger = LocalFingerSized.current
    DsToggleRow("Snap to angles", c.snapAngle, { t.shape = t.shape.copy(snapAngle = it) }, help = "Lines and arrows turn in steps.", flush = true)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(DsSpace.xs)) {
        for (a in listOf(5f, 15f, 30f, 45f)) DsChip("${a.toInt()}°", selected = c.angleStep == a, onClick = { t.shape = t.shape.copy(angleStep = a) }, compact = !finger, checkMark = false, enabled = c.snapAngle)
    }
    DsToggleRow("Snap to other items", c.snapObjects, { t.shape = t.shape.copy(snapObjects = it) }, help = "Edges and centres line up, with guides.", flush = true)
    DsToggleRow("Snap to grid", c.snapGrid, { t.shape = t.shape.copy(snapGrid = it) }, flush = true)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(DsSpace.xs), verticalArrangement = Arrangement.Center) {
        Text("Grid size", style = DsType.body, color = Ds.colors.onSurface, modifier = Modifier.align(Alignment.CenterVertically))
        for (g in listOf(10f, 20f, 40f, 80f)) DsChip("${g.toInt()}", selected = c.grid == g, onClick = { t.shape = t.shape.copy(grid = g) }, compact = !finger, checkMark = false, enabled = c.snapGrid)
    }
    DsToggleRow("Equal sides", c.equalSides, { t.shape = t.shape.copy(equalSides = it) }, help = "Squares and circles. Windows: hold Shift.", flush = true)
}
