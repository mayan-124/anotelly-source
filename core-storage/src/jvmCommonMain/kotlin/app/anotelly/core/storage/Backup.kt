package app.anotelly.core.storage

import app.anotelly.core.model.format.NoteFormat
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Whole-library backup: a zip of `backup.json` (format version, folders with their parents) plus one
 * `notebooks/<id>.anote` per notebook. Restore skips conflicts unless explicitly selected in the preview.
 */
object Backup {
    private const val INDEX = "backup.json"
    private const val DIR = "notebooks/"
    internal const val LOCKED = "locked/"
    internal const val SEALED = "sealed"

    class Result(val restored: Int, val failed: List<String>, val moved: Int = 0)

    fun write(store: NoteStore, pdf: (notebookId: String) -> InputStream?, out: OutputStream): Int {
        val zip = ZipOutputStream(out)
        val folders = store.folders()
        zip.putNextEntry(ZipEntry(INDEX))
        val sealed = store.sealedIds()
        val everything = store.notebooks() + store.trashed()
        // Locked notebooks go in as they are stored: sealed.
        val books = everything.filter { it.id !in sealed }
        // A PDF that is not on the device (not synced yet, deleted by a cleaner) must not stop every backup: the ink goes in, and the backup says so.
        val withoutPdf = books.filter { store.load(it.id, lazy = true).state.meta.pdf != null && pdf(it.id)?.use { s -> s.read() >= 0 } != true }.map { it.id }.toSet()
        zip.write(indexJson(folders, books, store, withoutPdf).encodeToByteArray())
        zip.closeEntry()
        var count = 0
        for (nb in books) {
            val bytes = ByteArrayOutputStream()
            NotebookArchive.write(store, nb.id, { pdf(nb.id) }, bytes)
            val archive = bytes.toByteArray()
            validateNotebook(nb.id, archive, nb.id in withoutPdf)
            zip.putNextEntry(ZipEntry("$DIR${nb.id}.${NotebookArchive.EXTENSION}"))
            zip.write(archive)
            zip.closeEntry()
            count++
        }
        for (nb in everything) if (nb.id in sealed) {
            zip.putNextEntry(ZipEntry("$LOCKED${nb.id}.$SEALED"))
            zip.write(checkNotNull(store.sealedBlock(nb.id)))
            zip.closeEntry()
            count++
        }
        zip.finish()
        return count
    }

    fun restore(store: NoteStore, input: InputStream, savePdf: (notebookId: String, bytes: ByteArray) -> Unit): Result =
        RestorePlan.inspect(store, input).use { it.apply(store, emptyMap(), false, savePdf = savePdf) }

    private fun indexJson(folders: List<Folder>, books: List<NotebookSummary>, store: NoteStore, withoutPdf: Set<String>): String = buildJsonObject {
        put("backupVersion", 1)
        if (withoutPdf.isNotEmpty()) putJsonArray("withoutPdf") { for (id in withoutPdf) add(JsonPrimitive(id)) }
        val sealed = store.sealedIds()
        putJsonArray("trash") { for (book in store.trashed()) if (book.id !in sealed) add(JsonPrimitive(book.id)) }
        if (sealed.isNotEmpty()) put("locked", buildJsonObject { for (id in sealed) store.summary(id)?.let { put(id, it.title) } })
        put("formatVersion", NoteFormat.CURRENT_VERSION)
        putJsonArray("notebooks") { for (book in books) add(JsonPrimitive(book.id)) }
        put("settings", buildJsonObject {
            for (key in store.settingKeys().filter(::isPortableSetting).sorted()) store.getSetting(key)?.let { value ->
                if (safeSetting(key, value)) put(key, value)
            }
        })
        putJsonArray("folders") {
            for (f in folders) add(buildJsonObject { put("id", f.id); put("name", f.name); f.parentId?.let { put("parentId", it) } })
        }
    }.toString()

    /** Reads the folders written by [indexJson]. Unknown fields are ignored. */
    internal fun parseFolders(json: String): List<Folder> {
        val obj = Json.parseToJsonElement(json) as? JsonObject ?: return emptyList()
        val arr = obj["folders"] as? JsonArray ?: return emptyList()
        return arr.mapNotNull { el ->
            val o = el as? JsonObject ?: return@mapNotNull null
            val id = (o["id"] as? JsonPrimitive)?.content ?: return@mapNotNull null
            Folder(id, (o["name"] as? JsonPrimitive)?.content ?: "Folder", 0, (o["parentId"] as? JsonPrimitive)?.takeIf { it.isString }?.content)
        }
    }
}
