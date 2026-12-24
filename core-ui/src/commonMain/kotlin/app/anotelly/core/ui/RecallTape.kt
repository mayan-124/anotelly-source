package app.anotelly.core.ui

import app.anotelly.core.ui.design.DsIcon
import app.anotelly.core.ui.design.DsGlyph
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import app.anotelly.core.ui.design.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import app.anotelly.core.model.ElementKind
import app.anotelly.core.model.PageElement
import app.anotelly.core.model.Rect
import app.anotelly.core.model.oplog.Operation
import kotlin.math.roundToInt
import kotlin.math.sqrt

// ---- State and edits (shared by both platforms, unit-tested) ----

/** A selected tape: its page and element id. */
data class TapeRef(val pageId: String, val id: String)

/** One row of the Recall menu's tape list. */
data class TapeRow(val pageId: String, val pageIndex: Int, val tape: PageElement, val lifted: Boolean)

/** Thinnest and thickest tape strip (its short side), page units. */
const val TAPE_MIN_WIDTH = MIN_AREA_SIDE
const val TAPE_MAX_WIDTH = 120f

/** The one-line hint shown the first time a tape is laid. */
const val TAPE_FIRST_HINT = "Tap tape to lift it or select it. Delete it from its bar, with the eraser, or from the Recall menu."

/** The in-app explanation in the Recall menu. */
const val TAPE_HELP = "Lay tape over answers with the Tape tool, then tap it to peek. " +
    "Tap a tape to select it: its bar lifts or covers it, changes its colour and width, or deletes it. " +
    "The eraser removes tape too. Undo brings back anything removed."

/** Human name of a tape colour (for the list). */
fun tapeColorName(argb: Int): String = when (TAPE_COLORS.indexOf(argb)) {
    0 -> "Yellow"; 1 -> "Green"; 2 -> "Blue"; 3 -> "Pink"; 4 -> "Purple"; 5 -> "Grey"
    else -> ColorGridHex(argb)
}

private fun ColorGridHex(argb: Int) = app.anotelly.core.ink.ColorGrid.toHex(argb)

/** The selected tape, or null if none is selected or it no longer exists. */
fun EditorState.selectedTapeElement(): PageElement? {
    val r = selectedTape ?: return null
    return elements(r.pageId).firstOrNull { it.id == r.id && it.type == ElementKind.Tape }
}

/** Topmost tape at ([x], [y]) on [pageId]. */
fun EditorState.tapeAt(pageId: String, x: Float, y: Float): PageElement? =
    elements(pageId).lastOrNull { it.type == ElementKind.Tape && it.contains(x, y) }

/** Every tape in the notebook, in page order then drawing order. */
fun EditorState.allTapes(): List<TapeRow> = pages.flatMapIndexed { i, p ->
    elements(p.id).filter { it.type == ElementKind.Tape }.map { TapeRow(p.id, i, it, it.id in revealed) }
}

/** Lifts ([lift] true) or covers one tape. A study action: not saved, not an undo step. */
fun EditorState.setTapeLifted(id: String, lift: Boolean) {
    revealed = if (lift) revealed + id else revealed - id
    requestRedraw()
}

/** Lifts or covers several strips at once. */
fun EditorState.setTapesLifted(rows: List<TapeRow>, lift: Boolean) {
    val ids = rows.map { it.tape.id }.toSet()
    revealed = if (lift) revealed + ids else revealed - ids
    requestRedraw()
}

/** Deletes one tape (one undo step). */
fun EditorState.deleteTape(pageId: String, id: String) {
    if (selectedTape?.id == id) selectedTape = null
    perform(listOf(Operation.RemoveElement(pageId, id)))
}

/** Gives a tape another colour (one undo step). */
fun EditorState.recolorTape(pageId: String, id: String, argb: Int) {
    val e = elements(pageId).firstOrNull { it.id == id } ?: return
    if (e.color == argb) return
    perform(listOf(Operation.PutElement(pageId, e.copy(color = argb))))
}

/** Gives a tape another pattern (one undo step). */
fun EditorState.patternTape(pageId: String, id: String, pattern: app.anotelly.core.model.TapePattern) {
    val e = elements(pageId).firstOrNull { it.id == id } ?: return
    val name = pattern.id.takeIf { pattern != app.anotelly.core.model.TapePattern.Paper }
    if (e.name == name) return
    perform(listOf(Operation.PutElement(pageId, e.copy(name = name))), app.anotelly.core.model.oplog.HistoryKind.Object, "Tape pattern")
}

/** The strip's width: its short side, page units. */
val PageElement.tapeWidth: Float get() = minOf(w, h)

/**
 * Sets a tape's width (its short side) to [width], clamped to [TAPE_MIN_WIDTH]..[TAPE_MAX_WIDTH],
 * and to the strip's length, keeping its centre and its length (one undo step).
 */
fun EditorState.resizeTape(pageId: String, id: String, width: Float) {
    val e = elements(pageId).firstOrNull { it.id == id } ?: return
    // Never wider than the strip is long, so it keeps its direction.
    val v = width.coerceIn(TAPE_MIN_WIDTH, maxOf(TAPE_MIN_WIDTH, minOf(TAPE_MAX_WIDTH, maxOf(e.w, e.h))))
    val n = if (e.h <= e.w) e.copy(y = e.centerY - v / 2f, h = v) else e.copy(x = e.centerX - v / 2f, w = v)
    if (n == e) return
    perform(listOf(Operation.PutElement(pageId, n)))
}

/** The next width step for the bar's − and + (finer for thin tape). */
fun tapeWidthStep(w: Float, up: Boolean): Float {
    val step = if (w < 16f || (!up && w <= 16f)) 2f else if (w < 40f || (!up && w <= 40f)) 4f else 10f
    // Snap to the step grid, so a dragged width like 20.6 goes to 24 or 20, not 24.6.
    val k = w / step
    val next = if (up) (kotlin.math.floor(k + 1e-3f) + 1f) * step else (kotlin.math.ceil(k - 1e-3f) - 1f) * step
    return next.coerceIn(TAPE_MIN_WIDTH, TAPE_MAX_WIDTH)
}

/** Removes every tape on [pageId], or in the whole notebook when null, as one undo step. Returns how many. */
fun EditorState.removeAllTape(pageId: String?): Int {
    val rows = allTapes().filter { pageId == null || it.pageId == pageId }
    if (rows.isEmpty()) return 0
    selectedTape = null
    perform(rows.map { Operation.RemoveElement(it.pageId, it.tape.id) })
    return rows.size
}

/** Called when a tape has been laid: select it and, the first time ever, show the hint. */
internal fun EditorState.onTapeLaid(pageId: String, id: String) {
    selectedTape = TapeRef(pageId, id)
    if (!tapeHintSeen) {
        tapeHintSeen = true
        hint = TAPE_FIRST_HINT
        onTapeHintShown?.invoke()
    }
}

/**
 * Tapes on [pageId] touched by an eraser of [radius] moving from ([x0], [y0]) to ([x1], [y1]),
 * page units: the eraser's circle overlapping the (rotated) tape anywhere along the segment.
 */
fun EditorState.tapesHitAlong(pageId: String, x0: Float, y0: Float, x1: Float, y1: Float, radius: Float): List<PageElement> {
    val tapes = elements(pageId).filter { it.type == ElementKind.Tape }
    if (tapes.isEmpty()) return emptyList()
    val dx = x1 - x0; val dy = y1 - y0
    val len = sqrt(dx * dx + dy * dy)
    val n = maxOf(1, kotlin.math.ceil(len / maxOf(radius / 2f, 0.01f)).toInt())
    return tapes.filter { e ->
        (0..n).any { k ->
            val t = k / n.toFloat()
            touches(e, x0 + dx * t, y0 + dy * t, radius)
        }
    }
}

/** Whether a circle at ([x], [y]) of radius [r] overlaps element [e]'s (rotated) box. */
internal fun touches(e: PageElement, x: Float, y: Float, r: Float): Boolean {
    val c = kotlin.math.cos(-e.rotation); val s = kotlin.math.sin(-e.rotation)
    val px = x - e.centerX; val py = y - e.centerY
    val lx = kotlin.math.abs(px * c - py * s); val ly = kotlin.math.abs(px * s + py * c)
    val ox = maxOf(0f, lx - e.w / 2f); val oy = maxOf(0f, ly - e.h / 2f)
    return ox * ox + oy * oy <= r * r
}

// ---- UI ----

/**
 * Over the page canvas: the selected tape's bar and the one-line hint. Lives in the page area's
 * box (same origin as the canvas). On Windows the bar's rectangle is published as
 * [EditorState.blockedRect] so pen taps on it do not reach the page under it.
 */
@Composable
fun BoxScope.PageOverlays(editor: EditorState) {
    TapeBar(editor)
    val h = editor.hint
    if (h != null) {
        LaunchedEffect(h) {
            kotlinx.coroutines.delay(6000)
            if (editor.hint == h) editor.hint = null
        }
        Surface(
            tonalElevation = 6.dp, shadowElevation = 4.dp, shape = RoundedCornerShape(8.dp),
            color = MaterialTheme.colorScheme.inverseSurface,
            modifier = Modifier.align(Alignment.BottomCenter).padding(16.dp).clickable { editor.hint = null },
        ) {
            Text(h, color = MaterialTheme.colorScheme.inverseOnSurface, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp))
        }
    }
}

@Composable
private fun TapeBar(editor: EditorState) {
    val tape = editor.selectedTapeElement()
    val ref = editor.selectedTape
    @Suppress("UNUSED_EXPRESSION") editor.version // redraw when content or the view changes
    if (tape == null || ref == null || editor.tools.tool != Tool.Tape) {
        editor.blockedRect = null
        return
    }
    val vp = editor.viewport
    val i = vp.layout.indexOf(ref.pageId)
    if (i < 0) { editor.blockedRect = null; return }
    val b = tape.bounds
    val left = vp.pageToScreenX(i, b.left)
    val top = vp.pageToScreenY(i, b.top)
    val bottom = vp.pageToScreenY(i, b.bottom)
    val density = LocalDensity.current.density
    val barH = 44f * density
    // Above the tape; below it when there is no room above.
    val y = if (top - barH - 6f * density >= 0f) top - barH - 6f * density else bottom + 6f * density
    val x = left.coerceAtLeast(0f)
    val lifted = tape.id in editor.revealed
    Surface(
        tonalElevation = 6.dp, shadowElevation = 6.dp, shape = RoundedCornerShape(10.dp),
        modifier = Modifier
            .offset { IntOffset(x.roundToInt(), y.roundToInt()) }
            .onGloballyPositioned { c ->
                val p = c.positionInParent()
                editor.blockedRect = Rect(p.x, p.y, p.x + c.size.width, p.y + c.size.height)
            },
    ) {
        Row(Modifier.padding(horizontal = 4.dp).heightIn(min = 40.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            TextButton(onClick = { editor.setTapeLifted(tape.id, !lifted) }) { Text(if (lifted) "Cover" else "Lift") }
            for (c in TAPE_COLORS) {
                val sel = c == tape.color
                Box(
                    Modifier.size(22.dp)
                        .border(if (sel) 3.dp else 1.dp, if (sel) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant, CircleShape)
                        .clickable { editor.recolorTape(ref.pageId, tape.id, c) }
                        .padding(3.dp)
                        .background(Color(c), CircleShape),
                )
            }
            Box {
                var open by remember { mutableStateOf(false) }
                TextButton(onClick = { open = true }) { Text(app.anotelly.core.model.TapePattern.of(tape).label) }
                LayerMenu(open, { open = false }) {
                    for (p in app.anotelly.core.model.TapePattern.entries) androidx.compose.material3.DropdownMenuItem(text = { Text(p.label) }, onClick = {
                        open = false
                        editor.patternTape(ref.pageId, tape.id, p)
                        editor.tools.tapePattern = p.id.takeIf { p != app.anotelly.core.model.TapePattern.Paper }
                    })
                }
            }
            TextButton(onClick = { editor.resizeTape(ref.pageId, tape.id, tapeWidthStep(tape.tapeWidth, up = false)) }, enabled = tape.tapeWidth > TAPE_MIN_WIDTH) { Text("−") }
            Text(formatWidth((tape.tapeWidth * 10f).roundToInt() / 10f), style = MaterialTheme.typography.labelLarge)
            TextButton(onClick = { editor.resizeTape(ref.pageId, tape.id, tapeWidthStep(tape.tapeWidth, up = true)) }, enabled = tape.tapeWidth < TAPE_MAX_WIDTH) { Text("+") }
            TextButton(onClick = { editor.deleteTape(ref.pageId, tape.id) }) { Text("Delete", color = MaterialTheme.colorScheme.error) }
            TextButton(onClick = { editor.selectedTape = null }) { DsGlyph(DsIcon.Close, "Close") }
        }
    }
}

/** What a remove-all confirmation is about. */
private enum class RemoveScope { Page, Notebook }
