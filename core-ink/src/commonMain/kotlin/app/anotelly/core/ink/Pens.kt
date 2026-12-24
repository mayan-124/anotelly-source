package app.anotelly.core.ink

import app.anotelly.core.model.BrushIds

/**
 * What picking a pen type sets: width (page units) and opacity (0..1, multiplied into the
 * stroke colour's alpha). The pressure response is the brush's own range ([BrushDef.minWidthFactor]).
 */
data class PenPreset(val brushId: String, val width: Float, val opacity: Float) {
    val def: BrushDef get() = BrushCatalog.get(brushId)
    val label: String get() = def.label

    /** How strongly pressure changes the width, in words for the toolbar. */
    val pressureResponse: String get() = when {
        def.minWidthFactor >= 1f -> "No pressure"
        def.minWidthFactor >= 0.5f -> "Light pressure"
        def.minWidthFactor >= 0.2f -> "Medium pressure"
        else -> "Strong pressure"
    }
}

object PenPresets {
    /** Pen types offered by the Pen tool, in toolbar order. The highlighter is its own tool. */
    val pens = listOf(
        PenPreset(BrushIds.INK_BALLPOINT, 1.2f, 1f),
        PenPreset(BrushIds.INK_PEN, 1.6f, 1f),
        PenPreset(BrushIds.INK_FOUNTAIN, 2.4f, 1f),
        PenPreset(BrushIds.PENCIL, 1.2f, 1f),
        PenPreset(BrushIds.MARKER, 3f, 0.9f),
        PenPreset(BrushIds.BRUSH, 4.5f, 1f),
        PenPreset(BrushIds.CALLIGRAPHY, 5f, 1f),
    )
    val highlighter = PenPreset(BrushIds.HIGHLIGHTER, 14f, 1f)

    /** Stamp brushes (brush engine), in picker order. Offered where the platform draws them. */
    val stamps: List<PenPreset> = BrushIds.STAMP_ALL.map { PenPreset(it, app.anotelly.core.ink.stamp.StampPresets.latest(it).size, 1f) }

    /** The preset for [id]; the old pen ids (ballpoint, fountain, pen) give the ink pens that replaced them. */
    fun forBrush(id0: String): PenPreset = BrushIds.current(id0).let { id -> forId(id) }

    private fun forId(id: String): PenPreset = pens.firstOrNull { it.brushId == id }
        ?: stamps.firstOrNull { it.brushId == id }
        ?: if (id == BrushIds.HIGHLIGHTER) highlighter else pens[1]

    /** Opacity choices offered by the toolbar. */
    val opacities = listOf(1f, 0.75f, 0.5f, 0.25f)
}

/** ARGB [argb] with its alpha multiplied by [opacity]. */
fun withOpacity(argb: Int, opacity: Float): Int {
    if (opacity >= 1f) return argb
    val a = ((argb ushr 24) * opacity.coerceIn(0f, 1f)).toInt().coerceIn(0, 255)
    return (a shl 24) or (argb and 0xFFFFFF)
}

/** A saved pen: type, colour (opaque ARGB), width (page units) and opacity. */
data class FavoritePen(val brushId: String, val colorArgb: Int, val width: Float, val opacity: Float) {
    companion object {
        const val MAX = 12

        /** "brushId,AARRGGBB,width,opacity;…" — the settings-table encoding. */
        fun encode(list: List<FavoritePen>): String = list.joinToString(";") {
            "${it.brushId},${(it.colorArgb.toLong() and 0xFFFFFFFFL).toString(16)},${it.width},${it.opacity}"
        }

        /** Reads [encode]'s output; malformed entries are skipped. */
        fun decode(text: String?): List<FavoritePen> = text.orEmpty().split(';').mapNotNull { e ->
            val p = e.split(',')
            if (p.size != 4 || p[0].isBlank()) return@mapNotNull null
            val color = p[1].toLongOrNull(16)?.toInt() ?: return@mapNotNull null
            val w = p[2].toFloatOrNull() ?: return@mapNotNull null
            val o = p[3].toFloatOrNull() ?: return@mapNotNull null
            FavoritePen(p[0], color, w, o.coerceIn(0.05f, 1f))
        }
    }
}

/** Most-recent-first colour list, without duplicates, at most [max] long. */
object RecentColors {
    const val MAX = 8

    fun push(list: List<Int>, color: Int, max: Int = MAX): List<Int> = (listOf(color) + list.filter { it != color }).take(max)

    fun encode(list: List<Int>): String = list.joinToString(",") { (it.toLong() and 0xFFFFFFFFL).toString(16) }

    fun decode(text: String?): List<Int> =
        text.orEmpty().split(',').mapNotNull { it.toLongOrNull(16)?.toInt() }.take(MAX)
}

/** The colour picker's grid: 12 hues in 4 shades, then 8 greys (ARGB, opaque). */
object ColorGrid {
    val colors: List<Int> by lazy {
        val out = ArrayList<Int>()
        val shades = listOf(0.35f to 1f, 0.7f to 0.95f, 1f to 0.75f, 1f to 0.45f) // saturation to value
        for ((s, v) in shades) for (h in 0 until 12) out += hsv(h * 30f, s, v)
        for (g in 0 until 8) {
            val c = (255 * g / 7f).toInt()
            out += (0xFF shl 24) or (c shl 16) or (c shl 8) or c
        }
        out
    }

    /** HSV (h in degrees, s and v 0..1) to opaque ARGB. */
    fun hsv(h: Float, s: Float, v: Float): Int {
        val c = v * s
        val hp = (h % 360f) / 60f
        val x = c * (1 - kotlin.math.abs(hp % 2 - 1))
        val (r1, g1, b1) = when (hp.toInt()) {
            0 -> Triple(c, x, 0f); 1 -> Triple(x, c, 0f); 2 -> Triple(0f, c, x)
            3 -> Triple(0f, x, c); 4 -> Triple(x, 0f, c); else -> Triple(c, 0f, x)
        }
        val m = v - c
        fun ch(f: Float) = ((f + m) * 255f).toInt().coerceIn(0, 255)
        return (0xFF shl 24) or (ch(r1) shl 16) or (ch(g1) shl 8) or ch(b1)
    }

    /** Parses "#RRGGBB" or the short "#RGB" (the # is optional); null if malformed. */
    fun parseHex(text: String): Int? {
        var t = text.trim().removePrefix("#")
        if (t.any { it.digitToIntOrNull(16) == null }) return null
        if (t.length == 3) t = t.map { "$it$it" }.joinToString("")
        if (t.length != 6) return null
        return (0xFF shl 24) or t.toInt(16)
    }

    /** [argb] as hue (degrees, 0..360), saturation and brightness (0..1). */
    fun toHsv(argb: Int): FloatArray {
        val r = ((argb shr 16) and 0xFF) / 255f
        val g = ((argb shr 8) and 0xFF) / 255f
        val b = (argb and 0xFF) / 255f
        val max = maxOf(r, g, b)
        val d = max - minOf(r, g, b)
        val h = when {
            d == 0f -> 0f
            max == r -> 60f * (((g - b) / d + 6f) % 6f)
            max == g -> 60f * ((b - r) / d + 2f)
            else -> 60f * ((r - g) / d + 4f)
        }
        return floatArrayOf(h, if (max == 0f) 0f else d / max, max)
    }

    fun toHex(argb: Int): String = "#" + (argb and 0xFFFFFF).toString(16).padStart(6, '0').uppercase()
}

/** The user's saved colours: newest last, without duplicates, at most [MAX] (the oldest drops). */
object SavedColors {
    const val MAX = 40

    fun add(list: List<Int>, color: Int): List<Int> {
        val c = color or (0xFF shl 24)
        return if (c in list) list else (list + c).takeLast(MAX)
    }

    fun encode(list: List<Int>): String = RecentColors.encode(list)

    fun decode(text: String?): List<Int> =
        text.orEmpty().split(',').mapNotNull { it.toLongOrNull(16)?.toInt() }.distinct().take(MAX)
}
