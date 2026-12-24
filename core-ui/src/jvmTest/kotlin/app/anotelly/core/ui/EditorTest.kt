package app.anotelly.core.ui

import app.anotelly.core.model.Template
import app.anotelly.core.ink.Eraser
import app.anotelly.core.ink.EraserFilter
import app.anotelly.core.model.BrushIds
import app.anotelly.core.model.Stroke
import app.anotelly.core.model.oplog.HistoryKind
import app.anotelly.core.model.oplog.Operation
import app.anotelly.core.storage.JvmStore
import app.anotelly.core.storage.NotebookSession
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotSame
import kotlin.test.assertSame
import kotlin.test.assertTrue
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.sqrt

class EditorTest {
    private var now = 1_700_000_000_000L
    private val clock = { now++ }

    private fun TestScope.editor(pages: Int = 1): Pair<EditorState, app.anotelly.core.storage.NoteStore> {
        val store = JvmStore.open(null, clock)
        val id = store.createNotebook("T", pageCount = pages, template = Template.Grid)
        val session = NotebookSession(store, store.load(id), backgroundScope, StandardTestDispatcher(testScheduler), clock)
        return EditorState(session, backgroundScope) to store
    }

    @Test
    fun pagesCanBeAddedMovedRetemplatedAndDeleted() = runTest {
        val (e, store) = editor(2)
        val (a, b) = e.pages.map { it.id }
        val idx = e.addPage(0)
        assertEquals(1, idx)
        val c = e.pages[1].id
        assertEquals(Template.Grid, e.pages[1].template)
        assertEquals(listOf(a, c, b), e.pages.map { it.id })

        e.movePage(a, 2)
        assertEquals(listOf(c, b, a), e.pages.map { it.id })
        e.setPageTemplate(b, Template.Dotted)
        e.setDefaultTemplate(Template.Blank)
        assertEquals(Template.Blank, e.pages[e.addPage()].template)

        e.deletePage(c)
        assertEquals(3, e.pages.size)
        assertEquals(3, e.viewport.layout.size)
        assertEquals(listOf(b, a), e.pages.take(2).map { it.id })

        e.session.close()
        val reloaded = store.load(e.notebookId).state
        assertEquals(e.pages, reloaded.pages)
        assertEquals(Template.Dotted, reloaded.page(b)!!.template)
        assertEquals(Template.Blank, reloaded.meta.defaultTemplate)
    }

    @Test fun drawingUndoAndPaperEditsRetainLayoutWhilePageGeometryRefreshesIt() = runTest {
        val (editor, _) = editor(128)
        try {
            val viewport = editor.viewport
            viewport.setViewSize(800f, 1000f)
            viewport.scrollToPage(90)
            val page = editor.pages[90]
            val original = viewport.layout
            val initialPaint = editor.version
            editor.addStroke(page.id, line("layout-ink", 20f))
            assertTrue(editor.version > initialPaint, "the canvas must still redraw")
            assertSame(original, viewport.layout)
            assertTrue(editor.undo())
            assertSame(original, viewport.layout)
            assertTrue(editor.redo())
            assertSame(original, viewport.layout)
            editor.setPageTemplate(page.id, Template.Blank)
            assertSame(original, viewport.layout)
            editor.perform(listOf(app.anotelly.core.model.oplog.Operation.SetPageSize(page.id, 525f, 711f)))
            val resized = viewport.layout
            assertNotSame(original, resized)
            assertEquals(711f, resized.heights[90])
            assertTrue(editor.undo())
            val restored = viewport.layout
            assertNotSame(resized, restored)
            assertEquals(page.height, restored.heights[90])
            editor.movePage(page.id, 4)
            assertNotSame(restored, viewport.layout)
            assertEquals(page.id, viewport.layout.ids[4])
            assertTrue(editor.undo())
            assertEquals(page.id, viewport.layout.ids[90])
        } finally {
            editor.session.close()
        }
    }

    @Test fun pasteHonoursOnlyTheLatestSystemMarker() = runTest {
        val (e, _) = editor()
        val id = e.pages.first().id
        val at = Placement(id,100f,100f)
        e.perform(listOf(app.anotelly.core.model.oplog.Operation.AddStroke(id,line("ink",20f))))
        e.selection = Selection(id,setOf("ink"))
        assertTrue(e.copySelection())
        val marker = InkClipboard.marker
        e.pasteContent(at,marker)
        assertEquals(2,e.state.strokes(id).size)
        e.pasteContent(at,"other app")
        assertEquals("other app",e.elements(id).single().text)
        e.pasteContent(at,null)
        assertEquals(2,e.state.strokes(id).size)
        assertTrue(e.copySelection())
        assertFalse(InkClipboard.matches(marker))
        e.session.close()
    }

    @Test fun boundedGroupSharesOneAssetAndUndo() = runTest {
        val (e, _) = editor()
        val p = e.pages.first()
        val image = PickedImage(byteArrayOf(1,2),"image/png",1,2000)
        e.viewport.setViewSize(800f,600f)
        for (zoom in listOf(.5f,1f,5f)) {
            e.viewport.zoomTo(zoom,animated=false)
            e.placePictures(e.placement()!!,listOf(image,image))
            assertEquals(2,e.selection!!.elementIds.size)
            assertEquals(1,e.state.assets.size)
            assertTrue(e.elements(p.id).all { it.y >= 0 && it.y+it.h <= p.height && it.w <= p.width*.6f })
            e.undo()
            assertTrue(e.elements(p.id).isEmpty())
            e.redo()
            assertEquals(2,e.elements(p.id).size)
            e.undo()
        }
        e.session.close()
    }

    @Test fun appendedPagesUndoAndRedoKeepPdfIdentity() = runTest {
        val (e,store) = editor()
        val sizes = listOf(app.anotelly.core.model.PageSize.A4,app.anotelly.core.model.PageSize(800f,600f))
        e.addPdfPages(0,sizes,0)
        assertEquals(listOf(0,1,null),e.pages.map { it.pdfPageIndex })
        assertTrue(e.undo())
        assertEquals(1,e.pages.size)
        assertEquals(2,e.state.meta.pdf?.pageCount)
        assertTrue(e.redo())
        e.session.close()
        assertEquals(e.pages,store.load(e.notebookId).state.pages)
    }

    @Test fun lockAndEditAreReversibleAndPaperReusesTheImage() = runTest {
        val (e,store) = editor()
        val id = e.pages.first().id
        val img = PickedImage(byteArrayOf(3),"image/png",20,20)
        e.placeImage(id,img,50f,50f)
        val initial = e.picture()!!
        e.updatePicture(id,initial.copy(locked=true),null,"Lock")
        e.selectAll(id)
        e.deleteSelection()
        assertTrue(e.elements(id).single().locked==true)
        e.undo()
        assertEquals(initial,e.elements(id).single())
        e.redo()
        e.undo()
        val revised = initial.copy(sourceAssetId=initial.assetId,edit=app.anotelly.core.model.PictureEdit(turns=1))
        e.updatePicture(id,revised,PickedImage(byteArrayOf(2),"image/png",20,20),"Crop")
        e.undo()
        assertEquals(initial,e.elements(id).single())
        e.redo()
        e.setCustomPaper(id,img,false)
        assertEquals(2,e.state.assets.size)
        e.undo()
        assertEquals(null,e.pages.first().background)
        e.redo()
        e.session.close()
        val state = store.load(e.notebookId).state
        assertEquals(initial.assetId,state.pages.first().background)
        assertEquals(initial.assetId,state.elements(id).single().sourceAssetId)
    }

    @Test fun ceilingCountsUniquePicturesIncludingPaper() = runTest {
        val (e,_) = editor()
        val id = e.pages.single().id
        fun large(tag: Byte) = PickedImage(ByteArray(24).apply {
            this[0]=0x89.toByte(); this[1]=80; this[18]=16; this[22]=16; this[23]=tag
        },"image/png",4096,4096)
        e.setCustomPaper(id,large(0),false)
        e.placeImage(id,large(0),0f,0f)
        e.placeImage(id,large(1),0f,0f)
        assertEquals(1,e.elements(id).size)
        assertEquals(PAGE_PICTURE_BYTES,e.pictureUsage(id))
        assertEquals(1,e.state.assets.size)
        e.session.close()
    }

    @Test fun largePicturesSurviveChunkedHistoryAndSnapshotReads() = runTest {
        val (e,store) = editor()
        val bytes = ByteArray(2350000) { (it%251).toByte() }
        e.placeImage(e.pages.first().id,PickedImage(bytes,"image/png",3000,2100),20f,20f)
        e.session.close()
        val loaded = store.load(e.notebookId).state
        kotlin.test.assertContentEquals(bytes,loaded.assets.values.single().bytes)
        val put = store.opLog(e.notebookId).map { it.op }.filterIsInstance<app.anotelly.core.model.oplog.Operation.PutAsset>().single()
        kotlin.test.assertContentEquals(bytes,put.asset.bytes)
        assertTrue(store.loadHistory(e.notebookId,10).undo.isNotEmpty())
    }

    private fun line(id: String, y: Float) = app.anotelly.core.model.Stroke(
        id,
        app.anotelly.core.model.BrushSpec("pen", -16777216, 2f),
        app.anotelly.core.model.StrokePoints.Builder().apply { for (i in 0..100) add(i.toFloat(), y, 0.5f, timeMs = i) }.build(),
    )

    @Test
    fun strokeEraserRemovesWholeStrokesAndPartialEraserSplits() = runTest {
        val (e, store) = editor(1)
        val page = e.pages.single().id
        e.addStroke(page, line("a", 10f))
        e.addStroke(page, line("b", 50f))

        e.beginErase()
        e.eraseAlong(page, 50f, 0f, 50f, 20f, 3f, EraserMode.Stroke)
        e.endErase()
        assertEquals(listOf("b"), e.strokes(page).map { it.id })

        e.eraseAlong(page, 50f, 50f, 50f, 50f, 3f, EraserMode.Partial)
        val pieces = e.strokes(page)
        assertEquals(2, pieces.size)
        assertEquals(0f, pieces[0].points.x(0))
        assertEquals(100f, pieces[1].points.x(pieces[1].points.size - 1))

        e.session.close()
        assertEquals(pieces, store.load(e.notebookId).state.strokes(page))
    }

    @Test fun partialSweepMatchesEveryOrderedStrokeAndUndoOfExhaustiveSampling() = runTest {
        val (current, _) = editor()
        val (old, _) = editor()
        val ink = List(400) { i ->
            val y = if (i < 8) 20f + 8f * i else 120f + i
            val stroke = line("base-$i", y)
            val brushId = when {
                i % 4 == 0 -> BrushIds.HIGHLIGHTER
                i == 3 -> BrushIds.STAMP_CHALK
                else -> BrushIds.PEN
            }
            stroke.copy(brush = stroke.brush.copy(brushId = brushId), startMs = 3000L + i, group = if (i % 3 == 0) "keep" else null)
        }
        val beforeIds = ink.mapTo(HashSet()) { it.id }
        val filter = EraserFilter.PenOnly
        val startX = 46.75f; val startY = 18.125f
        val endX = 60.125f; val endY = 76.25f
        val radius = 2.75f
        fun idsNormalised(strokes: List<Stroke>) = strokes.mapIndexed { i, s ->
            if (s.id in beforeIds) s else s.copy(id = "piece-at-$i")
        }
        fun addInk(e: EditorState): String = e.pages.single().id.also { id ->
            e.perform(ink.map { Operation.AddStroke(id, it) }, HistoryKind.Stroke, "Dummy page")
            e.tools.eraserFilter = filter
        }
        try {
            val currentId = addInk(current)
            val oldId = addInk(old)
            current.beginErase()
            current.eraseAlong(currentId, startX, startY, endX, endY, radius, EraserMode.Partial)
            current.endErase()

            // Reference: the former application loop deliberately refreshes all visible strokes at every sample.
            old.beginErase()
            val dx = endX - startX
            val dy = endY - startY
            val n = max(1, ceil(sqrt(dx * dx + dy * dy) / max(radius / 2f, .01f)).toInt())
            for (k in 0..n) {
                val t = k / n.toFloat()
                val ops = ArrayList<Operation>()
                for (s in old.state.visibleStrokes(oldId).filter { filter.accepts(it.brush.brushId) }) {
                    val pieces = Eraser.splitAt(s, startX + dx * t, startY + dy * t, radius) ?: continue
                    ops += Operation.EraseStroke(oldId, s.id)
                    pieces.forEach { ops += Operation.AddStroke(oldId, it) }
                }
                if (ops.isNotEmpty()) old.perform(ops, HistoryKind.Erase, "Erase")
            }
            old.endErase()

            val after = current.strokes(currentId).toList()
            assertTrue(after.any { it.id !in beforeIds }, "the fixture must exercise actual cutting")
            assertTrue(ink.filter { it.brush.brushId == BrushIds.HIGHLIGHTER }.all { it in after })
            assertEquals(idsNormalised(old.strokes(oldId)), idsNormalised(after))
            assertTrue(current.undo())
            assertTrue(old.undo())
            assertEquals(ink, current.strokes(currentId))
            assertEquals(ink, old.strokes(oldId))
            assertTrue(current.redo())
            assertTrue(old.redo())
            assertEquals(after, current.strokes(currentId))
            assertEquals(idsNormalised(old.strokes(oldId)), idsNormalised(current.strokes(currentId)))
        } finally {
            current.session.close()
            old.session.close()
        }
    }

    @Test fun partialSweepDoesOneLookupOnLongMissAndKeepsUnsafeInputsOnOriginalPath() {
        val ink = List(400) { line("away-$it", 100f + it) }
        var lookups = 0
        fun targets(): List<Stroke> { lookups++; return ink }
        partialEraseAlong("p", 0f, 0f, 500f, 0f, 2.5f, ::targets) { error("unexpected erase on a miss") }
        assertEquals(1, lookups, "401 original sample lookups should become one")
        lookups = 0
        partialEraseAlong("p", Float.NaN, 0f, 0f, 0f, 2.5f, ::targets) { error("non-finite input must not mutate ink") }
        assertEquals(2, lookups, "suspect bounds must keep the original per-sample lookup")
    }

    @Test
    fun undoAndRedoStrokesPagesAndEraserGestures() = runTest {
        val (e, store) = editor(1)
        val page = e.pages.single().id
        e.addStroke(page, line("a", 10f))
        e.addStroke(page, line("b", 50f))
        assertTrue(e.canUndo)

        e.undo()
        assertEquals(listOf("a"), e.strokes(page).map { it.id })
        assertTrue(e.canRedo)
        e.redo()
        assertEquals(listOf("a", "b"), e.strokes(page).map { it.id })

        // One partial-eraser gesture across both strokes is one undo step.
        e.beginErase()
        e.eraseAlong(page, 50f, 0f, 50f, 30f, 3f, EraserMode.Partial)
        e.eraseAlong(page, 50f, 30f, 50f, 60f, 3f, EraserMode.Partial)
        e.endErase()
        assertEquals(4, e.strokes(page).size)
        e.undo()
        assertEquals(setOf("a", "b"), e.strokes(page).map { it.id }.toSet())
        e.redo()
        assertEquals(4, e.strokes(page).size)
        e.undo()

        // Deleting a page and undoing brings its strokes back.
        val second = e.pages[e.addPage()].id
        e.addStroke(second, line("c", 5f))
        e.deletePage(second)
        e.undo()
        assertEquals(listOf("c"), e.strokes(second).map { it.id })

        // A new edit clears redo.
        e.undo()
        assertTrue(e.canRedo)
        e.addStroke(page, line("d", 90f))
        assertFalse(e.canRedo)

        // Undo is stored as ordinary operations: reload matches.
        e.session.close()
        val reloaded = store.load(e.notebookId).state
        assertEquals(e.pages, reloaded.pages)
        e.pages.forEach { assertEquals(e.strokes(it.id), reloaded.strokes(it.id)) }
    }

    @Test
    fun lastPageCannotBeDeleted() = runTest {
        val (e, _) = editor(1)
        assertFalse(e.deletePage(e.pages.single().id))
        assertEquals(1, e.pages.size)
        e.session.close()
    }
    @Test
    fun theEndOfTheNotebookScrollsClearOfAKeyboardWhileOneCoversTheView() {
        val vp = Viewport()
        vp.setViewSize(1000f, 600f)
        vp.setLayout(listOf(app.anotelly.core.model.PageInfo("p", Template.Blank, 595f, 842f)))
        fun end() { vp.pan(0f, -100000f) }
        end()
        val usual = vp.offsetY
        vp.bottomCover = 400f
        end()
        assertTrue(vp.offsetY + vp.layout.totalHeight * vp.scale < 600f - 400f, "the end is above the keyboard")
        vp.bottomCover = 0f
        assertEquals(usual, vp.offsetY, 0.5f)
    }
}
