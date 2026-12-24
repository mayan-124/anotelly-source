package app.anotelly.core.ui

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import app.anotelly.core.storage.NotebookSession
import app.anotelly.core.storage.NotebookSummary

data class NoteTab(val id: String, val title: String)

/** Pictures of a PDF notebook's pages for a view that is not the writing page. */
class PdfPages(val image: (page: Int, widthPx: Float) -> ImageBitmap?, val close: () -> Unit)

/**
 * The notebooks kept at hand as tabs, and the one shown beside the page (docs/features/tabs-and-split.md). Only the notebook written in is
 * open for writing; the one beside it is read from storage and never changed.
 */
@Stable
class OpenBooks(private val app: AppState) {
    var tabs by mutableStateOf(emptyList<NoteTab>())
        private set
    /** The notebook beside the page, or null. The same notebook as the one being written in shares its pages. */
    var side by mutableStateOf<EditorState?>(null)
        private set
    /** The page of [side] to start at. */
    internal var sideStart = 0
    /** A page the side should scroll to, once. */
    internal var sideJump by mutableStateOf<Int?>(null)
    var share by mutableStateOf(0.45f)
        private set
    /** The pane is before the page (left or above) instead of after it. */
    var sideFirst by mutableStateOf(false)
        private set
    /** Asks which notebook: for a tab, or for the side. */
    var picking by mutableStateOf<Pick?>(null)
    enum class Pick { Tab, Side }

    /** The platform's PDF pages for a notebook. */
    var pdfPages: ((EditorState) -> PdfPages?)? = null

    suspend fun load() {
        val saved = app.onStore { Triple(getSetting(KEY), getSetting(SHARE), getSetting(FIRST)) }
        val ids = saved.first.orEmpty().split(',').filter { it.isNotEmpty() }
        val books = app.onStore { val gone = trashed().map { it.id }.toSet(); ids.filter { it !in gone }.mapNotNull { summary(it) } }
        tabs = books.map { NoteTab(it.id, it.title) }.take(MAX)
        share = saved.second?.toFloatOrNull()?.coerceIn(0.2f, 0.8f) ?: 0.45f
        sideFirst = saved.third == "true"
    }

    private fun keep(next: List<NoteTab>) { if (next == tabs) return; tabs = next; app.settings.saveRaw(KEY, next.joinToString(",") { it.id }) }

    /** [id] was opened: it gets a tab, or its tab the new title. */
    internal fun opened(id: String, title: String) {
        val at = tabs.indexOfFirst { it.id == id }
        keep(if (at >= 0) tabs.toMutableList().also { it[at] = NoteTab(id, title) } else (tabs + NoteTab(id, title)).takeLast(MAX))
        if (side?.notebookId == id) closeSide()
    }
    internal fun renamed(id: String, title: String) = keep(tabs.map { if (it.id == id) it.copy(title = title) else it })
    /** Notebooks that were deleted or locked lose their tabs. */
    fun forget(ids: Collection<String>) { keep(tabs.filter { it.id !in ids }); if (side?.notebookId in ids) closeSide() }

    fun show(id: String) { if (app.editor?.notebookId != id && !app.busy) app.switchTo(id) }
    fun step(by: Int) {
        val now = tabs.indexOfFirst { it.id == app.editor?.notebookId }
        if (tabs.size > 1 && now >= 0) show(tabs[(now + by).mod(tabs.size)].id)
    }
    fun move(from: Int, to: Int) { if (from in tabs.indices && to in tabs.indices) keep(tabs.toMutableList().also { it.add(to, it.removeAt(from)) }) }
    fun closeTab(id: String) {
        val at = tabs.indexOfFirst { it.id == id }
        if (at < 0) return
        val rest = tabs.filter { it.id != id }
        keep(rest)
        if (app.editor?.notebookId == id) rest.getOrNull(minOf(at, rest.size - 1))?.let { show(it.id) } ?: app.closeNotebook()
    }
    fun closeOthers(id: String) = keep(tabs.filter { it.id == id })

    // ---- Beside the page ----

    fun openSide(id: String, page: Int = 0) {
        val main = app.editor ?: return
        sideStart = page
        if (id == main.notebookId) { closeSide(); side = main; return }
        if (side?.notebookId == id) return
        if (app.vault.isLocked(id)) { app.message = "Unlock that notebook first."; return }
        app.hold(id)
        app.launch {
            val book = try { app.onStore { load(id, lazy = true) } } catch (e: Exception) { app.drop(id); throw e }
            closeSide()
            val session = NotebookSession(app.store, book, app.appScope, app.io, app.clock, pageBudgetBytes = app.heapLimitBytes / PAGE_BUDGET_DIVISOR / 2)
            side = EditorState(session, app.appScope, null, 1)
        }
    }

    fun closeSide() {
        val s = side ?: return
        side = null
        // The shared one belongs to the page it is written on.
        if (s !== app.editor) app.launch { try { s.session.close() } finally { app.drop(s.notebookId) } }
    }

    /** Writes in the notebook beside the page, and shows this one beside it. */
    fun swap(sidePage: Int) {
        val main = app.editor ?: return
        val other = side ?: return
        val page = main.viewport.currentPage
        if (other === main) { sideStart = page; main.viewport.animateToPage(sidePage, animated = false); side = null; side = main; return }
        val back = main.notebookId; val to = other.notebookId
        closeSide()
        app.switchTo(to)
        app.launch { while (app.busy) kotlinx.coroutines.delay(20); if (app.editor?.notebookId == to) { app.editor?.viewport?.scrollToPage(sidePage); openSide(back, page) } }
    }

    fun resize(to: Float) { share = to.coerceIn(0.2f, 0.8f) }
    fun saveShare() = app.settings.saveRaw(SHARE, share.toString())
    fun turn() { sideFirst = !sideFirst; app.settings.saveRaw(FIRST, sideFirst.toString()) }

    /** The notebooks offered by the picker, the latest opened first. */
    suspend fun choices(): List<NotebookSummary> = app.onStore { notebooks() }.sortedByDescending { maxOf(it.openedAt, it.modifiedAt) }

    companion object { const val MAX = 12; private const val KEY = "tabs.v1"; private const val SHARE = "split.share"; private const val FIRST = "split.first" }
}
