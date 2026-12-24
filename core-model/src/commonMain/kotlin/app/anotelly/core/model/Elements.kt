package app.anotelly.core.model

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlin.math.atan2

/** Kinds of page element. Unknown kinds (from newer files) are kept but not drawn. */
enum class ElementKind(val id: String, val recolorable: Boolean) {
    /** Active Recall tape: an opaque strip that can be lifted to reveal what is under it. */
    Tape("tape", true),
    /** A hidden area: covered while recall mode is on. */
    Mask("mask", false),
    Text("text", true),
    Image("image", false),
    Sticker("sticker", true),
    /** Handwriting typeset in a font; the original strokes stay on the page, hidden under it. */
    InkText("inktext", true),
    /** A drawn shape (line, arrow, rectangle, ellipse, polygon, star): stays editable. */
    Shape("shape", true),
    /** A named marker on a page ([PageElement.text] is its title); not drawn on the page. */
    Bookmark("bookmark", false),
    /** A table ([TableData] in [PageElement.text]); drawn through [DrawnElement]. Older apps keep it and do not draw it. */
    Table("table", true),
    /** A graph of functions ([GraphData] in [PageElement.text]). */
    Graph("graph", false),
    /** Handwriting that is a heading ([InkHeadings]); not drawn. */
    InkHeading("inkheading", false),
    Unknown("", false);

    companion object {
        fun fromId(id: String) = entries.firstOrNull { it.id == id && it != Unknown } ?: Unknown
    }
}

/** The font of an inktext element. */
@Serializable
data class InkFont(val family: String, val style: String)

/** Layout of an inktext element: [baseline] is measured down from the box top, at the box's first size. */
@Serializable
data class InkLayout(val baseline: Float = 0f, val stretch: Float = 1f)

/**
 * Something placed on a page that is not ink. Box [x], [y], [w], [h] in page units (before
 * [rotation], in radians, about the box centre). Fields a kind does not use stay at defaults.
 * [kind] is the raw id so an unknown kind survives a re-save.
 */
@Serializable
data class PageElement(
    val id: String,
    val kind: String,
    val x: Float,
    val y: Float,
    val w: Float,
    val h: Float,
    val rotation: Float = 0f,
    /** ARGB: tape colour, text colour, sticker tint. */
    val color: Int = 0,
    /** Text box content. */
    val text: String? = null,
    /** Text size in page units. */
    val fontSize: Float? = null,
    /** Image: the notebook asset holding the picture. */
    val assetId: String? = null,
    /** Sticker: which built-in sticker. */
    val name: String? = null,
    /** Inktext: the strokes this element stands for (hidden while it is drawn). */
    val strokeIds: List<String>? = null,
    /** Inktext: the asset holding the glyph outlines ([app.anotelly.core.model.format.OutlineCodec]). */
    val outlineAsset: String? = null,
    /** Inktext: the font the outlines were made with. */
    val font: InkFont? = null,
    /** Inktext: how the word was laid out, in box units at creation. */
    val layout: InkLayout? = null,
    /** Inktext: recognition language tag. */
    val lang: String? = null,
    /** Inktext: the engine's other readings, for "Edit text". */
    val alternates: List<String>? = null,
    /** Inktext: version of these fields. */
    val textVersion: Int? = null,
    /** Shape: the [ShapeType] id. */
    val shape: String? = null,
    /** Shape and text box: ARGB fill behind it; null or 0 for none. */
    val fill: Int? = null,
    /** Shape: outline width in page units. */
    val strokeW: Float? = null,
    /** Shape: "dashed" or "dotted"; null for solid. */
    val dash: String? = null,
    /** Shape corner radius as a fraction of the shorter side (rounded rectangle). */
    val corner: Float? = null,
    /** Mirrored left to right / top to bottom (shapes, images, stickers). */
    val flipX: Boolean? = null,
    val flipY: Boolean? = null,
    /** Text box: bold, italic, underlined. */
    val bold: Boolean? = null,
    val italic: Boolean? = null,
    val underline: Boolean? = null,
    /** Text box: "start" (default), "center" or "end". */
    val align: String? = null,
    /** Text box: a list style for every paragraph: "bullet", "dash" or "number". */
    val list: String? = null,
    /** Text box font family: "sans" (default), "serif", "mono" or "hand". */
    val family: String? = null,
    /** Text box line spacing as a multiple of the normal one. */
    val lineGap: Float? = null,
    val sourceAssetId: String? = null,
    val edit: PictureEdit? = null,
    val locked: Boolean? = null,
    val alt: String? = null,
    /** Group id: members of one group select, move and arrange together (format minor 2). */
    val group: String? = null,
    /** True: drawn in front of the ink instead of under it (format minor 2). */
    val over: Boolean? = null,
    /** Text box: 1 (title) to 3 (subheading) puts it in the notebook's outline (format minor 3). */
    val heading: Int? = null,
    /** Where a tap on the element's link badge goes ([PageLink], format minor 3). */
    val link: String? = null,
    /** Text box: words with a look or link of their own ([TextSpans], format minor 5). */
    val spans: List<TextSpan>? = null,
) {
    val type: ElementKind get() = ElementKind.fromId(kind)
    val bounds: Rect get() = Rect(x, y, x + w, y + h)
    val centerX get() = x + w / 2
    val centerY get() = y + h / 2

    /**
     * Moved, scaled and turned by [t]: the centre follows [t], the size scales, the angle adds.
     * A mirroring [t] (negative determinant) flips the element: a shape, picture or sticker is
     * mirrored in place; a text box only moves (mirrored writing is not readable) and turns.
     */
    fun transformed(t: Affine): PageElement {
        val cx = t.mapX(centerX, centerY)
        val cy = t.mapY(centerX, centerY)
        val s = t.scaleFactor
        val nw = w * s
        val nh = h * s
        val mirrored = t.a * t.d - t.b * t.c < 0f
        val size = fontSize?.let { it * s }
        if (!mirrored) {
            return copy(x = cx - nw / 2, y = cy - nh / 2, w = nw, h = nh, rotation = rotation + atan2(t.b, t.a), fontSize = size, strokeW = strokeW?.let { it * s })
        }
        // M = s·Rot(phi)·diag(-1, 1): the box turns by phi - rotation and is mirrored left-right.
        val phi = atan2(-t.b, -t.a)
        val textual = type == ElementKind.Text || type == ElementKind.InkText
        return copy(
            x = cx - nw / 2, y = cy - nh / 2, w = nw, h = nh,
            rotation = if (textual) rotation else phi - rotation,
            fontSize = size, strokeW = strokeW?.let { it * s },
            flipX = if (textual) flipX else if (flipX == true) null else true,
        )
    }

    /** Whether page point ([px], [py]) is inside the (rotated) box. */
    fun contains(px: Float, py: Float): Boolean {
        val c = kotlin.math.cos(-rotation)
        val sn = kotlin.math.sin(-rotation)
        val dx = px - centerX
        val dy = py - centerY
        val lx = dx * c - dy * sn
        val ly = dx * sn + dy * c
        return kotlin.math.abs(lx) <= w / 2 && kotlin.math.abs(ly) <= h / 2
    }

    companion object {
        private val json = Json { ignoreUnknownKeys = true; encodeDefaults = false; explicitNulls = false }
        fun encode(e: PageElement): String = json.encodeToString(serializer(), e)
        fun decode(text: String): PageElement = json.decodeFromString(serializer(), text)
    }
}
