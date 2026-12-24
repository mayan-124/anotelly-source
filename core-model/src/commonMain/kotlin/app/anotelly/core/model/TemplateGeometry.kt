package app.anotelly.core.model

/**
 * Lines (x0, y0, x1, y1, …) in page units for the batch B templates, so the screen and every
 * export draw them the same. [major] lines are drawn in the rule colour, [minor] lines fainter.
 */
class TemplateShapes(val major: FloatArray, val minor: FloatArray)

object TemplateGeometry {
    /** 2.5 mm in points: graph paper's fine grid; every fourth line (1 cm) is major. */
    const val GRAPH_MINOR = 7.0866f
    const val CORNELL_TOP = 72f
    const val RULE = 28f
    const val STAFF_LINE = 7f
    const val STAFF_PITCH = 72f

    private class Cached(val t: Template, val w: Float, val h: Float, val shapes: TemplateShapes)

    // The canvas asks for the same few papers every frame. Replaced as a whole, so exports on other threads may read it.
    @kotlin.concurrent.Volatile
    private var cache = emptyList<Cached>()
    private const val CACHED = 16

    /** Shapes for [t] on a [w] × [h] page, or null for templates drawn by their own code (blank, lined, grid, dotted, custom). */
    fun shapes(t: Template, w: Float, h: Float): TemplateShapes? {
        val known = cache
        for (c in known) if (c.t == t && c.w == w && c.h == h) return c.shapes
        val made = build(t, w, h) ?: return null
        cache = (listOf(Cached(t, w, h, made)) + known).take(CACHED)
        return made
    }

    private fun build(t: Template, w: Float, h: Float): TemplateShapes? = when (t) {
        Template.Narrow -> narrow(w, h)
        Template.Practice -> practice(w, h)
        Template.Hexagon -> hexagons(w, h)
        Template.Daily -> daily(w, h)
        Template.Habit -> habit(w, h)
        Template.Storyboard -> storyboard(w, h)
        Template.Checklist -> stationery(w, h, false)
        Template.Meeting -> stationery(w, h, true)
        Template.Isometric -> isometric(w, h)
        Template.Cornell -> cornell(w, h)
        Template.Planner -> planner(w, h)
        Template.Music -> music(w, h)
        Template.Graph -> graph(w, h)
        else -> null
    }

    private fun isometric(w: Float, h: Float): TemplateShapes {
        val dots = Lines()
        val gap = maxOf(20f, maxOf(w, h) / 160)
        val step = gap * 0.8660254f
        for (row in 1 until (h / step).toInt()) {
            val y = row * step
            var x = gap * (if (row % 2 == 0) 1f else .5f)
            while (x < w - 1) {
                dots.add(x - .75f, y, x + .75f, y)
                dots.add(x, y - .65f, x, y + .65f)
                x += gap
            }
        }
        return TemplateShapes(dots.array(), floatArrayOf())
    }

    private fun stationery(w: Float, h: Float, meeting: Boolean): TemplateShapes {
        val rules = Lines()
        val light = Lines()
        val m = minOf(24f, w / 16, h / 20)
        val step = minOf(RULE, h / 12)
        fun boxes(start: Float) {
            var y = start
            while (y <= h - m) {
                val side = minOf(step * .45f, w / 10)
                rules.add(m, y, m + side, y)
                rules.add(m, y - side, m + side, y - side)
                rules.add(m, y, m, y - side)
                rules.add(m + side, y, m + side, y - side)
                light.add(m + side * 1.6f, y, w - m, y)
                y += step
            }
        }
        if (meeting) {
            val title = m + step
            val attendees = title + step * 1.5f
            val actions = h * .70f
            rules.add(m, title, w * .65f, title)
            rules.add(w * .7f, title, w - m, title)
            rules.add(m, attendees, w - m, attendees)
            rules.add(m, actions, w - m, actions)
            var y = attendees + step
            while (y < actions - step * .5f) { light.add(m, y, w - m, y); y += step }
            boxes(actions + step)
        } else boxes(m + step)
        return TemplateShapes(rules.array(), light.array())
    }

    private class Lines {
        val v = ArrayList<Float>()
        fun add(x0: Float, y0: Float, x1: Float, y1: Float) { v += x0; v += y0; v += x1; v += y1 }
        fun box(l: Float, t: Float, r: Float, b: Float) { add(l, t, r, t); add(r, t, r, b); add(r, b, l, b); add(l, b, l, t) }
        fun array() = v.toFloatArray()
    }

    /** College ruling: lines 20 units apart under a wider heading space. */
    private fun narrow(w: Float, h: Float): TemplateShapes {
        val major = Lines(); val minor = Lines()
        val top = minOf(56f, h / 6)
        major.add(0f, top, w, top)
        var y = top + 20f
        while (y < h - 8f) { minor.add(0f, y, w, y); y += 20f }
        return TemplateShapes(major.array(), minor.array())
    }

    /** Handwriting practice: top and base lines with a dashed line half way between them, and a gap before the next row. */
    private fun practice(w: Float, h: Float): TemplateShapes {
        val major = Lines(); val minor = Lines()
        val m = minOf(28f, w / 14)
        val band = 34f
        var y = m + 12f
        while (y + band <= h - m) {
            major.add(m, y, w - m, y)
            major.add(m, y + band, w - m, y + band)
            var x = m
            while (x < w - m) { minor.add(x, y + band / 2, minOf(x + 6f, w - m), y + band / 2); x += 12f }
            y += band + 18f
        }
        return TemplateShapes(major.array(), minor.array())
    }

    /** Pointy-top hexagons, whole ones only; bigger on a very large page so the count stays sensible. */
    private fun hexagons(w: Float, h: Float): TemplateShapes {
        val edges = Lines()
        val side = maxOf(16f, maxOf(w, h) / 70f)
        val half = side * 0.8660254f
        val cols = ((w - half) / (2 * half)).toInt()
        val rows = ((h - side / 2) / (1.5f * side)).toInt()
        val left = (w - (cols * 2 * half + half)) / 2
        val top = (h - (rows * 1.5f * side + side / 2)) / 2
        for (r in 0 until rows) for (c in 0 until cols) {
            val cx = left + half + c * 2 * half + (if (r % 2 == 1) half else 0f)
            val cy = top + side + r * 1.5f * side
            // Three edges each: the neighbours to the right and below draw the ones they share.
            edges.add(cx - half, cy + side / 2, cx - half, cy - side / 2)
            edges.add(cx - half, cy - side / 2, cx, cy - side)
            edges.add(cx, cy - side, cx + half, cy - side / 2)
            if (c == cols - 1) edges.add(cx + half, cy - side / 2, cx + half, cy + side / 2)
            if (r == rows - 1 || c == 0 && r % 2 == 0) edges.add(cx - half, cy + side / 2, cx, cy + side)
            if (r == rows - 1 || c == cols - 1 && r % 2 == 1) edges.add(cx, cy + side, cx + half, cy + side / 2)
        }
        return TemplateShapes(edges.array(), floatArrayOf())
    }

    /** A day: heading, an hour column on the left, and on the right three priorities, tasks with boxes, and notes. */
    private fun daily(w: Float, h: Float): TemplateShapes {
        val major = Lines(); val minor = Lines()
        val m = minOf(28f, w / 14, h / 14)
        val head = m + minOf(34f, h / 12)
        val split = w * 0.42f
        val gap = m * 0.6f
        major.add(m, head, w - m, head)
        val top = head + gap
        val hours = 15
        val step = (h - m - top) / hours
        for (i in 0..hours) major.add(m, top + i * step, split - gap / 2, top + i * step)
        for (i in 0 until hours) minor.add(m + 34f.coerceAtMost(split / 4), top + (i + .5f) * step, split - gap / 2, top + (i + .5f) * step)
        val l = split + gap / 2
        val r = w - m
        val full = h - m - top
        fun panel(y0: Float, y1: Float, rows: Int, boxes: Boolean) {
            major.box(l, y0, r, y1)
            val rowH = (y1 - y0) / rows
            for (i in 0 until rows) {
                val y = y0 + (i + 1) * rowH
                if (i < rows - 1) minor.add(l + 6f, y, r - 6f, y)
                val s = minOf(rowH * .45f, 11f)
                if (boxes) major.box(l + 8f, y - rowH / 2 - s / 2, l + 8f + s, y - rowH / 2 + s / 2)
            }
        }
        panel(top, top + full * .2f, 3, false)
        panel(top + full * .2f + gap, top + full * .68f, 9, true)
        panel(top + full * .68f + gap, h - m, maxOf(2, (full * .28f / 24f).toInt()), false)
        return TemplateShapes(major.array(), minor.array())
    }

    /** A month of habits: a name column, then 31 day boxes for each row. */
    private fun habit(w: Float, h: Float): TemplateShapes {
        val major = Lines(); val minor = Lines()
        val m = minOf(24f, w / 16, h / 16)
        val top = m + minOf(44f, h / 10)
        major.add(m, top - 14f, w * .5f, top - 14f)
        val names = m + (w - 2 * m) * .26f
        val day = (w - m - names) / 31f
        val rowH = maxOf(day, 20f)
        val rows = ((h - m - top) / rowH).toInt().coerceIn(1, 40)
        val bottom = top + rows * rowH
        for (i in 0..rows) (if (i <= 1 || i == rows) major else minor).add(m, top + i * rowH, w - m, top + i * rowH)
        major.add(m, top, m, bottom)
        for (d in 0..31) (if (d % 7 == 0 || d == 31) major else minor).add(names + d * day, top, names + d * day, bottom)
        return TemplateShapes(major.array(), minor.array())
    }

    /** Film frames, 16:9, two across (three on a wide page), each with lines for notes under it. */
    private fun storyboard(w: Float, h: Float): TemplateShapes {
        val major = Lines(); val minor = Lines()
        val m = minOf(28f, w / 14, h / 14)
        val cols = if (w > h) 3 else 2
        val gap = m * .8f
        val fw = (w - 2 * m - gap * (cols - 1)) / cols
        val fh = fw * 9f / 16f
        val notes = 3
        val cell = fh + notes * 18f + gap
        val rows = ((h - 2 * m + gap) / cell).toInt().coerceAtLeast(1)
        for (r in 0 until rows) for (c in 0 until cols) {
            val x = m + c * (fw + gap)
            val y = m + r * cell
            major.box(x, y, x + fw, y + fh)
            for (k in 1..notes) if (y + fh + k * 18f <= h - 4f) minor.add(x, y + fh + k * 18f, x + fw, y + fh + k * 18f)
        }
        return TemplateShapes(major.array(), minor.array())
    }

    /** Header band, a cue column (30 %), notes ruled at 28 units, a summary area (bottom 20 %). */
    private fun cornell(w: Float, h: Float): TemplateShapes {
        val major = Lines(); val minor = Lines()
        val summaryTop = h * 0.8f
        val cue = w * 0.3f
        major.add(0f, CORNELL_TOP, w, CORNELL_TOP)
        major.add(cue, CORNELL_TOP, cue, summaryTop)
        major.add(0f, summaryTop, w, summaryTop)
        var y = CORNELL_TOP + RULE
        while (y < summaryTop - 4f) { minor.add(cue, y, w, y); y += RULE }
        y = summaryTop + RULE
        while (y < h - 12f) { minor.add(0f, y, w, y); y += RULE }
        return TemplateShapes(major.array(), minor.array())
    }

    /** Week planner: a header line, then 2 × 4 boxes (seven days and notes), each ruled. */
    private fun planner(w: Float, h: Float): TemplateShapes {
        val major = Lines(); val minor = Lines()
        val m = 24f
        val top = 64f
        major.add(m, top - 16f, w - m, top - 16f)
        val cols = 2; val rows = 4
        val bw = (w - 2 * m - 12f) / cols
        val bh = (h - top - m - 12f * (rows - 1)) / rows
        for (r in 0 until rows) for (c in 0 until cols) {
            val l = m + c * (bw + 12f)
            val t = top + r * (bh + 12f)
            major.add(l, t, l + bw, t); major.add(l + bw, t, l + bw, t + bh)
            major.add(l + bw, t + bh, l, t + bh); major.add(l, t + bh, l, t)
            minor.add(l, t + 22f, l + bw, t + 22f)
            var y = t + 22f + 20f
            while (y < t + bh - 4f) { minor.add(l + 6f, y, l + bw - 6f, y); y += 20f }
        }
        return TemplateShapes(major.array(), minor.array())
    }

    /** Five-line staves 7 units apart, one every 72 units from the top margin. */
    private fun music(w: Float, h: Float): TemplateShapes {
        val major = Lines(); val minor = Lines()
        val l = 36f; val r = w - 36f
        var top = 64f
        while (top + 4 * STAFF_LINE < h - 30f) {
            for (k in 0 until 5) major.add(l, top + k * STAFF_LINE, r, top + k * STAFF_LINE)
            minor.add(l, top, l, top + 4 * STAFF_LINE)
            minor.add(r, top, r, top + 4 * STAFF_LINE)
            top += STAFF_PITCH
        }
        return TemplateShapes(major.array(), minor.array())
    }

    /** 2.5 mm grid, darker every 1 cm. */
    private fun graph(w: Float, h: Float): TemplateShapes {
        val major = Lines(); val minor = Lines()
        var i = 0
        var x = 0f
        while (x <= w) { (if (i % 4 == 0) major else minor).add(x, 0f, x, h); x += GRAPH_MINOR; i++ }
        i = 0
        var y = 0f
        while (y <= h) { (if (i % 4 == 0) major else minor).add(0f, y, w, y); y += GRAPH_MINOR; i++ }
        return TemplateShapes(major.array(), minor.array())
    }
}
