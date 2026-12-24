package app.anotelly.core.ui.design

import app.anotelly.core.ink.BrushCatalog
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/** Tokens, colour contrast (WCAG AA) and the icon set. */
class DesignSystemTest {
    private val palettes = DesignTheme.entries.flatMap { t -> listOf(false, true).map { d -> Triple(t, d, dsColors(t, d)) } }

    @Test
    fun typeHasOneScaleAndTwoWeights() {
        assertEquals(listOf(28f, 22f, 17f, 14f, 12f, 11f), DsType.sizesSp)
        assertEquals(2, DsType.weights.size)
    }

    @Test
    fun spacingIsOnTheEightGrid() {
        val all = listOf(DsSpace.xs, DsSpace.sm, DsSpace.md, DsSpace.lg, DsSpace.xl, DsSpace.xxl).map { it.value }
        assertEquals(4f, all.first())
        assertTrue(all.drop(1).all { it % 8f == 0f }, "$all")
    }

    @Test
    fun threeElevationsAndMotionBetween100And200() {
        assertEquals(3, DsElevation.entries.size)
        assertEquals(0f, DsElevation.Canvas.dp.value)
        assertTrue(DsMotion.durations.all { it in 100..200 })
    }

    @Test
    fun targetsAreFortyVisualAndFortyEightTouch() {
        assertEquals(40f, DsSize.control.value)
        assertEquals(48f, DsSize.touch.value)
        assertEquals(24f, DsSize.iconBox.value)
        assertEquals(20f, DsSize.iconGlyph.value)
    }

    @Test
    fun everyPaletteMeetsWcagAa() {
        for ((t, dark, c) in palettes) for (p in c.contrastPairs()) {
            assertTrue(p.ratio >= p.min, "${t.label} ${if (dark) "dark" else "light"}: ${p.name} is ${"%.2f".format(p.ratio)}, needs ${p.min}")
        }
    }

    @Test
    fun contrastMathMatchesTheWcagReferenceValues() {
        assertEquals(21.0, contrastRatio(Color.Black, Color.White), 0.001)
        assertEquals(1.0, contrastRatio(Color.White, Color.White), 0.001)
        // #767676 on white is the well-known 4.54:1 boundary of AA.
        assertEquals(4.54, contrastRatio(Color(0xFF767676), Color.White), 0.01)
    }

    @Test
    fun accentIsNeverAnInkColour() {
        for ((t, dark, c) in palettes) for (ink in BrushCatalog.colors) {
            val d = rgbDistance(c.accent, Color(ink))
            // The brief's accent (#3A5BD9) sits 30 from the default blue pen (#1E4FD8); the floor is 25 so it can never be the same colour.
            assertTrue(d >= 25.0, "${t.label} ${if (dark) "dark" else "light"} accent is only ${d.toInt()} from ink #${ink.toUInt().toString(16)}")
        }
    }

    @Test
    fun hasOneDangerAndOneAccentThatDiffer() {
        for ((_, _, c) in palettes) {
            assertTrue(rgbDistance(c.accent, c.danger) > 100.0)
            assertNotEquals(c.surface, c.surfaceSunken)
        }
    }

    @Test
    fun neutralIsTheDefaultAndRemovedThemeIdsFallBackToIt() {
        assertEquals(DesignTheme.Neutral, DesignTheme.Default)
        assertEquals(DesignTheme.Neutral, DesignTheme.fromId(null))
        assertEquals(DesignTheme.Neutral, DesignTheme.fromId("nonsense"))
        assertEquals(DesignTheme.Neutral, DesignTheme.fromId("calm-blue"))
        assertEquals(DesignTheme.Neutral, DesignTheme.fromId("warm-paper"))
        assertEquals(DesignTheme.entries.size, DesignTheme.entries.map { it.id }.toSet().size)
    }

    @Test
    fun neutralPaletteMatchesTheBrief() {
        val l = dsColors(DesignTheme.Neutral, false); val d = dsColors(DesignTheme.Neutral, true)
        assertEquals(0xFFE8E9EC.toInt(), l.background.toArgb()); assertEquals(0xFFFFFFFF.toInt(), l.surface.toArgb())
        assertEquals(0xFFDCDEE3.toInt(), l.outline.toArgb()); assertEquals(0xFF1F2328.toInt(), l.onSurface.toArgb())
        assertEquals(0xFF5B616B.toInt(), l.onSurfaceMuted.toArgb()); assertEquals(0xFF3A5BD9.toInt(), l.accent.toArgb())
        assertEquals(0xFFE3E9FB.toInt(), l.accentSoft.toArgb())
        assertEquals(0xFF1A1C20.toInt(), d.background.toArgb()); assertEquals(0xFF25282D.toInt(), d.surface.toArgb())
        assertEquals(0xFF363A41.toInt(), d.outline.toArgb()); assertEquals(0xFFECEDEF.toInt(), d.onSurface.toArgb())
        assertEquals(0xFFA6ABB3.toInt(), d.onSurfaceMuted.toArgb()); assertEquals(0xFF8CB0FF.toInt(), d.accent.toArgb())
        assertEquals(0xFF2C3B5C.toInt(), d.accentSoft.toArgb())
    }

    @Test
    fun everyIconHasAUniqueTextNameAndBuilds() {
        val labels = DsIcon.entries.map { it.label }
        assertTrue(labels.all { it.isNotBlank() })
        assertEquals(labels.size, labels.toSet().size, "icon names must be unique: ${labels.groupBy { it }.filter { it.value.size > 1 }.keys}")
        for (i in DsIcon.entries) {
            val v = i.vector
            assertEquals(24f, v.viewportWidth, i.name)
            assertEquals(24f, v.viewportHeight, i.name)
            assertTrue(v.root.size > 0, "${i.name} draws something")
        }
    }

    @Test
    fun colourNamesCoverTheDefaultPalette() {
        val names = BrushCatalog.colors.map { ColorNames.nameOf(it) }
        assertTrue(names.all { it.isNotBlank() })
        assertEquals(names.size, names.toSet().size, "each default pen colour has its own name: $names")
        assertEquals("Black", names[0]); assertEquals("Red", names[2])
    }

    @Test
    fun widthClassesFollowTheMaterialBreakpoints() {
        assertEquals(WidthClass.Compact, WidthClass.of(599f))
        assertEquals(WidthClass.Medium, WidthClass.of(600f))
        assertEquals(WidthClass.Medium, WidthClass.of(839f))
        assertEquals(WidthClass.Expanded, WidthClass.of(840f))
    }

    @Test
    fun widthLabelsDropAZeroDecimal() {
        assertEquals("2", formatWidthLabel(2f))
        assertEquals("2.4", formatWidthLabel(2.4f))
    }
}
