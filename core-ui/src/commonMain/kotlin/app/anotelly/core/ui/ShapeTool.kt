package app.anotelly.core.ui

import app.anotelly.core.model.BoxHandle
import app.anotelly.core.model.ElementKind
import app.anotelly.core.model.PageElement
import app.anotelly.core.model.ShapeGeometry
import app.anotelly.core.model.ShapeSnap
import app.anotelly.core.model.ShapeType
import app.anotelly.core.model.newId
import app.anotelly.core.model.oplog.HistoryKind
import app.anotelly.core.model.oplog.Operation
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * An element being drawn or reshaped. [replaces] is the stored element it stands in for (hidden
 * while the draft shows); null for a new one. [guideX] and [guideY] are snap guide lines (page units).
 */
class ElementDraft(
    val pageId: String,
    val element: PageElement,
    val replaces: String?,
    val guideX: List<Float> = emptyList(),
    val guideY: List<Float> = emptyList(),
)

/** Side of a shape or text box that a tap without a drag gives, in page units. */
const val TAP_SHAPE_SIZE = 100f

/** Handle pull distance for the rotate handle, in dp. */
const val ROTATE_HANDLE_DP = 28f

/** Elements that show the box handles (eight resize handles and a rotate handle) when picked alone. */
fun PageElement.hasBoxHandles() = type == ElementKind.Shape || type == ElementKind.Image || type == ElementKind.Sticker || type == ElementKind.Text || type == ElementKind.Table || type == ElementKind.Graph

/** The one element the selection is made of, when it is only that. */
fun EditorState.singleElement(): Pair<String, PageElement>? {
    val s = liveSelection() ?: return null
    if (s.strokeIds.isNotEmpty() || s.splits.isNotEmpty() || s.elementIds.size != 1) return null
    val e = state.element(s.pageId, s.elementIds.first()) ?: return null
    return if (e.hasBoxHandles()) s.pageId to e else null
}

/** Where a point snaps to: the page's other elements, the grid, and the margins; with the guides it lined up with. */
class Snapped(val x: Float, val y: Float, val guideX: List<Float>, val guideY: List<Float>)

/**
 * ([x], [y]) page units snapped as the Shape settings say. [tol] is the pull distance in page
 * units (a few dp on screen, so it feels the same at every zoom). [ignore] is not a target.
 */
fun EditorState.snapPoint(pageId: String, x: Float, y: Float, tol: Float, ignore: String? = null): Snapped {
    val cfg = tools.shape
    var sx = x
    var sy = y
    val gx = ArrayList<Float>()
    val gy = ArrayList<Float>()
    if (cfg.snapGrid) { sx = ShapeSnap.grid(sx, cfg.grid); sy = ShapeSnap.grid(sy, cfg.grid) }
    else if (cfg.snapObjects) {
        val others = elements(pageId).filter { it.id != ignore && it.type != ElementKind.Tape && it.type != ElementKind.Mask }
        val page = state.page(pageId)
        val tx = ShapeSnap.targetsX(others) + listOfNotNull(page?.let { it.width / 2 })
        val ty = ShapeSnap.targetsY(others) + listOfNotNull(page?.let { it.height / 2 })
        val nx = ShapeSnap.toTargets(sx, tx, tol)
        val ny = ShapeSnap.toTargets(sy, ty, tol)
        if (nx != sx) gx += nx
        if (ny != sy) gy += ny
        sx = nx; sy = ny
    }
    return Snapped(sx, sy, gx, gy)
}

/**
 * The shape the Shape tool makes from a drag from ([x0], [y0]) to ([x1], [y1]) on [pageId]
 * (page units). A tap (no real drag) gives a default size centred on the point.
 */
fun EditorState.shapeFromDrag(pageId: String, x0: Float, y0: Float, x1: Float, y1: Float, tol: Float, tap: Boolean, equalSides: Boolean = false): ElementDraft? {
    val page = state.page(pageId) ?: return null
    val cfg = tools.shape
    val line = cfg.type.line
    var ax = x0.coerceIn(0f, page.width); var ay = y0.coerceIn(0f, page.height)
    var bx = x1.coerceIn(0f, page.width); var by = y1.coerceIn(0f, page.height)
    var guideX = emptyList<Float>()
    var guideY = emptyList<Float>()
    if (tap) {
        val size = min(TAP_SHAPE_SIZE, min(page.width, page.height))
        ax = (x0 - size / 2).coerceIn(0f, max(0f, page.width - size))
        ay = (y0 - size / 2).coerceIn(0f, max(0f, page.height - size))
        bx = ax + size
        by = if (line) ay else ay + size
    } else {
        val a = snapPoint(pageId, ax, ay, tol)
        ax = a.x; ay = a.y
        if (line && cfg.snapAngle) {
            val (dx, dy) = ShapeSnap.angle(bx - ax, by - ay, cfg.angleStep)
            bx = ax + dx; by = ay + dy
        } else {
            val b = snapPoint(pageId, bx, by, tol)
            bx = b.x; by = b.y
            guideX = b.guideX; guideY = b.guideY
        }
        if (!line && (cfg.equalSides || equalSides)) {
            val side = max(abs(bx - ax), abs(by - ay))
            bx = ax + side * if (bx >= ax) 1f else -1f
            by = ay + side * if (by >= ay) 1f else -1f
        }
        bx = bx.coerceIn(0f, page.width); by = by.coerceIn(0f, page.height)
    }
    // The stored arrow has its head at the first end; you drag towards what it points at.
    if (cfg.type == app.anotelly.core.model.ShapeType.Arrow) { val sx = ax; val sy = ay; ax = bx; ay = by; bx = sx; by = sy }
    val e = PageElement(
        newId(), ElementKind.Shape.id,
        min(ax, bx), min(ay, by), abs(bx - ax).let { if (line) it else max(it, ShapeGeometry.MIN_SIDE) }, abs(by - ay).let { if (line) it else max(it, ShapeGeometry.MIN_SIDE) },
        color = cfg.color, shape = cfg.type.id, fill = cfg.fill.takeIf { it != 0 && !line }, strokeW = cfg.width, dash = cfg.dash,
        flipX = (bx < ax).takeIf { it && line }, flipY = (by < ay).takeIf { it && line },
    )
    return ElementDraft(pageId, e, null, guideX, guideY)
}

/** Stores a drawn shape as one undo step and selects it. */
fun EditorState.commitShape(draft: ElementDraft) {
    perform(listOf(Operation.PutElement(draft.pageId, draft.element)), HistoryKind.Object, "Add shape")
    selection = Selection(draft.pageId, emptySet(), setOf(draft.element.id))
}

/** Applies a property change to the selected shapes or text boxes as one undo step. */
fun EditorState.editSelectedElements(label: String, kinds: Set<ElementKind>? = null, change: (PageElement) -> PageElement) {
    val s = liveSelection() ?: return
    val ops = ArrayList<Operation>()
    for (id in s.elementIds) {
        val e = state.element(s.pageId, id) ?: continue
        if (kinds != null && e.type !in kinds) continue
        val n = change(e)
        if (n != e) ops += Operation.PutElement(s.pageId, n)
    }
    if (ops.isNotEmpty()) perform(ops, HistoryKind.Style, label)
}

/** Elements of the selection that are shapes. */
fun EditorState.selectedShapes(): List<PageElement> {
    val s = liveSelection() ?: return emptyList()
    return s.elementIds.mapNotNull { state.element(s.pageId, it) }.filter { it.type == ElementKind.Shape }
}

/** Elements of the selection that are text boxes. */
fun EditorState.selectedTexts(): List<PageElement> {
    val s = liveSelection() ?: return emptyList()
    return s.elementIds.mapNotNull { state.element(s.pageId, it) }.filter { it.type == ElementKind.Text }
}

/** Handle positions for [e] in page units: the eight box handles, or the two ends of a line. */
class BoxHandles(val points: List<Pair<BoxHandle, Pair<Float, Float>>>, val rotate: Pair<Float, Float>?, val lineEnds: List<Pair<Float, Float>>?)

fun boxHandles(e: PageElement, rotateDistance: Float): BoxHandles {
    val shapeLine = e.type == ElementKind.Shape && ShapeType.fromId(e.shape).line
    if (shapeLine) {
        val ends = ShapeGeometry.lineEnds(e)
        val c = cos(e.rotation); val s = sin(e.rotation)
        fun turn(x: Float, y: Float): Pair<Float, Float> {
            val dx = x - e.centerX; val dy = y - e.centerY
            return (e.centerX + dx * c - dy * s) to (e.centerY + dx * s + dy * c)
        }
        return BoxHandles(emptyList(), null, listOf(turn(ends[0], ends[1]), turn(ends[2], ends[3])))
    }
    val pts = BoxHandle.entries.map { it to ShapeGeometry.handlePoint(e, it) }
    val top = ShapeGeometry.handlePoint(e, BoxHandle.Top)
    val rot = (top.first + sin(e.rotation) * rotateDistance) to (top.second - cos(e.rotation) * rotateDistance)
    return BoxHandles(pts, rot, null)
}

/** The rotation that puts the rotate handle on ([px], [py]) for a box centred ([cx], [cy]); snaps near multiples of [step] degrees. */
fun rotationTowards(cx: Float, cy: Float, px: Float, py: Float, snap: Boolean, step: Float = 15f): Float {
    var a = atan2(py - cy, px - cx) + (PI / 2).toFloat()
    if (snap && step > 0f) {
        val st = step * PI.toFloat() / 180f
        val near = (a / st).roundToInt() * st
        if (abs(a - near) < 0.07f) a = near
    }
    // Keep it in -PI..PI.
    val full = (2 * PI).toFloat()
    while (a > PI) a -= full
    while (a < -PI) a += full
    return a
}

/** [e] after dragging box handle [h] to ([px], [py]); text boxes reflow (the font scales on corners). */
fun EditorState.resizeElementDraft(pageId: String, e: PageElement, h: BoxHandle, px: Float, py: Float, tol: Float, uniform: Boolean): ElementDraft {
    val snapped = snapPoint(pageId, px, py, tol, e.id)
    val keep = uniform || e.type == ElementKind.Image || e.type == ElementKind.Sticker || (e.type == ElementKind.Text && h.corner)
    var n = ShapeGeometry.resize(e, h, snapped.x, snapped.y, keepAspect = keep, minSide = if (e.type == ElementKind.Text) 24f else ShapeGeometry.MIN_SIDE)
    if (e.type == ElementKind.Text) {
        // Corners scale the writing with the box; sides only change how it wraps.
        if (h.corner && e.w > 0f) n = n.copy(fontSize = ((e.fontSize ?: 14f) * n.w / e.w).coerceIn(4f, 400f))
        n = n.copy(flipX = null, flipY = null)
        val fit = textHeightOf?.invoke(n) ?: 0f
        if (h.dx != 0 && h.dy == 0 && fit > 0f) n = n.copy(h = max(fit, 8f), y = n.y + (n.h - max(fit, 8f)) / 2)
    }
    return ElementDraft(pageId, n, e.id, snapped.guideX, snapped.guideY)
}

/** Commits a draft that replaces a stored element, as one undo step. */
fun EditorState.commitElementDraft(draft: ElementDraft, label: String) {
    perform(listOf(Operation.PutElement(draft.pageId, draft.element)), HistoryKind.Move, label)
}

/** Whether point ([x], [y]) page units is on [e] (shapes by their outline, others by their box). */
fun hitsElement(e: PageElement, x: Float, y: Float, tol: Float): Boolean =
    if (e.type == ElementKind.Shape) ShapeGeometry.hit(e, x, y, tol) else e.contains(x, y)

/** The topmost shape or box element of [pageId] under ([x], [y]), or null. */
fun EditorState.elementAt(pageId: String, x: Float, y: Float, tol: Float): PageElement? =
    state.drawnElements(pageId).lastOrNull { it.hasBoxHandles() && hitsElement(it, x, y, tol) }

/**
 * Shapes on [pageId] touched by an eraser of [radius] moving from ([x0], [y0]) to ([x1], [y1]),
 * page units: the outline, or the inside of a filled shape, within the eraser's reach anywhere
 * along the segment (sampled every half radius, so a fast move does not skip a thin shape).
 */
fun EditorState.shapesHitAlong(pageId: String, x0: Float, y0: Float, x1: Float, y1: Float, radius: Float): List<PageElement> {
    val shapes = state.drawnElements(pageId).filter { it.type == ElementKind.Shape }
    if (shapes.isEmpty()) return emptyList()
    val dx = x1 - x0; val dy = y1 - y0
    val n = max(1, kotlin.math.ceil(kotlin.math.sqrt(dx * dx + dy * dy) / max(radius / 2f, 0.01f)).toInt())
    return shapes.filter { e ->
        (0..n).any { k ->
            val t = k / n.toFloat()
            ShapeGeometry.hit(e, x0 + dx * t, y0 + dy * t, radius)
        }
    }
}

/**
 * Changes the type of the picked shapes to [type] (a separate, explicit action: the Shape tool's
 * own type only decides the next shape). Lines stay lines and closed shapes stay closed; areas
 * made by the paint bucket and shapes of the other kind are left as they are. One undo step.
 */
fun EditorState.changeSelectedShapeType(type: ShapeType) {
    if (type == ShapeType.Region) return
    editSelectedElements("Change shape type", setOf(ElementKind.Shape)) {
        val old = ShapeType.fromId(it.shape)
        if (old == ShapeType.Region || old.line != type.line) it else it.copy(shape = type.id)
    }
}

/** The type of the NEXT shape the Shape tool draws. Never touches a picked or existing shape. */
fun EditorState.chooseNextShapeType(type: ShapeType) {
    if (type == ShapeType.Region) return
    tools.shape = tools.shape.copy(type = type)
}
