package app.anotelly.core.model

import app.anotelly.core.model.format.InkOutline
import app.anotelly.core.model.format.ManifestCodec
import app.anotelly.core.model.format.NoteFormat
import app.anotelly.core.model.format.OutlineCodec
import app.anotelly.core.model.format.StrokeCodec
import app.anotelly.core.model.oplog.OpLogCodec
import app.anotelly.core.model.oplog.OpLogEntry
import app.anotelly.core.model.oplog.Operation
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNull

class InkTextFormatTest {
    private val element = PageElement(
        "e1", "inktext", 10f, 20f, 40f, 15f, color = -16777216, text = "physics", fontSize = 14f,
        strokeIds = listOf("s1"), outlineAsset = "a1", font = InkFont("Kalam", "Regular"),
        layout = InkLayout(10f, 0.97f), lang = "en-US", alternates = listOf("physics", "Physics"), textVersion = 1,
    )

    @Test
    fun strokeStartTimeRoundTripsAndIsAbsentWhenUnknown() {
        val plain = TestData.stroke(Random(1))
        val timed = plain.copy(startMs = 1_790_000_123_456L)
        val back = StrokeCodec.decode(StrokeCodec.encode(listOf(plain, timed))).strokes
        assertEquals(listOf(plain, timed), back)
        assertEquals(0L, back[0].startMs)
        // Nothing is added to a stroke without a start time, so old files stay byte for byte.
        assertEquals(StrokeCodec.encodeStroke(plain).size + 10, StrokeCodec.encodeStroke(timed).size)
    }

    @Test
    fun inkTextSurvivesTheLogAndTheManifest() {
        val entry = OpLogEntry("d", 1, 2, Operation.PutElement("p", element))
        assertEquals(entry, OpLogCodec.decodeEntry(OpLogCodec.encodeEntry(entry)))
        val page = PageInfo("p", Template.Blank, 595f, 842f)
        val manifest = ManifestCodec.encode(TestData.meta(), listOf(page), { listOf(element) }, formatVersion = 4)
        assertEquals(listOf(element), ManifestCodec.decode(manifest).elements["p"])
    }

    @Test
    fun onlyNotebooksWithInkTextAreVersion4() {
        val state = NotebookState(TestData.meta())
        state.apply(Operation.AddPage(PageInfo("p", Template.Blank, 595f, 842f), 0))
        assertEquals(2, NoteFormat.versionFor(state))
        state.apply(Operation.PutElement("p", element))
        assertEquals(4, NoteFormat.versionFor(state))
        state.apply(Operation.RemoveElement("p", "e1"))
        assertEquals(2, NoteFormat.versionFor(state))
    }

    @Test
    fun strokesAreHiddenOnlyWhileTheTextCanBeDrawn() {
        val state = NotebookState(TestData.meta())
        state.apply(Operation.AddPage(PageInfo("p", Template.Blank, 595f, 842f), 0))
        state.apply(Operation.AddStroke("p", TestData.stroke(Random(2)).copy(id = "s1")))
        state.apply(Operation.PutElement("p", element))
        // The outline asset is missing: show the ink, not an empty space.
        assertEquals(1, state.visibleStrokes("p").size)
        assertEquals(emptyList(), state.drawnElements("p"))
        state.apply(Operation.PutAsset(Asset("a1", OutlineCodec.MIME, ByteArray(1))))
        assertEquals(0, state.visibleStrokes("p").size)
        assertEquals(1, state.drawnElements("p").size)
        // The strokes are gone: the element is not drawn.
        state.apply(Operation.EraseStroke("p", "s1"))
        assertEquals(emptyList(), state.drawnElements("p"))
    }

    @Test
    fun outlinesRoundTripAndDamageReadsAsNull() {
        val o = InkOutline(30f, 10f, byteArrayOf(0, 1, 2, 3, 4), floatArrayOf(1f, 2f, 3f, 4f, 5f, 6f, 7f, 8f, 9f, 10f, 11f, 12f, 13f, 14f))
        val bytes = OutlineCodec.encode(o)
        val back = OutlineCodec.decode(bytes)!!
        assertContentEquals(o.verbs, back.verbs)
        assertContentEquals(o.coords, back.coords)
        assertNull(OutlineCodec.decode(bytes.copyOf(bytes.size - 3)))
        assertNull(OutlineCodec.decode(ByteArray(8)))
    }
}
