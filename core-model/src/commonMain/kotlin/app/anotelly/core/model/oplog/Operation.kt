package app.anotelly.core.model.oplog

import app.anotelly.core.model.Asset
import app.anotelly.core.model.Flashcard
import app.anotelly.core.model.PageElement
import app.anotelly.core.model.PageInfo
import app.anotelly.core.model.Stroke
import app.anotelly.core.model.Template

/** One edit. Every edit is appended to the operation log; page state is the log replayed. */
sealed interface Operation {
    /**
     * [index]: where in the page's drawing order the stroke goes, or -1 for the top. Undoing an
     * erase uses it to put the stroke back in its old place (trailing field of op type 1).
     */
    data class AddStroke(val pageId: String, val stroke: Stroke, val index: Int = -1) : Operation
    data class EraseStroke(val pageId: String, val strokeId: String) : Operation
    data class AddPage(val page: PageInfo, val index: Int) : Operation
    data class MovePage(val pageId: String, val toIndex: Int) : Operation
    data class DeletePage(val pageId: String) : Operation
    /** [background]: the image asset when [template] is [Template.Custom] (format 2, trailing field). */
    data class SetPageTemplate(val pageId: String, val template: Template, val background: String? = null) : Operation
    /**
     * Changes the size of one page (op type 14). The writing and elements stay where they are
     * (top-left anchored); a caller that wants them scaled or centred adds ops for that.
     */
    data class SetPageSize(val pageId: String, val width: Float, val height: Float) : Operation
    /** Changes one page's paper colour, null for the normal paper (op type 15; older readers keep it as [Unknown]). */
    data class SetPagePaper(val pageId: String, val paper: Int?) : Operation
    /** Adds a page element, or replaces the one with the same id (format v2). */
    data class PutElement(val pageId: String, val element: PageElement) : Operation
    data class RemoveElement(val pageId: String, val elementId: String) : Operation
    /** Adds a flashcard or replaces the one with the same id, e.g. after a review (format v2). */
    data class PutCard(val card: Flashcard) : Operation
    data class RemoveCard(val cardId: String) : Operation
    /** Stores a file in the notebook (format 2). Assets are never changed or removed by an edit. */
    data class PutAsset(val asset: Asset) : Operation
    /** Notebook-level metadata. Known keys are in [MetaKeys]; unknown keys are kept and ignored. */
    data class EditMeta(val key: String, val value: String?) : Operation

    /**
     * History marker (op type 13): changes nothing on the page. It follows the [count] operations
     * of one step, undo or redo, so the undo and redo stacks can be rebuilt when the notebook is
     * opened again. [inverse] (for [HistoryAction.Step] only) is how to undo the step. Older
     * readers keep it as [Unknown] and ignore it.
     */
    data class HistoryMark(
        val action: HistoryAction,
        val kind: HistoryKind,
        val label: String,
        val count: Int,
        val inverse: List<Operation> = emptyList(),
    ) : Operation

    /** An operation type this reader does not know. Kept so it survives a re-save; ignored on replay. */
    class Unknown(val type: Int, val body: ByteArray) : Operation {
        override fun equals(other: Any?) = other is Unknown && type == other.type && body.contentEquals(other.body)
        override fun hashCode() = type * 31 + body.contentHashCode()
    }
}

object MetaKeys {
    const val TITLE = "title"
    const val DEFAULT_TEMPLATE = "defaultTemplate"
    const val FOLDER = "folderId"
    /** Value "width x height" in page units, e.g. "595.0x842.0". */
    const val PAGE_SIZE = "pageSize"
    /** Value "pageCount:file", or null to remove the PDF background. */
    const val PDF = "pdf"
    /** Background asset id for new custom pages (format 2). */
    const val DEFAULT_BACKGROUND = "defaultBackground"
    /** Library tags, one per line (format 2). */
    const val TAGS = "tags"
    /** "1" when the notebook is a favourite, null otherwise (format 2). */
    const val FAVORITE = "favorite"
    /** The chosen cover, "style:RRGGBB", or null for the default. Readers that do not know the key skip it. */
    const val COVER = "cover"
    /** Paper colour of new pages as "RRGGBB", or null for the normal paper. */
    const val DEFAULT_PAPER = "defaultPaper"

    fun paperValue(rgb: Int?): String? = rgb?.let { (it and 0xFFFFFF).toString(16).padStart(6, '0').uppercase() }
    fun paperOf(value: String?): Int? = value?.takeIf { it.length == 6 }?.toIntOrNull(16)

    fun pageSizeValue(w: Float, h: Float) = "${w}x$h"
    fun pdfValue(file: String, pageCount: Int) = "$pageCount:$file"
}

/** A log entry: who made the edit ([deviceId] + per-device [counter]) and when. */
data class OpLogEntry(
    val deviceId: String,
    val counter: Long,
    val timestampMs: Long,
    val op: Operation,
)
