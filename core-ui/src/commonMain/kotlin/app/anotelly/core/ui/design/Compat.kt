package app.anotelly.core.ui.design

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.material3.LocalContentColor
import app.anotelly.core.ui.design.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/**
 * A label for the screens that still use Material controls: text with an optional icon before
 * and after it, in the surrounding content colour. It replaces typed glyphs (`▾ ‹ ⚙ ★`). The
 * icons are decorative, so the control's accessible name is the text alone.
 */
@Composable
fun DsLabel(text: String, modifier: Modifier = Modifier, leading: DsIcon? = null, trailing: DsIcon? = null) {
    val tint = LocalContentColor.current
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(DsSpace.xs)) {
        if (leading != null) DsIconImage(leading, tint, Modifier.size(DsSize.iconGlyph))
        Text(text, maxLines = 1)
        if (trailing != null) DsIconImage(trailing, tint, Modifier.size(DsSize.iconGlyph))
    }
}

/** An icon alone in a Material button, in the content colour, with [description] as its name. */
@Composable
fun DsGlyph(icon: DsIcon, description: String = icon.label, modifier: Modifier = Modifier) {
    DsIconImage(icon, LocalContentColor.current, modifier, description = description)
}
