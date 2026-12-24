package app.anotelly.core.ui

import app.anotelly.core.ink.recognition.*
import app.anotelly.core.model.*
import app.anotelly.core.storage.LibraryFindPage
import app.anotelly.core.storage.SearchCache
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal typealias SearchWord = app.anotelly.core.storage.CachedWord

private fun SearchWord.rank(query: String, case: Boolean, whole: Boolean): Int {
    fun norm(value: String) = if (case) value else value.lowercase()
    val q = norm(query)
    fun matches(value: String) = if (whole) norm(value) == q else q in norm(value)
    if (matches(text)) return 0
    if (alternatives.any(::matches)) return 1
    if (!whole && q.length in 5..64 && (listOf(text) + alternatives).any {
        kotlin.math.abs(it.length - q.length) <= 1 && editDistance(norm(it), q) == 1
    }) return 2
    return 3
}

internal fun rankedMatches(records: List<SearchWord>, pageId: String, query: String, case: Boolean, whole: Boolean): List<PdfHit> {
    val terms = query.trim().split(Regex("\\s+"))
    if (terms.first().isEmpty()) return emptyList()
    val hits = mutableListOf<PdfHit>()
    for (word in records) {
        val rank = word.rank(query, case, whole)
        if (rank < 3) hits.add(PdfHit(-1, 0, word.text.length, listOf(word.bounds), word.text, pageId, rank))
    }
    if (terms.size in 2..64) {
        val rows = mutableListOf<MutableList<SearchWord>>()
        for (word in records.sortedBy { it.bounds.top }) {
            val row = rows.lastOrNull()
            val first = row?.first()?.bounds
            if (first != null && word.bounds.top - first.top <= minOf(first.height, word.bounds.height) * .6f)
                row.add(word)
            else rows.add(mutableListOf(word))
        }
        val tokens = rows.flatMap { row -> row.sortedBy { it.bounds.left } }.flatMap { record ->
            val parts = record.text.trim().split(Regex("\\s+"))
            if (parts.size == 1) listOf(record) else parts.map { SearchWord(it, emptyList(), record.bounds) }
        }
        for (start in 0..tokens.size - terms.size) {
            val group = tokens.subList(start, start + terms.size)
            val rank = terms.indices.maxOf { group[it].rank(terms[it], case, whole) }
            if (rank >= 3) continue
            val bounds = group.map { it.bounds }.distinct()
            val text = group.joinToString(" ") { it.text }
            hits.add(PdfHit(-1, 0, text.length, bounds, text, pageId, rank))
        }
    }
    return hits.sortedBy { it.matchRank }.distinctBy { it.rects }
}

/** Words in reading order: a new line where the next word starts lower. */
internal fun linesOf(words: List<SearchWord>): String = buildString {
    var last: SearchWord? = null
    for (w in words) { last?.let { append(if (w.bounds.top > it.bounds.top + it.bounds.height * .6f || w.bounds.left < it.bounds.left) '\n' else ' ') }; append(w.text); last = w }
}

/** A picture on a page: where it lies and whose words it may hold. */
internal data class SearchPicture(val asset: String, val at: Rect, val turned: Float = 0f) {
    /** A word box in shares of the picture, on the page. */
    fun place(r: Rect): Rect {
        val b = Rect(at.left + r.left * at.width, at.top + r.top * at.height, at.left + r.right * at.width, at.top + r.bottom * at.height)
        if (turned == 0f) return b
        val cx = (at.left + at.right) / 2; val cy = (at.top + at.bottom) / 2
        val a = turned * kotlin.math.PI / 180; val c = kotlin.math.cos(a).toFloat(); val s = kotlin.math.sin(a).toFloat()
        val p = listOf(b.left to b.top, b.right to b.top, b.right to b.bottom, b.left to b.bottom).map { (x, y) -> cx + (x - cx) * c - (y - cy) * s to cy + (x - cx) * s + (y - cy) * c }
        return Rect(p.minOf { it.first }, p.minOf { it.second }, p.maxOf { it.first }, p.maxOf { it.second })
    }
}

internal data class SearchPage(val id: String, val ink: List<Stroke>, val text: List<SearchWord>, val pictures: List<SearchPicture> = emptyList()) {
    data class LiveRevision(val scope: Any, val strokes: Long)

    // Deliberately outside the constructor: a copied or manually built page must recheck the disk revision.
    var liveRevision: LiveRevision? = null
        private set

    /** Bound to one editor state. Retained index entries keep only the token, not the state or its strokes. */
    class LiveScope(private val notebook: NotebookState) {
        private val token = Any()

        fun snapshot(page: PageInfo): SearchPage = notebook.searchPage(page).also {
            // Reading a lazy page can advance its revision, so capture it after taking the snapshot.
            it.liveRevision = LiveRevision(token, notebook.strokeRevision(page.id))
        }
    }
}

internal fun NotebookState.searchPage(page: PageInfo) = searchPage(page.id, visibleStrokes(page.id), drawnElements(page.id), page)

internal fun LibraryFindPage.toSearchPage() = searchPage(id, visibleInk, drawnElements, info)

private fun searchPage(id: String, ink: List<Stroke>, elements: List<PageElement>, page: PageInfo?) = SearchPage(id,
    ink.filter { it.brush.brushId != BrushIds.HIGHLIGHTER && it.points.size > 0 },
    elements.filter { it.type == ElementKind.Text || it.type == ElementKind.InkText }.mapNotNull { element ->
        element.text?.let { if (element.list == Checklist.LIST) Checklist.words(it) else it }?.takeIf { it.isNotBlank() }?.let { SearchWord(it, element.alternates.orEmpty(), element.bounds) }
    }, elements.filter { it.type == ElementKind.Image }.mapNotNull { e -> e.assetId?.let { SearchPicture(it, e.bounds, e.rotation) } } +
        listOfNotNull(page?.background?.let { SearchPicture(it, Rect(0f, 0f, page.width, page.height)) }))

internal class HandwritingIndex(
    private val engine: HandwritingRecognizer?,
    private val disk: SearchCache? = null,
    private val scope: CoroutineScope? = null,
    private val pictures: () -> PictureReader? = { null },
    /** Locked notebooks: their words are never written to disk. */
    private val secret: (String) -> Boolean = { false },
    private val conserving: () -> Boolean = { false },
) {
    private val seen = linkedMapOf<Pair<String, String>, List<SearchWord>>()
    fun forget(book: String) = synchronized(entries) { entries.keys.removeAll { it.first == book }; seen.keys.removeAll { it.first == book }; Unit }

    /** The words in picture [asset], read once; null when they cannot be read now. */
    private suspend fun pictureWords(book: String, asset: String, bytes: suspend (String) -> ByteArray?): List<SearchWord>? = lock.withLock {
        val key = book to asset
        synchronized(entries) { seen[key] }?.let { return@withLock it }
        val epoch = clearIfNeeded(); val reader = pictures() ?: return@withLock emptyList()
        val store = disk.takeIf { !secret(book) }; val name = "picture:$asset"
        val words = store?.read(book, name, PICTURES) ?: run {
            if (conserving()) return@withLock null
            val data = bytes(asset) ?: return@withLock emptyList()
            reader.read(data).also { if (epoch == synchronized(entries) { generation }) store?.write(book, name, PICTURES, it) }
        }
        synchronized(entries) { if (epoch == generation) { seen[key] = words; while (seen.size > 512) seen.remove(seen.keys.first()) } }
        words
    }

    private data class Entry(
        val ids: List<String>, val options: ReadingOptions, val revision: String?,
        val liveRevision: SearchPage.LiveRevision?, val words: List<SearchWord>,
    )
    private val entries = linkedMapOf<Pair<String,String>, Entry>()
    private val lock = Mutex()
    private var generation = 0L

    private var cleared = 0L

    fun reset() {
        synchronized(entries) { generation++; entries.clear(); seen.clear() }
        if (disk != null) scope?.launch(Dispatchers.Default) { lock.withLock { clearIfNeeded() } }
    }

    private fun clearIfNeeded(): Long {
        val epoch = synchronized(entries) { generation }
        if (cleared != epoch) {
            disk?.clear()
            cleared = epoch
        }
        return epoch
    }
    internal fun payloadBytes(): Int = synchronized(entries) {
        entries.values.sumOf { entry -> entry.ids.sumOf { it.encodeToByteArray().size } +
            entry.words.sumOf { word -> 16 + word.text.encodeToByteArray().size +
                word.alternatives.sumOf { it.encodeToByteArray().size } } }
    }
    fun retain(book: String, pages: Set<String>) = synchronized(entries) {
        entries.keys.removeAll { it.first == book && it.second !in pages }
    }

    suspend fun find(
        book: String, page: SearchPage, options: ReadingOptions, query: String,
        case: Boolean = false, whole: Boolean = false, bytes: suspend (String) -> ByteArray? = { null },
    ): Pair<List<PdfHit>, Boolean> = withContext(Dispatchers.Default) {
        val key = book to page.id
        val disk = disk.takeIf { !secret(book) }
        val ids = page.ink.map { it.id }
        val words: List<SearchWord>? = lock.withLock {
            val epoch = clearIfNeeded()
            if (ids.isEmpty()) {
                synchronized(entries) { entries.remove(key) }
                return@withLock emptyList()
            }
            val frozenOptions = options.copy(dictionary = options.dictionary.toList())
            // Visible IDs also change when reviewed ink covers strokes without changing their geometry revision.
            val cached = synchronized(entries) { entries[key] }
                ?.takeIf { it.ids == ids && it.options == frozenOptions }
            val liveRevision = page.liveRevision
            if (cached != null && cached.revision != null && liveRevision != null && cached.liveRevision == liveRevision)
                return@withLock cached.words

            val revision = disk?.revision(page.ink, with(frozenOptions) {
                listOf(language, gapShare.toString(), pauseMs.toString(), keepNumbers.toString()) + dictionary
            })
            if (cached != null && cached.revision == revision) {
                synchronized(entries) {
                    if (epoch != generation) return@withLock null
                    if (revision != null && liveRevision != cached.liveRevision)
                        entries[key] = cached.copy(liveRevision = liveRevision)
                }
                cached.words
            }
            else {
                val saved = revision?.let { disk?.read(book, page.id, it) }
                val records = saved ?: run {
                    if (engine == null || conserving() || engine.modelState(frozenOptions.language) != ModelState.Ready)
                        return@withLock null
                    val lines = InkSegmenter.segment(page.ink, frozenOptions.gapShare, frozenOptions.pauseMs)
                    val read = HandwritingReader.read(engine, lines, frozenOptions) { _, _ -> ensureActive() }
                    read.flatMap { it.words }.mapNotNull { w ->
                        val m = w.word.metrics
                        if (w.text.isBlank()) null else SearchWord(w.text, w.alternates, Rect(m.left,m.top,m.right,m.bottom))
                    }
                }
                ensureActive()
                if (saved == null && revision != null && epoch == synchronized(entries) { generation })
                    disk?.write(book, page.id, revision, records)
                ensureActive()
                synchronized(entries) {
                    if (epoch != generation) return@withLock null
                    entries[key] = Entry(ids, frozenOptions, revision, liveRevision, records)
                    while (entries.size > 512) entries.remove(entries.keys.first())
                }
                records
            }
        }
        var missed = false
        val inPictures = page.pictures.flatMap { p ->
            val read = try { pictureWords(book, p.asset, bytes) } catch (c: CancellationException) { throw c } catch (_: Exception) { null }
            if (read == null) missed = true
            read.orEmpty().map { it.copy(bounds = p.place(it.bounds)) }
        }
        val matches = rankedMatches(page.text + words.orEmpty() + inPictures, page.id, query, case, whole)
        matches to (words == null || missed)
    }
    private companion object { const val PICTURES = "picture-words-1" }
}
