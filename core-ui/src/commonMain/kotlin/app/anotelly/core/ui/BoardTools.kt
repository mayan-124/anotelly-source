package app.anotelly.core.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.anotelly.core.model.*
import app.anotelly.core.model.oplog.HistoryKind
import app.anotelly.core.model.oplog.Operation
import app.anotelly.core.ui.design.*

/** The current page when it is a whiteboard. */
val EditorState.board: PageInfo? get() = pages.getOrNull(viewport.currentPage)?.takeIf(Board::isBoard)

/** Gives the board more room when something was drawn near its edge. Not an undo step of its own. */
internal fun EditorState.growBoard(pageId: String, drawn: Rect) {
    val op = state.page(pageId)?.let { Board.grow(it, drawn) } ?: return
    val memory = viewport.memory()
    performWithoutUndo(listOf(op))
    // The board is centred, so a wider one would slide under the pen.
    memory?.let(viewport::restore)
}

/** Everything drawn on page [index] fills the view; an empty board shows its middle at writing size. */
fun EditorState.fitDrawing(index: Int = viewport.currentPage) {
    val p = pages.getOrNull(index) ?: return
    val box = Board.content(state.visibleStrokes(p.id), state.elements(p.id))
    if (box == null) viewport.centerOn(index, p.width / 2, p.height / 2) else viewport.fitBox(index, box.inflate(40f))
}

/** A small map of the board: the ink, the boxes and the part on screen. A tap or a drag goes there. */
@Composable
internal fun BoardMap(editor: EditorState, modifier: Modifier) {
    editor.observeContent()
    val vp = editor.viewport
    val i = vp.currentPage
    val page = editor.pages.getOrNull(i)?.takeIf(Board::isBoard) ?: return
    val c = Ds.colors
    val shape = DsShape.small
    val w = 168f; val h = w * page.height / page.width
    fun go(at: Offset, size: androidx.compose.ui.unit.IntSize) = vp.centerOn(i, at.x / size.width * page.width, at.y / size.height * page.height, animated = false)
    Canvas(
        modifier.padding(DsSpace.sm).size(w.dp, h.dp).dsShadow(DsElevation.Floating, shape).background(c.surfaceRaised.copy(alpha = 0.94f), shape).border(1.dp, c.outline, shape)
            .semantics { contentDescription = Words.say("Map of the board") }
            .pointerInput(page.id, page.width, page.height) { detectTapGestures { go(it, size) } }
            .pointerInput(page.id, page.width, page.height) { detectDragGestures { ch, _ -> ch.consume(); go(ch.position, size) } },
    ) {
        val k = size.width / page.width
        for (e in editor.elements(page.id)) drawRect(c.accent.copy(alpha = 0.35f), Offset(e.x * k, e.y * k), Size((e.w * k).coerceAtLeast(1f), (e.h * k).coerceAtLeast(1f)))
        for (s in editor.strokes(page.id)) { val b = s.bounds(); drawLine(Color(s.brush.colorArgb).copy(alpha = 0.8f), Offset(b.left * k, b.top * k), Offset(b.right * k, b.bottom * k), 1.2f) }
        val l = vp.screenToPageX(i, 0f).coerceIn(0f, page.width); val t = vp.screenToPageY(i, 0f).coerceIn(0f, page.height)
        val r = vp.screenToPageX(i, vp.viewWidth).coerceIn(0f, page.width); val b = vp.screenToPageY(i, vp.viewHeight).coerceIn(0f, page.height)
        drawRect(c.accent.copy(alpha = 0.10f), Offset(l * k, t * k), Size((r - l) * k, (b - t) * k))
        drawRect(c.accent, Offset(l * k, t * k), Size((r - l) * k, (b - t) * k), style = Stroke(1.5.dp.toPx()))
    }
}

// ---- Mind map ----

/** The one box that is selected and can have branches: a text box or a closed shape. */
fun EditorState.mindBox(): Pair<String, PageElement>? = singleElement()?.takeIf { (_, e) -> e.type == ElementKind.Text || e.type == ElementKind.Shape && !ShapeType.fromId(e.shape).line }

/** Adds a joined box to the right of the selected one ([sibling]: next to it, under the same parent) and opens it for typing. */
fun EditorState.addBranch(sibling: Boolean): Boolean {
    val (pageId, from) = mindBox() ?: return false
    val all = elements(pageId)
    val parentId = if (sibling) MindMap.parent(all, from.id) ?: return addBranch(false) else from.id
    val parent = state.element(pageId, parentId) ?: return false
    val page = state.page(pageId) ?: return false
    val kids = MindMap.children(all, parentId)
    val w = BRANCH_W; val h = BRANCH_H
    // Under the lowest branch; the first one level with its parent.
    val leftward = kids.isNotEmpty() && kids.all { it.centerX < parent.centerX }
    val x = kids.firstOrNull()?.let { if (leftward) it.x + it.w - w else it.x } ?: (parent.x + parent.w + BRANCH_GAP).let { if (it + w > page.width) parent.x - BRANCH_GAP - w else it }
    var y = kids.maxOfOrNull { it.y + it.h + BRANCH_ROW } ?: (parent.centerY - h / 2)
    val taken = all.filter { it.type != ElementKind.Shape || !ShapeType.fromId(it.shape).line }
    while (taken.any { it.x < x + w && x < it.x + it.w && it.y < y + h && y < it.y + it.h }) y += h + BRANCH_ROW
    if (x < 0 || y + h > page.height) { hint = "No room for another box here. Move the map or make the page larger."; return false }
    val colour = BRANCH_COLOURS[kids.size % BRANCH_COLOURS.size]
    // Deeper branches keep the colour of the first one they grew from.
    val fill = if (MindMap.parent(all, parentId) == null) colour else parent.fill ?: colour
    val box = PageElement(newId(), ElementKind.Text.id, x, y, w, h, color = 0xFF181D2F.toInt(), text = "", fontSize = 14f, fill = fill, align = "center")
    perform(listOf(Operation.PutElement(pageId, box), Operation.PutElement(pageId, MindMap.line(parent, box))), HistoryKind.Object, "Add box")
    selection = Selection(pageId, emptySet(), setOf(box.id))
    editBox(pageId, box)
    return true
}

private fun EditorState.editBox(pageId: String, box: PageElement) { textDraft = TextDraft(pageId, box, isNew = false) }

/** Starts a mind map in the middle of the view. */
fun EditorState.startMindMap(): Boolean {
    val at = placement() ?: return false
    val box = PageElement(newId(), ElementKind.Text.id, at.x - 90f, at.y - 24f, 180f, 48f, color = 0xFFFFFFFF.toInt(), text = "", fontSize = 18f, bold = true, fill = 0xFF2F3E9E.toInt(), align = "center")
    perform(listOf(Operation.PutElement(at.id, box)), HistoryKind.Object, "Start mind map")
    tools.tool = Tool.Lasso
    selection = Selection(at.id, emptySet(), setOf(box.id))
    editBox(at.id, box)
    return true
}

private const val BRANCH_W = 150f
private const val BRANCH_H = 34f
private const val BRANCH_GAP = 90f
private const val BRANCH_ROW = 18f
private val BRANCH_COLOURS = listOf(0xFFDCE7FF, 0xFFFFE3D8, 0xFFD9F3E5, 0xFFEAE1FF, 0xFFFFF0C4, 0xFFFFE0E9, 0xFFD6F1F3).map { it.toInt() }
