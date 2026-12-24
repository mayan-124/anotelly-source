package app.anotelly.core.ui.design

import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChipDefaults
import app.anotelly.core.ui.design.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * One pull of a highlighter from [left] to [right]: slanted ends and a hair of tilt. It means "you are here", or joins the days
 * of a streak, and nothing else (docs/features/visual-redesign.md).
 */
fun DrawScope.markerStroke(color: Color, left: Float = 0f, right: Float = size.width, top: Float = 0f, bottom: Float = size.height) {
    val round = 4.dp.toPx()
    val e = round / 2
    val slant = 5.dp.toPx().coerceAtMost((right - left) / 4)
    val tilt = 1.5.dp.toPx()
    val p = Path().apply {
        moveTo(left + slant + e, top + tilt + e)
        lineTo(right - e, top + e)
        lineTo(right - slant - e, bottom - tilt - e)
        lineTo(left + e, bottom - e)
        close()
    }
    drawPath(p, color)
    drawPath(p, color, style = Stroke(round, join = StrokeJoin.Round))
}

/** A place in a side list (a folder, a settings group). The one you are in lies on a highlighter stroke, in bold. */
@Composable
internal fun NavRow(
    label: String,
    icon: DsIcon?,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    /** The colour of the tile behind the icon. */
    tile: Color? = null,
    indent: Dp = 0.dp,
    shortcut: String? = null,
    /** False for a row that does something instead of taking you somewhere. */
    place: Boolean = true,
) {
    val c = Ds.colors
    val height = if (LocalFingerSized.current) DsSize.touch else DsSize.control
    DsTarget(
        name = label, onClick = onClick, modifier = modifier, selected = selected, select = if (place) DsSelect.Radio else DsSelect.None,
        role = if (place) Role.Tab else Role.Button, fillWidth = true, shape = DsShape.small, tooltip = shortcut != null, shortcut = shortcut,
        visualHeight = height, touchHeight = height,
        look = { i -> DsLook(if (i.selected) Color.Transparent else stateColor(Color.Transparent, c.onSurface, i)) },
    ) { i ->
        val fg = if (i.selected) c.onMarker else c.onSurface
        Row(
            Modifier.fillMaxWidth().padding(start = indent).heightIn(min = height - 6.dp).drawBehind { if (i.selected) markerStroke(c.marker) }.padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (icon != null) {
                if (tile == null) DsIconImage(icon, if (i.selected) fg else c.onSurfaceMuted, Modifier.size(DsSize.iconChrome))
                else androidx.compose.foundation.layout.Box(Modifier.size(26.dp).background(tile, RoundedCornerShape(8.dp)), contentAlignment = Alignment.Center) {
                    DsIconImage(icon, if (relativeLuminance(tile) > 0.36) Color(0xFF181D2F) else Color.White, Modifier.size(17.dp))
                }
            }
            Text(label, style = if (i.selected) DsType.bodyStrong else DsType.body, color = fg, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** The filled button of a dialog: the one thing it is for. */
@Composable
fun ConfirmButton(onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, content: @Composable () -> Unit) {
    val c = Ds.colors
    Button(
        onClick, modifier.heightIn(min = DsSize.control), enabled, shape = DsShape.small, contentPadding = ButtonDefaults.ContentPadding,
        colors = ButtonDefaults.buttonColors(containerColor = c.accent, contentColor = c.onAccent),
    ) { content() }
}

/** Material's filter chip in the app's style, for the option rows that use it: a pill, filled with the accent when on. */
@Composable
fun FilterChip(selected: Boolean, onClick: () -> Unit, label: @Composable () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    val c = Ds.colors
    androidx.compose.material3.FilterChip(
        selected, onClick, { androidx.compose.material3.ProvideTextStyle(if (selected) DsType.bodyStrong else DsType.body, label) }, modifier, enabled, shape = CircleShape,
        colors = FilterChipDefaults.filterChipColors(
            containerColor = c.surfaceSunken, labelColor = c.onSurface, selectedContainerColor = c.accent, selectedLabelColor = c.onAccent,
        ),
        border = null,
    )
}
