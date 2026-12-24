package app.anotelly.core.ui

import app.anotelly.core.model.Affine
import app.anotelly.core.model.PageInfo
import app.anotelly.core.model.PageSize
import app.anotelly.core.model.PageSizes
import app.anotelly.core.model.Template
import app.anotelly.core.model.newId
import app.anotelly.core.model.oplog.HistoryKind
import app.anotelly.core.model.oplog.MetaKeys
import app.anotelly.core.model.oplog.Operation
import app.anotelly.core.model.transformed
import kotlin.math.hypot
import kotlin.math.min

// Page editing for the pages grid: several pages at once, sizes, insert. Every function is
// one undo step. All run on the UI thread, like the rest of EditorState.

/** What happens to a page's writing when the page changes size. */
enum class ResizeMode(val label: String, val detail: String) {
    Keep("Keep in place", "The writing stays where it is, measured from the top-left corner."),
    Scale("Scale with the page", "The writing grows or shrinks to fit the new size, keeping its shape."),
    Centre("Centre", "The writing stays the same size and moves to the middle of the new page."),
}

/** Where a new page's size comes from. */
sealed interface NewPageSize {
    /** The same as the page it goes next to. */
    data object SameAsNeighbour : NewPageSize
    /** The notebook's page size. */
    data object NotebookDefault : NewPageSize
    data class Fixed(val size: PageSize) : NewPageSize
}

/**
 * Adds a blank page at [index] (0 puts it first) with [template] (the notebook's default when
 * null) and [size]. Next to a PDF page "same as neighbour" takes that page's size, so a page
 * inserted between PDF pages looks like them. Returns the new page's index.
 */
fun EditorState.insertBlankPage(index: Int, template: Template? = null, size: NewPageSize = NewPageSize.SameAsNeighbour): Int {
    val at = index.coerceIn(0, pages.size)
    val neighbour = pages.getOrNull(at - 1) ?: pages.getOrNull(at)
    val tpl = template ?: state.meta.defaultTemplate
    val s: PageSize = when (size) {
        NewPageSize.NotebookDefault -> state.meta.pageSize
        is NewPageSize.Fixed -> PageSizes.clamp(size.size)
        NewPageSize.SameAsNeighbour -> neighbour?.let { PageSize(it.width, it.height) } ?: state.meta.pageSize
    }
    val page = PageInfo(
        id = newId(), template = tpl,
        background = if (tpl == Template.Custom) state.meta.defaultBackground else null,
        width = s.width, height = s.height, paper = state.meta.defaultPaper,
    )
    perform(listOf(Operation.AddPage(page, at)), HistoryKind.Page, "Add page")
    return at
}

/** The ids of [ids] that are pages of this notebook, in page order. */
fun EditorState.pagesInOrder(ids: Collection<String>): List<PageInfo> = pages.filter { it.id in ids }

/** Copies [ids] (in page order) after the last of them, as one step. Returns the first copy's index, or -1. */
fun EditorState.duplicatePages(ids: Collection<String>): Int {
    val chosen = pagesInOrder(ids)
    if (chosen.isEmpty()) return -1
    return insertPages(state, chosen, state.pageIndex(chosen.last().id))
}

/** Deletes [ids] as one step. At least one page always stays: returns how many were deleted. */
fun EditorState.deletePages(ids: Collection<String>): Int {
    val chosen = pagesInOrder(ids)
    val doomed = if (chosen.size >= pages.size) chosen.dropLast(1) else chosen
    if (doomed.isEmpty()) return 0
    perform(
        doomed.map { Operation.DeletePage(it.id) }, HistoryKind.Page,
        if (doomed.size == 1) "Delete page ${state.pageIndex(doomed[0].id) + 1}" else "Delete ${doomed.size} pages",
    )
    return doomed.size
}

/**
 * Moves the pages [ids] (they keep their order) next to the page at index [dropIndex]: after it
 * when moving down the notebook, before it when moving up. Dropping on one of the moved pages
 * does nothing. One step. Returns whether anything moved.
 */
fun EditorState.movePagesTo(ids: Collection<String>, dropIndex: Int): Boolean {
    val order = GridReorder.reorder(pages.map { it.id }, ids.toSet(), dropIndex) ?: return false
    val ops = GridReorder.moveOps(pages.map { it.id }, order)
    if (ops.isEmpty()) return false
    val n = ids.size
    perform(ops, HistoryKind.Page, if (n == 1) "Move page" else "Move $n pages")
    return true
}

/** Moves [ids] to the start (or end) of the notebook, keeping their order. */
fun EditorState.movePagesToEdge(ids: Collection<String>, toEnd: Boolean): Boolean {
    val all = pages.map { it.id }
    val sel = ids.toSet()
    val moved = all.filter { it in sel }
    if (moved.isEmpty()) return false
    val rest = all.filter { it !in sel }
    val order = if (toEnd) rest + moved else moved + rest
    val ops = GridReorder.moveOps(all, order)
    if (ops.isEmpty()) return false
    perform(ops, HistoryKind.Page, if (moved.size == 1) "Move page" else "Move ${moved.size} pages")
    return true
}

/** Sets the paper colour of [ids] (null for the normal paper) and optionally of new pages, as one step. PDF pages keep their picture. */
fun EditorState.setPagesPaper(ids: Collection<String>, rgb: Int?, alsoForNewPages: Boolean = false) {
    val ops = ArrayList<Operation>()
    for (p in pagesInOrder(ids)) if (p.pdfPageIndex == null && p.paper != rgb) ops += Operation.SetPagePaper(p.id, rgb)
    val pages = ops.isNotEmpty()
    if (alsoForNewPages && state.meta.defaultPaper != rgb) ops += Operation.EditMeta(MetaKeys.DEFAULT_PAPER, MetaKeys.paperValue(rgb))
    if (ops.isNotEmpty()) perform(ops, if (pages) HistoryKind.Page else HistoryKind.Notebook, if (pages) "Change paper colour" else "Paper colour for new pages")
}

/** Sets the paper of [ids] and optionally the default for new pages as one step. */
fun EditorState.setPagesTemplate(ids: Collection<String>, template: Template, alsoForNewPages: Boolean = false) {
    val pages = pagesInOrder(ids)
    val ops = ArrayList<Operation>()
    for (p in pages) if (p.template != template) ops += Operation.SetPageTemplate(p.id, template)
    val changedPaper = ops.isNotEmpty()
    if (alsoForNewPages && pages.isNotEmpty() && state.meta.defaultTemplate != template) {
        ops += Operation.EditMeta(MetaKeys.DEFAULT_TEMPLATE, template.id)
    }
    if (ops.isNotEmpty()) {
        if (changedPaper) perform(ops, HistoryKind.Page, "Change paper")
        else perform(ops, HistoryKind.Notebook, "Paper for new pages")
    }
}

/** True when [page] can change size: pages of a PDF follow the PDF. */
fun canResize(page: PageInfo) = page.pdfPageIndex == null

/**
 * Gives [ids] the page size [size], optionally updating the default in the same step. [mode] says
 * what happens to the writing; pages that follow a PDF are skipped. Returns how many pages changed.
 */
fun EditorState.setPagesSize(
    ids: Collection<String>, size: PageSize, mode: ResizeMode = ResizeMode.Keep, alsoForNewPages: Boolean = false,
): Int {
    val target = PageSizes.clamp(size)
    val resizable = pagesInOrder(ids).filter(::canResize)
    val ops = ArrayList<Operation>()
    var changed = 0
    for (p in resizable) {
        if (p.width == target.width && p.height == target.height) continue
        changed++
        ops += Operation.SetPageSize(p.id, target.width, target.height)
        val t = when (mode) {
            ResizeMode.Keep -> null
            ResizeMode.Scale -> min(target.width / p.width, target.height / p.height).let { Affine.scale(it, 0f, 0f) }
            ResizeMode.Centre -> Affine.translate((target.width - p.width) / 2f, (target.height - p.height) / 2f)
        }
        if (t != null && !t.isIdentity) ops += transformPageContent(p.id, t)
    }
    if (alsoForNewPages && resizable.isNotEmpty() && state.meta.pageSize != target) {
        ops += Operation.EditMeta(MetaKeys.PAGE_SIZE, MetaKeys.pageSizeValue(target.width, target.height))
    }
    if (ops.isEmpty()) return 0
    if (changed == 0) perform(ops, HistoryKind.Notebook, "Page size for new pages")
    else perform(ops, HistoryKind.Page, if (changed == 1) "Change page size" else "Change size of $changed pages")
    return changed
}

/** Ops that put everything on [pageId] through [t] (strokes get new ids, as moved strokes do). */
private fun EditorState.transformPageContent(pageId: String, t: Affine): List<Operation> {
    val ops = ArrayList<Operation>()
    val idMap = HashMap<String, String>()
    for (s in strokes(pageId)) {
        val moved = s.transformed(t, newId())
        idMap[s.id] = moved.id
        ops += Operation.EraseStroke(pageId, s.id)
        ops += Operation.AddStroke(pageId, moved)
    }
    for (e in elements(pageId)) {
        ops += Operation.PutElement(pageId, e.transformed(t).copy(strokeIds = e.strokeIds?.map { idMap[it] ?: it }))
    }
    return ops
}

/** Sets the notebook's size for new pages (not for the pages it has). */
fun EditorState.setNotebookPageSize(size: PageSize) {
    val s = PageSizes.clamp(size)
    perform(listOf(Operation.EditMeta(MetaKeys.PAGE_SIZE, MetaKeys.pageSizeValue(s.width, s.height))), HistoryKind.Notebook, "Page size for new pages")
}

/**
 * The maths of dragging thumbnails in a grid. Pure, so it is tested without a screen.
 */
object GridReorder {
    /** A cell on screen. */
    class Cell(val left: Float, val top: Float, val right: Float, val bottom: Float) {
        val cx get() = (left + right) / 2
        val cy get() = (top + bottom) / 2
        fun contains(x: Float, y: Float) = x in left..right && y in top..bottom
    }

    /**
     * Index of the cell under the point, or the nearest cell by centre when the point is in a
     * gap or outside the grid; -1 for no cells.
     */
    fun cellAt(cells: List<Cell>, x: Float, y: Float): Int {
        if (cells.isEmpty()) return -1
        cells.indexOfFirst { it.contains(x, y) }.let { if (it >= 0) return it }
        var best = 0
        var bestD = Float.MAX_VALUE
        for ((i, c) in cells.withIndex()) {
            val d = hypot(c.cx - x, c.cy - y)
            if (d < bestD) { bestD = d; best = i }
        }
        return best
    }

    /**
     * The page order after dropping the pages [moving] on the page at [dropIndex]: they keep
     * their order and land after that page when moving down, before it when moving up. Null when
     * nothing changes (dropped on a moved page, nothing moving, or the order stays the same).
     */
    fun reorder(order: List<String>, moving: Set<String>, dropIndex: Int): List<String>? {
        if (dropIndex !in order.indices) return null
        val block = order.filter { it in moving }
        if (block.isEmpty() || order[dropIndex] in moving) return null
        val rest = order.filter { it !in moving }
        val target = rest.indexOf(order[dropIndex])
        val firstMoving = order.indexOfFirst { it in moving }
        val at = if (dropIndex > firstMoving) target + 1 else target
        val result = rest.subList(0, at) + block + rest.subList(at, rest.size)
        return result.takeIf { it != order }
    }

    /** MovePage operations that turn [from] into [to] (applied one after the other). */
    fun moveOps(from: List<String>, to: List<String>): List<Operation> {
        val cur = from.toMutableList()
        val ops = ArrayList<Operation>()
        for (i in to.indices) {
            if (cur[i] == to[i]) continue
            ops += Operation.MovePage(to[i], i)
            cur.remove(to[i])
            cur.add(i, to[i])
        }
        return ops
    }
}

/** View and page commands the keyboard (Windows) and menus run. Each is one call, so it is tested without a window. */
enum class ViewCommand {
    FitWidth, FitPage, Zoom100, Zoom200, Zoom400, ZoomIn, ZoomOut,
    FirstPage, LastPage, NextPage, PreviousPage, GoToPage, NewPageAfter, PagesGrid,
    ScrollUp, ScrollDown, ScrollLeft, ScrollRight, PageDownBySpace, PageUpBySpace,
}

/** Runs [cmd]. Returns false when it does nothing (for example, no page after the last). */
fun EditorState.runCommand(cmd: ViewCommand): Boolean {
    val vp = viewport
    val cur = vp.currentPage
    val step = vp.viewHeight * 0.12f
    when (cmd) {
        ViewCommand.FitWidth -> vp.fitWidth()
        ViewCommand.FitPage -> if (board != null) fitDrawing() else vp.fitPage()
        ViewCommand.Zoom100 -> vp.zoomTo(1f)
        ViewCommand.Zoom200 -> vp.zoomTo(2f)
        ViewCommand.Zoom400 -> vp.zoomTo(4f)
        ViewCommand.ZoomIn -> vp.zoomStep(1.25f)
        ViewCommand.ZoomOut -> vp.zoomStep(1f / 1.25f)
        ViewCommand.FirstPage -> vp.animateToPage(0)
        ViewCommand.LastPage -> vp.animateToPage(pages.size - 1)
        ViewCommand.NextPage -> { if (cur >= pages.size - 1) return false; vp.animateToPage(cur + 1) }
        ViewCommand.PreviousPage -> { if (cur <= 0) return false; vp.animateToPage(cur - 1) }
        ViewCommand.GoToPage -> goToPageOpen = true
        ViewCommand.NewPageAfter -> vp.animateToPage(addPage(cur))
        ViewCommand.PagesGrid -> {
            pagesOpen = !pagesOpen
            pagesKeyboardFocusRequested = pagesOpen
        }
        ViewCommand.ScrollUp -> vp.pan(0f, step)
        ViewCommand.ScrollDown -> vp.pan(0f, -step)
        ViewCommand.ScrollLeft -> vp.pan(step, 0f)
        ViewCommand.ScrollRight -> vp.pan(-step, 0f)
        ViewCommand.PageDownBySpace -> vp.pan(0f, -vp.viewHeight * 0.9f)
        ViewCommand.PageUpBySpace -> vp.pan(0f, vp.viewHeight * 0.9f)
    }
    return true
}
