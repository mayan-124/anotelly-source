package app.anotelly.core.ui

import app.anotelly.core.model.oplog.HistoryKind
import app.anotelly.core.model.oplog.HistoryStep
import app.anotelly.core.model.oplog.Operation
import app.anotelly.core.model.oplog.RestoredHistory

/**
 * Undo and redo stacks of an open notebook. Edits made between [beginGroup] and [endGroup] (one
 * eraser gesture) become a single step. A new edit clears redo; nothing else does.
 *
 * At most [limit] steps are kept in each stack. The notebook's operation log keeps every
 * operation, so the limit only decides how far back undo reaches: raising it and reopening the
 * notebook brings older steps back.
 */
class UndoHistory(limit: Int = DEFAULT_LIMIT) {
    private val undo = ArrayDeque<HistoryStep>()
    private val redo = ArrayDeque<HistoryStep>()

    private class Group(val kind: HistoryKind, val label: String) {
        val forward = ArrayList<Operation>()
        val inverse = ArrayList<Operation>()
    }
    private var group: Group? = null

    /** Most steps kept in the undo stack (and in the redo stack). */
    var limit: Int = limit.coerceIn(MIN_LIMIT, MAX_LIMIT)
        set(v) {
            field = v.coerceIn(MIN_LIMIT, MAX_LIMIT)
            trim()
        }

    /** How many new steps were made so far (undo and redo do not count). */
    var recorded = 0L
        private set

    val canUndo get() = undo.isNotEmpty()
    val canRedo get() = redo.isNotEmpty()
    val undoCount get() = undo.size
    val redoCount get() = redo.size

    /** Steps that can be undone, oldest first. */
    fun undoSteps(): List<HistoryStep> = undo.toList()

    /** Steps that can be redone, the next one first. */
    fun redoSteps(): List<HistoryStep> = redo.asReversed().toList()

    fun peekUndo(): HistoryStep? = undo.lastOrNull()
    fun peekRedo(): HistoryStep? = redo.lastOrNull()

    /**
     * Records an edit and clears redo. Inside a group the edit joins the group's step and null is
     * returned; otherwise the new step is returned (so the caller can log it).
     */
    fun record(forward: List<Operation>, inverse: List<Operation>, kind: HistoryKind, label: String, timestampMs: Long): HistoryStep? {
        redo.clear()
        val g = group
        if (g != null) {
            g.forward.addAll(forward)
            g.inverse.addAll(0, inverse)
            return null
        }
        return HistoryStep(kind, label, forward, inverse, timestampMs).also(::push)
    }

    fun beginGroup(kind: HistoryKind, label: String) {
        group = Group(kind, label)
    }

    /** Closes the group; returns its step, or null when nothing was done in it. */
    fun endGroup(timestampMs: Long): HistoryStep? {
        val g = group ?: return null
        group = null
        if (g.forward.isEmpty()) return null
        return HistoryStep(g.kind, g.label, g.forward, g.inverse, timestampMs).also(::push)
    }

    val inGroup get() = group != null

    fun popUndo(): HistoryStep? = undo.removeLastOrNull()
    fun popRedo(): HistoryStep? = redo.removeLastOrNull()
    fun pushRedo(s: HistoryStep) { redo.addLast(s) }
    fun pushUndo(s: HistoryStep) {
        undo.addLast(s)
        trim()
    }

    fun clear() {
        undo.clear()
        redo.clear()
        group = null
    }

    /** Replaces both stacks with [restored] (a notebook that was just opened). */
    fun restore(restored: RestoredHistory) {
        clear()
        undo.addAll(restored.undo)
        redo.addAll(restored.redo)
        trim()
    }

    private fun push(s: HistoryStep) {
        pushUndo(s)
        recorded++
    }

    private fun trim() {
        while (undo.size > limit) undo.removeFirst()
        while (redo.size > limit) redo.removeFirst()
    }

    companion object {
        const val DEFAULT_LIMIT = 200
        const val MIN_LIMIT = 10
        const val MAX_LIMIT = 2000

        /** The depths offered in Settings. */
        val CHOICES = listOf(50, 100, 200, 500, 1000)
    }
}
