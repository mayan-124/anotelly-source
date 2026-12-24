package app.anotelly.core.ui

import app.anotelly.core.model.ArrangeOp
import app.anotelly.core.model.BrushIds
import app.anotelly.core.model.ElementKind
import app.anotelly.core.model.InkSpec
import app.anotelly.core.model.PageElement
import app.anotelly.core.model.Rect
import app.anotelly.core.model.Stroke
import app.anotelly.core.model.arranged
import app.anotelly.core.model.newId
import app.anotelly.core.model.oplog.HistoryKind
import app.anotelly.core.model.oplog.Operation
import kotlin.math.hypot
import kotlin.math.roundToInt

/**
 * Selection batch: tap select, rectangle select, filters, select similar, style, arrange, group and
 * lock. Everything here acts on the one page of the selection and changes the notebook as a single
 * undo step.
 */

/** Where "Paste here" would paste: the tap, in page units of [pageId]. */
data class PasteHint(val pageId: String, val x: Float, val y: Float)

/** Guide lines (page units) of the page [pageId] while a drag snaps. */
class SnapGuides(val pageId: String, val x: List<Float>, val y: List<Float>)

/** What the "Locked. Unlock?" chip is about: the locked element and its page. */
data class LockedHint(val pageId: String, val elementId: String)

/** Where the last tap-select landed: tapping the same spot again picks what lies underneath. */
internal class TapMemo(val pageId: String, val x: Float, val y: Float, val index: Int, val count: Int)

/** What a tap on the page did. */
sealed interface TapResult {
    data object Selected : TapResult
    data object Deselected : TapResult
    data object Cleared : TapResult
    data object Nothing : TapResult
    data class Locked(val pageId: String, val elementId: String) : TapResult
}

/** Counts of work the selection tools do, so tests can check a tap never walks the whole page. */
object SelectionStats {
    /** Strokes whose points were examined (their bounds were near enough). */
    var strokesExamined = 0
    /** Strokes whose bounds were looked at (the cheap test). */
    var boundsChecked = 0
    fun reset() { strokesExamined = 0; boundsChecked = 0 }
}

// ---- Groups ----

/**
 * [sel] plus every other member of each group it touches (strokes and unlocked elements of the same
 * page). Resolved once, when the selection is made, so a drag does no per-stroke group lookup.
 */
internal fun EditorState.withGroups(sel: Selection): Selection {
    val groups = HashSet<String>()
    val cutIds = sel.splits.mapTo(HashSet()) { it.originalId }
    for (id in sel.strokeIds) state.stroke(sel.pageId, id)?.group?.let { groups += it }
    for (sp in sel.splits) sp.inside.firstOrNull()?.group?.let { groups += it }
    for (id in sel.elementIds) state.element(sel.pageId, id)?.group?.let { groups += it }
    if (groups.isEmpty()) return sel
    val strokes = HashSet(sel.strokeIds)
    for (s in state.visibleStrokes(sel.pageId)) if (s.group in groups && s.id !in cutIds && s.points.size > 0) strokes += s.id
    val els = HashSet(sel.elementIds)
    for (e in state.drawnElements(sel.pageId)) if (e.group in groups && e.locked != true) els += e.id
    return Selection(sel.pageId, strokes, els, sel.splits)
}

/** Ids of the groups the selection touches. */
fun EditorState.selectedGroups(): Set<String> {
    val s = liveSelection() ?: return emptySet()
    val out = HashSet<String>()
    for (id in s.strokeIds) state.stroke(s.pageId, id)?.group?.let { out += it }
    for (sp in s.splits) sp.inside.firstOrNull()?.group?.let { out += it }
    for (id in s.elementIds) state.element(s.pageId, id)?.group?.let { out += it }
    return out
}

/** How many separate things the selection holds (a group counts as its members). */
fun EditorState.selectionItemCount(): Int {
    val s = liveSelection() ?: return 0
    return s.strokeIds.size + s.elementIds.size + s.splits.sumOf { it.inside.size }
}

/** Groups the selection (two or more things). A group that is selected with others is flattened into the new one. */
fun EditorState.groupSelection(): Boolean {
    val s = liveSelection() ?: return false
    if (selectionItemCount() < 2) return false
    val gid = newId()
    return regroup(s, gid, "Group")
}

/** Dissolves every group the selection touches. */
fun EditorState.ungroupSelection(): Boolean {
    val s = liveSelection() ?: return false
    if (selectedGroups().isEmpty()) return false
    return regroup(s, null, "Ungroup")
}

private fun EditorState.regroup(s: Selection, gid: String?, label: String): Boolean {
    val ops = ArrayList<Operation>()
    val list = state.strokes(s.pageId)
    // Cut strokes become real first: their inside pieces take the group.
    val cuts = splitOps(s)
    ops += cuts
    for (sp in s.splits) for (piece in sp.inside) ops += Operation.AddStroke(s.pageId, piece.copy(group = gid))
    for ((i, st) in list.withIndex()) {
        if (st.id !in s.strokeIds || st.group == gid) continue
        // Same id and place: only the group tag changes, so nothing is redrawn differently.
        ops += Operation.EraseStroke(s.pageId, st.id)
        ops += Operation.AddStroke(s.pageId, st.copy(group = gid), i)
    }
    for (id in s.elementIds) {
        val e = state.element(s.pageId, id) ?: continue
        if (e.group != gid) ops += Operation.PutElement(s.pageId, e.copy(group = gid))
    }
    if (ops.isEmpty()) return false
    perform(ops, HistoryKind.Object, label)
    selection = Selection(s.pageId, s.strokeIds + s.splits.flatMap { sp -> sp.inside.map { it.id } }, s.elementIds)
    return true
}

// ---- Lock ----

/** Whether the selection can be locked: only elements can be (ink cannot). */
fun EditorState.canLockSelection(): Boolean {
    val s = liveSelection() ?: return false
    return s.strokeIds.isEmpty() && s.splits.isEmpty() && s.elementIds.isNotEmpty()
}

/** Locks the selected elements (and their groups). The selection is cleared: a locked item cannot be selected. */
fun EditorState.lockSelection(): Boolean {
    val s = liveSelection() ?: return false
    if (!canLockSelection()) return false
    val ops = s.elementIds.mapNotNull { id -> state.element(s.pageId, id)?.takeIf { it.locked != true }?.let { Operation.PutElement(s.pageId, it.copy(locked = true)) } }
    if (ops.isEmpty()) return false
    perform(ops, HistoryKind.Object, "Lock")
    selection = null
    return true
}

/** Unlocks [elementId] and the other members of its group. */
fun EditorState.unlock(pageId: String, elementId: String): Boolean {
    val e = state.element(pageId, elementId) ?: return false
    val ops = state.elements(pageId)
        .filter { it.locked == true && (it.id == e.id || (e.group != null && it.group == e.group)) }
        .map { Operation.PutElement(pageId, it.copy(locked = null)) }
    if (ops.isEmpty()) return false
    perform(ops, HistoryKind.Object, "Unlock")
    lockedHint = null
    return true
}

/** Locked elements of [pageId]: the "Locked items on this page" list. */
fun EditorState.lockedElements(pageId: String): List<PageElement> = state.elements(pageId).filter { it.locked == true }

// ---- Tap select ----

private fun distToSegment(px: Float, py: Float, x0: Float, y0: Float, x1: Float, y1: Float): Float {
    val dx = x1 - x0; val dy = y1 - y0
    val len2 = dx * dx + dy * dy
    val t = if (len2 <= 0f) 0f else (((px - x0) * dx + (py - y0) * dy) / len2).coerceIn(0f, 1f)
    return hypot(px - (x0 + t * dx), py - (y0 + t * dy))
}

/** Whether ([x], [y]) is on [s]: within half its width plus [tol] of the line. Looks at bounds first. */
internal fun strokeHit(s: Stroke, x: Float, y: Float, tol: Float): Boolean {
    SelectionStats.boundsChecked++
    val p = s.points
    if (p.size == 0) return false
    val r = s.brush.baseWidth / 2f + tol
    if (!s.bounds().inflate(tol).contains(x, y)) return false
    SelectionStats.strokesExamined++
    if (p.size == 1) return hypot(x - p.x(0), y - p.y(0)) <= r
    for (i in 0 until p.size - 1) if (distToSegment(x, y, p.x(i), p.y(i), p.x(i + 1), p.y(i + 1)) <= r) return true
    return false
}

private class Hit(val strokeId: String?, val elementId: String?)

/** What is under the point, topmost first: tape and hidden areas, "in front" elements, ink (last written first), then the elements under the ink. */
private fun EditorState.hitsAt(pageId: String, x: Float, y: Float, tol: Float): List<Hit> {
    val prefs = tools.selectPrefs
    val els = state.drawnElements(pageId)
    val out = ArrayList<Hit>()
    fun element(e: PageElement) { if (prefs.allows(e) && hitsElement(e, x, y, tol)) out += Hit(null, e.id) }
    for (e in els.asReversed()) if (e.type == ElementKind.Tape || e.type == ElementKind.Mask) element(e)
    for (e in els.asReversed()) if (e.over == true && e.type != ElementKind.Tape && e.type != ElementKind.Mask) element(e)
    val strokes = state.visibleStrokes(pageId)
    for (i in strokes.indices.reversed()) {
        val st = strokes[i]
        if (prefs.allows(st) && strokeHit(st, x, y, tol)) out += Hit(st.id, null)
    }
    for (e in els.asReversed()) if (e.over != true && e.type != ElementKind.Tape && e.type != ElementKind.Mask) element(e)
    return out
}

/**
 * A tap at ([x], [y]) page units of [pageId], with a touch margin of [tol] page units.
 * New: picks what is under the tap (a group whole); a tap on something already selected takes it
 * out; a tap on empty space clears. Tapping the same spot again picks what lies underneath.
 * Add and Remove work on the current selection of the same page.
 */
fun EditorState.tapSelect(pageId: String, x: Float, y: Float, tol: Float, mode: LassoMode = LassoMode.Replace): TapResult {
    lockedHint = null
    val hits = hitsAt(pageId, x, y, tol)
    val cur = liveSelection()?.takeIf { it.pageId == pageId }
    if (hits.isEmpty()) {
        tapMemo = null
        if (mode == LassoMode.Replace && selection != null) { selection = null; return TapResult.Cleared }
        return TapResult.Nothing
    }
    // The same spot again with several things under it cycles down; with one thing it deselects it.
    val memo = tapMemo?.takeIf { it.pageId == pageId && hits.size > 1 && hypot(it.x - x, it.y - y) <= tol && it.count == hits.size }
    val index = if (memo != null) (memo.index + 1) % hits.size else 0
    // The first tap on something selected deselects it; a repeat tap cycles instead.
    val hit = hits[index]
    val alreadySelected = cur != null && memo == null && isSelected(cur, hit)
    // A locked element is never selected: the chip offers to unlock it.
    hit.elementId?.let { id ->
        val e = state.element(pageId, id)
        if (e != null && e.locked == true) { tapMemo = TapMemo(pageId, x, y, index, hits.size); lockedHint = LockedHint(pageId, id); return TapResult.Locked(pageId, id) }
    }
    tapMemo = TapMemo(pageId, x, y, index, hits.size)
    val one = Selection(pageId, setOfNotNull(hit.strokeId), setOfNotNull(hit.elementId))
    val picked = withGroups(one)
    when {
        mode == LassoMode.Subtract || (mode == LassoMode.Replace && alreadySelected) || (mode == LassoMode.Add && alreadySelected) -> {
            if (cur == null) return TapResult.Nothing
            val left = Selection(pageId, cur.strokeIds - picked.strokeIds, cur.elementIds - picked.elementIds, cur.splits.filter { it.originalId !in picked.strokeIds })
            selection = left.takeIf { !it.isEmpty }
            return TapResult.Deselected
        }
        mode == LassoMode.Add && cur != null -> {
            selection = Selection(pageId, cur.strokeIds + picked.strokeIds, cur.elementIds + picked.elementIds, cur.splits)
        }
        else -> selection = picked
    }
    return TapResult.Selected
}

private fun EditorState.isSelected(sel: Selection, h: Hit): Boolean =
    (h.strokeId != null && (h.strokeId in sel.strokeIds || sel.splits.any { it.originalId == h.strokeId })) || (h.elementId != null && h.elementId in sel.elementIds)

// ---- Rectangle ----

/** The closed loop of a box, for the loop-based selection. */
fun rectLoop(l: Float, t: Float, r: Float, b: Float) = floatArrayOf(l, t, r, t, r, b, l, b)

private fun segmentTouchesRect(x0: Float, y0: Float, x1: Float, y1: Float, r: Rect): Boolean {
    if (r.contains(x0, y0) || r.contains(x1, y1)) return true
    if (maxOf(x0, x1) < r.left || minOf(x0, x1) > r.right || maxOf(y0, y1) < r.top || minOf(y0, y1) > r.bottom) return false
    // Liang-Barsky clip.
    var t0 = 0f; var t1 = 1f
    val dx = x1 - x0; val dy = y1 - y0
    val p = floatArrayOf(-dx, dx, -dy, dy)
    val q = floatArrayOf(x0 - r.left, r.right - x0, y0 - r.top, r.bottom - y0)
    for (i in 0..3) {
        if (p[i] == 0f) { if (q[i] < 0f) return false } else {
            val t = q[i] / p[i]
            if (p[i] < 0f) { if (t > t1) return false; if (t > t0) t0 = t } else { if (t < t0) return false; if (t < t1) t1 = t }
        }
    }
    return true
}

private fun strokeTouchesRect(s: Stroke, r: Rect): Boolean {
    if (!s.bounds().intersects(r)) return false
    val p = s.points
    if (p.size == 1) return r.contains(p.x(0), p.y(0))
    for (i in 0 until p.size - 1) if (segmentTouchesRect(p.x(i), p.y(i), p.x(i + 1), p.y(i + 1), r)) return true
    return false
}

/**
 * Selects with a box. By default the box cuts strokes at its edge, exactly like a loop. With the
 * "whole strokes" option every stroke the box touches is picked whole, and so is every element it overlaps.
 */
fun EditorState.selectInRect(pageId: String, rect: Rect, mode: LassoMode = LassoMode.Replace) {
    if (rect.width < 0.5f || rect.height < 0.5f) { if (mode == LassoMode.Replace) selection = null; return }
    val prefs = tools.selectPrefs
    if (!prefs.rectWhole) { selectInLasso(pageId, rectLoop(rect.left, rect.top, rect.right, rect.bottom), mode); return }
    val strokes = state.visibleStrokes(pageId).filter { it.points.size > 0 && prefs.allows(it) && strokeTouchesRect(it, rect) }.map { it.id }.toSet()
    val els = state.drawnElements(pageId).filter { it.locked != true && prefs.allows(it) && it.bounds.intersects(rect) }.map { it.id }.toSet()
    val hit = Selection(pageId, strokes, els)
    val cur = if (mode == LassoMode.Replace) null else liveSelection()?.takeIf { it.pageId == pageId }
    selection = when {
        mode == LassoMode.Replace -> hit.takeIf { !it.isEmpty }?.let { withGroups(it) }
        cur == null -> if (mode == LassoMode.Add) hit.takeIf { !it.isEmpty }?.let { withGroups(it) } else null
        mode == LassoMode.Add -> withGroups(Selection(pageId, cur.strokeIds + hit.strokeIds, cur.elementIds + hit.elementIds, cur.splits.filter { it.originalId !in hit.strokeIds }))
        else -> Selection(pageId, cur.strokeIds - hit.strokeIds, cur.elementIds - hit.elementIds, cur.splits.filter { it.originalId !in hit.strokeIds }).takeIf { !it.isEmpty }
    }
}

// ---- Filters and similar ----

/** Keeps only the [kinds] in the current selection ("Keep only…"). */
fun EditorState.keepOnly(kinds: Set<SelectKind>) {
    val s = liveSelection() ?: return
    val p = SelectPrefs(kinds = kinds)
    val strokes = s.strokeIds.filter { id -> state.stroke(s.pageId, id)?.let { p.allows(it) } == true }.toSet()
    val els = s.elementIds.filter { id -> state.element(s.pageId, id)?.let { p.allows(it) } == true }.toSet()
    val splits = s.splits.filter { sp -> state.stroke(s.pageId, sp.originalId)?.let { p.allows(it) } == true }
    selection = Selection(s.pageId, strokes, els, splits).takeIf { !it.isEmpty }
}

/** What "select similar" can match on one selected stroke. */
enum class Similar { Colour, Pen }

/** The one stroke the selection holds, or null when it holds anything else. */
fun EditorState.singleStroke(): Stroke? {
    val s = liveSelection() ?: return null
    if (s.elementIds.isNotEmpty() || s.splits.isNotEmpty() || s.strokeIds.size != 1) return null
    return state.stroke(s.pageId, s.strokeIds.first())
}

/** Adds every stroke on the page with the same colour (opacity ignored) or the same pen as the selected stroke. Loaded page only. */
fun EditorState.selectSimilar(by: Similar): Boolean {
    val s = liveSelection() ?: return false
    val ref = singleStroke() ?: return false
    val prefs = tools.selectPrefs
    val add = state.visibleStrokes(s.pageId).filter { st ->
        st.points.size > 0 && prefs.allows(st) && when (by) {
            Similar.Colour -> (st.brush.colorArgb and 0xFFFFFF) == (ref.brush.colorArgb and 0xFFFFFF)
            Similar.Pen -> st.brush.brushId == ref.brush.brushId
        }
    }.map { it.id }
    selection = withGroups(Selection(s.pageId, s.strokeIds + add, s.elementIds))
    return true
}

// ---- Style ----

/** What the selection's style area shows. Null values mean "Mixed". */
class StyleInfo(
    val inkCount: Int,
    val width: Float?,
    val widthRange: ClosedFloatingPointRange<Float>?,
    val opacity: Float?,
    val brushId: String?,
    val canChangePen: Boolean,
    val shapeCount: Int,
    val shapeWidth: Float?,
    val elementOpacity: Float?,
    val opacityElements: Int,
)

private fun alphaOf(argb: Int) = ((argb ushr 24) and 0xFF) / 255f
private fun withAlpha(argb: Int, a: Float) = (argb and 0xFFFFFF) or ((a.coerceIn(0.05f, 1f) * 255f).roundToInt().coerceIn(0, 255) shl 24)

/** Pens that keep their data when a stroke changes between them. Stamp brushes are left out: their look is built from a preset. */
val SWITCHABLE_PENS: List<String> = listOf(
    BrushIds.INK_BALLPOINT, BrushIds.INK_PEN, BrushIds.INK_FOUNTAIN, BrushIds.PENCIL, BrushIds.MARKER, BrushIds.BRUSH, BrushIds.CALLIGRAPHY, BrushIds.HIGHLIGHTER,
)

fun EditorState.selectionStyle(): StyleInfo? {
    val s = liveSelection() ?: return null
    val ink = selectedStrokes(s)
    val shapes = selectedShapes()
    val withAlpha = s.elementIds.mapNotNull { state.element(s.pageId, it) }.filter { it.type in OPACITY_KINDS }
    fun <T> same(v: List<T>): T? = v.distinct().singleOrNull()
    val widths = ink.map { it.brush.baseWidth }
    return StyleInfo(
        inkCount = ink.size,
        width = same(widths.map { (it * 100).roundToInt() / 100f }),
        widthRange = if (widths.isEmpty()) null else widths.min()..widths.max(),
        opacity = same(ink.map { (alphaOf(it.brush.colorArgb) * 100).roundToInt() / 100f }),
        brushId = same(ink.map { it.brush.brushId }),
        canChangePen = ink.isNotEmpty() && ink.none { BrushIds.isStamp(it.brush.brushId) },
        shapeCount = shapes.size,
        shapeWidth = same(shapes.map { it.strokeW ?: 0f }),
        elementOpacity = same(withAlpha.map { (alphaOf(it.color) * 100).roundToInt() / 100f }),
        opacityElements = withAlpha.size,
    )
}

private val OPACITY_KINDS = setOf(ElementKind.Shape, ElementKind.Text, ElementKind.Sticker)

/**
 * Rebuilds the selected ink with [stroke] and the selected elements with [element], as one undo step.
 * Changed strokes get new ids and keep their place in the drawing order; the selection follows them.
 */
private fun EditorState.restyle(label: String, stroke: (Stroke) -> Stroke, element: (PageElement) -> PageElement) {
    val s = liveSelection() ?: return
    val ops = ArrayList<Operation>()
    val newIds = HashSet<String>()
    val list = state.strokes(s.pageId)
    for ((i, old) in list.withIndex()) {
        if (old.id !in s.strokeIds) continue
        val n = stroke(old)
        if (n == old) { newIds += old.id; continue }
        val c = n.copy(id = newId())
        newIds += c.id
        ops += Operation.EraseStroke(s.pageId, old.id)
        ops += Operation.AddStroke(s.pageId, c, i)
    }
    val pieces = s.splits.flatMap { it.inside }
    var keepSplits = true
    if (pieces.any { stroke(it) != it }) {
        keepSplits = false
        ops.addAll(0, splitOps(s))
        for (p in pieces) {
            val c = stroke(p).copy(id = newId())
            newIds += c.id
            ops += Operation.AddStroke(s.pageId, c)
        }
    }
    for (id in s.elementIds) {
        val e = state.element(s.pageId, id) ?: continue
        val n = element(e)
        if (n != e) ops += Operation.PutElement(s.pageId, n)
    }
    if (ops.isEmpty()) return
    perform(ops, HistoryKind.Style, label)
    selection = if (keepSplits) Selection(s.pageId, newIds, s.elementIds, s.splits) else Selection(s.pageId, newIds, s.elementIds)
}

/** Sets every selected stroke to width [value] (page units), and selected shapes' outline when [shapes] is on. */
fun EditorState.setSelectionWidth(value: Float) {
    val w = value.coerceIn(0.1f, 200f)
    restyle("Change width", { it.copy(brush = it.brush.copy(baseWidth = w)) }, { e -> if (e.type == ElementKind.Shape) e.copy(strokeW = w) else e })
}

/** Scales every selected stroke's width (and shape outlines) by [factor], keeping their differences. */
fun EditorState.scaleSelectionWidth(factor: Float) {
    val f = factor.coerceIn(0.05f, 20f)
    restyle("Change width", { it.copy(brush = it.brush.copy(baseWidth = (it.brush.baseWidth * f).coerceIn(0.1f, 200f))) }, { e -> if (e.type == ElementKind.Shape && e.strokeW != null) e.copy(strokeW = (e.strokeW!! * f).coerceIn(0.1f, 200f)) else e })
}

/** Sets opacity (0.05 to 1) of selected ink and of shapes, text and stickers. */
fun EditorState.setSelectionOpacity(opacity: Float) {
    restyle("Change opacity",
        { it.copy(brush = it.brush.copy(colorArgb = withAlpha(it.brush.colorArgb, opacity))) },
        { e -> if (e.type in OPACITY_KINDS) e.copy(color = withAlpha(e.color, opacity)) else e },
    )
}

/** Changes the pen of the selected ink, keeping colour, width and opacity. Stamp brushes are left as they are. */
fun EditorState.setSelectionPen(brushId: String) {
    if (brushId !in SWITCHABLE_PENS) return
    restyle("Change pen", { st ->
        if (BrushIds.isStamp(st.brush.brushId) || st.brush.brushId == brushId) st
        else st.copy(brush = st.brush.copy(brushId = brushId, stamp = null, ink = if (BrushIds.isInk(brushId)) InkSpec() else null))
    }, { it })
}

// ---- Arrange ----

/**
 * Moves the selection in the drawing order: ink among ink, elements among elements. Strokes keep their
 * ids and every move is one undo step, restored to the exact old place by undo.
 */
fun EditorState.arrangeSelection(op: ArrangeOp): Boolean {
    val s = liveSelection() ?: return false
    val ops = ArrayList<Operation>()
    // Cut strokes become real first.
    ops += splitOps(s)
    val pieces = s.splits.flatMap { it.inside }
    for (p in pieces) ops += Operation.AddStroke(s.pageId, p)
    val before = state.strokes(s.pageId)
    val cutIds = s.splits.mapTo(HashSet()) { it.originalId }
    val sim = ArrayList<Stroke>(before.size + pieces.size)
    for (st in before) if (st.id !in cutIds) sim += st
    for (sp in s.splits) sim += sp.outside
    sim += pieces
    val selectedIds = s.strokeIds + pieces.map { it.id }
    val target = arranged(sim, op) { it.id in selectedIds }
    if (target.map { it.id } != sim.map { it.id }) {
        for (st in sim) if (st.id in selectedIds) ops += Operation.EraseStroke(s.pageId, st.id)
        for ((i, st) in target.withIndex()) if (st.id in selectedIds) ops += Operation.AddStroke(s.pageId, st, i)
    }
    val els = state.elements(s.pageId)
    val targetEls = arranged(els, op) { it.id in s.elementIds }
    if (targetEls.map { it.id } != els.map { it.id }) {
        val first = els.indices.first { els[it].id != targetEls[it].id }
        // Taken off from the top so that undo puts them back in the order they had.
        for (i in els.indices.reversed()) if (i >= first) ops += Operation.RemoveElement(s.pageId, els[i].id)
        for (i in first until targetEls.size) ops += Operation.PutElement(s.pageId, targetEls[i])
    }
    if (ops.isEmpty()) return false
    perform(ops, HistoryKind.Move, op.label)
    selection = Selection(s.pageId, selectedIds, s.elementIds)
    return true
}

/** Whether any selected element is drawn in front of the ink (true), under it (false), or none can be placed (null). */
fun EditorState.inFrontOfInk(): Boolean? {
    val s = liveSelection() ?: return null
    val els = s.elementIds.mapNotNull { state.element(s.pageId, it) }.filter { it.type in FRONT_KINDS }
    if (els.isEmpty()) return null
    return els.all { it.over == true }
}

private val FRONT_KINDS = setOf(ElementKind.Text, ElementKind.Shape, ElementKind.Sticker, ElementKind.Image, ElementKind.Table, ElementKind.Graph)

/** Draws the selected text, shapes, stickers and pictures in front of the ink, or back under it. */
fun EditorState.setInFrontOfInk(front: Boolean): Boolean {
    val s = liveSelection() ?: return false
    val ops = s.elementIds.mapNotNull { id ->
        val e = state.element(s.pageId, id) ?: return@mapNotNull null
        if (e.type !in FRONT_KINDS || (e.over == true) == front) null else Operation.PutElement(s.pageId, e.copy(over = front.takeIf { it }))
    }
    if (ops.isEmpty()) return false
    perform(ops, HistoryKind.Move, if (front) "In front of ink" else "Behind ink")
    return true
}
