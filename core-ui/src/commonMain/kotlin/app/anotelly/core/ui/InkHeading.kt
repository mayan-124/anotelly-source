package app.anotelly.core.ui

import app.anotelly.core.ink.recognition.ModelState
import app.anotelly.core.ink.recognition.HandwritingReader
import app.anotelly.core.ink.recognition.InkSegmenter
import app.anotelly.core.model.ElementKind
import app.anotelly.core.model.InkHeadings
import app.anotelly.core.model.PageElement
import app.anotelly.core.model.Rect
import app.anotelly.core.model.Stroke
import app.anotelly.core.model.oplog.HistoryKind
import app.anotelly.core.model.oplog.Operation
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** The handwriting of the selection that can become a heading, also when it is shown in a font. */
fun EditorState.headingInk(): List<Stroke> {
    val s = liveSelection() ?: return emptyList()
    val under = selectedInkText().flatMap { it.strokeIds.orEmpty() }.toHashSet()
    return convertibleInk() + if (under.isEmpty()) emptyList() else state.strokes(s.pageId).filter { it.id in under }
}

/** The heading the selected handwriting is, or belongs to. */
fun EditorState.inkHeading(): PageElement? {
    val s = liveSelection() ?: return null
    val ids = headingInk().mapTo(HashSet()) { it.id }
    return state.elements(s.pageId).firstOrNull { h -> h.type == ElementKind.InkHeading && h.strokeIds.orEmpty().any { it in ids } }
}

/** Puts the selected handwriting in the outline as [title] on [level] 1 to 3, or takes it out with null (one undo step). */
fun EditorState.setInkHeading(title: String, level: Int?) {
    val page = liveSelection()?.pageId ?: return
    val ink = headingInk(); if (ink.isEmpty()) return
    val ids = ink.mapTo(HashSet()) { it.id }
    val old = state.elements(page).filter { h -> h.type == ElementKind.InkHeading && h.strokeIds.orEmpty().any { it in ids } }
    val new = if (level == null || title.isBlank()) null else InkHeadings.of(ink, title, level, old.firstOrNull()?.id ?: app.anotelly.core.model.newId())
    val ops = old.filter { it.id != new?.id }.map { Operation.RemoveElement(page, it.id) } + listOfNotNull(new?.let { Operation.PutElement(page, it) })
    if (ops.isNotEmpty()) perform(ops, HistoryKind.Object, if (new == null) "Remove heading" else if (old.isEmpty()) "Make heading" else "Change heading")
}

/** The words of [ink], line by line with their places; null when nothing on this device can read it now. */
internal suspend fun AppState.readLines(ink: List<Stroke>): List<Pair<Rect, String>>? {
    val engine = recognizer ?: return null
    val tag = handwriting.language()
    val own = if (reader.reads(tag)) reader.get() else null
    if (own == null && engine.modelState(tag) != ModelState.Ready) return null
    val o = handwriting.readingOptions().copy(keepNumbers = false); val second = reader.second()
    return withContext(Dispatchers.Default) {
        HandwritingReader.read(engine, InkSegmenter.segment(ink, o.gapShare, o.pauseMs), o, own, second).map { l -> val m = l.line.metrics; Rect(m.left, m.top, m.right, m.bottom) to l.words.joinToString(" ") { it.text } }
    }
}
