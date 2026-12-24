package app.anotelly.core.ui.design

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * How things come into view, everywhere the same: a short fade with a small slide of [from] below (or, negative, above) their place. Only the picture moves:
 * the thing can be used from the first moment, and the pen knows its final place. It leaves at once, so nothing is ever waited for. Runs again when [key]
 * changes; without any movement when the system asks for less motion.
 */
@Composable
fun Modifier.appear(from: Dp = 6.dp, key: Any? = Unit, ms: Int = DsMotion.STANDARD_MS): Modifier {
    val still = LocalReducedMotion.current; val t = remember(key) { Animatable(if (still) 1f else 0f) }
    LaunchedEffect(t) { if (t.value < 1f) t.animateTo(1f, tween(ms, easing = DsMotion.easeOut)) }
    return graphicsLayer { alpha = t.value }.drawWithContent { val rest = 1f - t.value; if (rest <= 0f || from.value == 0f) drawContent() else translate(top = from.toPx() * rest) { this@drawWithContent.drawContent() } }
}
