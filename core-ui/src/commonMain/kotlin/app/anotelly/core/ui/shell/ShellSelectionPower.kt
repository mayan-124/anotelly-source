package app.anotelly.core.ui.shell

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import app.anotelly.core.ui.design.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import app.anotelly.core.model.ArrangeOp
import app.anotelly.core.model.BrushIds
import app.anotelly.core.model.ElementKind
import app.anotelly.core.ui.*
import app.anotelly.core.ui.design.*
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.roundToInt

// ---- The Lasso tray ----

/** The Lasso tray: how a loop combines, its shape, what it may pick, and the Advanced options. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ColumnScope.LassoTrayBody(ctx: ShellContext) {
    val t = ctx.editor.tools
    val finger = LocalFingerSized.current
    val prefs = t.selectPrefs
    TrayLabel("When you draw a loop", "New replaces the selection, Add joins the loop to it, Remove takes the loop out of it. A tap picks one thing, a tap on it again drops it.")
    DeskSegmented(LassoMode.entries.map { it.label }, t.lassoMode.ordinal) { t.lassoMode = LassoMode.entries[it] }
    TrayLabel("Select with", "Rectangle drags a box. It cuts strokes at its edge like the loop does.")
    DeskSegmented(SelectShape.entries.map { it.label }, prefs.shape.ordinal, listOf(DsIcon.Lasso, DsIcon.BoxSelect)) { t.selectPrefs = prefs.copy(shape = SelectShape.entries[it]) }
    TrayLabel("What to pick", "Only these are picked by a loop, a box, a tap and Select all. Locked things and ink hidden under typed text are never picked.")
    FlowRow(horizontalArrangement = Arrangement.spacedBy(DsSpace.xs)) {
        for (k in SelectKind.entries) DsChip(k.label, k in prefs.kinds, { t.selectPrefs = prefs.toggled(k) }, compact = !finger, checkMark = false)
    }
    PopDisclosure("Advanced") {
        DsToggleRow("Pick whole strokes with the box", prefs.rectWhole, { t.selectPrefs = prefs.copy(rectWhole = it) }, help = "A box picks every stroke it touches instead of cutting at its edge.", flush = true)
        DsToggleRow("Snap pictures, shapes and text", prefs.snapElements, { t.selectPrefs = prefs.copy(snapElements = it) }, help = "While moving, to the page and to other things. Hold Alt on Windows to turn it off.", flush = true)
        DsToggleRow("Snap handwriting", prefs.snapInk, { t.selectPrefs = prefs.copy(snapInk = it) }, help = "Loose ink and groups holding ink snap as well.", flush = true)
        PopLabel("Picture of a selection")
        DeskSegmented(PictureBackground.entries.map { it.label }, prefs.pictureBackground.ordinal) { t.selectPrefs = prefs.copy(pictureBackground = PictureBackground.entries[it]) }
        DeskSegmented(listOf("1×", "2×", "3×"), prefs.pictureScale - 1) { t.selectPrefs = prefs.copy(pictureScale = it + 1) }
        Help("Size of Copy as picture, Share and Turn into picture, never above 4096 px on the long side.")
        DsToggleRow("Use Ctrl+Alt shortcuts", prefs.ctrlAltKeys, { t.selectPrefs = prefs.copy(ctrlAltKeys = it) }, help = "Group, lock, arrange and copy as picture on Windows. Turn off if your keyboard layout types characters with them.", flush = true)
    }
}

// ---- Style ----

private const val MIN_W = 0.2f
private const val MAX_W = 60f
private fun widthToSlider(w: Float) = (ln(w.coerceIn(MIN_W, MAX_W) / MIN_W) / ln(MAX_W / MIN_W)).coerceIn(0f, 1f)
private fun sliderToWidth(s: Float) = ((MIN_W * exp(s.coerceIn(0f, 1f) * ln(MAX_W / MIN_W)) * 10).roundToInt() / 10f).coerceIn(MIN_W, MAX_W)

private val PEN_NAMES = mapOf(
    BrushIds.INK_BALLPOINT to "Ballpoint", BrushIds.INK_PEN to "Pen", BrushIds.INK_FOUNTAIN to "Fountain", BrushIds.PENCIL to "Pencil",
    BrushIds.MARKER to "Marker", BrushIds.BRUSH to "Brush", BrushIds.CALLIGRAPHY to "Calligraphy", BrushIds.HIGHLIGHTER to "Highlighter",
)

/** What can change about the selection: width, opacity and pen of ink; outline width and opacity of shapes, text and stickers. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ColumnScope.StylePanel(editor: EditorState) {
    @Suppress("UNUSED_EXPRESSION") editor.version
    val info = editor.selectionStyle() ?: return
    val finger = LocalFingerSized.current
    val ink = info.inkCount > 0
    if (ink || info.shapeCount > 0) {
        val current = if (ink) info.width else info.shapeWidth
        var live by remember(current, info.inkCount, info.shapeCount) { mutableStateOf(current) }
        DsSliderRow(
            "Width", live?.let { formatTenths(it) } ?: "Mixed", widthToSlider(live ?: info.widthRange?.start ?: 2f),
            onValueChange = { live = sliderToWidth(it) },
            onValueChangeFinished = { live?.let { editor.setSelectionWidth(it) } },
            trailing = { NumberField(live ?: info.widthRange?.start ?: 2f, MIN_W..MAX_W, "pt", "Width in points") { editor.setSelectionWidth(it) } },
        )
        if (ink && info.width == null) Explain("The strokes have different widths (${formatTenths(info.widthRange!!.start)} to ${formatTenths(info.widthRange.endInclusive)}). Moving the slider gives them all one width; the buttons keep the differences.")
        if (ink) {
            PopLabel("Scale every width")
            Row(horizontalArrangement = Arrangement.spacedBy(DsSpace.xs)) {
                for ((label, f) in listOf("÷2" to 0.5f, "−20%" to 0.8f, "+25%" to 1.25f, "×2" to 2f))
                    DsChip(label, false, { editor.scaleSelectionWidth(f) }, choice = false, compact = !finger, modifier = Modifier.weight(1f))
            }
        }
    }
    if (ink || info.opacityElements > 0) {
        val current = if (ink) info.opacity else info.elementOpacity
        PopLabel("Opacity" + if (current == null) " (mixed)" else "")
        Row(horizontalArrangement = Arrangement.spacedBy(DsSpace.xs)) {
            for (o in listOf(1f, 0.75f, 0.5f, 0.25f)) {
                val pct = (o * 100).roundToInt()
                DsChip("$pct%", current != null && kotlin.math.abs(current - o) < 0.01f, { editor.setSelectionOpacity(o) }, compact = !finger, checkMark = false, modifier = Modifier.weight(1f))
            }
        }
    }
    if (ink) {
        PopLabel("Pen" + if (info.brushId == null) " (mixed)" else "")
        if (info.canChangePen) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(DsSpace.xs)) {
                for (id in SWITCHABLE_PENS) DsChip(PEN_NAMES[id] ?: id, info.brushId == id, { editor.setSelectionPen(id) }, compact = !finger, checkMark = false)
            }
            Help("Colour, width and opacity stay. Textured brushes keep their own brush.")
        } else Help("Textured brushes keep their own brush: only colour, width and opacity change.")
    }
    if (!ink && info.shapeCount == 0 && info.opacityElements == 0) Explain("Nothing in the selection has a width or opacity to change. Text, shapes and pictures have their own style rows.")
}

private fun formatTenths(v: Float): String = if (v == v.roundToInt().toFloat()) "${v.roundToInt()} pt" else "${(v * 10).roundToInt() / 10f} pt"

// ---- Arrange ----

@Composable
internal fun ColumnScope.ArrangePanel(editor: EditorState, acts: List<ShellAction>, close: () -> Unit) {
    @Suppress("UNUSED_EXPRESSION") editor.version
    for ((id, op) in listOf("toFront" to ArrangeOp.ToFront, "forward" to ArrangeOp.Forward, "backward" to ArrangeOp.Backward, "toBack" to ArrangeOp.ToBack)) {
        val a = acts.by(id)
        DsMenuItem(a.name, { editor.arrangeSelection(op) }, icon = a.icon, shortcut = a.shortcut)
    }
    val front = editor.inFrontOfInk()
    if (front != null) {
        DsMenuItem("In front of ink", { editor.setInFrontOfInk(true) }, checked = front)
        DsMenuItem("Behind ink", { editor.setInFrontOfInk(false) }, checked = !front)
    }
    Help("Ink is arranged among ink, other things among other things. Tape and hidden areas stay on top. A highlighter sent to the back sits behind the writing it marks.")
}

// ---- Keep only / locked ----

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ColumnScope.KeepPanel(editor: EditorState, close: () -> Unit) {
    val finger = LocalFingerSized.current
    var picked by remember { mutableStateOf(setOf(SelectKind.Ink)) }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(DsSpace.xs)) {
        for (k in SelectKind.entries.drop(1)) DsChip(k.label, k in picked, { picked = if (k in picked) picked - k else picked + k }, compact = !finger, checkMark = false)
    }
    DsButton("Keep only these", { editor.keepOnly(picked); close() }, enabled = picked.isNotEmpty())
    Help("Narrows what is selected now. It works on the page you are on.")
}

@Composable
internal fun ColumnScope.LockedPanel(editor: EditorState, pageId: String) {
    @Suppress("UNUSED_EXPRESSION") editor.version
    val locked = editor.lockedElements(pageId)
    if (locked.isEmpty()) Explain("Nothing is locked on this page.")
    for ((i, e) in locked.withIndex()) {
        val name = when (e.type) { ElementKind.Image -> "Picture"; ElementKind.Text -> "Text"; ElementKind.Shape -> "Shape"; ElementKind.Sticker -> "Sticker"; else -> "Item" }
        DsMenuItem("Unlock $name ${i + 1}", { editor.unlock(pageId, e.id) }, icon = DsIcon.Lock)
    }
    Help("A locked thing cannot be picked, moved or deleted. You can still write over it.")
}

// ---- Chips over the page: Locked, Paste here, and the drag's small bar ----

/**
 * "Locked. Unlock?" and "Paste here" at the tap, and the small Move / Copy bar while a selection is dragged to
 * another page. They disappear at the next touch of the page.
 */
@Composable
internal fun BoxScope.SelectionChips(ctx: ShellContext) {
    val editor = ctx.editor
    @Suppress("UNUSED_EXPRESSION") editor.version
    val density = androidx.compose.ui.platform.LocalDensity.current.density
    val vp = editor.viewport
    val hint = editor.lockedHint
    if (hint != null) {
        val i = vp.layout.indexOf(hint.pageId)
        val e = editor.state.element(hint.pageId, hint.elementId)
        if (i >= 0 && e != null) ChipAt(editor, vp.pageToScreenX(i, e.centerX), vp.pageToScreenY(i, e.y), density, "lockedChip") {
            Text("Locked.", style = DsType.body, color = Ds.colors.onSurface, modifier = Modifier.padding(start = DsSpace.md))
            DsChip("Unlock?", false, { editor.unlock(hint.pageId, hint.elementId) }, choice = false, compact = true)
        }
    }
    val paste = editor.pasteHint
    if (paste != null && !InkClipboard.isEmpty) {
        val i = vp.layout.indexOf(paste.pageId)
        if (i >= 0) ChipAt(editor, vp.pageToScreenX(i, paste.x), vp.pageToScreenY(i, paste.y), density, "pasteChip") {
            DsChip("Paste here", false, {
                editor.pasteHint = null
                val b = clipboardBounds()
                editor.paste(paste.pageId, paste.x - (b?.width ?: 0f) / 2f, paste.y - (b?.height ?: 0f) / 2f)
            }, choice = false, compact = true, leadingIcon = DsIcon.Paste)
        }
    }
    if (editor.selectionPreview != null && editor.pages.size > 1 && editor.tools.tool == Tool.Lasso) {
        Row(
            Modifier.align(Alignment.TopCenter).padding(top = DsSpace.sm).blocksPen(editor, "dragBar").floatingPanel(RoundedCornerShape(24.dp))
                .padding(horizontal = DsSpace.xs, vertical = 2.dp).semantics { paneTitle = Words.say("Dragging to another page") },
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(DsSpace.xs),
        ) {
            DsChip("Move", !editor.dragCopy, { editor.dragCopy = false }, compact = true, checkMark = false)
            DsChip("Copy", editor.dragCopy, { editor.dragCopy = true }, compact = true, checkMark = false)
        }
    } else if (editor.selectionPreview == null && editor.dragCopy) editor.dragCopy = false
}

/** A small floating row with its bottom-centre at ([x], [y]) screen px, above the point when there is room. */
@Composable
private fun BoxScope.ChipAt(editor: EditorState, x: Float, y: Float, density: Float, owner: String, content: @Composable RowScope.() -> Unit) {
    Layout(
        content = {
            Row(
                Modifier.blocksPen(editor, owner).floatingPanel(RoundedCornerShape(24.dp)).padding(horizontal = DsSpace.xs, vertical = 2.dp)
                    // Taps on the chip's own space must not reach the page under it.
                    .pointerInput(Unit) { detectTapGestures { } },
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(DsSpace.xs), content = content,
            )
        },
        modifier = Modifier.matchParentSize(),
    ) { measurables, constraints ->
        val p = measurables.first().measure(androidx.compose.ui.unit.Constraints(maxWidth = constraints.maxWidth, maxHeight = constraints.maxHeight))
        val gap = (10 * density).toInt()
        val px = (x - p.width / 2f).roundToInt().coerceIn(0, (constraints.maxWidth - p.width).coerceAtLeast(0))
        var py = (y - p.height - gap).roundToInt()
        if (py < 0) py = (y + gap).roundToInt()
        py = py.coerceIn(0, (constraints.maxHeight - p.height).coerceAtLeast(0))
        layout(constraints.maxWidth, constraints.maxHeight) { p.place(IntOffset(px, py)) }
    }
}
