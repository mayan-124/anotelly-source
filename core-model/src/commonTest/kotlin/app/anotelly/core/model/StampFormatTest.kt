package app.anotelly.core.model

import app.anotelly.core.model.format.ByteReader
import app.anotelly.core.model.format.ManifestCodec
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
import kotlin.test.assertTrue

/** Stamp-brush stroke data (stroke extension 2) and format version 3. */
class StampFormatTest {
    private val spec = StampSpec(
        name = "My chalk", version = 3, seed = -0x1234_5678_9abc_def0L,
        params = mapOf(3 to 0.4f, 19 to 0.9f, 999 to 1.5f),
        frame = Affine(1.5f, 0.2f, -0.2f, 1.5f, 12f, -7f),
        start = StampStart(0xFFFF_FFFF_FFFFL, 0.75f, 412f, 0.6f, -0.8f, 98.5f),
    )

    private fun stamped(random: Random, s: StampSpec = spec) =
        TestData.stroke(random, brushId = BrushIds.STAMP_CHALK).let { it.copy(brush = it.brush.copy(stamp = s)) }

    @Test
    fun stampStrokesRoundTripInBlobsAndTheLog() {
        val random = Random(3)
        val strokes = listOf(stamped(random), stamped(random, StampSpec("Pencil", seed = 5)), TestData.stroke(random))
        val bytes = StrokeCodec.encode(strokes)
        val back = StrokeCodec.decode(bytes)
        assertFalse(back.damaged)
        assertEquals(strokes, back.strokes)
        assertContentEquals(bytes, StrokeCodec.encode(back.strokes))
        val entry = OpLogEntry("dev", 1, 2, Operation.AddStroke("p", strokes[0]))
        assertEquals(entry, OpLogCodec.decodeEntry(OpLogCodec.encodeEntry(entry)))
    }

    @Test
    fun badValuesAreDroppedNotTheStroke() {
        val bad = spec.copy(frame = Affine(Float.NaN, 0f, 0f, 1f, 0f, 0f), start = StampStart(1, -1f, 0f, 1f, 0f, 0f), params = mapOf(3 to Float.NaN))
        val back = StrokeCodec.decodeStamp(ByteReader(StrokeCodec.encodeStamp(bad)))
        assertEquals(Affine.Identity, back.frame)
        assertNull(back.start)
        assertTrue(back.params.isEmpty())
        // A cut-short extension loses the preset data but the stroke still loads.
        val s = stamped(Random(4))
        val body = StrokeCodec.encodeStroke(s)
        val ext = StrokeCodec.encodeStamp(spec)
        val damaged = body.copyOf(body.size - ext.size + 3).also { it[body.size - ext.size - 1] = 3 }
        val r = StrokeCodec.decodeStroke(ByteReader(damaged))
        assertEquals(s.points, r.points)
        assertNull(r.brush.stamp)
    }

    @Test
    fun laterFieldsInTheExtensionAreIgnored() {
        val ext = StrokeCodec.encodeStamp(spec) + byteArrayOf(1, 2, 3, 4)
        assertEquals(spec, StrokeCodec.decodeStamp(ByteReader(ext)))
    }

    @Test
    fun onlyNotebooksWithStampStrokesAreVersionThree() {
        val state = NotebookState(TestData.meta())
        state.apply(Operation.AddPage(PageInfo("p", Template.Blank, 595f, 842f), 0))
        state.apply(Operation.AddStroke("p", TestData.stroke(Random(1))))
        assertEquals(2, NoteFormat.versionFor(state))
        val manifest = ManifestCodec.encode(state.meta, state.pages, formatVersion = NoteFormat.versionFor(state))
        assertTrue(manifest.contains("\"formatVersion\": 2"))
        state.apply(Operation.AddStroke("p", stamped(Random(2))))
        assertEquals(3, NoteFormat.versionFor(state))
        val m3 = ManifestCodec.encode(state.meta, state.pages, formatVersion = NoteFormat.versionFor(state))
        assertTrue(m3.contains("\"formatVersion\": 3"))
        // A version 2 reader refuses it; this reader reads both.
        ManifestCodec.decode(m3)
        ManifestCodec.decode(manifest)
        kotlin.test.assertFailsWith<app.anotelly.core.model.format.UnsupportedFormatVersionException> { ManifestCodec.decode(m3, currentVersion = 2) }
    }

    @Test
    fun movingAStampStrokeMovesItsFrame() {
        val s = stamped(Random(5), StampSpec("Chalk", seed = 9))
        val t = Affine.rotate(0.4f, 10f, 20f).after(Affine.scale(2f, 0f, 0f))
        val moved = s.transformed(t, "new")
        val f = moved.brush.stamp!!.frame
        // The frame maps the moved stroke's points back to where they were drawn.
        for (i in 0 until s.points.size step 17) {
            assertEquals(s.points.x(i), f.mapX(moved.points.x(i), moved.points.y(i)), 0.02f)
            assertEquals(s.points.y(i), f.mapY(moved.points.x(i), moved.points.y(i)), 0.02f)
        }
        assertEquals(9L, moved.brush.stamp!!.seed)
        assertEquals(0.5f, f.scaleFactor, 1e-4f)
    }

    @Test
    fun affineInverseUndoes() {
        val t = Affine.rotate(1.1f, 3f, 4f).after(Affine.scale(0.7f, 50f, 60f)).after(Affine.translate(5f, -9f))
        val i = t.inverse()
        assertEquals(10f, i.mapX(t.mapX(10f, 20f), t.mapY(10f, 20f)), 1e-3f)
        assertEquals(20f, i.mapY(t.mapX(10f, 20f), t.mapY(10f, 20f)), 1e-3f)
    }

    @Test
    fun polygonSplitRecordsWhereEachRunStarts() {
        val b = StrokePoints.Builder()
        for (i in 0..10) b.add(i * 10f, 0f, 0.5f, 0f, 0f, i * 10)
        // A box over x 25..55 cuts the line twice.
        val poly = floatArrayOf(25f, -5f, 55f, -5f, 55f, 5f, 25f, 5f)
        val split = b.build().splitByPolygon(poly)
        assertEquals(0f, split.outsideStarts[0])
        assertEquals(5.5f, split.outsideStarts[1], 0.01f)
        assertEquals(2.5f, split.insideStarts.single(), 0.01f)
    }
}
