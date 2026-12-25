package app.anotelly.core.model

import kotlin.math.abs
import kotlin.math.round

/** Units a custom page size can be typed in. One page unit is one point (1/72 inch). */
enum class LengthUnit(val label: String, val pointsPer: Float) {
    Mm("mm", 72f / 25.4f), Cm("cm", 72f / 2.54f), Inch("in", 72f), Point("pt", 1f);

    fun toPoints(v: Float) = v * pointsPer
    fun fromPoints(pt: Float) = pt / pointsPer
}

/** A named paper size, always stored portrait (width <= height). */
data class PageSizePreset(val id: String, val label: String, val widthPt: Float, val heightPt: Float) {
    fun size(landscape: Boolean = false): PageSize =
        if (landscape) PageSize(heightPt, widthPt) else PageSize(widthPt, heightPt)
}

/**
 * The page sizes the app offers, saved as text: `preset` ids (`a4`, `a5`, `letter` …) with an
 * optional `-l` for landscape, or `WxH` in points for a custom size.
 */
object PageSizes {
    /** Smallest and largest custom side: 20 mm and 1.5 m. */
    const val MIN_SIDE = 56.7f
    const val MAX_SIDE = 4252f

    val presets: List<PageSizePreset> = listOf(
        PageSizePreset("a3", "A3", 842f, 1191f),
        PageSizePreset("a4", "A4", 595f, 842f),
        PageSizePreset("a5", "A5", 420f, 595f),
        PageSizePreset("a6", "A6", 298f, 420f),
        PageSizePreset("b5", "B5", 499f, 709f),
        PageSizePreset("letter", "Letter", 612f, 792f),
        PageSizePreset("legal", "Legal", 612f, 1008f),
        PageSizePreset("square", "Square", 595f, 595f),
        PageSizePreset("slide", "Slide 16:9", 540f, 960f),
    )

    fun preset(id: String): PageSizePreset? = presets.firstOrNull { it.id == id }

    /** The preset [size] is (either orientation, within half a point), with whether it is landscape. */
    fun match(size: PageSize): Pair<PageSizePreset, Boolean>? {
        for (p in presets) {
            if (near(size.width, p.widthPt) && near(size.height, p.heightPt)) return p to false
            if (near(size.width, p.heightPt) && near(size.height, p.widthPt)) return p to (p.widthPt != p.heightPt)
        }
        return null
    }

    /** A short name for the size: "A4", "A4 landscape", or "210 × 297 mm" for a custom one. */
    fun describe(size: PageSize): String {
        match(size)?.let { (p, land) -> return if (land) "${p.label} landscape" else p.label }
        return "${fmt(LengthUnit.Mm.fromPoints(size.width))} × ${fmt(LengthUnit.Mm.fromPoints(size.height))} mm"
    }

    /** The most dots a page is exported with as a picture: about 100 MB while it is made. */
    private const val MOST_PICTURE = 24_000_000.0

    /** How wide a picture of a page [width] by [height] is made at [perUnit] dots per unit: a whiteboard or a poster gets fewer, or memory runs out. */
    fun pictureWidth(width: Float, height: Float, perUnit: Float): Int =
        minOf((width * perUnit).toDouble(), kotlin.math.sqrt(MOST_PICTURE * width / height)).toInt().coerceAtLeast(1)

    fun clampSide(v: Float): Float = if (v.isFinite()) v.coerceIn(MIN_SIDE, MAX_SIDE) else 595f

    /** [size] with both sides inside the allowed range. */
    fun clamp(size: PageSize) = PageSize(clampSide(size.width), clampSide(size.height))

    fun rotated(size: PageSize) = PageSize(size.height, size.width)
    fun isLandscape(size: PageSize) = size.width > size.height

    fun encode(size: PageSize): String {
        match(size)?.let { (p, land) -> return if (land) "${p.id}-l" else p.id }
        return "${size.width}x${size.height}"
    }

    /** Reads [encode]'s output; also the old `a4` / `letter` values. Unknown text gives [fallback]. */
    fun decode(text: String?, fallback: PageSize = PageSize.A4): PageSize {
        if (text.isNullOrBlank()) return fallback
        val land = text.endsWith("-l")
        preset(text.removeSuffix("-l"))?.let { return it.size(land) }
        val parts = text.split('x').mapNotNull { it.toFloatOrNull() }
        if (parts.size == 2 && parts.all { it.isFinite() }) return clamp(PageSize(parts[0], parts[1]))
        return fallback
    }

    /** Size from typed values in [unit] (portrait or landscape as typed). Null when either is not a number. */
    fun custom(width: String, height: String, unit: LengthUnit): PageSize? {
        val w = width.trim().replace(',', '.').toFloatOrNull() ?: return null
        val h = height.trim().replace(',', '.').toFloatOrNull() ?: return null
        if (!w.isFinite() || !h.isFinite() || w <= 0f || h <= 0f) return null
        return clamp(PageSize(unit.toPoints(w), unit.toPoints(h)))
    }

    private fun near(a: Float, b: Float) = abs(a - b) <= 0.6f
    private fun fmt(v: Float): String = (round(v * 10f) / 10f).let { if (it == it.toInt().toFloat()) it.toInt().toString() else it.toString() }
}
