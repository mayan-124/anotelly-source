package app.anotelly.core.ui.design

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * The colour themes. Chosen by the debug setting `ui.designTheme`. There is one, Neutral (UI-2c replaced Calm blue and
 * Warm paper); to add another, add an entry here, a pair of palettes below and a branch in [dsColors]. Saved ids of the
 * removed themes fall back to the default.
 */
enum class DesignTheme(val id: String, val label: String) {
    Neutral("neutral", "Neutral");

    companion object {
        val Default = Neutral
        fun fromId(id: String?) = entries.firstOrNull { it.id == id } ?: Default
    }
}

/**
 * Colour roles. The same roles in every theme and mode: neutral surfaces, one accent, one danger
 * colour. Ink colours never reuse the accent.
 */
@Immutable
class DsColors(
    val background: Color,
    val surface: Color,
    /** Popovers, sheets, dialogs, menus. */
    val surfaceRaised: Color,
    /** Inputs, tracks, the segmented control background. */
    val surfaceSunken: Color,
    /** Dividers (decorative). */
    val outline: Color,
    /** Control borders and the edge of unselected controls: at least 3:1. */
    val outlineStrong: Color,
    val onSurface: Color,
    val onSurfaceMuted: Color,
    val accent: Color,
    val onAccent: Color,
    val accentSoft: Color,
    val onAccentSoft: Color,
    val danger: Color,
    val onDanger: Color,
    val dangerSoft: Color,
    val onDangerSoft: Color,
    val focusRing: Color,
    val scrim: Color,
    val inverseSurface: Color,
    val onInverseSurface: Color,
    val dark: Boolean,
    /** The highlighter stroke behind the place you are in (docs/features/visual-redesign.md). */
    val marker: Color = Color(0xFFFFE477),
    val onMarker: Color = Color(0xFF1F2328),
) {
    /** The same colours further apart, for eyes that need it: words in black or white, clear edges, 7:1 for all text. */
    fun strengthened(): DsColors {
        val far = if (dark) Color.White else Color.Black
        fun away(c: Color, on: List<Color>, min: Double): Color { var k = 0f; var out = c; while (k < 1f && on.any { contrastRatio(out, it) < min }) { k += .05f; out = androidx.compose.ui.graphics.lerp(c, far, k) }; return out }
        // A ground too near the middle for black or white words moves the other way first.
        val near = if (dark) Color.Black else Color.White
        fun ground(g: Color): Color { var k = 0f; var out = g; while (k < 1f && contrastRatio(far, out) < 12.5) { k += .05f; out = androidx.compose.ui.graphics.lerp(g, near, k) }; return out }
        val background = ground(background); val surface = ground(surface); val surfaceRaised = ground(surfaceRaised); val surfaceSunken = ground(surfaceSunken); val accentSoft = ground(accentSoft); val dangerSoft = ground(dangerSoft)
        val grounds = listOf(background, surface, surfaceRaised, surfaceSunken); val strongAccent = away(accent, grounds, 7.0); val strongDanger = away(danger, grounds, 7.0)
        fun on(c: Color, was: Color) = if (contrastRatio(was, c) >= 7) was else if (contrastRatio(Color.White, c) > contrastRatio(Color.Black, c)) Color.White else Color.Black
        return DsColors(
            background, surface, surfaceRaised, surfaceSunken, outline = away(outline, grounds, 3.0), outlineStrong = away(outlineStrong, grounds, 5.0), onSurface = away(onSurface, grounds, 12.0), onSurfaceMuted = away(onSurfaceMuted, grounds, 7.0),
            accent = strongAccent, onAccent = on(strongAccent, onAccent), accentSoft = accentSoft, onAccentSoft = away(onAccentSoft, listOf(accentSoft), 7.0), danger = strongDanger, onDanger = on(strongDanger, onDanger), dangerSoft = dangerSoft, onDangerSoft = away(onDangerSoft, listOf(dangerSoft), 7.0),
            focusRing = strongAccent, scrim = scrim, inverseSurface = inverseSurface, onInverseSurface = on(inverseSurface, onInverseSurface), dark = dark, marker = marker, onMarker = on(marker, onMarker),
        )
    }

    /** Disabled content: the content colour at 38 % (exempt from contrast). */
    fun disabled(content: Color) = content.copy(alpha = 0.38f)

    /** (name, foreground, background, minimum ratio) pairs that must pass WCAG AA. */
    fun contrastPairs(): List<ContrastPair> {
        val grounds = listOf("background" to background, "surface" to surface, "raised" to surfaceRaised, "sunken" to surfaceSunken)
        return buildList {
            for ((n, g) in grounds) {
                add(ContrastPair("onSurface on $n", onSurface, g, 4.5))
                add(ContrastPair("muted on $n", onSurfaceMuted, g, 4.5))
                add(ContrastPair("outlineStrong on $n", outlineStrong, g, 3.0))
                add(ContrastPair("accent on $n", accent, g, 4.5))
                add(ContrastPair("focusRing on $n", focusRing, g, 3.0))
            }
            for ((n, g) in grounds.filter { it.first != "sunken" && it.first != "background" }) add(ContrastPair("danger on $n", danger, g, 4.5))
            add(ContrastPair("onAccent on accent", onAccent, accent, 4.5))
            add(ContrastPair("onAccentSoft on accentSoft", onAccentSoft, accentSoft, 4.5))
            add(ContrastPair("onDanger on danger", onDanger, danger, 4.5))
            add(ContrastPair("onDangerSoft on dangerSoft", onDangerSoft, dangerSoft, 4.5))
            add(ContrastPair("onMarker on marker", onMarker, marker, 4.5))
            add(ContrastPair("onInverse on inverse", onInverseSurface, inverseSurface, 4.5))
            add(ContrastPair("accent border on accentSoft", accent, accentSoft, 3.0))
        }
    }
}

data class ContrastPair(val name: String, val fg: Color, val bg: Color, val min: Double) {
    val ratio get() = contrastRatio(fg, bg)
}

private fun c(argb: Long) = Color(argb or 0xFF000000L)

// Neutral greys, one blue accent. Light: canvas E8E9EC, chrome white, hairline DCDEE3. Dark: canvas 1A1C20, chrome 25282D, hairline 363A41.
private val neutralLight = DsColors(
    background = c(0xE8E9EC), surface = c(0xFFFFFF), surfaceRaised = c(0xFFFFFF), surfaceSunken = c(0xF1F2F4),
    outline = c(0xDCDEE3), outlineStrong = c(0x7A808A),
    onSurface = c(0x1F2328), onSurfaceMuted = c(0x5B616B),
    accent = c(0x3A5BD9), onAccent = c(0xFFFFFF), accentSoft = c(0xE3E9FB), onAccentSoft = c(0x3A5BD9),
    danger = c(0xB3261E), onDanger = c(0xFFFFFF), dangerSoft = c(0xFBE3E1), onDangerSoft = c(0x7A1812),
    focusRing = c(0x3A5BD9), scrim = Color(0x52000000), inverseSurface = c(0x2A2D33), onInverseSurface = c(0xF3F4F6), dark = false,
)

private val neutralDark = DsColors(
    background = c(0x1A1C20), surface = c(0x25282D), surfaceRaised = c(0x25282D), surfaceSunken = c(0x1F2125),
    outline = c(0x363A41), outlineStrong = c(0x80868F),
    onSurface = c(0xECEDEF), onSurfaceMuted = c(0xA6ABB3),
    accent = c(0x8CB0FF), onAccent = c(0x0F1B3D), accentSoft = c(0x2C3B5C), onAccentSoft = c(0x8CB0FF),
    danger = c(0xF28B82), onDanger = c(0x3B0B08), dangerSoft = c(0x4A1F1C), onDangerSoft = c(0xFAD2CE),
    focusRing = c(0x8CB0FF), scrim = Color(0x99000000), inverseSurface = c(0xECEDEF), onInverseSurface = c(0x1F2328), dark = true,
)

fun dsColors(theme: DesignTheme, dark: Boolean): DsColors = when (theme) {
    DesignTheme.Neutral -> if (dark) neutralDark else neutralLight
}

val LocalDsColors = staticCompositionLocalOf { neutralLight }

/** WCAG 2 relative luminance of an sRGB colour (alpha ignored). */
fun relativeLuminance(c: Color): Double {
    fun lin(v: Float): Double { val d = v.toDouble(); return if (d <= 0.03928) d / 12.92 else ((d + 0.055) / 1.055).pow(2.4) }
    return 0.2126 * lin(c.red) + 0.7152 * lin(c.green) + 0.0722 * lin(c.blue)
}

/** WCAG 2 contrast ratio, 1 to 21. */
fun contrastRatio(a: Color, b: Color): Double {
    val la = relativeLuminance(a); val lb = relativeLuminance(b)
    return (maxOf(la, lb) + 0.05) / (minOf(la, lb) + 0.05)
}

/** Distance of two colours in RGB (0 to 441). */
fun rgbDistance(a: Color, b: Color): Double {
    val dr = (a.red - b.red) * 255.0; val dg = (a.green - b.green) * 255.0; val db = (a.blue - b.blue) * 255.0
    return sqrt(dr * dr + dg * dg + db * db)
}

/** Names for pen colours, so a swatch can be announced. */
object ColorNames {
    private val named = listOf(
        "Black" to 0xFF1A1A1A, "Dark grey" to 0xFF555555, "Grey" to 0xFF9E9E9E, "White" to 0xFFFFFFFF,
        "Red" to 0xFFD32F2F, "Pink" to 0xFFF06292, "Magenta" to 0xFFD81B60, "Orange" to 0xFFEF6C00, "Brown" to 0xFF6D4C41,
        "Yellow" to 0xFFFFEB3B, "Lime" to 0xFFC0CA33, "Green" to 0xFF2E7D32, "Teal" to 0xFF00897B,
        "Light blue" to 0xFF80DEEA, "Blue" to 0xFF1E4FD8, "Navy" to 0xFF1A237E, "Purple" to 0xFF7B1FA2, "Lavender" to 0xFFB39DDB,
    )

    /** The nearest named colour to [argb]. */
    fun nameOf(argb: Int): String {
        val c = Color(argb)
        return named.minBy { rgbDistance(c, Color(it.second)) }.first
    }
}
