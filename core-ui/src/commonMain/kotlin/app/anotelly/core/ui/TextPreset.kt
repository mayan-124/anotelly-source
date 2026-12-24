package app.anotelly.core.ui

import app.anotelly.core.model.PageElement

/** One-tap text styles. The first three are headings and appear in the outline (docs/features/links-and-outline.md 1). */
enum class TextPreset(val label: String, val size: Float, val bold: Boolean, val heading: Int) {
    Title("Title", 28f, true, 1), Heading("Heading", 20f, true, 2), Subheading("Subheading", 16f, true, 3), Body("Body", 14f, false, 0), Caption("Caption", 11f, false, 0);

    /** [e] in this style. Its colour, font, list and alignment stay. */
    fun on(e: PageElement): PageElement = app.anotelly.core.model.TextSpans.wholeBox(e, e.copy(fontSize = size, bold = bold.takeIf { it }, heading = heading.takeIf { it > 0 }))

    companion object {
        /** The style [e] has, or null when its size or weight was changed by hand. A changed heading is still that heading. */
        fun of(e: PageElement): TextPreset? = entries.firstOrNull { it.heading > 0 && it.heading == e.heading }
            ?: entries.firstOrNull { it.heading == 0 && e.heading == null && it.size == (e.fontSize ?: 14f) && it.bold == (e.bold == true) }
    }
}
