package app.anotelly.core.storage

import app.anotelly.core.model.NotebookMeta
import app.anotelly.core.model.NotebookState
import app.anotelly.core.model.Asset
import app.anotelly.core.model.Flashcard
import app.anotelly.core.model.PageElement
import app.anotelly.core.model.PageInfo
import app.anotelly.core.model.PageSize
import app.anotelly.core.model.PageSource
import app.anotelly.core.model.PdfRef
import app.anotelly.core.model.Stroke
import app.anotelly.core.model.Template
import app.anotelly.core.model.format.FormatException
import app.anotelly.core.model.format.ManifestCodec
import app.anotelly.core.model.format.StrokeCodec
import app.anotelly.core.model.newId
import app.anotelly.core.model.oplog.HistoryRebuild
import app.anotelly.core.model.oplog.MetaKeys
import app.anotelly.core.model.oplog.RestoredHistory
import app.anotelly.core.model.oplog.OpLogCodec
import app.anotelly.core.model.oplog.OpLogEntry
import app.anotelly.core.model.oplog.Operation
import app.anotelly.core.storage.db.AnotellyDb
import app.cash.sqldelight.db.SqlDriver

/** A library folder; [parentId] null = top level (folders nest, schema 3). */
data class Folder(val id: String, val name: String, val createdAt: Long, val parentId: String? = null)

data class NotebookSummary(
    val id: String,
    val title: String,
    val folderId: String?,
    val createdAt: Long,
    val modifiedAt: Long,
    val pageCount: Int,
    val tags: List<String> = emptyList(),
    val favorite: Boolean = false,
    /** When this device last opened it (epoch ms), 0 = never. */
    val openedAt: Long = 0,
    /** The chosen cover as stored ([app.anotelly.core.model.CoverLook]), or null for the default. */
    val cover: String? = null,
)

sealed interface LibraryFilter {
    data object All : LibraryFilter
    data object Unfiled : LibraryFilter
    data class InFolder(val folderId: String) : LibraryFilter
    data object Favorites : LibraryFilter
    /** Recently opened on this device, newest first. */
    data object Recent : LibraryFilter
    data class Tagged(val tag: String) : LibraryFilter
}

/** What loading had to do. A clean load has no damage and no recovery. */
data class LoadReport(
    val manifestDamaged: Boolean = false,
    val damagedPages: List<String> = emptyList(),
    val skippedOps: Int = 0,
    val recoveredFromLog: Boolean = false,
) {
    val clean get() = !manifestDamaged && damagedPages.isEmpty() && skippedOps == 0 && !recoveredFromLog
}

/** How many bytes a notebook holds in the working database, by kind. Read-only. */
class NotebookSizes(
    val logEntries: Long,
    val logBytes: Long,
    val strokeBytes: Long,
    val assetBytes: Long,
    val manifestBytes: Long,
)

class LoadedNotebook(
    val state: NotebookState,
    val lastSeq: Long,
    val report: LoadReport,
    /** Pages opened on demand ([NoteStore.load] with `lazy`) whose saved strokes turned out damaged and were rebuilt from the log; they need writing back. Filled while the state is used. */
    val rebuiltPages: MutableSet<String> = HashSet(),
    /** The notebook may hold a stamp-brush stroke (its saved manifest said so, or a stamp stroke was seen). Pages not read in cannot be searched, so this is remembered. */
    val hasStampStrokes: Boolean = false,
    /** The format version of the saved manifest. */
    val storedFormatVersion: Int = app.anotelly.core.model.format.NoteFormat.BASE_VERSION,
    /** A cover picture is saved. */
    val hasCover: Boolean = true,
)

/** One page read from the working database. */
class PageRead(val strokes: List<Stroke>, val damaged: Boolean)

/** Page data for Library Find only; this does not expose an editable or exportable notebook. */
class LibraryFindPage(val id: String, val visibleInk: List<Stroke>, val drawnElements: List<PageElement>, val info: PageInfo? = null)

class LibraryFindBook internal constructor(
    val pageIds: List<String>, private val current: () -> Boolean, private val read: (String) -> LibraryFindPage?,
) {
    /** Read on the store dispatcher. Null means the notebook or the page is no longer current. */
    fun page(id: String): LibraryFindPage? = read(id)
    /** Recheck on the store dispatcher before publishing results after background recognition. */
    fun isCurrent(): Boolean = current()
}

/** Everything needed to write a snapshot, captured on the thread that owns the state. */
class SnapshotData(
    val meta: NotebookMeta,
    val pages: List<PageInfo>,
    val dirtyPages: Map<String, List<Stroke>>,
    val removedPages: Set<String>,
    /** Strokes of the first page, for the library cover. */
    val firstPageStrokes: List<Stroke> = emptyList(),
    /** Page elements of every page (they live in the manifest, which is rewritten whole). */
    val elements: Map<String, List<PageElement>> = emptyMap(),
    val cards: List<Flashcard> = emptyList(),
    /** Write the manifest. False when only strokes changed: the saved manifest still describes the notebook (see [NoteStore.load] for the modified time). */
    val writeManifest: Boolean = true,
    /** Every asset (listed in the manifest); only [newAssets] are written. */
    val assets: List<Asset> = emptyList(),
    val newAssets: Set<String> = emptySet(),
    /** Note format version of the notebook ([app.anotelly.core.model.format.NoteFormat.versionFor]). */
    val formatVersion: Int = app.anotelly.core.model.format.NoteFormat.BASE_VERSION,
)

class NotebookNotFoundException(id: String) : Exception("Notebook $id not found")

/**
 * SQLite-backed store for the library, notebooks and the operation log.
 *
 * A notebook is a snapshot (manifest JSON + one stroke blob per page, valid up to op_log
 * sequence `snapshot_seq`) plus every operation ever applied. Loading = snapshot + replay of
 * later operations. If the snapshot is damaged, the whole log is replayed instead.
 *
 * Calls block on SQLite and are not thread-safe: use one thread at a time (the apps use a
 * single-threaded IO dispatcher).
 */
class NoteStore(private val driver: SqlDriver, private val clock: () -> Long) {
    private val db = AnotellyDb(driver)
    private val q = db.anotellyQueries

    var deviceId: String = q.getSetting(KEY_DEVICE_ID).executeAsOneOrNull()
        ?: newId().also { q.putSetting(KEY_DEVICE_ID, it) }
        private set

    // Never goes back, also when the notebooks with the highest numbers were deleted or locked: sync tells edits apart by it.
    private var counter: Long = maxOf(q.maxCounter(deviceId).executeAsOneOrNull()?.MAX ?: 0L, q.getSetting(KEY_COUNTER).executeAsOneOrNull()?.toLongOrNull() ?: 0L)
    /** The latest time of an edit that came from another device, by notebook: edits made here must come after it. */
    private val floors = HashMap<String, Long>()

    /** Another device turned out to have this one's id (a copied database). */
    internal fun renewDeviceId(): String {
        deviceId = newId(); q.putSetting(KEY_DEVICE_ID, deviceId); counter = 0; q.putSetting(KEY_COUNTER, "0")
        // "Sent up to" counted the old id's edits: kept, it would hold back every edit of the new one.
        for (k in q.settingKeys().executeAsList()) if (k.startsWith("sync.out.")) q.deleteSetting(k)
        return deviceId
    }

    // ---- Settings ----

    /** The database's own check of its file: "ok", or what is wrong. */
    fun databaseCheck(): String = runCatching { driver.executeQuery(null, "PRAGMA quick_check(5)", { c -> val l = ArrayList<String>(); while (c.next().value) l += c.getString(0).orEmpty(); app.cash.sqldelight.db.QueryResult.Value(l.joinToString("; ")) }, 0).value }.getOrElse { it.message ?: "not readable" }

    fun getSetting(key: String): String? = q.getSetting(key).executeAsOneOrNull()
    fun settingKeys(): List<String> = q.settingKeys().executeAsList()
    fun putSetting(key: String, value: String) = q.putSetting(key, value)

    /** Retire the layout switches and carry the Classic frame-time choice into Desk diagnostics. */
    fun migrateDeskLayoutPreferences() = db.transaction {
        val classic = getSetting("ui.newLayout") == "false"
        val frameTime = getSetting("brush.frameTime")
        if (classic && (frameTime == "true" || frameTime == "false")) {
            putSetting("diag.frameTimePanel", frameTime)
        }
        q.deleteSetting("ui.newLayout")
        q.deleteSetting("ui.shellStyle")
        q.deleteSetting("brush.frameTime")
    }

    internal fun restoreTransaction(block: () -> Unit) = db.transaction { block() }

    /** Unlike the library's wall-clock date, this changes whenever a notebook edit is logged. */
    internal fun latestEditSequence(notebookId: String): Long =
        q.maxSeq(notebookId).executeAsOne().MAX ?: 0L

    // ---- Folders ----

    fun folders(): List<Folder> = q.listFolders().executeAsList().map { Folder(it.id, it.name, it.created_at, it.parent_id) }

    fun createFolder(name: String, parentId: String? = null): Folder {
        val f = Folder(newId(), name.trim().ifEmpty { "Folder" }, clock(), parentId)
        q.insertFolder(f.id, f.name, f.createdAt, f.parentId)
        return f
    }

    /** Creates a folder with a known id if it does not exist (used by restore). */
    fun ensureFolder(id: String, name: String, parentId: String? = null) = q.insertFolderIfMissing(id, name, clock(), parentId)

    /**
     * Moves folder [id] into [parentId] (null = top level). Refused (false) when that would put a
     * folder inside itself or one of its own subfolders.
     */
    fun moveFolder(id: String, parentId: String?): Boolean {
        if (parentId != null) {
            val parents = folders().associate { it.id to it.parentId }
            val seen = HashSet<String>()
            var p: String? = parentId
            // [seen] ends the walk if the stored tree already holds a loop (it would never reach null).
            while (p != null && seen.add(p)) {
                if (p == id) return false
                p = parents[p]
            }
        }
        q.setFolderParent(parentId, id)
        return true
    }

    /**
     * Makes the folder tree a proper forest: a parent link that points at a folder that does not
     * exist, or that would close a loop (A in B in A, a folder in itself), is dropped, so the
     * folder moves to the top level. Used after a restore, because a backup file is not trusted.
     * Returns how many links were dropped.
     */
    fun repairFolderTree(): Int = db.transactionWithResult {
        val fixes = folderParentFixes(folders())
        for (id in fixes) q.setFolderParent(null, id)
        fixes.size
    }

    fun renameFolder(id: String, name: String) = q.renameFolder(name.trim().ifEmpty { "Folder" }, id)

    /** Deletes a folder; its notebooks and subfolders move to its parent (nothing is deleted). */
    fun deleteFolder(id: String) = db.transaction {
        val parent = folders().firstOrNull { it.id == id }?.parentId
        for (nb in q.listNotebookIdsInFolder(id).executeAsList()) moveNotebook(nb, parent)
        for (child in q.listChildFolderIds(id).executeAsList()) q.setFolderParent(parent, child)
        q.deleteFolder(id)
    }

    // ---- Library ----

    // Absent on pre-Trash databases. A malformed record fails closed for expiry.
    private fun deleted(): Map<String, Long> = getSetting("local.trash.v1").orEmpty().lines()
        .mapNotNull { line ->
            val whenDeleted = line.substringBefore(':').toLongOrNull() ?: return@mapNotNull null
            if (whenDeleted < 0 || ':' !in line) return@mapNotNull null
            line.substringAfter(':') to whenDeleted
        }.toMap()

    private fun saveDeleted(entries: Map<String, Long>) =
        putSetting("local.trash.v1", entries.entries.joinToString("\n") { (id, time) -> "$time:$id" })

    fun trash(id: String) = db.transaction {
        require(summary(id) != null && '\n' !in id && '\r' !in id)
        saveDeleted(deleted() + (id to clock()))
    }

    fun untrash(id: String) = db.transaction { saveDeleted(deleted() - id) }
    fun trashed(): List<NotebookSummary> = deleted().keys.mapNotNull { summary(it) }
    fun trashDays() = getSetting("local.trash.days")?.toIntOrNull()?.takeIf { it in listOf(0, 7, 30, 90) } ?: 30

    fun purgeTrash(): List<String> = db.transactionWithResult {
        val days = trashDays()
        val cutoff = clock() - days * 86_400_000L
        val expired = deleted().filterValues { days > 0 && it <= cutoff }.keys
        expired.forEach { deleteNotebook(it) }
        expired.toList()
    }

    fun notebooks(filter: LibraryFilter = LibraryFilter.All): List<NotebookSummary> {
        val hidden = deleted()
        return when (filter) {
        LibraryFilter.All -> q.listNotebooks(::summary).executeAsList()
        LibraryFilter.Unfiled -> q.listUnfiledNotebooks(::summary).executeAsList()
        is LibraryFilter.InFolder -> q.listNotebooksInFolder(filter.folderId, ::summary).executeAsList()
        LibraryFilter.Favorites -> q.listFavorites(::summary).executeAsList()
        LibraryFilter.Recent -> q.listRecent(RECENT_LIMIT + hidden.size, ::summary).executeAsList().filterNot { it.id in hidden }.take(RECENT_LIMIT.toInt())
        is LibraryFilter.Tagged -> q.listNotebooks(::summary).executeAsList().filter { nb -> nb.tags.any { it.equals(filter.tag, ignoreCase = true) } }
        }.filterNot { it.id in hidden }
    }

    /** Every tag used in the library, sorted, without case duplicates. */
    fun allTags(): List<String> = q.listNotebooks(::summary).executeAsList().flatMap { it.tags }
        .distinctBy { it.lowercase() }.sortedBy { it.lowercase() }

    /** Records that this device opened [id] now (for "Recent"). */
    fun markOpened(id: String) = q.setOpened(clock(), id)

    /** Sets a notebook's tags (as an edit in its log). */
    fun setTags(id: String, tags: List<String>) = editLibraryMeta(id, MetaKeys.TAGS, tags.map { it.trim() }.filter { it.isNotEmpty() }.distinct().joinToString("\n").ifEmpty { null })

    fun setFavorite(id: String, favorite: Boolean) = editLibraryMeta(id, MetaKeys.FAVORITE, if (favorite) "1" else null)

    /** Chooses the cover shown on the shelf (as an edit in the notebook's log); null goes back to the default. */
    fun setCoverLook(id: String, look: app.anotelly.core.model.CoverLook?) = editLibraryMeta(id, MetaKeys.COVER, look?.encode())

    private fun editLibraryMeta(id: String, key: String, value: String?) = db.transaction {
        appendInTransaction(id, listOf(Operation.EditMeta(key, value)), clock())
        // The listing columns follow the notebook's meta: load it to apply the edit.
        val meta = load(id).state.meta
        q.setTagsAndFavorite(meta.tags.joinToString("\n"), if (meta.favorite) 1 else 0, meta.cover.orEmpty(), id)
    }

    /** Case-insensitive title search (substring). `%` and `_` in the query match literally. */
    fun searchTitles(query: String): List<NotebookSummary> {
        val escaped = query.trim().replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_")
        val hidden = deleted()
        return q.searchTitles("%$escaped%", ::summary).executeAsList().filterNot { it.id in hidden }
    }

    fun summary(id: String): NotebookSummary? = q.getNotebook(id).executeAsOneOrNull()?.let {
        summary(it.id, it.title, it.folder_id, it.created_at, it.modified_at, it.page_count, it.tags, it.favorite, it.opened_at, it.look)
    }

    private fun summary(
        id: String, title: String, folder: String?, created: Long, modified: Long, pages: Long,
        tags: String, favorite: Long, openedAt: Long, look: String,
    ) = NotebookSummary(id, title, folder, created, modified, pages.toInt(), tags.split('\n').filter { it.isNotBlank() }, favorite != 0L, openedAt, look.ifEmpty { null })

    /**
     * Creates a notebook. Every initial setting is written as an operation, so the notebook can
     * be rebuilt from its log alone. With [pdfPageSizes], one page is created per PDF page.
     */
    fun createNotebook(
        title: String,
        folderId: String? = null,
        pageSize: PageSize = PageSize.A4,
        template: Template = Template.Lined,
        pageCount: Int = 1,
        pdf: PdfRef? = null,
        pdfPageSizes: List<PageSize>? = null,
        id: String = newId(),
        /** Paper colour of the first pages and of new ones, and the cover; null for the normal ones. */
        paper: Int? = null,
        cover: app.anotelly.core.model.CoverLook? = null,
    ): String {
        val now = clock()
        val ops = ArrayList<Operation>()
        ops += Operation.EditMeta(MetaKeys.TITLE, title.trim().ifEmpty { "Untitled" })
        ops += Operation.EditMeta(MetaKeys.DEFAULT_TEMPLATE, template.id)
        ops += Operation.EditMeta(MetaKeys.PAGE_SIZE, MetaKeys.pageSizeValue(pageSize.width, pageSize.height))
        if (folderId != null) ops += Operation.EditMeta(MetaKeys.FOLDER, folderId)
        if (paper != null) ops += Operation.EditMeta(MetaKeys.DEFAULT_PAPER, MetaKeys.paperValue(paper))
        if (cover != null) ops += Operation.EditMeta(MetaKeys.COVER, cover.encode())
        if (pdf != null) ops += Operation.EditMeta(MetaKeys.PDF, MetaKeys.pdfValue(pdf.file, pdf.pageCount))
        if (pdfPageSizes != null) {
            pdfPageSizes.forEachIndexed { i, s ->
                ops += Operation.AddPage(PageInfo(newId(), Template.Blank, s.width, s.height, pdfPageIndex = i), i)
            }
        } else {
            repeat(pageCount.coerceAtLeast(1)) { i ->
                ops += Operation.AddPage(PageInfo(newId(), template, pageSize.width, pageSize.height, paper = paper), i)
            }
        }
        val state = NotebookState(baseMeta(id, now))
        ops.forEach { state.apply(it) }
        db.transaction {
            q.insertNotebook(
                id, state.meta.title, state.meta.folderId, now, now, state.pages.size.toLong(),
                ManifestCodec.encode(baseMeta(id, now), emptyList()), 0,
            )
            val seq = appendInTransaction(id, ops, now)
            writeSnapshotInTransaction(
                id, seq,
                SnapshotData(state.meta, state.pages, state.pages.associate { it.id to emptyList() }, emptySet()),
            )
        }
        return id
    }

    fun renameNotebook(id: String, title: String) {
        val t = title.trim().ifEmpty { "Untitled" }
        db.transaction {
            val now = clock()
            appendInTransaction(id, listOf(Operation.EditMeta(MetaKeys.TITLE, t)), now)
            q.setTitle(t, now, id)
        }
    }

    fun moveNotebook(id: String, folderId: String?) {
        db.transaction {
            val now = clock()
            appendInTransaction(id, listOf(Operation.EditMeta(MetaKeys.FOLDER, folderId)), now)
            q.setFolder(folderId, now, id)
        }
    }

    // Store dispatcher only. Retain dates, never page content or time-dependent counts.
    private val dueDates = mutableMapOf<String, LongArray>()
    fun dueCount(id: String, now: Long): Int {
        val dates = dueDates.getOrPut(id) { storedDueDates(id) }
        var low = 0
        var high = dates.size
        while (low < high) {
            val mid = (low + high) ushr 1
            if (dates[mid] <= now) low = mid + 1 else high = mid
        }
        return low
    }

    /** [dueCount] for several notebooks in one go (one transaction, so first-time counts are saved together). A notebook that is gone is left out. */
    fun dueCounts(ids: List<String>, now: Long): Map<String, Int> = db.transactionWithResult {
        val out = LinkedHashMap<String, Int>()
        for (id in ids) try { out[id] = dueCount(id, now) } catch (_: NotebookNotFoundException) { }
        out
    }

    /**
     * The due dates of a notebook's flashcards, sorted. They are kept next to the listing (a local setting),
     * valid for one state of the notebook's log, so the library does not open a notebook to count its cards:
     * a notebook with no change since the last count costs one small read.
     */
    private fun storedDueDates(id: String): LongArray {
        val row = q.listingStamp(id).executeAsOneOrNull() ?: throw NotebookNotFoundException(id)
        val stamp = dueStamp(latestEditSequence(id), row.modified_at, row.snapshot_seq)
        val key = dueKey(id)
        getSetting(key)?.let { saved ->
            if (saved.substringBefore('|') == stamp) {
                val list = saved.substringAfter('|')
                return if (list.isEmpty()) LongArray(0) else list.split(',').map { it.toLong() }.toLongArray()
            }
        }
        val source = q.cardsSource(id).executeAsOne()
        val dates = cardDueDates(id, source.manifest, source.snapshot_seq)
        putSetting(key, encodeDueDates(stamp, dates))
        return dates
    }

    private fun dueKey(id: String): String = "local.due.v1.$id"
    private fun dueStamp(head: Long, modified: Long, snapshot: Long) = "$head/$modified/$snapshot"
    private fun encodeDueDates(stamp: String, dates: LongArray) = stamp + "|" + dates.joinToString(",")

    /** Cards come from the saved manifest and the card operations after it; no page and no picture is read. */
    private fun cardDueDates(id: String, manifestText: String, snapshotSeq: Long): LongArray {
        val cards = LinkedHashMap<String, Flashcard>()
        try {
            for (c in ManifestCodec.decode(manifestText).cards) cards.getOrPut(c.id) { c }
        } catch (e: FormatException) {
            return load(id).state.cards.map { it.due }.toLongArray().apply { sort() } // damaged manifest: the full rebuild decides
        }
        for (row in q.opsAfter(id, snapshotSeq).executeAsList()) {
            val op = OpLogCodec.decodeFrame(fullFrame(row.seq, row.frame, row.total))?.op ?: continue
            if (op is Operation.PutCard) cards[op.card.id] = op.card else if (op is Operation.RemoveCard) cards.remove(op.cardId)
        }
        return cards.values.map { it.due }.toLongArray().apply { sort() }
    }

    fun deleteNotebook(id: String) = db.transaction {
        untrash(id)
        dueDates.remove(id)
        putSetting(KEY_COUNTER, counter.toString())
        floors.remove(id); for (k in listOf("sync.floor.", "sync.in.", "sync.out.")) q.deleteSetting(k + id)
        q.deleteSetting(dueKey(id))
        q.deleteAssets(id)
        q.deleteAudioRefs(id)
        q.deleteSealed(id)
        q.deleteOps(id)
        q.deletePageBlobs(id)
        q.deleteNotebook(id)
    }

    fun cover(id: String): ByteArray? = q.getCover(id).executeAsOneOrNull()?.cover
    fun setCover(id: String, png: ByteArray?) = q.setCover(png, id)
    fun thumbnail(notebookId: String, pageId: String): ByteArray? =
        q.getThumbnail(notebookId, pageId).executeAsOneOrNull()?.thumbnail
    fun setThumbnail(notebookId: String, pageId: String, png: ByteArray?) = q.setThumbnail(png, notebookId, pageId)

    // ---- Notebook content ----

    /**
     * Loads a notebook: snapshot + replay of later operations. Damaged page blobs or a damaged
     * manifest trigger a full replay of the operation log, which holds every edit.
     */
    /**
     * With [lazy], pages are not read: each page's strokes come in when something asks for them
     * ([NotebookState.pageSource], backed by [readPage]). A notebook that needs recovery (missing page
     * data, damaged manifest) is read whole, as before.
     */
    fun load(id: String, lazy: Boolean = false): LoadedNotebook {
        val row = q.getNotebook(id).executeAsOneOrNull() ?: throw NotebookNotFoundException(id)
        var manifestDamaged = false
        val rebuilt = HashSet<String>()
        val haveBlob = if (lazy) q.pageIdsWithBlob(id).executeAsList().toHashSet() else null
        val damagedPages = ArrayList<String>()
        var storedVersion = app.anotelly.core.model.format.NoteFormat.BASE_VERSION
        var state: NotebookState? = try {
            val manifest = ManifestCodec.decode(row.manifest)
            storedVersion = manifest.storedVersion
            // A save that only changed strokes does not rewrite the manifest, so its modified time can be older than the listing's.
            NotebookState(manifest.meta.let { if (row.modified_at > it.modifiedAt) it.copy(modifiedAt = row.modified_at) else it }).also { s ->
                s.restoreCards(manifest.cards)
                val sound = if (manifest.assets.any { app.anotelly.core.model.audio.Sound.isSound(it.mime) }) q.audioRefs(id).executeAsList().associate { it.asset_id to it.seq } else emptyMap()
                for (a in manifest.assets) {
                    if (app.anotelly.core.model.audio.Sound.isSound(a.mime)) {
                        // Sound stays in the log and is read when it is played.
                        val seq = sound[a.id]
                        if (seq == null) manifestDamaged = true else s.restoreAsset(soundAsset(a.id, seq))
                        continue
                    }
                    val row = q.getAsset(id, a.id).executeAsOneOrNull()
                    // A missing asset is damage: the full log replay below has its bytes.
                    if (row == null) manifestDamaged = true else s.restoreAsset(Asset(a.id, row.mime, complete(row.first_part,row.total) { q.assetPart(it.toString(),id,a.id).executeAsOne() }))
                }
                val lazyPages = haveBlob != null && manifest.pages.all { it.id in haveBlob }
                if (lazyPages) s.pageSource = lazySource(id, rebuilt)
                for (page in manifest.pages) {
                    if (lazyPages) { s.restoreLazyPage(page, manifest.elements[page.id].orEmpty()); continue }
                    val blob = q.getPageBlob(id, page.id).executeAsOneOrNull()
                    val decoded = blob?.let { StrokeCodec.decode(it) }
                    if (decoded == null || decoded.damaged) damagedPages += page.id
                    s.restorePage(page, decoded?.strokes ?: emptyList(), manifest.elements[page.id].orEmpty())
                }
            }
        } catch (e: FormatException) {
            manifestDamaged = true
            null
        }
        // A newer format version is not damage: let UnsupportedFormatVersionException propagate.

        val fullReplay = state == null || damagedPages.isNotEmpty() || manifestDamaged
        val fromSeq = if (fullReplay) 0L else row.snapshot_seq
        var skipped = 0
        var lastSeq = row.snapshot_seq
        val entries = ArrayList<OpLogEntry>()
        for (op in q.opsAfter(id, fromSeq).executeAsList()) {
            val entry = OpLogCodec.decodeFrame(fullFrame(op.seq,op.frame,op.total))
            if (entry == null) skipped++ else entries += entry
            lastSeq = maxOf(lastSeq, op.seq)
        }
        if (fullReplay) state = NotebookState(baseMeta(id, row.created_at))
        val s = state
        val lazyLoaded = s.unloadedPages.isNotEmpty()
        val replayedSound = entries.any { (it.op as? Operation.PutAsset)?.asset?.mime?.let(app.anotelly.core.model.audio.Sound::isSound) == true }
        var stampInLog = false
        entries.forEach {
            s.apply(it)
            val op = it.op
            if (op is Operation.AddStroke && (op.stroke.brush.stamp != null || app.anotelly.core.model.BrushIds.isStamp(op.stroke.brush.brushId))) stampInLog = true
        }
        if (replayedSound) for (r in q.audioRefs(id).executeAsList()) s.letGo(soundAsset(r.asset_id, r.seq))
        val stamps = stampInLog || storedVersion >= app.anotelly.core.model.format.NoteFormat.STAMP_VERSION ||
            (!lazyLoaded && s.pages.any { p -> s.strokes(p.id).any { it.brush.stamp != null || app.anotelly.core.model.BrushIds.isStamp(it.brush.brushId) } })
        return LoadedNotebook(s, lastSeq, LoadReport(manifestDamaged, damagedPages, skipped, fullReplay), rebuilt, stamps, storedVersion, row.cover != null)
    }

    /** One picture of a notebook, for reading the words in it. */
    fun assetBytes(notebookId: String, assetId: String): ByteArray? = q.getAsset(notebookId, assetId).executeAsOneOrNull()?.let { a ->
        complete(a.first_part, a.total) { q.assetPart(it.toString(), notebookId, assetId).executeAsOne() }
    }

    /** Library Find only needs stored text, visible ink, and the outlines that hide original strokes. */
    fun openLibraryFind(id: String): LibraryFindBook = db.transactionWithResult {
        val expected = activeLibraryFindRevision(id)
            ?: return@transactionWithResult LibraryFindBook(emptyList(), { false }) { null }
        val projection = if (expected.head == expected.snapshot) cleanLibraryProjection(id, expected.snapshot) else null
        val state = projection ?: load(id, lazy = true).state
        fun current() = activeLibraryFindRevision(id) == expected
        fun read(pageId: String): LibraryFindPage? {
            val page = state.page(pageId) ?: return null
            return LibraryFindPage(page.id, state.visibleStrokes(page.id).toList(), state.drawnElements(page.id).toList(), page)
                .also { state.evict(page.id) }
        }
        LibraryFindBook(state.pages.map { it.id }, { db.transactionWithResult { current() } }) { pageId ->
            db.transactionWithResult { if (current()) read(pageId) else null }
        }
    }

    private data class LibraryFindRevision(val modifiedAt: Long, val snapshot: Long, val head: Long)

    private fun activeLibraryFindRevision(id: String): LibraryFindRevision? {
        val row = q.listingStamp(id).executeAsOneOrNull() ?: return null
        if (id in deleted()) return null
        return LibraryFindRevision(row.modified_at, row.snapshot_seq, latestEditSequence(id))
    }

    private fun cleanLibraryProjection(id: String, snapshot: Long): NotebookState? {
        val row = q.cardsSource(id).executeAsOneOrNull() ?: return null
        if (snapshot != row.snapshot_seq) return null
        val manifest = try { ManifestCodec.decode(row.manifest) } catch (_: FormatException) { return null }
        val blobs = q.pageIdsWithBlob(id).executeAsList().toHashSet()
        if (manifest.pages.any { it.id !in blobs }) return null
        val knownAssets = manifest.assets.filterNot { app.anotelly.core.model.audio.Sound.isSound(it.mime) }.mapTo(HashSet()) { it.id }
        if (knownAssets.isNotEmpty() && !q.assetIdsForNotebook(id).executeAsList().toHashSet().containsAll(knownAssets))
            return null
        val state = NotebookState(manifest.meta)
        val outlines = manifest.elements.values.flatten().mapNotNullTo(HashSet()) { element ->
            element.outlineAsset?.takeIf { element.type == app.anotelly.core.model.ElementKind.InkText && it in knownAssets }
        }
        for (assetId in outlines) {
            val asset = q.getAsset(id, assetId).executeAsOneOrNull() ?: return null
            state.restoreAsset(Asset(assetId, asset.mime, complete(asset.first_part, asset.total) {
                q.assetPart(it.toString(), id, assetId).executeAsOne()
            }))
        }
        state.pageSource = lazySource(id, HashSet())
        for (page in manifest.pages) state.restoreLazyPage(page, manifest.elements[page.id].orEmpty())
        return state
    }

    /**
     * Reads the saved strokes of one page. A blob that is missing or damaged is rebuilt by replaying
     * the whole log (it holds every edit); [PageRead.damaged] says so, and the page should be saved again.
     */
    fun readPage(notebookId: String, pageId: String): PageRead {
        val blob = q.getPageBlob(notebookId, pageId).executeAsOneOrNull()
        val decoded = blob?.let { StrokeCodec.decode(it) }
        if (decoded != null && !decoded.damaged) return PageRead(decoded.strokes, false)
        val created = q.getNotebook(notebookId).executeAsOneOrNull()?.created_at ?: 0L
        val replayed = NotebookState(baseMeta(notebookId, created))
        for (op in q.opsAfter(notebookId, 0).executeAsList()) {
            OpLogCodec.decodeFrame(fullFrame(op.seq, op.frame, op.total))?.let { replayed.apply(it) }
        }
        return PageRead(replayed.strokes(pageId), true)
    }

    private fun lazySource(notebookId: String, rebuilt: MutableSet<String>) = PageSource { pageId ->
        val read = readPage(notebookId, pageId)
        if (read.damaged) rebuilt += pageId
        read.strokes
    }

    /** Appends operations to the log. Returns the sequence number of the last one. */
    fun append(notebookId: String, ops: List<Operation>, timestampMs: Long = clock()): Long =
        db.transactionWithResult { appendInTransaction(notebookId, ops, timestampMs) }

    private fun appendInTransaction(notebookId: String, ops: List<Operation>, ts: Long): Long {
        dueDates.remove(notebookId)
        if (ops.isEmpty()) return q.maxSeq(notebookId).executeAsOneOrNull()?.MAX ?: 0L
        val floor = floors.getOrPut(notebookId) { getSetting("sync.floor.$notebookId")?.toLongOrNull() ?: 0L }
        val at = maxOf(ts, floor + 1)
        for (op in ops) {
            val entry = OpLogEntry(deviceId, ++counter, at, op)
            q.appendOp(notebookId, deviceId, entry.counter, at, OpLogCodec.encodeFrame(entry))
            noteSound(notebookId, op)
        }
        return q.lastRowId().executeAsOne()
    }

    /** Remembers where the sound just written lies in the log. */
    private fun noteSound(notebookId: String, op: Operation) {
        if (op is Operation.PutAsset && app.anotelly.core.model.audio.Sound.isSound(op.asset.mime)) q.insertAudioRef(notebookId, op.asset.id, q.lastRowId().executeAsOne())
    }

    private fun soundAsset(id: String, seq: Long) = Asset.lazy(id, app.anotelly.core.model.audio.Sound.MIME) {
        val head = q.frameHead(seq).executeAsOneOrNull() ?: return@lazy ByteArray(0)
        (OpLogCodec.decodeFrame(fullFrame(seq, head.first_part, head.total))?.op as? Operation.PutAsset)?.asset?.bytes ?: ByteArray(0)
    }

    /** The sound asset [assetId] of [notebookId] that reads itself from the log; null when it is not written yet. */
    fun storedSound(notebookId: String, assetId: String): Asset? = q.audioRefs(notebookId).executeAsList().firstOrNull { it.asset_id == assetId }?.let { soundAsset(assetId, it.seq) }

    fun updateListing(meta: NotebookMeta, pageCount: Int) =
        q.updateListing(meta.title, meta.folderId, meta.modifiedAt, pageCount.toLong(), meta.tags.joinToString("\n"), if (meta.favorite) 1 else 0, meta.cover.orEmpty(), meta.id)

    /** Writes a snapshot valid up to [seq]: the manifest plus the stroke blobs of changed pages. */
    fun writeSnapshot(notebookId: String, seq: Long, data: SnapshotData) =
        db.transaction { writeSnapshotInTransaction(notebookId, seq, data) }

    private fun writeSnapshotInTransaction(notebookId: String, seq: Long, data: SnapshotData) {
        dueDates.remove(notebookId)
        for (pageId in data.removedPages) q.deletePageBlob(notebookId, pageId)
        for ((pageId, strokes) in data.dirtyPages) {
            val blob = StrokeCodec.encode(strokes)
            // One write of the blob: update the row if it is there, else insert it.
            if (q.pageBlobExists(notebookId, pageId).executeAsOneOrNull() != null) q.updatePageStrokes(blob, notebookId, pageId)
            else q.insertPage(notebookId, pageId, blob)
        }
        for (a in data.assets) if (a.id in data.newAssets && !app.anotelly.core.model.audio.Sound.isSound(a.mime)) q.insertAssetIfMissing(notebookId, a.id, a.mime, a.bytes)
        if (data.writeManifest) q.updateSnapshot(ManifestCodec.encode(data.meta, data.pages, { data.elements[it].orEmpty() }, data.cards, data.assets, data.formatVersion, strokeGroups = data.dirtyPages.values.any { l -> l.any { it.group != null } }), seq, notebookId)
        else q.updateSnapshotSeq(seq, notebookId)
        q.updateListing(
            data.meta.title, data.meta.folderId, data.meta.modifiedAt, data.pages.size.toLong(),
            data.meta.tags.joinToString("\n"), if (data.meta.favorite) 1 else 0, data.meta.cover.orEmpty(), notebookId,
        )
        if (data.writeManifest) {
            val key = dueKey(notebookId)
            // The cards just written are authoritative only if no later operations need replaying.
            // Keep this local cache in the same transaction as the manifest and listing. A page-
            // only autosave provides no card payload and does not add a cache write to the pen path.
            if (data.formatVersion in 1..app.anotelly.core.model.format.NoteFormat.CURRENT_VERSION &&
                latestEditSequence(notebookId) == seq) {
                // Match replay's first card per ID if a caller supplied duplicate manifest rows.
                val dates = data.cards.distinctBy { it.id }.map { it.due }.toLongArray().apply { sort() }
                putSetting(key, encodeDueDates(dueStamp(seq, data.meta.modifiedAt, seq), dates))
            } else q.deleteSetting(key)
        }
    }

    private fun fullFrame(seq: Long,first: ByteArray,total: Long) =
        complete(first,total) { q.framePart(it.toString(),seq).executeAsOne() }

    private inline fun complete(first: ByteArray,total: Long,read: (Long) -> ByteArray): ByteArray {
        if (first.size.toLong() == total) return first
        val result = first.copyOf(total.toInt())
        var pos = first.size
        while (pos < result.size) {
            val next = read(pos.toLong()+1)
            check(next.isNotEmpty()) { "Missing picture data" }
            next.copyInto(result,pos)
            pos += next.size
        }
        return result
    }

    /** All log entries of a notebook, in order (damaged frames skipped). */
    fun opLog(notebookId: String): List<OpLogEntry> =
        q.opsAfter(notebookId, 0).executeAsList().mapNotNull { OpLogCodec.decodeFrame(fullFrame(it.seq,it.frame,it.total)) }

    /**
     * The undo and redo stacks of [notebookId], rebuilt from the history marks at the end of its
     * log (at most [limit] steps each). Reads only as much of the log as it needs. Notebooks
     * written before history was saved have none. A load that cannot finish (damaged frames)
     * returns what it found.
     */
    fun loadHistory(notebookId: String, limit: Int): RestoredHistory {
        var window = limit.toLong() * 3 + 60
        while (true) {
            val rows = q.opsTail(notebookId, window).executeAsList()
            val entries = rows.asReversed().mapNotNull { OpLogCodec.decodeFrame(fullFrame(it.seq,it.frame,it.total)) }
            val result = HistoryRebuild.rebuild(entries, limit)
            if (!result.incomplete || rows.size < window) return result
            window *= 3
        }
    }

    /** Sizes of notebook [id] in the working database (the log, stroke data, pictures, manifest). */
    fun notebookSizes(id: String): NotebookSizes = q.notebookSizes(id).executeAsOne().let {
        NotebookSizes(it.log_entries, it.log_bytes, it.stroke_bytes, it.asset_bytes, it.manifest_bytes)
    }

    /** Raw rows for export: framed entries exactly as stored. */
    fun opLogFrames(notebookId: String): List<ByteArray> = q.opsAfter(notebookId, 0).executeAsList().map { fullFrame(it.seq,it.frame,it.total) }

    /** Imports a notebook from its parts (used by archive import). Replaces any notebook with the same id. */
    fun importNotebook(state: NotebookState, log: List<OpLogEntry>) = db.transaction {
        val id = state.meta.id
        q.deleteOps(id); q.deletePageBlobs(id); q.deleteNotebook(id); q.deleteAssets(id); q.deleteAudioRefs(id)
        q.insertNotebook(
            id, state.meta.title, state.meta.folderId, state.meta.createdAt, state.meta.modifiedAt,
            state.pages.size.toLong(), ManifestCodec.encode(state.meta, emptyList()), 0,
        )
        var seq = 0L
        for (e in log) {
            q.appendOp(id, e.deviceId, e.counter, e.timestampMs, OpLogCodec.encodeFrame(e))
            seq = q.lastRowId().executeAsOne()
            noteSound(id, e.op)
            if (e.deviceId == deviceId && e.counter > counter) counter = e.counter
        }
        writeSnapshotInTransaction(
            id, seq,
            SnapshotData(
                state.meta, state.pages, state.pages.associate { it.id to state.strokes(it.id) }, emptySet(),
                elements = state.pages.associate { it.id to state.elements(it.id) },
                cards = state.cards.toList(),
                assets = state.assets.values.toList(),
                newAssets = state.assets.keys.toSet(),
                formatVersion = app.anotelly.core.model.format.NoteFormat.versionFor(state),
            ),
        )
    }

    /**
     * Copies notebook [id], with its pages, pictures, cards and history, under a new id that is returned. The copy's
     * title gets " (copy)"; it stays in the same folder and is not a favourite. A PDF file is the caller's to copy.
     */
    fun duplicateNotebook(id: String, copy: String = newId()): String = db.transactionWithResult {
        require(summary(copy) == null)
        val source = load(id).state
        val state = NotebookState(source.meta.copy(id = copy))
        for (page in source.pages) state.restorePage(page, source.strokes(page.id), source.elements(page.id))
        state.restoreCards(source.cards.toList())
        source.assets.values.forEach(state::restoreAsset)
        importNotebook(state, opLog(id))
        renameNotebook(copy, copyTitle(source.meta.title))
        if (source.meta.favorite) setFavorite(copy, false)
        // The first-page picture on the shelf.
        q.setCover(q.getCover(id).executeAsOneOrNull()?.cover, copy)
        copy
    }

    /** "Maths (copy)", then "Maths (copy 2)" and so on, skipping titles in use. */
    private fun copyTitle(title: String): String {
        val used = q.listNotebooks(::summary).executeAsList().mapTo(HashSet()) { it.title }
        val base = title.replace(Regex(" \\(copy( \\d+)?\\)$"), "")
        if ("$base (copy)" !in used) return "$base (copy)"
        var n = 2
        while ("$base (copy $n)" in used) n++
        return "$base (copy $n)"
    }

    // ---- Sync (Sync.kt) ----

    internal fun maxOwnCounter(id: String): Long? = q.opKeys(id).executeAsList().filter { it.device_id == deviceId }.maxOfOrNull { it.counter }

    /** Adds [came] to notebook [id] (or creates it) in the order all devices agree on. How many edits were new, and what its cover is drawn from. */
    internal fun mergeInto(id: String, came: List<OpLogEntry>): Pair<Int, SnapshotData?> {
        val have = q.opKeys(id).executeAsList().mapTo(HashSet()) { it.device_id to it.counter }
        val new = came.filter { (it.deviceId to it.counter) !in have && it.op !is Operation.HistoryMark }.distinctBy { it.deviceId to it.counter }
        if (new.isEmpty()) return 0 to null
        val before = q.getNotebook(id).executeAsOneOrNull()
        val merged = LogMerge.merge(opLog(id).filter { it.op !is Operation.HistoryMark } + new)
        val state = LogMerge.replay(id, before?.created_at ?: merged.minOf { it.timestampMs }, merged)
        // Not a whole notebook yet: its first files are still on the way.
        if (state.pages.isEmpty()) throw IncompleteNotebook()
        db.transaction {
            importNotebook(state, merged)
            before?.let { q.setOpened(it.opened_at, id); q.setCover(it.cover, id) }
            val last = merged.maxOf { it.timestampMs }
            floors[id] = last; putSetting("sync.floor.$id", last.toString())
            // A folder that is not here yet arrives with the shelf.
            state.meta.folderId?.let { f -> if (folders().none { it.id == f }) q.insertFolderIfMissing(f, "Folder", clock(), null) }
        }
        val first = state.pages.first()
        return new.size to SnapshotData(state.meta, state.pages.toList(), emptyMap(), emptySet(), app.anotelly.core.model.PaintOrder.of(state.visibleStrokes(first.id)).toList(), mapOf(first.id to state.elements(first.id)), assets = state.assets.values.toList())
    }

    /** Folders and Trash as things with a name and a value. */
    internal fun shelfNow(): Map<String, String> = buildMap {
        for (f in folders()) put("folder:" + f.id, (f.parentId ?: "") + "|" + f.name)
        for (id in deleted().keys) put("trash:$id", "1")
    }

    internal fun applyShelf(changes: Map<String, String?>, gone: String, inUse: (String) -> Boolean) = db.transaction {
        for ((k, v) in changes) {
            val id = k.substringAfter(':')
            when (k.substringBefore(':')) {
                "folder" -> if (v == null) { if (folders().any { it.id == id }) deleteFolder(id) } else {
                    q.insertFolderIfMissing(id, v.substringAfter('|'), clock(), null); q.renameFolder(v.substringAfter('|'), id); q.setFolderParent(v.substringBefore('|').ifEmpty { null }, id)
                }
                "trash" -> if (!inUse(id) && summary(id) != null && id !in sealedNotebooks()) when (v) { null -> untrash(id); gone -> deleteNotebook(id); else -> trash(id) }
            }
        }
        repairFolderTree()
    }

    // ---- Locked notebooks (Vault.kt) ----

    internal fun sealedNotebooks(): Set<String> = q.sealedIds().executeAsList().toSet()

    internal fun sealedBlock(id: String): ByteArray? = q.sealedHead(id).executeAsOneOrNull()?.let { head ->
        complete(head.first_part, head.total) { q.sealedPart(it.toString(), id).executeAsOne() }
    }

    /** Stores [data] and removes every readable row of notebook [id] but its name and place. SQLite writes zeros over what it frees (`secure_delete`, set by [JvmStore] and [AndroidStore] on every connection). */
    internal fun replaceWithSealed(id: String, data: ByteArray) {
        val row = summary(id) ?: throw NotebookNotFoundException(id)
        db.transaction {
            q.putSealed(id, data)
            putSetting(KEY_COUNTER, counter.toString())
            val created = row.createdAt
            q.deleteOps(id); q.deletePageBlobs(id); q.deleteAssets(id); q.deleteAudioRefs(id)
            q.setCover(null, id)
            q.deleteSetting(dueKey(id)); dueDates.remove(id)
            q.deleteSetting("view.$id")
            val shell = NotebookMeta(id = id, title = row.title, createdAt = created, modifiedAt = row.modifiedAt, folderId = row.folderId)
            q.updateSnapshot(ManifestCodec.encode(shell, emptyList()), 0, id)
            q.updateListing(row.title, row.folderId, row.modifiedAt, 0, "", if (row.favorite) 1 else 0, row.cover.orEmpty(), id)
        }
        // Where the database keeps a write-ahead file, the old pages leave it too.
        runCatching { driver.executeQuery(null, "PRAGMA wal_checkpoint(TRUNCATE)", { app.cash.sqldelight.db.QueryResult.Value(it.next().value) }, 0) }
    }

    /** Puts the readable notebook back. What was changed on its shelf entry meanwhile (name, folder, favourite) is applied to it. */
    internal fun unsealInto(state: NotebookState, log: List<OpLogEntry>) {
        val id = state.meta.id
        val since = opLog(id).map { it.op }.filterIsInstance<Operation.EditMeta>()
        val before = summary(id)
        db.transaction {
            importNotebook(state, log)
            if (since.isNotEmpty()) { appendInTransaction(id, since, clock()); val meta = load(id).state.meta; q.updateListing(meta.title, meta.folderId, meta.modifiedAt, state.pages.size.toLong(), meta.tags.joinToString("\n"), if (meta.favorite) 1 else 0, meta.cover.orEmpty(), id) }
            before?.let { q.setOpened(it.openedAt, id) }
        }
    }

    internal fun dropSealed(id: String) = q.deleteSealed(id)

    /** Puts a sealed block from a backup on the shelf under [title]. */
    internal fun addSealed(id: String, title: String, data: ByteArray) = db.transaction {
        val now = clock()
        q.insertNotebook(id, title, null, now, now, 0, ManifestCodec.encode(NotebookMeta(id = id, title = title, createdAt = now, modifiedAt = now), emptyList()), 0)
        q.putSealed(id, data)
    }

    /** Test hook: overwrite raw stored bytes to simulate corruption. */
    internal fun corruptPageBlobForTest(notebookId: String, pageId: String, bytes: ByteArray) =
        q.updatePageStrokes(bytes, notebookId, pageId)

    internal fun manifestTextForTest(notebookId: String): String = q.getNotebook(notebookId).executeAsOne().manifest

    internal fun corruptManifestForTest(notebookId: String, text: String) {
        val row = q.getNotebook(notebookId).executeAsOne()
        q.updateSnapshot(text, row.snapshot_seq, notebookId)
    }

    private fun baseMeta(id: String, created: Long) =
        NotebookMeta(id = id, title = "Untitled", createdAt = created, modifiedAt = created)

    companion object {
        private const val KEY_DEVICE_ID = "deviceId"
        private const val KEY_COUNTER = "counter.high"
        const val RECENT_LIMIT = 30L
    }
}

/** The ids of folders whose parent link must be dropped so the tree has no loop and no dangling parent. */
internal fun folderParentFixes(folders: List<Folder>): List<String> {
    val parent = HashMap<String, String?>()
    for (f in folders) parent[f.id] = f.parentId
    val fixes = ArrayList<String>()
    for ((id, p) in parent.entries.toList()) if (p != null && p !in parent) { parent[id] = null; fixes += id }
    val done = HashSet<String>()
    for (start in parent.keys.toList()) {
        val path = HashSet<String>()
        var cur: String? = start
        while (cur != null && cur !in done) {
            path.add(cur)
            val next = parent[cur]
            if (next != null && next in path) { parent[cur] = null; fixes += cur; break }
            cur = next
        }
        done.addAll(path)
    }
    return fixes
}
