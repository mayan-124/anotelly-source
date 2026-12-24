package app.anotelly.core.ui

import app.anotelly.core.model.Affine
import app.anotelly.core.model.BrushSpec
import app.anotelly.core.model.PageElement
import app.anotelly.core.model.Stroke
import app.anotelly.core.model.StrokePoints
import app.anotelly.core.model.Template
import app.anotelly.core.model.oplog.Operation
import app.anotelly.core.model.transformed
import app.anotelly.core.storage.JvmStore
import app.anotelly.core.storage.NoteStore
import app.anotelly.core.storage.NotebookSession
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SelectionTest {
    private var now = 1_700_000_000_000L
    private val clock = { now++ }

    private fun TestScope.editor(): Pair<EditorState, NoteStore> {
        val store = JvmStore.open(null, clock)
        val id = store.createNotebook("T", pageCount = 2, template = Template.Blank)
        val session = NotebookSession(store, store.load(id), backgroundScope, StandardTestDispatcher(testScheduler), clock)
        return EditorState(session, backgroundScope) to store
    }

    private fun stroke(id: String, x: Float, y: Float) = Stroke(
        id, BrushSpec("pen", 0x80102030.toInt(), 2f),
        StrokePoints.Builder().apply { for (i in 0..10) add(x + i, y, 0.5f, timeMs = i) }.build(),
    )

    private fun square(l: Float, t: Float, r: Float, b: Float) = floatArrayOf(l, t, r, t, r, b, l, b)

    @Test
    fun lassoSelectsStrokesInsideTheLoop() = runTest {
        val (e, _) = editor()
        val p = e.pages[0].id
        e.addStroke(p, stroke("a", 10f, 10f))
        e.addStroke(p, stroke("b", 100f, 100f))
        e.addStroke(p, stroke("c", 15f, 30f))
        e.selectInLasso(p, square(0f, 0f, 50f, 50f))
        assertEquals(setOf("a", "c"), e.selection!!.strokeIds)
        val b = e.selectionBounds()!!
        assertEquals(8f, b.left, 0.01f) // 10 minus the 2-unit brush width
        e.selectInLasso(p, square(500f, 500f, 520f, 520f))
        assertNull(e.selection)
    }

    @Test
    fun moveRecolourCopyPasteDeleteAndUndo() = runTest {
        val (e, store) = editor()
        val p = e.pages[0].id
        e.addStroke(p, stroke("a", 10f, 10f))
        e.selectInLasso(p, square(0f, 0f, 50f, 50f))

        e.transformSelection(Affine.translate(100f, 5f))
        val moved = e.strokes(p).single()
        assertEquals(110f, moved.points.x(0))
        assertEquals(setOf(moved.id), e.selection!!.strokeIds)

        e.recolorSelection(0xFFFF0000.toInt())
        val red = e.strokes(p).single()
        assertEquals(0x80FF0000.toInt(), red.brush.colorArgb) // opacity kept

        assertTrue(e.copySelection())
        e.paste(e.pages[1].id, 20f, 30f)
        val pasted = e.strokes(e.pages[1].id).single()
        assertEquals(22f, pasted.points.x(0), 0.01f) // the copied bounds include the 2-unit brush width
        assertEquals(e.pages[1].id, e.selection!!.pageId)

        e.selection = Selection(p, setOf(red.id))
        e.duplicateSelection()
        assertEquals(2, e.strokes(p).size)
        e.deleteSelection()
        assertEquals(1, e.strokes(p).size)

        e.undo(); e.undo()
        assertEquals(1, e.strokes(p).size)
        e.undo(); e.undo() // paste, recolour
        assertEquals(0, e.strokes(e.pages[1].id).size)
        e.undo() // move
        assertEquals(10f, e.strokes(p).single().points.x(0))

        e.session.close()
        assertEquals(10f, store.load(e.notebookId).state.strokes(p).single().points.x(0))
    }

    @Test
    fun gesturesDrawALassoAndDragTheSelection() = runTest {
        val (e, _) = editor()
        e.viewport.setViewSize(643f, 900f) // scale 1: page 0 at x 24, y 24
        val p = e.pages[0].id
        e.addStroke(p, stroke("a", 10f, 10f))
        e.tools.tool = Tool.Lasso
        val g = e.gestures
        val ox = e.viewport.pageOriginX(0); val oy = e.viewport.pageOriginY(0)
        val s = e.viewport.scale
        fun sx(x: Float) = ox + x * s
        fun sy(y: Float) = oy + y * s
        g.down(sx(0f), sy(0f)); g.move(sx(60f), sy(0f)); g.move(sx(60f), sy(40f)); g.up(sx(0f), sy(40f))
        assertNotNull(e.selection)
        // Drag from inside the box.
        g.down(sx(15f), sy(10f)); g.move(sx(35f), sy(10f))
        assertNotNull(e.selectionPreview)
        assertTrue(e.isHidden(e.selection!!.strokeIds.first()))
        g.up(sx(35f), sy(10f))
        assertNull(e.selectionPreview)
        assertEquals(30f, e.strokes(p).single().points.x(0), 0.05f)
    }

    private fun line(id: String) = Stroke(
        id, BrushSpec("pen", 0xFF102030.toInt(), 2f),
        StrokePoints.Builder().apply { for (i in 0..20) add(i * 10f, 100f, 0.5f, timeMs = i) }.build(),
    )

    @Test
    fun movingLassoResolvesDensePageOnceWithExactDrawInputs() = runTest {
        val (e, _) = editor()
        val p = e.pages.last().id
        val ink = List(640) { i -> stroke("s$i", 15f * (i % 28), 22f * (i / 28)) }
        val openA = PageElement("unlocked-a", "image", 10f, 20f, 30f, 40f)
        val openB = PageElement("unlocked-b", "image", 60f, 70f, 30f, 40f)
        val locked = PageElement("locked", "image", 520f, 680f, 30f, 40f, locked = true)
        e.performWithoutUndo(ink.map { Operation.AddStroke(p, it) } +
            listOf(openA, openB, locked).map { Operation.PutElement(p, it) } +
            Operation.EraseStroke(p, "s218"))
        val cut = SplitStroke("s639", listOf(stroke("inside", 120f, 160f)),
            listOf(stroke("outside-first", 15f, 160f), stroke("outside-last", 415f, 160f)))
        val erasedCut = SplitStroke("s218", listOf(stroke("erased-inside", 10f, 10f)), emptyList())
        val missingCut = SplitStroke("missing-cut", emptyList(), listOf(stroke("missing-outside", 100f, 100f)))
        val raw = Selection(p, (160..479).mapTo(LinkedHashSet()) { "s$it" } + "missing-ink",
            linkedSetOf(openB.id, locked.id, "missing-element", openA.id), listOf(erasedCut, cut, missingCut))
        e.selection = raw

        val legacy = assertNotNull(e.liveSelection())
        val oldStrokes = e.selectedStrokes(legacy)
        val oldElements = legacy.elementIds.mapNotNull { e.state.element(p, it) }
        val oldBounds = assertNotNull(e.selectionBounds())
        val pageInk = e.strokes(p)
        fun lookupVisits(id: String): Int = pageInk.indexOfFirst { it.id == id }.let { if (it < 0) pageInk.size else it + 1 }
        // Old moving draw called liveSelection twice and selectedStrokes twice.
        val oldVisits = 2 * (raw.strokeIds.sumOf(::lookupVisits) + raw.splits.sumOf { lookupVisits(it.originalId) }) +
            2 * legacy.strokeIds.sumOf(::lookupVisits)

        assertEquals(listOf(cut), legacy.splits)
        assertEquals(setOf(openA.id, openB.id), oldElements.map { it.id }.toSet())
        assertTrue(oldStrokes.none { it.id == "s218" || it.id == "missing-ink" || it.id == "erased-inside" })
        for (transform in listOf(Affine.translate(12f, 25f), Affine.scale(1.25f, 8f, 6f), Affine.translate(-3f, 15f))) {
            e.selectionPreview = transform
            var visits = 0
            val drawn = assertNotNull(e.resolveMovingSelectionDraw { visits++ })
            assertEquals(p, drawn.pageId)
            assertEquals(oldBounds, drawn.bounds)
            assertEquals(oldElements, drawn.elements)
            assertEquals(oldStrokes, drawn.strokes)
            assertEquals(legacy.splits, drawn.splits)
            assertEquals(listOf("outside-first", "outside-last"), drawn.splits.flatMap { it.outside }.map { it.id })
            assertEquals(oldStrokes.map { it.transformed(transform, it.id).bounds() },
                drawn.strokes.map { it.transformed(transform, it.id).bounds() })
            assertEquals(raw, e.selection)
            assertEquals(transform, e.selectionPreview)
            assertEquals(639, visits, "the missing IDs must cause at most one complete in-memory pass")
            assertTrue(oldVisits > visits * 500)
        }
        println("Synthetic 639-stroke page per moving redraw: legacy model $oldVisits comparisons; new ${pageInk.size} stroke visits")

        e.selection = Selection(p, emptySet(), setOf(openA.id))
        var elementOnlyVisits = 0
        assertEquals(listOf(openA), e.resolveMovingSelectionDraw { elementOnlyVisits++ }?.elements)
        assertEquals(0, elementOnlyVisits, "a selection of only elements must not walk the ink")
        e.selection = Selection("missing-page", setOf("s300"))
        assertNull(e.resolveMovingSelectionDraw { error("no strokes for a missing page") })
    }

    @Test
    fun smallLassoOverPartOfALineSelectsOnlyThatPart() = runTest {
        val (e, store) = editor()
        val p = e.pages[0].id
        e.addStroke(p, line("long")) // x 0..200 at y 100
        e.selectInLasso(p, square(80f, 90f, 120f, 110f))
        val sel = e.selection!!
        assertTrue(sel.strokeIds.isEmpty())
        assertEquals(1, sel.splits.size)
        // The box fits the piece (x 80..120 plus the 2-unit width), not the whole line.
        val b = e.selectionBounds()!!
        assertEquals(78f, b.left, 0.05f); assertEquals(122f, b.right, 0.05f)
        // Selecting alone changes nothing in the notebook.
        assertEquals(listOf("long"), e.strokes(p).map { it.id })

        e.transformSelection(Affine.translate(0f, 50f))
        val after = e.strokes(p)
        assertEquals(3, after.size)
        val moved = after.single { it.points.y(0) == 150f }
        assertEquals(80f, moved.points.x(0), 0.05f); assertEquals(120f, moved.points.x(moved.points.size - 1), 0.05f)
        assertEquals(2, after.count { it.points.y(0) == 100f }) // the rest stayed put
        assertEquals(setOf(moved.id), e.selection!!.strokeIds)

        e.undo()
        assertEquals(listOf("long"), e.strokes(p).map { it.id }) // one undo restores the whole line
        e.redo()
        assertEquals(3, e.strokes(p).size)
        e.session.close()
        assertEquals(3, store.load(e.notebookId).state.strokes(p).size)
    }

    @Test
    fun deleteRecolourAndCopyActOnlyOnThePieces() = runTest {
        val (e, _) = editor()
        val p = e.pages[0].id
        e.addStroke(p, line("long"))
        e.selectInLasso(p, square(80f, 90f, 120f, 110f))
        assertTrue(e.copySelection())
        val clip = InkClipboard.strokes.single()
        assertEquals(40f, clip.points.x(clip.points.size - 1) - clip.points.x(0), 0.05f)

        e.recolorSelection(0xFFFF0000.toInt())
        assertEquals(1, e.strokes(p).count { it.brush.colorArgb == 0xFFFF0000.toInt() })
        assertEquals(2, e.strokes(p).count { it.brush.colorArgb == 0xFF102030.toInt() })
        e.deleteSelection()
        assertEquals(2, e.strokes(p).size)
        e.undo(); e.undo()
        assertEquals(listOf("long"), e.strokes(p).map { it.id })
    }

    @Test
    fun draggingACutStrokeHidesTheOriginal() = runTest {
        val (e, _) = editor()
        val p = e.pages[0].id
        e.addStroke(p, line("long"))
        e.selectInLasso(p, square(80f, 90f, 120f, 110f))
        e.selectionPreview = Affine.translate(5f, 0f)
        assertTrue(e.isHidden("long"))
    }
}
