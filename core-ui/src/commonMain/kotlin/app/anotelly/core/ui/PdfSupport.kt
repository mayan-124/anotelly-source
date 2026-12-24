package app.anotelly.core.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.anotelly.core.model.ElementKind
import app.anotelly.core.model.OutlineItem
import app.anotelly.core.model.PageElement
import app.anotelly.core.model.PdfHit
import app.anotelly.core.model.PdfPageText
import app.anotelly.core.model.PdfSearch
import app.anotelly.core.model.bookmarks
import app.anotelly.core.model.newBookmark
import app.anotelly.core.model.oplog.HistoryKind
import app.anotelly.core.model.oplog.Operation
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Reads one PDF file's text and outline. Blocking; one reader is used by one thread at a time. */
interface PdfTextReader : AutoCloseable {
    val pageCount: Int
    /** The text of PDF page [index] with the place of each character; empty for a page without text. */
    fun pageText(index: Int): PdfPageText
    /** The outline (table of contents), flat, in reading order; empty when the PDF has none. */
    fun outline(): List<OutlineItem>
}

/** Opens readers on the notebook's PDF. The platforms implement it (PDFBox on both). */
fun interface PdfTextSource {
    fun open(): PdfTextReader
}

enum class PdfTab(val label: String) { Search("Search"), Outline("Outline"), Bookmarks("Bookmarks") }

/**
 * Search of the notebook's PDF text. [search] runs on a background thread, page by page, and
 * shows matches as they are found; a new search or [clear] cancels the running one. Page text is
 * kept (up to [CACHE_CHARS] characters) so a second search of the same document is quick.
 */
class PdfSearchState(private val editor: EditorState) {
    var query by mutableStateOf("")
    var matchCase by mutableStateOf(false)
    var wholeWords by mutableStateOf(false)
    var hits by mutableStateOf<List<PdfHit>>(emptyList())
        private set
    var current by mutableIntStateOf(-1)
        private set
    var running by mutableStateOf(false)
        private set
    var pagesDone by mutableIntStateOf(0)
        private set
    var pagesTotal by mutableIntStateOf(0)
        private set
    /** The PDF has no text to search (a scan); known after a search that read every page. */
    var noText by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set

    private var job: Job? = null
    private var generation = 0L
    private val liveInk = SearchPage.LiveScope(editor.state)
    var pageOnly by mutableStateOf(false)
    fun pageIndex(hit: PdfHit): Int? = if (hit.pageId == null) editor.pageOfPdfPage(hit.pdfPage)
        else editor.pages.indexOfFirst { it.id == hit.pageId }.takeIf { it >= 0 }
    private val cache = HashMap<Int, PdfPageText>()
    private var cacheChars = 0L

    val hasHits get() = hits.isNotEmpty()

    fun search() {
        job?.cancel()
        val token = ++generation
        val app = editor.searchApp
        val scopePage = if (pageOnly) editor.pages.getOrNull(editor.viewport.currentPage) else null
        val source = editor.pdfText
        val q = query
        hits = emptyList(); current = -1; pagesDone = 0; noText = false; error = null
        if ((source == null && app == null) || q.isBlank()) { running = false; return }
        running = true
        val caseSensitive = matchCase
        val words = wholeWords
        job = editor.scope.launch {
            var reader: PdfTextReader? = null
            try {
                val found = ArrayList<PdfHit>()
                fun publish() {
                    val selected = hits.getOrNull(current)
                    hits = found.sortedBy { it.matchRank }
                    if (selected != null) current = hits.indexOf(selected)
                }
                if (app != null) {
                    kotlinx.coroutines.delay(250)
                    val options = app.handwriting.readingOptions()
                    val all = editor.pages.toList()
                    app.inkIndex.retain(editor.notebookId, all.mapTo(mutableSetOf()) { it.id })
                    val pages = all.filter { scopePage == null || it.id == scopePage.id }
                    pagesTotal = pages.size
                    for (page in pages) {
                        ensureActive()
                        val snapshot = liveInk.snapshot(page)
                        val held = snapshot.pictures.associate { it.asset to editor.state.asset(it.asset)?.bytes }
                        try {
                            val (results, skipped) = app.inkIndex.find(editor.notebookId, snapshot, options, q.trim(), caseSensitive, words) { held[it] }
                            if (skipped) error = "Handwriting unavailable. Check the installed language and power saving."
                            if (results.isNotEmpty()) {
                                found += results
                                publish()
                                if (current < 0) select(0)
                            }
                        } catch (cancel: CancellationException) { throw cancel }
                        catch (_: Exception) { error = "Some handwriting could not be searched." }
                        pagesDone++
                    }
                }
                if (source == null) return@launch
                // The source PDF can still contain pages removed from the notebook. Only search
                // mapped pages in notebook order, once per source index as before.
                var layoutRevision = -1L
                var livePdfPages: Set<Int> = emptySet()
                fun refreshPdfPages() {
                    val revision = editor.state.pageLayoutRevision
                    if (revision == layoutRevision) return
                    layoutRevision = revision
                    livePdfPages = editor.pages.mapNotNullTo(linkedSetOf()) { it.pdfPageIndex }
                    if (found.removeAll { it.pageId == null && it.pdfPage !in livePdfPages }) {
                        publish()
                        if (current < 0) select(0)
                    }
                }
                refreshPdfPages()
                val wanted = if (scopePage == null) livePdfPages.toList()
                    else listOfNotNull(scopePage.pdfPageIndex).filter { it in livePdfPages }
                if (wanted.isEmpty()) return@launch
                val opened = withContext(Dispatchers.Default) { source.open() }
                reader = opened
                val indices = wanted.filter { it in 0 until opened.pageCount }
                pagesDone = 0
                pagesTotal = indices.size
                val textPages = HashSet<Int>()
                for (i in indices) {
                    ensureActive()
                    refreshPdfPages()
                    if (i in livePdfPages) {
                        val (pageHits, hasText) = withContext(Dispatchers.Default) {
                            val text = cached(i) ?: opened.pageText(i).also { remember(i, it) }
                            PdfSearch.find(text, i, q, caseSensitive, words) to text.text.isNotBlank()
                        }
                        // A page can disappear while its background text extraction is running.
                        ensureActive()
                        refreshPdfPages()
                        if (i in livePdfPages) {
                            if (hasText) textPages += i
                            if (pageHits.isNotEmpty()) {
                                found += pageHits
                                publish()
                                if (current < 0) select(0)
                            }
                        }
                    }
                    pagesDone++
                }
                noText = scopePage == null && indices.any { it in livePdfPages } &&
                    textPages.none { it in livePdfPages } && found.isEmpty()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                error = "The PDF's text could not be read (${e.message ?: e::class.simpleName})."
            } finally {
                runCatching { reader?.close() }
                if (token == generation) running = false
            }
        }
    }

    private fun cached(i: Int): PdfPageText? = synchronized(cache) { cache[i] }

    private fun remember(i: Int, t: PdfPageText) = synchronized(cache) {
        if (cacheChars + t.text.length > CACHE_CHARS) { cache.clear(); cacheChars = 0 }
        cache[i] = t
        cacheChars += t.text.length
    }

    /** Makes match [index] the current one and (with [jump]) brings it into view. */
    fun select(index: Int, jump: Boolean = true) {
        if (hits.isEmpty()) return
        current = index.mod(hits.size)
        if (jump) editor.showHit(hits[current])
        editor.requestRedraw()
    }

    fun next() = select(current + 1)
    fun previous() = select(if (current < 0) hits.size - 1 else current - 1)

    fun clear() {
        generation++
        job?.cancel()
        hits = emptyList(); current = -1; running = false; pagesDone = 0; noText = false; error = null
        editor.requestRedraw()
    }

    /** Matches on PDF page [pdfPage], with whether each is the current one. */
    fun onPage(pdfPage: Int?, pageId: String? = null): List<Pair<PdfHit, Boolean>> {
        if (hits.isEmpty()) return emptyList()
        val cur = hits.getOrNull(current)
        return hits.filter { if (it.pageId != null) it.pageId == pageId else it.pdfPage == pdfPage }.map { it to (it === cur) }
    }

    companion object {
        const val CACHE_CHARS = 4_000_000L
    }
}

/** The notebook page that shows PDF page [pdfPage], or null (it was deleted). */
fun EditorState.pageOfPdfPage(pdfPage: Int): Int? = pages.indexOfFirst { it.pdfPageIndex == pdfPage }.takeIf { it >= 0 }

/** Scrolls to a search match and puts it in the middle of the view. */
fun EditorState.showHit(hit: PdfHit) {
    val i = pdfSearch.pageIndex(hit) ?: return
    val r = hit.rects.firstOrNull() ?: return
    viewport.centerOn(i, (r.left + r.right) / 2, (r.top + r.bottom) / 2)
}

/** Brings the notebook page behind outline item [item] to the top of the view. */
fun EditorState.goToOutline(item: OutlineItem) {
    val i = item.pdfPage?.let { pageOfPdfPage(it) } ?: return
    viewport.animateToPage(i)
}

/** The PDF's outline with each item's notebook page (items whose PDF page was deleted show without one). */
class OutlineRow(val item: OutlineItem, val pageNumber: Int?)

fun EditorState.outlineRows(items: List<OutlineItem>): List<OutlineRow> =
    items.map { OutlineRow(it, it.pdfPage?.let { p -> pageOfPdfPage(p) }?.plus(1)) }

// ---- Bookmarks ----

/** Bookmarks of the notebook with their page numbers. */
class BookmarkRow(val pageId: String, val elementId: String, val title: String, val pageNumber: Int)

fun EditorState.bookmarkRows(): List<BookmarkRow> {
    observeContent()
    return state.bookmarks().mapNotNull { b -> state.pageIndex(b.pageId).takeIf { it >= 0 }?.let { BookmarkRow(b.pageId, b.elementId, b.title, it + 1) } }
}

/** Whether [pageId] has a bookmark. */
fun EditorState.isBookmarked(pageId: String): Boolean {
    observeContent()
    return elements(pageId).any { it.type == ElementKind.Bookmark }
}

/** The default title of a new bookmark: the PDF outline entry for the page when there is one, else "Page n". */
fun EditorState.defaultBookmarkTitle(pageId: String, outline: List<OutlineItem> = emptyList()): String {
    val pageIndex = state.pageIndex(pageId)
    val pdf = state.page(pageId)?.pdfPageIndex
    val fromOutline = pdf?.let { p -> outline.lastOrNull { (it.pdfPage ?: Int.MAX_VALUE) <= p && it.title.isNotBlank() } }
        ?.takeIf { it.pdfPage == pdf }?.title
    return fromOutline ?: "Page ${pageIndex + 1}"
}

/** Adds a bookmark to [pageId] (one undo step). A page keeps one: adding again renames it. */
fun EditorState.addBookmark(pageId: String, title: String) {
    val page = state.page(pageId) ?: return
    val clean = title.trim().ifEmpty { "Page ${state.pageIndex(pageId) + 1}" }.take(120)
    val old = elements(pageId).firstOrNull { it.type == ElementKind.Bookmark }
    val e: PageElement = old?.copy(text = clean) ?: newBookmark(clean, page.width).copy(text = clean)
    if (old == e) return
    perform(listOf(Operation.PutElement(pageId, e)), HistoryKind.Object, if (old == null) "Add bookmark" else "Rename bookmark")
}

fun EditorState.removeBookmark(pageId: String) {
    val ops = elements(pageId).filter { it.type == ElementKind.Bookmark }.map { Operation.RemoveElement(pageId, it.id) }
    if (ops.isNotEmpty()) perform(ops, HistoryKind.Object, "Remove bookmark")
}

/** Toggles the bookmark of the page in view (Ctrl+B on Windows). */
fun EditorState.toggleBookmarkHere() {
    val i = viewport.currentPage
    val id = viewport.layout.ids.getOrNull(i) ?: return
    if (isBookmarked(id)) removeBookmark(id) else addBookmark(id, defaultBookmarkTitle(id))
}
