package app.anotelly.core.model.oplog

import app.anotelly.core.model.NotebookState

/**
 * Inverse operations for undo. Undo never deletes log entries: it appends the inverse, so the
 * log stays append-only and replays to the same state.
 */
object Inverses {
    /** Operations that undo [op]; call before [op] is applied to [state]. */
    fun of(state: NotebookState, op: Operation): List<Operation> = when (op) {
        is Operation.AddStroke -> listOf(Operation.EraseStroke(op.pageId, op.stroke.id))
        is Operation.EraseStroke ->
            // The stroke goes back to where it was in the drawing order, not on top.
            state.stroke(op.pageId, op.strokeId)?.let { listOf(Operation.AddStroke(op.pageId, it, state.strokes(op.pageId).indexOfFirst { s -> s.id == it.id })) } ?: emptyList()
        is Operation.AddPage -> listOf(Operation.DeletePage(op.page.id))
        is Operation.DeletePage -> {
            val index = state.pageIndex(op.pageId)
            val page = state.page(op.pageId)
            if (page == null) emptyList()
            else listOf(Operation.AddPage(page, index)) +
                state.strokes(op.pageId).map { Operation.AddStroke(op.pageId, it) } +
                state.elements(op.pageId).map { Operation.PutElement(op.pageId, it) }
        }
        is Operation.MovePage -> {
            val from = state.pageIndex(op.pageId)
            if (from < 0) emptyList() else listOf(Operation.MovePage(op.pageId, from))
        }
        is Operation.SetPageTemplate ->
            state.page(op.pageId)?.let { listOf(Operation.SetPageTemplate(op.pageId, it.template, it.background)) } ?: emptyList()
        is Operation.SetPageSize ->
            state.page(op.pageId)?.let { listOf(Operation.SetPageSize(op.pageId, it.width, it.height)) } ?: emptyList()
        is Operation.SetPagePaper ->
            state.page(op.pageId)?.let { listOf(Operation.SetPagePaper(op.pageId, it.paper)) } ?: emptyList()
        is Operation.EditMeta -> {
            val m = state.meta
            val old: String? = when (op.key) {
                MetaKeys.TITLE -> m.title
                MetaKeys.DEFAULT_TEMPLATE -> m.defaultTemplate.id
                MetaKeys.FOLDER -> m.folderId
                MetaKeys.PAGE_SIZE -> MetaKeys.pageSizeValue(m.pageSize.width, m.pageSize.height)
                MetaKeys.PDF -> m.pdf?.let { MetaKeys.pdfValue(it.file, it.pageCount) }
                MetaKeys.DEFAULT_BACKGROUND -> m.defaultBackground
                MetaKeys.TAGS -> m.tags.takeIf { it.isNotEmpty() }?.joinToString("\n")
                MetaKeys.FAVORITE -> if (m.favorite) "1" else null
                MetaKeys.COVER -> m.cover
                MetaKeys.DEFAULT_PAPER -> MetaKeys.paperValue(m.defaultPaper)
                else -> if (op.key.startsWith(app.anotelly.core.model.audio.Recording.META)) m.audio[op.key.substringAfter(':')] else null
            }
            listOf(Operation.EditMeta(op.key, old))
        }
        is Operation.PutElement ->
            listOf(state.element(op.pageId, op.element.id)?.let { Operation.PutElement(op.pageId, it) } ?: Operation.RemoveElement(op.pageId, op.element.id))
        is Operation.RemoveElement ->
            state.element(op.pageId, op.elementId)?.let { listOf(Operation.PutElement(op.pageId, it)) } ?: emptyList()
        is Operation.PutCard -> listOf(state.card(op.card.id)?.let { Operation.PutCard(it) } ?: Operation.RemoveCard(op.card.id))
        is Operation.RemoveCard -> state.card(op.cardId)?.let { listOf(Operation.PutCard(it)) } ?: emptyList()
        // Assets are immutable and unused ones are harmless: adding one needs no undo.
        is Operation.PutAsset -> emptyList()
        is Operation.Unknown -> emptyList()
        is Operation.HistoryMark -> emptyList()
    }
}
