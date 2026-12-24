package app.anotelly.windows.export

import app.anotelly.core.storage.SnapshotData
import app.anotelly.windows.app.AppFiles
import app.anotelly.windows.pdf.PdfFiles
import java.awt.image.BufferedImage

/** Library cover thumbnails: page 1 rendered small, written with each snapshot (as on Android). */
object Covers {
    private const val WIDTH = 240

    /** Runs on the store thread after a snapshot. Returns PNG bytes, or null on failure. */
    fun renderer(files: AppFiles): (SnapshotData) -> ByteArray? = { data ->
        runCatching {
            val first = data.pages.firstOrNull() ?: return@runCatching null
            val shown = if (app.anotelly.core.model.Board.isBoard(first)) app.anotelly.core.model.Board.crop(first, data.firstPageStrokes, data.elements[first.id].orEmpty()) else app.anotelly.core.model.Board.Cropped(first, data.firstPageStrokes, data.elements[first.id].orEmpty())
            val page = shown.page
            val bg = page.pdfPageIndex?.let { pdfPage(files, data.meta.id, it) }
            // Everything but tape and hidden areas, which would give the answers away or say nothing.
            val drawn = shown.elements.filter { it.type != app.anotelly.core.model.ElementKind.Tape && it.type != app.anotelly.core.model.ElementKind.Mask }
            PageImages.png(PageImages.render(page, shown.strokes, WIDTH, bg, elements = drawn) { id -> data.assets.firstOrNull { it.id == id }?.bytes })
        }.getOrNull()
    }

    private fun pdfPage(files: AppFiles, notebookId: String, index: Int): BufferedImage? {
        val file = files.pdfFor(notebookId)
        return if (file.exists()) PdfFiles.renderPage(file, index, WIDTH) else null
    }
}
