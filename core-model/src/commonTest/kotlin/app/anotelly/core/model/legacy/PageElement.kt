package app.anotelly.core.model.legacy
import app.anotelly.core.model.*
import kotlinx.serialization.Serializable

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
)
