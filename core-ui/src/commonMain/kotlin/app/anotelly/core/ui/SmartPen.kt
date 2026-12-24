package app.anotelly.core.ui

import app.anotelly.core.ink.Beautifier
import app.anotelly.core.ink.ShapeFit
import app.anotelly.core.ink.SnapShape
import app.anotelly.core.ink.StrokeGestures
import app.anotelly.core.model.BrushIds
import app.anotelly.core.model.ElementKind
import app.anotelly.core.model.PageElement
import app.anotelly.core.model.ShapeType
import app.anotelly.core.model.Stroke
import app.anotelly.core.model.StrokePoints
import app.anotelly.core.model.newId
import app.anotelly.core.model.oplog.HistoryKind
import app.anotelly.core.model.oplog.Operation

/** What the pen does with a finished stroke besides keeping it (docs/features/smart-pen.md). Saved on this device. */
data class PenGestures(
    /** A stroke snapped to a shape becomes an editable shape instead of ink. */
    val editableShapes: Boolean = true,
    /** Nearly straight highlighter strokes are made straight. */
    val straightHighlighter: Boolean = false,
    /** Rubbing back and forth over ink removes it. */
    val scribbleErase: Boolean = true,
) {
    fun encode() = "shapes=$editableShapes;straight=$straightHighlighter;scribble=$scribbleErase"

    companion object {
        fun decode(text: String?): PenGestures {
            val m = parseKeyValues(text)
            val d = PenGestures()
            return PenGestures(m["shapes"]?.let { it == "true" } ?: d.editableShapes, m["straight"]?.let { it == "true" } ?: d.straightHighlighter, m["scribble"]?.let { it == "true" } ?: d.scribbleErase)
        }
    }
}

/** What a held stroke snapped to: the kind for the hint, and either an element or cleaned ink. */
internal class HeldShape(val kind: SnapShape, val element: PageElement?, val points: StrokePoints?)

/** Snaps [stroke] when the pen rested at its end, or null. Ink pens give an editable shape when [editable]; other pens keep ink. */
internal fun snapStroke(stroke: Stroke, holdMs: Int, editable: Boolean): HeldShape? {
    if (!Beautifier.isHeld(stroke.points, holdMs)) return null
    val p = Beautifier.withoutHold(stroke.points)
    val keep = editable && (BrushIds.isInk(stroke.brush.brushId) || stroke.brush.brushId in PLAIN_PENS)
    fun styled(e: PageElement) = e.copy(id = newId(), color = stroke.brush.colorArgb, strokeW = stroke.brush.baseWidth.coerceIn(0.5f, 40f))
    val pressure = p.pressure(p.size / 2).coerceAtLeast(0.3f)
    ShapeFit.closed(p)?.let { e ->
        val kind = when (e.shape) { ShapeType.Ellipse.id -> SnapShape.Ellipse; ShapeType.Rectangle.id -> SnapShape.Rectangle; else -> SnapShape.Polygon }
        return if (keep) HeldShape(kind, styled(e), null) else HeldShape(kind, null, ShapeFit.ink(e, pressure))
    }
    val (kind, points) = Beautifier.recognize(p) ?: return null
    if (!keep || kind != SnapShape.Line && kind != SnapShape.Arrow) return HeldShape(kind, null, points)
    val type = if (kind == SnapShape.Line) ShapeType.Line else ShapeType.Arrow
    // An arrow's clean ink runs shaft, barb, back, barb: its tip is where the drawn shaft ended.
    val tip = if (type == ShapeType.Arrow) arrowTip(points) else points.size - 1
    return HeldShape(kind, styled(ShapeFit.line(type, points.x(0), points.y(0), points.x(tip), points.y(tip))), null)
}

private val PLAIN_PENS = setOf(BrushIds.PEN, BrushIds.BALLPOINT, BrushIds.FOUNTAIN, BrushIds.MARKER)

/** The point where the shaft of a clean arrow ends: the first sharp turn. */
private fun arrowTip(p: StrokePoints): Int {
    for (i in 1 until p.size - 1) {
        val ax = p.x(i) - p.x(i - 1); val ay = p.y(i) - p.y(i - 1)
        val bx = p.x(i + 1) - p.x(i); val by = p.y(i + 1) - p.y(i)
        if (ax * bx + ay * by < 0f) return i
    }
    return p.size - 1
}

/** Removes the ink under scribble [s] as one undo step. Returns how many strokes went; 0 when it was not a scribble over ink. */
internal fun EditorState.rubOut(pageId: String, s: Stroke): Int {
    if (!StrokeGestures.isScribble(s.points)) return 0
    val reach = 5f + s.brush.baseWidth
    val under = state.visibleStrokes(pageId).filter { StrokeGestures.covers(s.points, it.points, reach + it.brush.baseWidth / 2f) }
    if (under.isEmpty()) return 0
    perform(under.map { Operation.EraseStroke(pageId, it.id) }, HistoryKind.Erase, "Scribble to erase")
    return under.size
}

/** Kinds of content that can be cleared from a page in one step. */
enum class ClearKind(val label: String) {
    Ink("Pen ink"), Highlighter("Highlighter"), Text("Text"), Pictures("Pictures"), Shapes("Shapes"), Stickers("Stickers"), Tape("Tape")
}

/** How many items of [kind] are on [pageId]; locked ones are left alone. */
fun EditorState.countOf(pageId: String, kind: ClearKind): Int = clearOps(pageId, kind).size

private fun EditorState.clearOps(pageId: String, kind: ClearKind): List<Operation> {
    if (!state.isLoaded(pageId)) return emptyList()
    fun ink(highlighter: Boolean) = state.visibleStrokes(pageId).filter { (it.brush.brushId == BrushIds.HIGHLIGHTER) == highlighter }.map { Operation.EraseStroke(pageId, it.id) }
    fun elements(vararg k: ElementKind) = elements(pageId).filter { it.type in k && it.locked != true }.map { Operation.RemoveElement(pageId, it.id) }
    return when (kind) {
        ClearKind.Ink -> ink(false)
        ClearKind.Highlighter -> ink(true)
        // Converted handwriting goes with the ink it stands for, or the ink would come back.
        ClearKind.Text -> elements(ElementKind.Text) + elements(pageId).filter { it.type == ElementKind.InkText && it.locked != true }.flatMap { e ->
            e.strokeIds.orEmpty().filter { state.stroke(pageId, it) != null }.map { Operation.EraseStroke(pageId, it) } + Operation.RemoveElement(pageId, e.id)
        }
        ClearKind.Pictures -> elements(ElementKind.Image)
        ClearKind.Shapes -> elements(ElementKind.Shape)
        ClearKind.Stickers -> elements(ElementKind.Sticker)
        ClearKind.Tape -> elements(ElementKind.Tape, ElementKind.Mask)
    }
}

/** Removes everything of [kind] from [pageId] as one undo step. */
fun EditorState.clearKind(pageId: String, kind: ClearKind) {
    val ops = clearOps(pageId, kind)
    if (ops.isEmpty()) return
    selection = null
    selectedTape = null
    perform(ops, HistoryKind.Erase, "Clear ${kind.label.lowercase()}")
}
