package app.anotelly.core.model.format

import app.anotelly.core.model.Affine
import app.anotelly.core.model.BrushSpec
import app.anotelly.core.model.BrushIds
import app.anotelly.core.model.HighlighterTip
import app.anotelly.core.model.InkSpec
import app.anotelly.core.model.StampSpec
import app.anotelly.core.model.StampStart
import app.anotelly.core.model.Stroke
import app.anotelly.core.model.StrokeFeel
import app.anotelly.core.model.StrokePoints

/**
 * Page stroke blob, version 1.
 *
 * ```
 * blob    := magic "ANSK" | blobVersion u8 | flags u8 | count varuint | record*count
 * record  := length varuint | body | crc32(body) int32 LE
 * body    := id str | brushId str | colorArgb int32 LE | baseWidth float32 LE
 *            | pointCount varuint | point*pointCount | extension*
 * point   := dx dy dPressure dTilt dAzimuth dTime   (each a zigzag varint delta from the
 *            previous point, starting from 0; values quantised as in [app.anotelly.core.model.Quantization])
 * extension := tag varuint | length varuint | bytes    (unknown tags are skipped)
 * ```
 *
 * Extension tags:
 * - 1, pen feel (batch C): sensitivity, curve, tilt, tip as float32 LE each (16 bytes). Written
 *   only when the feel is not the default. Readers that do not know it skip it.
 * - 2, stamp preset (brush engine): see [encodeStamp]. Written for every stroke that has a
 *   [StampSpec].
 * - 3, ink pen preset (pen types): see [encodeInk]. Written for every stroke that has an
 *   [InkSpec]. Readers that do not know it skip it and draw the stroke as a plain pen.
 * - 4, start time (handwriting to text): epoch ms of the pen-down, int64 LE. Written when known.
 *   Readers that do not know it skip it.
 * - 6, arrangement (selection batch): the group id, as a string. Readers that do not know it skip it.
 *
 * Each record has its own CRC, so a damaged record is skipped and the rest still load.
 */
object StrokeCodec {
    private val MAGIC = byteArrayOf('A'.code.toByte(), 'N'.code.toByte(), 'S'.code.toByte(), 'K'.code.toByte())
    const val BLOB_VERSION = 1
    private const val EXT_FEEL = 1
    private const val EXT_STAMP = 2
    private const val EXT_INK = 3
    private const val EXT_START = 4
    private const val EXT_HIGHLIGHTER_TIP = 5
    private const val EXT_GROUP = 6
    private const val STAMP_FRAME = 1
    private const val STAMP_START = 2

    class DecodeResult(
        val strokes: List<Stroke>,
        /** True when part of the blob could not be read (bad header, CRC or truncation). */
        val damaged: Boolean,
        val skippedRecords: Int,
    )

    fun encode(strokes: List<Stroke>): ByteArray {
        val w = ByteWriter(64 + strokes.sumOf { 32 + it.points.size * 8 })
        w.bytes(MAGIC)
        w.byte(BLOB_VERSION)
        w.byte(0) // flags, reserved
        w.varUInt(strokes.size)
        for (s in strokes) {
            val body = encodeStroke(s)
            w.varUInt(body.size)
            w.bytes(body)
            w.intLE(Crc32.of(body))
        }
        return w.toByteArray()
    }

    fun decode(bytes: ByteArray): DecodeResult {
        val r = ByteReader(bytes)
        val count: Int
        try {
            val magic = r.bytes(4)
            if (!magic.contentEquals(MAGIC)) return DecodeResult(emptyList(), damaged = true, skippedRecords = 0)
            val version = r.byte()
            if (version > BLOB_VERSION) throw UnsupportedFormatVersionException(version, BLOB_VERSION)
            r.byte() // flags
            count = r.varUInt()
        } catch (e: FormatException) {
            return DecodeResult(emptyList(), damaged = true, skippedRecords = 0)
        }
        val out = ArrayList<Stroke>(minOf(count, 4096))
        var damaged = false
        var skipped = 0
        for (i in 0 until count) {
            try {
                val len = r.varUInt()
                if (len + 4 > r.remaining) { damaged = true; skipped += count - i; break }
                val body = r.bytes(len)
                val crc = r.intLE()
                if (crc != Crc32.of(body)) { damaged = true; skipped++; continue }
                out += decodeStroke(ByteReader(body))
            } catch (e: FormatException) {
                damaged = true
                skipped += count - i
                break
            }
        }
        return DecodeResult(out, damaged, skipped)
    }

    /** One stroke body without framing; also embedded in operation log entries. */
    fun encodeStroke(s: Stroke): ByteArray {
        val p = s.points
        val w = ByteWriter(32 + p.size * 8)
        w.string(s.id)
        w.string(s.brush.brushId)
        w.intLE(s.brush.colorArgb)
        w.floatLE(s.brush.baseWidth)
        w.varUInt(p.size)
        var px = 0; var py = 0; var pp = 0; var pt = 0; var pa = 0; var ptime = 0
        for (i in 0 until p.size) {
            w.varSInt(p.rawX(i) - px); px = p.rawX(i)
            w.varSInt(p.rawY(i) - py); py = p.rawY(i)
            w.varSInt(p.rawP(i) - pp); pp = p.rawP(i)
            w.varSInt(p.rawTilt(i) - pt); pt = p.rawTilt(i)
            w.varSInt(p.rawAz(i) - pa); pa = p.rawAz(i)
            w.varSInt(p.timeMs(i) - ptime); ptime = p.timeMs(i)
        }
        val feel = s.brush.feel
        if (!feel.isDefault) {
            w.varUInt(EXT_FEEL)
            w.varUInt(16)
            w.floatLE(feel.sensitivity); w.floatLE(feel.curve); w.floatLE(feel.tilt); w.floatLE(feel.tip)
        }
        s.brush.stamp?.let { st ->
            val body = encodeStamp(st)
            w.varUInt(EXT_STAMP)
            w.varUInt(body.size)
            w.bytes(body)
        }
        s.brush.ink?.let { ink ->
            val body = encodeInk(ink)
            w.varUInt(EXT_INK)
            w.varUInt(body.size)
            w.bytes(body)
        }
        if (s.brush.brushId == BrushIds.HIGHLIGHTER && s.brush.highlighterTip != HighlighterTip.Round) {
            w.varUInt(EXT_HIGHLIGHTER_TIP)
            w.varUInt(1)
            w.varUInt(s.brush.highlighterTip.code)
        }
        s.group?.let { g ->
            val bytes = g.encodeToByteArray()
            w.varUInt(EXT_GROUP)
            w.varUInt(bytes.size + varLen(bytes.size))
            w.string(g)
        }
        if (s.startMs > 0L) {
            w.varUInt(EXT_START)
            w.varUInt(8)
            long(w, s.startMs)
        }
        return w.toByteArray()
    }

    /**
     * ```
     * ink := version varuint | paramCount varuint | (key varuint | value float32 LE) * paramCount
     *        | (later fields: ignored by this reader)
     * ```
     */
    fun encodeInk(ink: InkSpec): ByteArray {
        val w = ByteWriter(16)
        w.varUInt(ink.version.coerceAtLeast(1))
        val params = ink.params.filter { it.key >= 0 && it.value.isFinite() }.toSortedMap()
        w.varUInt(params.size)
        for ((k, v) in params) { w.varUInt(k); w.floatLE(v) }
        return w.toByteArray()
    }

    fun decodeInk(r: ByteReader): InkSpec {
        val version = r.varUInt().coerceAtLeast(1)
        val n = r.varUInt()
        if (n > r.remaining) throw FormatException("Ink parameter count $n exceeds data")
        val params = LinkedHashMap<Int, Float>()
        repeat(n) {
            val k = r.varUInt(); val v = r.floatLE()
            if (v.isFinite()) params[k] = v
        }
        return InkSpec(version, params)
    }

    fun decodeStroke(r: ByteReader): Stroke {
        val id = r.string()
        val brushId = r.string()
        val color = r.intLE()
        val width = r.floatLE()
        val n = r.varUInt()
        if (n > r.remaining) throw FormatException("Point count $n exceeds data")
        val b = StrokePoints.Builder(n)
        var x = 0; var y = 0; var p = 0; var t = 0; var a = 0; var time = 0
        for (i in 0 until n) {
            x += r.varSInt(); y += r.varSInt(); p += r.varSInt()
            t += r.varSInt(); a += r.varSInt(); time += r.varSInt()
            b.addRaw(x, y, p, t, a, time)
        }
        var feel = StrokeFeel.Default
        var stamp: StampSpec? = null
        var ink: InkSpec? = null
        var startMs = 0L
        var tip = HighlighterTip.Round
        var group: String? = null
        while (!r.atEnd) { // extensions: skip unknown tags
            val tag = r.varUInt()
            val len = r.varUInt()
            if (len > r.remaining) throw FormatException("Extension length $len exceeds data")
            if (tag == EXT_FEEL && len >= 16) {
                val e = ByteReader(r.bytes(len))
                feel = StrokeFeel(e.floatLE(), e.floatLE(), e.floatLE(), e.floatLE()).clamped()
            } else if (tag == EXT_STAMP) {
                // A damaged stamp extension loses only the preset data, not the stroke.
                stamp = try { decodeStamp(ByteReader(r.bytes(len))) } catch (e: FormatException) { null }
            } else if (tag == EXT_HIGHLIGHTER_TIP && len == 1 && brushId == BrushIds.HIGHLIGHTER) {
                val code = r.bytes(1)[0].toInt()
                tip = HighlighterTip.entries.find { it.code == code } ?: HighlighterTip.Round
            } else if (tag == EXT_START && len >= 8) {
                startMs = long(ByteReader(r.bytes(len))).coerceAtLeast(0L)
            } else if (tag == EXT_GROUP) {
                group = try { ByteReader(r.bytes(len)).string().takeIf { it.isNotEmpty() } } catch (e: FormatException) { null }
            } else if (tag == EXT_INK) {
                // A damaged ink extension loses only the preset data: the stroke draws with version 1.
                ink = try { decodeInk(ByteReader(r.bytes(len))) } catch (e: FormatException) { null }
            } else {
                r.skip(len)
            }
        }
        return Stroke(id, BrushSpec(brushId, color, width, feel, stamp, ink, tip), b.build(), startMs, group)
    }

    /**
     * ```
     * stamp := name str | version varuint | seed int64 LE (two int32 LE, low first) | flags u8
     *          | frame (6 × float32 LE: a b c d tx ty)                 if flags & 1
     *          | start (rng int64 LE, toNext speed dirX dirY travel float32 LE)  if flags & 2
     *          | paramCount varuint | (key varuint | value float32 LE) * paramCount
     *          | (later fields: ignored by this reader)
     * ```
     */
    fun encodeStamp(st: StampSpec): ByteArray {
        val w = ByteWriter(64)
        w.string(st.name)
        w.varUInt(st.version.coerceAtLeast(1))
        long(w, st.seed)
        val start = st.start
        w.byte((if (st.frame.isIdentity) 0 else STAMP_FRAME) or (if (start != null) STAMP_START else 0))
        if (!st.frame.isIdentity) with(st.frame) { w.floatLE(a); w.floatLE(b); w.floatLE(c); w.floatLE(d); w.floatLE(tx); w.floatLE(ty) }
        if (start != null) {
            long(w, start.rng)
            w.floatLE(start.toNext); w.floatLE(start.speed); w.floatLE(start.dirX); w.floatLE(start.dirY); w.floatLE(start.travel)
        }
        val params = st.params.filter { it.key >= 0 && it.value.isFinite() }.toSortedMap()
        w.varUInt(params.size)
        for ((k, v) in params) { w.varUInt(k); w.floatLE(v) }
        return w.toByteArray()
    }

    fun decodeStamp(r: ByteReader): StampSpec {
        val name = r.string()
        val version = r.varUInt().coerceAtLeast(1)
        val seed = long(r)
        val flags = r.byte()
        var frame = Affine.Identity
        if (flags and STAMP_FRAME != 0) {
            val f = Affine(r.floatLE(), r.floatLE(), r.floatLE(), r.floatLE(), r.floatLE(), r.floatLE())
            if (listOf(f.a, f.b, f.c, f.d, f.tx, f.ty).all { it.isFinite() } && f.a * f.d - f.b * f.c != 0f) frame = f
        }
        var start: StampStart? = null
        if (flags and STAMP_START != 0) {
            val s = StampStart(long(r), r.floatLE(), r.floatLE(), r.floatLE(), r.floatLE(), r.floatLE())
            if (listOf(s.toNext, s.speed, s.dirX, s.dirY, s.travel).all { it.isFinite() } && s.toNext >= 0f) start = s
        }
        val n = r.varUInt()
        if (n > r.remaining) throw FormatException("Stamp parameter count $n exceeds data")
        val params = LinkedHashMap<Int, Float>()
        repeat(n) {
            val k = r.varUInt(); val v = r.floatLE()
            if (v.isFinite()) params[k] = v
        }
        return StampSpec(name, version, seed, params, frame, start)
    }

    private fun varLen(n: Int): Int { var v = n; var c = 1; while (v >= 0x80) { v = v ushr 7; c++ }; return c }
    private fun long(w: ByteWriter, v: Long) { w.intLE(v.toInt()); w.intLE((v ushr 32).toInt()) }
    private fun long(r: ByteReader): Long { val lo = r.intLE().toLong() and 0xFFFFFFFFL; val hi = r.intLE().toLong(); return (hi shl 32) or lo }
}
