package app.anotelly.core.ink

import app.anotelly.core.model.BrushIds
import kotlin.math.pow

/**
 * Brush behaviour shared by all platforms. Files store only [id] and parameters
 * (colour, width); everything here may be tuned without a format change.
 */
data class BrushDef(
    val id: String,
    val label: String,
    /** Default width in page units (points). */
    val defaultWidth: Float,
    /** Width at zero pressure, as a fraction of the full width. 1 = pressure does not change width. */
    val minWidthFactor: Float,
    /** Alpha applied on top of the colour's own alpha. */
    val opacity: Float,
    /** Drawn translucently under-ink style; erasing treats it like any stroke. */
    val isHighlighter: Boolean = false,
    /**
     * Flat nib angle in degrees (calligraphy), or null for a round tip. With a nib, the width
     * across the stroke also depends on the stroke direction: full along the nib's broad side,
     * [nibThinFactor] of it along the nib's edge.
     */
    val nibAngleDeg: Float? = null,
    val nibThinFactor: Float = 1f,
    /** Drawn with a paper-grain texture (pencil). */
    val textured: Boolean = false,
    /** How the mark is built: one solid fill, or soft strands (see [BrushMarks]). */
    val style: MarkStyle = MarkStyle.Solid,
)

/** Solid: one filled outline. Bristle (brush) and Graphite (pencil): a soft base plus strands. Ink: the ink pens ([InkPens]). */
enum class MarkStyle { Solid, Bristle, Graphite, Ink }

/**
 * Pressure ranges (2026-12-07): wide enough to see at normal zoom. Pen 15–100 % of its width,
 * fountain 20–100 %, pencil 35–100 %; marker and highlighter keep a constant width. Android's
 * live ink uses the same ranges (app-android InkConversion builds its brush families from them).
 */
object BrushCatalog {
    val pen = BrushDef(BrushIds.PEN, "Pen", 2.4f, 0.15f, 1f)
    val fountain = BrushDef(BrushIds.FOUNTAIN, "Fountain", 2.4f, 0.2f, 1f)
    val pencil = BrushDef(BrushIds.PENCIL, "Pencil", 1.2f, 0.35f, 0.8f, textured = true, style = MarkStyle.Graphite)
    val marker = BrushDef(BrushIds.MARKER, "Marker", 3f, 1f, 1f)
    val highlighter = BrushDef(BrushIds.HIGHLIGHTER, "Highlighter", 14f, 1f, 0.35f, isHighlighter = true)
    /** Batch B (2026-12-07): ballpoint 60–100 % (an even line), brush 8–100 % (very expressive). */
    val ballpoint = BrushDef(BrushIds.BALLPOINT, "Ballpoint", 1.2f, 0.6f, 1f)
    val brush = BrushDef(BrushIds.BRUSH, "Brush", 4.5f, 0.08f, 1f, style = MarkStyle.Bristle)
    /** Flat nib at 40°: full width on downstrokes, a quarter on the nib's edge; pressure 30–100 %. */
    val calligraphy = BrushDef(BrushIds.CALLIGRAPHY, "Calligraphy", 5f, 0.3f, 1f, nibAngleDeg = 40f, nibThinFactor = 0.22f)

    /**
     * Ink pens (pen types): the pens new strokes are written with. Their look comes from
     * [InkPens] and the stroke's preset version; [BrushDef.minWidthFactor] here is the preset's
     * (used where a renderer has only the definition, such as Android's fallbacks).
     */
    val inkBallpoint = BrushDef(BrushIds.INK_BALLPOINT, "Ballpoint", 1.2f, InkPresets.ballpointV1.widthMin, 1f, style = MarkStyle.Ink)
    val inkPen = BrushDef(BrushIds.INK_PEN, "Pen", 1.6f, InkPresets.penV1.widthMin, 1f, style = MarkStyle.Ink)
    val inkFountain = BrushDef(BrushIds.INK_FOUNTAIN, "Fountain", 2.4f, InkPresets.fountainV1.widthMin, 1f, style = MarkStyle.Ink)

    val all = listOf(pen, ballpoint, fountain, pencil, marker, brush, calligraphy, highlighter, inkBallpoint, inkPen, inkFountain)

    /**
     * Stamp brushes (brush engine): drawn from dabs by `core-ink` `stamp`. These definitions
     * give their name and default size, and the vector look a platform without the stamp
     * renderer falls back to (a pressure-sensitive solid line).
     */
    val stamps: List<BrushDef> = BrushIds.STAMP_ALL.map { id ->
        val p = app.anotelly.core.ink.stamp.StampPresets.latest(id)
        BrushDef(id, p.label, p.size, 0.3f, 1f)
    }

    /** Unknown ids (from newer files) draw as a pen so nothing disappears. */
    fun get(id: String): BrushDef = all.firstOrNull { it.id == id } ?: stamps.firstOrNull { it.id == id }
        ?: if (BrushIds.isInk(id)) inkPen else pen

    /** Width-slider choices offered by the UI, in page units. */
    val widthChoices = listOf(0.8f, 1.2f, 1.6f, 2.4f, 3.5f, 5f, 8f, 14f, 22f)

    /** Default palette (ARGB). */
    val colors = listOf(
        0xFF1A1A1A.toInt(), 0xFF1E4FD8.toInt(), 0xFFD32F2F.toInt(), 0xFF2E7D32.toInt(),
        0xFF7B1FA2.toInt(), 0xFFEF6C00.toInt(), 0xFFFFEB3B.toInt(), 0xFF80DEEA.toInt(),
    )
}

/**
 * Maps raw pressure to effective pressure. Stored pressure is always raw, so changing the
 * curve restyles old strokes. `exponent` 1 = linear (default); < 1 = softer; > 1 = firmer.
 */
data class PressureCurve(val exponent: Float = 1f) {
    fun apply(raw: Float): Float {
        val p = raw.coerceIn(0f, 1f)
        return if (exponent == 1f) p else p.pow(exponent)
    }

    companion object {
        val Linear = PressureCurve(1f)
    }
}

/** Pressure strength limits: 0 = pressure does not change width, 1 = the brush's range. */
object PressureStrength {
    const val DEFAULT = 1f
    const val MAX = 1.5f
    /** Width at zero pressure never goes below this fraction (a stroke must stay visible). */
    const val MIN_FACTOR = 0.05f
}

/**
 * Fraction of the full width at zero pressure, with [strength] applied: 1 gives the brush's own
 * [BrushDef.minWidthFactor], 0 a constant width, above 1 a wider range (down to
 * [PressureStrength.MIN_FACTOR]). Brushes without a pressure range (marker, highlighter) stay
 * constant at any strength.
 */
fun BrushDef.minWidthFactor(strength: Float): Float {
    if (minWidthFactor >= 1f) return 1f
    val s = strength.coerceIn(0f, PressureStrength.MAX)
    return (1f - (1f - minWidthFactor) * s).coerceIn(PressureStrength.MIN_FACTOR, 1f)
}

/**
 * Width of a stroke at a point, in page units: linear from the zero-pressure width to the full
 * [baseWidth], after the pressure [curve]. Stored pressure is raw, so a new curve or strength
 * restyles every stroke.
 */
fun BrushDef.widthAt(
    baseWidth: Float,
    pressure: Float,
    curve: PressureCurve = PressureCurve.Linear,
    strength: Float = PressureStrength.DEFAULT,
): Float {
    val p = curve.apply(pressure)
    val min = minWidthFactor(strength)
    return baseWidth * (min + (1f - min) * p)
}

/**
 * Width multiplier of a flat nib for a stroke heading [dx], [dy]: 1 when the nib's broad side is
 * across the stroke, [BrushDef.nibThinFactor] when the stroke runs along the nib's edge. Round
 * tips return 1.
 */
fun BrushDef.nibFactor(dx: Float, dy: Float): Float {
    val angle = nibAngleDeg ?: return 1f
    val len = kotlin.math.sqrt(dx * dx + dy * dy)
    if (len == 0f) return 1f
    val nib = angle * kotlin.math.PI.toFloat() / 180f
    // |sin| of the angle between the stroke direction and the nib's broad side.
    val s = kotlin.math.abs((dx * kotlin.math.sin(nib) - dy * kotlin.math.cos(nib)) / len)
    return nibThinFactor + (1f - nibThinFactor) * s
}
