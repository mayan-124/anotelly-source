package app.anotelly.core.model

import app.anotelly.core.model.oplog.Operation

/**
 * A whiteboard is an ordinary page that is very large (docs/features/whiteboard.md), so every tool, undo, sync and older apps work on it.
 * It opens in the middle and grows to the right and down; exports and covers show only what was drawn.
 */
object Board {
    const val WIDTH = 7200f
    const val HEIGHT = 5400f
    /** PDF allows pages up to 200 inches. */
    const val MAX = 14_000f
    private const val STEP = 1800f
    private const val NEAR = 500f
    private const val MARGIN = 36f

    fun isBoard(width: Float) = width > PageSizes.MAX_SIDE
    fun isBoard(page: PageInfo) = isBoard(page.width)

    /** The operation that gives [page] more room when [drawn] comes near its right or lower edge; null when there is enough. */
    fun grow(page: PageInfo, drawn: Rect): Operation? {
        if (!isBoard(page)) return null
        val w = if (drawn.right > page.width - NEAR) minOf(MAX, page.width + STEP) else page.width
        val h = if (drawn.bottom > page.height - NEAR) minOf(MAX, page.height + STEP) else page.height
        return if (w == page.width && h == page.height) null else Operation.SetPageSize(page.id, w, h)
    }

    /** What is on the page, or null when it is empty. */
    fun content(strokes: List<Stroke>, elements: List<PageElement>): Rect? {
        val boxes = strokes.map { it.bounds() } + elements.map { e ->
            val r = kotlin.math.hypot(e.w, e.h) / 2
            if (e.rotation == 0f) e.bounds else Rect(e.centerX - r, e.centerY - r, e.centerX + r, e.centerY + r)
        }
        if (boxes.isEmpty()) return null
        return Rect(boxes.minOf { it.left }, boxes.minOf { it.top }, boxes.maxOf { it.right }, boxes.maxOf { it.bottom })
    }

    class Cropped(val page: PageInfo, val strokes: List<Stroke>, val elements: List<PageElement>)

    /** The page cut down to its content with a margin, at least the size of a small sheet. The template keeps its lines where they were. */
    fun crop(page: PageInfo, strokes: List<Stroke>, elements: List<PageElement>): Cropped {
        val box = content(strokes, elements) ?: Rect(page.width / 2 - 300f, page.height / 2 - 200f, page.width / 2 + 300f, page.height / 2 + 200f)
        // Whole steps of 120 keep dots and squares under the ink they were drawn on.
        fun down(v: Float) = kotlin.math.floor(maxOf(0f, v) / 120f) * 120f
        val left = down(box.left - MARGIN); val top = down(box.top - MARGIN)
        val w = (box.right + MARGIN - left).coerceIn(420f, MAX); val h = (box.bottom + MARGIN - top).coerceIn(300f, MAX)
        val t = Affine(1f, 0f, 0f, 1f, -left, -top)
        return Cropped(page.copy(width = w, height = h), strokes.map { it.copy(points = it.points.translated(-left, -top), brush = it.brush.copy(stamp = it.brush.stamp?.transformed(t))) }, elements.map { it.copy(x = it.x - left, y = it.y - top) })
    }

    /** For exports: every board in [state] cropped; the same object when there is none. */
    fun cropped(state: NotebookState): NotebookState {
        if (state.pages.none(::isBoard)) return state
        val out = NotebookState(state.meta)
        for (p in state.pages) if (isBoard(p)) crop(p, state.strokes(p.id), state.elements(p.id)).let { out.restorePage(it.page, it.strokes, it.elements) } else out.restorePage(p, state.strokes(p.id), state.elements(p.id))
        state.cards.let { out.restoreCards(it.toList()) }
        state.assets.values.forEach(out::restoreAsset)
        return out
    }
}

/** Boxes joined by lines that follow them. The joining line's id names both ends, so nothing new is stored. */
object MindMap {
    private const val PREFIX = "mm"

    fun lineId(parent: String, child: String) = PREFIX + parent + child
    /** Parent and child of a joining line, or null for any other element. */
    fun ends(id: String): Pair<String, String>? = if (id.length == 66 && id.startsWith(PREFIX)) id.substring(2, 34) to id.substring(34) else null
    fun children(all: List<PageElement>, parent: String): List<PageElement> = all.mapNotNull { ends(it.id) }.filter { it.first == parent }.mapNotNull { (_, c) -> all.firstOrNull { it.id == c } }
    fun parent(all: List<PageElement>, child: String): String? = all.firstNotNullOfOrNull { e -> ends(e.id)?.takeIf { it.second == child }?.first }

    /** The line from the side of [a] that faces [b] to the facing side of [b]. */
    fun line(a: PageElement, b: PageElement, old: PageElement? = null, color: Int = 0xFF6E7588.toInt()): PageElement {
        val right = b.centerX >= a.centerX
        val beside = if (right) b.x >= a.x + a.w else b.x + b.w <= a.x
        val x0 = if (beside) (if (right) a.x + a.w else a.x) else a.centerX
        val y0 = if (beside) a.centerY else if (b.centerY >= a.centerY) a.y + a.h else a.y
        val x1 = if (beside) (if (right) b.x else b.x + b.w) else b.centerX
        val y1 = if (beside) b.centerY else if (b.centerY >= a.centerY) b.y else b.y + b.h
        val len = kotlin.math.hypot(x1 - x0, y1 - y0).coerceAtLeast(1f)
        val base = old ?: PageElement(lineId(a.id, b.id), ElementKind.Shape.id, 0f, 0f, 0f, 0f, color = color, shape = ShapeType.Line.id, strokeW = 1.6f)
        // A line element is flat: its middle, its length and its angle say everything.
        return base.copy(x = (x0 + x1) / 2 - len / 2, y = (y0 + y1) / 2, w = len, h = 0f, rotation = kotlin.math.atan2(y1 - y0, x1 - x0), flipX = null, flipY = null)
    }

    /** What must follow [ops]: joining lines of boxes that moved, and lines whose box is gone. */
    fun follow(state: NotebookState, ops: List<Operation>): List<Operation> {
        val put = HashMap<String, LinkedHashMap<String, PageElement?>>()
        for (op in ops) when (op) {
            is Operation.PutElement -> put.getOrPut(op.pageId) { LinkedHashMap() }[op.element.id] = op.element
            is Operation.RemoveElement -> put.getOrPut(op.pageId) { LinkedHashMap() }[op.elementId] = null
            else -> Unit
        }
        val out = ArrayList<Operation>()
        for ((pageId, changed) in put) for (e in state.elements(pageId)) {
            val (p, c) = ends(e.id) ?: continue
            if (e.id in changed && changed[e.id] == null || p !in changed && c !in changed) continue
            fun now(id: String) = if (id in changed) changed[id] else state.element(pageId, id)
            val a = now(p); val b = now(c)
            if (a == null || b == null) out += Operation.RemoveElement(pageId, e.id)
            else line(a, b, e).let { if (it != e) out += Operation.PutElement(pageId, it) }
        }
        return out
    }
}
