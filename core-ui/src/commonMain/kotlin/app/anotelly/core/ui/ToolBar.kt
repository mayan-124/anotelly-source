package app.anotelly.core.ui



import androidx.compose.foundation.background

import androidx.compose.foundation.border

import androidx.compose.foundation.clickable



import androidx.compose.foundation.layout.Box


import androidx.compose.foundation.layout.Spacer


import androidx.compose.foundation.layout.height

import androidx.compose.foundation.layout.padding

import androidx.compose.foundation.layout.size

import androidx.compose.foundation.layout.width



import androidx.compose.foundation.shape.CircleShape


import androidx.compose.material3.MaterialTheme


import androidx.compose.material3.VerticalDivider

import androidx.compose.runtime.Composable


import androidx.compose.ui.Modifier

import androidx.compose.ui.graphics.Color

import androidx.compose.ui.unit.dp



import androidx.compose.runtime.getValue



import androidx.compose.runtime.setValue







/** Second row of the writing screen: tool, pen type, favourites, colour, width, opacity, eraser mode. */

/** A saved pen: a dot in its colour and width, with its type's name. Long list: × removes it. */

@Composable
internal fun Divider() {

    Spacer(Modifier.width(2.dp))

    VerticalDivider(Modifier.height(24.dp))

    Spacer(Modifier.width(2.dp))

}



@Composable
internal fun Swatch(argb: Int, selected: Boolean, alpha: Float = 1f, size: Int = 30, onClick: () -> Unit) {

    val ring = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant

    Box(

        Modifier

            .size(size.dp)

            .border(if (selected) 3.dp else 1.dp, ring, CircleShape)

            .padding(4.dp)

            .background(Color(argb).copy(alpha = alpha), CircleShape)

            .clickable(onClick = onClick),

    )

}



/** Width choice drawn as a dot sized relative to [maxWidth]. */

/**

 * One Beautify button for the pen and highlighter. Its menu holds the two options (smooth

 * handwriting; snap shapes when the pen rests at the end of a stroke) and the rest time. The

 * button shows as on while either option is on. Choices are saved in settings.

 */

/** 450 → "0.45 s", 1000 → "1 s". */

fun formatSeconds(ms: Int): String {

    val whole = ms / 1000

    val frac = ms % 1000

    if (frac == 0) return "$whole s"

    return "$whole." + frac.toString().padStart(3, '0').trimEnd('0') + " s"

}



/**

 * Textured (stamp) brushes, one chip with a menu so the pen row stays short: the chip shows the

 * brush in use; the menu lists every brush with its selected preset.

 */
