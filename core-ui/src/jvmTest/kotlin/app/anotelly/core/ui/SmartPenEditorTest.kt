package app.anotelly.core.ui

import app.anotelly.core.ink.ShapeFit
import app.anotelly.core.ink.SnapShape
import app.anotelly.core.model.*
import app.anotelly.core.model.oplog.Operation
import app.anotelly.core.ui.shell.PanelRig
import app.anotelly.core.ui.shell.panelRig
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlin.math.abs
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SmartPenEditorTest {
    private fun path(n: Int, hold: Int = 0, f: (Float) -> Pair<Float, Float>): StrokePoints = StrokePoints.Builder().apply {
        for (i in 0..n) f(i / n.toFloat()).let { add(it.first, it.second, .6f, timeMs = i * 6) }
        if (hold > 0) f(1f).let { add(it.first, it.second, .6f, timeMs = n * 6 + hold) }
    }.build()

    private fun star(hold: Int): StrokePoints {
        val ink = ShapeFit.ink(PageElement("s", ElementKind.Shape.id, 100f, 100f, 120f, 120f, shape = ShapeType.Star.id), .5f)
        return path(ink.size - 1, hold) { t -> (t * (ink.size - 1)).toInt().let { ink.x(it) to ink.y(it) } }
    }

    private fun PanelRig.draw(id: String, points: StrokePoints, brush: String = BrushIds.INK_PEN, width: Float = 3f) =
        editor.addStroke(page, Stroke(id, BrushSpec(brush, 0xFF102030.toInt(), width), points))
    private fun PanelRig.shapes() = editor.elements(page).filter { it.type == ElementKind.Shape }

    @Test
    fun aHeldShapeIsEditableInThePensColourAndOneUndoStep() = runTest {
        val r = panelRig()
        r.draw("a", star(600))
        val e = r.shapes().single()
        assertEquals(ShapeType.Star.id, e.shape)
        assertEquals(0xFF102030.toInt() to 3f, e.color to e.strokeW)
        assertEquals(SnapShape.Polygon, r.editor.lastSnap)
        assertTrue(r.editor.strokes(r.page).isEmpty())
        r.editor.undo(); assertTrue(r.shapes().isEmpty())
        // Not held, a highlighter, or the setting off: ink.
        r.draw("b", star(0)); assertEquals(1, r.editor.strokes(r.page).size); assertNull(r.editor.lastSnap)
        r.draw("c", star(600), BrushIds.HIGHLIGHTER); assertEquals(2, r.editor.strokes(r.page).size)
        r.editor.tools.penGestures = r.editor.tools.penGestures.copy(editableShapes = false)
        r.draw("d", star(600)); assertEquals(3, r.editor.strokes(r.page).size)
        assertTrue(r.shapes().isEmpty())
        coroutineContext.cancelChildren()
    }

    @Test
    fun aHeldLineAndArrowKeepTheirDirection() = runTest {
        val r = panelRig()
        r.draw("l", path(40, 600) { 300f - it * 200f to 200f + it * 80f })
        val l = r.shapes().single()
        assertEquals(ShapeType.Line.id, l.shape)
        assertEquals(listOf(300f, 200f, 100f, 280f), ShapeGeometry.lineEnds(l).map { kotlin.math.round(it) })
        r.editor.undo()
        // Shaft to the right, then the two barbs at its end.
        r.draw("w", path(120, 600) { t -> when { t < .6f -> 100f + t / .6f * 200f to 300f; t < .73f -> 300f - (t - .6f) / .13f * 30f to 300f - (t - .6f) / .13f * 22f
            t < .86f -> 270f + (t - .73f) / .13f * 30f to 278f + (t - .73f) / .13f * 22f; else -> 300f - (t - .86f) / .14f * 30f to 300f + (t - .86f) / .14f * 22f } })
        val w = r.shapes().single()
        assertEquals(ShapeType.Arrow.id, w.shape)
        val head = ShapeGeometry.outlineTurned(w)[1].points
        assertTrue(abs(head[2] - 300f) < 6f && abs(head[3] - 300f) < 6f, "the head is at the end of the shaft: ${head[2]}, ${head[3]}")
        coroutineContext.cancelChildren()
    }

    @Test
    fun draggingAnArrowPointsItWhereTheDragEnds() = runTest {
        val r = panelRig()
        r.editor.tools.shape = r.editor.tools.shape.copy(type = ShapeType.Arrow, snapAngle = false, snapObjects = false)
        val e = r.editor.shapeFromDrag(r.page, 100f, 100f, 260f, 180f, 1f, tap = false)!!.element
        val head = ShapeGeometry.outlineTurned(e)[1].points
        assertEquals(260f to 180f, head[2] to head[3])
        coroutineContext.cancelChildren()
    }

    @Test
    fun rubbingOutRemovesOnlyWhatIsUnderItAndUndoBringsItBack() = runTest {
        val r = panelRig()
        fun word(y: Float) = path(40) { 110f + it * 60f to y + 5f * sin(it * 20f) }
        r.draw("under", word(115f)); r.draw("below", word(170f))
        fun rub(at: Float) = path(200) { 100f + 80f * abs((it * 9) % 2 - 1) to at + 28f * it }
        r.draw("rub", rub(100f))
        assertEquals(listOf("below"), r.editor.strokes(r.page).map { it.id })
        assertEquals("Undo", r.app.note!!.action)
        r.app.note!!.run!!()
        assertEquals(setOf("under", "below"), r.editor.strokes(r.page).map { it.id }.toSet())
        r.draw("empty", rub(400f))
        assertTrue(r.editor.strokes(r.page).any { it.id == "empty" }, "a scribble over nothing is ink")
        r.draw("pencil", rub(100f), BrushIds.PENCIL)
        assertTrue(r.editor.strokes(r.page).any { it.id == "under" }, "shading with a pencil never erases")
        r.editor.tools.penGestures = r.editor.tools.penGestures.copy(scribbleErase = false)
        r.draw("off", rub(100f))
        assertTrue(r.editor.strokes(r.page).any { it.id == "under" })
        advanceUntilIdle()
        assertEquals(false, PenGestures.decode(r.store.getSetting("ink.gestures")).scribbleErase, "the choice is saved")
        coroutineContext.cancelChildren()
    }

    @Test
    fun theHighlighterIsStraightenedOnlyWhenAsked() = runTest {
        val r = panelRig()
        val shaky = path(60) { 100f + it * 300f to 200f + 5f * sin(it * 15f) }
        r.draw("a", shaky, BrushIds.HIGHLIGHTER, 14f)
        assertEquals(shaky, r.editor.strokes(r.page).single().points)
        r.editor.tools.penGestures = r.editor.tools.penGestures.copy(straightHighlighter = true)
        r.draw("b", shaky, BrushIds.HIGHLIGHTER, 14f)
        val b = r.editor.strokes(r.page).last().points
        assertEquals(b.y(0), b.y(b.size / 2)); assertEquals(b.y(0), b.y(b.size - 1))
        r.draw("c", shaky)
        assertEquals(shaky, r.editor.strokes(r.page).last().points, "the pen is not touched")
        coroutineContext.cancelChildren()
    }

    @Test
    fun oneKindIsClearedAndLockedItemsStay() = runTest {
        val r = panelRig(); val e = r.editor
        r.draw("ink", path(10) { 10f + it * 50f to 20f }); r.draw("hl", path(10) { 10f + it * 50f to 60f }, BrushIds.HIGHLIGHTER)
        fun box(id: String, kind: ElementKind, locked: Boolean? = null) = Operation.PutElement(r.page, PageElement(id, kind.id, 0f, 0f, 9f, 9f, text = "x", locked = locked))
        e.perform(listOf(box("t", ElementKind.Text), box("t2", ElementKind.Text, true), box("s", ElementKind.Sticker), box("tape", ElementKind.Tape)))
        assertEquals(listOf(1, 1, 1, 0, 0, 1, 1), ClearKind.entries.map { e.countOf(r.page, it) })
        val steps = e.undoCount
        e.clearKind(r.page, ClearKind.Highlighter); assertEquals(listOf("ink"), e.strokes(r.page).map { it.id })
        e.clearKind(r.page, ClearKind.Text); assertEquals(setOf("t2", "s", "tape"), e.elements(r.page).map { it.id }.toSet())
        e.clearKind(r.page, ClearKind.Pictures)
        assertEquals(steps + 2, e.undoCount, "clearing nothing is not a step")
        e.undo(); e.undo()
        assertEquals(2, e.strokes(r.page).size); assertNotNull(e.state.element(r.page, "t"))
        coroutineContext.cancelChildren()
    }

    @Test
    fun paperColourIsOneStepForPagesAndNewOnes() = runTest {
        val r = panelRig(); val e = r.editor
        e.setPagesPaper(e.pages.map { it.id }, 0x121314, alsoForNewPages = true)
        assertTrue(e.pages.all { it.paper == 0x121314 })
        e.insertBlankPage(1); assertEquals(0x121314, e.pages[1].paper)
        e.duplicatePages(listOf(e.pages[0].id)); assertEquals(0x121314, e.pages[1].paper)
        e.undo(); e.undo(); e.undo()
        assertTrue(e.pages.all { it.paper == null }); assertNull(e.state.meta.defaultPaper)
        coroutineContext.cancelChildren()
    }

    @Test
    fun linksFollowPagesAndNotebooksAndTheWayBackReturns() = runTest {
        val r = panelRig(); val e = r.editor
        val other = r.store.createNotebook("Biology")
        e.viewport.setViewSize(600f, 800f)
        e.perform(listOf(Operation.PutElement(r.page, PageElement("t", ElementKind.Text.id, 10f, 10f, 90f, 20f, text = "see"))))
        e.selection = Selection(r.page, emptySet(), setOf("t"))
        val target = e.pages[2].id
        e.setLink(PageLink.Page(target))
        assertEquals("page:$target", e.state.element(r.page, "t")!!.link)
        e.perform(listOf(Operation.MovePage(target, 1)))
        assertEquals("page 2", e.describeLink(PageLink.Page(target)), "the link follows the page")
        r.app.follow(PageLink.Page(target))
        assertEquals(1, r.app.trail.size)
        r.app.goBackAlongTrail(); assertTrue(r.app.trail.isEmpty())
        r.app.follow(PageLink.Page("gone")); assertEquals("That page was deleted.", r.app.message); assertTrue(r.app.trail.isEmpty())
        r.app.follow(PageLink.Notebook(other)); advanceUntilIdle()
        assertEquals(other, r.app.editor!!.notebookId)
        assertEquals("Maths", r.app.trail.single().title)
        r.app.goBackAlongTrail(); advanceUntilIdle()
        assertEquals(e.notebookId, r.app.editor!!.notebookId)
        assertTrue(r.app.trail.isEmpty())
        r.store.trash(other)
        r.app.follow(PageLink.Notebook(other)); advanceUntilIdle()
        assertEquals("That notebook is no longer in the library.", r.app.message)
        r.app.follow(PageLink.Page(target)); r.app.closeNotebook(); assertTrue(r.app.trail.isEmpty(), "the library ends the trail")
        coroutineContext.cancelChildren()
    }

    @Test
    fun aTypedAddressBecomesTheLinkAndAStyleSetsTheHeading() = runTest {
        val r = panelRig(); val e = r.editor
        val box = PageElement("t", ElementKind.Text.id, 10f, 10f, 90f, 20f)
        e.saveTextBox(TextDraft(r.page, box, isNew = true), TextPreset.Heading.on(box.copy(text = "Read www.example.org today")), 20f)
        val saved = e.state.element(r.page, "t")!!
        assertEquals("https://www.example.org" to 2, saved.link to saved.heading)
        assertEquals(TextPreset.Heading, TextPreset.of(saved))
        assertEquals("Read www.example.org today", e.state.headings().single().title)
        assertNull(TextPreset.Body.on(saved).heading)
        assertNull(TextPreset.of(box.copy(fontSize = 13f)))
        coroutineContext.cancelChildren()
    }
}
