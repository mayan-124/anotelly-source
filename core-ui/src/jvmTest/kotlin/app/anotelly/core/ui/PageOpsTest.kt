package app.anotelly.core.ui

import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import app.anotelly.core.model.BrushSpec
import app.anotelly.core.model.PageInfo
import app.anotelly.core.model.PageSize
import app.anotelly.core.model.Stroke
import app.anotelly.core.model.StrokePoints
import app.anotelly.core.model.Template
import app.anotelly.core.model.oplog.Operation
import app.anotelly.core.storage.JvmStore
import app.anotelly.core.storage.NoteStore
import app.anotelly.core.storage.NotebookSession
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class PageOpsTest {
    @OptIn(androidx.compose.ui.InternalComposeUiApi::class)
    private val skia = androidx.compose.ui.platform.registerSkikoComposeImplementation()

    private var now = 1_700_000_000_000L
    private val clock = { now++ }

    private fun TestScope.editor(pages: Int = 5): Pair<EditorState, NoteStore> {
        val store = JvmStore.open(null, clock)
        val id = store.createNotebook("T", pageCount = pages, template = Template.Lined)
        val session = NotebookSession(store, store.load(id), backgroundScope, StandardTestDispatcher(testScheduler), clock)
        return EditorState(session, backgroundScope).also { it.viewport.setViewSize(800f, 1000f) } to store
    }

    private fun line(id: String, x0: Float = 10f, y: Float = 20f) = Stroke(
        id, BrushSpec("pen", -16777216, 2f),
        StrokePoints.Builder().apply { for (i in 0..20) add(x0 + i, y, 0.5f, timeMs = i) }.build(),
    )

    private fun EditorState.ids() = pages.map { it.id }

    // ---- reorder maths ----

    @Test
    fun reorderLandsAfterTheTargetWhenMovingDownAndBeforeWhenMovingUp() {
        val o = listOf("a", "b", "c", "d", "e")
        assertEquals(listOf("b", "c", "a", "d", "e"), GridReorder.reorder(o, setOf("a"), 2))
        assertEquals(listOf("a", "e", "b", "c", "d"), GridReorder.reorder(o, setOf("e"), 1))
        assertEquals(listOf("b", "c", "d", "e", "a"), GridReorder.reorder(o, setOf("a"), 4))
        assertEquals(listOf("e", "a", "b", "c", "d"), GridReorder.reorder(o, setOf("e"), 0))
    }

    @Test
    fun reorderKeepsTheOrderOfSeveralMovedPages() {
        val o = listOf("a", "b", "c", "d", "e", "f")
        assertEquals(listOf("a", "d", "b", "c", "e", "f"), GridReorder.reorder(o, setOf("b", "c"), 3))
        assertEquals(listOf("b", "c", "a", "d", "e", "f"), GridReorder.reorder(o, setOf("b", "c"), 0))
        // Pages that were apart gather, in their old order, right after the target.
        val r = GridReorder.reorder(o, setOf("a", "e"), 2)!!
        assertEquals(listOf("b", "c", "a", "e", "d", "f"), r)
        // Moving up lands before the target.
        assertEquals(listOf("a", "b", "e", "f", "c", "d"), GridReorder.reorder(o, setOf("e", "f"), 2))
    }

    @Test
    fun reorderDoesNothingForNoOpDrops() {
        val o = listOf("a", "b", "c")
        assertEquals(null, GridReorder.reorder(o, setOf("b"), 1)) // onto itself
        assertEquals(null, GridReorder.reorder(o, setOf("a", "b"), 1)) // onto a moved page
        assertEquals(null, GridReorder.reorder(o, emptySet(), 1))
        assertEquals(null, GridReorder.reorder(o, setOf("b"), 9))
        assertEquals(null, GridReorder.reorder(o, setOf("b"), -1))
        assertEquals(null, GridReorder.reorder(o, setOf("a"), 0))
        assertEquals(null, GridReorder.reorder(listOf("a"), setOf("a"), 0))
    }

    @Test
    fun moveOpsTurnAnyOrderIntoAnyOther() {
        val from = listOf("a", "b", "c", "d", "e")
        val rnd = kotlin.random.Random(5)
        repeat(50) {
            val to = from.shuffled(rnd)
            val cur = from.toMutableList()
            for (op in GridReorder.moveOps(from, to)) {
                op as Operation.MovePage
                cur.remove(op.pageId); cur.add(op.toIndex, op.pageId)
            }
            assertEquals(to, cur)
        }
        assertTrue(GridReorder.moveOps(from, from).isEmpty())
    }

    @Test
    fun cellAtFindsTheCellOrTheNearestOne() {
        val cells = listOf(GridReorder.Cell(0f, 0f, 100f, 100f), GridReorder.Cell(110f, 0f, 210f, 100f), GridReorder.Cell(0f, 110f, 100f, 210f))
        assertEquals(1, GridReorder.cellAt(cells, 150f, 50f))
        assertEquals(1, GridReorder.cellAt(cells, 108f, 50f)) // in the gap: the nearer cell
        assertEquals(2, GridReorder.cellAt(cells, 50f, 400f))
        assertEquals(0, GridReorder.cellAt(cells, -50f, -50f))
        assertEquals(-1, GridReorder.cellAt(emptyList(), 0f, 0f))
    }

    // ---- editor operations, each one undo step ----

    @Test
    fun movingSeveralPagesIsOneUndoStep() = runTest {
        val (e, _) = editor(6)
        val original = e.ids()
        val steps = e.undoCount
        assertTrue(e.movePagesTo(setOf(original[1], original[2]), 4))
        assertEquals(steps + 1, e.undoCount)
        assertEquals(listOf(original[0], original[3], original[4], original[1], original[2], original[5]), e.ids())
        assertTrue(e.undo())
        assertEquals(original, e.ids())
        assertTrue(e.redo())
        assertEquals(listOf(original[0], original[3], original[4], original[1], original[2], original[5]), e.ids())
        assertEquals(e.pages.size, e.viewport.layout.size)
    }

    @Test
    fun movePagesToTheStartAndTheEndKeepTheirOrder() = runTest {
        val (e, _) = editor(5)
        val o = e.ids()
        assertTrue(e.movePagesToEdge(setOf(o[3], o[1]), toEnd = false))
        assertEquals(listOf(o[1], o[3], o[0], o[2], o[4]), e.ids())
        assertFalse(e.movePagesToEdge(setOf(o[1], o[3]), toEnd = false)) // already there
        assertTrue(e.movePagesToEdge(setOf(o[1]), toEnd = true))
        assertEquals(o[1], e.ids().last())
        e.undo(); e.undo()
        assertEquals(o, e.ids())
        assertFalse(e.movePagesToEdge(emptySet(), toEnd = true))
    }

    @Test
    fun duplicateAndDeleteSeveralPagesAndUndo() = runTest {
        val (e, _) = editor(4)
        val o = e.ids()
        e.addStroke(o[1], line("s1"))
        e.addStroke(o[2], line("s2"))
        val first = e.duplicatePages(setOf(o[2], o[1]))
        assertEquals(3, first)
        assertEquals(6, e.pages.size)
        assertEquals(1, e.strokes(e.pages[3].id).size) // copy of page 1
        assertEquals(1, e.strokes(e.pages[4].id).size)
        assertNotEquals(e.strokes(o[1])[0].id, e.strokes(e.pages[3].id)[0].id)
        e.undo()
        assertEquals(o, e.ids())

        assertEquals(2, e.deletePages(setOf(o[0], o[1])))
        assertEquals(listOf(o[2], o[3]), e.ids())
        e.undo()
        assertEquals(o, e.ids())
        assertEquals(1, e.strokes(o[1]).size) // its writing came back with it
    }

    @Test
    fun deletingEveryPageLeavesTheLastOne() = runTest {
        val (e, _) = editor(3)
        val o = e.ids()
        assertEquals(2, e.deletePages(o.toSet()))
        assertEquals(listOf(o[2]), e.ids())
        assertEquals(0, e.deletePages(setOf(o[2])))
        assertEquals(0, e.deletePages(emptySet()))
        assertEquals(0, e.deletePages(setOf("nope")))
    }

    @Test
    fun insertBlankPageUsesTheChosenPaperAndSizeAndPlace() = runTest {
        val (e, _) = editor(3)
        val o = e.ids()
        val at = e.insertBlankPage(1, Template.Dotted, NewPageSize.Fixed(PageSize(300f, 400f)))
        assertEquals(1, at)
        assertEquals(Template.Dotted, e.pages[1].template)
        assertEquals(300f, e.pages[1].width)
        assertEquals(o[0], e.pages[0].id)
        assertEquals(o[1], e.pages[2].id)
        // "Same as neighbour" copies the page before it.
        val next = e.insertBlankPage(2, size = NewPageSize.SameAsNeighbour)
        assertEquals(300f, e.pages[next].width)
        // Notebook size, and positions at the ends and out of range.
        assertEquals(0, e.insertBlankPage(0, size = NewPageSize.NotebookDefault))
        assertEquals(595f, e.pages[0].width)
        val last = e.insertBlankPage(999)
        assertEquals(e.pages.size - 1, last)
        assertEquals(0, e.insertBlankPage(-5))
        e.undo()
        assertEquals(e.pages.size, e.viewport.layout.size)
    }

    @Test
    fun insertedPageNextToAPdfPageTakesThePdfPageSize() = runTest {
        val (e, _) = editor(1)
        e.performWithoutUndo(listOf(Operation.AddPage(PageInfo("pdf", Template.Blank, 400f, 300f, pdfPageIndex = 0), 1)))
        val i = e.insertBlankPage(2, size = NewPageSize.SameAsNeighbour)
        assertEquals(400f, e.pages[i].width)
        assertEquals(300f, e.pages[i].height)
        assertEquals(null, e.pages[i].pdfPageIndex)
    }

    /** Draws the thumbnail of [e]'s page [index] at [scale] and returns the colour in its middle. */
    private fun thumbnailCentre(e: EditorState, index: Int, scale: Float = 0.5f): Color {
        val page = e.pages[index]
        val w = (page.width * scale).toInt()
        val h = (page.height * scale).toInt()
        val bitmap = ImageBitmap(w, h)
        CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, Canvas(bitmap), Size(w.toFloat(), h.toFloat())) {
            drawRect(Color.White)
            PageThumbnail.draw(this, e, ElementPainter(null, null), PaperColors(Color.Gray, Color.White, Color.Gray, Color.Gray, Color.Gray), page, scale, sketch(e.drawableStrokes(page.id), w, h, scale))
        }
        return bitmap.toPixelMap()[w / 2, h / 2]
    }

    @Test
    fun aPdfPageThumbnailShowsThePdfPage() = runTest {
        val (e, _) = editor(1)
        e.performWithoutUndo(listOf(Operation.AddPage(PageInfo("pdf", Template.Blank, 400f, 300f, pdfPageIndex = 3), 1)))
        val red = ImageBitmap(8, 8).also { b -> Canvas(b).drawRect(0f, 0f, 8f, 8f, Paint().apply { color = Color.Red }) }
        val asked = mutableListOf<Pair<Int, Float>>()

        assertEquals(Color.White, thumbnailCentre(e, 1), "blank while there is no renderer")
        e.pdfThumbnail = { pdf, width -> asked += pdf to width; red }
        assertEquals(Color.Red, thumbnailCentre(e, 1))
        assertEquals(listOf(3 to 200f), asked, "asked at the thumbnail's size, not the canvas's")
        assertEquals(Color.White, thumbnailCentre(e, 0), "a paper page draws no PDF")
        assertEquals(1, asked.size)
    }

    @Test
    fun customSizeIsClampedWhenInserting() = runTest {
        val (e, _) = editor(1)
        val i = e.insertBlankPage(1, size = NewPageSize.Fixed(PageSize(1f, 99999f)))
        assertEquals(app.anotelly.core.model.PageSizes.MIN_SIDE, e.pages[i].width)
        assertEquals(app.anotelly.core.model.PageSizes.MAX_SIDE, e.pages[i].height)
    }

    @Test
    fun resizeKeepScaleAndCentreMoveTheWritingAsPromised() = runTest {
        val (e, _) = editor(3)
        val o = e.ids()
        for (id in o) e.addStroke(id, line("s-$id", x0 = 100f, y = 200f))
        val before = e.strokes(o[0])[0].bounds()

        // Keep: the writing does not move.
        assertEquals(1, e.setPagesSize(setOf(o[0]), PageSize(842f, 595f), ResizeMode.Keep))
        assertEquals(842f, e.state.page(o[0])!!.width)
        assertEquals(before, e.strokes(o[0])[0].bounds())

        // Scale: half the size, half the coordinates.
        e.setPagesSize(setOf(o[1]), PageSize(595f / 2, 842f / 2), ResizeMode.Scale)
        val sb = e.strokes(o[1])[0].bounds()
        assertEquals(before.left / 2, sb.left, 0.5f + 0.5f)
        assertEquals(1, e.strokes(o[1]).size)

        // Centre: shifted by half the difference.
        val grown = PageSize(595f + 200f, 842f + 100f)
        e.setPagesSize(setOf(o[2]), grown, ResizeMode.Centre)
        val cb = e.strokes(o[2])[0].bounds()
        assertEquals(before.left + 100f, cb.left, 1f)
        assertEquals(before.top + 50f, cb.top, 1f)

        // Every change undoes one step at a time.
        e.undo(); e.undo(); e.undo()
        assertEquals(595f, e.state.page(o[0])!!.width)
        assertEquals(before, e.strokes(o[2])[0].bounds())
        assertEquals(before, e.strokes(o[1])[0].bounds())
    }

    @Test
    fun resizeSeveralPagesAtOnceIsOneStepAndSkipsPdfPages() = runTest {
        val (e, _) = editor(3)
        val o = e.ids()
        e.performWithoutUndo(listOf(Operation.AddPage(PageInfo("pdf", Template.Blank, 400f, 300f, pdfPageIndex = 0), 3)))
        val steps = e.undoCount
        val n = e.setPagesSize(o.toSet() + "pdf", PageSize(300f, 300f))
        assertEquals(3, n)
        assertEquals(steps + 1, e.undoCount)
        assertEquals(400f, e.state.page("pdf")!!.width)
        assertEquals(300f, e.state.page(o[1])!!.width)
        // Same size again, and an all-PDF choice, change nothing and add no step.
        assertEquals(0, e.setPagesSize(o.toSet(), PageSize(300f, 300f)))
        assertEquals(0, e.setPagesSize(setOf("pdf"), PageSize(100f, 100f)))
        assertEquals(steps + 1, e.undoCount)
        assertFalse(canResize(e.state.page("pdf")!!))
        // The layout follows page sizes.
        assertEquals(300f, e.viewport.layout.widths[1])
    }

    @Test
    fun resizeWithScaleKeepsConvertedTextPointingAtItsInk() = runTest {
        val (e, _) = editor(1)
        val p = e.ids()[0]
        e.addStroke(p, line("ink"))
        val strokeId = e.strokes(p)[0].id
        e.perform(listOf(Operation.PutElement(p, app.anotelly.core.model.PageElement("el", "text", 10f, 10f, 100f, 20f, text = "hi", fontSize = 12f, strokeIds = listOf(strokeId)))))
        e.setPagesSize(setOf(p), PageSize(300f, 400f), ResizeMode.Scale)
        val el = e.state.element(p, "el")!!
        assertEquals(e.strokes(p).map { it.id }, el.strokeIds)
        assertTrue(el.w < 100f && el.fontSize!! < 12f)
    }

    @Test
    fun paperOfSeveralPagesIsOneStep() = runTest {
        val (e, _) = editor(3)
        val o = e.ids()
        val steps = e.undoCount
        e.setPagesTemplate(o.toSet(), Template.Grid)
        assertTrue(e.pages.all { it.template == Template.Grid })
        assertEquals(steps + 1, e.undoCount)
        e.setPagesTemplate(o.toSet(), Template.Grid) // nothing to change
        assertEquals(steps + 1, e.undoCount)
        e.undo()
        assertTrue(e.pages.all { it.template == Template.Lined })
    }

    @Test
    fun notebookPageSizeForNewPagesIsSavedAndUndoable() = runTest {
        val (e, store) = editor(1)
        e.setNotebookPageSize(PageSize(300f, 500f))
        assertEquals(PageSize(300f, 500f), e.state.meta.pageSize)
        assertEquals(300f, e.pages[e.addPage()].width)
        e.session.close()
        assertEquals(PageSize(300f, 500f), store.load(e.notebookId).state.meta.pageSize)
        assertEquals(300f, store.load(e.notebookId).state.pages.last().width)
    }

    @Test
    fun pageSizeChangeIsSavedWithTheNotebook() = runTest {
        val (e, store) = editor(2)
        val o = e.ids()
        e.setPagesSize(setOf(o[1]), PageSize(420f, 595f))
        e.session.close()
        val reloaded = store.load(e.notebookId).state
        assertEquals(420f, reloaded.page(o[1])!!.width)
        assertEquals(595f, reloaded.page(o[0])!!.width)
    }

    @Test
    fun viewCommandsMoveTheViewAndOpenDialogs() = runTest {
        val (e, _) = editor(6)
        e.viewport.animationsEnabled = false
        assertTrue(e.runCommand(ViewCommand.LastPage))
        assertEquals(5, e.viewport.currentPage)
        assertFalse(e.runCommand(ViewCommand.NextPage))
        assertTrue(e.runCommand(ViewCommand.PreviousPage))
        assertEquals(4, e.viewport.currentPage)
        e.runCommand(ViewCommand.FirstPage)
        assertEquals(0, e.viewport.currentPage)
        assertFalse(e.runCommand(ViewCommand.PreviousPage))
        e.runCommand(ViewCommand.Zoom200)
        assertEquals(2f, e.viewport.relativeZoom, 0.001f)
        e.runCommand(ViewCommand.Zoom400)
        assertEquals(4f, e.viewport.relativeZoom, 0.001f)
        e.runCommand(ViewCommand.FitWidth)
        assertEquals(1f, e.viewport.relativeZoom, 0.001f)
        e.runCommand(ViewCommand.FitPage)
        assertTrue(e.viewport.relativeZoom < 1.5f)
        e.runCommand(ViewCommand.ZoomIn)
        e.runCommand(ViewCommand.ZoomOut)
        e.runCommand(ViewCommand.GoToPage)
        assertTrue(e.goToPageOpen)
        e.runCommand(ViewCommand.PagesGrid)
        assertTrue(e.pagesOpen)
        e.runCommand(ViewCommand.PagesGrid)
        assertFalse(e.pagesOpen)
        val before = e.pages.size
        e.runCommand(ViewCommand.NewPageAfter)
        assertEquals(before + 1, e.pages.size)
        val y = e.viewport.offsetY
        e.runCommand(ViewCommand.ScrollDown)
        assertTrue(e.viewport.offsetY < y)
        e.runCommand(ViewCommand.PageDownBySpace)
        e.runCommand(ViewCommand.PageUpBySpace)
        e.runCommand(ViewCommand.ScrollLeft); e.runCommand(ViewCommand.ScrollRight); e.runCommand(ViewCommand.ScrollUp)
    }

    @Test
    fun viewKeepsWorkingWithPagesOfAnySizeInOneNotebook() = runTest {
        val (e, _) = editor(3)
        e.viewport.animationsEnabled = false
        val o = e.ids()
        e.setPagesSize(setOf(o[0]), PageSize(1191f, 842f))
        e.setPagesSize(setOf(o[1]), PageSize(200f, 200f))
        e.setPagesSize(setOf(o[2]), PageSize(300f, 4000f))
        for (z in listOf(0.1f, 0.5f, 1f, 3f, 8f)) {
            e.viewport.zoomTo(z)
            for (i in 0..2) {
                e.viewport.animateToPage(i)
                assertTrue(e.viewport.offsetX.isFinite() && e.viewport.offsetY.isFinite())
            }
        }
        for (i in 0..2) { e.viewport.fitPage(i); assertEquals(i, e.viewport.currentPage) }
    }
}
