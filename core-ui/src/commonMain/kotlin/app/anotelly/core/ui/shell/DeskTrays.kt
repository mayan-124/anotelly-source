package app.anotelly.core.ui.shell

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderState
import app.anotelly.core.ui.design.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.anotelly.core.ink.FavoritePen
import app.anotelly.core.ink.PenConfig
import app.anotelly.core.ink.WidthRange
import app.anotelly.core.ui.*
import app.anotelly.core.ui.design.*
import kotlin.math.abs
import kotlin.math.roundToInt

/** The Desk's trays (docs/features/desk-shell.md 11 and 12). */
internal object DeskTrays {
    val ids = setOf("pen", "highlighter", "eraser", "lasso", "shape", "text", "insert", "moreTools", "fill")

    /** Width with a mouse; six pen types fit in one row. */
    val MOUSE_WIDTH = 440.dp
    /** Eight colour dots and the plus dot at 48 dp each, plus the side padding. */
    val FINGER_WIDTH = 468.dp
    val SIDE = 18.dp
    /** The soft fade at the foot of a tray that has more below. */
    val FADE = 28.dp

    val TYPE_TILE_MIN = 58.dp
    val TYPE_TILE_HEIGHT = 66.dp
    val TYPE_GAP = 6.dp
    const val TYPE_COLUMNS = 5
    const val RECENT_TYPES = 6
}

/** A tray: the shelf's radius and soft shadow, a title row with an optional [trailing] link, and scrolling content. */
@Composable
internal fun DeskTray(
    title: String,
    width: Dp,
    modifier: Modifier = Modifier,
    leading: (@Composable () -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
    gap: Dp = DsSpace.sm,
    content: @Composable ColumnScope.() -> Unit,
) {
    val c = Ds.colors
    val shape = RoundedCornerShape(DeskRadius.shelf)
    Column(
        modifier.width(width).dsShadow(DsElevation.Sheet, shape).background(c.surfaceRaised, shape).border(1.dp, c.outline, shape).clip(shape),
    ) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = DsSize.touch).padding(start = DeskTrays.SIDE, end = DsSpace.sm, top = DsSpace.xs),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            leading?.invoke()
            Text(title, style = DsType.section, color = c.onSurface, modifier = Modifier.weight(1f).semantics { paneTitle = Words.say(title) })
            trailing?.invoke()
        }
        val scroll = rememberScrollState()
        val surface = c.surfaceRaised
        Column(
            Modifier.weight(1f, fill = false).drawWithContent {
                drawContent()
                if (scroll.canScrollForward) {
                    val h = DeskTrays.FADE.toPx()
                    drawRect(Brush.verticalGradient(listOf(surface.copy(alpha = 0f), surface), size.height - h, size.height), Offset(0f, size.height - h), Size(size.width, h))
                }
            }.verticalScroll(scroll).padding(start = DeskTrays.SIDE, end = DeskTrays.SIDE, bottom = DeskTrays.SIDE),
            verticalArrangement = Arrangement.spacedBy(gap), content = content,
        )
    }
}

/** A small muted group label. */
@Composable
internal fun TrayLabel(text: String, /** How it works, behind a small "i" beside the label. */ help: String? = null) {
    var open by remember(text) { mutableStateOf(false) }
    Row(Modifier.padding(top = DsSpace.xs), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(text, style = DsType.caption.copy(fontSize = 12.sp), color = Ds.colors.onSurfaceMuted)
        if (help != null) InfoMark(open) { open = !open }
    }
    if (help != null && open) Explain(help)
}

/** A thick rounded track and a ringed thumb; 48 dp tall to hit. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DeskSlider(name: String, valueText: String, value: Float, onChange: (Float) -> Unit, range: ClosedFloatingPointRange<Float> = 0f..1f) {
    val c = Ds.colors
    val state = remember(range) { SliderState(value, 0, range) }
    if (state.value != value) state.value = value
    Slider(
        state = state,
        onValueChange = onChange,
        // The thumb is a full target tall, so the slider takes a press anywhere in its 48 dp.
        thumb = {
            Box(Modifier.size(22.dp, DsSize.touch), contentAlignment = Alignment.Center) {
                Box(Modifier.size(22.dp).background(c.surfaceRaised, DsShape.full).border(2.dp, c.accent, DsShape.full))
            }
        },
        track = { st ->
            val frac = ((st.value - range.start) / (range.endInclusive - range.start)).coerceIn(0f, 1f)
            Box(Modifier.fillMaxWidth().height(6.dp).clip(DsShape.full).background(c.outline)) {
                Box(Modifier.fillMaxWidth(frac).fillMaxHeight().background(c.accent))
            }
        },
        modifier = Modifier.fillMaxWidth().height(DsSize.touch).semantics { contentDescription = name; stateDescription = valueText },
    )
}

/** A name on the left and the value (a text or a typed field) on the right. */
@Composable
internal fun ValueRow(label: String, value: @Composable () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = DsType.body, color = Ds.colors.onSurfaceMuted, modifier = Modifier.weight(1f))
        value()
    }
}

/** Choices in one rounded well; the selected one is a raised chip. */
@Composable
internal fun DeskSegmented(options: List<String>, selected: Int, pictures: List<DsIcon> = emptyList(), onSelect: (Int) -> Unit) {
    val c = Ds.colors
    val height = if (LocalFingerSized.current) DsSize.touch else DsSize.control
    val well = RoundedCornerShape(14.dp)
    val segment = RoundedCornerShape(11.dp)
    Row(Modifier.fillMaxWidth().background(c.surfaceSunken, well).padding(3.dp)) {
        options.forEachIndexed { k, label ->
            // A picture has its word in the tooltip, which wraps the button: the width goes on a box of its own.
            val picture = pictures.getOrNull(k)
            Box(Modifier.weight(1f), propagateMinConstraints = true) { DsTarget(
                name = label, onClick = { onSelect(k) }, selected = k == selected, select = DsSelect.Radio, role = Role.RadioButton,
                fillWidth = true, tooltip = picture != null, shape = segment,
                visualHeight = height - 6.dp, visualMinWidth = 0.dp, touchWidth = 0.dp, touchHeight = height,
                look = { i ->
                    if (i.selected) DsLook(stateColor(c.surfaceRaised, c.onSurface, i), c.outlineStrong)
                    else DsLook(stateColor(Color.Transparent, c.onSurface, i))
                },
            ) { i ->
                val ink = if (i.selected) c.onSurface else c.onSurfaceMuted
                if (picture != null) DsIconImage(picture, if (i.selected) c.accent else ink, Modifier.size(DsSize.iconChrome))
                else Text(label, style = if (i.selected) DsType.bodyStrong else DsType.body, color = ink, maxLines = 1)
            } }
        }
    }
}

/** The live stroke of the current settings on paper. */
@Composable
private fun TrayPreview(cfg: PenConfig, modifier: Modifier = Modifier.fillMaxWidth()) {
    val shape = DsShape.medium
    BrushSample(cfg, modifier.height(44.dp).border(1.dp, Ds.colors.outline, shape).clip(shape))
}

/** A pen type: its stroke above its name (the name may take two lines). */
@Composable
private fun TypeTile(cfg: PenConfig, selected: Boolean, onClick: () -> Unit, modifier: Modifier) {
    val c = Ds.colors
    DsTarget(
        name = cfg.label, onClick = onClick, modifier = modifier, selected = selected, select = DsSelect.Radio, role = Role.RadioButton,
        shape = DsShape.medium, tooltip = false, fillWidth = true, visualHeight = DeskTrays.TYPE_TILE_HEIGHT, visualMinWidth = 0.dp,
        touchWidth = 0.dp, touchHeight = DeskTrays.TYPE_TILE_HEIGHT,
        look = { i -> if (i.selected) DsLook(stateColor(c.accentSoft, c.onAccentSoft, i), c.accent, 1.5.dp) else DsLook(stateColor(c.surfaceRaised, c.onSurface, i), c.outline) },
    ) { i ->
        Column(Modifier.fillMaxWidth().padding(horizontal = 3.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            BrushSample(cfg, Modifier.fillMaxWidth().height(24.dp))
            Spacer(Modifier.height(2.dp))
            CappedFontScale(1.05f) {
                Text(
                    cfg.label, style = DsType.caption.copy(lineHeight = 13.sp), color = if (i.selected) c.onAccentSoft else c.onSurface,
                    maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
                )
            }
        }
    }
}

/** The six recently used types in one row: they share its width, and scroll only when it is too narrow for them. */
@Composable
private fun TypeStrip(t: ToolState, settings: AppSettings) {
    val ids = quickPens(t.pens.map { it.brushId }, settings.pinnedPens, settings.recentPens, t.penBrushId, DeskTrays.RECENT_TYPES)
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        // Weights, not a computed width: a rounded-up width cut the last tile's edge off.
        val fits = maxWidth >= DeskTrays.TYPE_TILE_MIN * ids.size + DeskTrays.TYPE_GAP * (ids.size - 1)
        val row = if (fits) Modifier.fillMaxWidth() else Modifier.horizontalScroll(rememberScrollState())
        Row(row, horizontalArrangement = Arrangement.spacedBy(DeskTrays.TYPE_GAP)) {
            for (id in ids) TypeTile(t.config(id), t.penBrushId == id, { t.selectPen(id) }, if (fits) Modifier.weight(1f) else Modifier.width(DeskTrays.TYPE_TILE_MIN))
        }
    }
}

/** A quiet text button in the tray's title row. */
@Composable
private fun TrayLink(text: String, onClick: () -> Unit) {
    val c = Ds.colors
    DsTarget(
        name = text, onClick = onClick, tooltip = false, shape = DsShape.small, touchHeight = DsSize.touch,
        look = { i -> DsLook(stateColor(Color.Transparent, c.onSurface, i)) },
    ) { Text(text, style = DsType.bodyStrong, color = c.accent, modifier = Modifier.padding(horizontal = DsSpace.sm), maxLines = 1) }
}

/** The row at the foot of a tray. With [open] it unfolds in place (a chevron down); without, it opens a sheet (a chevron right). */
@Composable
internal fun TrayMoreOptions(open: Boolean? = null, onClick: () -> Unit) {
    val c = Ds.colors
    Box(Modifier.padding(top = DsSpace.xs).fillMaxWidth().height(1.dp).background(c.outline))
    DsTarget(
        name = "More options", onClick = onClick, fillWidth = true, shape = DsShape.small, tooltip = false,
        visualHeight = DsSize.touch, touchHeight = DsSize.touch,
        selected = open == true, select = if (open != null) DsSelect.Toggle else DsSelect.None,
        look = { i -> DsLook(stateColor(Color.Transparent, c.onSurface, i)) },
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("More options", style = DsType.bodyStrong, color = c.onSurface, modifier = Modifier.weight(1f))
            val chevron = when (open) { null -> DsIcon.Forward; true -> DsIcon.ChevronUp; false -> DsIcon.ChevronDown }
            DsIconImage(chevron, c.onSurfaceMuted, Modifier.size(DsSize.iconChrome))
        }
    }
}

/** The tray [id] of [DeskTrays.ids]. */
@Composable
internal fun DeskToolTray(id: String, name: String, width: Dp, modifier: Modifier, ctx: ShellContext, acts: List<ShellAction>) {
    val editor = ctx.editor
    val t = editor.tools
    var allTypes by remember(id) { mutableStateOf(false) }
    if (id == "pen" && allTypes) {
        // A layer of its own: Esc and Back go back to the pen tray first.
        TrackLayer { allTypes = false }
        DeskTray(
            "Pen types", width, modifier,
            leading = { DsIconButton(DsIcon.Back, { allTypes = false }, name = "Back to Pen", iconSize = DsSize.iconChrome) },
        ) { TypeGrid(ctx) { allTypes = false } }
        return
    }
    val trailing: (@Composable () -> Unit)? = if (id == "pen") ({ TrayLink("All ${t.pens.size} types") { allTypes = true } }) else null
    // The pen tray is the fullest one, so its rows sit closer.
    DeskTray(name, width, modifier, trailing = trailing, gap = if (id == "pen") DsSpace.xs else DsSpace.sm) {
        when (id) {
            "pen" -> WritingTray(highlighter = false, ctx)
            "highlighter" -> WritingTray(highlighter = true, ctx)
            "eraser" -> EraserTray(ctx.editor, t)
            "shape" -> ShapeTray(ctx)
            "text" -> TextTray(ctx)
            "insert" -> InsertTray(ctx, acts)
            "moreTools", "fill" -> MoreToolsTray(ctx, acts)
            "lasso" -> LassoTrayBody(ctx)
        }
    }
}

/** Every pen type, five to a row; picking one returns to the pen tray. */
@Composable
private fun TypeGrid(ctx: ShellContext, picked: () -> Unit) {
    val t = ctx.editor.tools
    val tiles = t.pens.map { p ->
        val tile: @Composable (Modifier) -> Unit = { m -> TypeTile(t.config(p.brushId), t.penBrushId == p.brushId, { t.selectPen(p.brushId); picked() }, m) }
        tile
    }
    TileGrid(DeskTrays.TYPE_COLUMNS, tiles, DeskTrays.TYPE_GAP)
    TrayLink("Star and edit pens") { ctx.shell.openSheet(ShellSheetPage.AllPens) }
}

private val highlighterSizes = listOf("Fine" to 8f, "Normal" to 14f, "Wide" to 22f)
private val widestHighlighterSize = highlighterSizes.maxOf { it.second }

@Composable
private fun WritingTray(highlighter: Boolean, ctx: ShellContext) {
    val t = ctx.editor.tools
    val settings = ctx.app.settings
    val cfg = if (highlighter) t.highlighterConfig else t.penConfig
    fun set(next: PenConfig) = t.updateConfig(next)
    @Composable fun colour() {
        TrayLabel("Colour")
        ColourDots(cfg, translucent = highlighter, onPick = { set(cfg.copy(color = it)) }, onMore = { ctx.shell.openSheet(ShellSheetPage.Colour) })
    }
    if (highlighter) {
        colour()
        HighlighterTips(cfg, ::set)
        TrayLabel("Size")
        TileGrid(3, highlighterSizes.map { (name, w) ->
            val tile: @Composable (Modifier) -> Unit = { m ->
                PenTile(
                    cfg, name, selected = abs(cfg.width - w) < 0.05f, onClick = { set(cfg.copy(width = w)) },
                    modifier = m, widthOverride = w, comparisonMaxWidth = widestHighlighterSize,
                )
            }
            tile
        })
    } else {
        TypeStrip(t, settings)
    }
    val range = settings.widthRange(cfg.brushId)
    ValueRow("Width") { WidthField(cfg, { set(cfg.copy(width = it)) }) }
    DeskSlider("Width", formatWidth(cfg.width), WidthRange.position(cfg.width, range), { set(cfg.copy(width = WidthRange.widthAt(it, range))) })
    ValueRow("Opacity") { PercentField(cfg, ::set) }
    DeskSlider(
        "Opacity", "${(cfg.opacity * 100).roundToInt()}%", cfg.opacity,
        { set(cfg.copy(opacity = (it * 100).roundToInt() / 100f)) }, PenConfig.MIN_OPACITY..1f,
    )
    if (highlighter) {
        OpacityStops(cfg, ::set)
        TrayPreview(cfg)
        DsToggleRow("Straight lines", t.penGestures.straightHighlighter, { t.penGestures = t.penGestures.copy(straightHighlighter = it) }, help = "Nearly straight strokes become straight and level.", flush = true)
    } else {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(DsSpace.xs)) {
            TrayPreview(cfg, Modifier.weight(1f))
            FavouriteButtons(ctx)
        }
        if (settings.favoritePens.isNotEmpty()) FavouriteDots(ctx, Modifier.fillMaxWidth())
        if (settings.favoritePens.size >= FavoritePen.MAX) Explain("${FavoritePen.MAX} saved. Long-press one to remove it.")
        colour()
    }
    TrayMoreOptions { ctx.shell.openSheet(ShellSheetPage.PenOptions(cfg.brushId)) }
}

/** Clears one kind of content from the page in view, in one undo step. Only kinds that are there are offered. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ClearKinds(editor: EditorState) {
    editor.observeContent()
    val page = editor.viewport.layout.ids.getOrNull(editor.viewport.currentPage) ?: return
    val there = ClearKind.entries.filter { editor.countOf(page, it) > 0 }
    if (there.isEmpty()) return
    TrayLabel("Clear from this page")
    FlowRow(horizontalArrangement = Arrangement.spacedBy(DsSpace.sm)) {
        for (k in there) DsChip(k.label, false, { editor.clearKind(page, k) }, leadingIcon = DsIcon.Delete, choice = false, compact = !LocalFingerSized.current)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun EraserTray(editor: EditorState, t: ToolState) {
    val c = Ds.colors
    val finger = LocalFingerSized.current
    TrayLabel("Mode", if (t.eraserMode == EraserMode.Stroke) "Removes a whole stroke with one touch." else "Rubs out only the part you touch.")
    DeskSegmented(listOf("Stroke", "Point"), t.eraserMode.ordinal) { t.eraserMode = EraserMode.entries[it] }
    val size = "${t.eraserRadiusDp.roundToInt()}"
    ValueRow("Size") {
        Canvas(Modifier.size(24.dp)) { drawCircle(c.onSurface.copy(alpha = 0.3f), (t.eraserRadiusDp / EraserConfig.MAX_RADIUS) * (this.size.minDimension / 2)) }
        Spacer(Modifier.width(DsSpace.sm))
        Text(size, style = DsType.bodyStrong, color = c.onSurface)
    }
    DeskSlider("Size", size, t.eraserRadiusDp, { t.eraserRadiusDp = it.roundToInt().toFloat() }, EraserConfig.MIN_RADIUS..EraserConfig.MAX_RADIUS)
    TrayLabel("Removes", t.targetHelp())
    FlowRow(horizontalArrangement = Arrangement.spacedBy(DsSpace.sm)) {
        for (f in app.anotelly.core.ink.EraserFilter.entries) DsChip(f.label, selected = t.eraserConfig.targets == null && t.eraserFilter == f, onClick = { t.eraserFilter = f }, compact = !finger)
    }
    ClearKinds(editor)
    Box(Modifier.fillMaxWidth().height(1.dp).background(c.outline))
    PopDisclosure("Advanced") {
        androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(DsSpace.xs)) {
            for (target in EraseTarget.entries) DsChip(target.name, target in t.eraserConfig.targets.orEmpty(), { t.toggleEraseTarget(target) }, compact = !finger)
        }
        DsToggleRow("Erase tape", t.eraseTape, { t.eraseTape = it; t.onEraseTapeChanged?.invoke(it) }, help = "With All selected, tape the eraser touches is removed too.", flush = true)
        DsToggleRow("Go back after erasing", t.eraserReturns, { t.eraserReturns = it }, help = "After one erase with the Eraser tool, return to the pen or highlighter.", flush = true)
    }
}
