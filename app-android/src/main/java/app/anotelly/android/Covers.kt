package app.anotelly.android

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import app.anotelly.android.export.PageRenderer
import app.anotelly.android.pdf.PdfFiles
import app.anotelly.core.storage.SnapshotData

/** Library cover thumbnails: page 1 rendered small, written with each snapshot. */
object Covers {
    private const val WIDTH = 240

    /** What a cover shows besides ink: handwriting turned to text, shapes and filled areas, text boxes, pictures, stickers. Not tape, hidden areas or bookmarks. */
    private val COVER_KINDS = setOf(
        app.anotelly.core.model.ElementKind.InkText, app.anotelly.core.model.ElementKind.Shape, app.anotelly.core.model.ElementKind.Text,
        app.anotelly.core.model.ElementKind.Image, app.anotelly.core.model.ElementKind.Sticker,
        app.anotelly.core.model.ElementKind.Table, app.anotelly.core.model.ElementKind.Graph,
    )

    /** Runs on the store thread after a snapshot. Returns PNG bytes, or null on failure. */
    fun renderer(context: Context): (SnapshotData) -> ByteArray? = { data ->
        runCatching {
            val first = data.pages.firstOrNull() ?: return@runCatching null
            val shown = if (app.anotelly.core.model.Board.isBoard(first)) app.anotelly.core.model.Board.crop(first, data.firstPageStrokes, data.elements[first.id].orEmpty()) else app.anotelly.core.model.Board.Cropped(first, data.firstPageStrokes, data.elements[first.id].orEmpty())
            val page = shown.page
            val bg = page.pdfPageIndex?.let { pdfPage(context, data.meta.id, it) }
            val bmp = PageRenderer.bitmap(page, shown.strokes, WIDTH, bg, shown.elements.filter { it.type in COVER_KINDS }) { id -> data.assets.firstOrNull { it.id == id }?.bytes }
            PageRenderer.png(bmp).also { bmp.recycle(); bg?.recycle() }
        }.getOrNull()
    }

    private fun pdfPage(context: Context, notebookId: String, index: Int): Bitmap? {
        val file = PdfFiles.fileFor(context, notebookId)
        if (!file.exists()) return null
        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { fd ->
            PdfRenderer(fd).use { r ->
                if (index !in 0 until r.pageCount) return null
                r.openPage(index).use { p ->
                    val h = (WIDTH.toFloat() * p.height / p.width).toInt().coerceAtLeast(1)
                    Bitmap.createBitmap(WIDTH, h, Bitmap.Config.ARGB_8888).also { b ->
                        b.eraseColor(Color.WHITE)
                        p.render(b, null, Matrix().apply { setScale(WIDTH.toFloat() / p.width, h.toFloat() / p.height) }, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    }
                }
            }
        }
    }
}
