package app.anotelly.core.ui

import app.anotelly.core.model.Rect
import kotlin.math.abs

/** Counts of work snapping does, so a test can check a move event stays bounded and never reads strokes. */
object SnapStats {
    var comparisons = 0
    var targetsBuilt = 0
    var strokeBoundsRead = 0
    fun reset() { comparisons = 0; targetsBuilt = 0; strokeBoundsRead = 0 }
}

/** The moved selection after snapping, and the guide lines to show (page units). */
class SnapResult(val dx: Float, val dy: Float, val guideX: List<Float>, val guideY: List<Float>) {
    val snapped get() = guideX.isNotEmpty() || guideY.isNotEmpty()
}

/**
 * Snap targets for one drag, worked out once when it starts: the page edges and middle, the edges and
 * centres of the other things on the page, and equal spacing between neighbours. A move event only
 * searches the sorted target lists (a handful of comparisons), never the strokes.
 */
class SnapContext private constructor(
    private val self: Rect,
    private val xs: FloatArray,
    private val ys: FloatArray,
    private val others: List<Rect>,
) {
    /** [dx], [dy] is the raw move in page units; [tol] how far a target may be to catch (page units). */
    fun snap(dx: Float, dy: Float, tol: Float): SnapResult {
        val moved = Rect(self.left + dx, self.top + dy, self.right + dx, self.bottom + dy)
        val gx = ArrayList<Float>(); val gy = ArrayList<Float>()
        var ax = adjust(xs, moved.left, (moved.left + moved.right) / 2, moved.right, tol, gx)
        var ay = adjust(ys, moved.top, (moved.top + moved.bottom) / 2, moved.bottom, tol, gy)
        if (ax == null) ax = spacing(moved, tol, horizontal = true, gx)
        if (ay == null) ay = spacing(moved, tol, horizontal = false, gy)
        return SnapResult(dx + (ax ?: 0f), dy + (ay ?: 0f), gx, gy)
    }

    /** The shift that puts the nearest of three edges on a target, or null. */
    private fun adjust(targets: FloatArray, a: Float, b: Float, c: Float, tol: Float, guides: MutableList<Float>): Float? {
        var best = tol + 1f; var shift = 0f; var at = 0f
        for (edge in floatArrayOf(a, b, c)) {
            val t = nearest(targets, edge, tol) ?: continue
            val d = t - edge
            if (abs(d) < abs(best)) { best = d; shift = d; at = t }
        }
        if (abs(best) > tol) return null
        guides += at
        return shift
    }

    /** Equal spacing: the moved box sits midway between the nearest neighbour on each side. */
    private fun spacing(m: Rect, tol: Float, horizontal: Boolean, guides: MutableList<Float>): Float? {
        var before: Rect? = null; var after: Rect? = null
        var scanned = 0
        for (o in others) {
            if (++scanned > MAX_SCAN) break
            SnapStats.comparisons++
            val crosses = if (horizontal) o.top <= m.bottom && o.bottom >= m.top else o.left <= m.right && o.right >= m.left
            if (!crosses) continue
            if (horizontal) {
                if (o.right <= m.left && (before == null || o.right > before.right)) before = o
                if (o.left >= m.right && (after == null || o.left < after.left)) after = o
            } else {
                if (o.bottom <= m.top && (before == null || o.bottom > before.bottom)) before = o
                if (o.top >= m.bottom && (after == null || o.top < after.top)) after = o
            }
        }
        if (before == null || after == null) return null
        val gapBefore = if (horizontal) m.left - before.right else m.top - before.bottom
        val gapAfter = if (horizontal) after.left - m.right else after.top - m.bottom
        val shift = (gapAfter - gapBefore) / 2f
        if (abs(shift) > tol) return null
        if (horizontal) { guides += before.right + (gapBefore + shift); guides += after.left - (gapAfter - shift) }
        else { guides += before.bottom + (gapBefore + shift); guides += after.top - (gapAfter - shift) }
        return shift
    }

    companion object {
        private const val MAX_SCAN = 64
        private const val MAX_BOXES = 512

        /** Nearest value of sorted [t] to [v] within [tol], or null. Binary search: O(log n) comparisons. */
        internal fun nearest(t: FloatArray, v: Float, tol: Float): Float? {
            if (t.isEmpty()) return null
            var lo = 0; var hi = t.size - 1
            while (lo < hi) { SnapStats.comparisons++; val mid = (lo + hi) ushr 1; if (t[mid] < v) lo = mid + 1 else hi = mid }
            var best: Float? = null; var bd = tol
            for (i in maxOf(0, lo - 1)..minOf(t.size - 1, lo)) { SnapStats.comparisons++; val d = abs(t[i] - v); if (d <= bd) { bd = d; best = t[i] } }
            return best
        }

        /**
         * Targets for dragging the selection of [pageId] whose box is [self]. Null when snapping is off for
         * it: elements and groups of elements follow [SelectPrefs.snapElements]; loose ink and groups holding ink [SelectPrefs.snapInk].
         * Strokes are only looked at (by their stored bounds) when ink snapping is on.
         */
        fun build(editor: EditorState, sel: Selection, self: Rect): SnapContext? {
            val prefs = editor.tools.selectPrefs
            val hasInk = sel.strokeIds.isNotEmpty() || sel.splits.isNotEmpty()
            if (if (hasInk) !prefs.snapInk else !prefs.snapElements) return null
            val page = editor.state.page(sel.pageId) ?: return null
            SnapStats.targetsBuilt++
            val boxes = ArrayList<Rect>()
            for (e in editor.state.drawnElements(sel.pageId)) if (e.id !in sel.elementIds) boxes += e.bounds
            if (prefs.snapInk && boxes.size < MAX_BOXES) {
                for (s in editor.state.visibleStrokes(sel.pageId)) {
                    if (boxes.size >= MAX_BOXES) break
                    if (s.id in sel.strokeIds || s.points.size == 0) continue
                    SnapStats.strokeBoundsRead++
                    boxes += s.bounds()
                }
            }
            val xs = ArrayList<Float>(); val ys = ArrayList<Float>()
            xs += 0f; xs += page.width / 2; xs += page.width
            ys += 0f; ys += page.height / 2; ys += page.height
            for (b in boxes) { xs += b.left; xs += (b.left + b.right) / 2; xs += b.right; ys += b.top; ys += (b.top + b.bottom) / 2; ys += b.bottom }
            return SnapContext(self, xs.toFloatArray().also { it.sort() }, ys.toFloatArray().also { it.sort() }, boxes)
        }
    }
}
