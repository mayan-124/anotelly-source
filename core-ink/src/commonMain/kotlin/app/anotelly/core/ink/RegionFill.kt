package app.anotelly.core.ink

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * The paint bucket's geometry: given the lines on a page (ink strokes, shape outlines) and a tap,
 * finds the closed area the tap is in and returns its outline.
 *
 * The page is drawn into a coarse grid (about 1000 cells on the long side): every line becomes a
 * wall as thick as the line plus [gap]. A flood fill from the tap stays inside the walls; if it
 * reaches the grid edge the area is open. The filled cells are grown back by half the gap (so the
 * fill reaches the line itself, not the widened wall) and the outer edge is traced and simplified.
 * Everything is in page units. Holes (a closed loop of ink inside the area) are not cut out: the
 * fill goes under the ink, so only the inside of such a loop shows the colour as well.
 */
object RegionFill {
    /** A line that stops the fill: x, y, x, y, … [width] thick; [closed] joins the last point to the first. */
    class Wall(val points: FloatArray, val closed: Boolean, val width: Float)

    sealed interface Result {
        /** [polygon]: x, y, x, y, … the outline in page units (clockwise on screen), [area] in page units squared. */
        class Found(val polygon: FloatArray, val area: Float) : Result
        /** The fill got out to the page edge: the area is not closed. */
        data object Open : Result
        /** The tap was on a line, or off the page. */
        data object OnLine : Result
        /** The area is too small to fill. */
        data object Tiny : Result
    }

    private const val TARGET_CELLS = 1000f

    fun fill(
        pageW: Float,
        pageH: Float,
        walls: List<Wall>,
        x: Float,
        y: Float,
        gap: Float = 0f,
        pageEdgeCloses: Boolean = false,
    ): Result {
        if (!(pageW > 0f && pageH > 0f) || x < 0f || y < 0f || x > pageW || y > pageH) return Result.OnLine
        val cs = max(max(pageW, pageH) / TARGET_CELLS, 0.5f)
        val gw = ceil(pageW / cs).toInt() + 1
        val gh = ceil(pageH / cs).toInt() + 1
        val wall = BooleanArray(gw * gh)
        val reachGap = max(gap, 0f) / 2f
        for (w in walls) drawWall(wall, gw, gh, cs, w, reachGap)
        if (pageEdgeCloses) {
            for (i in 0 until gw) { wall[i] = true; wall[(gh - 1) * gw + i] = true }
            for (j in 0 until gh) { wall[j * gw] = true; wall[j * gw + gw - 1] = true }
        }
        val sx = (x / cs).toInt().coerceIn(0, gw - 1)
        val sy = (y / cs).toInt().coerceIn(0, gh - 1)
        if (wall[sy * gw + sx]) return Result.OnLine

        // Scanline flood fill.
        val mask = BooleanArray(gw * gh)
        val stack = IntArray(gw * gh * 2 + 16)
        var sp = 0
        var count = 0
        var open = false
        fun push(px: Int, py: Int) { if (sp + 1 < stack.size) { stack[sp++] = px; stack[sp++] = py } }
        push(sx, sy)
        while (sp > 0) {
            val py = stack[--sp]
            val px0 = stack[--sp]
            if (mask[py * gw + px0] || wall[py * gw + px0]) continue
            var l = px0
            while (l > 0 && !wall[py * gw + l - 1] && !mask[py * gw + l - 1]) l--
            var r = px0
            while (r < gw - 1 && !wall[py * gw + r + 1] && !mask[py * gw + r + 1]) r++
            if (l == 0 || r == gw - 1 || py == 0 || py == gh - 1) open = true
            if (open) return Result.Open
            for (i in l..r) mask[py * gw + i] = true
            count += r - l + 1
            for (ny in intArrayOf(py - 1, py + 1)) {
                if (ny < 0 || ny >= gh) continue
                var i = l
                while (i <= r) {
                    // Seeds: the first free cell of each run in the neighbouring row.
                    if (!wall[ny * gw + i] && !mask[ny * gw + i]) {
                        push(i, ny)
                        while (i <= r && !wall[ny * gw + i] && !mask[ny * gw + i]) i++
                    } else i++
                }
            }
        }
        // Grow back by half the gap so the fill meets the line itself.
        var grown = mask
        val steps = if (reachGap > 0f) ceil(reachGap / cs).toInt().coerceAtMost(40) else 0
        repeat(steps) { grown = dilate(grown, gw, gh) }
        val cells = if (steps == 0) count else grown.count { it }
        if (cells * cs * cs < 16f) return Result.Tiny
        val ring = trace(grown, gw, gh) ?: return Result.Tiny
        val pts = simplify(ring, cs * 0.9f / cs)
        if (pts.size < 6) return Result.Tiny
        val poly = FloatArray(pts.size) { pts[it] * cs }
        return Result.Found(poly, abs(shoelace(poly)))
    }

    private fun drawWall(wall: BooleanArray, gw: Int, gh: Int, cs: Float, w: Wall, extra: Float) {
        val p = w.points
        val n = p.size / 2
        if (n == 0) return
        val r = max(w.width / 2f, cs * 0.75f) + extra
        val segs = if (w.closed && n > 2) n else n - 1
        if (n == 1) { mark(wall, gw, gh, cs, p[0], p[1], p[0], p[1], r); return }
        for (i in 0 until segs) {
            val j = (i + 1) % n
            mark(wall, gw, gh, cs, p[2 * i], p[2 * i + 1], p[2 * j], p[2 * j + 1], r)
        }
    }

    private fun mark(wall: BooleanArray, gw: Int, gh: Int, cs: Float, ax: Float, ay: Float, bx: Float, by: Float, r: Float) {
        val i0 = max(0, floor((min(ax, bx) - r) / cs).toInt()); val i1 = min(gw - 1, ceil((max(ax, bx) + r) / cs).toInt())
        val j0 = max(0, floor((min(ay, by) - r) / cs).toInt()); val j1 = min(gh - 1, ceil((max(ay, by) + r) / cs).toInt())
        val dx = bx - ax; val dy = by - ay
        val len2 = dx * dx + dy * dy
        val r2 = r * r
        for (j in j0..j1) {
            val cy = (j + 0.5f) * cs
            for (i in i0..i1) {
                val cx = (i + 0.5f) * cs
                val t = if (len2 == 0f) 0f else (((cx - ax) * dx + (cy - ay) * dy) / len2).coerceIn(0f, 1f)
                val ex = ax + t * dx - cx; val ey = ay + t * dy - cy
                if (ex * ex + ey * ey <= r2) wall[j * gw + i] = true
            }
        }
    }

    private fun dilate(src: BooleanArray, gw: Int, gh: Int): BooleanArray {
        val out = src.copyOf()
        for (j in 0 until gh) for (i in 0 until gw) {
            if (src[j * gw + i]) continue
            if ((i > 0 && src[j * gw + i - 1]) || (i < gw - 1 && src[j * gw + i + 1]) || (j > 0 && src[(j - 1) * gw + i]) || (j < gh - 1 && src[(j + 1) * gw + i])) out[j * gw + i] = true
        }
        return out
    }

    /** The outer edge of the filled cells as lattice points (cell units), region on the right of the walk. */
    private fun trace(m: BooleanArray, gw: Int, gh: Int): FloatArray? {
        fun f(x: Int, y: Int) = x in 0 until gw && y in 0 until gh && m[y * gw + x]
        var sx = -1; var sy = -1
        loop@ for (j in 0 until gh) for (i in 0 until gw) if (m[j * gw + i]) { sx = i; sy = j; break@loop }
        if (sx < 0) return null
        val out = ArrayList<Float>()
        var x = sx; var y = sy
        var d = 0 // 0 east, 1 south, 2 west, 3 north
        val dxs = intArrayOf(1, 0, -1, 0); val dys = intArrayOf(0, 1, 0, -1)
        var guard = 0
        do {
            out += x.toFloat(); out += y.toFloat()
            val a: Boolean; val b: Boolean
            when (d) {
                0 -> { a = f(x, y - 1); b = f(x, y) }
                1 -> { a = f(x, y); b = f(x - 1, y) }
                2 -> { a = f(x - 1, y); b = f(x - 1, y - 1) }
                else -> { a = f(x - 1, y - 1); b = f(x, y - 1) }
            }
            d = when {
                !b -> (d + 1) % 4 // turn right
                a -> (d + 3) % 4 // turn left
                else -> d
            }
            x += dxs[d]; y += dys[d]
            if (++guard > gw * gh * 4) return null
        } while (!(x == sx && y == sy))
        return out.toFloatArray()
    }

    /** Drops collinear lattice points, then Douglas-Peucker with tolerance [eps] (cell units). */
    private fun simplify(ring: FloatArray, eps: Float): FloatArray {
        val n = ring.size / 2
        if (n < 4) return ring
        // Cut the ring at point 0 and at the point farthest from it, simplify both halves.
        var far = 0; var best = -1f
        for (i in 1 until n) {
            val dx = ring[2 * i] - ring[0]; val dy = ring[2 * i + 1] - ring[1]
            val d = dx * dx + dy * dy
            if (d > best) { best = d; far = i }
        }
        val keep = BooleanArray(n)
        keep[0] = true; keep[far] = true
        dp(ring, 0, far, eps, keep)
        dpWrap(ring, far, n, eps, keep)
        val out = ArrayList<Float>()
        for (i in 0 until n) if (keep[i]) { out += ring[2 * i]; out += ring[2 * i + 1] }
        return out.toFloatArray()
    }

    private fun dp(p: FloatArray, from: Int, to: Int, eps: Float, keep: BooleanArray) {
        val stack = ArrayDeque<IntArray>()
        stack.addLast(intArrayOf(from, to))
        while (stack.isNotEmpty()) {
            val (a, b) = stack.removeLast()
            var idx = -1; var worst = eps
            for (i in a + 1 until b) {
                val d = distToLine(p[2 * i], p[2 * i + 1], p[2 * a], p[2 * a + 1], p[2 * b], p[2 * b + 1])
                if (d > worst) { worst = d; idx = i }
            }
            if (idx >= 0) { keep[idx] = true; stack.addLast(intArrayOf(a, idx)); stack.addLast(intArrayOf(idx, b)) }
        }
    }

    /** The half of the ring from [from] round the end to point 0. */
    private fun dpWrap(p: FloatArray, from: Int, n: Int, eps: Float, keep: BooleanArray) {
        // Unroll: indices from..n-1 then 0, as an array of points.
        val m = n - from + 1
        val tmp = FloatArray(m * 2)
        for (k in 0 until m) { val i = (from + k) % n; tmp[2 * k] = p[2 * i]; tmp[2 * k + 1] = p[2 * i + 1] }
        val k2 = BooleanArray(m)
        k2[0] = true; k2[m - 1] = true
        dp(tmp, 0, m - 1, eps, k2)
        for (k in 0 until m) if (k2[k]) keep[(from + k) % n] = true
    }

    private fun distToLine(px: Float, py: Float, ax: Float, ay: Float, bx: Float, by: Float): Float {
        val dx = bx - ax; val dy = by - ay
        val l2 = dx * dx + dy * dy
        if (l2 == 0f) return sqrt((px - ax) * (px - ax) + (py - ay) * (py - ay))
        val t = (((px - ax) * dx + (py - ay) * dy) / l2).coerceIn(0f, 1f)
        val ex = ax + t * dx - px; val ey = ay + t * dy - py
        return sqrt(ex * ex + ey * ey)
    }

    private fun shoelace(p: FloatArray): Float {
        var s = 0f
        val n = p.size / 2
        for (i in 0 until n) {
            val j = (i + 1) % n
            s += p[2 * i] * p[2 * j + 1] - p[2 * j] * p[2 * i + 1]
        }
        return s / 2f
    }
}
