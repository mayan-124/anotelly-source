package app.anotelly.core.storage

import app.anotelly.core.model.Template
import app.anotelly.core.model.format.FormatException
import kotlinx.serialization.json.*
import java.io.*
import java.security.MessageDigest
import java.util.zip.CRC32
import java.util.zip.ZipFile

/** The preference keys a restore can bring back. */
val RESTORABLE_SETTINGS = setOf(
    // How it looks and where things are.
    "ui.theme", "ui.darkPaper", "ui.deskTheme", "ui.language", "ui.textSize", "ui.contrast", "ui.leftHanded", "ui.shelfEdge", "ui.floatingBar", "ui.shelfTools", "ink.quick.pen", "ink.quick.highlighter", "ink.quick.shown",
    "shelf.sort", "shelf.names", "shelf.view", "shelf.size", "shelf.today", "shelf.streak", "shelf.folderColours", "hints.tape", "hints.desk",
    // New pages, pens, colours and tools.
    "new.template", "new.pageSize", "pens.favorites", "pens.recentColors", "pens.pinned", "pens.recent", "pens.current", "pens.savedColors", "colours.palettes", "colours.palette", "pens.beautify", "pens.snapShapes", "pens.holdMs",
    "ink.highlighterBehind", "ink.gestures", "eraser.config", "eraser.tape", "shape.config", "bucket.config", "text.style", "pdf.markup", "pictures.import", "insert.defaults", "lasso.mode", "select.prefs",
    "laser.color", "laser.sizeDp", "laser.fadeMs", "laser.mode", "view.zoom", "history.tapUndo", "history.tapRedo", "history.tapSpeed", "history.depth", "history.keep",
    // Studying, reading of handwriting, favourite web pages.
    "review.full", "study.plan.v1", "study.activity.v1", "focus.config", "focus.log", "handwriting", "web.favourites",
)
/** Settings of each pen type, by its id. */
private val PEN_SETTING = Regex("pens\\.(config|widthRange)\\.[a-z.]{2,30}")
/** Whether a backup may carry [key]. Keys for services, passcodes, sync, what was visited and what belongs to one device's hardware never leave it. */
fun isPortableSetting(key: String) = key in RESTORABLE_SETTINGS || PEN_SETTING.matches(key)

private const val LONGEST_SETTING = 200_000
internal fun safeSetting(key: String, value: String) = when (key) {
    "ui.theme" -> value in setOf("light", "dark", "system")
    "ui.darkPaper" -> value in setOf("true", "false")
    "new.template" -> Template.builtIn.any { it.id == value }
    // The app reads each of these leaving out what is damaged; here only size and stray characters are checked.
    else -> isPortableSetting(key) && value.length <= LONGEST_SETTING && value.none { it < ' ' && it != '\n' && it != '\t' }
}

private fun valid(condition: Boolean) {
    if (!condition) throw FormatException("Backup incomplete, damaged or changed.")
}

/** [withoutPdf]: the backup says itself that this notebook's PDF was not on the device when it was made. */
internal fun validateNotebook(id: String, bytes: ByteArray, withoutPdf: Boolean = false): NotebookArchive.Contents {
    valid(id.matches(Regex("[A-Za-z0-9_-]{1,100}")))
    val c = NotebookArchive.read(bytes.inputStream(), strictBackup = true)
    val s = c.state
    valid(c.report.clean && s.meta.id == id && s.pages.isNotEmpty())
    valid(s.pages.map { it.id }.distinct().size == s.pages.size)
    s.meta.defaultBackground?.let { valid(s.asset(it) != null) }
    if (s.meta.pdf != null) valid(if (withoutPdf) c.pdf == null || c.pdf.isNotEmpty() else c.pdf != null && c.pdf.isNotEmpty())
    for (page in s.pages) {
        page.background?.let { valid(s.asset(it) != null) }
        for (e in s.elements(page.id)) {
            e.sourceAssetId?.let { valid(s.asset(it) != null) }
            e.assetId?.let { valid(s.asset(it) != null) }
            e.outlineAsset?.let { valid(s.asset(it) != null) }
        }
    }
    return c
}

/** A checked temporary copy. Decode one notebook at a time, then recheck before writing. */
class RestorePlan private constructor(
    private val archive: File,
    private val fingerprint: ByteArray,
    private val folders: List<Folder>,
    private val settings: Map<String,String>,
    private val books: Map<String,BackupBook>,
    private val deleted: Set<String>,
    private val existing: Map<String,NotebookSummary>,
    private val localTrash: Set<String>,
    private val localEdited: Map<String,Long>,
    private val localEditSequence: Map<String,Long>,
    /** Locked notebooks of the backup that this device does not have: id to title. They are put back still locked. */
    private val locked: Map<String,String> = emptyMap(),
    private val withoutPdf: Set<String> = emptySet(),
) : Closeable {
    private class BackupBook(val title: String, val editedAt: Long)

    val count get() = books.size
    /** Locked notebooks in the backup that this device does not have. */
    val lockedCount get() = locked.size
    val conflicts get() = books.filterKeys { it in existing }.mapValues { it.value.title }
    val items get() = books.map { (id, book) ->
        val state = when (id) {
            in localTrash -> RestoreState.InTrash
            in existing -> RestoreState.InLibrary
            else -> RestoreState.New
        }
        RestoreItem(id, book.title, state, id in deleted, existing[id]?.title, book.editedAt, localEdited[id])
    }
    val settingNames get() = settings.keys.toList()

    override fun close() { archive.delete() }

    /** Whether the backup version of [id] is read: always when new, otherwise only when chosen. */
    private fun writes(id: String, choices: Map<String,RestoreChoice>) =
        id !in existing || choices[id] == RestoreChoice.Replace

    private fun checkChoices(choices: Map<String,RestoreChoice>) {
        valid(existing.keys.containsAll(choices.keys))
        valid(choices.all { (id, choice) -> choice != RestoreChoice.MoveFromTrash || id in localTrash })
        valid(fingerprint.contentEquals(digest(archive)))
    }

    /** [choices] covers notebooks already here; any not named is skipped. */
    fun applyFiles(store: NoteStore, choices: Map<String,RestoreChoice>, preferences: Boolean, pdfFor: (String) -> File): Backup.Result {
        recoverRestore(store, pdfFor)
        checkChoices(choices)
        checkUnchanged(store)
        val swaps = mutableMapOf<String, PdfSwap>()
        ZipFile(archive).use { zip ->
            for (id in books.keys) {
                if (!writes(id, choices)) continue
                val content = validateNotebook(id, zip.bytes("notebooks/$id.anote"), id in withoutPdf)
                val bytes = content.pdf
                val old = id in existing && store.load(id).state.meta.pdf != null
                // The backup has no copy of a PDF this notebook uses: the one here stays.
                val keep = bytes == null && content.state.meta.pdf != null
                if (!keep && (old || bytes != null)) swaps[id] = PdfSwap.prepare(id, pdfFor(id), old, bytes)
            }
        }
        val records = swaps.values.toList()
        valid(records.map { it.target.canonicalPath.lowercase() }.distinct().size == records.size)
        journal(store, records, false)
        try {
            return apply(store, choices, preferences, {
                swaps.values.forEach { it.retire() }
                journal(store, records, true)
            }) { id, bytes -> swaps.getValue(id).install(bytes) }
        } finally {
            recoverRestore(store) { swaps.getValue(it).target }
        }
    }

    /** The preview must still describe this device, or a choice could hit a copy the user never saw. */
    private fun checkUnchanged(store: NoteStore) {
        val now = books.keys.mapNotNull { store.summary(it) }.associateBy { it.id }
        val trash = store.trashed().map { it.id }.filter { it in books }.toSet()
        if (now != existing || trash != localTrash ||
            localEditSequence.any { (id, seq) -> store.latestEditSequence(id) != seq }
        ) {
            throw FormatException("Your library changed since this preview. Choose the backup again.")
        }
    }

    internal fun apply(store: NoteStore, choices: Map<String,RestoreChoice>, preferences: Boolean, beforeCommit: () -> Unit = {}, savePdf: (String, ByteArray) -> Unit): Backup.Result {
        checkChoices(choices)
        var restored = 0
        var moved = 0
        store.restoreTransaction {
            checkUnchanged(store)
            val imports = books.keys.filter { writes(it, choices) }
            // Only moving notebooks out of Trash reads nothing from the backup, its folders included.
            if (imports.isNotEmpty() || RestoreChoice.MoveFromTrash !in choices.values) {
                for (f in folders) store.ensureFolder(f.id, f.name, f.parentId)
                store.repairFolderTree()
            }
            ZipFile(archive).use { zip ->
                for (id in imports) {
                    val content = validateNotebook(id, zip.bytes("notebooks/$id.anote"), id in withoutPdf)
                    val state = content.state
                    content.pdf?.let { savePdf(id, it) }
                    store.importNotebook(state, content.log)
                    // A replaced copy stays where it was. Trashing again restarts its retention period.
                    val toTrash = if (id in existing) id in localTrash else id in deleted
                    if (toTrash) store.trash(id) else store.untrash(id)
                    val folder = state.meta.folderId
                    if (folder != null && store.folders().none { it.id == folder }) store.moveNotebook(id, null)
                    restored++
                }
            }
            if (imports.isNotEmpty() || choices.isEmpty()) ZipFile(archive).use { zip ->
                for ((id, title) in locked) if (store.summary(id) == null) { store.addSealed(id, title, zip.bytes("${Backup.LOCKED}$id.${Backup.SEALED}")); restored++ }
            }
            for ((id, choice) in choices) {
                if (choice == RestoreChoice.MoveFromTrash) {
                    store.untrash(id)
                    moved++
                }
            }
            beforeCommit()
            if (preferences) settings.forEach { (key, value) -> store.putSetting(key, value) }
        }
        return Backup.Result(restored, emptyList(), moved)
    }

    companion object {
        private fun digest(file: File): ByteArray {
            val md = MessageDigest.getInstance("SHA-256")
            file.inputStream().use { input ->
                val buf = ByteArray(65536)
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    md.update(buf, 0, n)
                }
            }
            return md.digest()
        }

        private fun ZipFile.bytes(name: String): ByteArray {
            val entry = getEntry(name) ?: throw FormatException("Missing backup entry")
            valid(entry.size in 0L..(512L * 1024 * 1024))
            val data = ByteArray(entry.size.toInt())
            DataInputStream(getInputStream(entry)).use { input ->
                input.readFully(data)
                valid(input.read() == -1)
            }
            valid(CRC32().apply { update(data) }.value == entry.crc)
            return data
        }

        fun inspect(store: NoteStore, input: InputStream, cache: File? = null): RestorePlan {
            cache?.mkdirs()
            val file = File.createTempFile("anotelly-restore-", ".tmp", cache)
            try {
                file.outputStream().buffered().use { input.copyTo(it) }
                return ZipFile(file).use { zip ->
                    val names = zip.entries().asSequence().filterNot { it.isDirectory }.map { it.name }.toList()
                    valid(names.size == names.distinct().size)
                    val json = zip.bytes("backup.json").decodeToString()
                    val index = Json.parseToJsonElement(json).jsonObject
                    valid(index["backupVersion"]?.jsonPrimitive?.int == 1)
                    val folders = Backup.parseFolders(json)
                    valid(folders.size == index.getValue("folders").jsonArray.size && folders.distinctBy { it.id }.size == folders.size)
                    val settings = index["settings"]?.jsonObject.orEmpty().mapNotNull { (key, raw) ->
                        val value = (raw as? JsonPrimitive)?.content ?: return@mapNotNull null
                        if (safeSetting(key, value)) key to value else null
                    }.toMap()
                    val withoutPdf = index["withoutPdf"]?.jsonArray.orEmpty().map { it.jsonPrimitive.content }.toSet()
                    val books = linkedMapOf<String,BackupBook>()
                    val locked = linkedMapOf<String,String>()
                    for (name in names) {
                        if (name == "backup.json") continue
                        if (name.startsWith(Backup.LOCKED)) {
                            val id = name.removePrefix(Backup.LOCKED).removeSuffix(".${Backup.SEALED}")
                            valid(id.matches(Regex("[A-Za-z0-9_-]{1,100}")) && zip.bytes(name).size > 100)
                            locked[id] = (index["locked"]?.jsonObject?.get(id) as? JsonPrimitive)?.content ?: "Locked notebook"
                            continue
                        }
                        valid(name.startsWith("notebooks/") && name.endsWith(".anote"))
                        val id = name.removePrefix("notebooks/").removeSuffix(".anote")
                        val c = validateNotebook(id, zip.bytes(name), id in withoutPdf)
                        books[id] = BackupBook(c.state.meta.title, c.state.meta.modifiedAt)
                    }
                    index["notebooks"]?.jsonArray?.let { ids ->
                        valid(ids.size == books.size && ids.map { it.jsonPrimitive.content }.toSet() == books.keys)
                    }
                    val existing = books.keys.mapNotNull { store.summary(it) }.associateBy { it.id }
                    val trash = index["trash"]?.jsonArray.orEmpty().map { it.jsonPrimitive.content }
                    valid(trash.size == trash.distinct().size && books.keys.containsAll(trash))
                    val localTrash = store.trashed().map { it.id }.filter { it in books }.toSet()
                    // Not the library listing's date: favouriting and tagging move only the notebook's own.
                    val localEdited = existing.keys.associateWith { store.load(it).state.meta.modifiedAt }
                    val localEditSequence = existing.keys.associateWith(store::latestEditSequence)
                    RestorePlan(file, digest(file), folders, settings, books, trash.toSet(), existing, localTrash,
                        localEdited, localEditSequence, locked.filterKeys { store.summary(it) == null }, withoutPdf)
                }
            } catch (failure: Throwable) {
                file.delete()
                throw failure
            }
        }
    }
}
