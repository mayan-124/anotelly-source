package app.anotelly.core.ui

import app.anotelly.core.model.BrushIds
import app.anotelly.core.model.ElementKind
import app.anotelly.core.model.PageElement
import app.anotelly.core.model.Stroke

/** The loop the Lasso tool draws. */
enum class SelectShape(val label: String) { Freeform("Freeform"), Rectangle("Rectangle") }

/** What a new selection may pick. Everything means no filter. */
enum class SelectKind(val label: String) {
    Everything("Everything"), Ink("Ink"), Highlighter("Highlighter"), Text("Text"), Pictures("Pictures"), Shapes("Shapes"), Stickers("Stickers")
}

/** The paper behind a selection turned into a picture. */
enum class PictureBackground(val label: String) { Transparent("Transparent"), White("White"), Paper("Page paper") }

/**
 * Saved choices of the selection tools: selector shape, type chips, the rectangle option, snapping,
 * the picture options and the Windows Ctrl+Alt shortcuts switch.
 */
data class SelectPrefs(
    val shape: SelectShape = SelectShape.Freeform,
    val kinds: Set<SelectKind> = setOf(SelectKind.Everything),
    /** Rectangle: pick whole strokes the box touches instead of cutting them at its edge. */
    val rectWhole: Boolean = false,
    /** Snap elements (and groups of elements) while moving. */
    val snapElements: Boolean = true,
    /** Snap loose ink (and groups containing ink) while moving. */
    val snapInk: Boolean = false,
    val pictureBackground: PictureBackground = PictureBackground.Transparent,
    /** 1, 2 or 3 times the page's units. */
    val pictureScale: Int = 2,
    val picturePdf: Boolean = false,
    val ctrlAltKeys: Boolean = true,
) {
    val filtered get() = SelectKind.Everything !in kinds

    fun allows(s: Stroke): Boolean =
        !filtered || (if (s.brush.brushId == BrushIds.HIGHLIGHTER) SelectKind.Highlighter else SelectKind.Ink) in kinds

    fun allows(e: PageElement): Boolean {
        if (!filtered) return true
        val k = when (e.type) {
            ElementKind.Text, ElementKind.InkText -> SelectKind.Text
            ElementKind.Image -> SelectKind.Pictures
            ElementKind.Shape -> SelectKind.Shapes
            ElementKind.Sticker -> SelectKind.Stickers
            else -> return false
        }
        return k in kinds
    }

    /** [kind] switched on or off. Everything excludes the others; no chip left means Everything. */
    fun toggled(kind: SelectKind): SelectPrefs {
        val next = when {
            kind == SelectKind.Everything -> setOf(SelectKind.Everything)
            kind in kinds -> kinds - kind
            else -> kinds - SelectKind.Everything + kind
        }
        return copy(kinds = next.ifEmpty { setOf(SelectKind.Everything) })
    }

    fun encode(): String = listOf(
        "shape=${shape.name}", "kinds=${kinds.joinToString(",") { it.name }}", "whole=$rectWhole", "snapEl=$snapElements", "snapInk=$snapInk",
        "bg=${pictureBackground.name}", "scale=$pictureScale", "pdf=$picturePdf", "ctrlAlt=$ctrlAltKeys",
    ).joinToString(";")

    companion object {
        fun decode(text: String?): SelectPrefs {
            if (text.isNullOrBlank()) return SelectPrefs()
            val m = text.split(';').mapNotNull { p -> p.indexOf('=').takeIf { it > 0 }?.let { p.substring(0, it) to p.substring(it + 1) } }.toMap()
            val d = SelectPrefs()
            val kinds = m["kinds"]?.split(',')?.mapNotNull { n -> SelectKind.entries.firstOrNull { it.name == n } }?.toSet()?.takeIf { it.isNotEmpty() } ?: d.kinds
            return SelectPrefs(
                shape = SelectShape.entries.firstOrNull { it.name == m["shape"] } ?: d.shape,
                kinds = kinds,
                rectWhole = m["whole"]?.toBooleanStrictOrNull() ?: d.rectWhole,
                snapElements = m["snapEl"]?.toBooleanStrictOrNull() ?: d.snapElements,
                snapInk = m["snapInk"]?.toBooleanStrictOrNull() ?: d.snapInk,
                pictureBackground = PictureBackground.entries.firstOrNull { it.name == m["bg"] } ?: d.pictureBackground,
                pictureScale = (m["scale"]?.toIntOrNull() ?: d.pictureScale).coerceIn(1, 3),
                picturePdf = m["pdf"]?.toBooleanStrictOrNull() ?: d.picturePdf,
                ctrlAltKeys = m["ctrlAlt"]?.toBooleanStrictOrNull() ?: d.ctrlAltKeys,
            )
        }
    }
}
