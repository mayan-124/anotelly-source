@file:OptIn(ExperimentalLayoutApi::class)

package app.anotelly.core.ui.design

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import app.anotelly.core.ink.BrushCatalog

/** The widths the gallery shows (a phone, a small tablet or window, a large window). */
enum class GalleryWidth(val label: String, val dp: Int?) {
    Compact("Compact 400", 400), Medium("Medium 700", 700), Expanded("Expanded 1000", 1000), Window("Window", null);

    val widthClass get() = WidthClass.of((dp ?: 1000).toFloat())
}

enum class GalleryPick(val label: String) { First("First"), Second("Second"), Both("Both") }

/**
 * The component gallery screen: every component in every state, in both themes and in light
 * and dark, at compact, medium and expanded widths. It is a debug screen: reached from
 * Settings > Developer on both apps (and Ctrl+Alt+G on Windows).
 */
@Composable
fun ComponentGalleryScreen(
    initialTheme: DesignTheme,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var themePick by remember { mutableStateOf(initialTheme.ordinal) }       // an index into DesignTheme.entries, or entries.size = all
    var modePick by remember { mutableStateOf(0) }                            // 0 light, 1 dark, 2 both
    var widthPick by remember { mutableStateOf(GalleryWidth.Window.ordinal) }
    val themes = DesignTheme.entries.getOrNull(themePick)?.let { listOf(it) } ?: DesignTheme.entries
    val modes = when (modePick) { 0 -> listOf(false); 1 -> listOf(true); else -> listOf(false, true) }
    val width = GalleryWidth.entries[widthPick]
    // The chrome of the gallery itself uses the first chosen theme and mode, so it stays readable.
    DsTheme(themes.first(), modes.first()) {
        val c = Ds.colors
        Column(modifier.fillMaxSize().background(c.background)) {
            Row(Modifier.fillMaxWidth().background(c.surface).padding(horizontal = DsSpace.sm), verticalAlignment = Alignment.CenterVertically) {
                DsIconButton(DsIcon.Back, onBack, name = "Back", shortcut = "Esc")
                Text("Component gallery", style = DsType.title, color = c.onSurface, modifier = Modifier.padding(start = DsSpace.sm))
            }
            FlowRow(
                Modifier.fillMaxWidth().background(c.surface).padding(horizontal = DsSpace.md, vertical = DsSpace.xs),
                horizontalArrangement = Arrangement.spacedBy(DsSpace.md), verticalArrangement = Arrangement.spacedBy(DsSpace.xs),
            ) {
                if (DesignTheme.entries.size > 1) LabelledSegmented("Theme", DesignTheme.entries.map { it.label } + "All", themePick) { themePick = it }
                LabelledSegmented("Mode", listOf("Light", "Dark", "Both"), modePick) { modePick = it }
                LabelledSegmented("Width", GalleryWidth.entries.map { it.label }, widthPick) { widthPick = it }
            }
            Box(Modifier.fillMaxWidth().height(1.dp).background(c.outline))
            Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(DsSpace.md), verticalArrangement = Arrangement.spacedBy(DsSpace.md)) {
                for (t in themes) for (d in modes) {
                    GalleryPanel(t, d, width)
                }
            }
        }
    }
}

@Composable
private fun LabelledSegmented(label: String, options: List<String>, selected: Int, onSelect: (Int) -> Unit) {
    Column {
        Text(label, style = DsType.caption, color = Ds.colors.onSurfaceMuted)
        DsSegmented(options, selected, onSelect)
    }
}

/** One theme and mode at one width. Also used by the screenshot test (with [scroll] false). */
@Composable
fun GalleryPanel(theme: DesignTheme, dark: Boolean, width: GalleryWidth, modifier: Modifier = Modifier, onContentSize: (IntSize) -> Unit = {}) {
    DsTheme(theme, dark) {
        val c = Ds.colors
        Column(modifier) {
            Text("${theme.label}, ${if (dark) "dark" else "light"}, ${width.label}", style = DsType.bodyStrong, color = c.onSurfaceMuted, modifier = Modifier.padding(bottom = DsSpace.xs))
            val frame = if (width.dp != null) Modifier.width(width.dp.dp) else Modifier.fillMaxWidth()
            Box(
                frame.onSizeChanged(onContentSize).clip(DsShape.medium).background(c.background).border(1.dp, c.outline, DsShape.medium).padding(DsSpace.md),
            ) { GalleryContent(width.widthClass) }
        }
    }
}

// --- building blocks ---------------------------------------------------------------------

@Composable
private fun Specimen(title: String, note: String? = null, content: @Composable ColumnScope.() -> Unit) {
    val c = Ds.colors
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(DsSpace.sm)) {
        DsSectionHeader(title, help = note)
        Column(verticalArrangement = Arrangement.spacedBy(DsSpace.sm), content = content)
    }
}

/** One component shown in each of [states], each captioned with the state's name. */
@Composable
private fun StateRow(label: String, states: List<DsState> = DsState.entries, content: @Composable () -> Unit) {
    val c = Ds.colors
    Column(verticalArrangement = Arrangement.spacedBy(DsSpace.xs)) {
        Text(label, style = DsType.caption, color = c.onSurfaceMuted)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(DsSpace.sm), verticalArrangement = Arrangement.spacedBy(DsSpace.sm)) {
            for (s in states) Column(horizontalAlignment = Alignment.CenterHorizontally) {
                CompositionLocalProvider(LocalForcedState provides s.takeIf { it != DsState.Default }) { content() }
                Text(s.label, style = DsType.caption, color = c.onSurfaceMuted)
            }
        }
    }
}

private val noSelected = DsState.entries - DsState.Selected

@Composable
private fun Frame(height: Dp, content: @Composable () -> Unit) {
    val c = Ds.colors
    Box(Modifier.fillMaxWidth().height(height).clip(DsShape.medium).background(c.surfaceSunken).border(1.dp, c.outline, DsShape.medium)) { content() }
}

// --- the content -------------------------------------------------------------------------

@Composable
fun GalleryContent(widthClass: WidthClass) {
    val c = Ds.colors
    Column(verticalArrangement = Arrangement.spacedBy(DsSpace.lg)) {
        Specimen("Colour roles", "Neutral surfaces, one accent, one danger colour. Ink colours never reuse the accent.") {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(DsSpace.sm), verticalArrangement = Arrangement.spacedBy(DsSpace.sm)) {
                for ((n, col) in listOf(
                    "background" to c.background, "surface" to c.surface, "raised" to c.surfaceRaised, "sunken" to c.surfaceSunken,
                    "outline" to c.outline, "outlineStrong" to c.outlineStrong, "onSurface" to c.onSurface, "muted" to c.onSurfaceMuted,
                    "accent" to c.accent, "accentSoft" to c.accentSoft, "danger" to c.danger, "dangerSoft" to c.dangerSoft,
                    "inverse" to c.inverseSurface, "focusRing" to c.focusRing,
                )) Column(Modifier.width(88.dp)) {
                    Box(Modifier.fillMaxWidth().height(32.dp).clip(DsShape.small).background(col).border(1.dp, c.outline, DsShape.small))
                    Text(n, style = DsType.caption, color = c.onSurfaceMuted, maxLines = 1)
                }
            }
        }
        Specimen("Type", "Four sizes, two weights.") {
            for ((n, st) in DsType.all) Text("$n ${st.fontSize.value.toInt()}/${st.lineHeight.value.toInt()} Handwritten notes", style = st, color = c.onSurface)
        }
        Specimen("Spacing, shape, elevation, motion") {
            Text("Spacing 8 dp grid: 4, 8, 16, 24, 32, 48", style = DsType.body, color = c.onSurface)
            Row(horizontalArrangement = Arrangement.spacedBy(DsSpace.sm), verticalAlignment = Alignment.Bottom) {
                for (s in listOf(DsSpace.xs, DsSpace.sm, DsSpace.md, DsSpace.lg, DsSpace.xl, DsSpace.xxl)) Box(Modifier.size(s).background(c.accent))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(DsSpace.md)) {
                for ((n, sh) in listOf("small 8" to DsShape.small, "medium 12" to DsShape.medium, "large 16" to DsShape.large, "full" to DsShape.full))
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Box(Modifier.size(44.dp).background(c.accentSoft, sh).border(1.dp, c.accent, sh))
                        Text(n, style = DsType.caption, color = c.onSurfaceMuted)
                    }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(DsSpace.lg)) {
                for (e in DsElevation.entries) Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(Modifier.size(56.dp).then(if (e.dp.value > 0) Modifier.dsShadow(e, DsShape.small) else Modifier).background(c.surfaceRaised, DsShape.small).border(1.dp, c.outline, DsShape.small))
                    Text("${e.name} ${e.dp.value.toInt()}", style = DsType.caption, color = c.onSurfaceMuted)
                }
            }
            Text("Motion: ${DsMotion.durations.joinToString(", ")} ms, ease out; 0 ms with reduced motion", style = DsType.caption, color = c.onSurfaceMuted)
        }
        Specimen("Icons", "One outline style, 24 dp box, 20 dp glyph, ${DsSize.ICON_STROKE} stroke. Each has a text name.") {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(DsSpace.xs), verticalArrangement = Arrangement.spacedBy(DsSpace.xs)) {
                for (icon in DsIcon.entries) Column(Modifier.width(72.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    DsIconImage(icon, c.onSurface)
                    Text(icon.label, style = DsType.caption, color = c.onSurfaceMuted, maxLines = 2, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                }
            }
        }
        Specimen("Button", "Primary is the one main action of a surface. 40 dp tall, 48 dp target.") {
            StateRow("Primary", noSelected) { DsButton("Save", {}, kind = DsButtonKind.Primary, shortcut = "Ctrl+S") }
            StateRow("Secondary", noSelected) { DsButton("Export", {}, icon = DsIcon.Export) }
            StateRow("Quiet", noSelected) { DsButton("Cancel", {}, kind = DsButtonKind.Quiet) }
            StateRow("Danger", noSelected) { DsButton("Delete", {}, kind = DsButtonKind.Danger, icon = DsIcon.Delete) }
        }
        Specimen("Icon button", "The icon's name is its accessible name and tooltip.") {
            StateRow("Undo (a toggle shows Selected)") { DsIconButton(DsIcon.Undo, {}, toggle = true, selected = false, shortcut = "Ctrl+Z") }
        }
        Specimen("Chip", "40 dp tall, 48 dp touch target. A selected chip shows a check.") {
            StateRow("Choice chip") { DsChip("Lined", selected = false, onClick = {}) }
            StateRow("Chip with a menu") { DsChip("Brushes", selected = false, onClick = {}, hasMenu = true, leadingIcon = DsIcon.Pen) }
        }
        Specimen("Colour swatch and width dot", "Named. 40 dp control, 48 dp target. The selected one has a ring and a check.") {
            StateRow("Pill (page pill, zoom chip)") { DsPill("Page 1 of 3", onClick = {}, hasMenu = true) }
            StateRow("Pill, icon only (Focus)") { DsPill("Focus mode", {}, text = null, icon = DsIcon.Visible) }
            StateRow("Compact chip (popover)") { DsChip("Fountain", selected = false, onClick = {}, compact = true) }
            StateRow("Colour dot (popover)") { DsColorSwatch(BrushCatalog.colors[1], selected = false, onClick = {}, dot = true) }
            StateRow("Swatch: Blue") { DsColorSwatch(BrushCatalog.colors[1], selected = false, onClick = {}) }
            StateRow("Swatch: Yellow (light colour)") { DsColorSwatch(BrushCatalog.colors[6], selected = false, onClick = {}) }
            StateRow("Width dot: 3.5") { DsWidthDot(3.5f, 22f, selected = false, onClick = {}) }
            var color by remember { mutableStateOf(0) }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(DsSpace.xs)) {
                BrushCatalog.colors.forEachIndexed { k, col -> DsColorSwatch(col, selected = color == k, onClick = { color = k }) }
            }
            var w by remember { mutableStateOf(3) }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(DsSpace.xs)) {
                BrushCatalog.widthChoices.forEachIndexed { k, v -> DsWidthDot(v, 22f, selected = w == k, onClick = { w = k }) }
            }
        }
        Specimen("Slider row", "Label, value, slider and a live preview of what the value does. The slider takes its hover, pressed and focus look from its thumb.") {
            var v by remember { mutableStateOf(3.5f) }
            StateRow("Width", listOf(DsState.Default, DsState.Disabled)) {
                DsSliderRow(
                    "Width", "${formatWidthLabel(v)} pt", v, { v = it }, valueRange = 0.8f..22f, modifier = Modifier.width(300.dp),
                    enabled = LocalForcedState.current != DsState.Disabled,
                ) {
                    Box(Modifier.size(width = 48.dp, height = (v / 2f).coerceIn(1f, 24f).dp).background(Ds.colors.onSurface, DsShape.full))
                }
            }
        }
        Specimen("Toggle row", "The whole row toggles. On has a check in the thumb.") {
            var on by remember { mutableStateOf(true) }
            StateRow("Dark paper", DsState.entries) { DsToggleRow("Dark paper", on, { on = it }, help = "Pages turn dark grey in dark mode.", modifier = Modifier.width(260.dp)) }
        }
        Specimen("Segmented control", "2 to 4 choices side by side. A selected segment shows a check.") {
            var s by remember { mutableStateOf(1) }
            StateRow("Theme", noSelected) { DsSegmented(listOf("System", "Light", "Dark"), s, { s = it }) }
        }
        Specimen("Menu", "Rows are 40 dp (48 dp targets). A disabled item can carry a hint instead of an empty-state dialog.") {
            StateRow("Menu item", DsState.entries) { DsMenuItem("Copy", {}, icon = DsIcon.Copy, shortcut = "Ctrl+C", checked = false, hint = if (LocalForcedState.current == DsState.Disabled) "Nothing selected" else null, modifier = Modifier.width(240.dp)) }
            DsMenuPanel {
                DsMenuItem("Paste", {}, icon = DsIcon.Paste, shortcut = "Ctrl+V")
                DsMenuItem("Insert pages from...", {}, icon = DsIcon.Pages, enabled = false, hint = "There is no other notebook yet")
                DsMenuItem("Show grid", {}, checked = true)
                DsMenuItem("Delete page", {}, icon = DsIcon.Delete, danger = true)
            }
        }
        Specimen("Popover and More options", "Title, up to 4 groups, then a collapsed More options group with a line of help.") {
            var width by remember { mutableStateOf(3.5f) }
            var smooth by remember { mutableStateOf(true) }
            DsPopover("Pen", onClose = {}) {
                @OptIn(ExperimentalLayoutApi::class)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(DsSpace.xs)) { for (k in 0 until 3) DsChip(listOf("Pen", "Fountain", "Ballpoint")[k], selected = k == 0, onClick = {}, compact = true) }
                DsSliderRow("Width", "${formatWidthLabel(width)} pt", width, { width = it }, valueRange = 0.8f..22f) {
                    Box(Modifier.size(width = 48.dp, height = (width / 2f).coerceIn(1f, 24f).dp).background(Ds.colors.onSurface, DsShape.full))
                }
                DsMoreOptions(help = "Smoothing, pressure and tip shape.", initiallyExpanded = true) {
                    DsToggleRow("Smooth handwriting", smooth, { smooth = it }, help = "Evens out small wobbles as you write.")
                }
            }
        }
        Specimen("Context bar", "4 to 6 icon buttons and a More actions menu. It appears near a selection.") {
            DsContextBar(
                listOf(
                    DsBarAction(DsIcon.Copy, shortcut = "Ctrl+C") {}, DsBarAction(DsIcon.Delete, shortcut = "Del") {},
                    DsBarAction(DsIcon.RotateLeft) {}, DsBarAction(DsIcon.FlipHorizontal) {}, DsBarAction(DsIcon.Palette) {},
                    DsBarAction(DsIcon.Convert) {}, DsBarAction(DsIcon.Export) {},
                ),
            )
        }
        Specimen("Sheet", "Compact: bottom sheet. Medium and expanded: side sheet. Same header and padding. This is the ${widthClass.label.lowercase()} form.") {
            Frame(if (widthClass == WidthClass.Compact) 340.dp else 300.dp) {
                Box(Modifier.fillMaxSize().padding(DsSpace.md)) { Text("Page behind the sheet", style = DsType.body, color = c.onSurfaceMuted) }
                DsSheet("Pages", widthClass, onClose = {}) {
                    DsToggleRow("Show thumbnails", true, {}, help = "Small previews of every page.")
                    DsSegmented(listOf("Lined", "Grid", "Plain"), 0, {})
                    DsButton("Add page", {}, icon = DsIcon.AddPage, kind = DsButtonKind.Primary)
                }
            }
        }
        Specimen("Dialog", "Only to confirm a destructive action, type one value, or show an error.") {
            DsDialogPanel("Delete notebook?", message = "Its 12 pages will be removed. You can undo for a few seconds.", actions = {
                DsButton("Cancel", {}, kind = DsButtonKind.Quiet); DsButton("Delete", {}, kind = DsButtonKind.Danger)
            })
        }
        Specimen("Tooltip", "Name, and the shortcut on Windows. On Android the name shows on long-press.") {
            Row(horizontalArrangement = Arrangement.spacedBy(DsSpace.md)) { DsTooltip("Undo", "Ctrl+Z"); DsTooltip("Pen") }
        }
        Specimen("Toast", "One line, optionally one action. Without an action it hides after 4 s.") {
            DsToast("Page deleted", actionLabel = "Undo", onAction = {})
            DsToast("Saved")
        }
        Specimen("Section header and empty state") {
            DsSectionHeader("Pages and paper", help = "New notebooks start with these.")
            DsEmptyState(DsIcon.Folder, "No notebooks yet", "Create one to start writing.", actionLabel = "New notebook", onAction = {})
        }
    }
}
