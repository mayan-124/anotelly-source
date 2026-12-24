package app.anotelly.core.ui.shell

import app.anotelly.core.ui.ColorDialog
import app.anotelly.core.ui.leavesWithKeyboard
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.BasicTextField
import app.anotelly.core.ui.design.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.anotelly.core.ink.BrushCatalog
import app.anotelly.core.ui.FILL_STRENGTHS
import app.anotelly.core.ui.TEXT_FAMILIES
import app.anotelly.core.ui.design.*
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.roundToInt

/*
 * Line, fill and text-format controls, shared by the popovers, the selection bar's panels and the
 * on-page text box, so a setting looks and is named the same everywhere (docs/features/editing-in-shell.md).
 */

/** A row of colour dots that wraps. [what] keeps the names apart ("Line Blue", "Fill Blue"). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ColourRow(colours: List<Int>, isSelected: (Int) -> Boolean, what: String, alpha: Float = 1f, onPick: (Int) -> Unit) {
    val finger = LocalFingerSized.current
    val cell = if (finger) DsSize.touch else DsSize.popoverDotCell
    val high = if (finger) DsSize.touch else 36.dp
    val settings = LocalColours.current
    var choosing by remember { mutableStateOf(false) }
    FlowRow(Modifier.fillMaxWidth()) {
        for (c in colours) DsColorSwatch(
            c, selected = isSelected(c), onClick = { onPick(c) }, name = "$what ${ColorNames.nameOf(c)}", alpha = alpha, dot = true,
            touchWidth = cell, touchHeight = high,
        )
        // Any other colour, with the palettes, the saved and the recent ones.
        if (settings != null) MoreColoursDot(cell, high, "$what: other colour") { choosing = true }
    }
    if (choosing && settings != null) ColorDialog(colours.firstOrNull(isSelected) ?: colours.firstOrNull() ?: BrushCatalog.colors[0], settings, { choosing = false }) { settings.useColor(it); onPick(it); choosing = false }
}

/** A width that holds words: it grows with the text size, up to two thirds more. */
@Composable
internal fun Dp.forWords(): Dp = this * androidx.compose.ui.platform.LocalDensity.current.fontScale.coerceIn(1f, 1.67f)

/** The hit area of a typed value: at least 48 dp each way for a finger, however small the box drawn inside it. */
@Composable
internal fun typedFieldWidth(drawn: Dp): Dp = if (LocalFingerSized.current) maxOf(drawn.forWords(), DsSize.touch) else drawn.forWords()

/** The drawn box of a typed value (32 dp tall), centred in its hit area; outlined as wrong when not [valid]. */
@Composable
internal fun TypedValueBox(valid: Boolean, inner: @Composable () -> Unit) {
    val colors = Ds.colors
    Box(Modifier.fillMaxWidth().heightIn(min = if (LocalFingerSized.current) DsSize.touch else 32.dp), contentAlignment = Alignment.Center) {
        Box(
            Modifier.fillMaxWidth().heightIn(min = 32.dp).background(colors.surfaceSunken, DsShape.small)
                .border(1.dp, if (valid) colors.outline else colors.danger, DsShape.small).padding(horizontal = DsSpace.sm),
            contentAlignment = Alignment.CenterEnd,
        ) { inner() }
    }
}

/** A typed number with a unit: a valid value in [range] is taken at once, anything else is outlined as wrong. */
@Composable
internal fun NumberField(value: Float, range: ClosedFloatingPointRange<Float>, unit: String, name: String, onValue: (Float) -> Unit) {
    val colors = Ds.colors
    fun text(v: Float) = if (v == v.roundToInt().toFloat()) v.roundToInt().toString() else ((v * 10).roundToInt() / 10f).toString()
    fun parse(t: String) = t.trim().replace(',', '.').toFloatOrNull()?.takeIf { it in range }
    var typed by remember { mutableStateOf(text(value)) }
    LaunchedEffect(value) { if (parse(typed) != value) typed = text(value) }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(DsSpace.xs)) {
        BasicTextField(
            value = typed, onValueChange = { s -> typed = s.take(5); parse(s.take(5))?.let(onValue) }, singleLine = true,
            textStyle = DsType.body.copy(color = colors.onSurface, textAlign = TextAlign.End), cursorBrush = SolidColor(colors.accent),
            modifier = Modifier.leavesWithKeyboard().width(52.dp.forWords()).semantics { contentDescription = Words.say(name) },
            decorationBox = { inner -> TypedValueBox(parse(typed) != null, inner) },
        )
        Text(unit, style = DsType.body, color = colors.onSurfaceMuted)
    }
}

/** Line widths for shapes: the slider is logarithmic, so thin lines get as much room as thick ones. */
internal object LineWidth {
    const val MIN = 0.5f
    const val MAX = 40f
    fun toSlider(w: Float): Float = (ln(w.coerceIn(MIN, MAX) / MIN) / ln(MAX / MIN)).coerceIn(0f, 1f)
    fun fromSlider(s: Float): Float = ((MIN * exp(s.coerceIn(0f, 1f) * ln(MAX / MIN)) * 10).roundToInt() / 10f).coerceIn(MIN, MAX)
}

internal val DASHES = listOf<Pair<String?, String>>(null to "Solid", "dashed" to "Dashed", "dotted" to "Dotted")

internal val DASH_ICONS = listOf(DsIcon.LineSolid, DsIcon.LineDashed, DsIcon.LineDotted)
internal val ALIGN_ICONS = listOf(DsIcon.AlignLeft, DsIcon.AlignCentre, DsIcon.AlignRight)
private val LIST_ICONS = listOf(DsIcon.NoList, DsIcon.Bullets, DsIcon.Dashes, DsIcon.Numbers, DsIcon.Todo)

/** The Line group: colour dots, width (slider and typed value), Solid / Dashed / Dotted. */
@Composable
internal fun LineGroup(color: Int, width: Float, dash: String?, onColor: (Int) -> Unit, onWidth: (Float) -> Unit, onDash: (String?) -> Unit) {
    PopLabel("Line")
    ColourRow(paletteColours(color), { it == color }, "Line", onPick = onColor)
    DsSliderRow(
        "Line width", "", LineWidth.toSlider(width), { onWidth(LineWidth.fromSlider(it)) },
        trailing = { NumberField(width, LineWidth.MIN..LineWidth.MAX, "pt", "Line width in points, 0.5 to 40", onWidth) },
    )
    DeskSegmented(DASHES.map { it.second }, DASHES.indexOfFirst { it.first == dash }.coerceAtLeast(0), DASH_ICONS) { onDash(DASHES[it].first) }
}

/** The Fill group: No fill, colour dots, strength. [fill] is ARGB with the strength in the alpha, or 0 for none. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun FillGroup(fill: Int, alpha: Int, onNone: () -> Unit, onColor: (Int) -> Unit, onStrength: (Int) -> Unit) {
    val finger = LocalFingerSized.current
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f)) { PopLabel("Fill") }
        DsChip("No fill", selected = fill == 0, onClick = onNone, compact = !finger)
    }
    ColourRow(paletteColours(fill), { fill != 0 && (fill and 0xFFFFFF) == (it and 0xFFFFFF) }, "Fill", alpha = alpha / 255f, onPick = onColor)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(DsSpace.xs)) {
        for ((a, label) in FILL_STRENGTHS) DsChip(label, selected = alpha == a, onClick = { onStrength(a) }, compact = !finger, checkMark = false)
    }
}

/** A letter button with a real name ("Bold"), drawn in the style it turns on. */
@Composable
internal fun LetterToggle(
    name: String, letter: String, on: Boolean, onClick: () -> Unit,
    weight: FontWeight? = null, style: FontStyle? = null, decoration: TextDecoration? = null, outlined: Boolean = false,
) {
    val c = Ds.colors
    val size = if (LocalFingerSized.current) DsSize.touch else DsSize.control
    DsTarget(
        name = name, onClick = onClick, selected = on, select = DsSelect.Toggle, shape = DsShape.small,
        visualHeight = size, visualMinWidth = size, touchWidth = size, touchHeight = size,
        look = { i -> DsLook(if (i.selected) c.accentSoft else stateColor(Color.Transparent, c.onSurface, i), if (i.selected) c.accent else if (outlined) c.outline else null) },
    ) { i ->
        Text(letter, style = DsType.section, color = if (i.selected) c.onAccentSoft else c.onSurface, fontWeight = weight, fontStyle = style, textDecoration = decoration)
    }
}

/** What the text-format controls show: the box being typed, the picked boxes, or the defaults for the next one. */
internal data class TextFormat(
    val bold: Boolean,
    val italic: Boolean,
    val underline: Boolean,
    val align: String,
    val list: String?,
    val family: String,
)

private val ALIGNS = listOf("start" to "Left", "center" to "Centre", "end" to "Right")
internal val LISTS = listOf<Pair<String?, String>>(null to "No list", "bullet" to "• List", "dash" to "- List", "number" to "1. List", app.anotelly.core.model.Checklist.LIST to "To-do")

@Composable
internal fun StyleToggles(f: TextFormat, onChange: (TextFormat) -> Unit, outlined: Boolean = false) {
    LetterToggle("Bold", "B", f.bold, { onChange(f.copy(bold = !f.bold)) }, weight = FontWeight.Bold, outlined = outlined)
    LetterToggle("Italic", "I", f.italic, { onChange(f.copy(italic = !f.italic)) }, style = FontStyle.Italic, outlined = outlined)
    LetterToggle("Underline", "U", f.underline, { onChange(f.copy(underline = !f.underline)) }, decoration = TextDecoration.Underline, outlined = outlined)
}

@Composable
internal fun AlignControl(f: TextFormat, onChange: (TextFormat) -> Unit) {
    DsSegmented(ALIGNS.map { it.second }, ALIGNS.indexOfFirst { it.first == f.align }.coerceAtLeast(0), { onChange(f.copy(align = ALIGNS[it].first)) }, fill = true)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ListChips(f: TextFormat, onChange: (TextFormat) -> Unit) =
    DeskSegmented(LISTS.map { it.second }, LISTS.indexOfFirst { it.first == f.list }.coerceAtLeast(0), LIST_ICONS) { onChange(f.copy(list = LISTS[it].first)) }

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun FontChips(f: TextFormat, onChange: (TextFormat) -> Unit) {
    val finger = LocalFingerSized.current
    FlowRow(horizontalArrangement = Arrangement.spacedBy(DsSpace.xs)) {
        for ((id, label) in TEXT_FAMILIES) DsChip(label, selected = f.family == id, onClick = { onChange(f.copy(family = id)) }, compact = !finger, checkMark = false)
    }
}

/** All the format controls stacked, for a popover or a panel. */
/** Title, Heading, Subheading, Body, Caption. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun TextPresetChips(selected: app.anotelly.core.ui.TextPreset?, onPick: (app.anotelly.core.ui.TextPreset) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(DsSpace.xs)) {
        for (p in app.anotelly.core.ui.TextPreset.entries) DsChip(p.label, selected == p, { onPick(p) }, compact = !LocalFingerSized.current, checkMark = false)
    }
}

@Composable
internal fun TextFormatGroup(f: TextFormat, onChange: (TextFormat) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(DsSpace.xs)) { StyleToggles(f, onChange) }
    AlignControl(f, onChange)
    ListChips(f, onChange)
    PopLabel("Font")
    FontChips(f, onChange)
}
