package app.anotelly.core.model

/** How a notebook's cover is decorated on the shelf. The ids are stored; the drawing is the app's. An older app shows its default for a style it does not know. */
enum class CoverStyle(val id: String, val label: String) {
    Hills("hills", "Hills"), Arches("arches", "Arches"), Leaves("leaves", "Leaves"), Orbit("orbit", "Orbit"),
    Cloth("cloth", "First page"), Band("band", "Band"), Label("label", "Label"),
    Dots("dots", "Dots"), Stripes("stripes", "Stripes"), Plain("plain", "Plain"),
}

/** The cover a user chose: a style and a cloth colour (0xRRGGBB). Stored as "style:RRGGBB" in the notebook. */
data class CoverLook(val style: CoverStyle, val rgb: Int) {
    fun encode(): String = style.id + ":" + (rgb and 0xFFFFFF).toString(16).padStart(6, '0').uppercase()

    companion object {
        /** Null for no choice and for anything this version cannot read, which is then shown as the default cover. */
        fun decode(text: String?): CoverLook? {
            val parts = text?.split(':') ?: return null
            if (parts.size != 2 || parts[1].length != 6) return null
            val style = CoverStyle.entries.firstOrNull { it.id == parts[0] } ?: return null
            return CoverLook(style, parts[1].toIntOrNull(16) ?: return null)
        }
    }
}
