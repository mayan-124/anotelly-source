package app.anotelly.core.model

import app.anotelly.core.model.format.FormatException
import app.anotelly.core.model.format.ManifestCodec
import app.anotelly.core.model.format.StrokeCodec
import app.anotelly.core.model.oplog.OpLogCodec
import app.anotelly.core.model.oplog.OpLogEntry
import app.anotelly.core.model.oplog.Operation
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CorruptionRecoveryTest {
    private val random = Random(7)
    private val strokes = List(10) { TestData.stroke(random, points = 40) }

    /** Byte offset of the first byte of record [index]'s body in an encoded blob. */
    private fun recordBodyOffset(bytes: ByteArray, index: Int): Int {
        // header: magic(4) + version(1) + flags(1) + count varint(1 for < 128 records)
        var pos = 7
        repeat(index) {
            val (len, n) = readVarint(bytes, pos)
            pos += n + len + 4
        }
        return pos + readVarint(bytes, pos).second
    }

    private fun readVarint(b: ByteArray, at: Int): Pair<Int, Int> {
        var v = 0; var shift = 0; var i = at
        while (true) {
            val x = b[i++].toInt() and 0xFF
            v = v or ((x and 0x7F) shl shift)
            if (x and 0x80 == 0) return v to (i - at)
            shift += 7
        }
    }

    @Test
    fun flippedByteInOneStrokeSkipsOnlyThatStroke() {
        val bytes = StrokeCodec.encode(strokes)
        val at = recordBodyOffset(bytes, 3) + 10
        bytes[at] = (bytes[at].toInt() xor 0x5A).toByte()
        val r = StrokeCodec.decode(bytes)
        assertTrue(r.damaged)
        assertEquals(1, r.skippedRecords)
        assertEquals(strokes - strokes[3], r.strokes)
    }

    @Test
    fun truncatedBlobKeepsCompleteStrokes() {
        val bytes = StrokeCodec.encode(strokes)
        val cut = bytes.copyOf(recordBodyOffset(bytes, 6) + 5)
        val r = StrokeCodec.decode(cut)
        assertTrue(r.damaged)
        assertEquals(strokes.take(6), r.strokes)
    }

    @Test
    fun garbageBlobLoadsAsEmptyAndDamaged() {
        val r = StrokeCodec.decode(byteArrayOf(1, 2, 3))
        assertTrue(r.damaged)
        assertTrue(r.strokes.isEmpty())
        assertTrue(StrokeCodec.decode(ByteArray(0)).damaged)
    }

    @Test
    fun opLogCutMidFrameDropsOnlyTheLastEntry() {
        val entries = strokes.mapIndexed { i, s -> OpLogEntry("d", i + 1L, 1000L + i, Operation.AddStroke("p", s)) }
        val bytes = OpLogCodec.encodeLog(entries)
        // Simulates a force-close while the last entry was being written.
        val cut = bytes.copyOf(bytes.size - 7)
        val r = OpLogCodec.decodeLog(cut)
        assertTrue(r.damaged)
        assertEquals(entries.dropLast(1), r.entries)
    }

    @Test
    fun opLogFrameWithBadCrcIsSkipped() {
        val entries = strokes.take(3).mapIndexed { i, s -> OpLogEntry("d", i + 1L, 1000L + i, Operation.AddStroke("p", s)) }
        val frames = entries.map { OpLogCodec.encodeFrame(it) }
        val damaged = frames[1].copyOf().also { it[it.size / 2] = (it[it.size / 2].toInt() xor 1).toByte() }
        assertNull(OpLogCodec.decodeFrame(damaged))
        val log = OpLogCodec.encodeLog(emptyList()) + frames[0] + damaged + frames[2]
        val r = OpLogCodec.decodeLog(log)
        assertTrue(r.damaged)
        assertEquals(listOf(entries[0], entries[2]), r.entries)
    }

    @Test
    fun damagedManifestThrowsFormatException() {
        assertFailsWith<FormatException> { ManifestCodec.decode("{not json") }
        assertFailsWith<FormatException> { ManifestCodec.decode("""{"id":"x"}""") }
        assertFailsWith<FormatException> { ManifestCodec.decode("""{"formatVersion":1,"id":"x"}""") }
    }
}
