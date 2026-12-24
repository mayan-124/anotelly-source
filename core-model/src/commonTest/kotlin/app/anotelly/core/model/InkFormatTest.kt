package app.anotelly.core.model

import app.anotelly.core.model.format.ByteWriter
import app.anotelly.core.model.format.NoteFormat
import app.anotelly.core.model.format.StrokeCodec
import app.anotelly.core.model.oplog.OpLogCodec
import app.anotelly.core.model.oplog.OpLogEntry
import app.anotelly.core.model.oplog.Operation
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull

/** Ink-pen stroke data (stroke extension 3, pen types). */
class InkFormatTest {
    private fun inked(random: Random, spec: InkSpec, id: String = BrushIds.INK_FOUNTAIN) =
        TestData.stroke(random, brushId = id).let { it.copy(brush = it.brush.copy(ink = spec)) }

    @Test
    fun inkStrokesRoundTripInBlobsAndTheLog() {
        val random = Random(5)
        val strokes = listOf(
            inked(random, InkSpec(1, mapOf(4 to 30f, 7 to 0f, 999 to 2.5f))),
            inked(random, InkSpec(), BrushIds.INK_BALLPOINT),
            TestData.stroke(random),
        )
        val bytes = StrokeCodec.encode(strokes)
        val back = StrokeCodec.decode(bytes)
        assertFalse(back.damaged)
        assertEquals(strokes, back.strokes)
        assertContentEquals(bytes, StrokeCodec.encode(back.strokes))
        val entry = OpLogEntry("dev", 1, 2, Operation.AddStroke("p", strokes[0]))
        assertEquals(entry, OpLogCodec.decodeEntry(OpLogCodec.encodeEntry(entry)))
    }

    @Test
    fun inkStrokesDoNotChangeTheFormatVersion() {
        // Ink pens draw as a plain pen in older readers; the notebook stays readable by them.
        assertEquals(NoteFormat.BASE_VERSION, NoteFormat.versionFor(hasStampStrokes = false))
    }

    @Test
    fun aDamagedInkExtensionLosesOnlyTheInkData() {
        val s = inked(Random(1), InkSpec(2, mapOf(1 to 0.5f)))
        val good = StrokeCodec.encodeStroke(s)
        // Cut the ink body short: tag 3 claims a parameter that is not there.
        val head = StrokeCodec.encodeStroke(s.copy(brush = s.brush.copy(ink = null)))
        val w = ByteWriter(head.size + 8)
        w.bytes(head)
        w.varUInt(3); w.varUInt(2); w.varUInt(2); w.varUInt(5) // version 2, 5 params, no data
        val back = StrokeCodec.decodeStroke(app.anotelly.core.model.format.ByteReader(w.toByteArray()))
        assertNull(back.brush.ink)
        assertEquals(s.points, back.points)
        assertEquals(s.brush.brushId, back.brush.brushId)
        // The intact one keeps its version and values.
        assertEquals(s.brush.ink, StrokeCodec.decodeStroke(app.anotelly.core.model.format.ByteReader(good)).brush.ink)
    }

    @Test
    fun oldPenIdsMapToTheInkPens() {
        assertEquals(BrushIds.INK_PEN, BrushIds.current(BrushIds.PEN))
        assertEquals(BrushIds.INK_BALLPOINT, BrushIds.current(BrushIds.BALLPOINT))
        assertEquals(BrushIds.INK_FOUNTAIN, BrushIds.current(BrushIds.FOUNTAIN))
        assertEquals(BrushIds.PENCIL, BrushIds.current(BrushIds.PENCIL))
    }
}
