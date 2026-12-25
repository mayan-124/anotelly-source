package app.anotelly.core.storage

import app.anotelly.core.model.NotebookState
import app.anotelly.core.model.oplog.Inverses
import app.anotelly.core.model.oplog.Operation
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import app.anotelly.core.model.PageSource

/**
 * An open notebook with autosave.
 *
 * - [apply] runs on the thread that owns [state] (the UI thread). It changes memory at once and
 *   queues the operations for the single writer, which appends them to the operation log right
 *   away. So a force-close loses at most the operations still in the queue (milliseconds).
 * - A snapshot (manifest + changed page blobs) is written [snapshotDelayMs] after the last
 *   change, and on [snapshotNow] / [close]. Loading replays the log after the snapshot.
 * - The UI thread never waits on SQLite.
 */
class NotebookSession(
    private val store: NoteStore,
    loaded: LoadedNotebook,
    /** Scope that outlives the screen (pending writes must finish after it closes). Runs [apply] callers' thread. */
    private val scope: CoroutineScope,
    /** Single-threaded dispatcher for all [NoteStore] calls. */
    private val io: CoroutineDispatcher,
    /** Wall clock (epoch ms) for log timestamps; the UI also uses it for flashcard reviews. */
    val clock: () -> Long,
    private val snapshotDelayMs: Long = 2_000,
    /** Optional cover renderer (PNG bytes of page 1), called on the writer thread after a snapshot. */
    private val coverRenderer: ((SnapshotData) -> ByteArray?)? = null,
    /**
     * The most memory the strokes of pages that are open may take (see [NotebookState.strokeBytes]).
     * Over it, pages that were not changed and are not being looked at are dropped from memory and read again when needed.
     */
    private val pageBudgetBytes: Long = Long.MAX_VALUE,
) {
    val state: NotebookState = loaded.state
    val notebookId: String = state.meta.id
    val loadReport: LoadReport = loaded.report

    private val _version = MutableStateFlow(0L)
    /** Increments on every change; UI observes it to redraw. */
    val version: StateFlow<Long> = _version

    private val _trouble = MutableStateFlow<Throwable?>(null)
    /** Why the latest changes are not on the disk yet; null as soon as everything is written. The session keeps trying (docs/features/safe-notes.md). */
    val trouble: StateFlow<Throwable?> = _trouble

    private val _savedAt = MutableStateFlow(0L)
    /** When something was last written, by [clock]; 0: nothing yet. */
    val savedAt: StateFlow<Long> = _savedAt

    private val dirtyPages = HashSet<String>()
    private val removedPages = HashSet<String>()
    private val newAssets = HashSet<String>()
    // Something other than strokes changed (pages, elements, cards, assets, titles): the manifest is written again.
    private var manifestDirty = false
    // The first page changed (strokes, elements, paper) or the notebook has no cover yet: the cover picture is drawn again.
    private var coverDirty = !loaded.hasCover
    // The notebook may hold a stamp-brush stroke; decides the format version without reading pages that are not in memory.
    private var stampStrokes = loaded.hasStampStrokes
    private var writtenVersion = loaded.storedFormatVersion
    private var snapshotJob: Job? = null
    @kotlin.concurrent.Volatile private var closed = false

    /** Writer-thread state. */
    private var lastSeq = loaded.lastSeq

    private val gate = IoGate()
    // Pages being read right now, and pages whose saved strokes were damaged and rebuilt (they are saved again).
    private val loading = HashSet<String>()
    private val rebuilt = HashSet<String>(loaded.rebuiltPages)

    /** One write. It happens whole or not at all, so it can be tried again. [lost]: what to do (on the owner thread) when it never can happen. */
    private class Step(val snapshot: Boolean = false, val lost: () -> Unit = {}, val work: suspend () -> Unit)

    private val queue = Channel<Step>(Channel.UNLIMITED)
    // Owner thread: snapshots queued and not written yet. Until they are, the disk holds those pages as they were.
    private var unwritten = 0
    // Writer thread: a step was given up; only a whole snapshot makes up for it.
    private var owed = false
    private val writer = scope.launch(io) {
        gate.markIoThread()
        for (step in queue) write(step)
    }

    /** Writes [step], however long the disk refuses; the steps after it wait, so their order stays. Once the session is closing it gives up after a few seconds. */
    private suspend fun write(step: Step) {
        var tries = 0
        while (true) {
            try {
                step.work()
                if (step.snapshot) owed = false
                _savedAt.value = clock()
                if (!owed) _trouble.value = null
                return
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Throwable) {
                _trouble.value = e
                if (!e.isStorageTrouble()) {
                    // Trying the same again would fail the same way: its content goes into a later snapshot instead.
                    owed = true
                    if (!closed) scope.launch { if (!closed) { step.lost(); scheduleSnapshot(REPAIR_MS) } }
                    return
                }
                if (closed && tries >= CLOSING_TRIES) return
                delay(RETRY_MS[minOf(tries, RETRY_MS.size - 1)])
                tries++
            }
        }
    }

    init {
        if (state.pageSource != null) {
            // A page asked for on the spot (nothing prefetched it) is read on the storage thread; the caller waits.
            state.pageSource = PageSource { id ->
                val read = gate.run(io) { store.readPage(notebookId, id) }
                if (read.damaged) rebuilt += id
                read.strokes
            }
        }
        // A load that needed recovery is written back as a fresh snapshot.
        if (!loaded.report.clean) {
            dirtyPages += state.pages.map { it.id }
            newAssets += state.assets.keys
            manifestDirty = true
            coverDirty = true
            snapshotNow()
        }
    }

    /**
     * Reads the pages in [pageIds] that are not in memory, in this order (put the nearest first), each on
     * the storage thread, and puts them into [state] as they arrive (every one redraws). Call it from the
     * thread that owns [state]. Afterwards, pages over the memory budget that were not asked for are dropped.
     */
    suspend fun ensurePages(pageIds: List<String>, onLoaded: (String) -> Unit = {}) {
        val wanted = pageIds.toHashSet()
        readPages(pageIds, wanted, onLoaded)
        trim(wanted) // a batch that was cancelled (the view moved on) leaves this to the next one
    }

    private suspend fun readPages(pageIds: List<String>, wanted: Set<String>, onLoaded: (String) -> Unit) {
        for (id in pageIds) {
            if (closed) return
            if (state.isLoaded(id) || !loading.add(id)) continue
            try {
                val read = withContext(io) { store.readPage(notebookId, id) }
                if (closed) return
                if (state.install(id, read.strokes)) {
                    if (read.damaged) { rebuilt += id; scheduleSnapshot() }
                    _version.value++
                    // Over the cap after every page, not only at the end: a fast scroll cancels a batch before it ends.
                    trim(wanted)
                    onLoaded(id)
                }
            } finally {
                loading -= id
            }
        }
    }

    /** Drops pages from memory, least recently used first, until the strokes in memory are under 80 % of the budget. Never a page in [keep] or a page with changes not yet saved. */
    fun trim(keep: Set<String> = emptySet()) {
        if (state.pageSource == null || pageBudgetBytes == Long.MAX_VALUE || unwritten > 0) return
        var total = state.loadedStrokeBytes()
        if (total <= pageBudgetBytes) return
        val target = pageBudgetBytes / 5 * 4
        for (id in state.loadedPagesOldestFirst()) {
            if (total <= target) break
            if (id in keep || id in dirtyPages || id in rebuilt) continue
            val bytes = state.strokeBytes(id)
            if (state.evict(id)) total -= bytes
        }
    }

    /** What the pages take in memory now. */
    fun pageMemory() = PageMemory(
        loadedPages = state.pages.size - state.unloadedPages.size,
        unloadedPages = state.unloadedPages.size,
        loadedStrokeBytes = state.loadedStrokeBytes(),
        onTheSpotLoads = state.onTheSpotLoads,
    )

    /** Result of [applyRecording]: the operations that changed something, and how to undo them. */
    class Recorded(val applied: List<Operation>, val inverse: List<Operation>)

    /**
     * Applies operations in order; returns those that changed something (only these are
     * logged). Call on the UI thread.
     */
    fun apply(ops: List<Operation>): List<Operation> = applyRecording(ops, record = false).applied

    /** Like [apply], and also returns the inverse operations (in undo order) for undo. */
    fun applyRecording(ops: List<Operation>, record: Boolean = true): Recorded {
        check(!closed) { "Session closed" }
        val applied = ArrayList<Operation>(ops.size)
        val inverse = ArrayList<Operation>()
        for (op in ops) {
            val inv = if (record) Inverses.of(state, op) else emptyList()
            if (state.apply(op)) {
                applied += op
                inverse.addAll(0, inv)
            }
        }
        if (applied.isEmpty()) return Recorded(applied, inverse)
        val ts = clock()
        state.touch(ts)
        for (op in applied) trackDirty(op)
        val meta = state.meta
        val pageCount = state.pages.size
        var logged = false
        queue.trySend(Step(lost = { manifestDirty = true }) {
            // Tried again, the log must not get the same changes twice.
            if (!logged) { lastSeq = store.append(notebookId, applied, ts); logged = true }
            store.updateListing(meta, pageCount)
        })
        _version.value++
        scheduleSnapshot()
        return Recorded(applied, inverse)
    }

    fun apply(op: Operation): Boolean = apply(listOf(op)).isNotEmpty()

    /**
     * Writes a history mark to the log, right after the operations it describes (call it straight
     * after [apply] / [applyRecording], on the same thread). It changes nothing in memory and does
     * not count as an edit: no redraw, no new snapshot, no change to the modified time.
     */
    fun recordHistory(mark: Operation.HistoryMark) {
        check(!closed) { "Session closed" }
        val ts = clock()
        queue.trySend(Step { lastSeq = store.append(notebookId, listOf(mark), ts) })
    }

    private fun trackDirty(op: Operation) {
        val first = state.pages.firstOrNull()?.id
        when (op) {
            // Strokes only: the page blob changes, the manifest does not.
            is Operation.AddStroke -> {
                dirtyPages += op.pageId
                if (op.stroke.brush.stamp != null || app.anotelly.core.model.BrushIds.isStamp(op.stroke.brush.brushId)) stampStrokes = true
                if (op.pageId == first) coverDirty = true
            }
            is Operation.EraseStroke -> { dirtyPages += op.pageId; if (op.pageId == first) coverDirty = true }
            is Operation.AddPage -> { manifestDirty = true; coverDirty = true; dirtyPages += op.page.id; removedPages -= op.page.id }
            is Operation.DeletePage -> { manifestDirty = true; coverDirty = true; dirtyPages -= op.pageId; removedPages += op.pageId }
            is Operation.MovePage -> { manifestDirty = true; coverDirty = true }
            is Operation.SetPageTemplate -> { manifestDirty = true; if (op.pageId == first) coverDirty = true }
            is Operation.SetPageSize -> { manifestDirty = true; if (op.pageId == first) coverDirty = true }
            is Operation.SetPagePaper -> { manifestDirty = true; if (op.pageId == first) coverDirty = true }
            is Operation.PutElement -> { manifestDirty = true; if (op.pageId == first) coverDirty = true }
            is Operation.RemoveElement -> { manifestDirty = true; if (op.pageId == first) coverDirty = true }
            is Operation.EditMeta, is Operation.Unknown, is Operation.PutCard, is Operation.RemoveCard -> manifestDirty = true
            is Operation.PutAsset -> { manifestDirty = true; coverDirty = true; newAssets += op.asset.id }
            is Operation.HistoryMark -> Unit // never reaches the state; written by [recordHistory]
        }
    }

    private fun scheduleSnapshot(delayMs: Long = snapshotDelayMs) {
        snapshotJob?.cancel()
        snapshotJob = scope.launch {
            delay(delayMs)
            snapshotNow()
        }
    }

    /** Captures changed pages now (on the owner thread) and queues the snapshot write. */
    fun snapshotNow() {
        snapshotJob?.cancel()
        snapshotJob = null
        if (rebuilt.isNotEmpty()) { dirtyPages += rebuilt.filter { state.page(it) != null }; rebuilt.clear() }
        if (!manifestDirty && dirtyPages.isEmpty() && removedPages.isEmpty()) return
        val version = app.anotelly.core.model.format.NoteFormat.versionFor(state, stampStrokes)
        // The manifest is written when something besides strokes changed, or when the format version moves.
        val writeManifest = manifestDirty || removedPages.isNotEmpty() || version != writtenVersion
        val first = state.pages.firstOrNull()
        val withCover = coverRenderer != null && coverDirty && first != null
        val data = SnapshotData(
            meta = state.meta,
            pages = state.pages.toList(),
            dirtyPages = dirtyPages.associateWith { state.strokes(it).toList() },
            removedPages = removedPages.toSet(),
            firstPageStrokes = if (withCover) app.anotelly.core.model.PaintOrder.of(state.visibleStrokes(first!!.id)).toList() else emptyList(),
            elements = if (writeManifest) state.pages.associate { it.id to state.elements(it.id).toList() } else if (withCover) mapOf(first!!.id to state.elements(first.id).toList()) else emptyMap(),
            cards = if (writeManifest) state.cards.toList() else emptyList(),
            assets = state.assets.values.toList(),
            newAssets = newAssets.toSet(),
            formatVersion = version,
            writeManifest = writeManifest,
        )
        if (writeManifest) writtenVersion = version
        newAssets.clear()
        dirtyPages.clear()
        removedPages.clear()
        manifestDirty = false
        coverDirty = false
        unwritten++
        queue.trySend(Step(snapshot = true, lost = {
            unwritten--
            // Not written: all of it counts as changed again (what was deleted since needs no page).
            dirtyPages += data.dirtyPages.keys.filter { state.page(it) != null }; removedPages += data.removedPages.filter { state.page(it) == null }; newAssets += data.newAssets; manifestDirty = true
        }) {
            store.writeSnapshot(notebookId, lastSeq, data)
            scope.launch { unwritten-- }
            // The cover is only a picture of what is safely written; one that cannot be drawn is no reason to write the notebook again.
            if (withCover) coverRenderer?.let { render -> runCatching { render(data) }.onSuccess { store.setCover(notebookId, it) } }
        })
    }

    /** Suspends until everything queued so far is written. */
    suspend fun flush() {
        val done = CompletableDeferred<Unit>()
        if (queue.trySend(Step { done.complete(Unit) }).isFailure) return
        done.await()
    }

    /** Writes a final snapshot and waits for all writes. When the disk refused to the end, [trouble] still says so afterwards. The session cannot be used any more. */
    suspend fun close() {
        if (closed) { writer.join(); return }
        snapshotNow()
        closed = true
        queue.close()
        writer.join()
    }

    private companion object {
        /** Waiting times while the disk refuses. */
        val RETRY_MS = longArrayOf(1_000, 2_000, 5_000, 10_000, 15_000)
        const val CLOSING_TRIES = 2
        const val REPAIR_MS = 20_000L
    }
}

/** What the pages of an open notebook take in memory ([NotebookSession.pageMemory]). */
data class PageMemory(val loadedPages: Int, val unloadedPages: Int, val loadedStrokeBytes: Long, val onTheSpotLoads: Int)
