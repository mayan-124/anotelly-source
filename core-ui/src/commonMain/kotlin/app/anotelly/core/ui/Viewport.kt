package app.anotelly.core.ui

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.anotelly.core.model.PageInfo
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/**
 * Pages stacked vertically in "document" units (= page units), each centred horizontally.
 * Page i spans x in [left(i), left(i) + width] and y in [top(i), top(i) + height].
 */
class PageLayout(pages: List<PageInfo>) {
    val ids: List<String> = pages.map { it.id }
    val widths = FloatArray(pages.size) { pages[it].width }
    val heights = FloatArray(pages.size) { pages[it].height }
    val tops = FloatArray(pages.size)
    val maxWidth: Float = (pages.maxOfOrNull { it.width } ?: 595f) + 2 * GAP
    val totalHeight: Float
    /** The widest page is a whiteboard: "fit width" is then the width of a sheet of A4, the size one writes at. */
    val board: Boolean = pages.any(app.anotelly.core.model.Board::isBoard)
    private val orderedRows: Boolean
    private val minDocumentGap: Double

    init {
        var y = GAP
        var ordered = true
        var minGap = GAP.toDouble()
        for (i in pages.indices) {
            tops[i] = y
            val h = heights[i]
            y += h + GAP
            if (h < 0f || !h.isFinite() || !y.isFinite()) ordered = false
            // Measure the actual gap after accumulating Float tops, not the nominal 24 units.
            if (i < pages.lastIndex) minGap = minOf(minGap, y.toDouble() - (tops[i].toDouble() + h.toDouble()))
        }
        totalHeight = y
        orderedRows = ordered
        minDocumentGap = minGap
    }

    val size get() = ids.size
    fun left(i: Int) = (maxWidth - widths[i]) / 2f
    // Positional scrolling never needs this map. Build it once when an editor overlay starts resolving IDs.
    private val indexById by lazy {
        buildMap(ids.size) {
            ids.forEachIndexed { index, id -> if (id !in this) put(id, index) }
        }
    }

    fun indexOf(id: String): Int = indexById[id] ?: -1

    /** Candidates using the exact old screen-space top/bottom arithmetic, including touching edges. */
    internal fun rowsToDraw(scale: Float, offsetY: Float, screenHeight: Float, probe: (() -> Unit)? = null): IntRange {
        if (!orderedRows || !scale.isFinite() || scale <= 0f || !offsetY.isFinite() ||
            !screenHeight.isFinite() || screenHeight < 0f) return 0 until size
        // Draw rounds top * scale + offset and height * scale separately, then adds them.
        // If Float error might consume the gap on both sides, bottoms need not be ordered
        // even with positive page heights. In that case let the existing canvas test every row.
        val extent = totalHeight.toDouble() * scale + abs(offsetY.toDouble())
        val edgeError = extent / 1_048_576.0 + 8.0 * Float.MIN_VALUE
        if (extent > Float.MAX_VALUE.toDouble() / 2.0 || minDocumentGap * scale <= 2.0 * edgeError) return 0 until size
        val first = rowCut(size) { i ->
            probe?.invoke()
            (tops[i] * scale + offsetY) + heights[i] * scale < 0f
        }
        val end = rowCut(size, first) { i ->
            probe?.invoke()
            tops[i] * scale + offsetY <= screenHeight
        }
        return first until end
    }

    private inline fun rowCut(end: Int, start: Int = 0, before: (Int) -> Boolean): Int {
        var lo = start
        var hi = end
        while (lo < hi) {
            val mid = lo + (hi - lo) / 2
            if (before(mid)) lo = mid + 1 else hi = mid
        }
        return lo
    }

    /** Page whose vertical band (including half the gaps) holds [docY]. */
    fun pageAtY(docY: Float): Int {
        if (size == 0) return -1
        // Binary search: the band ends grow with the index.
        var lo = 0
        var hi = size - 1
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (docY < tops[mid] + heights[mid] + GAP / 2) hi = mid else lo = mid + 1
        }
        return lo
    }

    companion object {
        const val GAP = 24f
    }
}

/** Zoom and pan of the page stack. Screen = doc * scale + offset. */
@Stable
class Viewport {
    var scale by mutableFloatStateOf(1f)
        private set
    var offsetX by mutableFloatStateOf(0f)
        private set
    var offsetY by mutableFloatStateOf(0f)
        private set
    var layout by mutableStateOf(PageLayout(emptyList()))
        private set
    var viewWidth = 0f
        private set
    var viewHeight = 0f
        private set

    private var initialised = false

    /**
     * How much of the bottom of the view something covers (the on-screen keyboard while text is typed): the end of the
     * notebook can then be scrolled up past it. Setting it back to 0 returns the view to its usual limits.
     */
    var bottomCover = 0f
        set(value) {
            val less = value < field
            field = value.coerceAtLeast(0f)
            if (less) clamp()
        }

    /** How much of the top of the view something covers (the floating bars): pages start under it and can be pulled clear of it. */
    var topCover = 0f
        set(value) {
            val by = value.coerceAtLeast(0f) - field; field = value.coerceAtLeast(0f)
            // At the head of the notebook the page moves with it; elsewhere nothing jumps.
            if (by != 0f && initialised) { if (offsetY > -PageLayout.GAP * scale && !layout.board && !isMoving) offsetY = headOffset(); clamp() }
        }
    /** How much of the left of the view the notebook tabs take: pages begin beside them. A whiteboard has no edge and gives no room. */
    var leftCover = 0f
        set(value) {
            val v = value.coerceAtLeast(0f); if (v == field) return
            if (!initialised || layout.board) { field = v; return }
            stopMotion()
            val rel = relativeZoom; val middle = toDocY(viewHeight / 2); val head = offsetY >= -0.5f
            field = v; scale = (fitScale * rel).coerceIn(minScale, maxScale)
            if (!head) offsetY = viewHeight / 2 - middle * scale else if (topCover > 0f) offsetY = headOffset()
            clamp()
        }
    private val left get() = if (layout.board) 0f else leftCover.coerceAtMost(viewWidth / 3)
    /** Where the head of the notebook rests: just below what covers the top. */
    private fun headOffset() = max(topCover - PageLayout.GAP / 2 * scale, 0f)
    /** Animated zoom and fling are on (the settings turn them off; then every move is immediate). */
    var animationsEnabled = true
    var flingEnabled = true

    private var anim: ViewAnimation? = null
    private var fling: Fling? = null
    private var pendingMemory: ViewMemory? = null

    /** True while an animation or a fling is running (the page area keeps ticking then). */
    var isMoving by mutableStateOf(false)
        private set

    /** Scale at which the widest page fills the view width; on a whiteboard, at which an A4 sheet would. */
    val fitScale: Float get() = if (viewWidth <= 0f) 1f else (viewWidth - left) / if (layout.board) BOARD_REFERENCE else layout.maxWidth
    /** On a whiteboard, far enough out to see all of it. */
    val minScale get() = if (layout.board) minOf(fitScale * MIN_RELATIVE, viewWidth / layout.maxWidth * 0.95f, viewHeight / layout.totalHeight * 0.95f) else fitScale * MIN_RELATIVE
    val maxScale get() = fitScale * MAX_RELATIVE

    /** Zoom relative to fit-width, e.g. 1.0 = page width fills the screen. */
    val relativeZoom get() = scale / fitScale

    fun setLayout(pages: List<PageInfo>) {
        layout = PageLayout(pages)
        clamp()
    }

    /**
     * New canvas size (first layout, window maximised or snapped, tablet turned). The zoom stays the
     * same relative to fit-width. At the top of the notebook the view stays at the top; elsewhere the
     * point in the middle stays in the middle, without opening an empty band that was not there.
     */
    fun setViewSize(width: Float, height: Float) {
        if (width <= 0f || height <= 0f) return
        if (width == viewWidth && height == viewHeight) return
        stopMotion()
        if (!initialised) {
            viewWidth = width
            viewHeight = height
            scale = fitScale
            offsetY = headOffset()
            if (layout.board) { offsetX = viewWidth / 2 - layout.maxWidth / 2 * scale; offsetY = viewHeight / 2 - layout.totalHeight / 2 * scale }
            initialised = true
            clamp()
            pendingMemory?.let { pendingMemory = null; applyMemory(it) }
            return
        }
        val rel = relativeZoom
        val centreDocX = toDocX(viewWidth / 2)
        val centreDocY = toDocY(viewHeight / 2)
        val topBand = max(0f, offsetY)
        val bottomBand = max(0f, viewHeight - (offsetY + layout.totalHeight * scale))
        val atTop = offsetY >= -0.5f; val atHead = topCover > 0f && atTop
        viewWidth = width
        viewHeight = height
        scale = fitScale * rel
        offsetX = viewWidth / 2 - centreDocX * scale
        offsetY = if (atHead) {
            headOffset()
        } else if (atTop) {
            topBand
        } else {
            val lowest = min(0f, viewHeight - layout.totalHeight * scale) - bottomBand
            (viewHeight / 2 - centreDocY * scale).coerceAtLeast(lowest).coerceAtMost(0f)
        }
        clamp()
    }

    fun toDocX(sx: Float) = (sx - offsetX) / scale
    fun toDocY(sy: Float) = (sy - offsetY) / scale
    fun toScreenX(dx: Float) = dx * scale + offsetX
    fun toScreenY(dy: Float) = dy * scale + offsetY

    // ---- Page space <-> screen space ----
    // Strokes are stored in page units relative to their page's top-left corner. On screen,
    // page i is drawn as: screen = page * scale + pageOrigin(i). These helpers are the only
    // place that relation is written down; saving uses screenToPage*, drawing pageToScreen*.

    /** Screen x of page [index]'s left edge. */
    fun pageOriginX(index: Int) = toScreenX(layout.left(index))

    /** Screen y of page [index]'s top edge. */
    fun pageOriginY(index: Int) = toScreenY(layout.tops[index])

    /** Vertical window for the actual canvas. Keep horizontal clipping at each page. */
    fun rowsToDraw(screenHeight: Float = viewHeight): IntRange = layout.rowsToDraw(scale, offsetY, screenHeight)

    /** Page whose band holds screen y [sy] (strokes belong to the page they start on). */
    fun pageAtScreenY(sy: Float): Int = layout.pageAtY(toDocY(sy))

    fun screenToPageX(index: Int, sx: Float) = (sx - pageOriginX(index)) / scale
    fun screenToPageY(index: Int, sy: Float) = (sy - pageOriginY(index)) / scale
    fun pageToScreenX(index: Int, px: Float) = px * scale + pageOriginX(index)
    fun pageToScreenY(index: Int, py: Float) = py * scale + pageOriginY(index)

    /** Index of the page under the centre of the view. */
    /** Pages that are on screen at all (at least one row of them shows), first to last; empty with no pages. */
    fun visiblePages(): IntRange {
        if (layout.size == 0 || viewHeight <= 0f) return IntRange.EMPTY
        val first = layout.pageAtY(toDocY(0f))
        val last = layout.pageAtY(toDocY(viewHeight))
        return first..maxOf(first, last)
    }

    val currentPage: Int get() = layout.pageAtY(toDocY(viewHeight / 2))

    // ---- Direct changes (finger, pen, wheel). They stop any running animation or fling. ----

    fun pan(dx: Float, dy: Float) {
        stopMotion()
        offsetX += dx
        offsetY += dy
        clamp()
    }

    /** Zooms by [factor] keeping the screen point ([fx], [fy]) fixed. */
    fun zoomBy(factor: Float, fx: Float, fy: Float) {
        stopMotion()
        val newScale = (scale * factor).coerceIn(minScale, maxScale)
        val f = newScale / scale
        offsetX = fx - (fx - offsetX) * f
        offsetY = fy - (fy - offsetY) * f
        scale = newScale
        clamp()
    }

    fun setTransform(scale: Float, offsetX: Float, offsetY: Float) {
        stopMotion()
        this.scale = scale.coerceIn(minScale, maxScale)
        this.offsetX = offsetX
        this.offsetY = offsetY
        clamp()
    }

    fun resetZoom() {
        stopMotion()
        val centreDocY = toDocY(viewHeight / 2)
        scale = fitScale
        offsetY = viewHeight / 2 - centreDocY * scale
        clamp()
    }

    /** Scrolls so page [index] starts at the top of the view. */
    fun scrollToPage(index: Int) {
        if (index !in 0 until layout.size) return
        stopMotion()
        offsetY = topCover - (layout.tops[index] - PageLayout.GAP / 2) * scale
        clamp()
    }

    // ---- Zoom targets (animated when allowed) ----

    /** Scale at which page [index] fits the view in both directions (with a small margin). */
    fun fitPageScale(index: Int): Float {
        if (index !in 0 until layout.size || viewWidth <= 0f) return fitScale
        val w = layout.widths[index] + PageLayout.GAP
        val h = layout.heights[index] + PageLayout.GAP
        return minOf((viewWidth - left) / w, (viewHeight - topCover) / h).coerceIn(minScale, maxScale)
    }

    /** The widest page fills the view width; the point in the middle of the view stays there. */
    fun fitWidth(animated: Boolean = true) {
        if (viewWidth <= 0f) return
        val cy = toDocY(viewHeight / 2)
        moveTo(fitScale, if (layout.board) toDocX(viewWidth / 2) else layout.maxWidth / 2, cy, viewWidth / 2, viewHeight / 2, animated)
    }

    /** Page [index] (default: the current one) fits the view completely and is centred. */
    fun fitPage(index: Int = currentPage, animated: Boolean = true) {
        if (index !in 0 until layout.size || viewWidth <= 0f) return
        val s = fitPageScale(index)
        moveTo(s, layout.left(index) + layout.widths[index] / 2, layout.tops[index] + layout.heights[index] / 2, viewWidth / 2, (viewHeight + topCover) / 2, animated)
    }

    /** Page [index]'s [box] (page units) fills the view, never larger than writing size and a half. */
    fun fitBox(index: Int, box: app.anotelly.core.model.Rect, animated: Boolean = true) {
        if (index !in 0 until layout.size || viewWidth <= 0f) return
        val s = minOf(viewWidth / box.width.coerceAtLeast(1f), viewHeight / box.height.coerceAtLeast(1f), fitScale * 1.5f).coerceIn(minScale, maxScale)
        moveTo(s, layout.left(index) + (box.left + box.right) / 2, layout.tops[index] + (box.top + box.bottom) / 2, viewWidth / 2, viewHeight / 2, animated)
    }

    /** Zoom to [rel] (1 = fit width) keeping the screen point ([fx], [fy]) fixed. */
    fun zoomTo(rel: Float, fx: Float = viewWidth / 2, fy: Float = viewHeight / 2, animated: Boolean = true) {
        if (viewWidth <= 0f || !rel.isFinite()) return
        moveTo((fitScale * rel).coerceIn(minScale, maxScale), toDocX(fx), toDocY(fy), fx, fy, animated)
    }

    /** A zoom step ([factor] > 1 in) about ([fx], [fy]). */
    fun zoomStep(factor: Float, fx: Float = viewWidth / 2, fy: Float = viewHeight / 2, animated: Boolean = true) {
        moveTo((targetScale() * factor).coerceIn(minScale, maxScale), toDocX(fx), toDocY(fy), fx, fy, animated)
    }

    /** Brings page point ([px], [py]) of page [index] to the middle of the view (zoom unchanged). */
    fun centerOn(index: Int, px: Float, py: Float, animated: Boolean = true) {
        if (index !in 0 until layout.size) return
        moveTo(targetScale(), toDocX(pageToScreenX(index, px)), toDocY(pageToScreenY(index, py)), viewWidth / 2, viewHeight / 2, animated)
    }

    /** Scrolls so that page [index]'s point [py] (page units) is a little under the top of the view. */
    fun goTo(index: Int, py: Float, animated: Boolean = true) {
        if (index !in 0 until layout.size) return
        val s = targetScale()
        moveTo(s, toDocX(viewWidth / 2), layout.tops[index] + (py - 28f).coerceAtLeast(-PageLayout.GAP / 2) + (viewHeight / 2 - topCover) / s, viewWidth / 2, viewHeight / 2, animated)
    }

    /** Scrolls so page [index] starts at the top of the view. */
    fun animateToPage(index: Int, animated: Boolean = true) {
        if (index !in 0 until layout.size) return
        val s = targetScale()
        moveTo(s, toDocX(viewWidth / 2), layout.tops[index] - PageLayout.GAP / 2 + (viewHeight / 2 - topCover) / s, viewWidth / 2, viewHeight / 2, animated)
    }

    /**
     * Double tap at ([x], [y]): from about fit width it goes to the setting's zoom (or fit page),
     * from anything else back to fit width. Returns false when the setting is Off.
     */
    fun doubleTap(x: Float, y: Float, settings: ZoomSettings): Boolean {
        if (settings.doubleTap == DoubleTapAction.Off || viewWidth <= 0f) return false
        val atFitWidth = kotlin.math.abs(targetScale() / fitScale - 1f) < 0.06f
        when {
            !atFitWidth -> fitWidthAt(x, y)
            settings.doubleTap == DoubleTapAction.FitWidthOrFitPage -> fitPage(pageAtScreenY(y))
            else -> zoomTo(settings.level / 100f, x, y)
        }
        return true
    }

    private fun fitWidthAt(x: Float, y: Float) = moveTo(fitScale, toDocX(x), toDocY(y), x, y, true)

    private fun targetScale(): Float = anim?.toScale ?: scale

    /**
     * Moves so that doc point ([docX], [docY]) ends at screen point ([sx], [sy]) at scale [s]
     * (offsets clamped like any other view), animated when animations are on.
     */
    private fun moveTo(s: Float, docX: Float, docY: Float, sx: Float, sy: Float, animated: Boolean) {
        stopMotion()
        val (ox, oy) = clampedOffsets(s, sx - docX * s, sy - docY * s)
        if (!animated || !animationsEnabled) {
            scale = s; offsetX = ox; offsetY = oy
            return
        }
        // Follow the doc point that ends at the clamped target, so the motion stays smooth.
        val endScreenX = docX * s + ox
        val endScreenY = docY * s + oy
        anim = ViewAnimation(
            docX, docY, scale, s,
            toScreenX(docX), toScreenY(docY), endScreenX, endScreenY, ANIMATION_MS,
        )
        isMoving = true
    }

    // ---- Motion ----

    /** Starts inertia after a pan, [vx] and [vy] in px/s. Ignored when slow or turned off. */
    fun startFling(vx: Float, vy: Float) {
        if (!flingEnabled || !animationsEnabled || hypot(vx, vy) < Fling.MIN_START_V) return
        stopMotion()
        fling = Fling(vx, vy)
        isMoving = true
    }

    fun stopMotion() {
        if (anim == null && fling == null) return
        anim = null
        fling = null
        isMoving = false
    }

    /**
     * Advances a running animation or fling to [nowMs]; returns whether it is still running.
     * The page area calls it once per frame while [isMoving].
     */
    fun tick(nowMs: Long): Boolean {
        val a = anim
        if (a != null) {
            val t = a.progress(nowMs)
            val e = ViewAnimation.ease(t)
            val s = a.scaleAt(e)
            val (ox, oy) = clampedOffsets(s, a.screenXAt(e) - a.docX * s, a.screenYAt(e) - a.docY * s)
            scale = s; offsetX = ox; offsetY = oy
            if (t >= 1f) { anim = null; isMoving = fling != null }
            return anim != null
        }
        val f = fling
        if (f != null) {
            val (dx, dy, going) = f.step(nowMs)
            val bx = offsetX; val by = offsetY
            val (ox, oy) = clampedOffsets(scale, offsetX + dx, offsetY + dy)
            offsetX = ox; offsetY = oy
            // Stop pushing against an edge.
            if (dx != 0f && ox == bx) f.vx = 0f
            if (dy != 0f && oy == by) f.vy = 0f
            if (!going || (f.vx == 0f && f.vy == 0f)) { fling = null; isMoving = false }
            return fling != null
        }
        isMoving = false
        return false
    }

    // ---- Remembered view ----

    /** Where the view is now, to be saved with the notebook's id. Null before the first layout. */
    fun memory(): ViewMemory? {
        if (viewWidth <= 0f || layout.size == 0) return null
        val topDoc = toDocY(0f)
        val i = layout.pageAtY(topDoc).coerceIn(0, layout.size - 1)
        return ViewMemory(relativeZoom, layout.ids[i], i, topDoc - layout.tops[i], toDocX(viewWidth / 2) - layout.maxWidth / 2)
    }

    /** Goes back to a saved view (now, or when the first layout arrives). */
    fun restore(m: ViewMemory?) {
        if (m == null) return
        if (!initialised) { pendingMemory = m; return }
        applyMemory(m)
    }

    private fun applyMemory(m: ViewMemory) {
        if (layout.size == 0) return
        stopMotion()
        // Restoring is a one-off lookup; don't build the overlay index just to reopen a notebook.
        val i = layout.ids.indexOf(m.pageId).takeIf { it >= 0 } ?: m.pageIndex.coerceIn(0, layout.size - 1)
        scale = (fitScale * m.relZoom).coerceIn(minScale, maxScale)
        val (ox, oy) = clampedOffsets(
            scale,
            viewWidth / 2 - (layout.maxWidth / 2 + m.dxFromCentre) * scale,
            -(layout.tops[i] + m.yInPage.coerceIn(0f, layout.heights[i])) * scale,
        )
        offsetX = ox; offsetY = oy
    }

    private fun clamp() {
        val (ox, oy) = clampedOffsets(scale, offsetX, offsetY)
        offsetX = ox; offsetY = oy
    }

    /** [ox], [oy] limited so the content stays reachable (and centred when it is smaller than the view). */
    private fun clampedOffsets(s: Float, ox: Float, oy: Float): Pair<Float, Float> {
        if (viewWidth <= 0f) return ox to oy
        val contentW = layout.maxWidth * s
        // Exactly as wide as the room counts as fitting, whatever the rounding.
        val room = viewWidth - left
        val x = if (contentW <= room + 0.5f) left + (room - contentW) / 2f else ox.coerceIn(viewWidth - contentW, left)
        val contentH = layout.totalHeight * s
        val slack = viewHeight * 0.3f
        val y = if (contentH <= viewHeight) {
            oy.coerceIn(min(0f, viewHeight - contentH) - bottomCover, max(0f, viewHeight - contentH) + topCover)
        } else {
            oy.coerceIn(viewHeight - contentH - max(slack, bottomCover + slack / 2), max(slack, topCover))
        }
        return x to y
    }

    companion object {
        /** Zoom limits, relative to fit width. */
        const val MIN_RELATIVE = 0.1f
        const val MAX_RELATIVE = 8f
        /** A4 with the gaps beside it. */
        private const val BOARD_REFERENCE = 595f + 2 * PageLayout.GAP
        const val ANIMATION_MS = 220L
    }
}
