package app.anotelly.core.model.format

/**
 * Glyph outlines of one inktext element, stored as a notebook asset so every device draws the
 * same shapes without the font.
 *
 * ```
 * outline := "ANOP" | version u8 (=1) | width f32 | height f32 | count varuint | command*
 * command := verb u8 (0 move, 1 line, 2 quadratic, 3 cubic, 4 close) | f32 * (2, 2, 4, 6, 0)
 * ```
 *
 * Coordinates are in box units: (0, 0) is the top-left of the element's box as created and
 * ([InkOutline.width], [InkOutline.height]) its bottom-right. Filled with the non-zero rule.
 */
class InkOutline(val width: Float, val height: Float, val verbs: ByteArray, val coords: FloatArray)

object OutlineCodec {
    const val MIME = "application/x-anotelly-outline"
    const val MOVE: Byte = 0
    const val LINE: Byte = 1
    const val QUAD: Byte = 2
    const val CUBIC: Byte = 3
    const val CLOSE: Byte = 4
    private val COORDS = intArrayOf(2, 2, 4, 6, 0)
    private val MAGIC = byteArrayOf('A'.code.toByte(), 'N'.code.toByte(), 'O'.code.toByte(), 'P'.code.toByte())

    fun encode(o: InkOutline): ByteArray {
        val w = ByteWriter(32 + o.verbs.size + o.coords.size * 4)
        w.bytes(MAGIC)
        w.byte(1)
        w.floatLE(o.width)
        w.floatLE(o.height)
        w.varUInt(o.verbs.size)
        var c = 0
        for (v in o.verbs) {
            w.byte(v.toInt())
            repeat(COORDS[v.toInt()]) { w.floatLE(o.coords[c++]) }
        }
        return w.toByteArray()
    }

    /** Null for anything damaged or from a newer writer: the caller then shows the ink. */
    fun decode(bytes: ByteArray): InkOutline? = try {
        val r = ByteReader(bytes)
        if (!r.bytes(4).contentEquals(MAGIC) || r.byte() != 1) null else {
            val width = r.floatLE()
            val height = r.floatLE()
            val n = r.varUInt()
            if (n > r.remaining || !(width > 0f) || !(height > 0f)) null else {
                val verbs = ByteArray(n)
                var coords = FloatArray(n * 4 + 8)
                var c = 0
                var ok = true
                for (i in 0 until n) {
                    val v = r.byte()
                    if (v !in 0..4) { ok = false; break }
                    verbs[i] = v.toByte()
                    if (c + 6 > coords.size) coords = coords.copyOf(coords.size * 2 + 6)
                    repeat(COORDS[v]) { coords[c++] = r.floatLE() }
                }
                if (ok) InkOutline(width, height, verbs, coords.copyOf(c)) else null
            }
        }
    } catch (e: FormatException) {
        null
    }
}

/** Receives an outline's path commands in page units. */
interface PathSink {
    fun move(x: Float, y: Float)
    fun line(x: Float, y: Float)
    fun quad(cx: Float, cy: Float, x: Float, y: Float)
    fun cubic(c1x: Float, c1y: Float, c2x: Float, c2y: Float, x: Float, y: Float)
    fun close()
}

/** Plays the outline into [sink], fitted to the box ([x], [y], [w], [h]). */
fun InkOutline.walk(x: Float, y: Float, w: Float, h: Float, sink: PathSink) {
    val sx = w / width
    val sy = h / height
    var c = 0
    fun px(k: Int) = x + coords[c + k] * sx
    fun py(k: Int) = y + coords[c + k] * sy
    for (v in verbs) {
        when (v) {
            OutlineCodec.MOVE -> { sink.move(px(0), py(1)); c += 2 }
            OutlineCodec.LINE -> { sink.line(px(0), py(1)); c += 2 }
            OutlineCodec.QUAD -> { sink.quad(px(0), py(1), px(2), py(3)); c += 4 }
            OutlineCodec.CUBIC -> { sink.cubic(px(0), py(1), px(2), py(3), px(4), py(5)); c += 6 }
            else -> sink.close()
        }
    }
}
