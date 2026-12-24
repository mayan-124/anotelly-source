package app.anotelly.windows.app

import app.anotelly.core.storage.RestoreOutcome
import app.anotelly.core.storage.RestorePlan
import app.anotelly.core.ui.RestorePreview
import app.anotelly.core.ui.previewBackup
import app.anotelly.core.ui.prepareOutput
import app.anotelly.core.ui.OutputAction
import app.anotelly.core.ui.recordManualBackup
import app.anotelly.core.ui.chooseScheduleFolder
import app.anotelly.core.storage.LocalArchiveFolder
import app.anotelly.core.storage.writeScheduledArchive
import app.anotelly.core.storage.testNewestArchive

import app.anotelly.core.model.Board
import app.anotelly.core.ink.PressureCurve
import app.anotelly.core.ink.PressureStrength
import app.anotelly.core.storage.NotebookArchive
import app.anotelly.core.ui.AppState
import app.anotelly.core.ui.ExportFormat
import app.anotelly.core.ui.PlatformActions
import app.anotelly.windows.export.Exporter
import app.anotelly.windows.export.ImageImport
import app.anotelly.windows.pdf.PdfFiles
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.withContext
import kotlinx.coroutines.job
import kotlin.coroutines.coroutineContext
import app.anotelly.core.storage.loadForExport
import java.awt.Frame
import java.io.File
import java.time.LocalDate

/**
 * The Windows side of the shared UI's platform actions. Each action has a dialog-free variant
 * taking a [File], used by the dialogs, the `.anote` file association and the self-test.
 * [pressure] gives the current pressure curve and strength: exports look like the screen.
 */
class WindowsActions(
    internal val app: AppState,
    internal val files: AppFiles,
    window: Frame,
    internal val pressure: () -> Pair<PressureCurve, Float> = { PressureCurve.Linear to PressureStrength.DEFAULT },
) {
    internal val dialogs = FileDialogs(window)

    val platform = PlatformActions(
        lightDrawing = Lightness.drawing(files.home),
        importPdf = { dialogs.open("Import PDF", "pdf")?.let(::importPdfFrom) },
        export = { id, title, format ->
            val name = Exporter.safeName(title)
            val target = when (format) {
                ExportFormat.Text -> dialogs.save("Export reviewed text", name, "txt")
                ExportFormat.Pdf -> dialogs.save("Export as PDF", name, "pdf")
                ExportFormat.Png -> dialogs.folder("Choose a folder for the page images")
                ExportFormat.Notebook -> dialogs.save("Export notebook file", name, NotebookArchive.EXTENSION)
            }
            if (target != null) exportTo(id, title, format, target) else app.exportStateOverride = null
        },
        importNotebookFile = { dialogs.open("Import notebook file", NotebookArchive.EXTENSION)?.let(::importNotebookFileFrom) },
        backupAll = { dialogs.save("Back up all notebooks", "anotelly-backup-${LocalDate.now()}", "zip")?.let(::backupTo) },
        output = { id, action, pages ->
            app.prepareOutput(id, pages) { state ->
                val folder = java.nio.file.Files.createTempDirectory("anotelly-output-").toFile()
                val file = File(folder, if (action == OutputAction.Text) "notes.txt" else "notes.pdf")
                try {
                    withContext(Dispatchers.IO) {
                        when (action) {
                            OutputAction.Text -> Exporter.exportText(state, file)
                            OutputAction.Png -> Exporter.exportPngs(files, state, "notes", folder)
                            else -> Exporter.exportPdf(files, state, file)
                        }
                    }
                    if (action == OutputAction.Print) {
                        org.apache.pdfbox.Loader.loadPDF(file).use { pdf ->
                            val job = java.awt.print.PrinterJob.getPrinterJob()
                            job.setPageable(org.apache.pdfbox.printing.PDFPageable(pdf))
                            if (job.printDialog()) withContext(Dispatchers.IO) { job.print() }
                        }
                    } else {
                        folder.deleteOnExit()
                        folder.listFiles()?.forEach { it.deleteOnExit() }
                        if (action == OutputAction.Png) java.awt.Desktop.getDesktop().open(folder)
                        else java.awt.Desktop.getDesktop().browseFileDirectory(file)
                        app.message = "Select the exported files in Explorer and choose Share. Temporary copies expire on exit."
                    }
                } finally {
                    if (action == OutputAction.Print) { file.delete(); folder.delete() }
                }
            }
        },
        chooseBackupFolder = {
            dialogs.folder("Automatic backup folder")?.let { app.chooseScheduleFolder(it.canonicalPath) }
        },
        scheduledBackup = { store, path, keep ->
            store.writeScheduledArchive(LocalArchiveFolder(File(path)), keep, { id ->
                files.pdfFor(id).takeIf { it.isFile }?.inputStream()
            }, files.home)
        },
        testBackup = { store, path -> store.testNewestArchive(LocalArchiveFolder(File(path)), files.home) },
        restoreBackup = { dialogs.open("Restore backup", "zip")?.let { previewRestore(it) } },
        pickImage = { onPicked ->
            dialogs.open("Choose an image or a PDF", "png", "jpg", "jpeg", "pdf", "bmp", "webp", "gif")?.let { f ->
                app.capture.run("Reading picture") { onPicked(withContext(Dispatchers.IO) { ImageImport.load(f,app.settings.pictures) }) }
            }
        },
    )

    fun importPdfFrom(source: File): Job = app.launch {
        app.message = "Importing \"${source.name}\"…"
        val imported = withContext(Dispatchers.IO) { PdfFiles.import(files, source) }
        app.message = null
        app.library.createPdfNotebook(imported.notebookId, imported.title, imported.pageSizes)
    }

    /**
     * Exports notebook [id]: PDF or `.anote` to the file [target], PNG into the folder [target]. A PDF or PNG export reads the
     * notebook page by page (memory stays at one page), shows its progress with a Cancel button, and a cancelled export leaves nothing behind.
     */
    fun exportTo(id: String, title: String, format: ExportFormat, target: File): Job = app.capture.run("Exporting \"$title\"…") {
        // The open notebook's latest edits must be in the store before reading it back.
        app.editor?.takeIf { it.notebookId == id }?.session?.flush()
        app.message = "Exporting \"$title\"…"
        val (c, strength) = pressure()
        val capture = this
        val progress = { done: Int, total: Int -> if (capture.progress != null) capture.progress = "Exporting \"$title\" · page $done of $total" }
        try {
            app.message = when (format) {
                ExportFormat.Text -> {
                    val state = app.takeExportOverride(id) ?: app.onStore { load(id).state }
                    withContext(Dispatchers.IO) { Exporter.exportText(state, target) }
                    "Exported text to ${target.name}."
                }
                ExportFormat.Notebook -> {
                    app.onStore { Exporter.exportArchive(files, this, id, target) }
                    "Exported \"$title\" to ${target.name}."
                }
                ExportFormat.Pdf -> {
                    val state = Board.cropped(app.takeExportOverride(id) ?: app.onStore { loadForExport(id, app.io) })
                    withContext(Dispatchers.IO) {
                        val job = coroutineContext.job
                        Exporter.exportPdf(files, state, target, c, strength, progress) { !job.isActive }
                    }
                    "Exported \"$title\" to ${target.name}."
                }
                ExportFormat.Png -> {
                    val state = Board.cropped(app.takeExportOverride(id) ?: app.onStore { loadForExport(id, app.io) })
                    val n = withContext(Dispatchers.IO) {
                        val job = coroutineContext.job
                        Exporter.exportPngs(files, state, title, target, c, strength, progress) { !job.isActive }
                    }
                    "Exported $n page image${if (n == 1) "" else "s"} to ${target.path}."
                }
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            app.message = "Export cancelled. Check the destination for any files already saved."
            throw e
        } catch (e: OutOfMemoryError) {
            app.message = "The export ran out of memory. Close other notebooks and try again."
        }
    }

    fun backupTo(target: File): Job = app.launch {
        app.editor?.session?.flush()
        app.message = "Backing up…"
        val n = app.onStore { Exporter.backup(files, this, target) }
        app.recordManualBackup()
        app.message = "Backed up $n notebook${if (n == 1) "" else "s"} to ${target.name}."
    }

    /** Checks the backup [source] and shows the restore preview; nothing changes until the user confirms. */
    fun previewRestore(source: File): Job = app.launch {
        if (app.editor != null) {
            app.message = "Close the open notebook before restoring."
            return@launch
        }
        app.message = "Checking backup…"
        val plan = app.onStore { source.inputStream().use { RestorePlan.inspect(this, it, files.home) } }
        app.previewBackup(RestorePreview(plan.items, plan.settingNames, plan::close) { store, choices, prefs ->
            plan.applyFiles(store, choices, prefs, files::pdfFor).let { RestoreOutcome(it.restored, it.moved) }
        })
    }

    fun importNotebookFileFrom(source: File): Job = app.launch {
        val id = app.onStore { Exporter.importArchive(files, this, source) }
        app.library.refresh()
        app.openNotebook(id)
    }
}
