package app.anotelly.core.ui.design

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import app.anotelly.core.ui.design.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp

/** A section title with a thin rule under it. Read as a heading by screen readers. */
@Composable
fun DsSectionHeader(title: String, modifier: Modifier = Modifier, help: String? = null) {
    val c = Ds.colors
    Column(modifier.fillMaxWidth().padding(top = DsSpace.sm)) {
        var open by remember(help) { mutableStateOf(false) }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, style = DsType.section, color = c.onSurface, modifier = Modifier.weight(1f, fill = false).semantics { heading() })
            if (help != null) InfoMark(open) { open = !open }
        }
        if (help != null && open) Text(help, style = DsType.caption, color = c.onSurfaceMuted)
        Box(Modifier.padding(top = DsSpace.xs).fillMaxWidth().height(1.dp).background(c.outline))
    }
}

/**
 * The collapsible "More options" group. Collapsed by default; one line of [help] sits under the
 * header so a beginner knows what is inside. State survives recomposition.
 */
@Composable
fun DsMoreOptions(
    modifier: Modifier = Modifier,
    title: String = "More options",
    help: String? = null,
    initiallyExpanded: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    var open by rememberSaveable { mutableStateOf(initiallyExpanded) }
    val c = Ds.colors
    Column(modifier.fillMaxWidth()) {
        DsTarget(
            name = if (open) "Hide $title" else "Show $title", onClick = { open = !open }, enabled = true, selected = open,
            select = DsSelect.Toggle, role = Role.Button, tooltip = false, fillWidth = true, shape = DsShape.small,
            look = { i -> DsLook(stateColor(Color.Transparent, c.onSurface, i)) },
        ) { i ->
            Row(Modifier.fillMaxWidth().padding(horizontal = DsSpace.sm), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(DsSpace.sm)) {
                Column(Modifier.weight(1f)) {
                    Text(title, style = DsType.bodyStrong, color = c.onSurface)
                    if (help != null) Text(help, style = DsType.caption, color = c.onSurfaceMuted)
                }
                DsIconImage(if (i.selected) DsIcon.ChevronUp else DsIcon.ChevronDown, c.onSurface)
            }
        }
        AnimatedVisibility(open, enter = expandVertically(DsMotion.spec(DsMotion.STANDARD_MS)) + fadeIn(DsMotion.spec(DsMotion.STANDARD_MS)), exit = shrinkVertically(DsMotion.spec(DsMotion.STANDARD_MS)) + fadeOut(DsMotion.spec(DsMotion.STANDARD_MS))) {
            Column(Modifier.padding(top = DsSpace.sm, start = DsSpace.sm), verticalArrangement = Arrangement.spacedBy(DsSpace.sm + 4.dp), content = content)
        }
    }
}

/** Shown where a list or page has nothing yet: an icon, a title, one line, and optionally one action. */
@Composable
fun DsEmptyState(
    icon: DsIcon,
    title: String,
    message: String,
    modifier: Modifier = Modifier,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
) {
    val c = Ds.colors
    Column(
        modifier.fillMaxWidth().padding(DsSpace.lg),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(DsSpace.sm),
    ) {
        Box(Modifier.size(64.dp).background(c.surfaceSunken, DsShape.full), contentAlignment = Alignment.Center) {
            DsIconImage(icon, c.onSurfaceMuted, Modifier.size(32.dp))
        }
        Text(title, style = DsType.section, color = c.onSurface, textAlign = TextAlign.Center)
        Text(message, style = DsType.body, color = c.onSurfaceMuted, textAlign = TextAlign.Center)
        if (actionLabel != null && onAction != null) DsButton(actionLabel, onAction, kind = DsButtonKind.Primary)
    }
}
