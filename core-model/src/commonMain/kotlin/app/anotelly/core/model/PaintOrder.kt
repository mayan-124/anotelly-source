package app.anotelly.core.model

import kotlin.concurrent.Volatile

/**
 * The order ink is painted in (docs/features/highlighter-behind-ink.md): highlighter first, so it never greys the words
 * it marks. Only drawing, exports and pictures use it. Hit-testing, erasing and the file keep the order things were
 * drawn in.
 */
object PaintOrder {
    /** The user's setting, for everything that paints, on any thread. */
    @Volatile
    var highlighterBehind = true

    /** [strokes] in painting order. The same list, not a copy, when the order would not change. */
    fun of(strokes: List<Stroke>, behind: Boolean = highlighterBehind): List<Stroke> {
        if (!behind) return strokes
        var otherSeen = false
        var mixed = false
        for (s in strokes) {
            if (s.brush.brushId != BrushIds.HIGHLIGHTER) otherSeen = true
            else if (otherSeen) { mixed = true; break }
        }
        if (!mixed) return strokes
        val out = ArrayList<Stroke>(strokes.size)
        for (s in strokes) if (s.brush.brushId == BrushIds.HIGHLIGHTER) out += s
        for (s in strokes) if (s.brush.brushId != BrushIds.HIGHLIGHTER) out += s
        return out
    }
}
