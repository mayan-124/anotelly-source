package app.anotelly.core.ui

import app.anotelly.core.ui.design.FilterChip
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import app.anotelly.core.ui.design.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.anotelly.core.model.LengthUnit
import app.anotelly.core.model.PageSize
import app.anotelly.core.model.PageSizes

/**
 * Picks a page size: a preset (A3 … Slide), portrait or landscape, or a custom width and height
 * in mm, cm, inches or points. [onSelect] gets every valid change at once.
 */
@Composable
fun PageSizePicker(selected: PageSize, onSelect: (PageSize) -> Unit) {
    val match = PageSizes.match(selected)
    var customOpen by remember { mutableStateOf(match == null) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
            for (p in PageSizes.presets) {
                val landscape = match?.second == true
                FilterChip(match?.first == p && !customOpen, { customOpen = false; onSelect(p.size(landscape)) }, label = { Text(p.label) })
            }
            FilterChip(customOpen || match == null, { customOpen = true }, label = { Text("Custom") })
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val land = PageSizes.isLandscape(selected)
            FilterChip(!land, { if (land) onSelect(PageSizes.rotated(selected)) }, label = { Text("Portrait") })
            FilterChip(land, { if (!land) onSelect(PageSizes.rotated(selected)) }, label = { Text("Landscape") })
            Text(PageSizes.describe(selected), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (customOpen || match == null) CustomSizeFields(selected, onSelect)
    }
}

@Composable
private fun CustomSizeFields(selected: PageSize, onSelect: (PageSize) -> Unit) {
    var unit by remember { mutableStateOf(LengthUnit.Mm) }
    fun show(pt: Float) = LengthUnit.entries.first { it == unit }.fromPoints(pt).let { v ->
        (kotlin.math.round(v * 100f) / 100f).let { if (it == it.toInt().toFloat()) it.toInt().toString() else it.toString() }
    }
    var w by remember(unit) { mutableStateOf(show(selected.width)) }
    var h by remember(unit) { mutableStateOf(show(selected.height)) }
    fun push(nw: String, nh: String) { PageSizes.custom(nw, nh, unit)?.let(onSelect) }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(w, { w = it; push(it, h) }, label = { Text("Width") }, singleLine = true, modifier = Modifier.leavesWithKeyboard().width(110.dp))
        OutlinedTextField(h, { h = it; push(w, it) }, label = { Text("Height") }, singleLine = true, modifier = Modifier.leavesWithKeyboard().width(110.dp))
    }
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        for (u in LengthUnit.entries) FilterChip(unit == u, { unit = u }, label = { Text(u.label) })
    }
    Text(
        "From 20 mm to 1.5 m a side.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

/** Settings → Pages and zoom: double tap, animation, fling, remembered view, size changes. */
@Composable
fun PagesZoomSettingsSection(app: AppState) {
    val s = app.settings
    val z = s.zoom
    Label("Double tap")
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
        for (a in DoubleTapAction.entries) FilterChip(z.doubleTap == a, { s.updateZoom(z.copy(doubleTap = a)) }, label = { Text(a.label) })
    }
    Text(z.doubleTap.detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    if (z.doubleTap == DoubleTapAction.FitWidthOrLevel) {
        Label("Double-tap zoom level")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (l in ZoomSettings.LEVELS) FilterChip(z.level == l, { s.updateZoom(z.copy(level = l)) }, label = { Text("$l%") })
        }
    }
    SwitchRow("Animate zoom and page jumps", "Zoom, fit buttons and page jumps glide instead of jumping.", z.animate) { s.updateZoom(z.copy(animate = it)) }
    SwitchRow("Fling", "After a quick pan the page keeps gliding and slows down. Touch the page to stop it.", z.fling) { s.updateZoom(z.copy(fling = it)) }
    SwitchRow("Remember zoom for each notebook", "A notebook opens at the zoom and place where you left it.", z.remember) { s.updateZoom(z.copy(remember = it)) }
    SwitchRow(
        "Scale writing when a page changes size",
        "The starting choice in the page size dialog. Off: the writing stays where it is.",
        z.scaleOnResize,
    ) { s.updateZoom(z.copy(scaleOnResize = it)) }
}
