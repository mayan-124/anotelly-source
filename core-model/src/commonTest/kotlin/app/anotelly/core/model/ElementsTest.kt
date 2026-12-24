package app.anotelly.core.model

import app.anotelly.core.model.format.ManifestCodec
import app.anotelly.core.model.oplog.Inverses
import app.anotelly.core.model.oplog.OpLogCodec
import app.anotelly.core.model.oplog.OpLogEntry
import app.anotelly.core.model.oplog.Operation
import kotlin.math.PI
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ElementsTest {
    private val tape = PageElement("t1", ElementKind.Tape.id, 10f, 20f, 100f, 18f, color = 0xFFFFC107.toInt())
    private val text = PageElement("x1", ElementKind.Text.id, 50f, 60f, 200f, 40f, color = -16777216, text = "Hello\n\"world\"", fontSize = 14f)

    private fun state(): NotebookState = NotebookState(TestData.meta()).also {
        it.apply(Operation.AddPage(PageInfo("p", Template.Blank, 595f, 842f), 0))
    }

    @Test
    fun putReplaceRemoveAndInverses() {
        val s = state()
        assertTrue(s.apply(Operation.PutElement("p", tape)))
        assertFalse(s.apply(Operation.PutElement("p", tape)), "same element again changes nothing")
        assertFalse(s.apply(Operation.PutElement("missing", tape)))
        val moved = tape.copy(x = 30f)
        val undoMove = Inverses.of(s, Operation.PutElement("p", moved))
        assertTrue(s.apply(Operation.PutElement("p", moved)))
        assertEquals(listOf(moved), s.elements("p"))
        undoMove.forEach { s.apply(it) }
        assertEquals(listOf(tape), s.elements("p"))

        val undoAdd = Inverses.of(s, Operation.PutElement("p", text))
        s.apply(Operation.PutElement("p", text))
        undoAdd.forEach { s.apply(it) }
        assertNull(s.element("p", "x1"))

        val undoRemove = Inverses.of(s, Operation.RemoveElement("p", "t1"))
        assertTrue(s.apply(Operation.RemoveElement("p", "t1")))
        undoRemove.forEach { s.apply(it) }
        assertEquals(listOf(tape), s.elements("p"))
    }

    @Test
    fun deletingAPageAndUndoingItBringsElementsBack() {
        val s = state()
        s.apply(Operation.PutElement("p", tape))
        s.apply(Operation.AddPage(PageInfo("q", Template.Blank, 595f, 842f), 1))
        val undo = Inverses.of(s, Operation.DeletePage("p"))
        s.apply(Operation.DeletePage("p"))
        assertEquals(emptyList(), s.elements("p"))
        undo.forEach { s.apply(it) }
        assertEquals(listOf(tape), s.elements("p"))
    }

    @Test
    fun opsAndManifestRoundTrip() {
        val ops = listOf(Operation.PutElement("p", text), Operation.RemoveElement("p", "t1"))
        for (op in ops) {
            val e = OpLogEntry("dev", 1, 2, op)
            assertEquals(e, OpLogCodec.decodeFrame(OpLogCodec.encodeFrame(e)))
        }
        val s = state()
        s.apply(Operation.PutElement("p", tape))
        s.apply(Operation.PutElement("p", text))
        val m = ManifestCodec.decode(ManifestCodec.encode(s.meta, s.pages, s::elements))
        assertEquals(listOf(tape, text), m.elements["p"])
    }

    @Test
    fun unknownKindsSurviveAndTransformsKeepTheCentre() {
        val future = PageElement("f", "hologram", 0f, 0f, 10f, 10f)
        assertEquals(ElementKind.Unknown, future.type)
        assertEquals(future, PageElement.decode(PageElement.encode(future)))
        // Fields this reader does not know are ignored.
        assertEquals(tape, PageElement.decode(PageElement.encode(tape).dropLast(1) + ",\"glow\":true}"))

        val t = tape.transformed(Affine.rotate((PI / 2).toFloat(), tape.centerX, tape.centerY))
        assertEquals(tape.centerX, t.centerX, 1e-3f)
        assertEquals((PI / 2).toFloat(), t.rotation, 1e-5f)
        assertTrue(t.contains(tape.centerX, tape.centerY + 40f)) // turned upright: 100 tall now
        assertFalse(t.contains(tape.centerX + 40f, tape.centerY))
        val big = text.transformed(Affine.scale(2f, 0f, 0f))
        assertEquals(28f, big.fontSize!!, 1e-4f)
        assertEquals(400f, big.w, 1e-4f)
    }
}
