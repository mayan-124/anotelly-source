package app.anotelly.core.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.setValue
import app.anotelly.core.model.Affine
import app.anotelly.core.model.BoxHandle
import app.anotelly.core.model.PageElement
import kotlinx.coroutines.launch
import kotlin.math.atan2
import kotlin.math.hypot

/**
 * Input for the tools that do not draw ink (lasso, and the page tools added with it). Platforms
 * call [down], [move] and [up] with canvas-local screen pixels on the UI thread: Android through
 * [PageToolLayer], Windows from its pen hook and mouse handler.
 *
 * Lasso: dragging on empty space draws a loop that selects what it surrounds; dragging inside
 * the selection moves it, a corner handle scales it about the opposite corner, the round handle
 * above it rotates it. The change is committed as one undo step on release.
 */
class ToolGestures(private val editor: EditorState) {
    /** Screen pixels per dp, set by the tool layer. */
    var density = 1f

    private enum class Mode { None, Lasso, Move, Scale, Rotate, Rect, Laser, Pick, Shape, Stretch, LineEnd, TurnBox, TextSelect }

    private var mode = Mode.None
    private var pageIndex = -1
    private var startX = 0f
    private var startY = 0f
    private var anchorX = 0f
    private var anchorY = 0f
    private var startDist = 1f
    private var startAngle = 0f
    // Shape tool and box handles: where the drag began (page units) and what is being edited.
    private var startPageX = 0f
    private var startPageY = 0f
    private var editPage = ""
    private var editElement: PageElement? = null
    private var editHandle = BoxHandle.BottomRight
    private var editEnd = 0

    /** The lasso mode held down on the keyboard (Windows: Shift adds, Alt removes); null for the toolbar's. */
    var modeOverride: LassoMode? = null
    private val lassoMode get() = modeOverride ?: editor.tools.lassoMode
    private val tolerance get() = 8f * density / editor.viewport.scale

    /** Snapping is held off (Windows: Alt while dragging). */
    var noSnap = false
    /** Dropping on another page copies instead of moves (Windows: Ctrl held). */
    var copyHeld = false
    private var travel = 0f
    private var rectMode = false
    private var loopCleared = false
    private var snap: SnapContext? = null
    private var moveBounds: app.anotelly.core.model.Rect? = null
    private var lastDx = 0f
    private var lastDy = 0f

    /** The lasso loop in screen px while it is being drawn: x0, y0, x1, y1, … */
    val lasso = ArrayList<Float>()

    /** Bumped when [lasso] changes, so the layer redraws. */
    var version by mutableLongStateOf(0L)
        private set

    /** Rectangle being dragged by a page tool (tape, card), screen px l, t, r, b; null otherwise. */
    var dragRect: FloatArray? = null
        private set

    val active get() = mode != Mode.None

    fun down(x: Float, y: Float) {
        val vp = editor.viewport
        if (vp.layout.size == 0) return
        snap = null
        startX = x; startY = y
        if (editor.tools.tool == Tool.Eyedropper) {
            mode = Mode.Pick
            editor.previewPick(x, y)
            return
        }
        if (editor.tools.tool == Tool.Laser) {
            // The laser only points: nothing reaches the page or the undo history.
            mode = Mode.Laser
            editor.laser.begin(vp.toDocX(x), vp.toDocY(y))
            return
        }
        if (editor.tools.tool == Tool.Shape && downShape(x, y)) return
        if (editor.tools.tool == Tool.PdfText) {
            // Select text: the drag runs from where it began to where it is now, across the PDF text.
            mode = Mode.TextSelect
            pageIndex = vp.pageAtScreenY(y).coerceIn(0, vp.layout.size - 1)
            startPageX = vp.screenToPageX(pageIndex, x)
            startPageY = vp.screenToPageY(pageIndex, y)
            editor.pdfTexts.let { t -> editor.state.page(vp.layout.ids[pageIndex])?.pdfPageIndex?.let { pdf -> if (t.cached(pdf) == null) editor.scope.launch { t.load(pdf) } } }
            return
        }
        if (editor.tools.tool == Tool.Lasso && downBoxHandle(x, y)) return
        if (editor.tools.tool != Tool.Lasso) {
            mode = Mode.Rect
            pageIndex = vp.pageAtScreenY(y)
            dragRect = floatArrayOf(x, y, x, y)
            version++
            return
        }
        editor.pasteHint = null
        editor.lockedHint = null
        travel = 0f
        val handles = handles()
        if (handles != null) {
            val hit = (12f * density).let { r -> r * r }
            fun near(px: Float, py: Float) = (px - x) * (px - x) + (py - y) * (py - y) <= hit
            val i = editor.viewport.layout.indexOf(editor.selection!!.pageId)
            when {
                near(handles.rotateX, handles.rotateY) -> {
                    mode = Mode.Rotate
                    pageIndex = i
                    anchorX = handles.cx; anchorY = handles.cy
                    startAngle = atan2(y - anchorY, x - anchorX)
                }
                handles.corners.indices.any { near(handles.corners[it].first, handles.corners[it].second) } -> {
                    val k = handles.corners.indices.first { near(handles.corners[it].first, handles.corners[it].second) }
                    val opposite = handles.corners[(k + 2) % 4]
                    mode = Mode.Scale
                    pageIndex = i
                    anchorX = opposite.first; anchorY = opposite.second
                    startDist = hypot(x - anchorX, y - anchorY).coerceAtLeast(1f)
                }
                x in handles.left..handles.right && y in handles.top..handles.bottom && lassoMode == LassoMode.Replace -> { mode = Mode.Move; pageIndex = i }
            }
            if (mode != Mode.None) {
                editor.selectionPreview = Affine.Identity
                if (mode == Mode.Move) beginMoveSnap()
                return
            }
        }
        // The old selection stays until the loop is really a loop (a tap may still pick or drop it).
        loopCleared = false
        rectMode = editor.tools.selectPrefs.shape == SelectShape.Rectangle
        mode = Mode.Lasso
        pageIndex = vp.pageAtScreenY(y)
        lasso.clear()
        lasso += x; lasso += y
        version++
    }

    fun move(x: Float, y: Float) {
        val vp = editor.viewport
        when (mode) {
            Mode.None -> Unit
            Mode.Pick -> editor.previewPick(x, y)
            Mode.TextSelect -> {
                if (hypot(x - startX, y - startY) >= 6f * density) editor.selectPdfText(vp.layout.ids[pageIndex], startPageX, startPageY, vp.screenToPageX(pageIndex, x), vp.screenToPageY(pageIndex, y), tap = false)
            }
            Mode.Laser -> editor.laser.move(vp.toDocX(x), vp.toDocY(y))
            Mode.Rect -> {
                dragRect = floatArrayOf(minOf(startX, x), minOf(startY, y), maxOf(startX, x), maxOf(startY, y))
                version++
            }
            Mode.Lasso -> {
                travel = maxOf(travel, hypot(x - startX, y - startY))
                if (travel >= TAP_DP * density && !loopCleared) {
                    loopCleared = true
                    if (lassoMode == LassoMode.Replace) editor.selection = null
                }
                if (rectMode) {
                    lasso.clear()
                    lasso += startX; lasso += startY; lasso += x; lasso += startY; lasso += x; lasso += y; lasso += startX; lasso += y
                    version++
                    return
                }
                val n = lasso.size
                if (n >= 2 && hypot(lasso[n - 2] - x, lasso[n - 1] - y) < 2f) return
                lasso += x; lasso += y
                version++
            }
            Mode.Shape -> {
                val i = pageIndex.coerceIn(0, vp.layout.size - 1)
                val tap = hypot(x - startX, y - startY) < 6f * density
                editor.draft = editor.shapeFromDrag(vp.layout.ids[i], startPageX, startPageY, vp.screenToPageX(i, x), vp.screenToPageY(i, y), tolerance, tap, equalSidesHeld)
                version++
            }
            Mode.Stretch, Mode.LineEnd, Mode.TurnBox -> {
                val base = editElement ?: return
                val px = vp.screenToPageX(pageIndex, x)
                val py = vp.screenToPageY(pageIndex, y)
                editor.draft = when (mode) {
                    Mode.Stretch -> editor.resizeElementDraft(editPage, base, editHandle, px, py, tolerance, equalSidesHeld)
                    Mode.LineEnd -> {
                        var tx = px; var ty = py
                        val ends = app.anotelly.core.model.ShapeGeometry.lineEnds(base)
                        val ox = if (editEnd == 0) ends[2] else ends[0]
                        val oy = if (editEnd == 0) ends[3] else ends[1]
                        val cfg = editor.tools.shape
                        var gx = emptyList<Float>(); var gy = emptyList<Float>()
                        if (cfg.snapAngle) {
                            val (dx, dy) = app.anotelly.core.model.ShapeSnap.angle(px - ox, py - oy, cfg.angleStep)
                            tx = ox + dx; ty = oy + dy
                        } else {
                            val sn = editor.snapPoint(editPage, px, py, tolerance, base.id)
                            tx = sn.x; ty = sn.y; gx = sn.guideX; gy = sn.guideY
                        }
                        ElementDraft(editPage, app.anotelly.core.model.ShapeGeometry.moveLineEnd(base, editEnd, tx, ty), base.id, gx, gy)
                    }
                    else -> ElementDraft(editPage, base.copy(rotation = rotationTowards(base.centerX, base.centerY, px, py, editor.tools.shape.snapAngle, editor.tools.shape.angleStep)), base.id)
                }
                version++
            }
            Mode.Move -> {
                travel = maxOf(travel, hypot(x - startX, y - startY))
                var dx = (x - startX) / vp.scale
                var dy = (y - startY) / vp.scale
                val sel = editor.selection
                val ctx = snap
                if (ctx != null && !noSnap && sel != null) {
                    val r = ctx.snap(dx, dy, SNAP_DP * density / vp.scale)
                    dx = r.dx; dy = r.dy
                    editor.snapGuides = if (r.snapped) SnapGuides(sel.pageId, r.guideX, r.guideY) else null
                } else editor.snapGuides = null
                lastDx = dx; lastDy = dy
                editor.selectionPreview = Affine.translate(dx, dy)
                editor.dropTarget = if (editor.tools.tool == Tool.Lasso) dropPage(x, y) else null
            }
            Mode.Scale -> {
                val s = (hypot(x - anchorX, y - anchorY) / startDist).coerceIn(0.1f, 10f)
                editor.selectionPreview = Affine.scale(s, vp.screenToPageX(pageIndex, anchorX), vp.screenToPageY(pageIndex, anchorY))
            }
            Mode.Rotate -> {
                val a = atan2(y - anchorY, x - anchorX) - startAngle
                editor.selectionPreview = Affine.rotate(a, vp.screenToPageX(pageIndex, anchorX), vp.screenToPageY(pageIndex, anchorY))
            }
        }
    }

    fun up(x: Float, y: Float) {
        val vp = editor.viewport
        if (mode == Mode.Laser) {
            editor.laser.end(vp.toDocX(x), vp.toDocY(y))
            mode = Mode.None
            return
        }
        move(x, y)
        when (mode) {
            Mode.None, Mode.Laser -> Unit
            Mode.Pick -> editor.finishPick()
            Mode.TextSelect -> {
                if (hypot(x - startX, y - startY) < 6f * density) editor.selectPdfText(vp.layout.ids[pageIndex], startPageX, startPageY, startPageX, startPageY, tap = true)
            }
            Mode.Rect -> {
                val r = dragRect
                dragRect = null
                version++
                val i = pageIndex.coerceIn(0, vp.layout.size - 1)
                if (r != null) {
                    val tap = hypot(x - startX, y - startY) < 6f * density
                    val rect = app.anotelly.core.model.Rect(
                        vp.screenToPageX(i, r[0]), vp.screenToPageY(i, r[1]), vp.screenToPageX(i, r[2]), vp.screenToPageY(i, r[3]),
                    )
                    editor.onPageTool(editor.tools.tool, vp.layout.ids[i], rect, tap, vp.screenToPageX(i, x), vp.screenToPageY(i, y), density / vp.scale)
                }
            }
            Mode.Shape -> {
                val d = editor.draft
                editor.draft = null
                val i = pageIndex.coerceIn(0, vp.layout.size - 1)
                val tap = hypot(x - startX, y - startY) < 6f * density
                val made = if (tap) editor.shapeFromDrag(vp.layout.ids[i], startPageX, startPageY, startPageX, startPageY, tolerance, true) else d
                if (made != null) editor.commitShape(made)
                version++
            }
            Mode.Stretch, Mode.LineEnd, Mode.TurnBox -> {
                val d = editor.draft
                editor.draft = null
                if (d != null && d.element != editElement) {
                    editor.commitElementDraft(d, if (mode == Mode.TurnBox) "Rotate" else if (mode == Mode.LineEnd) "Move line end" else "Resize")
                }
                version++
            }
            Mode.Lasso -> {
                val i = pageIndex.coerceIn(0, vp.layout.size - 1)
                if (travel < TAP_DP * density) {
                    lasso.clear()
                    tapAt(x, y)
                } else if (rectMode) {
                    val r = app.anotelly.core.model.Rect(
                        vp.screenToPageX(i, minOf(startX, x)), vp.screenToPageY(i, minOf(startY, y)),
                        vp.screenToPageX(i, maxOf(startX, x)), vp.screenToPageY(i, maxOf(startY, y)),
                    )
                    lasso.clear()
                    editor.selectInRect(vp.layout.ids[i], r, lassoMode)
                } else {
                    val poly = FloatArray(lasso.size) { k -> if (k % 2 == 0) vp.screenToPageX(i, lasso[k]) else vp.screenToPageY(i, lasso[k]) }
                    editor.selectInLasso(vp.layout.ids[i], poly, lassoMode)
                    lasso.clear()
                }
                version++
            }
            Mode.Move, Mode.Scale, Mode.Rotate -> {
                val t = editor.selectionPreview
                editor.selectionPreview = null
                val lassoDrag = mode == Mode.Move && editor.tools.tool == Tool.Lasso
                val target = if (lassoDrag) dropPage(x, y) else null
                editor.snapGuides = null
                editor.dropTarget = null
                if (lassoDrag && travel < TAP_DP * density) {
                    // A tap inside the selection's box picks or drops what is under it, like anywhere else.
                    tapAt(x, y)
                } else if (target != null && t != null) dropOnPage(target, x, y)
                else if (t != null) editor.transformSelection(t)
            }
        }
        mode = Mode.None
    }

    fun cancel() {
        if (mode == Mode.Laser) editor.laser.end(editor.laser.visibleTrails.lastOrNull()?.lastOrNull()?.x ?: 0f, editor.laser.visibleTrails.lastOrNull()?.lastOrNull()?.y ?: 0f)
        mode = Mode.None
        dragRect = null
        lasso.clear()
        editor.pick = null
        editor.selectionPreview = null
        editor.snapGuides = null
        editor.dropTarget = null
        editor.draft = null
        version++
    }

    /** A tap with the Lasso tool at screen ([x], [y]): picks, deselects or clears, or offers Paste here / Unlock. */
    private fun tapAt(x: Float, y: Float) {
        val vp = editor.viewport
        val i = vp.pageAtScreenY(y).coerceIn(0, vp.layout.size - 1)
        val id = vp.layout.ids[i]
        val px = vp.screenToPageX(i, x)
        val py = vp.screenToPageY(i, y)
        val r = editor.tapSelect(id, px, py, tolerance, lassoMode)
        if ((r == TapResult.Cleared || r == TapResult.Nothing) && !InkClipboard.isEmpty && px in 0f..vp.layout.widths[i] && py in 0f..vp.layout.heights[i]) {
            editor.pasteHint = PasteHint(id, px, py)
        }
    }

    /** Works out snap targets once, as a selection drag starts. */
    private fun beginMoveSnap() {
        snap = null
        editor.snapGuides = null
        lastDx = 0f; lastDy = 0f
        val sel = editor.liveSelection() ?: return
        val b = editor.selectionBounds() ?: return
        moveBounds = b
        snap = SnapContext.build(editor, sel, b)
    }

    /** The other page the pointer is over while a selection is dragged (the nearer page across a gap), or null. */
    private fun dropPage(x: Float, y: Float): String? {
        val vp = editor.viewport
        val sel = editor.selection ?: return null
        if (vp.layout.size < 2) return null
        val id = vp.layout.ids[vp.pageAtScreenY(y).coerceIn(0, vp.layout.size - 1)]
        return id.takeIf { it != sel.pageId }
    }

    /** Drops the selection on [target]: it keeps its place relative to the pointer, inside the page's edges. */
    private fun dropOnPage(target: String, x: Float, y: Float) {
        val vp = editor.viewport
        val sel = editor.liveSelection() ?: return
        val b = editor.selectionBounds() ?: return
        val src = vp.layout.indexOf(sel.pageId)
        val dst = vp.layout.indexOf(target)
        if (src < 0 || dst < 0) return
        val left = vp.pageToScreenX(src, b.left) + (x - startX)
        val top = vp.pageToScreenY(src, b.top) + (y - startY)
        editor.sendSelectionToPage(target, move = !(editor.dragCopy || copyHeld), x = vp.screenToPageX(dst, left), y = vp.screenToPageY(dst, top))
    }

    private companion object {
        const val TAP_DP = 6f
        const val SNAP_DP = 6f
    }

    /** Equal sides / aspect lock held on the keyboard (Windows: Shift). */
    var equalSidesHeld = false

    /**
     * Shape tool, pointer down: a box handle of the picked shape edits it; the picked shape or one
     * under the pointer moves; empty space starts drawing a new shape. Always handled.
     */
    private fun downShape(x: Float, y: Float): Boolean {
        if (downBoxHandle(x, y)) return true
        val vp = editor.viewport
        val i = vp.pageAtScreenY(y).coerceIn(0, vp.layout.size - 1)
        val pageId = vp.layout.ids[i]
        val px = vp.screenToPageX(i, x)
        val py = vp.screenToPageY(i, y)
        val picked = editor.singleElement()?.takeIf { it.first == pageId && hitsElement(it.second, px, py, tolerance) }?.second
            ?: editor.elementAt(pageId, px, py, tolerance)?.also { editor.selection = Selection(pageId, emptySet(), setOf(it.id)) }
        pageIndex = i
        if (picked != null) {
            mode = Mode.Move
            editor.selectionPreview = Affine.Identity
            return true
        }
        editor.selection = null
        mode = Mode.Shape
        startPageX = px; startPageY = py
        editor.draft = null
        return true
    }

    /** The picked element's box handles in screen px, or null. */
    fun boxHandlesScreen(): ScreenBoxHandles? {
        val (pageId, e) = editor.singleElement() ?: return null
        val vp = editor.viewport
        val i = vp.layout.indexOf(pageId)
        if (i < 0) return null
        val h = boxHandles(e, ROTATE_HANDLE_DP * density / vp.scale)
        fun sx(p: Pair<Float, Float>) = vp.pageToScreenX(i, p.first) to vp.pageToScreenY(i, p.second)
        return ScreenBoxHandles(i, pageId, e, h.points.map { it.first to sx(it.second) }, h.rotate?.let { sx(it) }, h.lineEnds?.map { sx(it) })
    }

    /** Pointer down on one of the picked element's handles: starts that edit. */
    private fun downBoxHandle(x: Float, y: Float): Boolean {
        if (editor.liveSelection() == null) return false
        val h = boxHandlesScreen() ?: return false
        val hit = (12f * density).let { r -> r * r }
        fun near(p: Pair<Float, Float>) = (p.first - x) * (p.first - x) + (p.second - y) * (p.second - y) <= hit
        pageIndex = h.pageIndex
        editPage = h.pageId
        editElement = h.element
        when {
            h.rotate != null && near(h.rotate) -> mode = Mode.TurnBox
            h.lineEnds != null && h.lineEnds.indices.any { near(h.lineEnds[it]) } -> { mode = Mode.LineEnd; editEnd = h.lineEnds.indices.first { near(h.lineEnds[it]) } }
            h.points.any { near(it.second) } -> { mode = Mode.Stretch; editHandle = h.points.first { near(it.second) }.first }
            else -> return false
        }
        editor.draft = ElementDraft(editPage, h.element, h.element.id)
        return true
    }

    /** Screen-pixel handles of the one picked element. */
    class ScreenBoxHandles(
        val pageIndex: Int, val pageId: String, val element: PageElement,
        val points: List<Pair<BoxHandle, Pair<Float, Float>>>, val rotate: Pair<Float, Float>?, val lineEnds: List<Pair<Float, Float>>?,
    )

    /** Selection box and handles in screen px, or null without a selection. */
    class Handles(
        val left: Float, val top: Float, val right: Float, val bottom: Float,
        val corners: List<Pair<Float, Float>>, val rotateX: Float, val rotateY: Float,
    ) {
        val cx get() = (left + right) / 2
        val cy get() = (top + bottom) / 2
    }

    fun handles(): Handles? {
        val sel = editor.liveSelection() ?: return null
        val b = editor.selectionBounds() ?: return null
        val vp = editor.viewport
        val i = vp.layout.indexOf(sel.pageId)
        if (i < 0) return null
        val pad = 6f * density
        val l = vp.pageToScreenX(i, b.left) - pad
        val t = vp.pageToScreenY(i, b.top) - pad
        val r = vp.pageToScreenX(i, b.right) + pad
        val bt = vp.pageToScreenY(i, b.bottom) + pad
        return Handles(l, t, r, bt, listOf(l to t, r to t, r to bt, l to bt), (l + r) / 2, t - 28f * density)
    }
}
