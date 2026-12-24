package app.anotelly.core.model

import app.anotelly.core.model.format.StrokeCodec
import app.anotelly.core.model.oplog.OpLogCodec
import app.anotelly.core.model.oplog.OpLogEntry
import app.anotelly.core.model.oplog.Operation
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Bug hunt round 1: random strokes round-trip, and damaged bytes never throw out of the decoders. */
class FuzzCodecTest {
    private fun randomStroke(r: Random): Stroke {
        val n = r.nextInt(0, 60)
        val b = StrokePoints.Builder(n)
        var t = 0
        for (i in 0 until n) {
            t += r.nextInt(0, 30)
            b.add(r.nextFloat() * 3000f - 500f, r.nextFloat() * 4000f - 500f, r.nextFloat(), r.nextFloat() * 1.5f, r.nextFloat() * 6f - 3f, t)
        }
        val id = if (r.nextInt(8) == 0) BrushIds.STAMP_PENCIL else if (r.nextInt(8) == 0) BrushIds.INK_PEN else BrushIds.PEN
        val stamp = if (BrushIds.isStamp(id)) StampSpec("p", 1, r.nextLong(), mapOf(1 to r.nextFloat()), Affine(1f, 0.2f, -0.2f, 1f, 5f, 6f), StampStart(r.nextLong(), 1f, 2f, 0.5f, 0.5f, 3f)) else null
        val ink = if (BrushIds.isInk(id)) InkSpec(2, mapOf(3 to 0.5f)) else null
        return Stroke(newId(r), BrushSpec(id, r.nextInt(), 0.1f + r.nextFloat() * 20f, StrokeFeel.Default, stamp, ink), b.build(), if (r.nextBoolean()) r.nextLong(1, 1L shl 40) else 0L)
    }

    @Test
    fun randomStrokesRoundTrip() {
        val r = Random(11)
        repeat(200) {
            val strokes = List(r.nextInt(0, 6)) { randomStroke(r) }
            val d = StrokeCodec.decode(StrokeCodec.encode(strokes))
            assertTrue(!d.damaged)
            assertEquals(strokes.size, d.strokes.size)
            for ((a, b) in strokes.zip(d.strokes)) {
                assertEquals(a.id, b.id); assertEquals(a.points.size, b.points.size); assertEquals(a.startMs, b.startMs)
                assertEquals(a.brush.stamp, b.brush.stamp); assertEquals(a.brush.ink, b.brush.ink)
            }
        }
    }

    @Test
    fun damagedBytesNeverThrow() {
        val r = Random(5)
        val strokes = List(5) { randomStroke(r) }
        val blob = StrokeCodec.encode(strokes)
        val log = OpLogCodec.encodeLog(strokes.mapIndexed { i, s -> OpLogEntry("d", i + 1L, 1L, Operation.AddStroke("p", s)) })
        repeat(3000) {
            for (src in listOf(blob, log)) {
                val c = src.copyOf()
                repeat(r.nextInt(1, 6)) { c[r.nextInt(c.size)] = r.nextInt().toByte() }
                val cut = if (r.nextInt(3) == 0) c.copyOf(r.nextInt(c.size)) else c
                try {
                    if (src === blob) StrokeCodec.decode(cut) else OpLogCodec.decodeLog(cut)
                } catch (e: app.anotelly.core.model.format.UnsupportedFormatVersionException) {
                    // a flipped version byte: reported as "newer file", by design
                }
            }
        }
    }
}
