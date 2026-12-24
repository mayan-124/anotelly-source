package app.anotelly.core.ink.recognition

/** Which characters a TrueType or OpenType font has, read from its `cmap` table. */
class FontCoverage(font: ByteArray) {
    private val ranges = ArrayList<IntRange>()

    init {
        fun u16(o: Int) = ((font[o].toInt() and 0xFF) shl 8) or (font[o + 1].toInt() and 0xFF)
        fun u32(o: Int) = (u16(o) shl 16) or u16(o + 2)
        val tables = u16(4)
        for (t in 0 until tables) {
            val rec = 12 + 16 * t
            if (u32(rec) != 0x636D6170) continue // "cmap"
            val cmap = u32(rec + 8)
            for (i in 0 until u16(cmap + 2)) {
                val sub = cmap + u32(cmap + 4 + 8 * i + 4)
                when (u16(sub)) {
                    4 -> {
                        val segs = u16(sub + 6) / 2
                        for (s in 0 until segs) {
                            val end = u16(sub + 14 + 2 * s)
                            val start = u16(sub + 16 + 2 * segs + 2 * s)
                            if (start <= end && start != 0xFFFF) ranges += start..end
                        }
                    }
                    12 -> for (g in 0 until u32(sub + 12)) ranges += u32(sub + 16 + 12 * g)..u32(sub + 20 + 12 * g)
                }
            }
        }
    }

    fun has(codePoint: Int) = ranges.any { codePoint in it }

    /** True when every character of [text] (surrogate pairs aside) is in the font. */
    fun canDisplay(text: String) = text.all { it.isWhitespace() || it.isSurrogate().not() && has(it.code) }
}
