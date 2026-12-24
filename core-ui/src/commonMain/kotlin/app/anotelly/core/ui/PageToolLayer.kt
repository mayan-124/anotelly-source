package app.anotelly.core.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import app.anotelly.core.ink.StrokeOutline
import app.anotelly.core.ink.withOpacity
import app.anotelly.core.model.Affine
import app.anotelly.core.model.BoxHandle
import app.anotelly.core.model.ShapeGeometry
import app.anotelly.core.model.Stroke as InkStroke
import app.anotelly.core.model.transformed
import kotlin.math.hypot
import kotlinx.coroutines.flow.first

/**
 * Drawn over the platform's page canvas on both platforms: the lasso loop, the selection box and
 * its handles, and a live preview of a selection being moved, scaled or rotated.
 *
 * With [handleInput] (Android), the layer also takes touch input while a non-ink tool is
 * selected and feeds [EditorState.gestures]; the ink view underneath then gets nothing. Two
 * fingers always pan and zoom; one finger pans unless [fingerDraws]. Windows passes false and
 * routes its pen hook and mouse to the same gestures itself.
 */
@Composable
fun PageToolLayer(
    editor: EditorState,
    handleInput: Boolean,
    fingerDraws: () -> Boolean,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current.density
    editor.gestures.density = density
    val accent = MaterialTheme.colorScheme.primary
    val tool = editor.tools.tool
    // A finger always points with the laser (two fingers still pan and zoom).
    val fingerPoints = { tool == Tool.Laser || tool == Tool.Eyedropper || fingerDraws() }
    val input = if (handleInput && !tool.isInk) Modifier.pointerInput(editor, tool) { trackGestures(editor, fingerPoints) } else Modifier
    val laser = editor.laser
    val stamps = LocalStampPainter.current
    val elementPainter = rememberElementPainter(editor)
    val paper = LocalPaperColors.current
    val pickWords = androidx.compose.ui.text.rememberTextMeasurer()
    // Animates the laser's fade while a trail is showing; idle otherwise.
    androidx.compose.runtime.LaunchedEffect(laser) {
        while (true) {
            androidx.compose.runtime.snapshotFlow { laser.animating }.first { it }
            while (laser.tick()) androidx.compose.runtime.withFrameNanos { }
        }
    }
    Box(modifier.then(input)) {
        Canvas(Modifier.fillMaxSize()) {
            @Suppress("UNUSED_EXPRESSION") editor.version
            @Suppress("UNUSED_EXPRESSION") editor.gestures.version
            @Suppress("UNUSED_EXPRESSION") laser.frame
            drawLasso(editor, accent, density)
            editor.gestures.dragRect?.let { r ->
                val size = androidx.compose.ui.geometry.Size(r[2] - r[0], r[3] - r[1])
                drawRect(accent.copy(alpha = 0.12f), Offset(r[0], r[1]), size)
                drawRect(accent, Offset(r[0], r[1]), size, style = Stroke(1.5f * density))
            }
            drawDraft(editor, elementPainter, accent, density)
            drawSelection(editor, accent, density, stamps)
            drawSnapAndDrop(editor, accent, density)
            if (tool == Tool.Card) drawCardRegions(editor, density)
            drawLaser(editor, density)
            drawPick(editor, density, pickWords, elementPainter, stamps, paper)
        }
    }
}

/** One pointer: the tool gesture (or a pan for fingers that do not draw). Two: pan and zoom. */
private suspend fun androidx.compose.ui.input.pointer.PointerInputScope.trackGestures(editor: EditorState, fingerDraws: () -> Boolean) {
    awaitPointerEventScope {
        var gesture = false
        var panning = false
        var lastCx = 0f; var lastCy = 0f; var lastSpan = 0f; var lastCount = 0
        while (true) {
            val ev = awaitPointerEvent()
            val pressed = ev.changes.filter { it.pressed }
            val vp = editor.viewport
            if (pressed.size >= 2 || panning) {
                if (gesture) { editor.gestures.cancel(); gesture = false }
                if (pressed.isEmpty()) { panning = false; lastCount = 0; continue }
                panning = true
                val cx = pressed.map { it.position.x }.average().toFloat()
                val cy = pressed.map { it.position.y }.average().toFloat()
                val span = pressed.map { hypot(it.position.x - cx, it.position.y - cy) }.average().toFloat()
                if (lastCount == pressed.size) {
                    vp.pan(cx - lastCx, cy - lastCy)
                    if (pressed.size >= 2 && lastSpan > 10f && span > 10f) vp.zoomBy(span / lastSpan, cx, cy)
                }
                lastCx = cx; lastCy = cy; lastSpan = span; lastCount = pressed.size
                ev.changes.forEach { it.consume() }
                continue
            }
            val c = ev.changes.firstOrNull() ?: continue
            when {
                !gesture && c.pressed && !c.previousPressed -> {
                    if (c.type == PointerType.Touch && !fingerDraws()) {
                        panning = true
                        lastCx = c.position.x; lastCy = c.position.y; lastSpan = 0f; lastCount = 1
                    } else {
                        gesture = true
                        editor.gestures.down(c.position.x, c.position.y)
                    }
                }
                gesture && c.pressed -> editor.gestures.move(c.position.x, c.position.y)
                gesture && !c.pressed -> { editor.gestures.up(c.position.x, c.position.y); gesture = false }
            }
            c.consume()
        }
    }
}

private fun DrawScope.drawLasso(editor: EditorState, accent: Color, density: Float) {
    val l = editor.gestures.lasso
    if (l.size < 4) return
    val path = Path()
    path.moveTo(l[0], l[1])
    var i = 2
    while (i < l.size) { path.lineTo(l[i], l[i + 1]); i += 2 }
    path.close()
    drawPath(path, accent.copy(alpha = 0.08f))
    drawPath(path, accent, style = Stroke(1.5f * density, pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f * density, 4f * density))))
}

/** Snap guides while a selection is dragged, and the outline of the other page it is over (it lands there when let go). */
private fun DrawScope.drawSnapAndDrop(editor: EditorState, accent: Color, density: Float) {
    val vp = editor.viewport
    editor.snapGuides?.let { g ->
        val i = vp.layout.indexOf(g.pageId)
        if (i >= 0) {
            val dash = PathEffect.dashPathEffect(floatArrayOf(5f * density, 4f * density))
            for (gx in g.x) {
                val sx = vp.pageToScreenX(i, gx)
                drawLine(accent, Offset(sx, vp.pageToScreenY(i, 0f)), Offset(sx, vp.pageToScreenY(i, vp.layout.heights[i])), 1f * density, pathEffect = dash)
            }
            for (gy in g.y) {
                val sy = vp.pageToScreenY(i, gy)
                drawLine(accent, Offset(vp.pageToScreenX(i, 0f), sy), Offset(vp.pageToScreenX(i, vp.layout.widths[i]), sy), 1f * density, pathEffect = dash)
            }
        }
    }
    editor.dropTarget?.let { id ->
        val i = vp.layout.indexOf(id)
        if (i >= 0) {
            val l = vp.pageToScreenX(i, 0f); val t = vp.pageToScreenY(i, 0f)
            val w = vp.layout.widths[i] * vp.scale; val h = vp.layout.heights[i] * vp.scale
            drawRect(accent.copy(alpha = 0.10f), Offset(l, t), androidx.compose.ui.geometry.Size(w, h))
            drawRect(accent, Offset(l, t), androidx.compose.ui.geometry.Size(w, h), style = Stroke(3f * density))
        }
    }
}

/** A shape being drawn or reshaped, with its snap guides. */
private fun DrawScope.drawDraft(editor: EditorState, painter: ElementPainter, accent: Color, density: Float) {
    val d = editor.draft ?: return
    val vp = editor.viewport
    drawDraftElement(editor, painter, vp.scale)
    val i = vp.layout.indexOf(d.pageId)
    if (i < 0) return
    val dash = PathEffect.dashPathEffect(floatArrayOf(5f * density, 4f * density))
    for (gx in d.guideX) {
        val sx = vp.pageToScreenX(i, gx)
        drawLine(accent, Offset(sx, vp.pageToScreenY(i, 0f)), Offset(sx, vp.pageToScreenY(i, vp.layout.heights[i])), 1f * density, pathEffect = dash)
    }
    for (gy in d.guideY) {
        val sy = vp.pageToScreenY(i, gy)
        drawLine(accent, Offset(vp.pageToScreenX(i, 0f), sy), Offset(vp.pageToScreenX(i, vp.layout.widths[i]), sy), 1f * density, pathEffect = dash)
    }
}

/** The picked element's turned box with its eight handles and rotate handle (or a line's two ends). */
private fun DrawScope.drawBoxHandles(editor: EditorState, accent: Color, density: Float): Boolean {
    val hs = editor.gestures.boxHandlesScreen() ?: return false
    val vp = editor.viewport
    val e = editor.draft?.element ?: hs.element
    val i = hs.pageIndex
    fun sx(p: Pair<Float, Float>) = Offset(vp.pageToScreenX(i, p.first), vp.pageToScreenY(i, p.second))
    val dash = PathEffect.dashPathEffect(floatArrayOf(6f * density, 4f * density))
    if (hs.lineEnds == null) {
        val corners = listOf(BoxHandle.TopLeft, BoxHandle.TopRight, BoxHandle.BottomRight, BoxHandle.BottomLeft)
            .map { sx(ShapeGeometry.handlePoint(e, it)) }
        val box = Path().apply { moveTo(corners[0].x, corners[0].y); for (k in 1..3) lineTo(corners[k].x, corners[k].y); close() }
        drawPath(box, accent, style = Stroke(1.5f * density, pathEffect = dash))
    }
    if (editor.draft != null) return true
    for ((_, p) in hs.points) {
        drawCircle(Color.White, 5f * density, Offset(p.first, p.second))
        drawCircle(accent, 5f * density, Offset(p.first, p.second), style = Stroke(2f * density))
    }
    hs.lineEnds?.forEach { p ->
        drawCircle(Color.White, 7f * density, Offset(p.first, p.second))
        drawCircle(accent, 7f * density, Offset(p.first, p.second), style = Stroke(2f * density))
    }
    hs.rotate?.let { r ->
        val top = hs.points.first { it.first == BoxHandle.Top }.second
        drawLine(accent, Offset(top.first, top.second), Offset(r.first, r.second), 1.5f * density)
        drawCircle(accent, 7f * density, Offset(r.first, r.second))
        drawCircle(Color.White, 3f * density, Offset(r.first, r.second))
    }
    return true
}

private fun DrawScope.drawSelection(editor: EditorState, accent: Color, density: Float, stamps: StampPainter?) {
    val preview = editor.selectionPreview
    val moving = preview?.let { editor.resolveMovingSelectionDraw() ?: return }
    val pageId = moving?.pageId ?: (editor.liveSelection() ?: return).pageId
    if (preview == null && drawBoxHandles(editor, accent, density)) return
    val b = moving?.bounds ?: editor.selectionBounds() ?: return
    val vp = editor.viewport
    val i = vp.layout.indexOf(pageId)
    if (i < 0) return
    val ox = vp.pageOriginX(i)
    val oy = vp.pageOriginY(i)
    val s = vp.scale
    if (preview != null && moving != null) {
        // The originals are hidden by the platform while dragging; draw them transformed here.
        clipRect(ox, oy, ox + vp.layout.widths[i] * s, oy + vp.layout.heights[i] * s) {
            withTransform({ translate(ox, oy); scale(s, s, Offset.Zero) }) {
                for (e in moving.elements) drawElement(editor, null, e.transformed(preview), s)
                // Pieces of cut strokes outside the lasso stay where they are.
                for (sp in moving.splits) for (st in sp.outside) drawModelStroke(st, stamps)
                for (st in moving.strokes) {
                    // A stamp stroke moved with its frame looks exactly like the original, moved.
                    if (stamps != null && app.anotelly.core.model.BrushIds.isStamp(st.brush.brushId)) stamps.drawTransformed(this, st, preview)
                    else drawModelStroke(st.transformed(preview, st.id), stamps)
                }
            }
        }
    }
    val t = preview ?: Affine.Identity
    val pad = 6f / s * density
    val corners = listOf(b.left - pad to b.top - pad, b.right + pad to b.top - pad, b.right + pad to b.bottom + pad, b.left - pad to b.bottom + pad)
        .map { (x, y) -> Offset(t.mapX(x, y) * s + ox, t.mapY(x, y) * s + oy) }
    val box = Path().apply {
        moveTo(corners[0].x, corners[0].y)
        for (k in 1..3) lineTo(corners[k].x, corners[k].y)
        close()
    }
    drawPath(box, accent, style = Stroke(1.5f * density, pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f * density, 4f * density))))
    if (preview == null) {
        val h = editor.gestures.handles() ?: return
        for ((x, y) in h.corners) {
            drawCircle(Color.White, 6f * density, Offset(x, y))
            drawCircle(accent, 6f * density, Offset(x, y), style = Stroke(2f * density))
        }
        drawLine(accent, Offset(h.cx, h.top), Offset(h.rotateX, h.rotateY), 1.5f * density)
        drawCircle(accent, 7f * density, Offset(h.rotateX, h.rotateY))
        drawCircle(Color.White, 3f * density, Offset(h.rotateX, h.rotateY))
    }
}

/**
 * Draws stamp-brush strokes for the shared UI that shows strokes outside the platform canvas
 * (lasso drag, card faces, the pen settings preview). The platform that renders stamp brushes
 * provides one through [LocalStampPainter]; without one, stamp strokes draw as plain lines.
 */
interface StampPainter {
    /** Draws [stroke] (page units, under the current transform). */
    fun draw(scope: DrawScope, stroke: InkStroke)

    /** Draws [stroke] moved by [t] (what the stroke will look like after the move). */
    fun drawTransformed(scope: DrawScope, stroke: InkStroke, t: Affine) = draw(scope, stroke.transformed(t, stroke.id))
}

val LocalStampPainter = androidx.compose.runtime.staticCompositionLocalOf<StampPainter?> { null }

/** A model stroke in page units, as the shared outline (used for previews and card images). */
fun DrawScope.drawModelStroke(stroke: InkStroke, stamps: StampPainter? = null) {
    if (stamps != null && app.anotelly.core.model.BrushIds.isStamp(stroke.brush.brushId)) {
        stamps.draw(this, stroke)
        return
    }
    val poly = StrokeOutline.polygon(stroke)
    if (poly.size < 6) return
    val p = Path()
    p.moveTo(poly[0], poly[1])
    var k = 2
    while (k < poly.size) { p.lineTo(poly[k], poly[k + 1]); k += 2 }
    p.close()
    val def = app.anotelly.core.ink.BrushCatalog.get(stroke.brush.brushId)
    val color = Color(withOpacity(stroke.brush.colorArgb, def.opacity))
    val marks = app.anotelly.core.ink.BrushMarks.marks(stroke)
    if (marks == null) {
        drawPath(p, color)
        return
    }
    // Brush and pencil: translucent base plus pressure-shaded strands.
    drawPath(p, color, alpha = marks.baseAlpha * color.alpha)
    for (r in marks.runs) {
        val line = Path()
        line.moveTo(r.points[0], r.points[1])
        var i = 2
        while (i < r.points.size) { line.lineTo(r.points[i], r.points[i + 1]); i += 2 }
        drawPath(line, color, alpha = r.alpha * color.alpha, style = Stroke(r.width, cap = androidx.compose.ui.graphics.StrokeCap.Butt, join = androidx.compose.ui.graphics.StrokeJoin.Round))
    }
}

/** Card tool: outlines of every card's front (Q, blue) and back (A, green) on visible pages. */
private fun DrawScope.drawCardRegions(editor: EditorState, density: Float) {
    val vp = editor.viewport
    fun side(c: app.anotelly.core.model.CardSide, color: Color, strong: Boolean) {
        val i = vp.layout.indexOf(c.pageId)
        if (i < 0) return
        val l = vp.pageToScreenX(i, c.x); val t = vp.pageToScreenY(i, c.y)
        val sz = androidx.compose.ui.geometry.Size(c.w * vp.scale, c.h * vp.scale)
        if (t > size.height || t + sz.height < 0f) return
        drawRect(color.copy(alpha = if (strong) 0.18f else 0.06f), Offset(l, t), sz)
        drawRect(color.copy(alpha = if (strong) 1f else 0.6f), Offset(l, t), sz, style = Stroke((if (strong) 2f else 1f) * density))
    }
    for (c in editor.state.cards) {
        side(c.front, Color(0xFF1E88E5), false)
        side(c.back, Color(0xFF43A047), false)
    }
    editor.cardFront?.let { side(it, Color(0xFF1E88E5), true) }
}
