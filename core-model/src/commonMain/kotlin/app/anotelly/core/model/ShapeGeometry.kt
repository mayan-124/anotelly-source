package app.anotelly.core.model

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/** Shapes the Shape tool draws. [line] shapes are open (one stroke from corner to corner). */
enum class ShapeType(val id: String, val label: String, val line: Boolean = false) {
    Line("line", "Line", line = true),
    Arrow("arrow", "Arrow", line = true),
    DoubleArrow("arrow2", "Two-way arrow", line = true),
    Rectangle("rect", "Rectangle"),
    RoundRect("round", "Rounded"),
    Ellipse("ellipse", "Ellipse"),
    Triangle("triangle", "Triangle"),
    Diamond("diamond", "Diamond"),
    Pentagon("pentagon", "Pentagon"),
    Hexagon("hexagon", "Hexagon"),
    Star("star", "Star"),
    /** An area filled by the paint bucket: its outline is stored in [PageElement.text] ([RegionShape]). Not drawn by the Shape tool. */
    Region("region", "Filled area");

    companion object {
        fun fromId(id: String?) = entries.firstOrNull { it.id == id } ?: Rectangle
    }
}

/** One polyline of a shape's outline: x, y, x, y, … in page units. */
class ShapePoly(val points: FloatArray, val closed: Boolean)

/** The eight resize handles of a box, clockwise from the top-left corner. */
enum class BoxHandle(val dx: Int, val dy: Int) {
    TopLeft(-1, -1), Top(0, -1), TopRight(1, -1), Right(1, 0), BottomRight(1, 1), Bottom(0, 1), BottomLeft(-1, 1), Left(-1, 0);

    val corner get() = dx != 0 && dy != 0
}

/**
 * Outline, hit testing, resizing and snapping of shape elements. Pure geometry: the canvases,
 * the Windows PDF export and the Android page renderer all draw the polylines from here, so a
 * shape looks the same everywhere.
 */
object ShapeGeometry {
    const val DEFAULT_STROKE = 3f
    const val MIN_SIDE = 4f
    private const val ARC_STEPS = 48
    private const val CORNER_STEPS = 8

    fun strokeWidth(e: PageElement) = (e.strokeW ?: DEFAULT_STROKE).coerceIn(0.25f, 80f)

    /** Dash lengths for the line style, as multiples of the width; null for solid. */
    fun dashPattern(e: PageElement): FloatArray? {
        val w = strokeWidth(e)
        return when (e.dash) {
            "dashed" -> floatArrayOf(w * 4f + 4f, w * 2.5f + 3f)
            "dotted" -> floatArrayOf(0.01f, w * 2f + 3f)
            else -> null
        }
    }

    /** True when the shape has an area to fill and a fill is set. */
    fun filled(e: PageElement) = !ShapeType.fromId(e.shape).line && (e.fill ?: 0) != 0

    /**
     * The outline polylines of [e] in page units, before the element's rotation (about its
     * centre). Mirroring ([PageElement.flipX], [PageElement.flipY]) is already applied. An arrow's
     * heads are separate open polylines.
     */
    fun outline(e: PageElement): List<ShapePoly> {
        val type = ShapeType.fromId(e.shape)
        val polys = base(type, e.w, e.h, e.corner ?: 0.18f, strokeWidth(e), e.text).toMutableList()
        val fx = e.flipX == true
        val fy = e.flipY == true
        return polys.map { p ->
            val a = p.points.copyOf()
            var i = 0
            while (i < a.size) {
                a[i] = e.x + if (fx) e.w - a[i] else a[i]
                a[i + 1] = e.y + if (fy) e.h - a[i + 1] else a[i + 1]
                i += 2
            }
            ShapePoly(a, p.closed)
        }
    }

    private fun base(type: ShapeType, w: Float, h: Float, corner: Float, stroke: Float, data: String?): List<ShapePoly> = when (type) {
        ShapeType.Region -> listOf(ShapePoly(RegionShape.decode(data, w, h) ?: floatArrayOf(0f, 0f, w, 0f, w, h, 0f, h), true))
        ShapeType.Line -> listOf(ShapePoly(floatArrayOf(0f, 0f, w, h), false))
        ShapeType.Arrow, ShapeType.DoubleArrow -> {
            val out = arrayListOf(ShapePoly(floatArrayOf(0f, 0f, w, h), false))
            out += head(w, h, 0f, 0f, stroke).takeIf { type == ShapeType.DoubleArrow } ?: emptyList()
            out += head(0f, 0f, w, h, stroke)
            out
        }
        ShapeType.Rectangle -> listOf(ShapePoly(floatArrayOf(0f, 0f, w, 0f, w, h, 0f, h), true))
        ShapeType.RoundRect -> {
            val r = (corner.coerceIn(0f, 0.5f)) * min(w, h)
            val pts = ArrayList<Float>()
            fun arc(cx: Float, cy: Float, from: Double) {
                for (k in 0..CORNER_STEPS) {
                    val a = from + (PI / 2) * k / CORNER_STEPS
                    pts += cx + (r * cos(a)).toFloat(); pts += cy + (r * sin(a)).toFloat()
                }
            }
            arc(w - r, r, -PI / 2); arc(w - r, h - r, 0.0); arc(r, h - r, PI / 2); arc(r, r, PI)
            listOf(ShapePoly(pts.toFloatArray(), true))
        }
        ShapeType.Ellipse -> {
            val pts = FloatArray(ARC_STEPS * 2)
            for (k in 0 until ARC_STEPS) {
                val a = 2 * PI * k / ARC_STEPS
                pts[2 * k] = w / 2 + (w / 2 * cos(a)).toFloat()
                pts[2 * k + 1] = h / 2 + (h / 2 * sin(a)).toFloat()
            }
            listOf(ShapePoly(pts, true))
        }
        ShapeType.Triangle -> listOf(ShapePoly(floatArrayOf(w / 2, 0f, w, h, 0f, h), true))
        ShapeType.Diamond -> listOf(ShapePoly(floatArrayOf(w / 2, 0f, w, h / 2, w / 2, h, 0f, h / 2), true))
        ShapeType.Pentagon -> listOf(ShapePoly(regular(5, w, h), true))
        ShapeType.Hexagon -> listOf(ShapePoly(regular(6, w, h), true))
        ShapeType.Star -> {
            val pts = FloatArray(20)
            for (k in 0 until 10) {
                val r = if (k % 2 == 0) 1.0 else 0.4
                val a = -PI / 2 + PI * k / 5
                pts[2 * k] = w / 2 + (w / 2 * r * cos(a)).toFloat()
                pts[2 * k + 1] = h / 2 + (h / 2 * r * sin(a)).toFloat()
            }
            listOf(ShapePoly(pts, true))
        }
    }

    /** A regular polygon with [n] corners, stretched to fill the box (the first corner on top). */
    private fun regular(n: Int, w: Float, h: Float): FloatArray {
        val raw = DoubleArray(2 * n)
        var minX = Double.MAX_VALUE; var maxX = -Double.MAX_VALUE; var minY = Double.MAX_VALUE; var maxY = -Double.MAX_VALUE
        for (k in 0 until n) {
            val a = -PI / 2 + 2 * PI * k / n
            raw[2 * k] = cos(a); raw[2 * k + 1] = sin(a)
            minX = min(minX, raw[2 * k]); maxX = max(maxX, raw[2 * k])
            minY = min(minY, raw[2 * k + 1]); maxY = max(maxY, raw[2 * k + 1])
        }
        return FloatArray(2 * n) { i ->
            if (i % 2 == 0) ((raw[i] - minX) / (maxX - minX) * w).toFloat() else ((raw[i] - minY) / (maxY - minY) * h).toFloat()
        }
    }

    /** An open arrow head at ([tx], [ty]) for a line from ([fx], [fy]). */
    private fun head(tx: Float, ty: Float, fx: Float, fy: Float, stroke: Float): List<ShapePoly> {
        val len = hypot(tx - fx, ty - fy)
        if (len < 1e-3f) return emptyList()
        val size = min(max(10f, stroke * 4.5f), len * 0.6f)
        val ang = atan2(ty - fy, tx - fx)
        val spread = 0.45
        fun p(a: Double) = floatArrayOf(tx - (size * cos(ang + a)).toFloat(), ty - (size * sin(ang + a)).toFloat())
        val l = p(spread); val r = p(-spread)
        return listOf(ShapePoly(floatArrayOf(l[0], l[1], tx, ty, r[0], r[1]), false))
    }

    /** The start and end points of a line shape in page units before rotation. */
    fun lineEnds(e: PageElement): FloatArray {
        val fx = e.flipX == true; val fy = e.flipY == true
        return floatArrayOf(e.x + if (fx) e.w else 0f, e.y + if (fy) e.h else 0f, e.x + if (fx) 0f else e.w, e.y + if (fy) 0f else e.h)
    }

    /** Whether page point ([px], [py]) is on the shape: its outline within [tol], or its inside when filled. */
    fun hit(e: PageElement, px: Float, py: Float, tol: Float): Boolean {
        val c = cos(-e.rotation); val s = sin(-e.rotation)
        val dx = px - e.centerX; val dy = py - e.centerY
        val lx = e.centerX + dx * c - dy * s
        val ly = e.centerY + dx * s + dy * c
        val reach = tol + strokeWidth(e) / 2
        val polys = outline(e)
        if (filled(e)) {
            val main = polys.first()
            if (polygonContains(main.points, lx, ly)) return true
        }
        for (p in polys) {
            val a = p.points
            val n = a.size / 2
            val segs = if (p.closed) n else n - 1
            for (i in 0 until segs) {
                val j = (i + 1) % n
                if (distToSegment(lx, ly, a[2 * i], a[2 * i + 1], a[2 * j], a[2 * j + 1]) <= reach) return true
            }
        }
        return false
    }

    private fun distToSegment(px: Float, py: Float, ax: Float, ay: Float, bx: Float, by: Float): Float {
        val vx = bx - ax; val vy = by - ay
        val l2 = vx * vx + vy * vy
        val t = if (l2 == 0f) 0f else (((px - ax) * vx + (py - ay) * vy) / l2).coerceIn(0f, 1f)
        return hypot(px - (ax + t * vx), py - (ay + t * vy))
    }

    /** Where handle [h] sits on [e]'s box, in page units, rotation applied. */
    fun handlePoint(e: PageElement, h: BoxHandle): Pair<Float, Float> {
        val lx = e.centerX + h.dx * e.w / 2
        val ly = e.centerY + h.dy * e.h / 2
        val c = cos(e.rotation); val s = sin(e.rotation)
        val dx = lx - e.centerX; val dy = ly - e.centerY
        return (e.centerX + dx * c - dy * s) to (e.centerY + dx * s + dy * c)
    }

    /**
     * [e] resized by dragging [handle] to page point ([px], [py]): the opposite side or corner
     * stays put (in the element's own turned frame). Dragging past it mirrors the element.
     * [keepAspect] holds the box's shape on corner drags. Sides never get under [minSide].
     */
    fun resize(e: PageElement, handle: BoxHandle, px: Float, py: Float, keepAspect: Boolean = false, minSide: Float = MIN_SIDE, fromCentre: Boolean = false): PageElement {
        val c = cos(-e.rotation); val s = sin(-e.rotation)
        val dx = px - e.centerX; val dy = py - e.centerY
        // The pointer in the element's own frame, centre at the origin.
        val lx = dx * c - dy * s
        val ly = dx * s + dy * c
        var left = -e.w / 2; var right = e.w / 2; var top = -e.h / 2; var bottom = e.h / 2
        var flipX = e.flipX == true
        var flipY = e.flipY == true
        if (handle.dx != 0) {
            val anchor = if (fromCentre) 0f else if (handle.dx > 0) left else right
            val moving = lx
            val width = abs(moving - anchor) * (if (fromCentre) 2f else 1f)
            if ((moving - anchor) * handle.dx < 0f) flipX = !flipX
            if (fromCentre) { left = -width / 2; right = width / 2 } else { left = min(anchor, moving); right = max(anchor, moving) }
        }
        if (handle.dy != 0) {
            val anchor = if (fromCentre) 0f else if (handle.dy > 0) top else bottom
            val moving = ly
            val height = abs(moving - anchor) * (if (fromCentre) 2f else 1f)
            if ((moving - anchor) * handle.dy < 0f) flipY = !flipY
            if (fromCentre) { top = -height / 2; bottom = height / 2 } else { top = min(anchor, moving); bottom = max(anchor, moving) }
        }
        var nw = right - left
        var nh = bottom - top
        if (keepAspect && handle.corner && e.w > 0f && e.h > 0f) {
            val k = max(nw / e.w, nh / e.h)
            val w2 = e.w * k; val h2 = e.h * k
            if (!fromCentre) {
                val ax = if (handle.dx > 0) -e.w / 2 else e.w / 2
                val ay = if (handle.dy > 0) -e.h / 2 else e.h / 2
                val sx = if ((lx - ax) * handle.dx >= 0f) handle.dx else -handle.dx
                val sy = if ((ly - ay) * handle.dy >= 0f) handle.dy else -handle.dy
                if (sx > 0) { left = ax; right = ax + w2 } else { right = ax; left = ax - w2 }
                if (sy > 0) { top = ay; bottom = ay + h2 } else { bottom = ay; top = ay - h2 }
            } else { left = -w2 / 2; right = w2 / 2; top = -h2 / 2; bottom = h2 / 2 }
            nw = w2; nh = h2
        }
        if (nw < minSide) { if (handle.dx > 0) right = left + minSide else if (handle.dx < 0) left = right - minSide; nw = minSide }
        if (nh < minSide) { if (handle.dy > 0) bottom = top + minSide else if (handle.dy < 0) top = bottom - minSide; nh = minSide }
        // New centre (in the old frame) back to the page.
        val ncx = (left + right) / 2; val ncy = (top + bottom) / 2
        val cr = cos(e.rotation); val sr = sin(e.rotation)
        val pcx = e.centerX + ncx * cr - ncy * sr
        val pcy = e.centerY + ncx * sr + ncy * cr
        return e.copy(
            x = pcx - nw / 2, y = pcy - nh / 2, w = nw, h = nh,
            flipX = flipX.takeIf { it }, flipY = flipY.takeIf { it },
        )
    }

    /** [e] with one end of a line moved to ([px], [py]) (page units); the other end stays. */
    fun moveLineEnd(e: PageElement, endIndex: Int, px: Float, py: Float): PageElement {
        val ends = lineEnds(e)
        // Work in the unturned frame so a rotated line keeps its angle model simple.
        val c = cos(-e.rotation); val s = sin(-e.rotation)
        val dx = px - e.centerX; val dy = py - e.centerY
        val lx = e.centerX + dx * c - dy * s
        val ly = e.centerY + dx * s + dy * c
        val ax = if (endIndex == 0) lx else ends[0]
        val ay = if (endIndex == 0) ly else ends[1]
        val bx = if (endIndex == 1) lx else ends[2]
        val by = if (endIndex == 1) ly else ends[3]
        return e.copy(x = min(ax, bx), y = min(ay, by), w = abs(bx - ax), h = abs(by - ay),
            flipX = (bx < ax).takeIf { it }, flipY = (by < ay).takeIf { it })
    }
}

/** Snapping while drawing and editing shapes. */
object ShapeSnap {
    /** ([dx], [dy]) turned to the nearest multiple of [stepDeg], keeping its length. */
    fun angle(dx: Float, dy: Float, stepDeg: Float = 15f): Pair<Float, Float> {
        val len = hypot(dx, dy)
        if (len == 0f || stepDeg <= 0f) return dx to dy
        val step = stepDeg * PI.toFloat() / 180f
        val a = (atan2(dy, dx) / step).roundToInt() * step
        return len * cos(a) to len * sin(a)
    }

    /** [v] on the nearest line of a grid with spacing [grid]. */
    fun grid(v: Float, grid: Float): Float = if (grid <= 0f) v else (v / grid).roundToInt() * grid

    /** [v] moved onto the closest of [targets] when one is within [tol]; otherwise unchanged. */
    fun toTargets(v: Float, targets: Collection<Float>, tol: Float): Float {
        var best = v
        var bestD = tol
        for (t in targets) {
            val d = abs(t - v)
            if (d <= bestD) { bestD = d; best = t }
        }
        return best
    }

    /** x and y edges and centres of [others] (unrotated boxes) as snap targets. */
    fun targetsX(others: List<PageElement>) = others.flatMap { listOf(it.x, it.centerX, it.x + it.w) }
    fun targetsY(others: List<PageElement>) = others.flatMap { listOf(it.y, it.centerY, it.y + it.h) }
}

/**
 * The outline of a paint-bucket area, kept in [PageElement.text] as points inside the element's
 * box (0..1 each way, four decimals), "x,y;x,y;...". Stored relative to the box so moving,
 * resizing, turning and mirroring the element work like any other shape.
 */
object RegionShape {
    /** Encodes [pts] (x, y, x, y, … in page units) for a box at ([bx], [by]) of size [bw] × [bh]. */
    fun encode(pts: FloatArray, bx: Float, by: Float, bw: Float, bh: Float): String {
        val sb = StringBuilder()
        var i = 0
        while (i + 1 < pts.size) {
            if (sb.isNotEmpty()) sb.append(';')
            sb.append(fmt(if (bw > 0f) (pts[i] - bx) / bw else 0f)).append(',').append(fmt(if (bh > 0f) (pts[i + 1] - by) / bh else 0f))
            i += 2
        }
        return sb.toString()
    }

    private fun fmt(v: Float): String = ((v.coerceIn(0f, 1f) * 10000f).roundToInt() / 10000f).toString()

    /** Points in a box of [w] × [h] (box-relative, before flipping), or null when [data] is missing or has fewer than three points. */
    fun decode(data: String?, w: Float, h: Float): FloatArray? {
        if (data.isNullOrEmpty()) return null
        val parts = data.split(';')
        if (parts.size < 3) return null
        val out = FloatArray(parts.size * 2)
        for ((k, part) in parts.withIndex()) {
            val c = part.indexOf(',')
            if (c <= 0) return null
            out[2 * k] = (part.substring(0, c).toFloatOrNull() ?: return null) * w
            out[2 * k + 1] = (part.substring(c + 1).toFloatOrNull() ?: return null) * h
        }
        return out
    }
}

/** The shape's outline polylines with the element's turn applied: what is drawn, in page units. */
fun ShapeGeometry.outlineTurned(e: PageElement): List<ShapePoly> {
    val polys = outline(e)
    if (e.rotation == 0f) return polys
    val c = cos(e.rotation); val s = sin(e.rotation)
    return polys.map { p ->
        val a = p.points.copyOf()
        var i = 0
        while (i < a.size) {
            val dx = a[i] - e.centerX; val dy = a[i + 1] - e.centerY
            a[i] = e.centerX + dx * c - dy * s
            a[i + 1] = e.centerY + dx * s + dy * c
            i += 2
        }
        ShapePoly(a, p.closed)
    }
}

/** Whether page point ([px], [py]) is inside the closed shape [e] (its area, whether or not it is filled). Open shapes are never inside. */
fun ShapeGeometry.inside(e: PageElement, px: Float, py: Float): Boolean {
    if (ShapeType.fromId(e.shape).line) return false
    val c = cos(-e.rotation); val s = sin(-e.rotation)
    val dx = px - e.centerX; val dy = py - e.centerY
    val lx = e.centerX + dx * c - dy * s
    val ly = e.centerY + dx * s + dy * c
    val main = outline(e).firstOrNull() ?: return false
    return polygonContains(main.points, lx, ly)
}
