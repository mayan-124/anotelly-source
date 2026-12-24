package app.anotelly.core.ui

import app.anotelly.core.storage.CachedWord
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sqrt

/** Reads printed text in a picture, on the device. Word boxes are shares of the picture's width and height. */
interface PictureReader { suspend fun read(picture: ByteArray): List<CachedWord> }

enum class ScanLook(val label: String) { Document("Document"), Ink("Black and white"), Grey("Grey"), Colour("Colour"), Photo("As it is") }

/** Finds a sheet of paper in a photo and makes it look like one (docs/features/scan-and-text-in-pictures.md). */
object Paper {
    private const val SMALL = 320

    /** The sheet's corners, clockwise from top left as shares of the picture, or null when no sheet stands out. */
    fun find(p: Pixels): List<Float>? {
        val k = max(1f, max(p.width, p.height) / SMALL.toFloat())
        val w = max(8, (p.width / k).toInt()); val h = max(8, (p.height / k).toInt())
        // How white a spot is: bright and without colour. Wood and cloth are often bright too, but not white.
        val white = FloatArray(w * h)
        for (y in 0 until h) for (x in 0 until w) {
            var r = 0; var g = 0; var b = 0; var n = 0
            val x0 = (x * k).toInt(); val y0 = (y * k).toInt(); val step = max(1, (k / 3).toInt())
            var yy = y0; while (yy < min(p.height, ceil((y + 1) * k).toInt())) { var xx = x0; while (xx < min(p.width, ceil((x + 1) * k).toInt())) { val c = p.data[yy * p.width + xx]; r += c shr 16 and 255; g += c shr 8 and 255; b += c and 255; n++; xx += step }; yy += step }
            if (n == 0) continue
            r /= n; g /= n; b /= n
            white[y * w + x] = r * .3f + g * .59f + b * .11f - .6f * (max(r, max(g, b)) - min(r, min(g, b)))
        }
        val soft = blur(blur(white, w, h), w, h)
        val sorted = soft.copyOf().also { it.sort() }
        val lo = sorted[sorted.size / 50]; val hi = sorted[sorted.size * 49 / 50]
        if (hi - lo < 14) return null
        var best: FloatArray? = null; var bestScore = 0f
        for (i in 2..17) {
            val t = lo + (hi - lo) * i / 20f
            val blob = largest(BooleanArray(w * h) { soft[it] > t }, w, h) ?: continue
            if (blob.size < w * h / 10) continue
            val hull = hull(blob, w)
            val quad = quad(hull) ?: continue
            val area = area(quad)
            if (area > w * h * .985f || area < w * h * .1f) continue
            val hullFit = area(hull) / area; val filled = blob.size / area
            if (hullFit < .88f || filled < .6f) continue
            // The sides of a real sheet lie on a step from light to dark.
            val step = sides(quad, soft, w, h) / (hi - lo)
            val score = hullFit.pow(4) * min(1f, filled) * (step + .02f) * sqrt(area / (w * h))
            if (score > bestScore) { bestScore = score; best = quad }
        }
        val q = best ?: return null
        val pts = (0 until 4).map { q[it * 2] / w to q[it * 2 + 1] / h }
        // Clockwise already; the first is the one nearest the top left.
        val first = pts.indices.minByOrNull { pts[it].first * p.width + pts[it].second * p.height }!!
        return (0 until 4).flatMap { pts[(first + it) % 4].let { (x, y) -> listOf(x.coerceIn(0f, 1f), y.coerceIn(0f, 1f)) } }
    }

    /** The corners a hair further in, so that no rim of the table is left along the edges. */
    fun inside(q: List<Float>, by: Float = .012f): List<Float> {
        val cx = (q[0] + q[2] + q[4] + q[6]) / 4; val cy = (q[1] + q[3] + q[5] + q[7]) / 4
        return q.mapIndexed { i, v -> v + ((if (i % 2 == 0) cx else cy) - v) * by }
    }

    private fun blur(a: FloatArray, w: Int, h: Int): FloatArray {
        val out = FloatArray(a.size)
        for (y in 0 until h) for (x in 0 until w) { var s = 0f; var n = 0; for (yy in max(0, y - 1)..min(h - 1, y + 1)) for (xx in max(0, x - 1)..min(w - 1, x + 1)) { s += a[yy * w + xx]; n++ }; out[y * w + x] = s / n }
        return out
    }

    private fun largest(on: BooleanArray, w: Int, h: Int): IntArray? {
        val seen = BooleanArray(on.size); val stack = IntArray(on.size); var best: IntArray? = null
        for (s in on.indices) {
            if (!on[s] || seen[s]) continue
            val found = ArrayList<Int>(); var top = 0; stack[top++] = s; seen[s] = true
            while (top > 0) {
                val i = stack[--top]; found += i; val x = i % w; val y = i / w
                if (x > 0 && on[i - 1] && !seen[i - 1]) { seen[i - 1] = true; stack[top++] = i - 1 }
                if (x < w - 1 && on[i + 1] && !seen[i + 1]) { seen[i + 1] = true; stack[top++] = i + 1 }
                if (y > 0 && on[i - w] && !seen[i - w]) { seen[i - w] = true; stack[top++] = i - w }
                if (y < h - 1 && on[i + w] && !seen[i + w]) { seen[i + w] = true; stack[top++] = i + w }
            }
            if (found.size > (best?.size ?: 0)) best = found.toIntArray()
        }
        return best
    }

    /** Clockwise on screen (y down). Pixels count as squares. */
    private fun hull(blob: IntArray, w: Int): FloatArray {
        val left = HashMap<Int, Int>(); val right = HashMap<Int, Int>()
        for (i in blob) { val x = i % w; val y = i / w; if (x < (left[y] ?: Int.MAX_VALUE)) left[y] = x; if (x > (right[y] ?: -1)) right[y] = x }
        val pts = ArrayList<Pair<Float, Float>>()
        for ((y, x) in left) { pts += x.toFloat() to y.toFloat(); pts += x.toFloat() to y + 1f }
        for ((y, x) in right) { pts += x + 1f to y.toFloat(); pts += x + 1f to y + 1f }
        pts.sortWith(compareBy({ it.first }, { it.second }))
        fun half(l: List<Pair<Float, Float>>): List<Pair<Float, Float>> { val o = ArrayList<Pair<Float, Float>>(); for (p in l) { while (o.size > 1 && turn(o[o.size - 2], o[o.size - 1], p) <= 0) o.removeAt(o.size - 1); o += p }; return o.dropLast(1) }
        return (half(pts) + half(pts.reversed())).flatMap { listOf(it.first, it.second) }.toFloatArray()
    }
    private fun turn(a: Pair<Float, Float>, b: Pair<Float, Float>, c: Pair<Float, Float>) = (b.first - a.first) * (c.second - a.second) - (b.second - a.second) * (c.first - a.first)
    private fun area(q: FloatArray): Float { var s = 0f; val n = q.size / 2; for (i in 0 until n) { val j = (i + 1) % n; s += q[i * 2] * q[j * 2 + 1] - q[j * 2] * q[i * 2 + 1] }; return abs(s) / 2 }

    /** Takes away one side after the other, always the one whose neighbours then meet with the least added, until four are left. */
    private fun quad(hull: FloatArray): FloatArray? {
        val pts = (0 until hull.size / 2).map { hull[it * 2] to hull[it * 2 + 1] }.toMutableList()
        if (pts.size < 4) return null
        while (pts.size > 4) {
            var at = -1; var least = Float.MAX_VALUE; var meet = 0f to 0f
            for (i in pts.indices) {
                val n = pts.size; val a = pts[(i + n - 1) % n]; val b = pts[i]; val c = pts[(i + 1) % n]; val d = pts[(i + 2) % n]
                val rx = b.first - a.first; val ry = b.second - a.second; val sx = c.first - d.first; val sy = c.second - d.second
                val det = rx * sy - ry * sx
                if (abs(det) < 1e-4f) continue
                val t = ((d.first - a.first) * sy - (d.second - a.second) * sx) / det; val u = ((d.first - a.first) * ry - (d.second - a.second) * rx) / det
                if (t < 1f || u < 1f) continue
                val m = a.first + rx * t to a.second + ry * t
                val add = abs(turn(b, m, c)) / 2
                if (add < least) { least = add; at = i; meet = m }
            }
            if (at < 0) return null
            pts[at] = meet; pts.removeAt((at + 1) % pts.size)
        }
        return pts.flatMap { listOf(it.first, it.second) }.toFloatArray()
    }

    private fun sides(q: FloatArray, a: FloatArray, w: Int, h: Int): Float {
        val c = (0 until 4).map { q[it * 2] }.average().toFloat() to (0 until 4).map { q[it * 2 + 1] }.average().toFloat()
        var weakest = Float.MAX_VALUE; var all = 0f
        for (i in 0 until 4) {
            val x0 = q[i * 2]; val y0 = q[i * 2 + 1]; val x1 = q[(i + 1) % 4 * 2]; val y1 = q[(i + 1) % 4 * 2 + 1]
            val len = max(1f, hypot(x1 - x0, y1 - y0)); var nx = (y1 - y0) / len; var ny = -(x1 - x0) / len
            if ((c.first - x0) * nx + (c.second - y0) * ny < 0) { nx = -nx; ny = -ny }
            var s = 0f; var n = 0
            for (j in 2..18) {
                val x = x0 + (x1 - x0) * j / 20; val y = y0 + (y1 - y0) * j / 20
                fun at(d: Float): Float? { val xx = (x + nx * d).toInt(); val yy = (y + ny * d).toInt(); return if (xx in 0 until w && yy in 0 until h) a[yy * w + xx] else null }
                val inside = at(4f) ?: continue; val outside = at(-3f) ?: continue
                s += inside - outside; n++
            }
            // A side along the edge of the photo has nothing beyond it to compare with.
            val v = if (n == 0) 6f else s / n
            weakest = min(weakest, v); all += v / 4
        }
        return max(0f, weakest * .6f + all * .4f)
    }

    /** Evens out shadows and lamp light, and makes the paper white and the ink dark. [strength] is 0 to 1. */
    fun clean(p: Pixels, look: ScanLook, strength: Float): Pixels {
        if (look == ScanLook.Photo) return p
        val cell = max(8, max(p.width, p.height) / 40); val cw = (p.width + cell - 1) / cell; val ch = (p.height + cell - 1) / cell
        val light = Array(3) { FloatArray(cw * ch) }
        val lum = IntArray(256)
        for (cy in 0 until ch) for (cx in 0 until cw) {
            lum.fill(0); var n = 0
            val xs = cx * cell until min(p.width, (cx + 1) * cell); val ys = cy * cell until min(p.height, (cy + 1) * cell)
            for (y in ys step 2) for (x in xs step 2) { lum[luma(p.data[y * p.width + x])]++; n++ }
            var cut = 255; var over = 0; while (cut > 0 && over + lum[cut] < n / 4 + 1) { over += lum[cut]; cut-- }
            var r = 0L; var g = 0L; var b = 0L; var m = 0
            for (y in ys step 2) for (x in xs step 2) { val c = p.data[y * p.width + x]; if (luma(c) >= cut) { r += c shr 16 and 255; g += c shr 8 and 255; b += c and 255; m++ } }
            val i = cy * cw + cx; light[0][i] = r.toFloat() / m; light[1][i] = g.toFloat() / m; light[2][i] = b.toFloat() / m
        }
        // A dark picture on the page is not a shadow: such spots take the light of the paper around them.
        for (ch3 in 0 until 3) { var a = light[ch3]; repeat(3) { a = grow(a, cw, ch) }; light[ch3] = blur(blur(a, cw, ch), cw, ch) }
        val s = strength.coerceIn(0f, 1f); val white = .97f - .17f * s; val black = .04f + .26f * s; val cutAt = .5f + .3f * s
        val out = IntArray(p.data.size)
        for (y in 0 until p.height) {
            val gy = ((y + .5f) / cell - .5f).coerceIn(0f, ch - 1f); val y0 = gy.toInt(); val y1 = min(ch - 1, y0 + 1); val fy = gy - y0
            for (x in 0 until p.width) {
                val gx = ((x + .5f) / cell - .5f).coerceIn(0f, cw - 1f); val x0 = gx.toInt(); val x1 = min(cw - 1, x0 + 1); val fx = gx - x0
                fun lit(a: FloatArray) = (a[y0 * cw + x0] * (1 - fx) + a[y0 * cw + x1] * fx) * (1 - fy) + (a[y1 * cw + x0] * (1 - fx) + a[y1 * cw + x1] * fx) * fy
                val c = p.data[y * p.width + x]
                val r0 = (c shr 16 and 255) / 255f; val g0 = (c shr 8 and 255) / 255f; val b0 = (c and 255) / 255f
                val r = min(1f, r0 * 255 / max(24f, lit(light[0]))); val g = min(1f, g0 * 255 / max(24f, lit(light[1]))); val b = min(1f, b0 * 255 / max(24f, lit(light[2])))
                fun level(v: Float) = ((v - black) / (white - black)).coerceIn(0f, 1f)
                fun put(r: Float, g: Float, b: Float) = (255 shl 24) or ((r * 255 + .5f).toInt() shl 16) or ((g * 255 + .5f).toInt() shl 8) or (b * 255 + .5f).toInt()
                val grey = r * .3f + g * .59f + b * .11f
                out[y * p.width + x] = when (look) {
                    ScanLook.Document -> put(level(r), level(g), level(b))
                    ScanLook.Grey -> level(grey).let { put(it, it, it) }
                    ScanLook.Ink -> ((grey - cutAt) / .08f + .5f).coerceIn(0f, 1f).let { put(it, it, it) }
                    else -> { val m = .4f + .6f * s; put(r0 + (r - r0) * m, g0 + (g - g0) * m, b0 + (b - b0) * m) }
                }
            }
        }
        return Pixels(p.width, p.height, out)
    }
    private fun luma(c: Int) = ((c shr 16 and 255) * 77 + (c shr 8 and 255) * 151 + (c and 255) * 28) shr 8
    private fun grow(a: FloatArray, w: Int, h: Int) = FloatArray(a.size) { i ->
        val x = i % w; val y = i / w; var m = 0f; var s = 0f; var n = 0
        for (yy in max(0, y - 1)..min(h - 1, y + 1)) for (xx in max(0, x - 1)..min(w - 1, x + 1)) { val v = a[yy * w + xx]; m = max(m, v); s += v; n++ }
        if (a[i] < m * .8f) m else max(a[i], s / n)
    }
}
