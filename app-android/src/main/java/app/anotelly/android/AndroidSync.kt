package app.anotelly.android

import android.content.Context
import android.net.Uri
import android.os.Build
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import app.anotelly.android.pdf.PdfFiles
import app.anotelly.core.storage.SyncException
import app.anotelly.core.storage.SyncPlace
import app.anotelly.core.storage.WifiPlace
import app.anotelly.core.storage.newPairingCode
import app.anotelly.core.storage.writeWhole
import app.anotelly.core.ui.SyncPlatform
import java.io.IOException

/** A folder the user picked with the system's picker. */
class TreePlace(context: Context, private val tree: Uri) : SyncPlace {
    private val files = context.contentResolver
    private class Entry(val id: String, val dir: Boolean)
    /** What each folder holds, read once per sync: asking a provider is slow. */
    private val known = HashMap<String, MutableMap<String, Entry>>()
    private val root = DocumentsContract.getTreeDocumentId(tree)

    init { try { inside("", root) } catch (_: Exception) { throw SyncException("The sync folder cannot be reached. Choose it again.") } }

    private fun inside(path: String, id: String): MutableMap<String, Entry> = known.getOrPut(path) {
        val out = HashMap<String, Entry>()
        files.query(DocumentsContract.buildChildDocumentsUriUsingTree(tree, id), arrayOf(Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_MIME_TYPE), null, null, null)?.use { c ->
            while (c.moveToNext()) out[c.getString(1) ?: continue] = Entry(c.getString(0), c.getString(2) == Document.MIME_TYPE_DIR)
        } ?: throw IOException("The folder did not answer.")
        out
    }
    private fun uri(id: String) = DocumentsContract.buildDocumentUriUsingTree(tree, id)

    /** The contents of [path], or null when it is not there and must not be [make]d. */
    private fun dir(path: String, make: Boolean): MutableMap<String, Entry>? {
        var id = root; var at = ""
        for (part in path.split('/').filter { it.isNotEmpty() }) {
            val here = inside(at, id)
            val next = here[part] ?: if (!make) return null else
                Entry(DocumentsContract.getDocumentId(DocumentsContract.createDocument(files, uri(id), Document.MIME_TYPE_DIR, part) ?: throw IOException("No folder")), true).also { here[part] = it }
            id = next.id; at = if (at.isEmpty()) part else "$at/$part"
        }
        return inside(at, id)
    }
    private fun dirId(path: String): String = if (path.isEmpty()) root else dir(path.substringBeforeLast('/', ""), false)!!.getValue(path.substringAfterLast('/')).id

    override fun list(dir: String): List<String> = dir(dir, false)?.keys?.sorted().orEmpty()
    override fun read(path: String): ByteArray? {
        val e = dir(path.substringBeforeLast('/', ""), false)?.get(path.substringAfterLast('/')) ?: return null
        return files.openInputStream(uri(e.id))?.use { it.readBytes() }
    }
    override fun write(path: String, data: ByteArray) {
        val folder = path.substringBeforeLast('/', ""); val name = path.substringAfterLast('/')
        val here = dir(folder, true)!!
        val e = here[name] ?: Entry(DocumentsContract.getDocumentId(DocumentsContract.createDocument(files, uri(dirId(folder)), "application/octet-stream", name) ?: throw IOException("No file")), false).also { here[name] = it }
        // Whoever reads this while it is being written sees half a file, notices it, and comes back later.
        files.openOutputStream(uri(e.id), "wt")?.use { it.write(data) } ?: throw IOException("The file could not be written.")
    }
    override fun delete(path: String) {
        val here = dir(path.substringBeforeLast('/', ""), false) ?: return
        here.remove(path.substringAfterLast('/'))?.let { DocumentsContract.deleteDocument(files, uri(it.id)) }
    }
}

class AndroidSync(private val context: Context, private val choose: ((String) -> Unit) -> Unit, private val ask: suspend (String) -> Boolean) : SyncPlatform {
    override val deviceName: String = listOf(Build.MANUFACTURER.replaceFirstChar { it.uppercase() }, Build.MODEL).joinToString(" ").take(60)
    override val folderHint = "Choose a folder that a sync app such as Syncthing copies to your other devices. Many cloud apps do not offer their folders on Android; Wi-Fi works without one."
    override fun folder(where: String): SyncPlace = TreePlace(context, Uri.parse(where))
    override fun chooseFolder(done: (String) -> Unit) = choose(done)
    override fun connect(address: String, code: String): SyncPlace = WifiPlace(address, code)
    override suspend fun mayUseNetwork(): Boolean = Build.VERSION.SDK_INT < 37 || ask("android.permission.ACCESS_LOCAL_NETWORK")
    override fun newCode() = newPairingCode()
    override fun readPdf(id: String) = PdfFiles.fileFor(context, id).takeIf { it.isFile }?.readBytes()
    override fun writePdf(id: String, data: ByteArray) = PdfFiles.fileFor(context, id).writeWhole(data)
    override fun hasPdf(id: String) = PdfFiles.fileFor(context, id).isFile
    override fun nameOf(where: String) = Uri.parse(where).lastPathSegment?.substringAfter(':')?.ifEmpty { null } ?: "Chosen folder"
}
