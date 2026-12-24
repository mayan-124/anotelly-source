package app.anotelly.core.ink

/** A named set of colours (docs/features/colour-picker.md). [own] ones can be changed. Colours are opaque ARGB. */
data class Palette(val id: String, val name: String, val colors: List<Int>, val own: Boolean = false) {
    /** As text that can be sent to someone: a name and hex values. */
    fun toText(): String = "$name: " + colors.joinToString(" ") { ColorGrid.toHex(it) }
}

object Palettes {
    const val MAX = 40
    const val MAX_COLORS = 24
    const val NAME = 40
    private fun p(id: String, name: String, vararg c: Int) = Palette(id, name, c.map { it or (0xFF shl 24) })

    val basic = Palette("basic", "Basic", BrushCatalog.colors)
    /** Ready sets. The first is what the app always had. */
    val ready = listOf(
        basic,
        p("lecture", "Lecture notes", 0x20242B, 0x2B59C3, 0xC2392F, 0x2F7D46, 0xB3641B, 0x6D4AA8, 0x0F7C86, 0x7A828E),
        p("soft", "Soft", 0x5E6472, 0x6E8FC9, 0xD98C8C, 0x82B08D, 0xDDA86B, 0xA58BC4, 0x74B3B8, 0xD9A3BE),
        p("earth", "Earth", 0x3B2F2A, 0x7A4E32, 0xA8643A, 0xC79A5B, 0x6B7343, 0x47593F, 0x8C3F32, 0x8B8378),
        p("sea", "Sea", 0x12263A, 0x1C4E80, 0x2F7FB8, 0x4FA9C9, 0x1E7F78, 0x57B29B, 0x7A8FB0, 0xD9A15B),
        p("evening", "Evening", 0x2A1F3D, 0x5A2E73, 0x96386B, 0xCB4B52, 0xE4763E, 0xEDA94A, 0x3E4F8A, 0x7C6F86),
        p("garden", "Garden", 0x24331F, 0x3E6B34, 0x6E9A3C, 0xB5A62B, 0xC9563C, 0xB43E78, 0x6A4C93, 0x3C7A89),
        // Differ in brightness too, so they stay apart for people who see red and green alike.
        p("apart", "Easy to tell apart", 0x111111, 0x0B5FA5, 0xE08A00, 0x00806A, 0xB8458C, 0x55AEE0, 0xC44A12, 0x8A8A8A),
        p("grey", "Greys", 0x111318, 0x2E323A, 0x4B515C, 0x6A717E, 0x8A919D, 0xA9AFB8, 0xC6CAD1, 0xE2E4E8),
    )

    fun cleanName(name: String): String = name.filter { it >= ' ' && it != '|' }.trim().take(NAME)
    fun cleanColors(list: List<Int>): List<Int> = list.map { it or (0xFF shl 24) }.distinct().take(MAX_COLORS)

    /** "id|name|RRGGBB,RRGGBB" on a line each. */
    fun encode(own: List<Palette>): String = own.joinToString("\n") { p -> "${p.id}|${p.name}|" + p.colors.joinToString(",") { (it and 0xFFFFFF).toString(16).padStart(6, '0') } }

    /** Reads [encode]'s text; what is damaged is left out. */
    fun decode(text: String?): List<Palette> = text.orEmpty().split('\n').mapNotNull { l ->
        val f = l.split('|'); if (f.size != 3 || f[0].isBlank() || ready.any { it.id == f[0] }) return@mapNotNull null
        val name = cleanName(f[1]).ifEmpty { return@mapNotNull null }
        Palette(f[0], name, cleanColors(f[2].split(',').mapNotNull { h -> h.takeIf { it.length == 6 }?.toIntOrNull(16) }), own = true)
    }.distinctBy { it.id }.take(MAX)

    private val hex = Regex("#?\\b([0-9A-Fa-f]{6})\\b")

    /** Colours found in any text, such as one from [Palette.toText] or a web page: a name before the first colour, and the colours. Null without any. */
    fun parse(text: String): Pair<String, List<Int>>? {
        val t = text.take(20_000); val found = hex.findAll(t).toList(); if (found.isEmpty()) return null
        val name = cleanName(t.substring(0, found[0].range.first).substringAfterLast('\n').trim().trimEnd(':', '-', '=').trim())
        return name to cleanColors(found.map { it.groupValues[1].toInt(16) })
    }
}
