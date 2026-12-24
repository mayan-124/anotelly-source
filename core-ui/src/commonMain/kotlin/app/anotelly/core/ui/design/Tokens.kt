package app.anotelly.core.ui.design

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.tween
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Spacing: an 8 dp grid. [xs] (4 dp) is for tight pairs only. */
object DsSpace {
    val xs = 4.dp
    val sm = 8.dp
    val md = 16.dp
    val lg = 24.dp
    val xl = 32.dp
    val xxl = 48.dp
}

/** Sizes of controls and targets (docs/features/design-system.md 2.1). */
object DsSize {
    /** Visual height of a control used with a pen or mouse. */
    val control = 40.dp
    /** Touch target for a finger. */
    val touch = 48.dp
    val iconBox = 24.dp
    val iconGlyph = 20.dp
    /** Stroke of every icon, in a 24 unit box. */
    const val ICON_STROKE = 1.75f
    val focusStroke = 2.dp
    val focusGap = 2.dp
    /** The colour disc inside a 40 dp swatch. */
    val swatchDisc = 32.dp
    /** Smallest gap between two targets. */
    val targetGap = 4.dp

    val pillHeight = 36.dp
    /** Icons in the top bar and shelf. */
    val iconChrome = 20.dp
    /** Colour dot in the popover: a 24 dp disc inside a 30 dp ring cell (the selected one gets a 2 dp accent ring). */
    val popoverDot = 24.dp
    val popoverDotCell = 30.dp
    /** Width of a popover with the pen's eight dots and the plus dot in one row (mouse); a finger gets 48 dp cells. */
    val popoverWidth = 294.dp
    /** Slider: a 4 dp track and a round 20 dp thumb (the touch height stays 48 dp). */
    val sliderTrack = 4.dp
    val sliderThumb = 20.dp
    /** Finger sizes (Android, coarse pointer). */
    val fingerChip = 40.dp
}

/** Type: one scale and two weights (regular, semibold), the platform default font, no all-caps. Tight tracking only on the large sizes. */
object DsType {
    /** The name of the screen you are on. */
    val display = TextStyle(fontSize = 28.sp, lineHeight = 36.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.4).sp)
    val title = TextStyle(fontSize = 22.sp, lineHeight = 28.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.2).sp)
    val section = TextStyle(fontSize = 17.sp, lineHeight = 24.sp, fontWeight = FontWeight.SemiBold)
    val body = TextStyle(fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.Normal)
    val bodyStrong = body.copy(fontWeight = FontWeight.SemiBold)
    val caption = TextStyle(fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Normal)
    /** Names under tools and the smallest marks, where the room is fixed. */
    val tiny = TextStyle(fontSize = 11.sp, lineHeight = 14.sp, fontWeight = FontWeight.Normal)

    val all = listOf("Display" to display, "Title" to title, "Section" to section, "Body" to body, "Body strong" to bodyStrong, "Caption" to caption, "Tiny" to tiny)
    val sizesSp = all.map { it.second.fontSize.value }.distinct()
    val weights = all.map { it.second.fontWeight!!.weight }.distinct()
}

/** Shapes. Chips, swatches and switches are [full]. */
object DsShape {
    /** The shape of a shelf tool target. */
    val tool = RoundedCornerShape(12.dp)
    val small = RoundedCornerShape(10.dp)
    val medium = RoundedCornerShape(14.dp)
    /** Page pill, zoom chip and Focus eye (36 dp tall, so a full pill). */
    val pill = RoundedCornerShape(18.dp)
    val large = RoundedCornerShape(20.dp)
    val full = CircleShape
}

/** Elevation: three levels only. Nothing else casts a shadow. */
enum class DsElevation(val dp: Dp) {
    /** The page and the screen. */
    Canvas(0.dp),
    /** Floating bars, popovers, menus, tooltips, toasts. */
    Floating(4.dp),
    /** Sheets and dialogs. */
    Sheet(8.dp),
}

/** Motion: 100 to 200 ms, ease out. */
object DsMotion {
    const val FAST_MS = 100
    const val STANDARD_MS = 150
    const val SLOW_MS = 200
    val easeOut = CubicBezierEasing(0f, 0f, 0.2f, 1f)
    val durations = listOf(FAST_MS, STANDARD_MS, SLOW_MS)

    @Composable
    fun <T> spec(ms: Int = STANDARD_MS): FiniteAnimationSpec<T> =
        tween(if (LocalReducedMotion.current) 0 else ms, easing = easeOut)
}

/** True when the system asks for less motion; every animation then takes 0 ms. */
val LocalReducedMotion = staticCompositionLocalOf { false }

/** Material window size classes, applied to the window width on every platform. */
enum class WidthClass(val label: String, val minDp: Int) {
    Compact("Compact", 0), Medium("Medium", 600), Expanded("Expanded", 840);

    companion object {
        fun of(widthDp: Float): WidthClass = when {
            widthDp >= Expanded.minDp -> Expanded
            widthDp >= Medium.minDp -> Medium
            else -> Compact
        }
    }
}
