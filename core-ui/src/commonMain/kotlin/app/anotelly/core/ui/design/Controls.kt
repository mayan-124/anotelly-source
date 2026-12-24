package app.anotelly.core.ui.design

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.SliderState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import app.anotelly.core.ui.design.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/**
 * A chip: 40 dp tall, 48 dp touch target. A choice chip ([choice] true) is on or off: on is filled, in bold,
 * with a check (so selection is not colour alone); an action chip is a plain button.
 */
@Composable
fun DsChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    leadingIcon: DsIcon? = null,
    hasMenu: Boolean = false,
    choice: Boolean = true,
    enabled: Boolean = true,
    shortcut: String? = null,
    /** A denser chip for popovers: 28 dp tall, 36 dp target (pen and mouse size). */
    compact: Boolean = false,
    /** False when the chips sit in a tight row: the selected one is then shown by its fill and border alone. */
    checkMark: Boolean = true,
    /** Colour of [leadingIcon] when it means something of its own (a folder's colour). */
    iconTint: Color? = null,
) {
    val c = Ds.colors
    DsTarget(
        name = label, onClick = onClick, modifier = modifier, enabled = enabled, selected = selected && choice,
        select = if (choice) DsSelect.Toggle else DsSelect.None, role = if (choice) Role.Checkbox else Role.Button,
        shape = DsShape.full, visualMinWidth = if (compact) 48.dp else 64.dp, shortcut = shortcut, tooltip = shortcut != null,
        visualHeight = if (compact) 28.dp else DsSize.control, touchHeight = if (compact) 36.dp else DsSize.touch,
        look = { i ->
            when {
                !i.enabled -> DsLook(Color.Transparent, c.outline)
                i.selected -> DsLook(stateColor(c.accent, c.onAccent, i))
                else -> DsLook(stateColor(c.surfaceSunken, c.onSurface, i))
            }
        },
    ) { i ->
        val fg = when { !i.enabled -> c.disabled(c.onSurface); i.selected -> c.onAccent; else -> c.onSurface }
        Row(
            Modifier.padding(horizontal = if (compact) DsSpace.sm + 2.dp else DsSpace.md - 2.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(DsSpace.xs),
        ) {
            val lead = if (i.selected && choice && checkMark) DsIcon.Check else leadingIcon
            if (lead != null) DsIconImage(lead, if (lead == leadingIcon && i.enabled) iconTint ?: fg else fg, Modifier.size(if (compact) 16.dp else DsSize.iconGlyph))
            Text(label, style = if (i.selected) DsType.bodyStrong else DsType.body, color = fg, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (hasMenu) DsIconImage(DsIcon.ChevronDown, fg, Modifier.size(DsSize.iconGlyph))
        }
    }
}

/** True when black reads better than white on [argb]. */
fun prefersDarkOn(argb: Int): Boolean = relativeLuminance(Color(argb)) > 0.4

/**
 * A pen colour swatch: a 32 dp disc in a 40 dp control, 48 dp touch target, named ("Red"). The
 * selected one has an accent ring and a check mark.
 */
@Composable
fun DsColorSwatch(
    argb: Int,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    name: String = ColorNames.nameOf(argb),
    alpha: Float = 1f,
    enabled: Boolean = true,
    /** The popover dot: a 24 dp disc inside a 30 dp ring cell, a 2 dp accent ring when selected. */
    dot: Boolean = false,
    /** Touch target of a dot: 48 dp by default; the mouse popover passes a compact 30 by 36. */
    touchWidth: androidx.compose.ui.unit.Dp = DsSize.touch,
    touchHeight: androidx.compose.ui.unit.Dp = DsSize.touch,
) {
    val c = Ds.colors
    val ring = if (dot) DsSize.popoverDotCell else DsSize.control
    DsTarget(
        name = name, onClick = onClick, modifier = modifier, enabled = enabled, selected = selected, select = DsSelect.Radio,
        shape = DsShape.full, visualHeight = ring, visualMinWidth = ring, touchWidth = touchWidth, touchHeight = touchHeight,
        look = { i ->
            DsLook(stateColor(Color.Transparent, c.onSurface, i), if (i.selected) c.accent else null, 2.dp)
        },
    ) { i ->
        val disc = Color(argb).copy(alpha = if (i.enabled) alpha else alpha * 0.38f)
        Box(
            Modifier.size(if (dot) DsSize.popoverDot else DsSize.swatchDisc).clip(DsShape.full).background(disc)
                .border(1.dp, if (i.enabled) c.outlineStrong else c.outline, DsShape.full),
            contentAlignment = Alignment.Center,
        ) {
            if (i.selected) DsIconImage(DsIcon.Check, if (prefersDarkOn(argb)) Color.Black else Color.White, Modifier.size(if (dot) 16.dp else DsSize.iconBox))
        }
    }
}

/** A stroke-width choice drawn as a dot sized to the width. Named ("Width 2.4"). */
@Composable
fun DsWidthDot(
    width: Float,
    maxWidth: Float,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    name: String = "Width ${formatWidthLabel(width)}",
    enabled: Boolean = true,
) {
    val c = Ds.colors
    DsTarget(
        name = name, onClick = onClick, modifier = modifier, enabled = enabled, selected = selected, select = DsSelect.Radio,
        shape = DsShape.full,
        look = { i ->
            when {
                !i.enabled -> DsLook(Color.Transparent, c.outline)
                i.selected -> DsLook(stateColor(c.accentSoft, c.onAccentSoft, i), c.accent, 1.5.dp)
                else -> DsLook(stateColor(c.surface, c.onSurface, i), c.outlineStrong)
            }
        },
    ) { i ->
        val frac = (width / maxWidth).coerceIn(0f, 1f)
        val d = (4f + 20f * frac).dp
        val fg = when { !i.enabled -> c.disabled(c.onSurface); i.selected -> c.onAccentSoft; else -> c.onSurface }
        Box(Modifier.size(d).background(fg, DsShape.full))
    }
}

fun formatWidthLabel(w: Float): String = if (w == w.toInt().toFloat()) w.toInt().toString() else ((w * 10).toInt() / 10f).toString()

/**
 * A labelled slider with its value on the right and a live preview next to it. [preview] draws
 * what the value does (a stroke sample, a dot) and updates while dragging.
 */
@Composable
fun DsSliderRow(
    label: String,
    valueText: String,
    value: Float,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    valueRange: ClosedFloatingPointRange<Float> = 0f..1f,
    steps: Int = 0,
    enabled: Boolean = true,
    help: String? = null,
    onValueChangeFinished: (() -> Unit)? = null,
    /** Draw the preview as a full-width strip above the slider (narrow popovers) instead of beside it. */
    previewAbove: Boolean = false,
    previewHeight: androidx.compose.ui.unit.Dp = 32.dp,
    /** Replaces the value text on the right (for example a typed-value field). */
    trailing: (@Composable () -> Unit)? = null,
    preview: (@Composable () -> Unit)? = null,
) {
    val c = Ds.colors
    var open by remember(help) { mutableStateOf(false) }
    Column(modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                Text(label, style = DsType.bodyStrong, color = if (enabled) c.onSurface else c.disabled(c.onSurface), modifier = Modifier.weight(1f, fill = false))
                if (help != null) InfoMark(open) { open = !open }
            }
            if (trailing != null) trailing() else Text(valueText, style = DsType.body, color = if (enabled) c.onSurfaceMuted else c.disabled(c.onSurface))
        }
        if (preview != null && previewAbove) Box(
            Modifier.fillMaxWidth().padding(vertical = DsSpace.xs).height(previewHeight).background(c.surfaceSunken, DsShape.small).border(1.dp, c.outline, DsShape.small),
            contentAlignment = Alignment.Center,
        ) { preview() }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(DsSpace.md)) {
            // A thin 4 dp track, its filled part in the accent, and a round 20 dp thumb. The slider keeps its 48 dp touch height.
            val state = remember(valueRange, steps) { SliderState(value, steps, valueRange) }
            if (state.value != value) state.value = value
            Slider(
                state = state, onValueChange = onValueChange, enabled = enabled, onValueChangeFinished = onValueChangeFinished,
                colors = SliderDefaults.colors(
                    thumbColor = c.accent, activeTrackColor = c.accent, inactiveTrackColor = c.outline,
                    activeTickColor = c.onAccent, inactiveTickColor = c.outlineStrong,
                    disabledThumbColor = c.disabled(c.onSurface), disabledActiveTrackColor = c.disabled(c.onSurface), disabledInactiveTrackColor = c.outline,
                ),
                thumb = { DsSliderThumb(enabled) },
                track = { st -> DsSliderTrack(st.value, valueRange, enabled) },
                modifier = Modifier.weight(1f).semantics { contentDescription = label; stateDescription = valueText },
            )
            if (preview != null && !previewAbove) Box(
                Modifier.size(width = 72.dp, height = DsSize.control).background(c.surfaceSunken, DsShape.small).border(1.dp, c.outline, DsShape.small),
                contentAlignment = Alignment.Center,
            ) { preview() }
        }
        if (help != null && open) Text(help, style = DsType.caption, color = c.onSurfaceMuted)
    }
}

/** The slider's thumb: a round 20 dp disc in the accent. */
@Composable
internal fun DsSliderThumb(enabled: Boolean) {
    val c = Ds.colors
    Box(Modifier.size(DsSize.sliderThumb).background(if (enabled) c.accent else c.disabled(c.onSurface), DsShape.full))
}

/** The slider's track: 4 dp thick, rounded, the part up to the thumb filled in the accent. */
@Composable
internal fun DsSliderTrack(value: Float, range: ClosedFloatingPointRange<Float>, enabled: Boolean) {
    val c = Ds.colors
    val span = (range.endInclusive - range.start).takeIf { it > 0f } ?: 1f
    val frac = ((value - range.start) / span).coerceIn(0f, 1f)
    Box(Modifier.fillMaxWidth().height(DsSize.sliderTrack).clip(DsShape.full).background(c.outline)) {
        Box(Modifier.fillMaxWidth(frac).fillMaxHeight().background(if (enabled) c.accent else c.disabled(c.onSurface)))
    }
}

/** A row with a name, one line of help and a switch. The whole row toggles. */
@Composable
fun DsToggleRow(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    help: String? = null,
    enabled: Boolean = true,
    /** No side padding, so the text lines up with the other rows of a popover or sheet. */
    flush: Boolean = false,
) {
    val c = Ds.colors
    DsTarget(
        name = label, onClick = { onCheckedChange(!checked) }, modifier = modifier, enabled = enabled, selected = checked, select = DsSelect.Toggle,
        role = Role.Switch, tooltip = false, fillWidth = true, visualHeight = DsSize.touch, shape = DsShape.small,
        look = { i -> DsLook(stateColor(Color.Transparent, c.onSurface, i)) },
    ) { i ->
        Row(Modifier.fillMaxWidth().padding(horizontal = if (flush) 0.dp else DsSpace.sm, vertical = DsSpace.xs), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(end = DsSpace.md)) {
                var open by remember(help) { mutableStateOf(false) }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(label, style = DsType.body, color = if (i.enabled) c.onSurface else c.disabled(c.onSurface), modifier = Modifier.weight(1f, fill = false))
                    if (help != null) InfoMark(open) { open = !open }
                }
                if (help != null && open) Text(help, style = DsType.caption, color = if (i.enabled) c.onSurfaceMuted else c.disabled(c.onSurface))
            }
            SwitchVisual(i.selected, i.enabled)
        }
    }
}

/** The switch itself: a 44 x 24 track. On has a check in the thumb, so it is not colour alone. */
@Composable
internal fun SwitchVisual(on: Boolean, enabled: Boolean) {
    val c = Ds.colors
    val track = when { !enabled -> if (on) c.disabled(c.onSurface) else Color.Transparent; on -> c.accent; else -> c.surfaceSunken }
    val edge = when { !enabled -> c.outline; on -> c.accent; else -> c.outlineStrong }
    val thumb = when { !enabled -> c.surface; on -> c.onAccent; else -> c.outlineStrong }
    Box(Modifier.size(width = 44.dp, height = 24.dp).background(track, DsShape.full).border(1.5.dp, edge, DsShape.full)) {
        Box(
            Modifier.padding(horizontal = 3.dp).align(if (on) Alignment.CenterEnd else Alignment.CenterStart)
                .size(if (on) 18.dp else 14.dp).background(thumb, DsShape.full),
            contentAlignment = Alignment.Center,
        ) { if (on) DsIconImage(DsIcon.Check, c.accent, Modifier.size(14.dp)) }
    }
}

/** One choice of 2 to 4 shown side by side. The track is 48 dp, its segments 40 dp. */
@Composable
fun DsSegmented(
    options: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    icons: List<DsIcon?> = emptyList(),
    /** Fill the width with equal segments and drop the check (narrow popovers); the selected one keeps its accent border and bold label. */
    fill: Boolean = false,
) {
    require(options.size in 2..4) { "A segmented control has 2 to 4 segments" }
    val c = Ds.colors
    Row(
        modifier.let { if (fill) it.fillMaxWidth() else it }.background(c.surfaceSunken, DsShape.small).padding(horizontal = DsSpace.xs),
        horizontalArrangement = Arrangement.spacedBy(DsSpace.xs), verticalAlignment = Alignment.CenterVertically,
    ) {
        options.forEachIndexed { k, label ->
            DsTarget(
                name = label, onClick = { onSelect(k) }, enabled = enabled, selected = k == selectedIndex, select = DsSelect.Radio,
                role = Role.RadioButton, tooltip = false, visualMinWidth = if (fill) 0.dp else 72.dp, touchWidth = if (fill) 0.dp else DsSize.touch,
                modifier = if (fill) Modifier.weight(1f) else Modifier, fillWidth = fill,
                look = { i ->
                    when {
                        !i.enabled -> DsLook(Color.Transparent)
                        i.selected -> DsLook(stateColor(c.surfaceRaised, c.onSurface, i), c.outlineStrong)
                        else -> DsLook(stateColor(Color.Transparent, c.onSurface, i))
                    }
                },
            ) { i ->
                val fg = when { !i.enabled -> c.disabled(c.onSurface); i.selected -> c.onSurface; else -> c.onSurfaceMuted }
                Row(Modifier.padding(horizontal = if (fill) DsSpace.xs else DsSpace.md - 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(DsSpace.xs)) {
                    val ic = if (i.selected && !fill) DsIcon.Check else icons.getOrNull(k)
                    if (ic != null) DsIconImage(ic, fg, Modifier.size(DsSize.iconGlyph))
                    Text(label, style = if (i.selected) DsType.bodyStrong else DsType.body, color = fg, maxLines = 1)
                }
            }
        }
    }
}

/**
 * The page pill, the zoom chip and the Focus eye share this style: chrome fill, 1 dp hairline, 36 dp tall, 18 dp radius
 * (a full pill). The 48 dp touch target around it is invisible. [icon] alone makes the round Focus eye.
 */
@Composable
fun DsPill(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    text: String? = label,
    icon: DsIcon? = null,
    hasMenu: Boolean = false,
    enabled: Boolean = true,
    shortcut: String? = null,
    height: androidx.compose.ui.unit.Dp = DsSize.pillHeight,
    /** Words for a hover tooltip of their own; without it there is one only when there is a [shortcut]. */
    tooltip: String? = null,
) {
    val c = Ds.colors
    DsTarget(
        name = label, onClick = onClick, modifier = modifier, enabled = enabled, shortcut = shortcut, tooltip = shortcut != null || tooltip != null, tooltipName = tooltip ?: label,
        shape = if (height == DsSize.pillHeight) DsShape.pill else DsShape.full, visualHeight = height, visualMinWidth = height,
        look = { i -> DsLook(stateColor(c.surfaceRaised, c.onSurface, i), if (i.enabled) c.outline else c.outline.copy(alpha = 0.5f)) },
    ) { i ->
        val fg = if (i.enabled) c.onSurface else c.disabled(c.onSurface)
        Row(
            Modifier.padding(horizontal = if (text == null) 0.dp else DsSpace.md - 4.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(DsSpace.xs),
        ) {
            if (icon != null) DsIconImage(icon, fg, Modifier.size(DsSize.iconChrome))
            if (text != null) Text(text, style = DsType.body, color = fg, maxLines = 1)
            if (hasMenu) DsIconImage(DsIcon.ChevronDown, c.onSurfaceMuted, Modifier.size(16.dp))
        }
    }
}

/** The small "i" that opens an explanation. */
@Composable
internal fun InfoMark(open: Boolean, onClick: () -> Unit) {
    val side = if (LocalFingerSized.current) DsSize.touch else 34.dp; val c = Ds.colors
    DsTarget(
        name = if (open) "Hide the explanation" else "How this works", onClick = onClick, shape = DsShape.full, modifier = Modifier.semantics { dsDense = true }, visualHeight = 28.dp, visualMinWidth = 28.dp, touchHeight = side, touchWidth = side,
        look = { i -> DsLook(stateColor(Color.Transparent, c.onSurface, i)) },
    ) { DsIconImage(DsIcon.Info, if (open) c.accent else c.onSurfaceMuted, Modifier.size(17.dp)) }
}
