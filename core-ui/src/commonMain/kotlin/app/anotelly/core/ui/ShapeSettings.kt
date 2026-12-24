package app.anotelly.core.ui

import app.anotelly.core.model.ShapeType

/** Parses "k=v;k=v" saved settings; unknown or broken parts are ignored. */
internal fun parseKeyValues(text: String?): Map<String, String> =
    text.orEmpty().split(';').mapNotNull { part ->
        val i = part.indexOf('=')
        if (i <= 0) null else part.substring(0, i) to part.substring(i + 1)
    }.toMap()

/** The Shape tool's saved settings. [fill] 0 means no fill. */
data class ShapeConfig(
    val type: ShapeType = ShapeType.Rectangle,
    val color: Int = 0xFF1E1E1E.toInt(),
    val width: Float = 3f,
    val fill: Int = 0,
    val dash: String? = null,
    /** Lines and arrows snap to multiples of [angleStep] degrees. */
    val snapAngle: Boolean = true,
    val angleStep: Float = 15f,
    val snapGrid: Boolean = false,
    val grid: Float = 20f,
    /** Edges and centres line up with other shapes and text on the page. */
    val snapObjects: Boolean = true,
    /** A shape you drag out as a box keeps equal sides (square, circle) while this is on. */
    val equalSides: Boolean = false,
    /** How strong a fill colour is chosen (alpha, 0..255). */
    val fillAlpha: Int = 0x66,
) {
    fun clamped() = copy(
        width = if (width.isFinite()) width.coerceIn(0.5f, 40f) else 3f,
        grid = if (grid.isFinite()) grid.coerceIn(4f, 200f) else 20f,
        angleStep = if (angleStep.isFinite()) angleStep.coerceIn(1f, 90f) else 15f,
        dash = dash?.takeIf { it == "dashed" || it == "dotted" },
        fillAlpha = fillAlpha.coerceIn(0x10, 0xFF),
    )

    fun encode() = "type=${type.id};color=${color.toUInt().toString(16)};width=$width;fill=${fill.toUInt().toString(16)};dash=${dash.orEmpty()};" +
        "sa=$snapAngle;step=$angleStep;sg=$snapGrid;grid=$grid;so=$snapObjects;eq=$equalSides;fa=${fillAlpha.toString(16)}"

    companion object {
        fun decode(text: String?): ShapeConfig {
            val m = parseKeyValues(text)
            val d = ShapeConfig()
            return ShapeConfig(
                type = ShapeType.entries.firstOrNull { it.id == m["type"] && it != ShapeType.Region } ?: d.type,
                color = m["color"]?.toLongOrNull(16)?.toInt() ?: d.color,
                width = m["width"]?.toFloatOrNull() ?: d.width,
                fill = m["fill"]?.toLongOrNull(16)?.toInt() ?: d.fill,
                dash = m["dash"]?.takeIf { it.isNotEmpty() },
                snapAngle = m["sa"]?.let { it == "true" } ?: d.snapAngle,
                angleStep = m["step"]?.toFloatOrNull() ?: d.angleStep,
                snapGrid = m["sg"]?.let { it == "true" } ?: d.snapGrid,
                grid = m["grid"]?.toFloatOrNull() ?: d.grid,
                snapObjects = m["so"]?.let { it == "true" } ?: d.snapObjects,
                equalSides = m["eq"]?.let { it == "true" } ?: d.equalSides,
                fillAlpha = m["fa"]?.toIntOrNull(16) ?: d.fillAlpha,
            ).clamped()
        }
    }
}

/** Size and colour of the next text box, and the sticker (with its colour) the Sticker tool places. */
data class InsertConfig(
    val textSize: Float = 14f,
    val textColor: Int = app.anotelly.core.ink.BrushCatalog.colors[0],
    val sticker: String = app.anotelly.core.model.Stickers.all[0].name,
    val stickerColor: Int = app.anotelly.core.model.Stickers.colors[0],
    /** Pattern id of the next tape, null for the paper look. */
    val tapePattern: String? = null,
) {
    fun clamped() = copy(
        textSize = if (textSize.isFinite()) textSize.coerceIn(6f, 72f) else 14f,
        sticker = app.anotelly.core.model.Stickers.get(sticker)?.name ?: app.anotelly.core.model.Stickers.all[0].name,
        tapePattern = tapePattern?.takeIf { id -> app.anotelly.core.model.TapePattern.entries.any { it.id == id } },
    )

    fun encode() = "size=$textSize;color=${textColor.toUInt().toString(16)};sticker=$sticker;tint=${stickerColor.toUInt().toString(16)};tape=${tapePattern.orEmpty()}"

    companion object {
        fun decode(text: String?): InsertConfig {
            val m = parseKeyValues(text)
            val d = InsertConfig()
            return InsertConfig(
                textSize = m["size"]?.toFloatOrNull() ?: d.textSize,
                textColor = m["color"]?.toLongOrNull(16)?.toInt() ?: d.textColor,
                sticker = m["sticker"] ?: d.sticker,
                stickerColor = m["tint"]?.toLongOrNull(16)?.toInt() ?: d.stickerColor,
                tapePattern = m["tape"]?.ifEmpty { null },
            ).clamped()
        }
    }
}

/** What new text boxes start with (the box's own style can be changed afterwards). */
data class TextStyleConfig(
    val family: String = "sans",
    val bold: Boolean = false,
    val italic: Boolean = false,
    val underline: Boolean = false,
    val align: String = "start",
    val list: String? = null,
    val lineGap: Float = 1f,
    /** ARGB fill behind new text boxes; 0 for none. */
    val fill: Int = 0,
    /** 0 for plain text, 1 to 3 for a heading that goes into the outline. */
    val heading: Int = 0,
) {
    fun clamped() = copy(
        heading = heading.coerceIn(0, 3),
        family = family.takeIf { it in TEXT_FAMILIES.map { f -> f.first } } ?: "sans",
        align = align.takeIf { it == "start" || it == "center" || it == "end" } ?: "start",
        list = list?.takeIf { it == "bullet" || it == "dash" || it == "number" || it == app.anotelly.core.model.Checklist.LIST },
        lineGap = if (lineGap.isFinite()) lineGap.coerceIn(0.8f, 3f) else 1f,
    )

    fun encode() = "fam=$family;b=$bold;i=$italic;u=$underline;al=$align;ls=${list.orEmpty()};gap=$lineGap;fill=${fill.toUInt().toString(16)};head=$heading"

    companion object {
        fun decode(text: String?): TextStyleConfig {
            val m = parseKeyValues(text)
            val d = TextStyleConfig()
            return TextStyleConfig(
                family = m["fam"] ?: d.family,
                bold = m["b"] == "true",
                italic = m["i"] == "true",
                underline = m["u"] == "true",
                align = m["al"] ?: d.align,
                list = m["ls"]?.takeIf { it.isNotEmpty() },
                lineGap = m["gap"]?.toFloatOrNull() ?: d.lineGap,
                fill = m["fill"]?.toLongOrNull(16)?.toInt() ?: d.fill,
                heading = m["head"]?.toIntOrNull() ?: 0,
            ).clamped()
        }
    }
}

/** Font families of text boxes: id and label. */
val TEXT_FAMILIES = listOf("sans" to "Sans", "serif" to "Serif", "mono" to "Mono", "hand" to "Hand")

/** How a new lasso loop combines with what is already selected. */
enum class LassoMode(val label: String) { Replace("New"), Add("Add"), Subtract("Remove") }
