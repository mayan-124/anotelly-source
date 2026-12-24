package app.anotelly.core.ui.shell

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import app.anotelly.core.ui.design.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.anotelly.core.ink.*
import app.anotelly.core.ink.stamp.StampParam
import app.anotelly.core.ink.stamp.TipShape
import app.anotelly.core.model.BrushIds
import app.anotelly.core.model.StrokePoints
import app.anotelly.core.ui.*
import app.anotelly.core.ui.design.*
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.roundToInt

/** How wide the docked sheet is: 360 dp, 320 in a medium window, and never more than 45 % of the window. */
internal fun sheetWidth(layout: ShellLayout): Dp = minOf(if (layout.widthClass == WidthClass.Expanded) 360f else 320f, layout.widthDp * 0.45f).dp

/** The title of a sheet page. */
internal fun sheetTitle(page: ShellSheetPage, ctx: ShellContext): String = when (page) {
    ShellSheetPage.AllPens -> "All pens"
    is ShellSheetPage.EditBrush -> "Edit ${ctx.editor.tools.config(page.brushId).label}"
    is ShellSheetPage.PenOptions -> "${ctx.editor.tools.config(page.brushId).label} options"
    ShellSheetPage.Colour -> "Colour"
}

/**
 * The pen's sheets, in the shared frame ([SheetFrame]). Esc or Back closes one layer (Edit brush goes back to All pens first).
 */
@Composable
internal fun ShellSheet(page: ShellSheetPage, layout: ShellLayout, ctx: ShellContext, modifier: Modifier = Modifier, maxHeight: Dp = Dp.Unspecified) {
    val shell = ctx.shell
    val t = ctx.editor.tools
    val over = layout.sheetOverPage
    SheetFrame(
        sheetTitle(page, ctx), layout, ctx, modifier, maxHeight, onClose = { shell.closeSheet() },
        onBack = if (shell.sheetBack != null) ({ shell.sheetBackOrClose() }) else null,
        headerActions = {
            val brush = (page as? ShellSheetPage.PenOptions)?.brushId ?: (page as? ShellSheetPage.EditBrush)?.brushId
            if (brush != null) DsButton("Reset", { val cfg = t.config(brush); if (cfg.isStamp) t.updateConfig(StampConfig.reset(cfg)) else t.resetConfig(brush) }, kind = DsButtonKind.Quiet)
        },
    ) {
        when (page) {
            is ShellSheetPage.EditBrush -> {
                // The scratch area stays put at the top; the settings scroll under it.
                Box(Modifier.padding(horizontal = DsSpace.md, vertical = DsSpace.sm)) { ScratchPad(t.config(page.brushId), Modifier.fillMaxWidth().height(if (over) 88.dp else 116.dp)) }
                SheetScroll { EditBrushBody(page.brushId, ctx) }
            }
            is ShellSheetPage.PenOptions -> SheetScroll { PenOptionsBody(page.brushId, ctx) }
            ShellSheetPage.AllPens -> SheetScroll { AllPensBody(ctx) }
            ShellSheetPage.Colour -> SheetScroll { ColourBody(ctx) }
        }
    }
}

// ---- Shared widgets ----

@Composable
private fun PercentRow(title: String, detail: String, value: Float, range: ClosedFloatingPointRange<Float>, onChange: (Float) -> Unit) {
    DsSliderRow(title, "${(value * 100).roundToInt()} %", value.coerceIn(range), onChange, valueRange = range, help = detail)
}

@Composable
private fun SheetSwitch(title: String, detail: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    DsToggleRow(title, checked, onChange, help = detail, flush = true)
}

/** A group title with a rule under it and, where given, one line of what it holds. */
@Composable
private fun Group(title: String, help: String? = null) {
    DsSectionHeader(title, help = help)
}

// ---- All pens ----

private enum class PenGroup(val label: String) { Pens("Pens"), Pencils("Pencils"), Markers("Markers"), Textured("Textured"), Mine("Mine") }

private fun groupOf(id: String): PenGroup = when (id) {
    BrushIds.INK_BALLPOINT, BrushIds.INK_PEN, BrushIds.INK_FOUNTAIN, BrushIds.CALLIGRAPHY, BrushIds.PEN, BrushIds.BALLPOINT, BrushIds.FOUNTAIN -> PenGroup.Pens
    BrushIds.PENCIL, BrushIds.STAMP_PENCIL -> PenGroup.Pencils
    BrushIds.MARKER, BrushIds.HIGHLIGHTER -> PenGroup.Markers
    else -> PenGroup.Textured
}

/** Choosing a brush here: the highlighter is its own tool, every other brush is a pen. */
private fun ToolState.choose(brushId: String) { if (brushId == BrushIds.HIGHLIGHTER) tool = Tool.Highlighter else selectPen(brushId) }

private fun ToolState.isCurrent(brushId: String) = if (brushId == BrushIds.HIGHLIGHTER) tool == Tool.Highlighter else tool == Tool.Pen && penBrushId == brushId

/** A pen as a tile with its live stroke, a star that pins it to the popover's quick row, and an Edit button. */
@Composable
private fun GridTile(
    cfg: PenConfig, label: String, selected: Boolean, pinned: Boolean?, pinFull: Boolean,
    onSelect: () -> Unit, onPin: () -> Unit, onEdit: () -> Unit, modifier: Modifier,
) {
    val c = Ds.colors
    val finger = LocalFingerSized.current
    val shape = DsShape.small
    Column(
        modifier.background(if (selected) c.accentSoft else c.surface, shape).border(if (selected) 1.5.dp else 1.dp, if (selected) c.accent else c.outlineStrong, shape),
    ) {
        DsTarget(
            name = label, onClick = onSelect, selected = selected, select = DsSelect.Radio, role = androidx.compose.ui.semantics.Role.RadioButton, shape = shape,
            tooltip = false, fillWidth = true, visualHeight = 0.dp, visualMinWidth = 0.dp, touchWidth = 0.dp, touchHeight = 0.dp,
            look = { i -> DsLook(stateColor(Color.Transparent, c.onSurface, i)) },
        ) {
            Column(Modifier.fillMaxWidth().padding(4.dp)) {
                BrushSample(cfg, Modifier.fillMaxWidth().height(if (finger) 48.dp else 40.dp))
                Text(label, style = DsType.caption, color = if (selected) c.onAccentSoft else c.onSurface, maxLines = 1, modifier = Modifier.padding(top = 2.dp, start = 2.dp))
            }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 2.dp), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
            if (pinned != null) DsIconButton(
                if (pinned) DsIcon.StarFilled else DsIcon.Star, onPin,
                name = if (pinned) "Unpin $label from the quick row" else "Pin $label to the quick row", enabled = pinned || !pinFull, iconSize = 18.dp,
            )
            DsIconButton(DsIcon.Sliders, onEdit, name = "Edit $label", iconSize = 18.dp)
        }
    }
}

/**
 * Every pen and brush: a search field, then groups (Pens, Pencils, Markers, Textured, Mine) of tiles, each with a live stroke. Tapping a
 * tile uses that pen at once and the sheet stays open, so the page can be tried beside it. The star pins a pen to the popover's quick row.
 */
@Composable
private fun ColumnScope.AllPensBody(ctx: ShellContext) {
    val t = ctx.editor.tools
    val settings = ctx.app.settings
    val shell = ctx.shell
    val c = Ds.colors
    var query by remember { mutableStateOf("") }
    SearchField(query, { query = it }, "Search pens and brushes", shell)
    val ids = t.pens.map { it.brushId } + BrushIds.HIGHLIGHTER
    val q = query.trim()
    fun matches(label: String, g: PenGroup) = q.isEmpty() || label.contains(q, ignoreCase = true) || g.label.contains(q, ignoreCase = true)
    val finger = LocalFingerSized.current
    var any = false
    for (g in PenGroup.entries) {
        val tiles = ArrayList<@Composable (Modifier) -> Unit>()
        if (g == PenGroup.Mine) {
            // The user's own duplicates of textured brushes.
            for (id in ids.filter { BrushIds.isStamp(it) }) {
                val base = t.config(id)
                for (v in base.stampVariants.filter { !it.isBuiltIn }) {
                    if (!matches(v.name, g)) continue
                    val cfg = base.copy(stampActive = v.uid)
                    tiles += { m ->
                        GridTile(cfg, v.name, t.isCurrent(id) && StampConfig.active(base).uid == v.uid, pinned = null, pinFull = false,
                            onSelect = { t.updateConfig(StampConfig.select(base, v.uid)); t.choose(id) },
                            onPin = {}, onEdit = { t.updateConfig(StampConfig.select(base, v.uid)); t.choose(id); shell.openSheet(ShellSheetPage.EditBrush(id), back = ShellSheetPage.AllPens) }, modifier = m)
                    }
                }
            }
        } else {
            for (id in ids.filter { groupOf(it) == g }) {
                val cfg = t.config(id)
                if (!matches(cfg.label, g)) continue
                tiles += { m ->
                    GridTile(cfg, cfg.label, t.isCurrent(id), pinned = if (id == BrushIds.HIGHLIGHTER) null else id in settings.pinnedPens, pinFull = settings.pinnedPens.size >= settings.pinLimit,
                        onSelect = { t.choose(id) }, onPin = { settings.togglePinnedPen(id) },
                        onEdit = { t.choose(id); shell.openSheet(ShellSheetPage.EditBrush(id), back = ShellSheetPage.AllPens) }, modifier = m)
                }
            }
        }
        if (tiles.isEmpty() && !(g == PenGroup.Mine && q.isEmpty())) continue
        any = any || tiles.isNotEmpty()
        Group(g.label)
        if (tiles.isEmpty()) Explain("Nothing here yet. Edit a textured brush and choose Duplicate to keep your own version.")
        else TileGrid(if (finger) 2 else 2, tiles)
    }
    if (!any) Text("No pens match \"$query\".", style = DsType.body, color = c.onSurfaceMuted)
    Help("The star puts a pen in the popover's quick row (up to ${settings.pinLimit}). The other pens there are the ones you used last.")
}

/** A search field: 40 dp (48 for a finger), a magnifier, and a clear button once something is typed. */
@Composable
private fun SearchField(value: String, onChange: (String) -> Unit, label: String, shell: ShellState) {
    val c = Ds.colors
    val finger = LocalFingerSized.current
    BasicTextField(
        value = value, onValueChange = onChange, singleLine = true, textStyle = DsType.body.copy(color = c.onSurface), cursorBrush = SolidColor(c.accent),
        modifier = Modifier.leavesWithKeyboard().fillMaxWidth().tracksTyping(shell).semantics { contentDescription = Words.say(label) },
        decorationBox = { inner ->
            Row(
                Modifier.fillMaxWidth().heightIn(min = if (finger) DsSize.touch else DsSize.control).background(c.surfaceSunken, DsShape.small)
                    .border(1.dp, c.outline, DsShape.small).padding(horizontal = DsSpace.sm),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(DsSpace.sm),
            ) {
                DsIconImage(DsIcon.Search, c.onSurfaceMuted, Modifier.size(DsSize.iconChrome))
                Box(Modifier.weight(1f)) {
                    if (value.isEmpty()) Text(label, style = DsType.body, color = c.onSurfaceMuted, maxLines = 1)
                    inner()
                }
                if (value.isNotEmpty()) DsIconButton(DsIcon.Close, { onChange("") }, name = "Clear search", iconSize = 16.dp)
            }
        },
    )
}

// ---- Edit brush ----

/** A scratch area at the top of Edit brush: scribble with the mouse, a finger or a stylus and the stroke follows every slider below. */
@Composable
internal fun ScratchPad(c: PenConfig, modifier: Modifier = Modifier) {
    val colors = Ds.colors
    val paper = LocalPaperColors.current.paper
    val stamps = LocalStampPainter.current
    // Strokes as raw points (x, y, pressure, ms) in dp, so a changed setting redraws them with the new brush.
    val done = remember { mutableStateListOf<List<FloatArray>>() }
    var live by remember { mutableStateOf<List<FloatArray>>(emptyList()) }
    fun build(raw: List<FloatArray>): StrokePoints {
        val b = StrokePoints.Builder(raw.size)
        for (p in raw) b.add(p[0], p[1], p[2], 0.3f, 0.8f, p[3].toInt())
        return b.build()
    }
    Box(modifier.background(paper, DsShape.small).border(1.dp, colors.outlineStrong, DsShape.small).clipToBounds().semantics { contentDescription = Words.say("Scratch area: draw here to try the brush") }) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val w = maxWidth.value; val h = maxHeight.value
            val cfg = remember(c, h) { c.copy(width = minOf(c.width, h * 0.5f).coerceAtLeast(0.3f)) }
            val sample = remember(cfg, w, h) { sampleStroke(cfg, samplePoints(w, h)) }
            val finished = remember(cfg, done.toList()) { done.filter { it.size >= 2 }.map { sampleStroke(cfg, build(it)) } }
            val current = remember(cfg, live) { if (live.size >= 2) sampleStroke(cfg, build(live)) else null }
            Canvas(
                Modifier.fillMaxSize().pointerInput(Unit) {
                    awaitEachGesture {
                        val down = awaitFirstDown()
                        val t0 = down.uptimeMillis
                        fun pt(ch: androidx.compose.ui.input.pointer.PointerInputChange): FloatArray {
                            val p = if (ch.pressure in 0.02f..0.98f) ch.pressure else 0.6f
                            return floatArrayOf(ch.position.x / density, ch.position.y / density, p, (ch.uptimeMillis - t0).toFloat())
                        }
                        val pts = ArrayList<FloatArray>().apply { add(pt(down)) }
                        live = pts.toList()
                        down.consume()
                        while (true) {
                            val ev = awaitPointerEvent()
                            val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                            if (!ch.pressed) break
                            pts += pt(ch); live = pts.toList(); ch.consume()
                        }
                        if (pts.size >= 2) { done += pts.toList(); while (done.size > 6) done.removeAt(0) }
                        live = emptyList()
                    }
                },
            ) {
                val d = density
                withTransform({ scale(d, d, Offset.Zero) }) {
                    if (finished.isEmpty() && current == null) drawModelStroke(sample, stamps)
                    for (s in finished) drawModelStroke(s, stamps)
                    current?.let { drawModelStroke(it, stamps) }
                }
            }
        }
        if (done.isNotEmpty()) DsIconButton(DsIcon.Close, { done.clear() }, name = "Clear scratch area", iconSize = 16.dp, modifier = Modifier.align(Alignment.TopEnd))
    }
}

@Composable
private fun CurveSketch(f: (Float) -> Float) {
    val c = Ds.colors
    Canvas(Modifier.fillMaxWidth().height(88.dp).border(1.dp, c.outline, DsShape.small).padding(8.dp)) {
        val w = size.width; val h = size.height
        drawLine(c.outline, Offset(0f, h), Offset(w, 0f), 1f)
        val path = Path()
        for (k in 0..40) {
            val x = k / 40f; val y = f(x).coerceIn(0f, 1f)
            if (k == 0) path.moveTo(x * w, h - y * h) else path.lineTo(x * w, h - y * h)
        }
        drawPath(path, c.accent, style = Stroke(2.5f))
    }
}

/** What a brush's own settings hold, with the scratch area above (see [ShellSheet]). */
@Composable
private fun ColumnScope.EditBrushBody(brushId: String, ctx: ShellContext) {
    val t = ctx.editor.tools
    val c = t.config(brushId)
    fun set(n: PenConfig) = t.updateConfig(n)
    if (!t.isCurrent(brushId)) DsButton("Use ${c.label}", { t.choose(brushId) }, kind = DsButtonKind.Secondary)
    if (c.isStamp) StampBody(c, ::set) else {
        Group("Feel", "How the line responds to your hand.")
        PenFeel(c, ::set, ctx)
        PenAdvancedGroups(c, ::set, ctx)
    }
    Explain("Thickness, prediction and colours are under More options in the pen popover.")
}

// ---- Pen options (Basic and Advanced) ----

/** The pen's Basic and Advanced settings in a sheet beside the page, with Reset in the header and a line of explanation under each control. */
@Composable
private fun ColumnScope.PenOptionsBody(brushId: String, ctx: ShellContext) {
    val t = ctx.editor.tools
    val settings = ctx.app.settings
    val c = t.config(brushId)
    val shell = ctx.shell
    fun set(n: PenConfig) = t.updateConfig(n)
    Group("Basic")
    PercentRow("Stability", "Smooths each stroke when you lift the pen.", c.stability, 0f..1f) { set(c.copy(stability = it)) }
    if (!c.isStamp) {
        PercentRow("Tip", "Size of the stroke's ends. Lower values taper them to a point.", c.tip, 0.1f..1f) { set(c.copy(tip = it)) }
        PercentRow("Sensitivity", "How much pressing harder makes the line wider. 0 % keeps it even.", c.sensitivity, 0f..1.5f) { set(c.copy(sensitivity = it)) }
    }
    WidthSection(c, settings.widthRange(brushId), ::set)
    Help(WIDTH_HELP)
    PercentRow("Concentration", "How solid the ink is. Lower values let the page show through.", c.opacity, PenConfig.MIN_OPACITY..1f) { set(c.copy(opacity = it)) }
    SheetSwitch("Handwriting prediction", "Draws a short guess ahead of the pen so ink keeps up with fast writing. The guess is never saved.", c.prediction) { set(c.copy(prediction = it)) }
    PopLabel("Colours")
    ColourDots(c, translucent = brushId == BrushIds.HIGHLIGHTER, onPick = { set(c.copy(color = it)) }, onMore = { shell.openSheet(ShellSheetPage.Colour, back = ShellSheetPage.PenOptions(brushId)) })
    Explain("The plus opens the colour sheet, where a colour can also be removed.")

    Group("Smooth handwriting and Snap shapes", "What happens when a stroke is finished.")
    CleanUp(ctx, smoothing = brushId != BrushIds.HIGHLIGHTER)

    if (c.isStamp) {
        DsButton("Edit brush (tip, stroke, grain, presets)", { shell.openSheet(ShellSheetPage.EditBrush(brushId), back = ShellSheetPage.PenOptions(brushId)) }, kind = DsButtonKind.Secondary, icon = DsIcon.Sliders)
        Help(STAMP_BRUSH_HELP)
    } else PenAdvancedGroups(c, ::set, ctx)
}

/** Smooth handwriting and Snap shapes (the old Beautify menu) with the rest time. */
@Composable
private fun CleanUp(ctx: ShellContext, smoothing: Boolean) {
    val t = ctx.editor.tools
    val settings = ctx.app.settings
    val finger = LocalFingerSized.current
    if (smoothing) SheetSwitch("Smooth handwriting", "Evens out wobbles and width when a stroke is finished.", t.beautify) { t.beautify = it; settings.updateBeautify(it) }
    SheetSwitch("Snap shapes", "Rest the pen at the end of a stroke to turn it into a clean line, arrow, circle, box, triangle, diamond, polygon or star.", t.snapShapes) { t.snapShapes = it; settings.updateSnapShapes(it) }
    Text("Rest the pen for", style = DsType.bodyStrong, color = if (t.snapShapes) Ds.colors.onSurface else Ds.colors.disabled(Ds.colors.onSurface))
    androidx.compose.foundation.layout.Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(DsSpace.xs)) {
        for (ms in Beautifier.HOLD_CHOICES) DsChip(formatSeconds(ms), selected = t.holdMs == ms, onClick = { t.holdMs = ms; settings.updateHoldMs(ms) }, enabled = t.snapShapes, compact = !finger, modifier = Modifier.weight(1f))
    }
    Help("How long the pen must stay still at the end of a stroke before it snaps.")
    val g = t.penGestures
    if (smoothing) {
        SheetSwitch("Keep snapped shapes editable", "The shape can be resized, filled and changed afterwards. Off keeps it as ink. Textured pens always keep ink.", g.editableShapes) { t.penGestures = g.copy(editableShapes = it) }
        SheetSwitch("Scribble to erase", "Rub back and forth over ink to remove it. Works with the ink pens.", g.scribbleErase) { t.penGestures = g.copy(scribbleErase = it) }
    } else SheetSwitch("Straight lines", "Nearly straight strokes become straight, and level when nearly level.", g.straightHighlighter) { t.penGestures = g.copy(straightHighlighter = it) }
}

/** Stability, tip and sensitivity: the feel of a non-textured pen. */
@Composable
private fun PenFeel(c: PenConfig, set: (PenConfig) -> Unit, ctx: ShellContext) {
    PercentRow("Stability", "Smooths each stroke when you lift the pen.", c.stability, 0f..1f) { set(c.copy(stability = it)) }
    PercentRow("Tip", "Size of the stroke's ends. Lower values taper them to a point.", c.tip, 0.1f..1f) { set(c.copy(tip = it)) }
    PercentRow("Sensitivity", "How much pressing harder makes the line wider. 0 % keeps it even.", c.sensitivity, 0f..1.5f) { set(c.copy(sensitivity = it)) }
}

/** The collapsed Advanced groups of an ink or plain pen: ink, pressure and tilt, and the width slider's range. */
@Composable
private fun PenAdvancedGroups(c: PenConfig, set: (PenConfig) -> Unit, ctx: ShellContext) {
    val settings = ctx.app.settings
    DsMoreOptions(title = "Advanced", help = "Ink, pressure curve, tilt and the slider range.") {
        if (c.isInk) {
            val preset = c.inkPreset
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("Ink", style = DsType.bodyStrong, color = Ds.colors.onSurface, modifier = Modifier.weight(1f))
                DsButton("Reset ink", { set(c.copy(inkParams = emptyMap())) }, enabled = c.inkParams.isNotEmpty(), kind = DsButtonKind.Quiet)
            }
            for (ctl in INK_CONTROLS) {
                val range = InkParam.ranges.getValue(ctl.key)
                val v = preset[ctl.key]
                DsSliderRow(
                    ctl.title + if (ctl.key in c.inkParams) " •" else "", if (ctl.degrees) "${v.roundToInt()}°" else "${(v * 100).roundToInt()} %", v,
                    { set(c.copy(inkParams = c.inkParams + (ctl.key to it))) }, valueRange = range, help = ctl.detail,
                )
            }
            Help(INK_PEN_HELP)
        }
        Text("Pressure curve", style = DsType.bodyStrong, color = Ds.colors.onSurface)
        CurveSketch { PressureCurve(c.curve).apply(it) }
        androidx.compose.foundation.layout.Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(DsSpace.xs)) {
            for ((name, v) in CURVE_PRESETS) DsChip(name, selected = abs(c.curve - v) < 0.02f, onClick = { set(c.copy(curve = v)) }, compact = !LocalFingerSized.current, modifier = Modifier.weight(1f))
        }
        // Log scale so Soft and Firm sit at equal distances from Linear.
        val lo = ln(PenConfig.MIN_CURVE); val hi = ln(PenConfig.MAX_CURVE)
        DsSliderRow("Curve", "%.2f".format(c.curve), ((ln(c.curve) - lo) / (hi - lo)).coerceIn(0f, 1f), { set(c.copy(curve = exp(lo + it * (hi - lo)))) },
            help = "Soft: light pressure already gives a wide line. Firm: you must press harder for width.")
        PercentRow("Tilt response", "How much tilting the stylus widens the line, for shading.", c.tilt, 0f..1f) { set(c.copy(tilt = it)) }
        WidthRangeRow(c, settings)
        Help("Sensitivity, tip, pressure curve and tilt response are saved with each stroke, so changing them later does not change what you already wrote.")
    }
}

/** What the width slider spans for this pen, with Reset. A typed width can still be anything from 0.3 to 40 pt. */
@Composable
private fun WidthRangeRow(c: PenConfig, settings: AppSettings) {
    val colors = Ds.colors
    val range = settings.widthRange(c.brushId)
    val full = PenConfig.MIN_WIDTH to PenConfig.MAX_WIDTH
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text("Width slider range", style = DsType.bodyStrong, color = colors.onSurface, modifier = Modifier.weight(1f))
        Text("${formatWidth(range.first)} to ${formatWidth(range.second)}", style = DsType.body, color = colors.onSurfaceMuted)
    }
    androidx.compose.material3.RangeSlider(
        value = WidthRange.position(range.first, full)..WidthRange.position(range.second, full),
        onValueChange = { settings.updateWidthRange(c.brushId, WidthRange.widthAt(it.start, full) to WidthRange.widthAt(it.endInclusive, full)) },
        colors = androidx.compose.material3.SliderDefaults.colors(thumbColor = colors.accent, activeTrackColor = colors.accent, inactiveTrackColor = colors.outline),
        modifier = Modifier.semantics { contentDescription = Words.say("Width slider range") },
    )
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Help("Narrow the range for finer control. It changes only the slider.", Modifier.weight(1f))
        DsButton("Reset", { settings.updateWidthRange(c.brushId, null) }, enabled = range != full, kind = DsButtonKind.Quiet)
    }
}

// ---- Stamp (textured) brush groups ----

private val LOG_PARAMS = setOf(StampParam.Spacing, StampParam.GrainScale, StampParam.SpeedRef, StampParam.SpeedSmoothing, StampParam.StreakLength, StampParam.PressureCurve, StampParam.Flow)

@Composable
private fun ParamRow(c: PenConfig, param: StampParam, detail: String, title: String = param.label, set: (PenConfig) -> Unit) {
    val p = StampConfig.preset(c)
    val v = p[param]
    val change = { x: Float -> set(StampConfig.withParam(c, param, x)) }
    if (param in LOG_PARAMS) {
        val lo = ln(param.min); val hi = ln(param.max)
        DsSliderRow(title, formatParam(param, v), ((ln(v) - lo) / (hi - lo)).coerceIn(0f, 1f), { change(exp(lo + it * (hi - lo))) }, help = detail)
    } else DsSliderRow(title, formatParam(param, v), v, change, valueRange = param.min..param.max, help = detail)
}

/**
 * The groups of a textured brush: Presets, Tip, Stroke open; Paper grain and Pressure, speed and tilt collapsed under Advanced. Every
 * control has a line of what it does, and every change applies to the selected preset and is saved.
 */
@Composable
private fun ColumnScope.StampBody(c: PenConfig, set: (PenConfig) -> Unit) {
    val p = StampConfig.preset(c)
    val finger = LocalFingerSized.current
    var renaming by remember { mutableStateOf(false) }
    val active = StampConfig.active(c)
    Group("Presets", "Your own versions of this brush. Each stroke keeps the preset it was drawn with.")
    TileGrid(2, c.stampVariants.map { v ->
        val tile: @Composable (Modifier) -> Unit = { m -> PenTile(c.copy(stampActive = v.uid), v.name + if (v.isEdited) " •" else "", selected = v.uid == active.uid, onClick = { set(StampConfig.select(c, v.uid)) }, modifier = m) }
        tile
    })
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(DsSpace.xs)) {
        DsChip("Duplicate", false, { set(StampConfig.duplicate(c, app.anotelly.core.model.newId())) }, choice = false, enabled = c.stampVariants.size < StampVariant.MAX_VARIANTS, compact = !finger)
        DsChip("Rename", false, { renaming = true }, choice = false, compact = !finger)
        DsChip("Reset preset", false, { set(StampConfig.reset(c)) }, choice = false, enabled = StampConfig.reset(c) != c, compact = !finger)
        if (!active.isBuiltIn) DsChip("Delete", false, { set(StampConfig.delete(c, active.uid)) }, choice = false, compact = !finger)
    }
    Help("• marks a preset you changed. Duplicate keeps a copy under its own name; Reset puts the selected preset back to the built-in one.")
    if (renaming) RenameDialog(active.name, onDismiss = { renaming = false }) { set(StampConfig.rename(c, active.uid, it)); renaming = false }

    Group("Basic", "Size, ink and smoothing.")
    PercentRow("Stability", "Smooths each stroke when you lift the pen.", c.stability, 0f..1f) { set(c.copy(stability = it)) }
    PercentRow("Concentration", "How strong the colour is. Lower values let the page show through.", c.opacity, PenConfig.MIN_OPACITY..1f) { set(c.copy(opacity = it)) }

    Group("Tip", "The shape each stamp has.")
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(DsSpace.xs)) {
        for (t in TipShape.entries.take(3)) DsChip(t.label, p.tip == t, { set(StampConfig.withParam(c, StampParam.Tip, t.code.toFloat())) }, compact = !finger, modifier = Modifier.weight(1f))
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(DsSpace.xs)) {
        for (t in TipShape.entries.drop(3)) DsChip(t.label, p.tip == t, { set(StampConfig.withParam(c, StampParam.Tip, t.code.toFloat())) }, compact = !finger, modifier = Modifier.weight(1f))
    }
    ParamRow(c, StampParam.Hardness, "How sharp the tip's edge is (round, spray and wash tips).", set = set)
    ParamRow(c, StampParam.Roundness, "100 % is round; lower values flatten the tip.", set = set)
    ParamRow(c, StampParam.Angle, "Which way a flat tip points.", set = set)
    ParamRow(c, StampParam.AngleJitter, "Each stamp turns by a random amount up to this.", set = set)
    DsToggleRow("Tip follows the stroke", p.followDirection, { set(StampConfig.withParam(c, StampParam.FollowDirection, if (it) 1f else 0f)) }, help = "The tip turns with the direction you draw in, like a flat brush.", flush = true)

    Group("Stroke", "How the stamps are laid along the line.")
    ParamRow(c, StampParam.Spacing, "Distance between stamps, as a share of their size. Lower is smoother and slower.", set = set)
    ParamRow(c, StampParam.Flow, "Ink in each stamp. Low flow builds up where stamps overlap.", set = set)
    ParamRow(c, StampParam.Opacity, "The most ink one stroke can lay down.", set = set)
    ParamRow(c, StampParam.Scatter, "Stamps wander off the line by up to this share of their size.", set = set)
    ParamRow(c, StampParam.SizeJitter, "Random change in each stamp's size.", set = set)
    ParamRow(c, StampParam.FlowJitter, "Random change in each stamp's ink.", set = set)
    ParamRow(c, StampParam.Streaks, "Parts of the tip run dry and fill again along the stroke.", set = set)
    ParamRow(c, StampParam.StreakLength, "How far along the stroke a streak changes.", set = set)

    DsMoreOptions(title = "Advanced", help = "Paper grain, and pressure, speed and tilt.") {
        Text("Paper grain", style = DsType.bodyStrong, color = Ds.colors.onSurface)
        ParamRow(c, StampParam.Grain, "How much the paper's grain breaks up the ink. The grain stays fixed to the page.", set = set)
        ParamRow(c, StampParam.GrainScale, "Size of the grain's cells on the page.", set = set)
        ParamRow(c, StampParam.GrainPressureFill, "Pressing harder fills the grain in, as with a pencil.", set = set)
        Text("Pressure, speed and tilt", style = DsType.bodyStrong, color = Ds.colors.onSurface)
        CurveSketch { it.pow(p.pressureCurve) }
        ParamRow(c, StampParam.PressureCurve, "Below 1: light pressure already counts a lot. Above 1: you must press harder.", set = set)
        for ((group, params) in listOf(
            "Size" to listOf(StampParam.SizePressure, StampParam.SizeSpeed, StampParam.SizeTilt),
            "Ink (flow)" to listOf(StampParam.FlowPressure, StampParam.FlowSpeed, StampParam.FlowTilt),
            "Scatter" to listOf(StampParam.ScatterPressure, StampParam.ScatterSpeed, StampParam.ScatterTilt),
        )) for (param in params) ParamRow(c, param, if (param == params.first()) "$group: 0 % ignores pressure, 100 % follows it fully." else "$group: negative values shrink when fast or tilted, positive values grow.", set = set)
        ParamRow(c, StampParam.TiltFlatten, "Laying the pen over flattens the tip along it, for shading with the side.", set = set)
        ParamRow(c, StampParam.SpeedRef, "The drawing speed that counts as fast.", set = set)
        ParamRow(c, StampParam.SpeedSmoothing, "How calmly the measured speed follows your hand.", set = set)
        Help(STAMP_BRUSH_HELP)
    }
}

@Composable
private fun RenameDialog(initial: String, onDismiss: () -> Unit, onRename: (String) -> Unit) {
    var text by remember { mutableStateOf(initial) }
    TrackLayer(onDismiss)
    DsDialog("Rename preset", onDismiss, confirmLabel = "Rename", onConfirm = { if (text.isNotBlank()) onRename(text) }) {
        androidx.compose.material3.OutlinedTextField(text, { text = it.take(StampVariant.MAX_NAME) }, singleLine = true, modifier = Modifier.leavesWithKeyboard(), label = { Text("Name") })
    }
}

// ---- Colour ----

/**
 * The colour sheet: this pen's colours (long-press or right-click removes one), the preset grid, saved and recent colours, and a Custom page
 * (square, hue strip, sliders, hex). The eyedropper is here. A colour chosen joins the pen's row and is used at once.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ColumnScope.ColourBody(ctx: ShellContext) {
    val t = ctx.editor.tools
    val settings = ctx.app.settings
    val shell = ctx.shell
    val colors = Ds.colors
    val finger = LocalFingerSized.current
    val tool = writingTool(t)
    val cfg = if (tool == Tool.Highlighter) t.highlighterConfig else t.penConfig
    val translucent = tool == Tool.Highlighter
    var custom by remember { mutableStateOf(false) }
    var hsv by remember { mutableStateOf(ColorGrid.toHsv(cfg.color)) }
    var chosen by remember { mutableStateOf(cfg.color or (0xFF shl 24)) }
    var hex by remember { mutableStateOf(ColorGrid.toHex(cfg.color)) }
    fun take(argb: Int) { chosen = argb; hsv = ColorGrid.toHsv(argb); hex = ColorGrid.toHex(argb) }
    fun takeHsv(h: Float, s: Float, v: Float) { hsv = floatArrayOf(h, s, v); chosen = ColorGrid.hsv(h.coerceIn(0f, 359.9f), s, v); hex = ColorGrid.toHex(chosen) }
    fun use(argb: Int) {
        settings.useColor(argb)
        t.updateConfig((if (tool == Tool.Highlighter) t.highlighterConfig else t.penConfig).withColorAdded(argb))
        shell.closeSheet()
    }
    val cell = if (finger) DsSize.touch else 32.dp
    val disc = if (finger) 32.dp else 22.dp
    @Composable fun Swatches(list: List<Int>) {
        androidx.compose.foundation.layout.FlowRow {
            for (col in list) SheetSwatch(col, selected = col == chosen, cell = cell, disc = disc, alpha = if (translucent) 0.6f else 1f, onClick = { use(col) })
        }
    }
    DsSegmented(listOf("Colours", "Custom"), if (custom) 1 else 0, { custom = it == 1 }, fill = true)
    if (!custom) {
        Group("This pen's colours", "Long-press or right-click one to remove it.")
        androidx.compose.foundation.layout.FlowRow {
            for (col in cfg.colors) SheetSwatch(col, selected = col == cfg.color, cell = cell, disc = disc, alpha = if (translucent) 0.6f else 1f,
                onClick = { use(col) }, onRemove = if (cfg.colors.size > 1) ({ t.updateConfig((if (tool == Tool.Highlighter) t.highlighterConfig else t.penConfig).withColorRemoved(col)) }) else null)
        }
        Group("Palette", "The colours of all tools: pens, lines, fills and text.")
        PaletteSection(settings, chosen, if (translucent) 0.6f else 1f, { text, back -> ctx.app.offer(text, "Undo", back) }, onUse = { p ->
            // The pen's own row and the quick dots of the toolbar take the palette; one Undo gives both back.
            val was = if (translucent) t.highlighterConfig else t.penConfig; val quick = settings.quickInk(translucent)
            t.updateConfig(was.copy(colors = p.colors.take(app.anotelly.core.ink.PenConfig.MAX_COLORS), color = if (was.color in p.colors) was.color else p.colors.first()))
            settings.updateQuickInk(translucent, quick.copy(colours = (p.colors + quick.colours).distinct().take(maxOf(QuickInk.MIN, minOf(QuickInk.MAX, quick.colours.size)))))
            ctx.app.offer("${p.name} is in this pen and in the toolbar.", "Undo") { t.updateConfig(was); settings.updateQuickInk(translucent, quick) }
        }) { use(it) }
        Group("All colours")
        Swatches(ColorGrid.colors)
        Group("Saved", "Keep a colour with Save colour on the Custom page.")
        if (settings.savedColors.isEmpty()) Explain("No saved colours yet.")
        androidx.compose.foundation.layout.FlowRow {
            for (col in settings.savedColors) SheetSwatch(col, selected = col == chosen, cell = cell, disc = disc, alpha = 1f, onClick = { use(col) }, onRemove = { settings.removeSavedColor(col) })
        }
        if (settings.recentColors.isNotEmpty()) { Group("Recent"); Swatches(settings.recentColors) }
    } else {
        val h = hsv[0]; val s = hsv[1]; val v = hsv[2]
        SaturationSquare(h, s, v) { ns, nv -> takeHsv(h, ns, nv) }
        HueStrip(h) { takeHsv(it, s, v) }
        DsSliderRow("Hue", "${h.roundToInt()}°", h, { takeHsv(it, s, v) }, valueRange = 0f..360f)
        DsSliderRow("Saturation", "${(s * 100).roundToInt()} %", s, { takeHsv(h, it, v) })
        DsSliderRow("Brightness", "${(v * 100).roundToInt()} %", v, { takeHsv(h, s, it) })
        DsMoreOptions(title = "Red, green, blue", help = "Exact values from 0 to 255.") {
            for ((name, shift) in listOf("Red" to 16, "Green" to 8, "Blue" to 0)) {
                val ch = (chosen shr shift) and 0xFF
                DsSliderRow(name, "$ch", ch.toFloat(), { take((chosen and (0xFF shl shift).inv()) or (it.roundToInt() shl shift)) }, valueRange = 0f..255f)
            }
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(DsSpace.sm)) {
            Box(Modifier.size(width = 28.dp, height = 40.dp).background(Color(cfg.color or (0xFF shl 24)), RoundedCornerShape(topStart = 8.dp, bottomStart = 8.dp)).border(1.dp, colors.outlineStrong, RoundedCornerShape(topStart = 8.dp, bottomStart = 8.dp)))
            Box(Modifier.size(width = 28.dp, height = 40.dp).background(Color(chosen), RoundedCornerShape(topEnd = 8.dp, bottomEnd = 8.dp)).border(1.dp, colors.outlineStrong, RoundedCornerShape(topEnd = 8.dp, bottomEnd = 8.dp)))
            BasicTextField(
                hex, { hex = it; ColorGrid.parseHex(it)?.let { c -> chosen = c; hsv = ColorGrid.toHsv(c) } }, singleLine = true,
                textStyle = DsType.body.copy(color = colors.onSurface), cursorBrush = SolidColor(colors.accent),
                modifier = Modifier.leavesWithKeyboard().weight(1f).semantics { contentDescription = Words.say("Hex colour") },
                decorationBox = { inner ->
                    Box(Modifier.fillMaxWidth().heightIn(min = 40.dp).background(colors.surfaceSunken, DsShape.small).border(1.dp, if (ColorGrid.parseHex(hex) != null) colors.outline else colors.danger, DsShape.small).padding(horizontal = DsSpace.sm), contentAlignment = Alignment.CenterStart) { inner() }
                },
            )
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(DsSpace.sm)) {
            DsButton("Save colour", { settings.saveColor(chosen) }, enabled = chosen !in settings.savedColors, modifier = Modifier.weight(1f))
            DsButton("Use colour", { if (ColorGrid.parseHex(hex) != null) use(chosen) }, kind = DsButtonKind.Primary, enabled = ColorGrid.parseHex(hex) != null, modifier = Modifier.weight(1f))
        }
    }
    DsButton("Eyedropper: pick from the page", { shell.closeSheet(); ctx.editor.toggleEyedropper() }, icon = DsIcon.Eyedropper, modifier = Modifier.fillMaxWidth())
    Help(COLOR_HELP)
}

/** A colour disc in a [cell]-wide target. Long-press or right-click calls [onRemove] when it is given. */
@Composable
private fun SheetSwatch(argb: Int, selected: Boolean, cell: Dp, disc: Dp, alpha: Float, onClick: () -> Unit, onRemove: (() -> Unit)? = null) {
    val c = Ds.colors
    val remove by rememberUpdatedState(onRemove)
    DsTarget(
        name = ColorNames.nameOf(argb), onClick = onClick, onLongClick = onRemove, selected = selected, select = DsSelect.Radio, shape = DsShape.full,
        visualHeight = disc + 6.dp, visualMinWidth = disc + 6.dp, touchWidth = cell, touchHeight = cell,
        modifier = Modifier.pointerInput(onRemove != null) {
            awaitPointerEventScope {
                while (true) {
                    val e = awaitPointerEvent(androidx.compose.ui.input.pointer.PointerEventPass.Initial)
                    if (e.type == androidx.compose.ui.input.pointer.PointerEventType.Press && e.buttons.isSecondaryPressed && remove != null) { e.changes.forEach { it.consume() }; remove?.invoke() }
                }
            }
        },
        look = { i -> DsLook(stateColor(Color.Transparent, c.onSurface, i), if (i.selected) c.accent else null, 2.dp) },
    ) { i ->
        Box(Modifier.size(disc).background(Color(argb).copy(alpha = alpha), DsShape.full).border(1.dp, c.outlineStrong, DsShape.full), contentAlignment = Alignment.Center) {
            if (i.selected) DsIconImage(DsIcon.Check, if (prefersDarkOn(argb)) Color.Black else Color.White, Modifier.size(14.dp))
        }
    }
}
