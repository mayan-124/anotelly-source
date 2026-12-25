package app.anotelly.android.export

import app.anotelly.core.storage.writeWhole
import app.anotelly.core.ui.reviewedText

import android.content.Context
import android.graphics.Bitmap
import android.graphics.pdf.PdfDocument
import android.net.Uri
import android.provider.DocumentsContract
import app.anotelly.android.pdf.PdfBackgrounds
import app.anotelly.android.pdf.PdfFiles
import app.anotelly.core.model.NotebookState
import app.anotelly.core.model.exportLinks
import app.anotelly.core.model.PageInfo
import app.anotelly.core.model.PaintOrder
import app.anotelly.core.storage.Backup
import app.anotelly.core.storage.writeVerified
import app.anotelly.core.storage.NoteStore
import app.anotelly.core.storage.NotebookArchive
import kotlinx.coroutines.CancellationException
import java.io.IOException
import java.io.OutputStream

/** File exports, backup and restore. Every function does blocking I/O: call off the UI thread. */
object Exporter {
    fun exportText(context: Context, state: NotebookState, target: Uri) =
        output(context, target).use { it.write(state.reviewedText().encodeToByteArray()) }

    /** PDF background resolution for exports, in px per page unit (2 = 144 dpi). */
    private const val BACKGROUND_SCALE = 2f
    private const val PNG_SCALE = 2f

    /** Writes every page as a PDF page of the same size; ink is vector. */
    fun exportPdf(context: Context, state: NotebookState, target: Uri, progress: (Int, Int) -> Unit = { _, _ -> }, cancelled: () -> Boolean = { false }) {
        try {
            writePdfTo(context, state, { output(context, target) }, progress, cancelled)
        } catch (_: android.os.OperationCanceledException) {
            throw CancellationException("Export cancelled")
        }
    }

    fun writePdf(context: Context, state: NotebookState, stream: OutputStream,
                 progress: (Int, Int) -> Unit = { _, _ -> }, cancelled: () -> Boolean = { false }) =
        renderPdf(context, state, progress, cancelled) { write -> deliver(context, state, write, stream) }

    /** Open the destination only after all selected pages rendered successfully. */
    internal fun writePdfTo(context: Context, state: NotebookState, open: () -> OutputStream,
                            progress: (Int, Int) -> Unit = { _, _ -> }, cancelled: () -> Boolean = { false }) =
        renderPdf(context, state, progress, cancelled) { write ->
            open().use { stream ->
                if (cancelled()) throw android.os.OperationCanceledException()
                deliver(context, state, write, stream)
            }
        }

    /** Android's own PDF writer knows no links: when there are some, they are put in afterwards. Should that fail, the PDF goes out without them. */
    private fun deliver(context: Context, state: NotebookState, write: (OutputStream) -> Unit, stream: OutputStream) {
        val file = PdfFiles.fileFor(context, state.meta.id); val reader = if (state.pages.any { it.pdfPageIndex != null } && file.exists()) runCatching { app.anotelly.android.pdf.AndroidPdfReader(file) }.getOrNull() else null
        val links = runCatching { reader.use { r -> state.exportLinks({ n -> r?.links(n).orEmpty() }, PageRenderer::wordLinks) } }.getOrDefault(emptyList())
        if (links.isEmpty()) { write(stream); return }
        val plain = java.io.File.createTempFile("export-", ".pdf", context.cacheDir); val linked = java.io.File.createTempFile("export-", ".pdf", context.cacheDir)
        try {
            plain.outputStream().use(write)
            val done = runCatching { com.tom_roush.pdfbox.android.PDFBoxResourceLoader.init(context.applicationContext); com.tom_roush.pdfbox.pdmodel.PDDocument.load(plain, com.tom_roush.pdfbox.io.MemoryUsageSetting.setupTempFileOnly()).use { d -> writeLinks(d, links); d.save(linked) } }.isSuccess
            (if (done) linked else plain).inputStream().use { it.copyTo(stream) }
        } finally { plain.delete(); linked.delete() }
    }

    /** Puts the links of [state] on the pages of [doc]. */
    private fun writeLinks(doc: com.tom_roush.pdfbox.pdmodel.PDDocument, links: List<app.anotelly.core.model.ExportLink>) {
        for (l in links) {
            if (l.from !in 0 until doc.numberOfPages) continue
            val p = doc.getPage(l.from); val h = p.mediaBox.height; val a = com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAnnotationLink()
            a.rectangle = com.tom_roush.pdfbox.pdmodel.common.PDRectangle(l.rect.left, h - l.rect.bottom, l.rect.width, l.rect.height); a.borderStyle = com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDBorderStyleDictionary().apply { width = 0f }
            val to = l.toPage
            if (to != null && to < doc.numberOfPages) a.destination = com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.destination.PDPageFitDestination().also { it.page = doc.getPage(to) } else if (l.url != null) a.action = com.tom_roush.pdfbox.pdmodel.interactive.action.PDActionURI().also { it.uri = l.url } else continue
            p.annotations.add(a)
        }
    }

    private fun renderPdf(context: Context, state: NotebookState, progress: (Int, Int) -> Unit,
                          cancelled: () -> Boolean, deliver: ((OutputStream) -> Unit) -> Unit) {
        fun checkCancelled() { if (cancelled()) throw android.os.OperationCanceledException() }
        checkCancelled()
        withRequiredPdf(context, state) { source ->
            // Android's PDF writer keeps every page in memory until it is written (1.2 GB for 1000 full pages): a long notebook goes out
            // in parts, which are put together at the end.
            val parts = ArrayList<java.io.File>()
            var doc = PdfDocument()
            var weight = 0
            fun endPart() {
                val part = java.io.File.createTempFile("export-", ".part", context.cacheDir)
                parts += part
                part.outputStream().buffered().use(doc::writeTo)
                doc.close()
                weight = 0
            }
            try {
                state.pages.forEachIndexed { i, page ->
                    checkCancelled()
                    if (weight >= PART_WEIGHT) { endPart(); doc = PdfDocument() }
                    val strokes = state.visibleStrokes(page.id)
                    weight += PAGE_WEIGHT + strokes.size + state.drawnElements(page.id).size * PICTURE_WEIGHT + if (page.pdfPageIndex != null) PICTURE_WEIGHT else 0
                    val info = PdfDocument.PageInfo.Builder(page.width.toInt(), page.height.toInt(), i + 1).create()
                    val bg = pdfExportBackground(source, state, page, i + 1, cancelled)
                    try {
                        checkCancelled()
                        val p = doc.startPage(info)
                        try {
                            PageRenderer.draw(p.canvas, page, PaintOrder.of(strokes), 1f, bg, state.drawnElements(page.id), { state.asset(it)?.bytes }, stampScale = 300f / 72f)
                        } finally {
                            doc.finishPage(p)
                        }
                    } finally {
                        bg?.recycle()
                    }
                    // A notebook read page by page keeps one page in memory.
                    state.evict(page.id)
                    progress(i + 1, state.pages.size)
                }
                checkCancelled()
                if (parts.isEmpty()) deliver(doc::writeTo) else {
                    endPart()
                    deliver { join(context, parts, it) }
                }
            } finally {
                doc.close()
                parts.forEach { it.delete() }
            }
        }
    }

    /** How much of a PDF is made before it goes to the disk, counted in strokes (about 6 KB each while they wait). */
    private const val PART_WEIGHT = 12_000
    private const val PAGE_WEIGHT = 20
    private const val PICTURE_WEIGHT = 600

    /** Puts the [parts] of a long PDF together from the disk. The PDF library would need every object in memory; it is only the second choice. */
    private fun join(context: Context, parts: List<java.io.File>, stream: OutputStream) {
        val whole = java.io.File.createTempFile("export-", ".pdf", context.cacheDir)
        try {
            try { whole.outputStream().use { app.anotelly.core.storage.PdfJoin.join(parts, it) } } catch (_: IOException) {
                com.tom_roush.pdfbox.android.PDFBoxResourceLoader.init(context.applicationContext)
                com.tom_roush.pdfbox.multipdf.PDFMergerUtility().run {
                    for (p in parts) addSource(p)
                    destinationFileName = whole.path
                    mergeDocuments(com.tom_roush.pdfbox.io.MemoryUsageSetting.setupTempFileOnly())
                }
            }
            whole.inputStream().use { it.copyTo(stream) }
        } finally { whole.delete() }
    }

    private inline fun withRequiredPdf(context: Context, state: NotebookState, render: (PdfBackgrounds?) -> Unit) {
        if (state.pages.none { it.pdfPageIndex != null }) {
            render(null)
            return
        }
        val file = PdfFiles.fileFor(context, state.meta.id)
        if (state.meta.pdf == null || !file.isFile) {
            throw IOException("The original PDF is missing. Restore it and try exporting again.")
        }
        val source = try {
            PdfBackgrounds(file) {}
        } catch (e: CancellationException) {
            throw e
        } catch (e: android.os.OperationCanceledException) {
            throw e
        } catch (e: Exception) {
            throw IOException("Could not open the original PDF. Restore it and try exporting again.", e)
        }
        try {
            val pageCount = source.pageCount
            if (state.pages.any { it.pdfPageIndex?.let { index -> index !in 0 until pageCount } == true }) {
                throw IOException("The original PDF does not contain all the selected pages. Restore it and try exporting again.")
            }
            render(source)
        } finally {
            source.close()
        }
    }

    private fun pdfExportBackground(source: PdfBackgrounds?, state: NotebookState, page: PageInfo, shownPage: Int,
                                    cancelled: () -> Boolean): Bitmap? {
        val index = page.pdfPageIndex ?: return PageRenderer.customPaper(state, page)
        val rendered = background(checkNotNull(source), index, page.width, page.height)
        if (rendered != null) return rendered
        if (cancelled()) throw android.os.OperationCanceledException()
        throw IOException("Export page $shownPage could not render its original PDF background. Restore the original PDF and try again.")
    }

    /** Writes one PNG per page into the folder [treeUri]. Returns the number of files. */
    fun exportPngs(context: Context, state: NotebookState, title: String, treeUri: Uri, progress: (Int, Int) -> Unit = { _, _ -> }, cancelled: () -> Boolean = { false }): Int {
        val dir = DocumentsContract.buildDocumentUriUsingTree(treeUri, DocumentsContract.getTreeDocumentId(treeUri))
        val made = ArrayList<Uri>()
        try {
            return writePngs(context, state, title, progress, cancelled) { name ->
                val doc = DocumentsContract.createDocument(context.contentResolver, dir, "image/png", name)
                    ?: throw IOException("Could not create $name in the chosen folder.")
                made += doc
                output(context, doc)
            }
        } catch (e: Exception) {
            made.forEach { runCatching { DocumentsContract.deleteDocument(context.contentResolver, it) } } // a stopped or failed export leaves no part of itself behind
            throw e
        }
    }

    fun writePngs(context: Context, state: NotebookState, title: String, progress: (Int, Int) -> Unit = { _, _ -> },
                  cancelled: () -> Boolean = { false }, create: (String) -> java.io.OutputStream): Int {
        val base = safeName(title)
        var count = 0
        // Like the PDF export: a missing or unreadable original PDF stops the export rather than leave pages blank.
        withRequiredPdf(context, state) { source ->
            state.pages.forEachIndexed { i, page ->
                if (cancelled()) throw kotlinx.coroutines.CancellationException("Export cancelled")
                val bg = try {
                    pdfExportBackground(source, state, page, i + 1, cancelled)
                } catch (_: android.os.OperationCanceledException) {
                    throw CancellationException("Export cancelled")
                }
                val bmp = PageRenderer.bitmap(page, PaintOrder.of(state.visibleStrokes(page.id)), app.anotelly.core.model.PageSizes.pictureWidth(page.width, page.height, PNG_SCALE), bg, state.drawnElements(page.id)) { state.asset(it)?.bytes }
                val name = "%s-p%03d.png".format(base, i + 1)
                try {
                    create(name).use { check(bmp.compress(Bitmap.CompressFormat.PNG, 100, it)) }
                } finally { bmp.recycle(); bg?.recycle() }
                count++
                state.evict(page.id)
                progress(i + 1, state.pages.size)
            }
        }
        return count
    }

    /** Writes the native notebook file. Call on the store thread (it reads the store). */
    fun exportArchive(context: Context, store: NoteStore, notebookId: String, target: Uri) {
        output(context, target).use { out ->
            NotebookArchive.write(store, notebookId, { pdfStream(context, notebookId) }, out)
        }
    }

    /** Backs up every notebook. Call on the store thread. Returns the notebook count. */
    fun backup(context: Context, store: NoteStore, target: Uri): Int =
        Backup.writeVerified(store, { pdfStream(context, it) }, { output(context, target) }, { input(context, target) })

    /** Restores a backup. Call on the store thread. */
    fun restore(context: Context, store: NoteStore, source: Uri): Backup.Result =
        input(context, source).use { raw ->
            app.anotelly.core.storage.RestorePlan.inspect(store, raw, context.cacheDir).use {
                it.applyFiles(store, emptyMap(), false) { id -> PdfFiles.fileFor(context, id) }
            }
        }

    /** Imports one notebook file (as a copy if it already exists). Call on the store thread. */
    fun importArchive(context: Context, store: NoteStore, source: Uri): String =
        input(context, source).use { NotebookArchive.import(store, it, asCopyWhenExists = true) { id, b -> savePdf(context, id, b) } }

    private fun savePdf(context: Context, id: String, bytes: ByteArray) = PdfFiles.fileFor(context, id).writeWhole(bytes)

    private fun pdfStream(context: Context, id: String) =
        PdfFiles.fileFor(context, id).takeIf { it.exists() }?.inputStream()

    private fun background(bg: PdfBackgrounds?, index: Int?, pageWidth: Float, pageHeight: Float): Bitmap? =
        if (bg == null || index == null) null else bg.renderBlocking(index, app.anotelly.core.model.PageSizes.pictureWidth(pageWidth, pageHeight, BACKGROUND_SCALE))

    private fun output(context: Context, uri: Uri) =
        context.contentResolver.openOutputStream(uri, "wt") ?: throw IOException("Could not write to the chosen file.")

    private fun input(context: Context, uri: Uri) =
        context.contentResolver.openInputStream(uri) ?: throw IOException("Could not read the chosen file.")

    fun safeName(title: String): String =
        title.replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), "_").trim().ifEmpty { "notebook" }.take(80)
}
