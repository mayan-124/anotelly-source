package app.anotelly.core.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.dp
import app.anotelly.core.ui.design.DsColors

/**
 * Every colour and corner of the Desk layout (docs/features/visual-redesign.md), light and dark. The top bar, shelf, chips, tabs, trays, popovers and the canvas all read these, so the
 * shell looks like one object. Icons use the design system's one stroke weight and shadows its one soft shadow.
 */
class DeskTokens(
    val desk: Color,
    val deskGlow: Color,
    // Paper.
    val paper: Color,
    val rule: Color,
    val dot: Color,
    val margin: Color,
    val sheetMiddle: Color,
    val sheetBottom: Color,
    val sheetEdge: Color,
    // The shelf, its buttons and the well the tools stand in.
    val shelf: ShelfColors,
    /** The disc of a top bar button, on the desk. */
    val barDisc: Color,
    /** The colours of chips, popovers, menus, sheets and dialogs. */
    val colors: DsColors,
    /** The deep bands that frame the app: the sidebar, the library's top on a phone and the writing screen's top bar. */
    val band: DsColors,
    val tabs: List<Color>,
    val onTab: Color,
)

/** The shelf's own colours: the panels' white by day, a grey lifted off the desk at night. */
class ShelfColors(
    val shelf: Color,
    val line: Color,
    val button: Color,
    val well: Color,
    val colors: DsColors,
)

/** One corner radius scale; buttons and chips are fully round. */
object DeskRadius {
    /** Paper, the sheets under it and the bookmark tabs. */
    val paper = 4.dp
    /** Popovers, menus, the well in the shelf. */
    val panel = 14.dp
    /** The shelf. */
    val shelf = 18.dp
}

private fun c(rgb: Long) = Color(0xFF000000L or rgb)

/** A colour theme of the whole app (docs/features/visual-redesign.md). Each has a light and a night side. */
enum class DeskTheme(val id: String, val label: String) {
    // The ids are saved in settings, so they stay when a name changes.
    Desk("desk", "Ink"), Slate("slate", "Slate"), Forest("forest", "Forest"), Rose("rose", "Rose"), Indigo("indigo", "Violet"), Mono("mono", "Mono"), Linen("linen", "Linen");

    val light: DeskTokens by lazy { themed(this, night = false) }
    val night: DeskTokens by lazy { themed(this, night = true) }
    internal val lightStrong: DeskTokens by lazy { light.strengthened() }
    internal val nightStrong: DeskTokens by lazy { night.strengthened() }

    companion object {
        fun fromId(id: String?) = entries.firstOrNull { it.id == id } ?: Desk

        /** The theme in use. State, so everything that draws with [deskTokens] follows a change at once. */
        var current by androidx.compose.runtime.mutableStateOf(Desk)

        /** More contrast is asked for, by the user or the system. */
        var strong by androidx.compose.runtime.mutableStateOf(false)
    }
}

/** The default theme's two sides. */
val deskLight: DeskTokens get() = DeskTheme.Desk.light
val deskNight: DeskTokens get() = DeskTheme.Desk.night

private class Accent(val accent: Long, val on: Long, val soft: Long, val onSoft: Long, val marker: Long, val onMarker: Long)

/** The greys of one side of a theme, from the desk behind the page to the ink of the words. */
private class Greys(val ground: Long, val surface: Long, val raised: Long, val sunken: Long, val line: Long, val strong: Long, val ink: Long, val muted: Long)

private class Palette(val day: Greys, val dayAccent: Accent, val night: Greys, val nightAccent: Accent, val tabs: List<Long>)

private val palettes = mapOf(
    DeskTheme.Desk to Palette(
        Greys(0xDEE5F8, 0xFFFFFF, 0xFFFFFF, 0xF3F5F9, 0xDCE0EA, 0x6E7588, 0x181D2F, 0x525A70),
        Accent(0x2F3E9E, 0xFFFFFF, 0xE6EAFB, 0x26337F, 0xFFE477, 0x181D2F),
        Greys(0x10121A, 0x191C27, 0x222634, 0x141721, 0x343A4C, 0x8A90A3, 0xECEEF5, 0xAAB0C1),
        Accent(0xAEBBFF, 0x121A45, 0x2C3560, 0xCDD5FF, 0x5C5015, 0xFFF3BF), listOf(0x2F3E9E, 0xA94C2A, 0x1E6F6A),
    ),
    DeskTheme.Slate to Palette(
        Greys(0xD8E5F0, 0xFFFFFF, 0xFFFFFF, 0xF2F5F8, 0xD8DEE6, 0x66707D, 0x171D24, 0x4F5A66),
        Accent(0x23608F, 0xFFFFFF, 0xE0EDF8, 0x17466B, 0xBFE4FF, 0x171D24),
        Greys(0x10141A, 0x181D24, 0x212831, 0x13181E, 0x333D49, 0x87919D, 0xEBEEF2, 0xA8B1BB),
        Accent(0x8FC2EF, 0x07263F, 0x1F3B55, 0xB4D8F7, 0x1F4C6B, 0xDDF1FF), listOf(0x23608F, 0x7A4B93, 0x8A5A12),
    ),
    DeskTheme.Forest to Palette(
        Greys(0xDBEBD9, 0xFFFFFF, 0xFFFFFF, 0xF2F6F0, 0xD6DED2, 0x627060, 0x182019, 0x4C594A),
        Accent(0x2A6B3C, 0xFFFFFF, 0xDFF1E1, 0x1B4D2A, 0xCDF3A9, 0x182019),
        Greys(0x101510, 0x181E18, 0x212821, 0x131813, 0x354036, 0x879385, 0xEBF0EA, 0xA9B4A7),
        Accent(0x97D39F, 0x0A2C12, 0x22432A, 0xB6E6BC, 0x3B5A1E, 0xE6FAD2), listOf(0x2A6B3C, 0x8A5A12, 0x2F4A8A),
    ),
    DeskTheme.Rose to Palette(
        Greys(0xF6DEE5, 0xFFFFFF, 0xFFFFFF, 0xFAF3F5, 0xE8D9DD, 0x7B666C, 0x28191E, 0x5E4A50),
        Accent(0xA03358, 0xFFFFFF, 0xFBE3EA, 0x76223F, 0xFFCBDD, 0x28191E),
        Greys(0x181214, 0x22191C, 0x2C2225, 0x1C1518, 0x47373C, 0x9B878D, 0xF3EBED, 0xBBAAAF),
        Accent(0xF2A6BB, 0x47091F, 0x552A38, 0xFAC6D4, 0x6B2A42, 0xFFE3EC), listOf(0xA03358, 0x2F4A8A, 0x1E6F6A),
    ),
    DeskTheme.Indigo to Palette(
        Greys(0xE3DDF7, 0xFFFFFF, 0xFFFFFF, 0xF5F4FB, 0xDEDBEB, 0x6F6A85, 0x1E1A2E, 0x534E68),
        Accent(0x5A43B8, 0xFFFFFF, 0xE9E4FB, 0x412F8C, 0xE0CFFF, 0x1E1A2E),
        Greys(0x13111B, 0x1C1927, 0x262235, 0x17141F, 0x3D374F, 0x918BA6, 0xEEECF5, 0xB0AAC2),
        Accent(0xC4B6FA, 0x20104F, 0x3B3166, 0xDBD1FD, 0x4B3678, 0xEFE6FF), listOf(0x5A43B8, 0x9A3454, 0x1E6F6A),
    ),
    DeskTheme.Mono to Palette(
        Greys(0xE9E9E8, 0xFFFFFF, 0xFFFFFF, 0xF4F4F3, 0xDCDCDA, 0x6C6C6A, 0x1A1A1A, 0x4E4E4C),
        Accent(0x262626, 0xFFFFFF, 0xE6E6E4, 0x1A1A1A, 0xFFF07A, 0x1A1A1A),
        Greys(0x121212, 0x1C1C1C, 0x262626, 0x171717, 0x3A3A3A, 0x8E8E8E, 0xEEEEEE, 0xB0B0B0),
        Accent(0xEDEDEB, 0x1A1A1A, 0x444442, 0xF4F4F2, 0x5C5618, 0xFFF9C9), listOf(0x2E2E2E, 0x5B5B59, 0x44607A),
    ),
    DeskTheme.Linen to Palette(
        Greys(0xE3DCCD, 0xFFFDF8, 0xFFFDF8, 0xF6F1E6, 0xDBD2BF, 0x6E685B, 0x1F2328, 0x4E4A40),
        Accent(0x17605B, 0xFFFFFF, 0xE1F0EC, 0x0F4D49, 0xFFDFA3, 0x1F2328),
        Greys(0x171512, 0x211E19, 0x2A2620, 0x1A1815, 0x3F392F, 0x958E80, 0xECEAE4, 0xB3ADA0),
        Accent(0x7FD1C8, 0x06302D, 0x1F4441, 0x9FE0D8, 0x5E4617, 0xFFEFCF), listOf(0x1E6F6A, 0xA94C2A, 0x8A5A12),
    ),
)

private fun colours(g: Greys, a: Accent, dark: Boolean, background: Long = g.ground, surface: Long = g.surface) = DsColors(
    background = c(background), surface = c(surface), surfaceRaised = c(g.raised), surfaceSunken = c(g.sunken),
    outline = c(g.line), outlineStrong = c(g.strong), onSurface = c(g.ink), onSurfaceMuted = c(g.muted),
    accent = c(a.accent), onAccent = c(a.on), accentSoft = c(a.soft), onAccentSoft = c(a.onSoft),
    danger = c(if (dark) 0xF28B82 else 0xB3261E), onDanger = c(if (dark) 0x3B0B08 else 0xFFFFFF),
    dangerSoft = c(if (dark) 0x4A1F1C else 0xFBE3E1), onDangerSoft = c(if (dark) 0xFAD2CE else 0x7A1812),
    focusRing = c(a.accent), scrim = Color(if (dark) 0x99000000 else 0x52000000),
    inverseSurface = c(if (dark) g.ink else 0x23283A), onInverseSurface = c(if (dark) 0x1A1D27 else 0xF7F8FB), dark = dark,
    marker = c(a.marker), onMarker = c(a.onMarker),
)

/** White words and a marker-coloured button on the theme's deepest ink. */
private fun bandColours(theme: DeskTheme, a: Accent, night: Boolean): DsColors {
    // At night the band is the day's ink, darker still, so the frame keeps its colour.
    val day = c(palettes.getValue(theme).dayAccent.accent)
    val deep = lerp(day, Color(0xFF070A14), if (night) 0.62f else 0.16f)
    fun up(by: Float) = lerp(deep, Color.White, by)
    val marker = c(palettes.getValue(theme).dayAccent.marker); val ink = c(palettes.getValue(theme).dayAccent.onMarker)
    return DsColors(
        background = deep, surface = deep, surfaceRaised = deep, surfaceSunken = up(0.12f), outline = up(0.20f), outlineStrong = up(0.55f),
        onSurface = Color.White, onSurfaceMuted = up(0.87f), accent = marker, onAccent = ink, accentSoft = up(0.18f), onAccentSoft = Color.White,
        danger = c(0xFFB4AB), onDanger = c(0x3B0B08), dangerSoft = c(0x4A1F1C), onDangerSoft = c(0xFAD2CE),
        focusRing = marker, scrim = Color(0x99000000), inverseSurface = c(a.on), onInverseSurface = c(a.accent), dark = true, marker = marker, onMarker = ink,
    )
}

/** Draws [content] with the band's colours. Menus and dialogs belong outside it. */
@androidx.compose.runtime.Composable
internal fun OnBand(content: @androidx.compose.runtime.Composable () -> Unit) {
    val band = deskTokens(app.anotelly.core.ui.design.Ds.colors.dark).band
    androidx.compose.runtime.CompositionLocalProvider(app.anotelly.core.ui.design.LocalDsColors provides band, content = content)
}

/** Colours that tell places apart: each is the tile behind a white or dark icon, and a pale and a deep ground for a card. */
internal enum class Hue(rgb: Long, day: Long, night: Long) {
    Blue(0x4C7DF0, 0xDCE7FF, 0x1F2D52), Coral(0xF0703F, 0xFFE3D8, 0x4B281C), Yellow(0xF5B921, 0xFFF0C4, 0x453711), Green(0x2FA572, 0xD9F3E5, 0x173A2B),
    Rose(0xE2557D, 0xFFE0E9, 0x4A2030), Violet(0x8A63E6, 0xEAE1FF, 0x332654), Teal(0x1FA2AE, 0xD6F1F3, 0x14393E), Grey(0x7D879C, 0xE7EAF1, 0x2B303D);

    val tile = c(rgb)
    private val pale = c(day)
    private val deep = c(night)
    fun ground(dark: Boolean) = if (dark) deep else pale

    companion object {
        private val own = listOf(Blue, Coral, Green, Violet, Rose, Teal, Yellow)

        /** The colour of something nobody chose one for: always the same for the same [key]. */
        fun of(key: String) = own[(key.hashCode() * -0x61c88647).ushr(8) % own.size]
    }
}

private fun themed(theme: DeskTheme, night: Boolean): DeskTokens {
    val p = palettes.getValue(theme)
    val g = if (night) p.night else p.day
    val a = if (night) p.nightAccent else p.dayAccent
    return DeskTokens(
        desk = c(g.ground), deskGlow = Color.Transparent,
        // The page is white in every theme but Linen: what is on screen is what is printed. The night sheet is for dark paper.
        paper = c(if (night) 0x1E212C else g.raised), rule = c(if (night) 0x303648 else 0xCBD7EA), dot = c(if (night) 0x515970 else 0xB5BCCB), margin = c(if (night) 0x7A3F46 else 0xF0B6B6),
        sheetMiddle = c(if (night) 0x191C26 else g.sunken), sheetBottom = c(if (night) 0x151821 else g.line), sheetEdge = if (night) c(0x000000) else c(g.strong).copy(alpha = 0.32f),
        // The toolbar is the same light material as the panels; at night it is lifted off the desk.
        shelf = c(g.raised).let { ShelfColors(it, c(g.line), c(g.sunken), it, colours(g, a, night, background = g.raised, surface = g.raised)) },
        barDisc = Color.Transparent,
        colors = colours(g, a, night), band = bandColours(theme, a, night), tabs = p.tabs.map { c(it) }, onTab = Color.White,
    )
}

fun deskTokens(night: Boolean): DeskTokens = DeskTheme.current.let { if (DeskTheme.strong) (if (night) it.nightStrong else it.lightStrong) else if (night) it.night else it.light }

private fun DeskTokens.strengthened(): DeskTokens {
    val s = shelf.colors.strengthened()
    return DeskTokens(desk, deskGlow, paper, rule, dot, margin, sheetMiddle, sheetBottom, sheetEdge, ShelfColors(shelf.shelf, s.outline, shelf.button, shelf.well, s), barDisc, colors.strengthened(), band.strengthened(), tabs, onTab)
}

/** The gold ribbon in the empty shelf's picture. */
internal object DeskArtColors { val gold = c(0xF2B705) }

/** The dark pills and round buttons drawn over the page (Focus mode's way out, the laser hint), the same in light and dark. */
internal val DeskOverlay = androidx.compose.ui.graphics.Color(0xE61F2328)
internal val DeskOnOverlay = androidx.compose.ui.graphics.Color(0xFFF7F8FB)
internal val DeskLaserMark = androidx.compose.ui.graphics.Color(0xFFFF8A80)
