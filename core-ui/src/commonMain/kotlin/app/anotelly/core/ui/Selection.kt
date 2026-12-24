package app.anotelly.core.ui

import app.anotelly.core.model.ElementKind
import app.anotelly.core.model.Affine
import app.anotelly.core.model.PageElement
import app.anotelly.core.model.Rect
import app.anotelly.core.model.Stroke
import app.anotelly.core.model.newId
import app.anotelly.core.model.oplog.Operation
import app.anotelly.core.model.oplog.HistoryKind
import app.anotelly.core.model.polygonContains
import app.anotelly.core.model.splitByPolygon
import app.anotelly.core.model.transformed
import app.anotelly.core.model.union

/**
 * What the lasso picked on one page: whole strokes ([strokeIds]), page elements, and strokes the
 * loop cuts through ([splits]). A cut stroke stays whole in the notebook until the selection is
 * changed (moved, deleted, recoloured…); then the original is erased and its pieces added, in
 * the same undo step as the change.
 */
data class Selection(
    val pageId: String,
    val strokeIds: Set<String>,
    val elementIds: Set<String> = emptySet(),
    val splits: List<SplitStroke> = emptyList(),
) {
    val isEmpty get() = strokeIds.isEmpty() && elementIds.isEmpty() && splits.isEmpty()
}

/** A stroke the lasso cuts: the pieces inside the loop are selected, the others stay put. */
class SplitStroke(val originalId: String, val inside: List<Stroke>, val outside: List<Stroke>)

/**
 * Copied strokes and elements, in page units relative to the copied group's top-left corner.
 * App-wide, so a copy in one notebook pastes into another.
 */
object InkClipboard {
    var marker: String? = null
        internal set
    fun matches(value: String?) = !isEmpty && marker != null && marker == value
    var strokes: List<Stroke> = emptyList()
        internal set
    var elements: List<app.anotelly.core.model.PageElement> = emptyList()
        internal set
    /** Files the copied elements use, so they paste into another notebook too. */
    var assets: List<app.anotelly.core.model.Asset> = emptyList()
        internal set
    val isEmpty get() = strokes.isEmpty() && elements.isEmpty()
}

/**
 * Selects what the closed loop [poly] (page units of page [pageId]) surrounds; empty clears.
 * Strokes wholly inside are selected whole. Strokes the loop crosses are cut at the loop and only
 * their inside pieces are selected. Elements count when their centre is inside.
 *
 * [mode]: [LassoMode.Replace] starts a new selection; [LassoMode.Add] adds what the loop
 * surrounds to the selection on the same page; [LassoMode.Subtract] takes it out (a stroke the
 * loop cuts through loses only the part inside the loop).
 */
fun EditorState.selectInLasso(pageId: String, poly: FloatArray, mode: LassoMode = LassoMode.Replace) {
    if (poly.size < 6) { if (mode == LassoMode.Replace) selection = null; return }
    val cur = if (mode == LassoMode.Replace) null else liveSelection()?.takeIf { it.pageId == pageId }
    when {
        cur == null && mode == LassoMode.Subtract -> return
        cur == null -> selection = lassoSelection(pageId, poly)?.let { withGroups(it) }
        mode == LassoMode.Add -> selection = addToSelection(cur, poly)?.let { withGroups(it) }
        else -> selection = subtractFromSelection(cur, poly)
    }
}

private fun EditorState.lassoSelection(pageId: String, poly: FloatArray): Selection? {
    val whole = HashSet<String>()
    val splits = ArrayList<SplitStroke>()
    val prefs = tools.selectPrefs
    for (s in state.visibleStrokes(pageId)) {
        if (s.points.size == 0 || !prefs.allows(s)) continue
        val parts = s.points.splitByPolygon(poly)
        when {
            parts.isWhollyOutside -> {}
            parts.isWhollyInside -> whole += s.id
            else -> splits += SplitStroke(
                s.id,
                // Stamp-brush pieces keep exactly the dabs they had in the whole stroke.
                parts.inside.mapIndexed { k, it -> app.anotelly.core.ink.stamp.StampStrokes.piece(s, newId(), it, parts.insideStarts[k]) },
                parts.outside.mapIndexed { k, it -> app.anotelly.core.ink.stamp.StampStrokes.piece(s, newId(), it, parts.outsideStarts[k]) },
            )
        }
    }
    val elements = state.drawnElements(pageId).filter { e -> e.locked != true && prefs.allows(e) && polygonContains(poly, e.centerX, e.centerY) }.map { it.id }.toSet()
    return Selection(pageId, whole, elements, splits).takeIf { !it.isEmpty }
}

/** Pieces of [pieces] (strokes of the same original) that [poly] holds, and those it does not. */
private fun splitPieces(pieces: List<Stroke>, poly: FloatArray): Pair<List<Stroke>, List<Stroke>> {
    val inside = ArrayList<Stroke>()
    val outside = ArrayList<Stroke>()
    for (p in pieces) {
        if (p.points.size == 0) continue
        val parts = p.points.splitByPolygon(poly)
        when {
            parts.isWhollyOutside -> outside += p
            parts.isWhollyInside -> inside += p
            else -> {
                parts.inside.forEachIndexed { k, pts -> inside += app.anotelly.core.ink.stamp.StampStrokes.piece(p, newId(), pts, parts.insideStarts[k]) }
                parts.outside.forEachIndexed { k, pts -> outside += app.anotelly.core.ink.stamp.StampStrokes.piece(p, newId(), pts, parts.outsideStarts[k]) }
            }
        }
    }
    return inside to outside
}

private fun EditorState.addToSelection(cur: Selection, poly: FloatArray): Selection? {
    val whole = HashSet(cur.strokeIds)
    val splits = LinkedHashMap<String, SplitStroke>()
    for (sp in cur.splits) splits[sp.originalId] = sp
    val prefs = tools.selectPrefs
    for (s in state.visibleStrokes(cur.pageId)) {
        if (s.id in whole || s.points.size == 0 || !prefs.allows(s)) continue
        val sp = splits[s.id]
        if (sp == null) {
            val parts = s.points.splitByPolygon(poly)
            when {
                parts.isWhollyOutside -> {}
                parts.isWhollyInside -> whole += s.id
                else -> splits[s.id] = SplitStroke(
                    s.id,
                    parts.inside.mapIndexed { k, it -> app.anotelly.core.ink.stamp.StampStrokes.piece(s, newId(), it, parts.insideStarts[k]) },
                    parts.outside.mapIndexed { k, it -> app.anotelly.core.ink.stamp.StampStrokes.piece(s, newId(), it, parts.outsideStarts[k]) },
                )
            }
        } else {
            // The loop picks up more of the pieces that were left out.
            val (nowIn, stillOut) = splitPieces(sp.outside, poly)
            if (stillOut.isEmpty()) { splits.remove(s.id); whole += s.id } else splits[s.id] = SplitStroke(s.id, sp.inside + nowIn, stillOut)
        }
    }
    val elements = cur.elementIds + state.drawnElements(cur.pageId).filter { e -> e.locked != true && prefs.allows(e) && polygonContains(poly, e.centerX, e.centerY) }.map { it.id }
    return Selection(cur.pageId, whole, elements, splits.values.toList()).takeIf { !it.isEmpty }
}

private fun EditorState.subtractFromSelection(cur: Selection, poly: FloatArray): Selection? {
    val whole = HashSet<String>()
    val splits = LinkedHashMap<String, SplitStroke>()
    for (id in cur.strokeIds) {
        val s = state.stroke(cur.pageId, id) ?: continue
        if (s.points.size == 0) continue
        val parts = s.points.splitByPolygon(poly)
        when {
            parts.isWhollyOutside -> whole += id
            parts.isWhollyInside -> {}
            else -> splits[id] = SplitStroke(
                id,
                // What the loop does not cover stays selected.
                parts.outside.mapIndexed { k, it -> app.anotelly.core.ink.stamp.StampStrokes.piece(s, newId(), it, parts.outsideStarts[k]) },
                parts.inside.mapIndexed { k, it -> app.anotelly.core.ink.stamp.StampStrokes.piece(s, newId(), it, parts.insideStarts[k]) },
            )
        }
    }
    for (sp in cur.splits) {
        val (removed, kept) = splitPieces(sp.inside, poly)
        if (removed.isEmpty()) splits[sp.originalId] = sp
        else if (kept.isNotEmpty()) splits[sp.originalId] = SplitStroke(sp.originalId, kept, sp.outside + removed)
    }
    val elements = cur.elementIds.filter { id ->
        val e = state.element(cur.pageId, id)
        e != null && !polygonContains(poly, e.centerX, e.centerY)
    }.toSet()
    return Selection(cur.pageId, whole, elements, splits.values.toList()).takeIf { !it.isEmpty }
}

/** Selects everything on [pageId]: its strokes and elements. */
fun EditorState.selectAll(pageId: String) {
    val prefs = tools.selectPrefs
    val strokes = state.visibleStrokes(pageId).filter { it.points.size > 0 && prefs.allows(it) }.map { it.id }.toSet()
    val els = state.drawnElements(pageId).filter { it.locked != true && prefs.allows(it) }.map { it.id }.toSet()
    selection = Selection(pageId, strokes, els).takeIf { !it.isEmpty }?.let { withGroups(it) }
}

/** The selection with ids that no longer exist (undo, erase) dropped; null when nothing is left. */
fun EditorState.liveSelection(): Selection? {
    val s = selection ?: return null
    observeContent() // what is selected can be erased or undone away
    if (state.page(s.pageId) == null) return null
    val ids = s.strokeIds.filterTo(HashSet()) { state.stroke(s.pageId, it) != null }
    val els = s.elementIds.filterTo(HashSet()) { state.element(s.pageId, it)?.let { e -> e.locked != true } == true }
    val splits = s.splits.filter { state.stroke(s.pageId, it.originalId) != null }
    return Selection(s.pageId, ids, els, splits).takeIf { !it.isEmpty }
}

/** The selected strokes as drawn: whole strokes from the notebook, plus the inside pieces of cut ones. */
fun EditorState.selectedStrokes(s: Selection): List<Stroke> =
    s.strokeIds.mapNotNull { state.stroke(s.pageId, it) } + s.splits.flatMap { it.inside }

/** Draw inputs for one moving-selection frame; never retained across frames or used for edits. */
internal class MovingSelectionDraw(
    val pageId: String,
    val bounds: Rect,
    val strokes: List<Stroke>,
    val elements: List<PageElement>,
    val splits: List<SplitStroke>,
)

internal fun EditorState.resolveMovingSelectionDraw(onStrokeVisited: (() -> Unit)? = null): MovingSelectionDraw? {
    val s = selection ?: return null
    if (state.page(s.pageId) == null) return null

    val remaining = HashSet<String>()
    remaining.addAll(s.strokeIds)
    for (split in s.splits) remaining += split.originalId
    val found = HashMap<String, Stroke>()
    if (remaining.isNotEmpty()) {
        for (stroke in state.strokes(s.pageId)) {
            onStrokeVisited?.invoke()
            if (remaining.remove(stroke.id)) {
                found[stroke.id] = stroke
                if (remaining.isEmpty()) break
            }
        }
    }

    // Keep the same filtered HashSet order, then append the cut pieces in their original order.
    val whole = s.strokeIds.filterTo(HashSet()) { it in found }
    val splits = s.splits.filter { it.originalId in found }
    val strokes = whole.map { found.getValue(it) } + splits.flatMap { it.inside }
    val foundElements = HashMap<String, PageElement>()
    val ids = s.elementIds.filterTo(HashSet()) { id ->
        val element = state.element(s.pageId, id)
        if (element == null || element.locked == true) false
        else { foundElements[id] = element; true }
    }
    val elements = ids.map { foundElements.getValue(it) }
    val bounds = union(strokes.map { it.bounds() } + elements.map { it.bounds }) ?: return null
    return MovingSelectionDraw(s.pageId, bounds, strokes, elements, splits)
}

/** Ops that make the cuts real: each cut stroke is erased and its outside pieces are added. */
internal fun splitOps(s: Selection): List<Operation> = s.splits.flatMap { sp ->
    listOf<Operation>(Operation.EraseStroke(s.pageId, sp.originalId)) + sp.outside.map { Operation.AddStroke(s.pageId, it) }
}

/** Bounds of the selection in page units of its page: only the selected pieces count. */
fun EditorState.selectionBounds(): Rect? {
    val s = liveSelection() ?: return null
    return union(selectedStrokes(s).map { it.bounds() } + s.elementIds.mapNotNull { state.element(s.pageId, it)?.bounds })
}

/**
 * True while [strokeId] is being dragged (the platform skips it; the tool layer draws the
 * preview). For a cut stroke the whole original is hidden and the tool layer draws its pieces.
 */
fun EditorState.isHidden(strokeId: String): Boolean {
    if (selectionPreview == null) return false
    val s = selection ?: return false
    return strokeId in s.strokeIds || s.splits.any { it.originalId == strokeId }
}

/** Moves, scales or rotates the selection by [t] (page units) as one undo step. */
fun EditorState.transformSelection(t: Affine, label: String? = null) {
    val s = liveSelection() ?: return
    if (t.isIdentity) return
    val ops = ArrayList<Operation>(splitOps(s))
    val newIds = HashSet<String>()
    for (id in s.strokeIds) {
        val old = state.stroke(s.pageId, id) ?: continue
        val moved = old.transformed(t, newId())
        newIds += moved.id
        ops += Operation.EraseStroke(s.pageId, id)
        ops += Operation.AddStroke(s.pageId, moved)
    }
    for (piece in s.splits.flatMap { it.inside }) {
        val moved = piece.transformed(t, newId())
        newIds += moved.id
        ops += Operation.AddStroke(s.pageId, moved)
    }
    for (id in s.elementIds) {
        val e = state.element(s.pageId, id) ?: continue
        // Converted text moves with the ink hidden under it.
        ops += inkTextOps(s.pageId, e, e.transformed(t)) { st, newStrokeId -> st.transformed(t, newStrokeId) }
    }
    val rotated = t.b != 0f || t.c != 0f
    val scaled = !rotated && (t.a != 1f || t.d != 1f)
    val mirrored = t.a * t.d - t.b * t.c < 0f
    perform(ops, HistoryKind.Move, label ?: if (mirrored) "Flip selection" else if (rotated) "Rotate selection" else if (scaled) "Resize selection" else "Move selection")
    selection = Selection(s.pageId, newIds, s.elementIds)
}

/** Mirrors the selection left-right ([horizontal]) or top-bottom about the middle of its box. */
fun EditorState.flipSelection(horizontal: Boolean) {
    val b = selectionBounds() ?: return
    val cx = (b.left + b.right) / 2
    val cy = (b.top + b.bottom) / 2
    transformSelection(if (horizontal) Affine(-1f, 0f, 0f, 1f, 2 * cx, 0f) else Affine(1f, 0f, 0f, -1f, 0f, 2 * cy), if (horizontal) "Flip left-right" else "Flip top-bottom")
}

/** Turns the selection a quarter turn about the middle of its box. */
fun EditorState.rotateSelection90(clockwise: Boolean) {
    val b = selectionBounds() ?: return
    val a = (if (clockwise) 1 else -1) * (kotlin.math.PI / 2).toFloat()
    transformSelection(Affine.rotate(a, (b.left + b.right) / 2, (b.top + b.bottom) / 2), if (clockwise) "Turn right" else "Turn left")
}

fun EditorState.deleteSelection(label: String = "Delete selection") {
    val s = liveSelection() ?: return
    val hidden = s.elementIds.mapNotNull { state.element(s.pageId, it) }.flatMap { coveredBy(s.pageId, it) }
    perform(splitOps(s) + (s.strokeIds + hidden.map { it.id }).map { Operation.EraseStroke(s.pageId, it) } + s.elementIds.map { Operation.RemoveElement(s.pageId, it) }, HistoryKind.Erase, label)
    selection = null
}

/** Sets the colour of the selected strokes and text, keeping each one's opacity. */
fun EditorState.recolorSelection(argb: Int) {
    val s = liveSelection() ?: return
    val ops = ArrayList<Operation>()
    val newIds = HashSet<String>()
    for (id in s.strokeIds) {
        val old = state.stroke(s.pageId, id) ?: continue
        val color = (old.brush.colorArgb and 0xFF000000.toInt()) or (argb and 0xFFFFFF)
        if (color == old.brush.colorArgb) { newIds += id; continue }
        val c = old.copy(id = newId(), brush = old.brush.copy(colorArgb = color))
        newIds += c.id
        ops += Operation.EraseStroke(s.pageId, id)
        ops += Operation.AddStroke(s.pageId, c)
    }
    for (id in s.elementIds) {
        val e = state.element(s.pageId, id) ?: continue
        if (!e.type.recolorable) continue
        // The whole box takes the colour: words with one of their own lose it, links stay links.
        val recolored = e.copy(color = (e.color and 0xFF000000.toInt()) or (argb and 0xFFFFFF), spans = e.spans?.let { l -> app.anotelly.core.model.TextSpans.clean(l.map { it.copy(color = null) }, e.text.orEmpty().length) })
        if (recolored == e) continue
        ops += inkTextOps(s.pageId, e, recolored) { st, newStrokeId ->
            st.copy(id = newStrokeId, brush = st.brush.copy(colorArgb = (st.brush.colorArgb and 0xFF000000.toInt()) or (argb and 0xFFFFFF)))
        }
    }
    val pieces = s.splits.flatMap { it.inside }
    if (pieces.any { (it.brush.colorArgb and 0xFFFFFF) != (argb and 0xFFFFFF) }) {
        ops.addAll(0, splitOps(s))
        for (piece in pieces) {
            val c = piece.copy(id = newId(), brush = piece.brush.copy(colorArgb = (piece.brush.colorArgb and 0xFF000000.toInt()) or (argb and 0xFFFFFF)))
            newIds += c.id
            ops += Operation.AddStroke(s.pageId, c)
        }
    } else if (pieces.isNotEmpty()) {
        // Nothing to recolour in the cut pieces: keep the selection as it is.
        if (ops.isNotEmpty()) perform(ops, HistoryKind.Style, "Change colour")
        selection = Selection(s.pageId, newIds, s.elementIds, s.splits)
        return
    }
    if (ops.isNotEmpty()) perform(ops, HistoryKind.Style, "Change colour")
    selection = Selection(s.pageId, newIds, s.elementIds)
}

fun EditorState.copySelection(): Boolean {
    val s = liveSelection() ?: return false
    val b = selectionBounds() ?: return false
    val back = Affine.translate(-b.left, -b.top)
    // A heading goes along when all of its ink does.
    val taken = s.strokeIds + selectedInkText().flatMap { it.strokeIds.orEmpty() }
    val elements = s.elementIds.mapNotNull { state.element(s.pageId, it) } + state.elements(s.pageId).filter { h -> h.type == ElementKind.InkHeading && h.strokeIds.orEmpty().filter { state.stroke(s.pageId, it) != null }.let { it.isNotEmpty() && taken.containsAll(it) } }
    InkClipboard.marker = "Anotelly:" + newId()
    searchApp?.capture?.writeMarker?.invoke(InkClipboard.marker!!)
    InkClipboard.strokes = (selectedStrokes(s) + elements.filter { it.type != ElementKind.InkHeading }.flatMap { coveredBy(s.pageId, it) }).map { it.transformed(back, it.id) }
    InkClipboard.elements = elements.map { it.transformed(back) }
    InkClipboard.assets = elements.flatMap { listOfNotNull(it.assetId, it.sourceAssetId, it.outlineAsset) }.distinct().mapNotNull { state.asset(it) }
    return true
}

fun EditorState.cutSelection() {
    if (copySelection()) deleteSelection("Cut")
}

/**
 * Pastes the clipboard onto [pageId] with its top-left at ([x], [y]) page units (clamped onto the
 * page), as new strokes, and selects them.
 */
fun EditorState.paste(pageId: String, x: Float, y: Float, label: String = "Paste") {
    val (ops, sel) = pasteOps(pageId, x, y) ?: return
    perform(ops, HistoryKind.Paste, label)
    selection = sel(state.coveredStrokeIds(pageId))
}

/** The ops that paste the clipboard on [pageId] and a function making the new selection (given the covered stroke ids). */
private fun EditorState.pasteOps(pageId: String, x: Float, y: Float): Pair<List<Operation>, (Set<String>) -> Selection?>? {
    if (InkClipboard.isEmpty) return null
    val page = state.page(pageId) ?: return null
    val w = clipboardBounds()
    val px = x.coerceIn(0f, maxOf(0f, page.width - (w?.width ?: 0f)))
    val py = y.coerceIn(0f, maxOf(0f, page.height - (w?.height ?: 0f)))
    val t = Affine.translate(px, py)
    val ids = InkClipboard.strokes.associate { it.id to newId() }
    // A pasted group is a new group: copies never share an id with the original.
    val groups = HashMap<String, String>()
    fun regroup(g: String?) = g?.let { groups.getOrPut(it) { newId() } }
    val strokes = InkClipboard.strokes.map { it.transformed(t, ids.getValue(it.id)).let { n -> n.copy(group = regroup(n.group)) } }
    val transfer = AssetTransfer(state,InkClipboard.assets.associateBy { it.id }::get)
    val elements = InkClipboard.elements.map { e -> transfer.remap(e).transformed(t).copy(id = newId(), strokeIds = e.strokeIds?.mapNotNull { ids[it] }, group = regroup(e.group)) }
    val assets = transfer.operations
    val added = assets.associate { it.asset.id to it.asset }
    if (!fits(pageId,elements.mapNotNull { e -> e.assetId?.let { state.asset(it) ?: added[it] } })) return null
    val ops = assets + strokes.map { Operation.AddStroke(pageId, it) } + elements.map { Operation.PutElement(pageId, it) }
    return ops to { covered -> Selection(pageId, strokes.map { it.id }.filter { it !in covered }.toSet(), elements.filter { it.type != ElementKind.InkHeading }.map { it.id }.toSet()) }
}

/**
 * Copies the selection to page [target] of this notebook (same place on the page, or with its
 * top-left at ([x], [y]) when given), or moves it there ([move]), as one undo step; the copy stays
 * selected on the new page. Nothing changes when the page cannot be read or the picture limit
 * is passed. Returns whether it happened.
 */
fun EditorState.sendSelectionToPage(target: String, move: Boolean, x: Float? = null, y: Float? = null): Boolean {
    val s = liveSelection() ?: return false
    if (target == s.pageId && move && x == null) return false
    val b = selectionBounds() ?: return false
    if (state.page(target) == null) return false
    // The page is read in first; a page that cannot be read leaves everything where it was.
    if (runCatching { state.strokes(target); state.isLoaded(target) }.getOrDefault(false).not()) { hint = "That page could not be opened. Nothing was moved."; return false }
    if (!copySelection()) return false
    val (ops, sel) = pasteOps(target, x ?: b.left, y ?: b.top) ?: return false
    if (!move) {
        perform(ops, HistoryKind.Paste, "Copy to page")
        selection = sel(state.coveredStrokeIds(target))
        return true
    }
    val hidden = s.elementIds.mapNotNull { state.element(s.pageId, it) }.flatMap { coveredBy(s.pageId, it) }
    val removal = splitOps(s) + (s.strokeIds + hidden.map { it.id }).map { Operation.EraseStroke(s.pageId, it) } + s.elementIds.map { Operation.RemoveElement(s.pageId, it) }
    perform(ops + removal, HistoryKind.Move, "Move to page")
    selection = sel(state.coveredStrokeIds(target))
    return true
}

/** Copies the selection and pastes it 16 units down and right. */
fun EditorState.duplicateSelection() {
    val b = selectionBounds() ?: return
    val s = selection ?: return
    if (copySelection()) paste(s.pageId, b.left + 16f, b.top + 16f, "Duplicate")
}

/** Size of what is on the clipboard (its top-left is at 0, 0), or null when empty. */
fun clipboardBounds(): Rect? = union(InkClipboard.strokes.map { it.bounds() } + InkClipboard.elements.map { it.bounds })
