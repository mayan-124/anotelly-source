package app.anotelly.core.ui

import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import app.anotelly.core.model.CardSide
import app.anotelly.core.model.Flashcard
import app.anotelly.core.model.Grade
import app.anotelly.core.model.Srs
import app.anotelly.core.model.newId
import app.anotelly.core.model.oplog.Operation
import kotlin.math.min

// ---- Editing (UI thread) ----

fun EditorState.addCard(front: CardSide, back: CardSide, now: Long = session.clock()): Flashcard {
    val c = Flashcard(newId(), front, back, createdAt = now)
    perform(listOf(Operation.PutCard(c)))
    return c
}

/** Records a review. Reviews are saved but are not undo steps. */
fun EditorState.gradeCard(card: Flashcard, grade: Grade, now: Long = session.clock()): Flashcard {
    val graded = Srs.grade(state.card(card.id) ?: card, grade, now)
    performWithoutUndo(listOf(Operation.PutCard(graded)))
    return graded
}

fun EditorState.deleteCard(id: String) {
    perform(listOf(Operation.RemoveCard(id)))
}

// ---- UI ----

private fun page(editor: EditorState, c: Flashcard) = editor.pages.indexOfFirst { it.id == c.front.pageId }

// Bound the full-page thumbnail request when a small card crop is shown at high magnification.
private const val CARD_PDF_MAX_REQUEST_WIDTH = 1440f

/** Renders the selected page region, layering notebook content over its PDF background without editor overlays. */
@Composable
fun PageRegion(editor: EditorState, side: CardSide, modifier: Modifier = Modifier) {
    val stamps = LocalStampPainter.current
    val painter = rememberElementPainter(editor)
    val paper = LocalPaperColors.current
    val outline = MaterialTheme.colorScheme.outlineVariant
    Box(modifier.border(1.dp, outline)) {
        Canvas(Modifier.matchParentSize()) {
            @Suppress("UNUSED_EXPRESSION") editor.version
            val page = editor.state.page(side.pageId) ?: return@Canvas
            val s = min(size.width / side.w, size.height / side.h)
            if (!s.isFinite() || s <= 0f) return@Canvas
            val left = (size.width - side.w * s) / 2
            val top = (size.height - side.h * s) / 2
            val ox = left - side.x * s
            val oy = top - side.y * s
            clipRect(left, top, left + side.w * s, top + side.h * s) { drawPagePart(editor, painter, stamps, paper, page, side.rect, ox, oy, s) }
        }
    }
}

/** What lies in [area] (page units) of [page], as it looks without the marks of editing: the page's corner is at ([ox], [oy]), [s] pixels a unit. */
internal fun DrawScope.drawPagePart(editor: EditorState, painter: ElementPainter, stamps: StampPainter?, paper: PaperColors, page: app.anotelly.core.model.PageInfo, area: app.anotelly.core.model.Rect, ox: Float, oy: Float, s: Float) {
    val sheet = paper.forPage(page); val left = ox + area.left * s; val top = oy + area.top * s; val height = area.height * s
    drawRect(sheet.paper, Offset(left, top), Size(area.width * s, height))
    page.pdfPageIndex?.let { index ->
        val width = page.width * s
        editor.pdfThumbnail?.invoke(index, width.coerceIn(1f, CARD_PDF_MAX_REQUEST_WIDTH))?.let { image ->
            // The same page transform as the ink; the outer clip limits it to this part.
            withTransform({ translate(ox, oy); scale(width / image.width, page.height * s / image.height, Offset.Zero) }) { drawImage(image, dstSize = IntSize(image.width, image.height), filterQuality = FilterQuality.Medium) }
        }
    }
    drawTemplate(page.template, page.width, page.height, ox, oy, s, sheet, visibleTop = top, visibleBottom = top + height)
    drawPageElements(editor, painter, page.id, ox, oy, s, ElementLayer.Below, includeEditorOverlays = false)
    withTransform({ translate(ox, oy); scale(s, s, Offset.Zero) }) {
        for (st in app.anotelly.core.model.PaintOrder.of(editor.state.visibleStrokes(page.id))) if (st.bounds().intersects(area)) drawModelStroke(st, stamps)
    }
    drawPageElements(editor, painter, page.id, ox, oy, s, ElementLayer.Above, includeEditorOverlays = false)
}
