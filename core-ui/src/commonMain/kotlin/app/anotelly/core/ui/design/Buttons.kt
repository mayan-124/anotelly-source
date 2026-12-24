package app.anotelly.core.ui.design

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import app.anotelly.core.ui.design.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

enum class DsButtonKind { Primary, Secondary, Quiet, Danger }

private class ButtonColors(val look: DsLook, val content: Color)

@Composable
private fun buttonColors(kind: DsButtonKind, i: DsInteraction): ButtonColors {
    val c = Ds.colors
    if (!i.enabled) return ButtonColors(
        DsLook(if (kind == DsButtonKind.Quiet) Color.Transparent else c.onSurface.copy(alpha = 0.10f), if (kind == DsButtonKind.Secondary) c.outline else null),
        c.disabled(c.onSurface),
    )
    return when (kind) {
        DsButtonKind.Primary -> ButtonColors(DsLook(stateColor(c.accent, c.onAccent, i)), c.onAccent)
        DsButtonKind.Danger -> ButtonColors(DsLook(stateColor(c.danger, c.onDanger, i)), c.onDanger)
        DsButtonKind.Secondary -> ButtonColors(DsLook(stateColor(c.surfaceRaised, c.onSurface, i), c.outline), c.onSurface)
        DsButtonKind.Quiet -> ButtonColors(DsLook(stateColor(Color.Transparent, c.accent, i)), c.accent)
    }
}

/** A text button, 40 dp tall with a 48 dp touch target. Primary: one per surface. */
@Composable
fun DsButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    kind: DsButtonKind = DsButtonKind.Secondary,
    icon: DsIcon? = null,
    enabled: Boolean = true,
    shortcut: String? = null,
) {
    DsTarget(
        name = label, onClick = onClick, modifier = modifier, enabled = enabled, shortcut = shortcut, tooltip = shortcut != null,
        look = { buttonColors(kind, it).look },
    ) { i ->
        val fg = buttonColors(kind, i).content
        Row(Modifier.padding(horizontal = DsSpace.md), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(DsSpace.sm)) {
            if (icon != null) DsIconImage(icon, fg)
            Text(label, style = DsType.bodyStrong, color = fg, maxLines = 1)
        }
    }
}

/** A 40 dp square icon button. The icon's label is its name unless [name] is given. */
@Composable
fun DsIconButton(
    icon: DsIcon,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    name: String = icon.label,
    selected: Boolean = false,
    toggle: Boolean = false,
    enabled: Boolean = true,
    shortcut: String? = null,
    onLongClick: (() -> Unit)? = null,
    /** The glyph size inside the 40 dp control: 24 dp by default, [DsSize.iconChrome] (20 dp) in the top bar. */
    iconSize: Dp = DsSize.iconBox,
    /** The shape of the hover and selected layer. */
    shape: Shape = DsShape.small,
) {
    val c = Ds.colors
    DsTarget(
        name = name, onClick = onClick, modifier = modifier, enabled = enabled, selected = selected, shape = shape,
        select = if (toggle) DsSelect.Toggle else DsSelect.None, shortcut = shortcut, onLongClick = onLongClick,
        look = { i ->
            when {
                !i.enabled -> DsLook(Color.Transparent)
                i.selected -> DsLook(stateColor(c.accentSoft, c.onAccentSoft, i))
                else -> DsLook(stateColor(Color.Transparent, c.onSurface, i))
            }
        },
    ) { i ->
        val fg = when { !i.enabled -> c.disabled(c.onSurface); i.selected -> c.onAccentSoft; else -> c.onSurface }
        DsIconImage(icon, fg, Modifier.size(iconSize), solid = selected)
    }
}

/**
 * The small filled triangle in the corner of a tool that has a popover. It is a button of its own (16 dp, inside the
 * tool's button); tapping the selected tool and long-press open the same popover.
 */
@Composable
internal fun CornerMark(name: String, color: Color, enabled: Boolean, onClick: (() -> Unit)?, modifier: Modifier, markSize: Dp = 16.dp) {
    Box(
        modifier.size(markSize)
            .clip(DsShape.tool)
            .then(if (onClick == null) Modifier else Modifier.clickable(enabled = enabled, role = Role.Button, onClick = onClick).semantics { contentDescription = Words.say(name) })
            .drawBehind {
                val s = 6.dp.toPx(); val inset = 3.dp.toPx()
                val right = size.width - inset; val bottom = size.height - inset
                val p = Path().apply { moveTo(right, bottom - s); lineTo(right, bottom); lineTo(right - s, bottom); close() }
                drawPath(p, if (enabled) color else color.copy(alpha = 0.38f))
            },
    )
}
