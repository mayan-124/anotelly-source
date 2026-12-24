package app.anotelly.core.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import app.anotelly.core.model.PaperTint
import app.anotelly.core.ui.design.DesignTheme
import app.anotelly.core.ui.design.DsTheme
import app.anotelly.core.ui.design.relativeLuminance

enum class ThemeMode(val id: String) {
    System("system"), Light("light"), Dark("dark");

    companion object {
        fun fromId(id: String?) = entries.firstOrNull { it.id == id } ?: System
    }
}

/** Colours of the writing surface. Paper stays light in dark mode unless [darkPaper] is on. */
@Immutable
data class PaperColors(
    val desk: Color,
    val paper: Color,
    val rule: Color,
    val dot: Color,
    val pageShadow: Color,
    /** The Desk layout: light on the desk, the two sheets under each page and the margin line (transparent otherwise). */
    val deskGlow: Color = Color.Transparent,
    val sheetMiddle: Color = Color.Transparent,
    val sheetBottom: Color = Color.Transparent,
    val sheetEdge: Color = Color.Transparent,
    val margin: Color = Color.Transparent,
) {
    /** Painted as the Desk layout's stack of sheets. */
    val stacked: Boolean get() = sheetMiddle != Color.Transparent

    /** These colours for [page]: its own paper colour, with lines that can be seen on it, or the same object when it has none. */
    fun forPage(page: app.anotelly.core.model.PageInfo): PaperColors {
        val rgb = page.paper ?: return this
        return copy(
            paper = Color(PaperTint.paper(rgb)), rule = Color(PaperTint.rule(rgb)), dot = Color(PaperTint.dot(rgb)),
            margin = if (margin == Color.Transparent) margin else Color(PaperTint.margin(rgb)),
            sheetMiddle = if (stacked) Color(PaperTint.under(rgb, 1)) else sheetMiddle, sheetBottom = if (stacked) Color(PaperTint.under(rgb, 2)) else sheetBottom,
        )
    }
}

val LocalPaperColors = staticCompositionLocalOf { lightPaper }

internal val lightPaper = PaperColors(
    desk = Color(0xFFE9E7E2),
    paper = Color(0xFFFFFFFF),
    rule = Color(0xFFC9D6E8),
    dot = Color(0xFFB4B9C2),
    pageShadow = Color(0x22000000),
)

internal val darkDeskLightPaper = lightPaper.copy(desk = Color(0xFF1C1C1E), pageShadow = Color(0x66000000))

internal val darkPaper = PaperColors(
    desk = Color(0xFF111113),
    paper = Color(0xFF26262A),
    rule = Color(0xFF3C4656),
    dot = Color(0xFF4C4F57),
    pageShadow = Color(0x66000000),
)

@Composable
fun AnotellyTheme(
    dark: Boolean,
    darkPaperEnabled: Boolean = false,
    designTheme: DesignTheme = DesignTheme.Default,
    /** The system asks for less motion. */
    reducedMotion: Boolean = false,
    /** How large the app's words are beside the system's own setting (1 is as designed), and whether colours stand further apart. */
    textScale: Float = 1f,
    strong: Boolean = false,
    content: @Composable () -> Unit,
) {
    val paper = when {
        !dark -> lightPaper
        darkPaperEnabled -> darkPaper
        else -> darkDeskLightPaper
    }
    // The design theme (Neutral by default) drives both the new components and the Material scheme.
    androidx.compose.runtime.SideEffect { DeskTheme.strong = strong }
    val d = androidx.compose.ui.platform.LocalDensity.current
    DsTheme(designTheme, dark, reducedMotion, strong) {
        // Words on the page have their own size: only the app's own words follow this.
        androidx.compose.runtime.CompositionLocalProvider(LocalPaperColors provides paper, androidx.compose.ui.platform.LocalDensity provides androidx.compose.ui.unit.Density(d.density, d.fontScale * textScale), content = content)
    }
}

/** [this] paper as it lies on the Desk layout's desk: the Desk's own light or dark paper on the light or night desk. */
fun PaperColors.onDesk(night: Boolean): PaperColors {
    val desk = deskTokens(night)
    // Dark paper only when the app's paper is dark: a light-paper choice keeps the warm light sheet on the night desk.
    val sheet = if (relativeLuminance(paper) < 0.2) DeskTheme.current.night else DeskTheme.current.light
    return PaperColors(
        desk = desk.desk, paper = sheet.paper, rule = sheet.rule, dot = sheet.dot, pageShadow = pageShadow,
        deskGlow = desk.deskGlow, sheetMiddle = sheet.sheetMiddle, sheetBottom = sheet.sheetBottom,
        sheetEdge = sheet.sheetEdge, margin = sheet.margin,
    )
}
