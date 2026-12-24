package app.anotelly.android.pdf

import android.content.Context
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import app.anotelly.core.model.PageSize
import app.anotelly.core.model.newId
import java.io.File
import java.io.IOException

/**
 * PDF backgrounds live in app storage as `files/pdf/<notebookId>.pdf`. Inside an exported
 * notebook file the same bytes are stored as `background.pdf` (the manifest's pdf.file).
 */
object PdfFiles {
    const val ARCHIVE_NAME = "background.pdf"

    fun fileFor(context: Context, notebookId: String): File =
        File(File(context.filesDir, "pdf").apply { mkdirs() }, "$notebookId.pdf")

    class Imported(val notebookId: String, val title: String, val pageSizes: List<PageSize>)

    /**
     * Copies the PDF at [uri] into app storage and reads its page sizes (PDF points = page
     * units). Runs blocking I/O: call off the UI thread. Throws [IOException] with a readable
     * message for unreadable or password-protected files.
     */
    fun import(context: Context, uri: Uri): Imported {
        val id = newId()
        val target = fileFor(context, id)
        try {
            context.contentResolver.openInputStream(uri).use { input ->
                if (input == null) throw IOException("Could not open the selected file.")
                target.outputStream().use { input.copyTo(it) }
            }
            val sizes = pageSizes(target)
            if (sizes.isEmpty()) throw IOException("The PDF has no pages.")
            return Imported(id, displayName(context, uri), sizes)
        } catch (e: Exception) {
            target.delete()
            throw when (e) {
                is SecurityException -> IOException("This PDF is password-protected and cannot be opened.")
                is IOException -> e
                else -> IOException("This file could not be read as a PDF (${e.message}).")
            }
        }
    }

    fun pageSizes(file: File): List<PageSize> =
        ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { fd ->
            PdfRenderer(fd).use { r ->
                List(r.pageCount) { i -> r.openPage(i).use { PageSize(it.width.toFloat(), it.height.toFloat()) } }
            }
        }

    private fun displayName(context: Context, uri: Uri): String {
        val name = context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        } ?: "Imported PDF"
        return name.removeSuffix(".pdf").removeSuffix(".PDF").ifBlank { "Imported PDF" }
    }
}
