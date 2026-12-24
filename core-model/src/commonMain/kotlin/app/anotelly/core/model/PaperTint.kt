package app.anotelly.core.model

/** Paper colours a page can have (docs/features/paper-and-decoration.md). A page stores the RGB value, so any colour can be read. */
enum class PaperTint(val label: String, val rgb: Int) {
    White("White", 0xFFFFFF), Cream("Cream", 0xFBF3DF), Yellow("Yellow", 0xFFF6BF), Mint("Mint", 0xE3F3E6), Sky("Sky", 0xE2EEF9),
    Rose("Rose", 0xFBE6EA), Grey("Grey", 0xE9E9EA), Slate("Slate", 0x2E3640), Black("Black", 0x121314);

    companion object {
        private fun part(rgb: Int, shift: Int) = (rgb shr shift) and 0xFF
        private fun light(rgb: Int) = (0.299f * part(rgb, 16) + 0.587f * part(rgb, 8) + 0.114f * part(rgb, 0)) / 255f

        /** Dark enough that dark ink is hard to read on it. */
        fun isDark(rgb: Int): Boolean = light(rgb) < 0.45f

        private fun mix(a: Int, b: Int, t: Float): Int {
            fun m(s: Int) = (part(a, s) + (part(b, s) - part(a, s)) * t).toInt().coerceIn(0, 255)
            return 0xFF000000.toInt() or (m(16) shl 16) or (m(8) shl 8) or m(0)
        }

        /** Colours (ARGB) that go with paper [rgb]: its ruled lines, dots and margin line. Blue-grey on light paper, pale on dark. */
        fun rule(rgb: Int): Int = if (isDark(rgb)) mix(rgb, 0xAFC2D8, 0.34f) else mix(rgb, 0x5F87B8, 0.32f)
        fun minorRule(rgb: Int): Int = mix(rgb, rule(rgb), 0.55f)
        fun dot(rgb: Int): Int = if (isDark(rgb)) mix(rgb, 0xD5DCE4, 0.42f) else mix(rgb, 0x4B5563, 0.38f)
        fun margin(rgb: Int): Int = mix(rgb, 0xE05A5A, if (isDark(rgb)) 0.5f else 0.45f)
        fun paper(rgb: Int): Int = 0xFF000000.toInt() or (rgb and 0xFFFFFF)
        /** The two sheets under the page, a little darker each. */
        fun under(rgb: Int, step: Int): Int = mix(rgb, 0x000000, 0.045f * step)
        fun named(rgb: Int?): PaperTint? = entries.firstOrNull { it.rgb == rgb }
    }
}
