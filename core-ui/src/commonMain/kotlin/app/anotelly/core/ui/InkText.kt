package app.anotelly.core.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import app.anotelly.core.ink.recognition.FontCoverage
import app.anotelly.core.ink.recognition.FontMetrics
import app.anotelly.core.ink.recognition.LineReading
import app.anotelly.core.ink.recognition.Placement
import app.anotelly.core.ink.recognition.TextShape
import app.anotelly.core.ink.recognition.Typesetter
import app.anotelly.core.ink.recognition.TypesetOptions
import app.anotelly.core.model.Asset
import app.anotelly.core.model.ElementKind
import app.anotelly.core.model.InkFont
import app.anotelly.core.model.InkLayout
import app.anotelly.core.model.PageElement
import app.anotelly.core.model.Stroke
import app.anotelly.core.model.format.InkOutline
import app.anotelly.core.model.format.OutlineCodec
import app.anotelly.core.model.format.PathSink
import app.anotelly.core.model.format.walk
import app.anotelly.core.model.newId
import app.anotelly.core.model.oplog.Operation
import app.anotelly.core.model.oplog.HistoryKind

/** The outlines of [text] set at [size] with the font's origin at (0, 0), shaped by the platform. */
internal expect fun textPath(fontKey: String, font: ByteArray, text: String, size: Float): Path

/**
 * [path] as outline commands: an [OutlineCodec] verb and the x, y pairs it adds (not the point it
 * starts from).
 */
internal expect fun forEachSegment(path: Path, emit: (Byte, FloatArray) -> Unit)

internal expect fun resourceBytes(path: String): ByteArray

/** The bundled fonts, all under the SIL Open Font License (see LICENSES.md). The first three are Kalam, which also has Hindi letters. */
enum class BeautifyFont(val style: String, val family: String = "Kalam", private val file: String = "Kalam-$style", val label: String = family, val hand: Boolean = true) {
    Regular("Regular", label = "Kalam"), Light("Light", label = "Kalam Light"), Bold("Bold", label = "Kalam Bold"),
    PatrickHand("Regular", "Patrick Hand", "PatrickHand"), Caveat("Regular", "Caveat", "Caveat"), ArchitectsDaughter("Regular", "Architects Daughter", "ArchitectsDaughter", "Architect"),
    IndieFlower("Regular", "Indie Flower", "IndieFlower"), Handlee("Regular", "Handlee", "Handlee"), ComicNeue("Regular", "Comic Neue", "ComicNeue"),
    DancingScript("Regular", "Dancing Script", "DancingScript"), Sacramento("Regular", "Sacramento", "Sacramento"),
    Nunito("Regular", "Nunito", "Nunito", hand = false), Lora("Regular", "Lora", "Lora", hand = false), CourierPrime("Regular", "Courier Prime", "CourierPrime", "Typewriter", hand = false);

    /** How the settings remember it; Kalam's three keep the names they always had. */
    val id: String get() = if (family == "Kalam") style else name
    private val bytes: ByteArray by lazy { resourceBytes("fonts/$file.ttf") }
    private val coverage by lazy { FontCoverage(bytes) }

    fun canDisplay(text: String) = coverage.canDisplay(text)

    internal fun path(text: String, size: Float) = textPath(file, bytes, text, size)

    /** Sizes at 1 em, measured from the outlines themselves. */
    val metrics: FontMetrics by lazy {
        object : FontMetrics {
            private val shapes = HashMap<String, TextShape>()
            override fun shape(text: String): TextShape = shapes.getOrPut(text) {
                val b = path(text, MEASURE).getBounds()
                TextShape(b.left / MEASURE, b.top / MEASURE, b.right / MEASURE, b.bottom / MEASURE)
            }
            override val xHeight = -shape("x").top
            override val capHeight = -shape("H").top
        }
    }

    companion object {
        private const val MEASURE = 200f
        fun fromId(id: String?) = entries.firstOrNull { it.id == id } ?: Regular
        /** The font a converted word was set in. */
        fun of(font: InkFont?) = entries.firstOrNull { it.family == font?.family && it.style == font.style } ?: entries.firstOrNull { it.family == "Kalam" && it.style == font?.style } ?: Regular
    }
}

/** A converted word ready to store: the element and the asset holding its outlines. */
class InkTextWord(val element: PageElement, val asset: Asset)

private class OutlineBuilder {
    val verbs = ArrayList<Byte>()
    val coords = ArrayList<Float>()
}

/**
 * Sets [text] in [font] with [placement] and makes the element for it. The outline is stored
 * relative to the element's box.
 */
fun buildInkText(
    text: String,
    font: BeautifyFont,
    placement: Placement,
    color: Int,
    strokeIds: List<String>,
    language: String,
    alternates: List<String>,
): InkTextWord? {
    val path = font.path(text, placement.size)
    val bounds = path.getBounds()
    if (bounds.width <= 0f || bounds.height <= 0f) return null
    val out = OutlineBuilder()
    val s = placement.stretch
    fun x(v: Float) = (v - bounds.left) * s + PAD
    fun y(v: Float) = v - bounds.top + PAD
    forEachSegment(path) { verb, points ->
        out.verbs += verb
        var k = 0
        while (k < points.size) { out.coords += x(points[k]); out.coords += y(points[k + 1]); k += 2 }
    }
    val width = bounds.width * s + 2 * PAD
    val height = bounds.height + 2 * PAD
    val outline = InkOutline(width, height, out.verbs.toByteArray(), out.coords.toFloatArray())
    val asset = Asset(newId(), OutlineCodec.MIME, OutlineCodec.encode(outline))
    val element = PageElement(
        id = newId(),
        kind = ElementKind.InkText.id,
        x = placement.originX + bounds.left * s - PAD,
        y = placement.baseline + bounds.top - PAD,
        w = width,
        h = height,
        color = color,
        text = text,
        fontSize = placement.size,
        strokeIds = strokeIds,
        outlineAsset = asset.id,
        font = InkFont(font.family, font.style),
        layout = InkLayout(baseline = PAD - bounds.top, stretch = s),
        lang = language,
        alternates = alternates,
        textVersion = 1,
    )
    return InkTextWord(element, asset)
}

private const val PAD = 0.5f

/** Layout only. The caller must independently verify contact, source and classification. */
internal fun fitCompletedWord(
    reading: app.anotelly.core.ink.recognition.WordReading,
    font: BeautifyFont,
    language: String,
): InkTextWord? {
    val text = reading.text
    val strokes = reading.word.strokes
    if (reading.keepInk || text.isBlank() || !text.all { it.isLetter() } || !font.canDisplay(text) ||
        strokes.isEmpty() || strokes.any { it.brush.brushId == app.anotelly.core.model.BrushIds.HIGHLIGHTER })
        return null
    val box = reading.word.metrics
    // Leave a small margin for floating point rounding of the outline at page coordinates.
    val width = box.width - 2 * PAD - 0.02f
    val height = box.bottom - box.top - 2 * PAD - 0.02f
    if (width <= 0 || height <= 0 || !width.isFinite() || !height.isFinite()) return null
    val reference = font.path(text, 100f).getBounds()
    val size = 100f * height / reference.height
    if (!size.isFinite() || size <= 0f) return null
    val shape = font.path(text, size).getBounds()
    if (shape.width <= 0 || shape.height <= 0) return null
    val stretch = minOf(1f, width / shape.width)
    if (stretch !in 0.9f..1f) return null
    val x = box.left + (box.width - shape.width * stretch) / 2 - shape.left * stretch
    val y = box.top + (box.bottom - box.top - shape.height) / 2 - shape.top
    val built = buildInkText(text, font, Placement(x, y, size, stretch), colorOf(strokes),
        strokes.map { it.id }, language, reading.alternates) ?: return null
    return built.takeIf {
        val e = it.element
        e.x >= box.left && e.y >= box.top && e.x + e.w <= box.right && e.y + e.h <= box.bottom
    }
}

/** One word of the review: what to set, or null to keep its ink. */
class ReviewedWord(val text: String?, val alternates: List<String>)

/**
 * The elements for reviewed lines. [words] runs over every word of [lines] in order. Words the
 * font cannot show stay as ink.
 */
fun typesetWords(
    lines: List<LineReading>,
    words: List<ReviewedWord>,
    font: BeautifyFont,
    options: TypesetOptions,
    language: String,
    pageWidth: Float = Float.POSITIVE_INFINITY,
): List<InkTextWord> {
    var index = 0
    val out = ArrayList<InkTextWord>()
    for (line in lines) {
        val reviewed = line.words.map { words[index++] }
        val texts = reviewed.map { w -> w.text?.trim()?.takeIf { it.isNotEmpty() && font.canDisplay(it) } }
        val placements = Typesetter.place(
            line.line.metrics,
            line.words.mapIndexed { i, w -> Typesetter.Item(w.word.metrics, texts[i]) },
            font.metrics,
            options,
            pageWidth,
        )
        line.words.forEachIndexed { i, reading ->
            val placement = placements[i] ?: return@forEachIndexed
            val strokes = reading.word.strokes
            buildInkText(texts[i]!!, font, placement, colorOf(strokes), strokes.map { it.id }, language, reviewed[i].alternates)
                ?.let { out += it }
        }
    }
    return out
}

/** The colour most of the ink was written in. */
internal fun colorOf(strokes: List<Stroke>): Int =
    strokes.groupBy { it.brush.colorArgb }.maxByOrNull { (_, v) -> v.sumOf { it.points.size } }?.key ?: 0xFF000000.toInt()

/** Replaces ink by the converted words as one undo step, and selects them. */
fun EditorState.applyInkText(pageId: String, words: List<InkTextWord>) {
    val live = words.filter { w -> w.element.strokeIds.orEmpty().all { state.stroke(pageId, it) != null } }
    if (live.isEmpty()) return
    perform(live.flatMap { listOf(Operation.PutAsset(it.asset), Operation.PutElement(pageId, it.element)) }, HistoryKind.Text, "Convert to text")
    selection = Selection(pageId, emptySet(), live.map { it.element.id }.toSet())
}

/** Retypes a converted word in place (same size, baseline, left edge and angle). */
fun EditorState.retypeInkText(pageId: String, elementId: String, text: String, font: BeautifyFont) {
    val e = state.element(pageId, elementId) ?: return
    val clean = text.trim()
    if (clean.isEmpty() || !font.canDisplay(clean)) return
    if (clean == e.text && font == BeautifyFont.of(e.font)) return
    val outline = state.asset(e.outlineAsset.orEmpty())?.let { OutlineCodec.decode(it.bytes) } ?: return
    val baseline = e.y + (e.layout?.baseline ?: outline.height) * (e.h / outline.height)
    val stretch = e.layout?.stretch ?: 1f
    val size = e.fontSize ?: return
    val shape = font.metrics.shape(clean)
    val placement = Placement(e.x - shape.left * size * stretch, baseline, size, stretch)
    val built = buildInkText(clean, font, placement, e.color, e.strokeIds.orEmpty(), e.lang.orEmpty(), (listOf(clean) + e.alternates.orEmpty()).distinct()) ?: return
    var next = built.element.copy(id = e.id)
    if (e.rotation != 0f) {
        // Keep the left end where it was on the turned line.
        val c = kotlin.math.cos(e.rotation)
        val s = kotlin.math.sin(e.rotation)
        val shift = (next.w - e.w) / 2
        val cx = e.centerX + shift * c
        val cy = e.centerY + shift * s
        next = next.copy(x = cx - next.w / 2, y = cy - next.h / 2, rotation = e.rotation)
    }
    perform(listOf(Operation.PutAsset(built.asset), Operation.PutElement(pageId, next)), HistoryKind.Text, "Edit text")
}

/** Removes the selected converted words; their original ink shows again and is selected. */
fun EditorState.showOriginalInk(): Boolean {
    val s = liveSelection() ?: return false
    val converted = s.elementIds.mapNotNull { state.element(s.pageId, it) }.filter { it.type == ElementKind.InkText }
    if (converted.isEmpty()) return false
    val ink = converted.flatMap { coveredBy(s.pageId, it) }.map { it.id }
    perform(converted.map { Operation.RemoveElement(s.pageId, it.id) }, HistoryKind.Text, "Show original ink")
    selection = Selection(s.pageId, s.strokeIds + ink, s.elementIds - converted.map { it.id }.toSet())
    return true
}

/** The strokes hidden under [e]; empty for other elements. */
internal fun EditorState.coveredBy(pageId: String, e: PageElement): List<Stroke> {
    val ids = e.strokeIds?.toHashSet() ?: return emptyList()
    return strokes(pageId).filter { it.id in ids }
}

/**
 * Ops that change element [old] into [new]. For converted text the hidden strokes change with it
 * through [change] (they get new ids, as moved strokes do).
 */
internal fun EditorState.inkTextOps(pageId: String, old: PageElement, new: PageElement, change: (Stroke, String) -> Stroke): List<Operation> {
    val hidden = coveredBy(pageId, old)
    if (hidden.isEmpty()) return listOf(Operation.PutElement(pageId, new))
    val ops = ArrayList<Operation>()
    val ids = ArrayList<String>()
    for (stroke in hidden) {
        val next = change(stroke, newId())
        ids += next.id
        ops += Operation.EraseStroke(pageId, stroke.id)
        ops += Operation.AddStroke(pageId, next)
    }
    ops += Operation.PutElement(pageId, new.copy(strokeIds = ids))
    return ops
}

/** The eraser removes converted words it touches, together with their ink. */
internal fun EditorState.eraseInkTextAlong(pageId: String, x0: Float, y0: Float, x1: Float, y1: Float, radius: Float, includeTextBoxes: Boolean = false) {
    val converted = state.drawnElements(pageId).filter {
        it.type == ElementKind.InkText || (includeTextBoxes && it.type == ElementKind.Text && it.id != textEditing)
    }
    if (converted.isEmpty()) return
    val length = kotlin.math.sqrt((x1 - x0) * (x1 - x0) + (y1 - y0) * (y1 - y0))
    val steps = kotlin.math.max(1, kotlin.math.ceil(length / kotlin.math.max(radius / 2f, 0.5f)).toInt())
    val hit = converted.filter { e ->
        val grown = e.copy(x = e.x - radius, y = e.y - radius, w = e.w + 2 * radius, h = e.h + 2 * radius)
        (0..steps).any { k -> grown.contains(x0 + (x1 - x0) * k / steps, y0 + (y1 - y0) * k / steps) }
    }
    if (hit.isEmpty()) return
    if (selection?.let { s -> s.pageId == pageId && hit.any { it.id in s.elementIds } } == true) selection = null
    perform(hit.flatMap { e ->
        val linked = if (e.type == ElementKind.InkText) coveredBy(pageId, e) else emptyList()
        linked.map { Operation.EraseStroke(pageId, it.id) } + Operation.RemoveElement(pageId, e.id)
    }, HistoryKind.Erase, "Erase")
}

/** Decoded outlines by asset id (assets never change). UI thread. */
private val paths = HashMap<String, Pair<InkOutline, Path>?>()

/** Draws a converted word from its stored outlines, in page units. */
internal fun DrawScope.drawInkText(e: PageElement, asset: Asset?) {
    if (asset == null) return
    if (paths.size > 4000) paths.clear()
    val cached = paths.getOrPut(asset.id) {
        val outline = OutlineCodec.decode(asset.bytes) ?: return@getOrPut null
        val path = Path()
        outline.walk(0f, 0f, outline.width, outline.height, object : PathSink {
            override fun move(x: Float, y: Float) = path.moveTo(x, y)
            override fun line(x: Float, y: Float) = path.lineTo(x, y)
            override fun quad(cx: Float, cy: Float, x: Float, y: Float) = path.quadraticTo(cx, cy, x, y)
            override fun cubic(c1x: Float, c1y: Float, c2x: Float, c2y: Float, x: Float, y: Float) = path.cubicTo(c1x, c1y, c2x, c2y, x, y)
            override fun close() = path.close()
        })
        outline to path
    } ?: return
    val (outline, path) = cached
    drawContext.transform.translate(e.x, e.y)
    drawContext.transform.scale(e.w / outline.width, e.h / outline.height, androidx.compose.ui.geometry.Offset.Zero)
    drawPath(path, Color(e.color))
    drawContext.transform.scale(outline.width / e.w, outline.height / e.h, androidx.compose.ui.geometry.Offset.Zero)
    drawContext.transform.translate(-e.x, -e.y)
}
