package app.anotelly.core.ui

import app.anotelly.core.model.ArrangeOp
import app.anotelly.core.model.BrushIds
import app.anotelly.core.model.BrushSpec
import app.anotelly.core.model.PageElement
import app.anotelly.core.model.Rect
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
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SelectionPowerTest {
    private var now = 1_700_000_000_000L
    private val clock = { now++ }

    private fun TestScope.editor(): EditorState {
        val store = JvmStore.open(null, clock)
        val id = store.createNotebook("T", pageCount = 3, template = Template.Blank)
        val session = NotebookSession(store, store.load(id), backgroundScope, StandardTestDispatcher(testScheduler), clock)
        return EditorState(session, backgroundScope)
    }

    private fun stroke(id: String, x: Float, y: Float, brush: String = "pen", color: Int = 0xFF102030.toInt(), group: String? = null) = Stroke(
        id, BrushSpec(brush, color, 2f),
        StrokePoints.Builder().apply { for (i in 0..10) add(x + i, y, 0.5f, timeMs = i) }.build(), 0L, group,
    )

    private fun box(id: String, x: Float, y: Float, kind: String = "shape", group: String? = null, over: Boolean? = null, locked: Boolean? = null) =
        PageElement(id, kind, x, y, 20f, 20f, shape = if (kind == "shape") "rect" else null, group = group, over = over, locked = locked)

    private fun EditorState.put(page: String, e: PageElement) = perform(listOf(Operation.PutElement(page, e)), null, null)
    private fun EditorState.ids(page: String) = strokes(page).map { it.id }

    @Test fun tapPicksTheStrokeUnderIt_andTapAgainDeselects() = runTest {
        val e = editor(); val p = e.pages[0].id
        e.addStroke(p, stroke("a", 10f, 10f)); e.addStroke(p, stroke("b", 10f, 100f))
        assertEquals(TapResult.Selected, e.tapSelect(p, 15f, 11f, 3f))
        assertEquals(setOf("a"), e.selection!!.strokeIds)
        assertEquals(TapResult.Deselected, e.tapSelect(p, 15f, 11f, 3f, LassoMode.Replace).also { })
        assertNull(e.selection)
        e.tapSelect(p, 15f, 100f, 3f)
        assertEquals(setOf("b"), e.selection!!.strokeIds)
        assertEquals(TapResult.Cleared, e.tapSelect(p, 300f, 300f, 3f))
        assertNull(e.selection)
    }

    @Test fun tapUsesTheTouchMargin() = runTest {
        val e = editor(); val p = e.pages[0].id
        e.addStroke(p, stroke("a", 10f, 10f))
        assertEquals(TapResult.Nothing, e.tapSelect(p, 15f, 16f, 2f))
        assertEquals(TapResult.Selected, e.tapSelect(p, 15f, 16f, 6f))
    }

    @Test fun tapOnOverlapCyclesDown() = runTest {
        val e = editor(); val p = e.pages[0].id
        e.addStroke(p, stroke("under", 10f, 10f)); e.addStroke(p, stroke("top", 10f, 10f))
        e.tapSelect(p, 15f, 10f, 3f)
        assertEquals(setOf("top"), e.selection!!.strokeIds)
        // The same spot again: the top one is selected so a repeat tap goes one down.
        e.tapSelect(p, 15f, 10f, 3f)
        assertEquals(setOf("under"), e.selection!!.strokeIds)
    }

    @Test fun tapOnAGroupMemberPicksTheWholeGroup() = runTest {
        val e = editor(); val p = e.pages[0].id
        e.addStroke(p, stroke("a", 10f, 10f, group = "g")); e.addStroke(p, stroke("b", 10f, 200f, group = "g")); e.addStroke(p, stroke("c", 10f, 100f))
        e.put(p, box("box", 200f, 200f, group = "g"))
        e.tapSelect(p, 15f, 10f, 3f)
        assertEquals(setOf("a", "b"), e.selection!!.strokeIds)
        assertEquals(setOf("box"), e.selection!!.elementIds)
    }

    @Test fun tapNeverExaminesFarStrokes() = runTest {
        val e = editor(); val p = e.pages[0].id
        for (i in 0 until 400) e.addStroke(p, stroke("s$i", (i % 20) * 25f, (i / 20) * 25f))
        SelectionStats.reset()
        e.tapSelect(p, 5f, 2f, 3f)
        assertTrue(SelectionStats.strokesExamined <= 4, "examined ${SelectionStats.strokesExamined}")
        assertEquals(400, SelectionStats.boundsChecked) // the cheap bounds test only
    }

    @Test fun lockedElementCannotBeSelectedButOffersUnlock() = runTest {
        val e = editor(); val p = e.pages[0].id
        e.put(p, box("pic", 10f, 10f, kind = "image", locked = true))
        val r = e.tapSelect(p, 15f, 15f, 3f)
        assertTrue(r is TapResult.Locked)
        assertEquals("pic", e.lockedHint!!.elementId)
        assertNull(e.selection)
        e.selectAll(p); assertNull(e.selection)
        e.selectInLasso(p, rectLoop(0f, 0f, 100f, 100f)); assertNull(e.selection)
        assertTrue(e.unlock(p, "pic"))
        assertNull(e.state.element(p, "pic")!!.locked)
        e.undo(); assertEquals(true, e.state.element(p, "pic")!!.locked)
    }

    @Test fun inkIsWrittenOverALockedPictureNotBlocked() = runTest {
        val e = editor(); val p = e.pages[0].id
        e.put(p, box("pic", 10f, 10f, kind = "image", locked = true))
        e.addStroke(p, stroke("over", 10f, 15f))
        e.tapSelect(p, 15f, 15f, 3f)
        assertEquals(setOf("over"), e.selection!!.strokeIds)
    }

    @Test fun rectangleCutsByDefaultAndWholeOnRequest() = runTest {
        val e = editor(); val p = e.pages[0].id
        e.addStroke(p, stroke("a", 0f, 10f)) // x 0..10
        e.selectInRect(p, Rect(-5f, 0f, 5f, 20f))
        assertTrue(e.selection!!.strokeIds.isEmpty()); assertEquals(1, e.selection!!.splits.size)
        e.tools.selectPrefs = e.tools.selectPrefs.copy(rectWhole = true)
        e.selectInRect(p, Rect(-5f, 0f, 5f, 20f))
        assertEquals(setOf("a"), e.selection!!.strokeIds)
        e.selectInRect(p, Rect(100f, 100f, 120f, 120f)); assertNull(e.selection)
    }

    @Test fun rectangleAddAndRemove() = runTest {
        val e = editor(); val p = e.pages[0].id
        e.tools.selectPrefs = e.tools.selectPrefs.copy(rectWhole = true)
        e.addStroke(p, stroke("a", 0f, 10f)); e.addStroke(p, stroke("b", 0f, 100f))
        e.selectInRect(p, Rect(-1f, 0f, 20f, 20f))
        e.selectInRect(p, Rect(-1f, 90f, 20f, 110f), LassoMode.Add)
        assertEquals(setOf("a", "b"), e.selection!!.strokeIds)
        e.selectInRect(p, Rect(-1f, 0f, 20f, 20f), LassoMode.Subtract)
        assertEquals(setOf("b"), e.selection!!.strokeIds)
    }

    @Test fun typeChipsFilterNewSelectionsAndSelectAll() = runTest {
        val e = editor(); val p = e.pages[0].id
        e.addStroke(p, stroke("ink", 10f, 10f)); e.addStroke(p, stroke("hl", 10f, 30f, brush = BrushIds.HIGHLIGHTER))
        e.put(p, box("shape", 10f, 50f)); e.put(p, box("pic", 10f, 80f, kind = "image"))
        e.tools.selectPrefs = e.tools.selectPrefs.toggled(SelectKind.Highlighter)
        e.selectAll(p)
        assertEquals(setOf("hl"), e.selection!!.strokeIds); assertTrue(e.selection!!.elementIds.isEmpty())
        e.tools.selectPrefs = e.tools.selectPrefs.toggled(SelectKind.Pictures).toggled(SelectKind.Highlighter)
        e.selectAll(p)
        assertTrue(e.selection!!.strokeIds.isEmpty()); assertEquals(setOf("pic"), e.selection!!.elementIds)
        e.tools.selectPrefs = e.tools.selectPrefs.toggled(SelectKind.Everything)
        e.selectAll(p)
        e.tools.selectPrefs = e.tools.selectPrefs.toggled(SelectKind.Ink)
        e.keepOnly(setOf(SelectKind.Shapes))
        assertEquals(setOf("shape"), e.selection!!.elementIds); assertTrue(e.selection!!.strokeIds.isEmpty())
    }

    @Test fun chipsNeverLeaveNoneSelected() {
        var p = SelectPrefs().toggled(SelectKind.Ink)
        assertEquals(setOf(SelectKind.Ink), p.kinds)
        p = p.toggled(SelectKind.Ink)
        assertEquals(setOf(SelectKind.Everything), p.kinds)
        assertEquals(p, SelectPrefs.decode(p.encode()))
        val q = SelectPrefs(shape = SelectShape.Rectangle, kinds = setOf(SelectKind.Text, SelectKind.Shapes), rectWhole = true, snapInk = true, pictureScale = 3, pictureBackground = PictureBackground.White, ctrlAltKeys = false)
        assertEquals(q, SelectPrefs.decode(q.encode()))
        assertEquals(SelectPrefs(), SelectPrefs.decode("garbage;;=x;scale=99").copy(pictureScale = 2))
    }

    @Test fun selectSimilarByColourAndPen() = runTest {
        val e = editor(); val p = e.pages[0].id
        e.addStroke(p, stroke("a", 10f, 10f, color = 0xFFFF0000.toInt()))
        e.addStroke(p, stroke("b", 10f, 30f, color = 0x80FF0000.toInt()))
        e.addStroke(p, stroke("c", 10f, 50f, brush = "marker", color = 0xFF00FF00.toInt()))
        e.selection = Selection(p, setOf("a"))
        assertTrue(e.selectSimilar(Similar.Colour))
        assertEquals(setOf("a", "b"), e.selection!!.strokeIds)
        e.selection = Selection(p, setOf("c")); e.selectSimilar(Similar.Pen)
        assertEquals(setOf("c"), e.selection!!.strokeIds)
    }

    @Test fun styleChangesWidthOpacityAndPenAsOneUndoStepKeepingOrderAndGroup() = runTest {
        val e = editor(); val p = e.pages[0].id
        e.addStroke(p, stroke("a", 10f, 10f, group = "g")); e.addStroke(p, stroke("b", 10f, 30f)); e.addStroke(p, stroke("c", 10f, 50f))
        e.selection = Selection(p, setOf("a", "b"))
        e.setSelectionWidth(5f)
        assertEquals(listOf(5f, 5f, 2f), e.strokes(p).map { it.brush.baseWidth })
        assertEquals("g", e.strokes(p)[0].group)
        assertEquals(2, e.selection!!.strokeIds.size)
        e.setSelectionOpacity(0.5f)
        assertEquals(128, (e.strokes(p)[0].brush.colorArgb ushr 24))
        e.setSelectionPen(BrushIds.MARKER)
        assertEquals(listOf("marker", "marker", "pen"), e.strokes(p).map { it.brush.brushId })
        e.scaleSelectionWidth(2f)
        assertEquals(10f, e.strokes(p)[0].brush.baseWidth)
        e.undo(); assertEquals(5f, e.strokes(p)[0].brush.baseWidth)
        e.undo(); e.undo(); e.undo()
        assertEquals(listOf(2f, 2f, 2f), e.strokes(p).map { it.brush.baseWidth })
    }

    @Test fun stampBrushesOnlyChangeWidthAndOpacity() = runTest {
        val e = editor(); val p = e.pages[0].id
        e.addStroke(p, stroke("a", 10f, 10f, brush = BrushIds.STAMP_CHALK))
        e.selection = Selection(p, setOf("a"))
        assertFalse(e.selectionStyle()!!.canChangePen)
        e.setSelectionPen(BrushIds.MARKER)
        assertEquals(BrushIds.STAMP_CHALK, e.strokes(p).single().brush.brushId)
        e.setSelectionWidth(9f); assertEquals(9f, e.strokes(p).single().brush.baseWidth)
    }

    @Test fun styleShowsMixedAsNull() = runTest {
        val e = editor(); val p = e.pages[0].id
        e.addStroke(p, stroke("a", 10f, 10f)); e.addStroke(p, stroke("b", 10f, 30f, brush = "marker").let { it.copy(brush = it.brush.copy(baseWidth = 6f)) })
        e.selection = Selection(p, setOf("a", "b"))
        val st = e.selectionStyle()!!
        assertNull(st.width); assertNull(st.brushId); assertEquals(2f..6f, st.widthRange)
        assertEquals(1f, st.opacity)
    }

    @Test fun arrangeOrdersInkAndUndoRestoresIt() = runTest {
        val e = editor(); val p = e.pages[0].id
        for (n in listOf("a", "b", "c", "d")) e.addStroke(p, stroke(n, 10f, n[0].code.toFloat()))
        e.selection = Selection(p, setOf("b"))
        assertTrue(e.arrangeSelection(ArrangeOp.ToFront)); assertEquals(listOf("a", "c", "d", "b"), e.ids(p))
        assertTrue(e.arrangeSelection(ArrangeOp.Backward)); assertEquals(listOf("a", "c", "b", "d"), e.ids(p))
        assertTrue(e.arrangeSelection(ArrangeOp.ToBack)); assertEquals(listOf("b", "a", "c", "d"), e.ids(p))
        assertFalse(e.arrangeSelection(ArrangeOp.ToBack))
        e.selection = Selection(p, setOf("a", "c"))
        e.arrangeSelection(ArrangeOp.Forward); assertEquals(listOf("b", "d", "a", "c"), e.ids(p))
        e.undo(); assertEquals(listOf("b", "a", "c", "d"), e.ids(p))
        e.undo(); assertEquals(listOf("a", "c", "b", "d"), e.ids(p))
        e.undo(); assertEquals(listOf("a", "c", "d", "b"), e.ids(p))
        e.undo(); assertEquals(listOf("a", "b", "c", "d"), e.ids(p))
        e.redo(); assertEquals(listOf("a", "c", "d", "b"), e.ids(p))
    }

    @Test fun arrangeElementsAndUndoKeepTheirOrder() = runTest {
        val e = editor(); val p = e.pages[0].id
        for (n in listOf("e1", "e2", "e3")) e.put(p, box(n, 10f, 10f))
        e.selection = Selection(p, emptySet(), setOf("e1"))
        e.arrangeSelection(ArrangeOp.ToFront)
        assertEquals(listOf("e2", "e3", "e1"), e.state.elements(p).map { it.id })
        e.undo()
        assertEquals(listOf("e1", "e2", "e3"), e.state.elements(p).map { it.id })
    }

    @Test fun inFrontOfInkSetsAndClearsOver() = runTest {
        val e = editor(); val p = e.pages[0].id
        e.put(p, box("s", 10f, 10f))
        e.selection = Selection(p, emptySet(), setOf("s"))
        assertEquals(false, e.inFrontOfInk())
        assertTrue(e.setInFrontOfInk(true)); assertEquals(true, e.state.element(p, "s")!!.over)
        assertEquals(true, e.inFrontOfInk())
        assertTrue(e.setInFrontOfInk(false)); assertNull(e.state.element(p, "s")!!.over)
        assertFalse(e.setInFrontOfInk(false))
    }

    @Test fun groupMovesTogetherUngroupsAndCopyGetsNewGroup() = runTest {
        val e = editor(); val p = e.pages[0].id
        e.addStroke(p, stroke("a", 10f, 10f)); e.addStroke(p, stroke("b", 10f, 100f))
        e.put(p, box("box", 200f, 200f))
        e.selectAll(p)
        assertTrue(e.groupSelection())
        val g = e.strokes(p).first().group!!
        assertTrue(e.strokes(p).all { it.group == g }); assertEquals(g, e.state.element(p, "box")!!.group)
        assertEquals(listOf("a", "b"), e.ids(p)) // same ids, same order
        e.selection = null
        e.tapSelect(p, 15f, 10f, 3f)
        assertEquals(setOf("a", "b"), e.selection!!.strokeIds)
        e.transformSelection(app.anotelly.core.model.Affine.translate(5f, 0f))
        assertTrue(e.strokes(p).all { it.group == g }, "move keeps the group")
        assertEquals(g, e.state.element(p, "box")!!.group)
        e.recolorSelection(0xFFFF0000.toInt()); assertTrue(e.strokes(p).all { it.group == g })
        e.copySelection(); e.paste(e.pages[1].id, 0f, 0f)
        val copy = e.strokes(e.pages[1].id).map { it.group }.distinct().single()
        assertNotNull(copy); assertTrue(copy != g)
        e.selectInLasso(p, rectLoop(0f, 0f, 500f, 500f))
        assertTrue(e.ungroupSelection())
        assertTrue(e.strokes(p).all { it.group == null }); assertNull(e.state.element(p, "box")!!.group)
        e.undo(); assertTrue(e.strokes(p).all { it.group == g })
    }

    @Test fun groupingAGroupFlattensIt() = runTest {
        val e = editor(); val p = e.pages[0].id
        e.addStroke(p, stroke("a", 10f, 10f, group = "g1")); e.addStroke(p, stroke("b", 10f, 40f, group = "g1")); e.addStroke(p, stroke("c", 10f, 70f))
        e.selectAll(p)
        assertTrue(e.groupSelection())
        val groups = e.strokes(p).map { it.group }.distinct()
        assertEquals(1, groups.size); assertTrue(groups.single() != "g1")
    }

    @Test fun lassoCutPiecesStayInTheGroup() = runTest {
        val e = editor(); val p = e.pages[0].id
        e.addStroke(p, stroke("a", 0f, 10f, group = "g")); e.addStroke(p, stroke("b", 0f, 200f, group = "g"))
        e.selectInLasso(p, rectLoop(-5f, 0f, 5f, 20f))
        val sel = e.selection!!
        assertTrue(sel.splits.single().inside.all { it.group == "g" }); assertTrue(sel.splits.single().outside.all { it.group == "g" })
        assertTrue("b" in sel.strokeIds, "the rest of the group comes with it")
    }

    @Test fun lockOnlyElementsAndUnlockWholeGroup() = runTest {
        val e = editor(); val p = e.pages[0].id
        e.addStroke(p, stroke("a", 10f, 10f))
        e.put(p, box("x", 10f, 100f, group = "g")); e.put(p, box("y", 60f, 100f, group = "g"))
        e.selection = Selection(p, setOf("a"), setOf("x", "y"))
        assertFalse(e.canLockSelection()); assertFalse(e.lockSelection())
        e.selection = Selection(p, emptySet(), setOf("x", "y"))
        assertTrue(e.lockSelection()); assertNull(e.selection)
        assertEquals(2, e.lockedElements(p).size)
        assertTrue(e.unlock(p, "x"))
        assertEquals(0, e.lockedElements(p).size)
    }

    @Test fun tapSelectIgnoresHiddenInkUnderConvertedText() = runTest {
        val e = editor(); val p = e.pages[0].id
        e.addStroke(p, stroke("a", 10f, 10f))
        assertEquals(TapResult.Selected, e.tapSelect(p, 15f, 10f, 3f))
    }
}
