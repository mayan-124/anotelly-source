package app.anotelly.core.ui.shell

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.BasicTextField
import app.anotelly.core.ui.design.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.anotelly.core.ink.FavoritePen
import app.anotelly.core.ink.PenConfig
import app.anotelly.core.ink.Stabilizer
import app.anotelly.core.ink.WidthRange
import app.anotelly.core.model.BrushIds
import app.anotelly.core.model.StrokePoints
import app.anotelly.core.ui.*
import app.anotelly.core.ui.design.*
import kotlin.math.PI
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import app.anotelly.core.model.Stroke as InkStroke

// ---- Small shared pieces ----

/** A small group label: caption size, muted. */
@Composable
internal fun PopLabel(text: String, modifier: Modifier = Modifier) {
    Text(text, style = DsType.caption, color = Ds.colors.onSurfaceMuted, modifier = modifier.padding(top = DsSpace.xs))
}

/** One line of explanation under a control. */
@Composable
internal fun Explain(text: String, modifier: Modifier = Modifier) {
    Text(text, style = DsType.caption, color = Ds.colors.onSurfaceMuted, modifier = modifier)
}

// ---- Live stroke sample ----

/** A smooth S-shaped sample that fits [w] x [h] (page units = dp), with the pressure of a real stroke. */
internal fun samplePoints(w: Float, h: Float): StrokePoints {
    val n = 56
    val b = StrokePoints.Builder(n)
    val pad = 8f
    for (i in 0 until n) {
        val u = i / (n - 1f)
        b.add(pad + u * (w - 2 * pad), h / 2f + sin(u * 2f * PI.toFloat()) * h * 0.26f, 0.2f + 0.8f * sin(u * PI.toFloat()), 0.2f + 0.9f * u, 0.8f, i * 8)
    }
    return b.build()
}

/** The stroke a pen with settings [c] draws along [pts]: the same brush code as the page, stabilised as it would be on lift. */
internal fun sampleStroke(c: PenConfig, pts: StrokePoints): InkStroke =
    InkStroke("preview", penBrush(c, seed = 7L), Stabilizer.apply(pts, c.stability))

/**
 * A live stroke sample of a pen on paper: it is drawn by the page's own brush code, so the stroke shows the pen's real width, colour,
 * opacity and feel and changes while a slider moves. [comparisonMaxWidth] fits the largest of a set of width previews in the box,
 * shrinking the other samples by the same proportion instead of making the largest widths look identical.
 */
@Composable
internal fun BrushSample(
    c: PenConfig, modifier: Modifier = Modifier, widthOverride: Float? = null, scale: Float = 1f,
    comparisonMaxWidth: Float? = null,
) {
    val paper = LocalPaperColors.current.paper
    val stamps = LocalStampPainter.current
    BoxWithConstraints(modifier.background(paper, DsShape.small).clipToBounds()) {
        val w = maxWidth.value
        val h = maxHeight.value
        val maxWidth = h * 0.62f
        val previewScale = comparisonMaxWidth?.let { min(scale, maxWidth / it) } ?: scale
        val cfg = remember(c, widthOverride, maxWidth, previewScale) {
            c.copy(width = min((widthOverride ?: c.width) * previewScale, maxWidth).coerceAtLeast(0.3f))
        }
        val stroke = remember(cfg, w, h) { sampleStroke(cfg, samplePoints(w, h)) }
        Canvas(Modifier.fillMaxSize()) {
            val d = density
            withTransform({ scale(d, d, Offset.Zero) }) { drawModelStroke(stroke, stamps) }
        }
    }
}

// ---- Pen tiles (quick row and the All pens grid) ----

/** A pen as a tile: its live stroke on paper above its name. One choice of the quick row. */
@Composable
internal fun PenTile(
    cfg: PenConfig, label: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier,
    widthOverride: Float? = null, scale: Float = 1f, comparisonMaxWidth: Float? = null,
) {
    val c = Ds.colors
    val finger = LocalFingerSized.current
    DsTarget(
        name = label, onClick = onClick, modifier = modifier, selected = selected, select = DsSelect.Radio, role = Role.RadioButton,
        shape = DsShape.small, tooltip = false, fillWidth = true, visualHeight = if (finger) 56.dp else 46.dp, visualMinWidth = 0.dp,
        touchWidth = 0.dp, touchHeight = if (finger) DsSize.touch else 46.dp,
        look = { i -> if (i.selected) DsLook(stateColor(c.accentSoft, c.onAccentSoft, i), c.accent, 1.5.dp) else DsLook(stateColor(c.surface, c.onSurface, i), c.outlineStrong) },
    ) { i ->
        Column(Modifier.fillMaxWidth().padding(3.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            BrushSample(cfg, Modifier.fillMaxWidth().height(if (finger) 28.dp else 22.dp), widthOverride, scale, comparisonMaxWidth)
            Text(label, style = DsType.caption, color = if (i.selected) c.onAccentSoft else c.onSurface, maxLines = 1, textAlign = TextAlign.Center)
        }
    }
}

/** An action tile with an icon and a name, the same size as a [PenTile] ("All pens"). */
@Composable
internal fun ActionTile(label: String, icon: DsIcon, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val c = Ds.colors
    val finger = LocalFingerSized.current
    DsTarget(
        name = label, onClick = onClick, modifier = modifier, shape = DsShape.small, tooltip = false, fillWidth = true,
        visualHeight = if (finger) 56.dp else 46.dp, visualMinWidth = 0.dp, touchWidth = 0.dp, touchHeight = if (finger) DsSize.touch else 46.dp,
        look = { i -> DsLook(stateColor(c.surface, c.onSurface, i), c.outlineStrong) },
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            DsIconImage(icon, c.onSurface, Modifier.size(20.dp))
            Text(label, style = DsType.caption, color = c.onSurface, maxLines = 1)
        }
    }
}

/** Tiles in rows of [columns] with equal widths (a short last row keeps the same tile width). */
@Composable
internal fun TileGrid(columns: Int, items: List<@Composable (Modifier) -> Unit>, gap: Dp = DsSpace.xs) {
    Column(verticalArrangement = Arrangement.spacedBy(gap)) {
        for (row in items.chunked(columns)) {
            Row(horizontalArrangement = Arrangement.spacedBy(gap)) {
                for (t in row) t(Modifier.weight(1f))
                repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

/**
 * The pens of the quick row: the starred ones first (in the order they were starred), then the most recently used, then the usual order,
 * at most [limit]. The current pen is always among them. The order of the row is fixed (starred, then the catalogue order), so choosing
 * a pen never moves the others; only a pen from outside the row takes the place of the least recent one.
 */
internal fun quickPens(available: List<String>, pinned: List<String>, recent: List<String>, current: String, limit: Int = 5): List<String> {
    val pins = pinned.filter { it in available }.take(limit)
    val rest = (recent.filter { it in available } + available).distinct().filter { it !in pins }
    val members = (pins + rest).take(limit).toMutableList()
    if (current in available && current !in members) {
        // The current pen takes the place of the last pen that is not starred.
        val victim = members.lastOrNull { it !in pins }
        if (victim != null) members[members.indexOf(victim)] = current else members += current
    }
    val set = members.toSet()
    return pins.filter { it in set } + available.filter { it in set && it !in pins }
}

// ---- Colour dots ----

/**
 * One row: up to eight colour dots then a plus dot that opens the colour sheet. Cells are 30 dp wide (a finger gets 48 dp) and
 * share the width when it is narrower, so the row never wraps into a grid. The selected colour is always among the eight.
 */
@Composable
internal fun ColourDots(cfg: PenConfig, translucent: Boolean, onPick: (Int) -> Unit, onMore: () -> Unit) {
    val finger = LocalFingerSized.current
    val shown = remember(cfg.colors, cfg.color) {
        val eight = cfg.colors.take(8)
        if (cfg.color in eight || cfg.color !in cfg.colors) eight else eight.dropLast(1) + cfg.color
    }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val cell = min(if (finger) DsSize.touch.value else DsSize.popoverDotCell.value, maxWidth.value / (shown.size + 1)).dp
        val touchH = if (finger) DsSize.touch else 36.dp
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            for (col in shown) DsColorSwatch(
                col, selected = cfg.color == col, onClick = { onPick(col) }, alpha = if (translucent) 0.6f else 1f, dot = true,
                touchWidth = cell, touchHeight = touchH,
            )
            MoreColoursDot(cell, touchH, onClick = onMore)
        }
    }
}

/** The last dot: a plus in an outlined circle that opens the colour sheet. */
@Composable
internal fun MoreColoursDot(cell: Dp, touchH: Dp, name: String = "More colours", onClick: () -> Unit) {
    val c = Ds.colors
    DsTarget(
        name = name, onClick = onClick, shape = DsShape.full, visualHeight = DsSize.popoverDotCell, visualMinWidth = DsSize.popoverDotCell,
        touchWidth = cell, touchHeight = touchH,
        look = { i -> DsLook(stateColor(Color.Transparent, c.onSurface, i)) },
    ) {
        Box(Modifier.size(DsSize.popoverDot).border(1.dp, c.outlineStrong, DsShape.full), contentAlignment = Alignment.Center) {
            DsIconImage(DsIcon.Add, c.onSurfaceMuted, Modifier.size(16.dp))
        }
    }
}

// ---- Width ----

/**
 * The width as a typed value: a small field with "pt". Typing a valid number (0.3 to 40) sets the width at once; the text follows
 * changes made elsewhere (the slider, [ and ]) without rewriting what is being typed.
 */
@Composable
internal fun WidthField(c: PenConfig, onWidth: (Float) -> Unit, modifier: Modifier = Modifier) {
    val colors = Ds.colors
    var text by remember(c.brushId) { mutableStateOf(widthText(c.width)) }
    LaunchedEffect(c.brushId, c.width) { if (WidthRange.parse(text) != c.width) text = widthText(c.width) }
    val valid = WidthRange.parse(text) != null
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(DsSpace.xs)) {
        BasicTextField(
            value = text, onValueChange = { typed -> text = typed.take(6); WidthRange.parse(typed)?.let(onWidth) }, singleLine = true,
            textStyle = DsType.body.copy(color = colors.onSurface, textAlign = TextAlign.End), cursorBrush = SolidColor(colors.accent),
            modifier = Modifier.leavesWithKeyboard().width(56.dp.forWords()).semantics { contentDescription = Words.say("Width in points, 0.3 to 40") },
            decorationBox = { inner -> TypedValueBox(valid, inner) },
        )
        Text("pt", style = DsType.body, color = colors.onSurfaceMuted)
    }
}

private fun widthText(w: Float) = formatWidth(w).removeSuffix(" pt")

/**
 * Width: the name, a typed value, a live stroke at that width, and a slider (logarithmic, over the pen's own range from Advanced).
 * [ and ] on the keyboard change the same value.
 */
@Composable
internal fun WidthSection(c: PenConfig, range: Pair<Float, Float>, onChange: (PenConfig) -> Unit, scale: Float = 1f) {
    DsSliderRow(
        "Width", formatWidth(c.width), WidthRange.position(c.width, range),
        onValueChange = { onChange(c.copy(width = WidthRange.widthAt(it, range))) },
        trailing = { WidthField(c, { onChange(c.copy(width = it)) }) },
        previewAbove = true, previewHeight = 20.dp, preview = { BrushSample(c, Modifier.fillMaxSize(), scale = scale) },
    )
}

// ---- Opacity ----

/**
 * Opacity as the four quick stops (100, 75, 50, 25 %) and a typed value (5 to 100 %). One row when there is room,
 * otherwise the name and the field above the stops.
 */
@Composable
internal fun OpacityStops(c: PenConfig, onChange: (PenConfig) -> Unit, modifier: Modifier = Modifier.fillMaxWidth()) {
    val finger = LocalFingerSized.current
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(DsSpace.xs)) {
        for (o in app.anotelly.core.ink.PenPresets.opacities) {
            val pct = (o * 100).toInt()
            DsChip("$pct%", selected = kotlin.math.abs(c.opacity - o) < 0.005f, onClick = { onChange(c.copy(opacity = o)) }, compact = !finger, checkMark = false, modifier = Modifier.weight(1f))
        }
    }
}

/** Opacity typed in percent: a valid number (5 to 100) is taken at once. */
@Composable
internal fun PercentField(c: PenConfig, onChange: (PenConfig) -> Unit) {
    val colors = Ds.colors
    val min = (PenConfig.MIN_OPACITY * 100).roundToInt()
    fun shown() = (c.opacity * 100).roundToInt().toString()
    fun parse(t: String) = t.trim().removeSuffix("%").toIntOrNull()?.takeIf { it in min..100 }
    var text by remember(c.brushId) { mutableStateOf(shown()) }
    LaunchedEffect(c.brushId, c.opacity) { if (parse(text) != (c.opacity * 100).roundToInt()) text = shown() }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(DsSpace.xs)) {
        BasicTextField(
            value = text, onValueChange = { typed -> text = typed.take(4); parse(typed)?.let { onChange(c.copy(opacity = it / 100f)) } }, singleLine = true,
            textStyle = DsType.body.copy(color = colors.onSurface, textAlign = TextAlign.End), cursorBrush = SolidColor(colors.accent),
            modifier = Modifier.leavesWithKeyboard().width(typedFieldWidth(44.dp)).semantics { contentDescription = Words.say("Opacity in percent, $min to 100") },
            decorationBox = { inner -> TypedValueBox(parse(text) != null, inner) },
        )
        Text("%", style = DsType.body, color = colors.onSurfaceMuted)
    }
}

// ---- Favourites ----

/** The saved pens: a dot in each one's colour and width. Tap applies it; long-press or right-click removes it. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun FavouriteDots(ctx: ShellContext, modifier: Modifier = Modifier) {
    val t = ctx.editor.tools
    val settings = ctx.app.settings
    val current = t.currentAsFavorite()
    androidx.compose.foundation.layout.FlowRow(modifier) {
        for (f in settings.favoritePens) FavouriteDot(f, selected = f == current, onApply = { t.applyFavorite(f) }, onRemove = { settings.removeFavoritePen(f) })
    }
}

/** The star that saves this pen, with "remove" beside it once saved. */
@Composable
internal fun FavouriteButtons(ctx: ShellContext) {
    val settings = ctx.app.settings
    val current = ctx.editor.tools.currentAsFavorite()
    val saved = current in settings.favoritePens
    val full = settings.favoritePens.size >= FavoritePen.MAX
    if (saved) DsIconButton(DsIcon.Close, { settings.removeFavoritePen(current) }, name = "Remove this favourite", iconSize = 16.dp)
    DsIconButton(
        if (saved) DsIcon.StarFilled else DsIcon.Star, { if (!saved && !full) settings.addFavoritePen(current) },
        name = if (saved) "Saved as a favourite" else "Save this pen as a favourite",
        enabled = !saved && !full, iconSize = 18.dp,
    )
}

@Composable
private fun FavouriteDot(f: FavoritePen, selected: Boolean, onApply: () -> Unit, onRemove: () -> Unit) {
    val c = Ds.colors
    val finger = LocalFingerSized.current
    val remove by rememberUpdatedState(onRemove)
    val name = "Favourite: ${app.anotelly.core.ink.BrushCatalog.get(f.brushId).label}, ${ColorNames.nameOf(f.colorArgb)}, ${formatWidthLabel(f.width)} pt"
    DsTarget(
        name = name, onClick = onApply, onLongClick = onRemove, selected = selected, select = DsSelect.Radio, shape = DsShape.full,
        visualHeight = 32.dp, visualMinWidth = 32.dp, touchWidth = if (finger) DsSize.touch else 36.dp, touchHeight = if (finger) DsSize.touch else 36.dp,
        modifier = Modifier.pointerInput(f) {
            // A right-click removes it too (Windows); seen before the click handler takes the press.
            awaitPointerEventScope {
                while (true) {
                    val e = awaitPointerEvent(PointerEventPass.Initial)
                    if (e.type == PointerEventType.Press && e.buttons.isSecondaryPressed) { e.changes.forEach { it.consume() }; remove() }
                }
            }
        },
        look = { i -> DsLook(stateColor(Color.Transparent, c.onSurface, i), if (i.selected) c.accent else null, 2.dp) },
    ) {
        val d = (10f + f.width * 1.6f).coerceIn(10f, 24f).dp
        Box(Modifier.size(d).background(Color(app.anotelly.core.ink.withOpacity(f.colorArgb, f.opacity)), DsShape.full).border(1.dp, c.outlineStrong, DsShape.full))
    }
}
