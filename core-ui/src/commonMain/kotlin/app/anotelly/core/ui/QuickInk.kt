package app.anotelly.core.ui

import app.anotelly.core.ink.BrushCatalog

/** One-tap colours and widths of the pen or the highlighter (docs/features/look-and-toolbar.md 1). */
data class QuickInk(val colours: List<Int>, val widths: List<Float>) {
    fun withColour(i: Int, argb: Int) = if (i in colours.indices) copy(colours = colours.toMutableList().also { it[i] = argb }) else this
    fun withWidth(i: Int, w: Float) = if (i in widths.indices) copy(widths = widths.toMutableList().also { it[i] = w }) else this
    fun without(i: Int) = if (colours.size > MIN && i in colours.indices) copy(colours = colours.filterIndexed { k, _ -> k != i }) else this
    fun plus(argb: Int) = if (colours.size < MAX && argb !in colours) copy(colours = colours + argb) else this

    fun encode() = colours.joinToString(",") { it.toUInt().toString(16) } + "|" + widths.joinToString(",")

    companion object {
        const val MAX = 6
        const val MIN = 3
        val Pen = QuickInk(listOf(BrushCatalog.colors[0], BrushCatalog.colors[1], BrushCatalog.colors[2], BrushCatalog.colors[3], BrushCatalog.colors[4], BrushCatalog.colors[5]), listOf(0.8f, 1.6f, 3f))
        val Highlighter = QuickInk(listOf(0xFFFFEB3B.toInt(), 0xFF8BE38F.toInt(), 0xFF80DEEA.toInt(), 0xFFFF9EC4.toInt(), 0xFFFFB74D.toInt(), 0xFFC9A7F5.toInt()), listOf(8f, 14f, 22f))

        fun decode(text: String?, default: QuickInk): QuickInk {
            val p = text?.split('|') ?: return default
            if (p.size != 2) return default
            val c = p[0].split(',').mapNotNull { it.toLongOrNull(16)?.takeIf { v -> v in 0..0xFFFFFFFFL }?.toInt() }.take(MAX)
            val w = p[1].split(',').mapNotNull { it.toFloatOrNull()?.takeIf { v -> v.isFinite() && v in 0.1f..60f } }
            return QuickInk(c.takeIf { it.size >= MIN } ?: default.colours, w.takeIf { it.size == default.widths.size } ?: default.widths)
        }
    }
}

/** The tools a user can put in the shelf, in the order offered. The Pen always stays (docs/features/look-and-toolbar.md 2). */
object ShelfTools {
    val all = listOf("pen", "highlighter", "eraser", "lasso", "shape", "text", "tape", "sticker", "picture", "card", "fill", "laser", "eyedropper")
    val default = listOf("pen", "highlighter", "eraser", "lasso", "shape", "text")
    const val MAX = 10
    /** Before the type of a pen that stands in the shelf on its own. */
    const val PEN = "pen:"
    val pens: List<String> get() = (app.anotelly.core.ink.PenPresets.pens + app.anotelly.core.ink.PenPresets.stamps).map { PEN + it.brushId }

    /** A list that can be used: known tools once each, the Pen among them. */
    fun clean(ids: List<String>): List<String> {
        val known = ids.filter { it in all || it in pens }.distinct()
        return (if ("pen" in known) known else listOf("pen") + known).take(MAX)
    }

    fun decode(text: String?): List<String> = if (text.isNullOrBlank()) default else clean(text.split(','))
}
