package app.anotelly.core.ink.recognition

import kotlin.math.max

/** A piece of text in the font at size 1: advance width, and ink box relative to the baseline origin. */
data class TextShape(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    val width get() = right - left
}

/** The font's letter heights at size 1, and the shape of any text. */
interface FontMetrics {
    val xHeight: Float
    val capHeight: Float
    fun shape(text: String): TextShape
}

data class TypesetOptions(
    /** One size for every word of a line. */
    val unifySize: Boolean = true,
    /** 0 = words stay where and as wide as written; 1 = one baseline, even gaps, the font's widths. */
    val snapping: Float = 0.5f,
)

/**
 * Where one word is drawn: [originX] and [baseline] are the font origin in page units, [size] the
 * font size and [stretch] the horizontal scale.
 */
data class Placement(val originX: Float, val baseline: Float, val size: Float, val stretch: Float)

/** Places typeset words over the ink they replace. */
object Typesetter {
    /** A word of a line: its ink and the text to set, or null to keep the ink. */
    class Item(val ink: InkMetrics, val text: String?)

    /** [maxRight] is the page's right edge: a line that would pass it is narrowed to fit. */
    fun place(
        line: InkMetrics,
        items: List<Item>,
        font: FontMetrics,
        options: TypesetOptions,
        maxRight: Float = Float.POSITIVE_INFINITY,
        /** The size for every word, when it is already decided. */
        fixed: Float? = null,
    ): List<Placement?> {
        // Wide gaps are intentional column breaks. Ink left on the page is also
        // a hard boundary. Fit each run locally so one long word cannot shift a table.
        val sizes = items.mapNotNull { item -> item.text?.let { sizeFor(item.ink, it, font) } }.sorted()
        if (sizes.isEmpty()) return items.map { null }
        val common = fixed ?: sizes[sizes.size / 2]
        val result = ArrayList<Placement?>(items.size)
        var start = 0
        while (start < items.size) {
            if (items[start].text == null) {
                result.add(null)
                start++
                continue
            }
            var end = start + 1
            while (end < items.size && items[end].text != null &&
                items[end].ink.left - items[end - 1].ink.right < max(1f, line.xHeight * 3f)) end++
            val limit = items.getOrNull(end)?.let { minOf(maxRight, it.ink.left - line.xHeight * if (fixed != null) 0.35f else 0.15f) } ?: maxRight
            val left = items[start].ink.left
            if (limit <= left) repeat(end - start) { result.add(null) }
            else result.addAll(placeRun(line.copy(left = left), items.subList(start, end), font, if (fixed != null) options.copy(unifySize = true) else options, limit, common))
            start = end
        }
        return result
    }

    private fun placeRun(
        line: InkMetrics, items: List<Item>, font: FontMetrics, options: TypesetOptions, maxRight: Float, common: Float,
    ): List<Placement?> {
        val snap = options.snapping.coerceIn(0f, 1f)
        val gaps = items.zipWithNext { a, b -> b.ink.left - a.ink.right }.sorted()
        val gap = if (gaps.isEmpty()) 0f else max(gaps[gaps.size / 2], common * 0.15f)

        var previousRight = Float.NEGATIVE_INFINITY
        var furthest = Float.NEGATIVE_INFINITY
        val placed = items.map { item ->
            val text = item.text
            if (text == null) {
                previousRight = item.ink.right
                return@map null
            }
            val size = if (options.unifySize) common else sizeFor(item.ink, text, font)
            val shape = font.shape(text)
            val natural = max(shape.width * size, 0.01f)
            val fit = (item.ink.width / natural).coerceIn(0.75f, 1.3f)
            val stretch = lerp(fit, 1f, snap)
            var left = item.ink.left
            if (previousRight.isFinite()) {
                left = lerp(left, previousRight + gap, snap)
                left = max(left, previousRight + size * 0.12f)
            }
            previousRight = left + natural * stretch
            furthest = max(furthest, previousRight)
            Placement(left - shape.left * size * stretch, lerp(item.ink.baseline, line.baseline, snap), size, stretch)
        }
        if (furthest <= maxRight || furthest <= line.left || maxRight <= line.left) return placed
        val f = (maxRight - line.left) / (furthest - line.left)
        return placed.map { p -> p?.copy(originX = line.left + (p.originX - line.left) * f, stretch = p.stretch * f) }
    }

    /** Between the size that gives the ink's height and the one that gives its width: fonts are narrower or wider than people write. */
    fun sizeFor(ink: InkMetrics, text: String, font: FontMetrics): Float {
        val high = heightFor(ink, text, font)
        val wide = ink.width / max(font.shape(text).width, 0.01f)
        return if (text.length < 3) high else kotlin.math.sqrt(high * wide.coerceIn(0.7f * high, 1.9f * high))
    }

    /** Matches the x-height; capitals and digits match their own height. */
    private fun heightFor(ink: InkMetrics, text: String, font: FontMetrics): Float {
        val xLetters = text.any { it in "acemnorsuvwxz" }
        if (xLetters) return ink.xHeight / font.xHeight
        val rise = ink.baseline - ink.top
        val shape = font.shape(text)
        val fontRise = -shape.top
        // Marks such as "-" or "..." have no height worth matching: follow the letter height.
        return if (fontRise > font.capHeight * 0.6f && rise > ink.xHeight * 0.6f) rise / fontRise else ink.xHeight / font.xHeight
    }

    private fun lerp(a: Float, b: Float, t: Float) = a + (b - a) * t
}
