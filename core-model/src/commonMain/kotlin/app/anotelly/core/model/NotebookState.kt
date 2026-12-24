package app.anotelly.core.model

import app.anotelly.core.model.oplog.MetaKeys
import app.anotelly.core.model.oplog.OpLogEntry
import app.anotelly.core.model.oplog.Operation

/**
 * Reads the strokes of a page that is not in memory. Blocking: whoever installs it decides which
 * thread runs it (the notebook session runs it on the storage thread).
 */
fun interface PageSource {
    fun read(pageId: String): List<Stroke>
}

/**
 * In-memory notebook: metadata, ordered pages and each page's strokes. Changed only by
 * applying [Operation]s, so replaying the log always rebuilds the same state.
 * Applying is idempotent where it can be (adding an existing id or erasing a missing one
 * is a no-op), which keeps replay safe when a snapshot and the log overlap.
 * Not thread-safe; the owner confines it to one thread.
 */
class NotebookState(meta: NotebookMeta) {
    var meta: NotebookMeta = meta
        private set

    private val pageList = ArrayList<PageInfo>()
    /** In-memory generation of the ordered page IDs and their dimensions, not paper or ink. */
    var pageLayoutRevision: Long = 0L
        private set
    private val strokesByPage = HashMap<String, ArrayList<Stroke>>()
    // Pages whose strokes are not in memory (opened on demand, or dropped again to stay under the memory cap).
    private val unloaded = HashSet<String>()
    private val lastUsed = HashMap<String, Long>()
    private val revisions = HashMap<String, Long>()
    // Rough memory of the strokes in memory, kept up to date as strokes come and go (reading it is free).
    private var loadedBytes = 0L
    private var useClock = 0L

    /** Where the strokes of a page that is not in memory come from. Null: every page is always in memory. */
    var pageSource: PageSource? = null

    /** How many times a page had to be read on the spot because nothing had asked for it earlier (a measure of missed prefetch). */
    var onTheSpotLoads: Int = 0
        private set
    private val elementsByPage = HashMap<String, ArrayList<PageElement>>()
    private val cardMap = LinkedHashMap<String, Flashcard>()
    private val assetMap = LinkedHashMap<String, Asset>()

    /** Files stored in the notebook (images), by id. */
    val assets: Map<String, Asset> get() = assetMap
    fun asset(id: String): Asset? = assetMap[id]
    fun restoreAsset(a: Asset) { assetMap.getOrPut(a.id) { a } }
    /** Swaps an asset for one that reads its bytes from storage, once they are written. */
    fun letGo(a: Asset) { if (a.id in assetMap) assetMap[a.id] = a }

    /** Flashcards in creation order. */
    val cards: Collection<Flashcard> get() = cardMap.values
    fun card(id: String): Flashcard? = cardMap[id]

    /** Loads snapshot cards without recording operations. */
    fun restoreCards(cards: List<Flashcard>) { for (c in cards) cardMap.getOrPut(c.id) { c } }

    val pages: List<PageInfo> get() = pageList

    fun page(id: String): PageInfo? = pageList.firstOrNull { it.id == id }
    fun pageIndex(id: String): Int = pageList.indexOfFirst { it.id == id }
    /**
     * The strokes of a page. A page that is not in memory is read now through [pageSource]; code that
     * draws should ask [isLoaded] and skip (and ask the session to load) instead of waiting for it.
     */
    fun strokes(pageId: String): List<Stroke> = strokeList(pageId) ?: emptyList()
    fun stroke(pageId: String, strokeId: String): Stroke? = strokeList(pageId)?.firstOrNull { it.id == strokeId }
    /** Strokes in memory now (pages that are not loaded are not counted). */
    val strokeCount: Int get() = strokesByPage.values.sumOf { it.size }

    private fun strokeList(pageId: String): ArrayList<Stroke>? {
        val list = strokesByPage[pageId]
        if (list != null) { lastUsed[pageId] = ++useClock; return list }
        if (pageId !in unloaded) return null
        val source = pageSource
        onTheSpotLoads++
        install(pageId, source?.read(pageId) ?: emptyList())
        return strokesByPage[pageId]
    }

    /**
     * Changes whenever the strokes of [pageId] change (a stroke added or erased, or the page read in).
     * A picture of the page's ink stays valid while this stays the same.
     */
    fun strokeRevision(pageId: String): Long = revisions[pageId] ?: 0L

    private fun bump(pageId: String) { revisions[pageId] = strokeRevision(pageId) + 1L }

    /** The page's strokes are in memory (always true for a page that never was unloaded). */
    fun isLoaded(pageId: String): Boolean = pageId !in unloaded

    /** Ids of pages that are not in memory. */
    val unloadedPages: Set<String> get() = unloaded

    /**
     * Puts the strokes of an unloaded page into memory. Does nothing when the page is already loaded
     * (an edit read it in the meantime, and the edit wins) or no longer exists.
     */
    fun install(pageId: String, strokes: List<Stroke>): Boolean {
        if (pageId !in unloaded) return false
        unloaded.remove(pageId)
        strokesByPage[pageId] = ArrayList(strokes)
        loadedBytes += strokes.sumOf { bytesOf(it) }
        lastUsed[pageId] = ++useClock
        bump(pageId)
        return true
    }

    /** Drops a page's strokes from memory; they are read again through [pageSource] when needed. */
    fun evict(pageId: String): Boolean {
        if (pageSource == null) return false
        val dropped = strokesByPage.remove(pageId) ?: return false
        loadedBytes -= dropped.sumOf { bytesOf(it) }
        unloaded.add(pageId)
        lastUsed.remove(pageId)
        return true
    }

    /** Loaded pages, least recently used first. */
    fun loadedPagesOldestFirst(): List<String> = strokesByPage.keys.sortedBy { lastUsed[it] ?: 0L }

    private fun bytesOf(s: Stroke): Long = s.points.size * POINT_BYTES + STROKE_OVERHEAD_BYTES

    /** Rough memory the strokes of a loaded page take (0 when it is not loaded). */
    fun strokeBytes(pageId: String): Long = strokesByPage[pageId]?.sumOf { bytesOf(it) } ?: 0L

    /** Rough memory all loaded strokes take. */
    fun loadedStrokeBytes(): Long = loadedBytes
    /** Page elements (tape, hidden areas, text, images, stickers), in drawing order. */
    fun elements(pageId: String): List<PageElement> = elementsByPage[pageId] ?: emptyList()
    fun element(pageId: String, elementId: String): PageElement? = elementsByPage[pageId]?.firstOrNull { it.id == elementId }

    /**
     * Whether the inktext element [e] of [pageId] is drawn: its outlines are in the notebook and
     * at least one of its strokes is on the page. Otherwise the ink shows instead.
     */
    fun isInkTextDrawn(pageId: String, e: PageElement): Boolean {
        if (e.type != ElementKind.InkText || e.outlineAsset == null || e.outlineAsset !in assetMap) return false
        val ids = e.strokeIds ?: return false
        return strokes(pageId).any { it.id in ids }
    }

    /** Strokes hidden under a drawn inktext element. */
    fun coveredStrokeIds(pageId: String): Set<String> {
        var out: HashSet<String>? = null
        for (e in elements(pageId)) {
            if (e.type != ElementKind.InkText || e.outlineAsset == null || e.outlineAsset !in assetMap) continue
            val ids = e.strokeIds ?: continue
            (out ?: HashSet<String>().also { out = it }).addAll(ids)
        }
        return out ?: emptySet()
    }

    /** The strokes to draw, hit-test and export: all of them except those under inktext. */
    fun visibleStrokes(pageId: String): List<Stroke> {
        val covered = coveredStrokeIds(pageId)
        return if (covered.isEmpty()) strokes(pageId) else strokes(pageId).filter { it.id !in covered }
    }

    /** Elements to draw: inktext whose outlines or strokes are gone is left out. */
    fun drawnElements(pageId: String): List<PageElement> {
        val all = elements(pageId)
        if (all.none { it.type == ElementKind.InkText || it.type == ElementKind.Bookmark || it.type == ElementKind.InkHeading }) return all
        return all.filter { it.type != ElementKind.Bookmark && it.type != ElementKind.InkHeading && (it.type != ElementKind.InkText || isInkTextDrawn(pageId, it)) }
    }

    /** Adds a snapshot page whose strokes are read later through [pageSource]. */
    fun restoreLazyPage(page: PageInfo, elements: List<PageElement> = emptyList()) {
        if (pageIndex(page.id) >= 0) return
        pageList += page
        pageLayoutRevision++
        unloaded += page.id
        elementsByPage[page.id] = ArrayList(elements)
    }

    /** Loads a snapshot page without recording an operation. */
    fun restorePage(page: PageInfo, strokes: List<Stroke>, elements: List<PageElement> = emptyList()) {
        if (pageIndex(page.id) >= 0) return
        pageList += page
        pageLayoutRevision++
        strokesByPage[page.id] = ArrayList(strokes)
        loadedBytes += strokes.sumOf { bytesOf(it) }
        elementsByPage[page.id] = ArrayList(elements)
    }

    /** Moves [NotebookMeta.modifiedAt] forward (never back). */
    fun touch(timestampMs: Long) {
        if (timestampMs > meta.modifiedAt) meta = meta.copy(modifiedAt = timestampMs)
    }

    fun apply(entry: OpLogEntry): Boolean {
        val changed = apply(entry.op)
        if (changed && entry.timestampMs > meta.modifiedAt) meta = meta.copy(modifiedAt = entry.timestampMs)
        return changed
    }

    /** Applies one operation; returns false when it changed nothing. */
    fun apply(op: Operation): Boolean = when (op) {
        is Operation.AddStroke -> {
            val list = strokeList(op.pageId)
            if (list == null || list.any { it.id == op.stroke.id }) false else {
                val append = op.index !in list.indices
                if (append) list += op.stroke else list.add(op.index, op.stroke)
                loadedBytes += bytesOf(op.stroke)
                bump(op.pageId)
                true
            }
        }
        is Operation.EraseStroke -> {
            val list = strokeList(op.pageId)
            val at = list?.indexOfFirst { it.id == op.strokeId } ?: -1
            if (list == null || at < 0) false else { loadedBytes -= bytesOf(list.removeAt(at)); bump(op.pageId); true }
        }
        is Operation.AddPage -> {
            if (pageIndex(op.page.id) >= 0) false else {
                pageList.add(op.index.coerceIn(0, pageList.size), op.page)
                pageLayoutRevision++
                strokesByPage[op.page.id] = ArrayList()
                elementsByPage[op.page.id] = ArrayList()
                true
            }
        }
        is Operation.MovePage -> {
            val from = pageIndex(op.pageId)
            if (from < 0) false else {
                val p = pageList.removeAt(from)
                val to = op.toIndex.coerceIn(0, pageList.size)
                pageList.add(to, p)
                (from != to).also { if (it) pageLayoutRevision++ }
            }
        }
        is Operation.DeletePage -> {
            val i = pageIndex(op.pageId)
            if (i < 0) false else {
                pageList.removeAt(i)
                pageLayoutRevision++
                strokesByPage.remove(op.pageId)?.let { dropped -> loadedBytes -= dropped.sumOf { bytesOf(it) } }
                unloaded.remove(op.pageId)
                lastUsed.remove(op.pageId)
                elementsByPage.remove(op.pageId)
                bump(op.pageId)
                true
            }
        }
        is Operation.SetPageTemplate -> {
            val i = pageIndex(op.pageId)
            if (i < 0 || (pageList[i].template == op.template && pageList[i].background == op.background)) false
            else { pageList[i] = pageList[i].copy(template = op.template, background = op.background); true }
        }
        is Operation.SetPageSize -> {
            val i = pageIndex(op.pageId)
            if (i < 0 || !op.width.isFinite() || !op.height.isFinite() || op.width < 1f || op.height < 1f ||
                (pageList[i].width == op.width && pageList[i].height == op.height)) false
            else {
                pageList[i] = pageList[i].copy(width = op.width, height = op.height)
                pageLayoutRevision++
                bump(op.pageId)
                true
            }
        }
        is Operation.SetPagePaper -> {
            val i = pageIndex(op.pageId)
            if (i < 0 || pageList[i].paper == op.paper) false else { pageList[i] = pageList[i].copy(paper = op.paper); true }
        }
        is Operation.EditMeta -> {
            val before = meta
            meta = when (op.key) {
                MetaKeys.TITLE -> meta.copy(title = op.value ?: "")
                MetaKeys.DEFAULT_TEMPLATE -> meta.copy(defaultTemplate = Template.fromId(op.value))
                MetaKeys.FOLDER -> meta.copy(folderId = op.value)
                MetaKeys.PAGE_SIZE -> {
                    val parts = op.value?.split('x')?.mapNotNull { it.toFloatOrNull() }
                    if (parts?.size == 2) meta.copy(pageSize = PageSize(parts[0], parts[1])) else meta
                }
                MetaKeys.PDF -> {
                    val v = op.value
                    val colon = v?.indexOf(':') ?: -1
                    val count = if (colon > 0) v!!.substring(0, colon).toIntOrNull() else null
                    if (v == null) meta.copy(pdf = null)
                    else if (count != null) meta.copy(pdf = PdfRef(v.substring(colon + 1), count))
                    else meta
                }
                MetaKeys.DEFAULT_BACKGROUND -> meta.copy(defaultBackground = op.value)
                MetaKeys.TAGS -> meta.copy(tags = op.value?.split('\n')?.map { it.trim() }?.filter { it.isNotEmpty() }?.distinct() ?: emptyList())
                MetaKeys.FAVORITE -> meta.copy(favorite = op.value == "1")
                MetaKeys.DEFAULT_PAPER -> meta.copy(defaultPaper = MetaKeys.paperOf(op.value))
                MetaKeys.COVER -> meta.copy(cover = op.value?.ifBlank { null })
                else -> if (op.key.startsWith(app.anotelly.core.model.audio.Recording.META)) op.key.substringAfter(':').let { id -> meta.copy(audio = op.value.let { v -> if (v == null) meta.audio - id else meta.audio + (id to v) }) } else meta
            }
            before != meta
        }
        is Operation.PutElement -> {
            val list = elementsByPage[op.pageId]
            if (list == null) false else {
                val i = list.indexOfFirst { it.id == op.element.id }
                when {
                    i < 0 -> { list += op.element; true }
                    list[i] == op.element -> false
                    else -> { list[i] = op.element; true }
                }
            }
        }
        is Operation.RemoveElement -> elementsByPage[op.pageId]?.removeAll { it.id == op.elementId } ?: false
        is Operation.PutCard -> if (cardMap[op.card.id] == op.card) false else { cardMap[op.card.id] = op.card; true }
        is Operation.RemoveCard -> cardMap.remove(op.cardId) != null
        is Operation.PutAsset -> if (assetMap.containsKey(op.asset.id)) false else { assetMap[op.asset.id] = op.asset; true }
        is Operation.Unknown -> false
        is Operation.HistoryMark -> false
    }

    companion object {
        private const val POINT_BYTES = 24L
        private const val STROKE_OVERHEAD_BYTES = 200L

        fun replay(meta: NotebookMeta, entries: List<OpLogEntry>): NotebookState =
            NotebookState(meta).also { s -> entries.forEach { s.apply(it) } }
    }
}
