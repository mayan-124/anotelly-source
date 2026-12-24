package app.anotelly.core.model.format

/** Thrown when bytes do not follow the format (bad magic, truncated data, bad varint). */
class FormatException(message: String) : Exception(message)

/** Thrown when a file was written by a newer format version than this reader knows. */
class UnsupportedFormatVersionException(val found: Int, val supported: Int) :
    Exception("Format version $found is newer than supported version $supported")

/** Growable little-endian byte buffer with LEB128 varints. */
class ByteWriter(initialCapacity: Int = 256) {
    private var buf = ByteArray(initialCapacity)
    var size = 0
        private set

    private fun ensure(extra: Int) {
        if (size + extra <= buf.size) return
        var c = buf.size * 2
        while (c < size + extra) c *= 2
        buf = buf.copyOf(c)
    }

    fun byte(v: Int) { ensure(1); buf[size++] = v.toByte() }

    fun bytes(b: ByteArray, from: Int = 0, to: Int = b.size) {
        ensure(to - from)
        b.copyInto(buf, size, from, to)
        size += to - from
    }

    fun varULong(value: Long) {
        var v = value
        while (v and 0x7FL.inv() != 0L) {
            byte(((v and 0x7F) or 0x80).toInt())
            v = v ushr 7
        }
        byte(v.toInt())
    }

    fun varUInt(v: Int) { require(v >= 0) { "negative varuint" }; varULong(v.toLong()) }
    fun varSInt(v: Int) = varULong(((v shl 1) xor (v shr 31)).toLong() and 0xFFFFFFFFL)

    fun intLE(v: Int) {
        ensure(4)
        buf[size++] = v.toByte(); buf[size++] = (v ushr 8).toByte()
        buf[size++] = (v ushr 16).toByte(); buf[size++] = (v ushr 24).toByte()
    }

    fun floatLE(v: Float) = intLE(v.toRawBits())

    fun string(s: String) {
        val b = s.encodeToByteArray()
        varUInt(b.size)
        bytes(b)
    }

    fun toByteArray(): ByteArray = buf.copyOf(size)
}

class ByteReader(private val buf: ByteArray, start: Int = 0, private val end: Int = buf.size) {
    var pos = start
        private set
    val remaining get() = end - pos
    val atEnd get() = pos >= end

    fun byte(): Int {
        if (pos >= end) throw FormatException("Unexpected end of data")
        return buf[pos++].toInt() and 0xFF
    }

    fun bytes(n: Int): ByteArray {
        if (n < 0 || n > remaining) throw FormatException("Length $n exceeds remaining $remaining")
        val out = buf.copyOfRange(pos, pos + n)
        pos += n
        return out
    }

    fun skip(n: Int) {
        if (n < 0 || n > remaining) throw FormatException("Skip $n exceeds remaining $remaining")
        pos += n
    }

    fun varULong(): Long {
        var result = 0L
        var shift = 0
        while (true) {
            if (shift >= 64) throw FormatException("Varint too long")
            val b = byte()
            result = result or ((b and 0x7F).toLong() shl shift)
            if (b and 0x80 == 0) return result
            shift += 7
        }
    }

    fun varUInt(): Int {
        val v = varULong()
        if (v < 0 || v > Int.MAX_VALUE) throw FormatException("Varint out of range: $v")
        return v.toInt()
    }

    fun varSInt(): Int {
        val v = varULong()
        if (v < 0 || v > 0xFFFFFFFFL) throw FormatException("Signed varint out of range")
        val n = v.toInt()
        return (n ushr 1) xor -(n and 1)
    }

    fun intLE(): Int {
        if (remaining < 4) throw FormatException("Unexpected end of data")
        val v = (buf[pos].toInt() and 0xFF) or ((buf[pos + 1].toInt() and 0xFF) shl 8) or
            ((buf[pos + 2].toInt() and 0xFF) shl 16) or ((buf[pos + 3].toInt() and 0xFF) shl 24)
        pos += 4
        return v
    }

    fun floatLE(): Float = Float.fromBits(intLE())

    fun string(): String = bytes(varUInt()).decodeToString(throwOnInvalidSequence = true)
}

/** Standard CRC-32 (IEEE 802.3), the same as java.util.zip.CRC32. */
object Crc32 {
    private val table = IntArray(256) { n ->
        var c = n
        repeat(8) { c = if (c and 1 != 0) (c ushr 1) xor 0xEDB88320.toInt() else c ushr 1 }
        c
    }

    fun of(b: ByteArray, from: Int = 0, to: Int = b.size): Int {
        var c = -1
        for (i in from until to) c = table[(c xor b[i].toInt()) and 0xFF] xor (c ushr 8)
        return c.inv()
    }
}
