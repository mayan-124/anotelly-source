package app.anotelly.core.ui

import androidx.compose.runtime.*
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import app.anotelly.core.model.PageInfo
import app.anotelly.core.model.PaintOrder
import app.anotelly.core.model.Stroke
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

/** Says that [image] is finished: it can stay on the graphics card instead of being copied there for every frame. */
expect fun finished(image: ImageBitmap): ImageBitmap

/** The ink of pages as small pictures for thumbnails. Kept for the pages seen last, so opening the overview again shows them at once. */
class PageSketches {
    internal class Entry(val key: Key, val image: ImageBitmap)
    internal data class Key(val revision: Long, val count: Int, val width: Int, val behind: Boolean)
    private val kept = LinkedHashMap<String, Entry>()
    internal fun get(page: String): Entry? = kept.remove(page)?.also { kept[page] = it }
    internal fun put(page: String, e: Entry) { kept.remove(page); kept[page] = e; var held = 0L; for (x in kept.values) held += 4L * x.image.width * x.image.height; while (held > MOST_BYTES && kept.size > 1) { val k = kept.keys.first(); kept.remove(k)?.let { held -= 4L * it.image.width * it.image.height } } }
    fun clear() = kept.clear()
    val size get() = kept.size
    companion object { const val MOST_BYTES = 24L shl 20 }
}

/**
 * The ink of [page] as a picture [width] pixels wide, or null while the first one is made. It is drawn beside the user interface, so neither opening
 * the overview nor writing next to it has to wait; the sketch from before stays until the new one is there.
 */
@Composable
fun rememberPageSketch(editor: EditorState, page: PageInfo, width: Int): ImageBitmap? {
    val sketches = editor.sketches
    val key by remember(editor, page.id, width) { derivedStateOf { editor.version; PageSketches.Key(editor.state.strokeRevision(page.id), if (editor.state.isLoaded(page.id)) editor.drawableStrokes(page.id).size else -1, width, PaintOrder.highlighterBehind) } }
    var shown by remember(editor, page.id) { mutableStateOf(sketches.get(page.id)?.image) }
    LaunchedEffect(editor, page.id, page.width, page.height, key) {
        val k = key; val have = sketches.get(page.id); if (have?.key == k) { shown = have.image; return@LaunchedEffect }
        if (width < 1 || k.count < 0) return@LaunchedEffect // not read in yet: the old sketch, if any, is still right
        if (have != null && have.key.width == width) delay(REST_MS) // somebody is writing: once they pause
        val strokes = editor.drawableStrokes(page.id).toList(); val h = (width * page.height / page.width).roundToInt().coerceIn(1, 4 * width.coerceAtLeast(64))
        val image = withContext(Dispatchers.Default) { finished(sketch(strokes, width, h, width / page.width)) }
        sketches.put(page.id, PageSketches.Entry(k, image)); shown = image
    }
    return shown
}

private const val REST_MS = 250L

/** At most [MAX_POINTS] points of each stroke as a thin line: fast for any amount of ink. */
internal fun sketch(strokes: List<Stroke>, w: Int, h: Int, scale: Float): ImageBitmap {
    val image = ImageBitmap(w, h)
    CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, Canvas(image), Size(w.toFloat(), h.toFloat())) { for (s in strokes) line(s, scale) }
    return image
}

private fun DrawScope.line(s: Stroke, scale: Float) {
    val pts = s.points; if (pts.size < 2) return
    val step = maxOf(1, pts.size / MAX_POINTS); val path = Path(); path.moveTo(pts.x(0) * scale, pts.y(0) * scale)
    var i = step; while (i < pts.size) { path.lineTo(pts.x(i) * scale, pts.y(i) * scale); i += step }
    path.lineTo(pts.x(pts.size - 1) * scale, pts.y(pts.size - 1) * scale)
    drawPath(path, Color(s.brush.colorArgb), style = androidx.compose.ui.graphics.drawscope.Stroke(maxOf(0.7f, s.brush.baseWidth * scale), cap = StrokeCap.Round, join = StrokeJoin.Round))
}

private const val MAX_POINTS = 48
