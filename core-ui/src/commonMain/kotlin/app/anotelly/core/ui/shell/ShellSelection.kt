package app.anotelly.core.ui.shell

import app.anotelly.core.model.TextSpans
import app.anotelly.core.model.Checklist
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import app.anotelly.core.ui.design.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import app.anotelly.core.ink.BrushCatalog
import app.anotelly.core.model.ElementKind
import app.anotelly.core.model.ShapeType
import app.anotelly.core.ui.*
import app.anotelly.core.ui.design.*
import kotlin.math.roundToInt

/** One button of the selection bar. [panel] actions open a panel under the bar; the others run at once. */
private class BarItem(val id: String, val icon: DsIcon, val name: String, val shortcut: String?, val panel: Boolean, val run: () -> Unit)

/** The Desk's bar: Beautify, Copy, Recolour, Delete, Transform, then More. Never more than these five. */
private val DESK_ORDER = listOf("playHere", "table", "graph", "branch", "beautify", "copy", "recolour", "delete", "transform")

/** Everything the Desk's bar leaves under "More actions", in the order it is listed. */
private val DESK_REST = listOf("duplicate", "cut", "changeShape", "shapeStyle", "fill", "textStyle", "style", "arrange", "link", "heading", "maths", "sibling")

/** Below this width Beautify and Transform are icons, so the Desk's bar still fits. */
private const val DESK_LABELS = 480f
private const val BAR_PADDING = 6f
private const val BAR_GAP = 2f
/** A button with its word under it, for a finger, which has no tooltips. */
private const val WORD_CELL = 60f

/** The word under a button: shorter than its full name. */
private fun barWord(item: BarItem) = when (item.id) {
    "playHere" -> "Play"; "table" -> "Table"; "graph" -> "Graph"; "branch" -> "Branch"; "beautify" -> "Beautify"; "copy" -> "Copy"; "recolour" -> "Colour"; "delete" -> "Delete"; "transform" -> "Transform"
    else -> item.name
}

/** More keeps a full target first. Keep the common editing actions before optional/destructive ones. */
private fun inlineBarItems(items: List<BarItem>, widthDp: Float, labels: Boolean, cell: Float = DsSize.touch.value): List<BarItem> {
    if (labels) return items
    val slots = ((widthDp - BAR_PADDING * 2 + BAR_GAP) / (cell + BAR_GAP)).toInt()
    val roomForActions = (slots - 1).coerceAtLeast(0)
    if (items.size <= roomForActions) return items
    val keep = listOf("copy", "transform", "recolour", "beautify", "delete")
        .filter { id -> items.any { it.id == id } }.take(roomForActions).toSet()
    return items.filter { it.id in keep }
}

/** The panels that are plain lists of rows. */
private val ROW_PANELS = setOf("transform", "copyTo", "moveTo", "more", "arrange", "keep", "locked")

private fun panelTitle(id: String) = when (id) {
    "recolour" -> "Recolour"
    "transform" -> "Transform"
    "copyTo" -> "Copy to page"
    "moveTo" -> "Move to page"
    "changeShape" -> "Change shape to"
    "shapeStyle" -> "Line and fill"
    "fill" -> "Fill"
    "textStyle" -> "Text style"
    "link" -> "Link"
    "heading" -> "Heading"
    "style" -> "Style"
    "arrange" -> "Arrange"
    "keep" -> "Keep only"
    "locked" -> "Locked on this page"
    else -> "More actions"
}

/**
 * The bar at a selection, and the panel it opens. It sits above the selection (below or beside it when there
 * is no room), follows pan and zoom, keeps the Windows pen off its rectangles, and Esc closes the panel first.
 */
@Composable
internal fun SelectionLayer(ctx: ShellContext, acts: List<ShellAction>, modifier: Modifier = Modifier) {
    val editor = ctx.editor
    val shell = ctx.shell
    val selection = editor.liveSelection() ?: return
    @Suppress("UNUSED_EXPRESSION") editor.version
    // The panel closes when the selection goes or changes in size. Turning or flipping gives the strokes new ids but keeps
    // their number, so the Transform panel stays open for the next turn.
    DisposableEffect(selection.pageId, selection.strokeIds.size, selection.elementIds) { onDispose { shell.barPanel = null } }

    val shapes = editor.selectedShapes()
    val texts = editor.selectedTexts()
    val types = shapes.map { ShapeType.fromId(it.shape) }
    // "Change shape to" swaps lines for lines and outlines for outlines; a filled area cannot be changed.
    val changeable = types.isNotEmpty() && !types.all { it == ShapeType.Region } && types.map { it.line }.distinct().size == 1
    val items = buildMap {
        fun action(id: String, actionId: String = id, name: String? = null) {
            val a = acts.by(actionId)
            put(id, BarItem(id, a.icon ?: DsIcon.More, name ?: a.name, a.shortcut, panel = false, run = a.run))
        }
        fun panel(id: String, icon: DsIcon, name: String = panelTitle(id)) = put(id, BarItem(id, icon, name, null, panel = true) {})
        val one = editor.singleElement()?.second?.type
        if (one == ElementKind.Table) action("table")
        if (one == ElementKind.Graph) action("graph")
        if (acts.any { it.id == "playHere" && it.enabled }) action("playHere")
        if (editor.mindBox() != null) { action("branch"); action("sibling") }
        if (selection.strokeIds.isNotEmpty() || selection.splits.isNotEmpty()) action("maths")
        action("copy"); action("cut"); action("duplicate"); action("delete")
        panel("recolour", DsIcon.Palette, acts.by("recolour").name)
        panel("transform", DsIcon.RotateRight)
        if (changeable) panel("changeShape", DsIcon.Shapes)
        if (shapes.isNotEmpty()) panel("shapeStyle", DsIcon.LineStyle)
        if (types.any { !it.line }) panel("fill", DsIcon.Bucket)
        if (texts.isNotEmpty()) panel("textStyle", DsIcon.Text)
        if (editor.canBeautify && editor.hasConvertibleInk()) action("beautify", name = "Beautify handwriting")
        panel("style", DsIcon.Palette, "Style: width, opacity, pen")
        if (editor.linkTarget() != null) panel("link", DsIcon.Link, "Link…")
        if (editor.headingInk().isNotEmpty()) panel("heading", DsIcon.Bookmark, if (editor.inkHeading() == null) "Make a heading…" else "Heading…")
        panel("arrange", DsIcon.Layers, "Arrange")
        panel("keep", DsIcon.Lasso, "Keep only…")
        panel("locked", DsIcon.Lock, "Locked items on this page")
    }
    // Rows that live only under "More actions".
    val inkText = if (editor.canBeautify) editor.selectedInkText() else emptyList()
    val extra = buildList {
        add("selectAll")
        if (editor.selectionItemCount() >= 2) add("group")
        if (editor.selectedGroups().isNotEmpty()) add("ungroup")
        if (editor.canLockSelection()) add("lock")
        if (editor.singleStroke() != null) { add("similarColour"); add("similarPen") }
        add("keep")
        if (selection.pageId.let { editor.lockedElements(it).isNotEmpty() }) add("locked")
        if (inkText.isNotEmpty()) add("showOriginal")
        if (inkText.size == 1) add("editText")
        if (acts.any { it.id == "show3d" }) add("show3d")
        for (id in listOf("copyAsPicture", "sharePicture", "savePicture", "turnIntoPicture")) add(id)
    }

    val finger = LocalFingerSized.current
    // Copy and Move open page lists from More actions and Transform.
    val panelId = shell.barPanel?.takeIf { it == "more" || it in items || (it in listOf("copyTo", "moveTo") && editor.pages.size > 1) }
    BoxWithConstraints(modifier.fillMaxSize()) {
        val labels = maxWidth.value >= DESK_LABELS && !finger
        val primary = DESK_ORDER.mapNotNull(items::get)
        val shown = inlineBarItems(primary, maxWidth.value, labels, if (finger) WORD_CELL else DsSize.touch.value)
        // Non-fitting actions use the same More rows and handlers as the secondary actions.
        val overflow = primary.filter { it !in shown } + DESK_REST.mapNotNull(items::get)
        val density = LocalDensity.current.density
        val press = { it: BarItem -> if (it.panel) shell.barPanel = if (panelId == it.id) null else it.id else { shell.barPanel = null; it.run() } }
        Anchored(editor, density, bar = {
            if (editor.picture() != null && shell.barPanel != "more") {
                PictureBar(editor,Modifier.blocksPen(editor,"selectionBar").floatingPanel(DsShape.medium)) { shell.barPanel = "more" }
            } else DeskSelectionBar(editor, shown, panelId, labels, press) { shell.barPanel = if (panelId == "more") null else "more" }
        }, panel = panelId?.let { id ->
            @Composable {
                TrackLayer { shell.barPanel = null }
                Column(
                    Modifier.blocksPen(editor, "selectionPanel").width(panelWidth(id, finger).forWords()).floatingPanel(RoundedCornerShape(DeskRadius.shelf))
                        // Taps on the panel's own empty space must not reach the page under it.
                        .pointerInput(Unit) { detectTapGestures { } }
                        .semantics { paneTitle = panelTitle(id) }.arrowKeyFocus()
                        .verticalScroll(rememberScrollState()).padding(DsSpace.sm),
                    // The Desk's lists of rows sit close, so Transform fits a short window.
                    verticalArrangement = Arrangement.spacedBy(if (id in ROW_PANELS) 0.dp else DsSpace.sm),
                ) {
                    Text(panelTitle(id), style = DsType.bodyStrong, color = Ds.colors.onSurface)
                    PanelBody(id, ctx, acts, overflow, extra)
                }
            }
        })
    }
}

private fun panelWidth(id: String, finger: Boolean) = when (id) {
    "transform", "copyTo", "moveTo", "changeShape", "arrange", "keep", "locked" -> 248.dp
    "more" -> 320.dp
    else -> if (finger) 320.dp else 288.dp
}

/**
 * The Desk's bar: a rounded ledge, the handwriting action as a filled pill and Transform as a soft one with its words,
 * icons with tooltips for the rest. In a narrow window both pills are icons.
 */
@Composable
private fun DeskSelectionBar(editor: EditorState, shown: List<BarItem>, panelId: String?, labels: Boolean, press: (BarItem) -> Unit, more: () -> Unit) {
    val c = Ds.colors
    Row(
        Modifier.blocksPen(editor, "selectionBar").floatingPanel(RoundedCornerShape(28.dp)).padding(horizontal = BAR_PADDING.dp, vertical = 2.dp)
            .semantics { paneTitle = Words.say("Selection actions") },
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(BAR_GAP.dp),
    ) {
        if (LocalFingerSized.current) {
            for (it in shown) WordButton(it.name, barWord(it), it.icon, panelId == it.id, it.id == "beautify") { press(it) }
            WordButton("More actions", "More", DsIcon.MoreHorizontal, panelId == "more", false, more)
            return@Row
        }
        for (it in shown) when {
            it.id == "beautify" && labels -> BarPill("Beautify", it.name, it.icon, c.accent, c.onAccent, leading = true) { press(it) }
            it.id == "transform" && labels -> {
                Box(Modifier.padding(horizontal = 4.dp).width(1.dp).height(26.dp).background(c.outline))
                BarPill("Transform", it.name, if (panelId == it.id) DsIcon.ChevronUp else DsIcon.ChevronDown, c.accentSoft, c.onAccentSoft, leading = false, selected = panelId == it.id) { press(it) }
            }
            else -> DsIconButton(it.icon, { press(it) }, name = it.name, shortcut = it.shortcut, selected = panelId == it.id, toggle = it.panel, shape = DsShape.full)
        }
        DsIconButton(DsIcon.MoreHorizontal, more, name = "More actions", selected = panelId == "more", shape = DsShape.full)
    }
}

/** A button for a finger: its picture with a word under it. */
@Composable
private fun WordButton(name: String, word: String, icon: DsIcon, selected: Boolean, strong: Boolean, onClick: () -> Unit) {
    val c = Ds.colors; val fill = if (strong) c.accent else if (selected) c.accentSoft else Color.Transparent; val ink = if (strong) c.onAccent else if (selected) c.onAccentSoft else c.onSurface
    DsTarget(name = name, onClick = onClick, selected = selected, select = DsSelect.Toggle, shape = RoundedCornerShape(20.dp), visualHeight = 52.dp, visualMinWidth = WORD_CELL.dp, touchHeight = 52.dp, touchWidth = WORD_CELL.dp, tooltip = false, look = { i -> DsLook(stateColor(fill, ink, i)) }) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) { DsIconImage(icon, ink, Modifier.size(DsSize.iconChrome)); CappedFontScale(1.1f) { Text(word, style = DsType.tiny, color = ink, maxLines = 1, softWrap = false) } }
    }
}

/** A button of the Desk's bar with its words; [name] is what it is called when spoken. */
@Composable
private fun BarPill(label: String, name: String, icon: DsIcon, fill: Color, ink: Color, leading: Boolean, selected: Boolean = false, onClick: () -> Unit) {
    DsTarget(
        name = name, onClick = onClick, selected = selected, select = if (selected) DsSelect.Toggle else DsSelect.None, shape = DsShape.full,
        visualHeight = 44.dp, touchHeight = DsSize.touch, look = { i -> DsLook(stateColor(fill, ink, i)) },
    ) {
        Row(Modifier.padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (leading) DsIconImage(icon, ink, Modifier.size(DsSize.iconChrome))
            Text(label, style = DsType.bodyStrong, color = ink, maxLines = 1)
            if (!leading) DsIconImage(icon, ink, Modifier.size(14.dp))
        }
    }
}

/** Places the bar by the selection and the panel next to the bar, on the side away from the selection when it fits. */
@Composable
private fun Anchored(editor: EditorState, density: Float, bar: @Composable () -> Unit, panel: (@Composable () -> Unit)?) {
    Layout(contents = listOf(bar, panel ?: {}), modifier = Modifier.fillMaxSize()) { (barM, panelM), constraints ->
        val w = constraints.maxWidth
        val h = constraints.maxHeight
        val gap = SelectionBarPlacement.GAP_DP * density
        val barP = barM.firstOrNull()?.measure(Constraints(maxWidth = w, maxHeight = h))
        val box = SelectionBarPlacement.obstacle(editor, density)
        val bw = barP?.width ?: 0
        val bh = barP?.height ?: 0
        val spot = if (box == null) SelectionBarPlacement.Spot(((w - bw) / 2f).coerceAtLeast(0f), 0f)
        else SelectionBarPlacement.place(box, bw.toFloat(), bh.toFloat(), w.toFloat(), h.toFloat(), gap)
        val panelP = panelM.firstOrNull()?.measure(Constraints(maxWidth = w, maxHeight = h))
        layout(w, h) {
            barP?.place(IntOffset(spot.x.roundToInt(), spot.y.roundToInt()))
            if (panelP != null) {
                val at = SelectionBarPlacement.panel(box, spot, bw.toFloat(), bh.toFloat(), panelP.width.toFloat(), panelP.height.toFloat(), w.toFloat(), h.toFloat(), gap)
                panelP.place(IntOffset(at.x.roundToInt(), at.y.roundToInt()))
            }
        }
    }
}

@Composable
private fun ColumnScope.PanelBody(id: String, ctx: ShellContext, acts: List<ShellAction>, overflow: List<BarItem>, extra: List<String>) {
    val editor = ctx.editor
    val shell = ctx.shell
    val close = { shell.barPanel = null }
    when (id) {
        "recolour" -> {
            val recent = ctx.app.settings.recentColors.filter { it !in ctx.app.settings.palette.colors }
            ColourRow(paletteColours() + recent, { false }, "Recolour") { editor.recolorSelection(it) }
        }
        "transform" -> {
            // The pictures say it all: no words.
            Row { for (a in listOf("flipH", "flipV", "turnLeft", "turnRight").map { acts.by(it) }) Box(Modifier.weight(1f), contentAlignment = Alignment.Center) { DsIconButton(a.icon!!, a.run, name = a.name, shortcut = a.shortcut, shape = DsShape.full) } }
            if (editor.pages.size > 1) DsMenuItem("Move to page…", { shell.barPanel = "moveTo" }, icon = DsIcon.MoveTo)
        }
        "copyTo", "moveTo" -> {
            val move = id == "moveTo"
            val from = editor.selection?.pageId
            for ((i, page) in editor.pages.withIndex()) DsMenuItem(
                "Page ${i + 1}${if (page.id == from) " (this page)" else ""}", { close(); editor.sendSelectionToPage(page.id, move) },
                enabled = !(move && page.id == from),
            )
        }
        "changeShape" -> {
            val picked = editor.selectedShapes()
            val line = ShapeType.fromId(picked.firstOrNull()?.shape).line
            // The same drawn tiles as the Shape popover: the whole set fits a short window.
            TileGrid(3, DRAWABLE_SHAPES.filter { it.line == line }.map { type ->
                val tile: @Composable (Modifier) -> Unit = { m -> ShapeTile(type, picked.all { it.shape == type.id }, { close(); editor.changeSelectedShapeType(type) }, m) }
                tile
            })
        }
        "shapeStyle" -> ShapeStyleGroups(editor)
        "fill" -> ShapeFill(editor)
        "textStyle" -> PickedTextStyle(editor)
        "link" -> LinkPanel(ctx, close)
        "heading" -> HeadingPanel(ctx, close)
        "style" -> StylePanel(editor)
        "arrange" -> ArrangePanel(editor, acts, close)
        "keep" -> KeepPanel(editor, close)
        "locked" -> editor.selection?.pageId?.let { LockedPanel(editor, it) }
        "more" -> {
            fun row(id: String, name: String, icon: DsIcon, stay: Boolean = false, run: () -> Unit) = IconItem(name, shortWord(id, name), icon) { if (!stay) close(); run() }
            IconTiles(listOfNotNull(if (editor.pages.size > 1) row("copyTo", "Copy to page", DsIcon.CopyTo, true) { shell.barPanel = "copyTo" } else null) +
                overflow.map { item -> IconItem(item.name, shortWord(item.id, item.name), item.icon, item.shortcut) { if (item.panel) shell.barPanel = item.id else { close(); item.run() } } } +
                extra.mapNotNull { id -> when (id) {
                    "similarColour" -> row(id, "Select the same colour on this page", DsIcon.Palette) { editor.selectSimilar(Similar.Colour) }
                    "similarPen" -> row(id, "Select the same pen on this page", DsIcon.Pen) { editor.selectSimilar(Similar.Pen) }
                    "keep" -> row(id, "Keep only…", DsIcon.Lasso, true) { shell.barPanel = "keep" }
                    "locked" -> row(id, "Locked items on this page", DsIcon.Lock, true) { shell.barPanel = "locked" }
                    "showOriginal" -> row(id, "Show original ink", DsIcon.History) { editor.showOriginalInk() }
                    "editText" -> row(id, "Edit text", DsIcon.Text) { editor.requestRetype() }
                    else -> acts.firstOrNull { it.id == id }?.let { a -> IconItem(if (id == "lock") "Lock" else a.name, shortWord(id, a.name), a.icon ?: DsIcon.More, a.shortcut, a.enabled) { close(); a.run() } }
                } }, 4)
        }
    }
}

/** Format of the picked text boxes. As in the old layout, the choice also becomes the next box's style. */
@Composable
private fun PickedTextStyle(editor: EditorState) {
    val t = editor.tools
    val first = editor.selectedTexts().firstOrNull() ?: return
    val format = TextFormat(first.bold == true, first.italic == true, first.underline == true, first.align ?: "start", first.list, first.family ?: "sans")
    TextPresetChips(TextPreset.of(first)) { p ->
        editor.editSelectedElements("Text style", setOf(ElementKind.Text)) { e ->
            val n = p.on(e)
            n.copy(h = editor.textHeightOf?.invoke(n)?.takeIf { it > 0f }?.let { maxOf(it, 8f) } ?: n.h)
        }
    }
    TextFormatGroup(format) { next ->
        t.textStyle = t.textStyle.copy(bold = next.bold, italic = next.italic, underline = next.underline, align = next.align, list = next.list, family = next.family)
        val label = when {
            next.bold != format.bold -> "Bold"
            next.italic != format.italic -> "Italic"
            next.underline != format.underline -> "Underline"
            next.align != format.align -> "Align text"
            next.list != format.list -> "Change list"
            else -> "Change font"
        }
        editor.editSelectedElements(label, setOf(ElementKind.Text)) { e ->
            val n = when (label) {
                "Bold" -> e.copy(bold = next.bold.takeIf { it })
                "Italic" -> e.copy(italic = next.italic.takeIf { it })
                "Underline" -> e.copy(underline = next.underline.takeIf { it })
                "Align text" -> e.copy(align = next.align.takeIf { it != "start" })
                // Leaving a to-do list takes its marks along; the words stay.
                "Change list" -> e.copy(list = next.list, text = if (e.list == Checklist.LIST && next.list != Checklist.LIST) Checklist.words(e.text.orEmpty()) else e.text)
                else -> e.copy(family = next.family.takeIf { it != "sans" })
            }.let { TextSpans.wholeBox(e, it) }
            n.copy(h = editor.textHeightOf?.invoke(n)?.takeIf { it > 0f }?.let { maxOf(it, 8f) } ?: n.h)
        }
    }
}
