package app.anotelly.core.ui.shell

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import app.anotelly.core.ui.design.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.anotelly.core.ink.BrushCatalog
import app.anotelly.core.model.ElementKind
import app.anotelly.core.model.PageElement
import app.anotelly.core.model.ShapeType
import app.anotelly.core.model.Stickers
import app.anotelly.core.ui.*
import app.anotelly.core.ui.design.*

/*
 * The Desk's trays for Shape, Text, Insert and More tools (docs/features/desk-shell.md 12).
 * They set the same tool state as the Strip's popovers.
 */

/** A choice tile: a picture over its name, the selected one tinted and outlined. [name] is what it is called when spoken. */
@Composable
private fun DeskTile(
    name: String,
    onClick: () -> Unit,
    height: Dp,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    enabled: Boolean = true,
    label: String = name,
    picture: @Composable (ink: Color) -> Unit,
) = Box(modifier, propagateMinConstraints = true) {
    val c = Ds.colors
    DsTarget(
        name = name, onClick = onClick, enabled = enabled, selected = selected, select = DsSelect.Radio, role = Role.RadioButton,
        shape = DsShape.medium, tooltip = label.isEmpty(), fillWidth = true, visualHeight = height, visualMinWidth = 0.dp, touchWidth = 0.dp, touchHeight = height,
        look = { i -> if (i.selected) DsLook(stateColor(c.accentSoft, c.onAccentSoft, i), c.accent, 1.5.dp) else DsLook(stateColor(c.surfaceRaised, c.onSurface, i), c.outline) },
    ) { i ->
        val ink = when { !i.enabled -> c.disabled(c.onSurface); i.selected -> c.onAccentSoft; else -> c.onSurface }
        Column(Modifier.fillMaxWidth().padding(horizontal = 2.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            picture(ink)
            if (label.isNotEmpty()) { Spacer(Modifier.height(2.dp)); Text(label, style = DsType.caption, color = ink, maxLines = 1, textAlign = TextAlign.Center) }
        }
    }
}

/** A tool or a place in the More tools tray: icon and name, tinted when it is the tool in hand. */
@Composable
private fun DeskRow(a: ShellAction, selected: Boolean, onClick: () -> Unit) {
    val c = Ds.colors
    val height = if (LocalFingerSized.current) DsSize.touch else 44.dp
    DsTarget(
        name = a.name, onClick = onClick, enabled = a.enabled, selected = selected, select = if (selected) DsSelect.Toggle else DsSelect.None,
        role = Role.Button, tooltip = false, fillWidth = true, shape = DsShape.medium, shortcut = a.shortcut, visualHeight = height, touchHeight = height,
        look = { i -> DsLook(if (i.selected) c.accentSoft else stateColor(Color.Transparent, c.onSurface, i)) },
    ) { i ->
        val fg = if (i.enabled) c.onSurface else c.disabled(c.onSurface)
        Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            a.icon?.let { DsIconImage(it, if (i.selected) c.accent else fg, Modifier.size(DsSize.iconChrome)) }
            Text(a.name, style = if (i.selected) DsType.bodyStrong else DsType.body, color = fg, maxLines = 1, modifier = Modifier.weight(1f))
            val note = a.disabledReason.takeIf { !i.enabled } ?: a.shortcut.takeIf { LocalShowShortcuts.current }
            if (note != null) Text(note, style = DsType.caption, color = if (i.enabled) c.onSurfaceMuted else fg, maxLines = 1)
        }
    }
}

@Composable
private fun Rule() = Box(Modifier.padding(top = DsSpace.xs).fillMaxWidth().height(1.dp).background(Ds.colors.outline))

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ShapeTray(ctx: ShellContext) {
    val editor = ctx.editor
    val t = editor.tools
    @Suppress("UNUSED_EXPRESSION") editor.version
    val style = ShapeStyle(editor)
    val finger = LocalFingerSized.current
    TileGrid(4, DRAWABLE_SHAPES.map { type ->
        val tile: @Composable (Modifier) -> Unit = { m ->
            DeskTile(type.label, { editor.chooseNextShapeType(type) }, 44.dp, m, selected = t.shape.type == type, label = "") { ink -> ShapeGlyph(type, ink) }
        }
        tile
    }, DsSpace.sm)

    TrayLabel("Line")
    ColourRow(paletteColours(style.color), { it == style.color }, "Line", onPick = style::setColor)
    ValueRow("Line width") { NumberField(style.width, LineWidth.MIN..LineWidth.MAX, "pt", "Line width in points, 0.5 to 40", style::setWidth) }
    DeskSlider("Line width", "${style.width} pt", LineWidth.toSlider(style.width), { style.setWidth(LineWidth.fromSlider(it)) })
    DeskSegmented(DASHES.map { it.second }, DASHES.indexOfFirst { it.first == style.dash }.coerceAtLeast(0), DASH_ICONS) { style.setDash(DASHES[it].first) }

    if (style.fillable) {
        @Composable fun none() = DsChip("No fill", selected = style.fill == 0, onClick = style::noFill, compact = !finger)
        @Composable fun dots() = ColourRow(
            paletteColours(style.fill), { style.fill != 0 && (style.fill and 0xFFFFFF) == (it and 0xFFFFFF) }, "Fill",
            alpha = style.fillAlpha / 255f, onPick = style::setFill,
        )
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            // "No fill" leads the dots when they fit beside it, otherwise it sits on the label's line.
            val oneRow = maxWidth >= 100.dp + (if (finger) DsSize.touch else DsSize.popoverDotCell) * (paletteColours(style.fill).size + 1)
            Column(verticalArrangement = Arrangement.spacedBy(DsSpace.sm)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.weight(1f)) { TrayLabel("Fill") }
                    if (!oneRow) none()
                }
                if (oneRow) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(DsSpace.sm)) {
                    none()
                    Box(Modifier.weight(1f)) { dots() }
                } else dots()
            }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(DsSpace.sm)) {
            for ((a, label) in FILL_STRENGTHS) DsChip(label, selected = style.fillAlpha == a, onClick = { style.setStrength(a) }, compact = !finger, checkMark = false)
        }
    }
    var more by remember { mutableStateOf(false) }
    TrayMoreOptions(open = more) { more = !more }
    if (more) ShapeMoreOptions(editor)
}

/** A shape's outline, drawn by the same code that draws it on the page. */
@Composable
private fun ShapeGlyph(type: ShapeType, ink: Color) {
    Canvas(Modifier.width(if (type.line) 28.dp else 22.dp).height(22.dp).padding(2.dp)) {
        drawShape(PageElement("tile", ElementKind.Shape.id, 0f, 0f, size.width, size.height, color = ink.toArgb(), shape = type.id, strokeW = 1.5.dp.toPx()))
    }
}

@Composable
internal fun TextTray(ctx: ShellContext) {
    val t = ctx.editor.tools
    val st = t.textStyle
    val format = TextFormat(st.bold, st.italic, st.underline, st.align, st.list, st.family)
    fun set(f: TextFormat) {
        t.textStyle = t.textStyle.copy(bold = f.bold, italic = f.italic, underline = f.underline, align = f.align, list = f.list, family = f.family)
    }
    TextPresetChips(TextPreset.entries.firstOrNull { if (st.heading > 0) it.heading == st.heading else it.heading == 0 && it.size == t.textSize && it.bold == st.bold }) { p ->
        t.textSize = p.size
        t.textStyle = t.textStyle.copy(bold = p.bold, heading = p.heading)
    }
    SizeChips(t.textSize) { t.textSize = it }
    val colours = paletteColours(t.textColor)
    ColourRow(colours, { it == t.textColor }, "Text") { t.textColor = it }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(DsSpace.sm)) {
        StyleToggles(format, ::set, outlined = true)
        val aligns = listOf("start" to "Left", "center" to "Centre", "end" to "Right")
        Box(Modifier.weight(1f)) {
            DeskSegmented(aligns.map { it.second }, aligns.indexOfFirst { it.first == st.align }.coerceAtLeast(0), ALIGN_ICONS) { set(format.copy(align = aligns[it].first)) }
        }
    }
    ListChips(format, ::set)
    TrayLabel("Font")
    FontChips(format, ::set)
    var more by remember { mutableStateOf(false) }
    TrayMoreOptions(open = more) { more = !more }
    if (more) SpacingAndBackground(st.lineGap, st.fill, { t.textStyle = t.textStyle.copy(lineGap = it) }, { t.textStyle = t.textStyle.copy(fill = it) })
}

/** Picture, tape and card; stickers; a new page. Choosing anything closes the tray, so the next tap lands on the page. */
@Composable
internal fun InsertTray(ctx: ShellContext, acts: List<ShellAction>) {
    val t = ctx.editor.tools; val close = { ctx.shell.popover = null }; val take = ctx.app.capture
    fun act(id: String, stay: Boolean = false) = acts.firstOrNull { it.id == id }?.let { a -> a.tile(selected = id in listOf("picture", "tape", "card") && t.tool in toolsOfAction(id)) { a.run(); if (!stay) close() } }
    // Android: the tools that found no room in the bar come first, and the stickers stay folded until asked for.
    val simple = LocalAndroidUi.current && ctx.app.settings.simpleBar
    var stickers by remember { mutableStateOf(!simple || t.tool == Tool.Sticker) }
    val rest = if (simple) ctx.shell.barOverflow.filter { it !in listOf("picture", "tape", "card", "sticker") }.mapNotNull { act(it) } else emptyList()
    IconTiles(rest + listOfNotNull(
        act("picture"),
        if (take.pickSeveral != null) IconItem("Choose pictures", "Pictures", DsIcon.Images) { close(); take.pickSeveral?.invoke() } else null,
        if (take.camera != null) IconItem("Take photo", "Photo", DsIcon.Camera) { close(); take.cameraChoice = true } else null,
        act("scan", stay = true),
        if (take.pickPdf != null) IconItem("Add PDF pages", "PDF", DsIcon.Page) { close(); take.pickPdf?.invoke() } else null,
        IconItem("Paste", "Paste", DsIcon.Paste) { close(); ctx.editor.pasteAtView() },
        act("addPage"), act("table", stay = true), act("maths", stay = true), act("graph", stay = true), act("mindmap", stay = true), act("tape"), act("card"),
        act("record", stay = true), act("atlas"),
        if (simple) IconItem("Stickers", "Stickers", DsIcon.Sticker) { stickers = !stickers } else null,
        // The Tape and Card tools' own options are in the Study sheet.
        if (t.tool == Tool.Tape) IconItem("Tape options", "Options", DsIcon.Sliders) { openStudy(ctx, 0); close() } else null,
        if (t.tool == Tool.Card) IconItem("Card options", "Options", DsIcon.Sliders) { openStudy(ctx, 1); close() } else null,
    ), 5)
    if (!stickers) return
    Rule()
    val c = Ds.colors
    var set by remember { mutableStateOf(Stickers.get(t.stickerName)?.set ?: Stickers.StickerSet.Marks) }
    // Each set shows itself: its first sticker is the tab.
    Row(horizontalArrangement = Arrangement.spacedBy(DsSpace.xs)) {
        for (s in Stickers.StickerSet.entries) Box(Modifier.weight(1f), propagateMinConstraints = true) { DsTarget(
            name = s.label, onClick = { set = s }, selected = set == s, select = DsSelect.Radio, role = Role.Tab, shape = DsShape.full, fillWidth = true, visualHeight = 36.dp, visualMinWidth = 0.dp, touchWidth = 0.dp,
            touchHeight = if (LocalFingerSized.current) DsSize.touch else 36.dp, look = { i -> DsLook(if (i.selected) c.accentSoft else stateColor(c.surfaceSunken, c.onSurface, i)) },
        ) { Box(Modifier.size(20.dp)) { StickerIcon(Stickers.all.first { it.set == s }.name, t.stickerColor) } } }
    }
    TileGrid(6, Stickers.all.filter { it.set == set }.map { st ->
        val tile: @Composable (Modifier) -> Unit = { m ->
            DeskTile(st.label, { t.stickerName = st.name; t.tool = Tool.Sticker; close() }, 44.dp, m, label = "", selected = t.tool == Tool.Sticker && t.stickerName == st.name) {
                StickerIcon(st.name, t.stickerColor)
            }
        }
        tile
    }, DsSpace.sm)
    ColourRow(if (t.stickerColor in Stickers.colors) Stickers.colors else Stickers.colors + t.stickerColor, { it == t.stickerColor }, "Sticker") { t.stickerColor = it }
}

private fun toolsOfAction(id: String): Set<Tool> = when (id) {
    "picture" -> setOf(Tool.Image)
    "tape" -> setOf(Tool.Tape)
    else -> setOf(Tool.Card)
}

/** Fill, Laser pointer and Cover, and the bucket's settings while it is in hand. The study places are in More. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun MoreToolsTray(ctx: ShellContext, acts: List<ShellAction>) {
    val t = ctx.editor.tools
    val shell = ctx.shell
    val finger = LocalFingerSized.current
    // The tray stays open for the bucket: its settings are right below.
    IconTiles(listOf("fill" to Tool.Bucket, "laser" to Tool.Laser, "cover" to Tool.Cover).map { (id, tool) ->
        val a = acts.by(id); a.tile(selected = t.tool == tool) { a.run(); shell.popover = if (id == "fill") "fill" else null }
    }, 3)
    if (t.tool == Tool.Bucket) {
        val cfg = t.bucket
        TrayLabel("Fill colour")
        val colours = paletteColours(t.penColor)
        ColourRow(colours, { (t.penColor and 0xFFFFFF) == (it and 0xFFFFFF) }, "Fill") { t.penColor = it }
        TrayLabel("Strength")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(DsSpace.sm)) {
            for ((a, label) in FILL_STRENGTHS.reversed()) DsChip(label, selected = cfg.strength == a, onClick = { t.bucket = t.bucket.copy(strength = a) }, compact = !finger, checkMark = false)
        }
        TrayLabel("Gap closing", "Tap inside a closed shape or loop to fill it. The fill goes under the ink.")
        DeskSegmented(BucketConfig.GAPS.map { it.second }, BucketConfig.GAPS.indexOfFirst { it.first == cfg.gap }.coerceAtLeast(0)) { t.bucket = t.bucket.copy(gap = BucketConfig.GAPS[it].first) }
        var more by remember { mutableStateOf(false) }
        TrayMoreOptions(open = more) { more = !more }
        if (more) FillMoreOptions(t)
    }
}
