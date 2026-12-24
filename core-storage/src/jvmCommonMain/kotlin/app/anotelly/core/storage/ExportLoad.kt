package app.anotelly.core.storage

import app.anotelly.core.model.NotebookState
import app.anotelly.core.model.PageSource
import kotlinx.coroutines.CoroutineDispatcher

/**
 * Loads notebook [id] for an export that runs on another thread (call this on the store thread): the strokes of a page
 * are read when the export reaches it, through the store thread [io], and the export lets go of each page
 * ([NotebookState.evict]) when it is written. So memory holds one page, not the whole notebook.
 */
fun NoteStore.loadForExport(id: String, io: CoroutineDispatcher): NotebookState {
    val gate = IoGate().also { it.markIoThread() }
    val state = load(id, lazy = true).state
    if (state.pageSource != null) state.pageSource = PageSource { pageId -> gate.run(io) { readPage(id, pageId).strokes } }
    return state
}
