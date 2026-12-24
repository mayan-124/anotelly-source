package app.anotelly.core.model.oplog

import app.anotelly.core.model.ElementKind
import app.anotelly.core.model.NotebookState

/**
 * What an undo step did. It picks the step's icon in the history panel and is stored (by [id])
 * in the history mark, so a reopened notebook shows the same list.
 */
enum class HistoryKind(val id: String) {
    Stroke("stroke"), Erase("erase"), Move("move"), Paste("paste"), Style("style"), Text("text"),
    Object("object"), Page("page"), Notebook("notebook"), Card("card"), Other("other");

    companion object {
        /** Unknown ids (written by a newer version) read as [Other]. */
        fun fromId(id: String?): HistoryKind = entries.firstOrNull { it.id == id } ?: Other
    }
}

/** What a [Operation.HistoryMark] records. */
enum class HistoryAction(val code: Int) {
    /** A new edit: the operations just before the mark, and how to undo them. Clears redo. */
    Step(0),
    /** The operations just before the mark undid the latest step. */
    Undo(1),
    /** The operations just before the mark redid the latest undone step. */
    Redo(2),
    /** The history was cleared: nothing before this can be undone any more. */
    Clear(3);

    companion object {
        fun fromCode(code: Int): HistoryAction? = entries.firstOrNull { it.code == code }
    }
}

/** One undoable step: what was done and how to reverse it. */
class HistoryStep(
    val kind: HistoryKind,
    /** Short description for the panel, e.g. "Delete page 3". */
    val label: String,
    val forward: List<Operation>,
    val inverse: List<Operation>,
    /** When the step was made (epoch ms); 0 if unknown. */
    val timestampMs: Long = 0L,
)

/** Undo and redo stacks read back from the operation log. [redo] ends with the next step to redo. */
class RestoredHistory(val undo: List<HistoryStep>, val redo: List<HistoryStep>, val incomplete: Boolean) {
    companion object {
        val Empty = RestoredHistory(emptyList(), emptyList(), false)
    }
}

object HistoryRebuild {
    /**
     * Replays the history marks of [entries] (log order; may be only the end of the log) into undo
     * and redo stacks of at most [limit] steps each. [RestoredHistory.incomplete] is true when a
     * mark refers to a step before the first entry: read more of the log and call again.
     *
     * Operations that are not part of any step (flashcard reviews, notebooks from before history
     * was saved) are skipped: they have no mark.
     */
    fun rebuild(entries: List<OpLogEntry>, limit: Int): RestoredHistory {
        val undo = ArrayDeque<HistoryStep>()
        val redo = ArrayDeque<HistoryStep>()
        var incomplete = false
        for ((i, e) in entries.withIndex()) {
            val m = e.op as? Operation.HistoryMark ?: continue
            when (m.action) {
                HistoryAction.Step -> {
                    val from = i - m.count
                    if (from < 0) {
                        incomplete = true
                    } else {
                        val forward = entries.subList(from, i).map { it.op }.filter { it !is Operation.HistoryMark }
                        undo.addLast(HistoryStep(m.kind, m.label, forward, m.inverse, e.timestampMs))
                    }
                    redo.clear()
                }
                HistoryAction.Undo -> {
                    val s = undo.removeLastOrNull()
                    if (s == null) incomplete = true else redo.addLast(s)
                }
                HistoryAction.Redo -> {
                    val s = redo.removeLastOrNull()
                    if (s == null) incomplete = true else undo.addLast(s)
                }
                HistoryAction.Clear -> { undo.clear(); redo.clear(); incomplete = false }
            }
        }
        val cap = limit.coerceAtLeast(0)
        while (undo.size > cap) undo.removeFirst()
        while (redo.size > cap) redo.removeFirst()
        return RestoredHistory(undo.toList(), redo.toList(), incomplete)
    }
}

/** Names and groups an edit for the history panel when the caller gave no description. */
object StepLabels {
    class Described(val kind: HistoryKind, val label: String)

    /** Describes [ops], about to be applied to [state] (call before applying: it looks at what exists). */
    fun describe(state: NotebookState, ops: List<Operation>): Described {
        val real = ops.filter { it !is Operation.PutAsset }
        if (real.isEmpty()) return Described(HistoryKind.Other, "Change")
        val pagesAdded = real.count { it is Operation.AddPage }
        real.firstOrNull { it is Operation.DeletePage }?.let { op ->
            val n = state.pageIndex((op as Operation.DeletePage).pageId) + 1
            return Described(HistoryKind.Page, if (n > 0) "Delete page $n" else "Delete page")
        }
        if (pagesAdded > 0) return Described(HistoryKind.Page, if (pagesAdded == 1) "Add page" else "Add $pagesAdded pages")
        if (real.any { it is Operation.MovePage }) return Described(HistoryKind.Page, "Move page")
        if (real.any { it is Operation.SetPageSize }) return Described(HistoryKind.Page, "Change page size")
        if (real.any { it is Operation.SetPagePaper }) return Described(HistoryKind.Page, "Change paper colour")
        if (real.any { it is Operation.SetPageTemplate }) return Described(HistoryKind.Page, "Change paper")
        real.filterIsInstance<Operation.EditMeta>().firstOrNull()?.let { m ->
            return Described(
                HistoryKind.Notebook,
                when (m.key) {
                    MetaKeys.TITLE -> "Rename notebook"
                    MetaKeys.DEFAULT_TEMPLATE, MetaKeys.DEFAULT_BACKGROUND -> "Paper for new pages"
                    else -> "Notebook setting"
                },
            )
        }
        real.firstOrNull { it is Operation.PutCard || it is Operation.RemoveCard }?.let { op ->
            val label = when (op) {
                is Operation.RemoveCard -> "Delete flashcard"
                is Operation.PutCard -> if (state.card(op.card.id) == null) "Add flashcard" else "Edit flashcard"
                else -> "Flashcard"
            }
            return Described(HistoryKind.Card, label)
        }
        val strokesAdded = real.count { it is Operation.AddStroke }
        val strokesErased = real.count { it is Operation.EraseStroke }
        val elementOps = real.filter { it is Operation.PutElement || it is Operation.RemoveElement }
        if (elementOps.isNotEmpty() && strokesAdded == 0 && strokesErased == 0) {
            val first = elementOps.first()
            val (pageId, id) = when (first) {
                is Operation.PutElement -> first.pageId to first.element.id
                is Operation.RemoveElement -> first.pageId to first.elementId
                else -> return Described(HistoryKind.Other, "Change")
            }
            val existing = state.element(pageId, id)
            val kind = (if (first is Operation.PutElement) first.element else existing)?.type ?: ElementKind.Unknown
            val noun = when (kind) {
                ElementKind.Tape -> "tape"
                ElementKind.Mask -> "hidden area"
                ElementKind.Text, ElementKind.InkText -> "text"
                ElementKind.Image -> "picture"
                ElementKind.Sticker -> "sticker"
                ElementKind.Shape -> "shape"
                ElementKind.Bookmark -> "bookmark"
                ElementKind.Table -> "table"
                ElementKind.Graph -> "graph"
                ElementKind.InkHeading -> "heading"
                ElementKind.Unknown -> "item"
            }
            val verb = when {
                first is Operation.RemoveElement -> "Remove"
                existing == null -> "Add"
                else -> "Edit"
            }
            val many = elementOps.size > 1
            return Described(
                if (kind == ElementKind.Text || kind == ElementKind.InkText) HistoryKind.Text else HistoryKind.Object,
                if (many) "$verb ${elementOps.size} ${noun}s" else "$verb $noun",
            )
        }
        if (strokesAdded > 0 && strokesErased == 0 && elementOps.isEmpty()) {
            return Described(HistoryKind.Stroke, if (strokesAdded == 1) "Stroke" else "$strokesAdded strokes")
        }
        if (strokesErased > 0 && strokesAdded == 0) return Described(HistoryKind.Erase, "Erase")
        return Described(HistoryKind.Other, "Edit")
    }
}
