package app.anotelly.core.ui

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import app.anotelly.core.ink.Eraser
import app.anotelly.core.model.BrushIds
import app.anotelly.core.model.ElementKind
import app.anotelly.core.model.PageElement
import app.anotelly.core.model.Rect
import app.anotelly.core.model.ShapeGeometry
import app.anotelly.core.model.TextLines
import app.anotelly.core.model.inside
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.text.drawText
import app.anotelly.core.model.Template

/** What the eyedropper is pointing at: screen position and the colour under it (opaque ARGB). */
data class Pick(val x: Float, val y: Float, val color: Int)

private const val WHITE = -1
/** How much larger the magnifier shows the page than the screen does. */
private const val LOUPE = 5f

/**
 * The colour at page point ([x], [y]) of page [index], from what is drawn there, top first: tape,
 * ink (pen over highlighter), shapes, text, stickers and pictures, custom paper, the PDF page. Ink gives its
 * own colour, not a blend with what is under it. Empty paper gives the page's paper colour.
 */
fun EditorState.colorAt(index: Int, x: Float, y: Float, reach: Float = 1f): Int = PageColours(this, index, Rect(x, y, x, y).inflate(reach)).at(x, y, reach)

/** Reads the colours in one small [area] of a page: what lies elsewhere is left out once, and every picture is read once. */
internal class PageColours(private val editor: EditorState, index: Int, area: Rect) {
    private val page = editor.pages.getOrNull(index)
    private val elements = page?.let { p -> editor.elements(p.id).filter { e -> val far = kotlin.math.hypot(e.w, e.h) / 2 + (e.strokeW ?: 0f); area.right >= e.centerX - far && area.left <= e.centerX + far && area.bottom >= e.centerY - far && area.top <= e.centerY + far } }.orEmpty()
    private val ink = page?.let { p -> editor.state.visibleStrokes(p.id).filter { it.bounds().inflate(it.brush.baseWidth).intersects(area) } }.orEmpty()

    fun at(x: Float, y: Float, reach: Float): Int {
        val page = page ?: return WHITE
        elements.lastOrNull { it.type == ElementKind.Tape && it.id !in editor.revealed && it.contains(x, y) }?.let { return opaque(it.color) }
        fun inked(highlighter: Boolean) = ink.lastOrNull { (it.brush.brushId == BrushIds.HIGHLIGHTER) == highlighter && Eraser.hits(it, x, y, reach) }
        (inked(false) ?: inked(true))?.let { return opaque(it.brush.colorArgb) }
        for (e in elements.asReversed()) {
            if (e.type == ElementKind.Shape) { shape(e, x, y, reach)?.let { return it }; continue }
            if (!e.contains(x, y)) continue
            when (e.type) {
                ElementKind.InkText -> return opaque(e.color)
                ElementKind.Text -> words(e, x, y)?.let { return it }
                ElementKind.Sticker -> sticker(e, x, y)?.let { return it }
                ElementKind.Image -> e.assetId?.let { assetPixel(it, e, x, y) }?.let { return it }
                else -> Unit
            }
        }
        if (page.template == Template.Custom) page.background?.let(::picture)?.pixelAt(x / page.width, y / page.height)?.let { return it }
        page.pdfPageIndex?.let { editor.pdfImage?.invoke(it) }?.pixelAt(x / page.width, y / page.height)?.let { return it }
        return page.paper?.let(::opaque) ?: WHITE
    }

    /** The line of a shape, or its filling when it has one. */
    private fun shape(e: PageElement, x: Float, y: Float, reach: Float): Int? = when {
        ShapeGeometry.hit(e.copy(fill = null), x, y, reach) -> opaque(e.color)
        ShapeGeometry.filled(e) && ShapeGeometry.inside(e, x, y) -> overPaper(e.fill!!)
        else -> null
    }

    /** A see-through filling as it looks on the page's paper. */
    private fun overPaper(argb: Int): Int {
        val a = argb ushr 24; val under = page?.paper ?: 0xFFFFFF; fun mix(shift: Int) = ((((argb shr shift) and 255) * a + ((under shr shift) and 255) * (255 - a)) / 255) shl shift
        return opaque(mix(16) or mix(8) or mix(0))
    }

    /** The point in the element's own box, before it is turned. */
    private fun local(e: PageElement, x: Float, y: Float): Pair<Float, Float> {
        val c = kotlin.math.cos(-e.rotation); val s = kotlin.math.sin(-e.rotation); val dx = x - e.centerX; val dy = y - e.centerY
        return dx * c - dy * s + e.w / 2 to dx * s + dy * c + e.h / 2
    }

    /** The colour of the words when the point is on a line of them, else the box's background. */
    private fun words(e: PageElement, x: Float, y: Float): Int? {
        val back = e.fill?.takeIf { it != 0 }?.let(::overPaper); val rows = editor.textRowsOf?.invoke(e) ?: return opaque(e.color)
        val (lx, ly) = local(e, x, y); val pad = TextLines.padding(e); val row = rows.getOrNull(((ly - pad) / TextLines.lineHeight(e)).toInt()) ?: return back
        val left = pad + TextLines.alignOffset(e, row); return if (ly >= pad && row.text.isNotBlank() && lx in left..left + row.width) opaque(e.color) else back
    }

    /** The colour of the topmost piece of a sticker under the point; null between its pieces. */
    private fun sticker(e: PageElement, x: Float, y: Float): Int? {
        val st = app.anotelly.core.model.Stickers.get(e.name) ?: return opaque(e.color); val (lx, ly) = local(e, x, y)
        val fx = (if (e.flipX == true) e.w - lx else lx) / e.w; val fy = (if (e.flipY == true) e.h - ly else ly) / e.h
        for (layer in st.layers.asReversed()) {
            val p = layer.points; val n = p.size / 2; var inside = false; var j = n - 1
            for (i in 0 until n) { if ((p[2 * i + 1] > fy) != (p[2 * j + 1] > fy) && fx < (p[2 * j] - p[2 * i]) * (fy - p[2 * i + 1]) / (p[2 * j + 1] - p[2 * i + 1]) + p[2 * i]) inside = !inside; j = i }
            if (inside) return if (layer.light) WHITE else opaque(e.color)
        }
        return null
    }

    private fun picture(id: String): ImageBitmap? = PictureMemory.of(id) { editor.state.asset(id)?.let { decodeImage(it.bytes) } }

    private fun assetPixel(assetId: String, e: PageElement, x: Float, y: Float): Int? {
        val image = picture(assetId) ?: return null
        // Undo the element's rotation to find the point in the picture.
        val c = kotlin.math.cos(-e.rotation)
        val s = kotlin.math.sin(-e.rotation)
        val dx = x - e.centerX
        val dy = y - e.centerY
        return image.pixelAt((dx * c - dy * s) / e.w + 0.5f, (dx * s + dy * c) / e.h + 0.5f)
    }
}

/** The picture the eyedropper is on, so moving over it does not read the file again each time. Forgotten when the picking ends. */
private object PictureMemory {
    private var id: String? = null; private var image: ImageBitmap? = null
    fun of(key: String, read: () -> ImageBitmap?): ImageBitmap? { if (key != id) { image = read(); id = key }; return image }
    fun clear() { id = null; image = null }
}

/** The pixel at fraction ([fx], [fy]) of the image, or null where it is see-through. */
private fun ImageBitmap.pixelAt(fx: Float, fy: Float): Int? {
    val px = (fx * width).toInt().coerceIn(0, width - 1)
    val py = (fy * height).toInt().coerceIn(0, height - 1)
    val one = IntArray(1)
    readPixels(one, startX = px, startY = py, width = 1, height = 1)
    return if (one[0] ushr 24 < 8) null else opaque(one[0])
}

private fun opaque(argb: Int) = argb or (0xFF shl 24)

/** Updates the eyedropper's preview for screen point ([x], [y]). */
fun EditorState.previewPick(x: Float, y: Float) {
    val vp = viewport
    if (vp.layout.size == 0) return
    val i = vp.pageAtScreenY(y); val px = vp.screenToPageX(i, x); val py = vp.screenToPageY(i, y)
    pick = Pick(x, y, colorAt(i, px, py, reach = 3f * gestures.density / vp.scale))
}

/** Takes the previewed colour for the tool the eyedropper was started from, and returns to it. */
fun EditorState.finishPick() {
    val color = pick?.color ?: return
    pick = null
    PictureMemory.clear()
    val back = tools.toolBeforeEyedropper
    when (back) {
        Tool.Highlighter -> tools.updateConfig(tools.highlighterConfig.withColorAdded(color))
        Tool.Text -> tools.textColor = color
        Tool.Shape -> tools.shape = tools.shape.copy(color = color)
        Tool.Sticker -> tools.stickerColor = color
        Tool.Tape -> tools.tapeColor = color
        else -> tools.updateConfig(tools.penConfig.withColorAdded(color))
    }
    onColorUsed?.invoke(color)
    tools.tool = if (back in KEEPS) back else Tool.Pen
}

/** Tools with a colour of their own, which the eyedropper gives back to. */
private val KEEPS = setOf(Tool.Highlighter, Tool.Text, Tool.Shape, Tool.Sticker, Tool.Tape, Tool.Bucket)

/** Switches the eyedropper on, or off again. */
fun EditorState.toggleEyedropper() {
    pick = null
    PictureMemory.clear()
    tools.tool = if (tools.tool == Tool.Eyedropper) tools.toolBeforeEyedropper else Tool.Eyedropper
}

/** The magnifier above the pointer while picking: what lies under it five times larger, a ring in the colour taken, and its name. */
internal fun DrawScope.drawPick(editor: EditorState, density: Float, words: androidx.compose.ui.text.TextMeasurer, painter: ElementPainter, stamps: StampPainter?, paper: PaperColors) {
    val p = editor.pick ?: return
    val r = 48f * density; val ring = 9f * density
    // Above the finger or pen, below it at the very top; always inside the canvas.
    val cy = if (p.y > 2 * r + 34 * density) p.y - r - 28 * density else p.y + r + 40 * density
    val cx = p.x.coerceIn(r + ring, (size.width - r - ring).coerceAtLeast(r + ring))
    val at = Offset(cx, cy)
    drawCircle(Color.Black.copy(alpha = .25f), r + ring + 2f * density, at.copy(y = cy + 2f * density))
    val round = androidx.compose.ui.graphics.Path().apply { addOval(androidx.compose.ui.geometry.Rect(at, r)) }
    drawCircle(Color(0xFF3A3F4A), r, at)
    val vp = editor.viewport; val i = vp.pageAtScreenY(p.y); val page = editor.pages.getOrNull(i)
    if (page != null) clipPath(round) {
        val k = vp.scale * LOUPE; val px = vp.screenToPageX(i, p.x); val py = vp.screenToPageY(i, p.y)
        val area = Rect((px - r / k).coerceAtLeast(0f), (py - r / k).coerceAtLeast(0f), (px + r / k).coerceAtMost(page.width), (py + r / k).coerceAtMost(page.height))
        if (area.right > area.left && area.bottom > area.top) drawPagePart(editor, painter, stamps, paper, page, area, cx - px * k, cy - py * k, k)
    }
    drawCircle(Color(p.color), r + ring / 2, at, style = Stroke(ring))
    for ((d, c) in listOf(r to Color.White, r + ring to Color.White, r + ring + density to Color.Black.copy(alpha = .5f))) drawCircle(c, d, at, style = Stroke(1.2f * density))
    // The spot itself, light and dark so it shows on every colour.
    drawCircle(Color.Black, 6f * density, at, style = Stroke(3f * density)); drawCircle(Color.White, 6f * density, at, style = Stroke(1.4f * density))
    drawCircle(Color.Black, 3f * density, Offset(p.x, p.y), style = Stroke(1f * density))
    val t = words.measure("${app.anotelly.core.ui.design.ColorNames.nameOf(p.color)} ${app.anotelly.core.ink.ColorGrid.toHex(p.color)}", androidx.compose.ui.text.TextStyle(color = Color.White, fontSize = androidx.compose.ui.unit.TextUnit(12f, androidx.compose.ui.unit.TextUnitType.Sp)))
    val w = t.size.width + 14f * density; val h = t.size.height + 6f * density; val top = Offset(cx - w / 2, cy + r - h / 2)
    drawRoundRect(Color(0xE6202430), top, androidx.compose.ui.geometry.Size(w, h), androidx.compose.ui.geometry.CornerRadius(h / 2))
    drawText(t, topLeft = Offset(top.x + 7f * density, top.y + 3f * density))
}
