package app.anotelly.core.ui

import app.anotelly.core.model.Asset
import app.anotelly.core.model.BrushSpec
import app.anotelly.core.model.PageElement
import app.anotelly.core.model.Rect
import app.anotelly.core.model.Stroke
import app.anotelly.core.model.StrokePoints
import app.anotelly.core.model.Template
import app.anotelly.core.model.oplog.Operation
import app.anotelly.core.storage.JvmStore
import app.anotelly.core.storage.NotebookSession
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SelectionPictureTest {
    private var now = 1_700_000_000_000L
    private val clock = { now++ }

    private fun TestScope.editor(): EditorState {
        val store = JvmStore.open(null, clock)
        val id = store.createNotebook("T", pageCount = 2, template = Template.Blank)
        val session = NotebookSession(store, store.load(id), backgroundScope, StandardTestDispatcher(testScheduler), clock)
        return EditorState(session, backgroundScope)
    }

    private fun stroke(id: String, x: Float, y: Float) = Stroke(
        id, BrushSpec("pen", 0xFF102030.toInt(), 2f),
        StrokePoints.Builder().apply { for (i in 0..10) add(x + i, y, 0.5f, timeMs = i) }.build(),
    )

    /** A byte array that [pictureBytes] reads as a PNG of [w] x [h] pixels. */
    private fun fakePng(w: Int, h: Int) = ByteArray(32).also {
        it[0] = 0x89.toByte(); it[1] = 0x50
        it[18] = (w shr 8).toByte(); it[19] = w.toByte(); it[22] = (h shr 8).toByte(); it[23] = h.toByte()
    }

    @Test fun areaIsTheSelectionPlusMarginInsideThePage() = runTest {
        val e = editor(); val p = e.pages[0].id
        e.addStroke(p, stroke("a", 50f, 60f))
        e.selection = Selection(p, setOf("a"))
        val a = e.selectionPictureArea()!!
        assertEquals(50f - 2f - 8f, a.left, 0.01f)
        e.addStroke(p, stroke("edge", 0f, 3f)); e.selection = Selection(p, setOf("edge"))
        assertEquals(0f, e.selectionPictureArea()!!.left); assertEquals(0f, e.selectionPictureArea()!!.top)
    }

    @Test fun sizeNeverPassesFourThousandNinetySix() = runTest {
        val area = Rect(0f, 0f, 3000f, 1500f)
        val scale = SelectionPictureSize.scaleFor(area, 3)
        assertTrue(SelectionPictureSize.widthPx(area, scale) <= 4096)
        assertEquals(2f, SelectionPictureSize.scaleFor(Rect(0f, 0f, 100f, 100f), 2))
    }

    @Test fun turnsInkAndElementsIntoOnePictureInOneUndoStep() = runTest {
        val e = editor(); val p = e.pages[0].id
        e.addStroke(p, stroke("a", 50f, 60f)); e.addStroke(p, stroke("other", 300f, 300f))
        e.perform(listOf(Operation.PutElement(p, PageElement("box", "shape", 100f, 100f, 40f, 40f, shape = "rect"))))
        e.selection = Selection(p, setOf("a"), setOf("box"))
        var seen: SelectionPictureRequest? = null
        val msg = e.turnIntoPicture { req -> seen = req; fakePng(req.widthPx, req.heightPx) }
        assertNull(msg)
        assertEquals(2, seen!!.strokes.size + seen!!.elements.size)
        assertEquals(listOf("other"), e.strokes(p).map { it.id })
        val pic = e.state.elements(p).single()
        assertEquals("image", pic.kind)
        assertEquals(setOf(pic.id), e.selection!!.elementIds)
        assertNotNull(e.state.asset(pic.assetId!!))
        e.undo()
        assertEquals(listOf("other", "a").sorted(), e.strokes(p).map { it.id }.sorted())
        assertEquals("box", e.state.elements(p).single().id)
    }

    @Test fun refusesToReplaceADifferentSplitOfTheSameStroke() = runTest {
        val e = editor(); val p = e.pages[0].id
        val original = stroke("a", 50f, 60f)
        e.addStroke(p, original)
        e.selectInLasso(p, floatArrayOf(48f, 55f, 55f, 55f, 55f, 65f, 48f, 65f))
        val left = e.liveSelection()!!
        assertEquals(original.id, left.splits.single().originalId)
        val steps = e.undoCount
        var right: Selection? = null
        val msg = e.turnIntoPicture { req ->
            // A different piece now has the same page and the same sets of whole-stroke/element IDs.
            e.selectInLasso(p, floatArrayOf(55f, 55f, 62f, 55f, 62f, 65f, 55f, 65f))
            right = e.liveSelection()!!
            assertEquals(left.strokeIds, right!!.strokeIds)
            assertEquals(left.elementIds, right!!.elementIds)
            assertEquals(original.id, right!!.splits.single().originalId)
            assertTrue(left.splits.single().inside.single().bounds().left < right!!.splits.single().inside.single().bounds().left)
            fakePng(req.widthPx, req.heightPx)
        }
        assertEquals("The selection changed. Nothing was replaced.", msg)
        assertEquals(listOf(original), e.strokes(p))
        assertEquals(right!!.splits, e.liveSelection()!!.splits)
        assertTrue(e.state.elements(p).isEmpty())
        assertTrue(e.state.assets.isEmpty())
        assertEquals(steps, e.undoCount)
    }

    @Test fun refusesToReplaceAnEditedElementWithTheSameId() = runTest {
        val e = editor(); val p = e.pages[0].id
        val original = PageElement("box", "shape", 100f, 100f, 40f, 40f, shape = "rect")
        val edited = original.copy(x = 150f)
        e.perform(listOf(Operation.PutElement(p, original)))
        e.selection = Selection(p, emptySet(), setOf(original.id))
        val steps = e.undoCount
        val msg = e.turnIntoPicture { req ->
            e.perform(listOf(Operation.PutElement(p, edited)))
            fakePng(req.widthPx, req.heightPx)
        }
        assertEquals("The selection changed. Nothing was replaced.", msg)
        assertEquals(listOf(edited), e.state.elements(p))
        assertTrue(e.state.assets.isEmpty())
        assertEquals(steps + 1, e.undoCount, "Only the intervening edit enters history")
    }

    @Test fun refusesBeforeChangingAnythingWhenThePageHasNoRoom() = runTest {
        val e = editor(); val p = e.pages[0].id
        e.addStroke(p, stroke("a", 50f, 60f))
        // A picture that already fills the page's 64 MiB: 4096 x 4096 x 4 bytes.
        val big = Asset("big", "image/png", fakePng(4096, 4096))
        e.perform(listOf(Operation.PutAsset(big), Operation.PutElement(p, PageElement("pic", "image", 0f, 400f, 50f, 50f, assetId = "big"))))
        e.selection = Selection(p, setOf("a"))
        val strokesBefore = e.strokes(p); val assetsBefore = e.state.assets.size; val steps = e.undoCount
        var rendered = false
        val msg = e.turnIntoPicture { rendered = true; fakePng(10, 10) }
        assertEquals(PICTURE_ROOM_MESSAGE, msg)
        assertTrue(!rendered)
        assertEquals(strokesBefore, e.strokes(p)); assertEquals(assetsBefore, e.state.assets.size); assertEquals(steps, e.undoCount)
        assertEquals(setOf("a"), e.selection!!.strokeIds)
    }

    @Test fun rechecksPictureRoomAfterRenderingWithoutChangingTheSelection() = runTest {
        val e = editor(); val p = e.pages[0].id
        val original = stroke("a", 50f, 60f)
        val added = Asset("full", "image/png", fakePng(4096, 4096))
        val picture = PageElement("new-picture", "image", 0f, 400f, 50f, 50f, assetId = added.id)
        e.addStroke(p, original)
        e.selection = Selection(p, setOf(original.id))
        val steps = e.undoCount
        val msg = e.turnIntoPicture { req ->
            // A separate edit fills the page but leaves the selected ink and its revision intact.
            e.perform(listOf(Operation.PutAsset(added), Operation.PutElement(p, picture)))
            assertEquals(PAGE_PICTURE_BYTES, e.pictureUsage(p))
            fakePng(req.widthPx, req.heightPx)
        }
        assertEquals(PICTURE_ROOM_MESSAGE, msg)
        assertEquals(listOf(original), e.strokes(p))
        assertEquals(listOf(picture), e.state.elements(p))
        assertEquals(setOf(added.id), e.state.assets.keys)
        assertEquals(setOf(original.id), e.liveSelection()!!.strokeIds)
        assertEquals(steps + 1, e.undoCount, "Only the intervening picture enters history")
    }

    @Test fun triesSmallerSizesBeforeRefusing() = runTest {
        val e = editor(); val p = e.pages[0].id
        e.addStroke(p, stroke("a", 20f, 20f)); e.addStroke(p, stroke("b", 500f, 700f))
        // The page holds 63.99 MiB already: only a very small picture fits... none at 2x or 1x of a big selection.
        val used = Asset("used", "image/png", fakePng(4000, 4000)) // 61 MiB
        e.perform(listOf(Operation.PutAsset(used), Operation.PutElement(p, PageElement("pic", "image", 0f, 400f, 50f, 50f, assetId = "used"))))
        e.selection = Selection(p, setOf("a", "b"))
        val area = e.selectionPictureArea()!!
        val two = SelectionPictureSize.decodedBytes(area, 2f)
        val one = SelectionPictureSize.decodedBytes(area, 1f)
        val room = PAGE_PICTURE_BYTES - 4L * 4000 * 4000
        val got = e.fittingPictureScale()
        when { two <= room -> assertEquals(2, got); one <= room -> assertEquals(1, got); else -> assertNull(got) }
        assertTrue(two > one)
    }

    @Test fun nothingToTurnIntoAPicture() = runTest {
        val e = editor()
        assertEquals(PICTURE_NOTHING_MESSAGE, e.turnIntoPicture { fakePng(1, 1) })
        val p = e.pages[0].id
        e.perform(listOf(Operation.PutElement(p, PageElement("tape", "tape", 10f, 10f, 40f, 40f))))
        e.selection = Selection(p, emptySet(), setOf("tape"))
        assertEquals(PICTURE_NOTHING_MESSAGE, e.turnIntoPicture { fakePng(1, 1) })
    }

    @Test fun lockedElementsAreNotInThePicture() = runTest {
        val e = editor(); val p = e.pages[0].id
        e.addStroke(p, stroke("a", 50f, 60f))
        e.perform(listOf(Operation.PutElement(p, PageElement("l", "shape", 100f, 100f, 40f, 40f, shape = "rect", locked = true))))
        e.selectAll(p)
        val req = e.selectionPictureRequest()!!
        assertEquals(0, req.elements.size)
    }
}
