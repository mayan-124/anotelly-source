package app.anotelly.core.ui.design

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.unit.sp

/** Short access to the current design colours: `Ds.colors.accent`. */
object Ds {
    val colors: DsColors
        @Composable @ReadOnlyComposable get() = LocalDsColors.current
}

/** The Material scheme that matches [c], so screens that still use Material controls follow the design theme. */
/** Remember it where it is given to a theme: two schemes with the same colours are not equal to Compose, and a new one redraws everything under it. */
fun materialSchemeFor(c: DsColors) = if (c.dark) {
    darkColorScheme(
        primary = c.accent, onPrimary = c.onAccent, primaryContainer = c.accentSoft, onPrimaryContainer = c.onAccentSoft,
        secondary = c.accent, onSecondary = c.onAccent, secondaryContainer = c.accentSoft, onSecondaryContainer = c.onAccentSoft,
        tertiary = c.accent, background = c.background, onBackground = c.onSurface,
        surface = c.surface, onSurface = c.onSurface, surfaceVariant = c.surfaceSunken, onSurfaceVariant = c.onSurfaceMuted,
        surfaceContainer = c.surfaceRaised, surfaceContainerHigh = c.surfaceRaised, surfaceContainerHighest = c.surfaceSunken,
        surfaceContainerLow = c.surface, surfaceContainerLowest = c.background,
        outline = c.outlineStrong, outlineVariant = c.outline,
        error = c.danger, onError = c.onDanger, errorContainer = c.dangerSoft, onErrorContainer = c.onDangerSoft,
        inverseSurface = c.inverseSurface, inverseOnSurface = c.onInverseSurface, inversePrimary = c.accent, scrim = c.scrim,
    )
} else {
    lightColorScheme(
        primary = c.accent, onPrimary = c.onAccent, primaryContainer = c.accentSoft, onPrimaryContainer = c.onAccentSoft,
        secondary = c.accent, onSecondary = c.onAccent, secondaryContainer = c.accentSoft, onSecondaryContainer = c.onAccentSoft,
        tertiary = c.accent, background = c.background, onBackground = c.onSurface,
        surface = c.surface, onSurface = c.onSurface, surfaceVariant = c.surfaceSunken, onSurfaceVariant = c.onSurfaceMuted,
        surfaceContainer = c.surfaceRaised, surfaceContainerHigh = c.surfaceRaised, surfaceContainerHighest = c.surfaceSunken,
        surfaceContainerLow = c.surface, surfaceContainerLowest = c.background,
        outline = c.outlineStrong, outlineVariant = c.outline,
        error = c.danger, onError = c.onDanger, errorContainer = c.dangerSoft, onErrorContainer = c.onDangerSoft,
        inverseSurface = c.inverseSurface, inverseOnSurface = c.onInverseSurface, inversePrimary = c.accent, scrim = c.scrim,
    )
}

/** The type scale and corners for the Material parts (dialogs, menus, text fields), so they match the rest. */
private val dsTypography = androidx.compose.material3.Typography().let { t ->
    t.copy(
        headlineSmall = DsType.title, titleLarge = DsType.title, titleMedium = DsType.section, titleSmall = DsType.bodyStrong,
        bodyLarge = DsType.body.copy(fontSize = 15.sp, lineHeight = 22.sp), bodyMedium = DsType.body, bodySmall = DsType.caption,
        labelLarge = DsType.bodyStrong, labelMedium = DsType.caption, labelSmall = DsType.tiny,
    )
}
private val dsShapes = androidx.compose.material3.Shapes(extraSmall = DsShape.small, small = DsShape.small, medium = DsShape.medium, large = DsShape.large, extraLarge = DsShape.large)

/**
 * Provides the design colours and a matching Material scheme. [AnotellyTheme] calls this; the
 * component gallery calls it directly to show every theme and mode at once.
 */
@Composable
fun DsTheme(theme: DesignTheme, dark: Boolean, reducedMotion: Boolean = false, strong: Boolean = false, content: @Composable () -> Unit) {
    val colors = androidx.compose.runtime.remember(theme, dark, strong) { dsColors(theme, dark).let { if (strong) it.strengthened() else it } }
    CompositionLocalProvider(LocalDsColors provides colors, LocalReducedMotion provides reducedMotion) {
        MaterialTheme(colorScheme = androidx.compose.runtime.remember(colors) { materialSchemeFor(colors) }, typography = dsTypography, shapes = dsShapes, content = content)
    }
}
