package app.anotelly.windows.pdf

import app.anotelly.core.model.PageSize
import app.anotelly.core.model.newId
import app.anotelly.windows.app.AppFiles
import org.apache.pdfbox.Loader
import org.apache.pdfbox.pdmodel.PDDocument
import org.apache.pdfbox.pdmodel.encryption.InvalidPasswordException
import org.apache.pdfbox.rendering.ImageType
import org.apache.pdfbox.rendering.PDFRenderer
import java.awt.image.BufferedImage
import java.io.File
import java.io.IOException

/**
 * PDF backgrounds live in the app folder as `pdf/<notebookId>.pdf`, as on Android. Inside an
 * exported notebook file the same bytes are `background.pdf` (the manifest's pdf.file).
 * Uses Apache PDFBox (docs/pdf-library-spike.md). Every function does blocking I/O.
 */
object PdfFiles {
    class Imported(val notebookId: String, val title: String, val pageSizes: List<PageSize>)

    /**
     * Copies [source] into the app folder and reads its page sizes (PDF points = page units).
     * Throws [IOException] with a readable message for unreadable or password-protected files.
     */
    fun import(files: AppFiles, source: File): Imported {
        val id = newId()
        val target = files.pdfFor(id)
        try {
            source.copyTo(target, overwrite = true)
            val sizes = pageSizes(target)
            if (sizes.isEmpty()) throw IOException("The PDF has no pages.")
            val title = source.name.removeSuffix(".pdf").removeSuffix(".PDF").ifBlank { "Imported PDF" }
            return Imported(id, title, sizes)
        } catch (e: Exception) {
            target.delete()
            throw readable(e)
        }
    }

    /** Page sizes in points as shown: the crop box, turned by the page's rotation. */
    fun pageSizes(file: File): List<PageSize> = open(file).use { doc ->
        doc.pages.map { size(it) }
    }

    internal fun size(page: org.apache.pdfbox.pdmodel.PDPage): PageSize {
        val box = page.cropBox
        val turned = ((page.rotation % 360) + 360) % 180 == 90
        return if (turned) PageSize(box.height, box.width) else PageSize(box.width, box.height)
    }

    /** Renders one page [widthPx] wide, on a white background. */
    fun render(doc: PDDocument, renderer: PDFRenderer, index: Int, widthPx: Int): BufferedImage {
        val s = size(doc.getPage(index))
        return renderer.renderImage(index, widthPx / s.width, ImageType.RGB)
    }

    /** Renders one page of [file] (opens and closes it; for covers and exports). */
    fun renderPage(file: File, index: Int, widthPx: Int): BufferedImage? = runCatching {
        open(file).use { doc ->
            if (index !in 0 until doc.numberOfPages) null else render(doc, PDFRenderer(doc), index, widthPx)
        }
    }.getOrNull()

    fun open(file: File): PDDocument = Loader.loadPDF(file)

    private fun readable(e: Exception): IOException = when (e) {
        is InvalidPasswordException -> IOException("This PDF is password-protected and cannot be opened.")
        is IOException -> if (e.message.isNullOrBlank()) IOException("This file could not be read as a PDF.") else
            IOException("This file could not be read as a PDF (${e.message}).")
        else -> IOException("This file could not be read as a PDF (${e.message}).")
    }
}
