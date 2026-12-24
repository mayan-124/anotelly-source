package app.anotelly.core.storage

import app.anotelly.core.model.NotebookMeta
import app.anotelly.core.model.NotebookState
import app.anotelly.core.model.format.FormatException
import app.anotelly.core.model.format.ManifestCodec
import app.anotelly.core.model.format.StrokeCodec
import app.anotelly.core.model.newId
import app.anotelly.core.model.oplog.OpLogCodec
import app.anotelly.core.model.oplog.OpLogEntry
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * The native notebook file (`.anote`): a zip holding the note format exactly as stored.
 *
 * ```
 * manifest.json            formatVersion, notebook meta, page list
 * pages/<pageId>.strokes   stroke blob per page
 * assets/<assetId>         a file stored in the notebook (format 2), listed in the manifest
 * oplog.bin                the full operation log
 * background.pdf           the PDF background, if any (manifest pdf.file)
 * ```
 * Readers ignore entries they do not know. Windows v2 reads the same file.
 */
object NotebookArchive {
    const val EXTENSION = "anote"
    const val MANIFEST = "manifest.json"
    const val OPLOG = "oplog.bin"
    private const val PAGE_DIR = "pages/"
    private const val PAGE_EXT = ".strokes"
    private const val ASSET_DIR = "assets/"
    /** Refuse archive entries bigger than this (protects against zip bombs). */
    private const val MAX_ENTRY_BYTES = 512L * 1024 * 1024
    private val SAFE_ID = Regex("[A-Za-z0-9_-]{1,100}")

    class Contents(val state: NotebookState, val log: List<OpLogEntry>, val pdf: ByteArray?, val report: LoadReport)

    /** Writes notebook [notebookId] from [store]. [pdf] supplies the PDF bytes stream, if any. */
    fun write(store: NoteStore, notebookId: String, pdf: (() -> InputStream?)?, out: OutputStream) {
        val loaded = store.load(notebookId)
        val state = loaded.state
        val zip = ZipOutputStream(out)
        zip.putNextEntry(ZipEntry(MANIFEST))
        zip.write(ManifestCodec.encode(state.meta, state.pages, state::elements, state.cards, state.assets.values, app.anotelly.core.model.format.NoteFormat.versionFor(state), strokeGroups = state.pages.any { pg -> state.strokes(pg.id).any { it.group != null } }).encodeToByteArray())
        zip.closeEntry()
        for (page in state.pages) {
            zip.putNextEntry(ZipEntry(PAGE_DIR + page.id + PAGE_EXT))
            zip.write(StrokeCodec.encode(state.strokes(page.id)))
            zip.closeEntry()
        }
        // Sound is already in the edit history below; writing it twice would double the file.
        for (a in state.assets.values) if (!app.anotelly.core.model.audio.Sound.isSound(a.mime)) {
            zip.putNextEntry(ZipEntry(ASSET_DIR + a.id))
            zip.write(a.bytes)
            zip.closeEntry()
        }
        zip.putNextEntry(ZipEntry(OPLOG))
        zip.write(OpLogCodec.encodeLog(store.opLog(notebookId)))
        zip.closeEntry()
        val pdfName = state.meta.pdf?.file
        if (pdfName != null && pdf != null) {
            pdf()?.use { input ->
                zip.putNextEntry(ZipEntry(pdfName))
                input.copyTo(zip)
                zip.closeEntry()
            }
        }
        zip.finish()
    }

    /**
     * Reads an archive. Damaged pages or a damaged manifest are rebuilt from the operation log.
     * Throws [FormatException] when neither manifest nor log can be read, and
     * [app.anotelly.core.model.format.UnsupportedFormatVersionException] for newer formats.
     */
    fun read(input: InputStream, strictBackup: Boolean = false): Contents {
        val entries = HashMap<String, ByteArray>()
        ZipInputStream(input).use { zip ->
            while (true) {
                val e = zip.nextEntry ?: break
                if (e.isDirectory) continue
                if (entries.containsKey(e.name)) throw FormatException("Duplicate notebook entry")
                entries[e.name] = readLimited(zip)
            }
        }
        if (strictBackup && OPLOG !in entries) throw FormatException("Missing edit history")
        val logResult = entries[OPLOG]?.let { OpLogCodec.decodeLog(it) }
        val log = logResult?.entries ?: emptyList()

        var manifestDamaged = false
        val manifest = entries[MANIFEST]?.let {
            try {
                ManifestCodec.decode(it.decodeToString())
            } catch (e: FormatException) {
                manifestDamaged = true
                null
            }
        }
        if (manifest == null) manifestDamaged = true
        if (manifest == null && log.isEmpty()) throw FormatException("Not a notebook file: no readable manifest or edit history")

        val damagedPages = ArrayList<String>()
        var state: NotebookState? = manifest?.let { m ->
            NotebookState(m.meta).also { s ->
                s.restoreCards(m.cards)
                val sound = HashMap<String, ByteArray>()
                for (e in log) (e.op as? app.anotelly.core.model.oplog.Operation.PutAsset)?.asset?.let { if (app.anotelly.core.model.audio.Sound.isSound(it.mime)) sound[it.id] = it.bytes }
                for (a in m.assets) {
                    val bytes = entries[ASSET_DIR + a.id] ?: sound[a.id]
                    if (bytes == null) damagedPages += "asset:" + a.id else s.restoreAsset(app.anotelly.core.model.Asset(a.id, a.mime, bytes))
                }
                for (p in m.pages) {
                    val blob = entries[PAGE_DIR + p.id + PAGE_EXT]?.let { StrokeCodec.decode(it) }
                    if (blob == null || blob.damaged) damagedPages += p.id
                    s.restorePage(p, blob?.strokes ?: emptyList(), m.elements[p.id].orEmpty())
                }
            }
        }
        val rebuild = state == null || (damagedPages.isNotEmpty() && log.isNotEmpty())
        if (rebuild) {
            val base = manifest?.meta ?: NotebookMeta(newId(), "Untitled", 0, 0)
            state = NotebookState.replay(NotebookMeta(base.id, "Untitled", base.createdAt, base.createdAt), log)
        }
        val s = state!!
        val pdf = s.meta.pdf?.file?.let { entries[it] }
        return Contents(
            s, log, pdf,
            LoadReport(manifestDamaged, damagedPages, logResult?.skippedFrames ?: 0, recoveredFromLog = rebuild),
        )
    }

    /**
     * Imports an archive into [store] and returns the notebook id. With [asCopyWhenExists], a
     * notebook whose id already exists is imported under a new id with " (copy)" added to the
     * title; otherwise it replaces the existing one. [savePdf] stores the PDF bytes.
     * Title and folder fixes are appended as operations, so the log still rebuilds the notebook.
     */
    fun import(
        store: NoteStore,
        input: InputStream,
        asCopyWhenExists: Boolean,
        savePdf: (notebookId: String, bytes: ByteArray) -> Unit,
    ): String {
        val c = read(input)
        var state = c.state
        val copy = asCopyWhenExists && store.summary(state.meta.id) != null
        // The apps use the id as a file name (the saved PDF), so an id from a file that is not a plain
        // token (path separators, "..", drive letters) is replaced by a new one.
        if (copy || !SAFE_ID.matches(state.meta.id)) state = state.withId(newId())
        val id = state.meta.id
        store.importNotebook(state, c.log)
        if (copy) store.renameNotebook(id, state.meta.title + " (copy)")
        // The notebook's folder may not exist on this device: move it to the top level.
        val folder = state.meta.folderId
        if (folder != null && store.folders().none { it.id == folder }) store.moveNotebook(id, null)
        if (c.pdf != null) savePdf(id, c.pdf)
        return id
    }

    private fun readLimited(input: InputStream): ByteArray {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(64 * 1024)
        var total = 0L
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            total += n
            if (total > MAX_ENTRY_BYTES) throw FormatException("Archive entry too large")
            out.write(buf, 0, n)
        }
        return out.toByteArray()
    }
}

/** A copy of this state under another notebook id (the log has no notebook ids in it). */
fun NotebookState.withId(id: String): NotebookState {
    val src = this
    return NotebookState(meta.copy(id = id)).also { s ->
        src.pages.forEach { s.restorePage(it, src.strokes(it.id), src.elements(it.id)) }
        s.restoreCards(src.cards.toList())
        src.assets.values.forEach(s::restoreAsset)
    }
}
