package app.anotelly.android

import app.anotelly.android.ink.DryStrokes
import app.anotelly.core.ui.MemoryTrim
import app.anotelly.core.ui.restMemory
import app.anotelly.core.ink.stamp.StampMemory
import app.anotelly.core.storage.RestoreOutcome
import app.anotelly.core.storage.RestorePlan
import app.anotelly.core.ui.RestorePreview
import app.anotelly.core.ui.previewBackup

import android.net.Uri
import app.anotelly.core.ui.Placement
import app.anotelly.core.ui.PictureSource
import app.anotelly.core.ui.placement
import java.io.File
import android.content.Intent
import app.anotelly.core.ui.recordManualBackup
import app.anotelly.core.ui.chooseScheduleFolder
import app.anotelly.core.ui.prepareOutput
import app.anotelly.core.storage.writeScheduledArchive
import app.anotelly.core.storage.testNewestArchive
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import app.anotelly.android.export.Exporter
import app.anotelly.android.pdf.PdfBackgrounds
import app.anotelly.android.pdf.PdfFiles
import app.anotelly.core.ui.PdfPages
import app.anotelly.core.ui.EditorState
import app.anotelly.core.model.Board
import app.anotelly.core.model.audio.Recording
import app.anotelly.android.ui.AnotellyRoot
import app.anotelly.core.storage.NotebookArchive
import app.anotelly.core.ui.AppState
import app.anotelly.core.ui.ExportFormat
import app.anotelly.core.ui.PlatformActions
import app.anotelly.core.ui.WhenReady
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.job
import kotlin.coroutines.coroutineContext
import app.anotelly.core.storage.loadForExport
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : ComponentActivity() {
    private var app: AppState? = null

    /** Results from the system pickers wait here until the app state has loaded. */
    private val ready = WhenReady<AppState>()

    /**
     * The notebook an export picker was opened for (id, title). Saved in [onSaveInstanceState]:
     * Android may kill the process while the picker is open, and the result then arrives in a
     * new activity.
     */
    private var pendingExport: Pair<String, String>? = null

    private var asking: kotlinx.coroutines.CompletableDeferred<Boolean>? = null
    private val permission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { ok -> asking?.complete(ok); asking = null }
    /** Shows the system's question for [name] and waits for the answer. */
    private suspend fun askFor(name: String): Boolean {
        if (checkSelfPermission(name) == android.content.pm.PackageManager.PERMISSION_GRANTED) return true
        val answer = kotlinx.coroutines.CompletableDeferred<Boolean>()
        asking?.complete(false); asking = answer
        permission.launch(name)
        return answer.await()
    }

    private var savingSound: Pair<EditorState, Recording>? = null
    private val createSound = registerForActivityResult(ActivityResultContracts.CreateDocument("audio/x-wav")) { uri ->
        val (e, r) = savingSound ?: return@registerForActivityResult
        savingSound = null
        if (uri != null) ready.perform { a ->
            a.capture.run("Saving sound") {
                contentResolver.openOutputStream(uri)?.use { out -> a.sound.export(e, r) { out.write(it) } } ?: error("The file could not be written.")
                a.message = "Sound saved."
            }
        }
    }

    private var savingCalendar: String? = null
    private val createCalendar = registerForActivityResult(ActivityResultContracts.CreateDocument("text/calendar")) { uri ->
        val text = savingCalendar ?: return@registerForActivityResult
        savingCalendar = null
        if (uri != null) ready.perform { a ->
            a.launch {
                withContext(Dispatchers.IO) { contentResolver.openOutputStream(uri)?.use { it.write(text.toByteArray()) } ?: error("The file could not be written.") }
                a.message = "Calendar file saved."
            }
        }
    }

    private var pendingCamera: Bundle? = null
    private val camera = registerForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        val pending = pendingCamera
        pendingCamera = null
        if (pending != null) ready.perform { state ->
            val file = File(cacheDir,"outgoing/"+pending.getString("name"))
            if (!ok) file.delete() else state.capture.run("Reading photo",{ file.delete() }) {
                val notebook = pending.getString("book") ?: error("No camera destination")
                if (state.editor == null) state.openNotebook(notebook)
                while (state.busy) kotlinx.coroutines.delay(25)
                val editor = state.editor
                val page = pending.getString("page") ?: error("Missing page")
                check(editor?.notebookId == notebook && editor.state.page(page) != null) { "The destination page is no longer available" }
                val source = PictureSource("Camera") { ImageImport.load(applicationContext,captureUri(file),it) }
                pictures(listOf(source),Placement(page,pending.getFloat("x"),pending.getFloat("y")),pending.getBoolean("new"))
            }
        }
    }

    private fun takePhoto(state: AppState,newPage: Boolean) {
        val editor = state.editor ?: return
        val at = editor.placement() ?: return
        state.launch {
            val file = withContext(Dispatchers.IO) {
                File.createTempFile("camera-",".jpg",File(cacheDir,"outgoing").apply { mkdirs() })
            }
            pendingCamera = Bundle().apply {
                putString("name",file.name)
                putString("book",editor.notebookId)
                putString("page",at.id)
                putFloat("x",at.x)
                putFloat("y",at.y)
                putBoolean("new",newPage)
            }
            try { camera.launch(captureUri(file)) }
            catch (_: Exception) {
                pendingCamera = null
                file.delete()
                state.message = "No camera available. Choose a photo from Files instead."
            }
        }
    }

    private val several = registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) ready.perform { incoming(it,uris,it.editor?.placement()) }
    }

    private val addPdf = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) ready.perform { incoming(it,listOf(uri),null) }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        accept(intent)
    }

    @Suppress("DEPRECATION")
    private fun accept(value: Intent) {
        if (value.action == ACTION_QUICK_NOTE) { ready.perform { it.quickNote() }; return }
        if (value.action !in listOf(Intent.ACTION_VIEW,Intent.ACTION_SEND,Intent.ACTION_SEND_MULTIPLE)) return
        val uris = runCatching {
            buildList<Uri> {
                value.data?.let { add(it) }
                value.clipData?.let { clip ->
                    for (i in 0 until minOf(33,clip.itemCount)) clip.getItemAt(i).uri?.let { add(it) }
                }
                if (isEmpty()) {
                    if (value.action == Intent.ACTION_SEND_MULTIPLE) addAll(value.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM).orEmpty())
                    else value.getParcelableExtra<Uri>(Intent.EXTRA_STREAM)?.let { add(it) }
                }
            }.distinct()
        }.getOrDefault(emptyList())
        ready.perform { state ->
            if (uris.isEmpty()) state.message = "No readable files were shared"
            else incoming(state,uris,null,ask=true)
        }
    }

    private val pickPdf = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) importPdf(uri)
    }
    private val createText = registerForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
        if (uri != null) exportTo(uri, ExportFormat.Text) else ready.perform { it.exportStateOverride = null }
    }
    private val createPdf = registerForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { uri ->
        if (uri != null) exportTo(uri, ExportFormat.Pdf) else ready.perform { it.exportStateOverride = null }
    }
    private val createArchive = registerForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        if (uri != null) exportTo(uri, ExportFormat.Notebook)
    }
    private val pickPngFolder = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) exportTo(uri, ExportFormat.Png) else ready.perform { it.exportStateOverride = null }
    }
    private val backupTree = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) ready.perform { state ->
            try {
                contentResolver.takePersistableUriPermission(uri,
                    android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION or android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
                state.chooseScheduleFolder(uri.toString())
            } catch (_: SecurityException) { state.message = "Folder permission was not granted." }
        }
    }
    private var syncFolder: ((String) -> Unit)? = null
    private val syncTree = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        val done = syncFolder; syncFolder = null
        if (uri != null && done != null) ready.perform { state ->
            try {
                contentResolver.takePersistableUriPermission(uri,
                    android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION or android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
                done(uri.toString())
            } catch (_: SecurityException) { state.message = "Folder permission was not granted." }
        }
    }
    private val createBackup = registerForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        if (uri != null) backup(uri)
    }
    private val pickBackup = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) restore(uri)
    }
    private val pickArchive = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) importArchive(uri)
    }

    /** Where a picked image goes (custom paper, image element). */
    private var pendingImage: ((app.anotelly.core.ui.PickedImage) -> Unit)? = null
    private val pickImage = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val target = pendingImage
        pendingImage = null
        if (uri != null) ready.perform { a ->
            if (target == null) {
                // The page that asked for the image is gone: the app was restarted while the picker was open.
                a.message = "The image could not be added because Android restarted the app while you were choosing it. Try again."
            } else {
                a.capture.run("Reading picture") { target(withContext(Dispatchers.IO) { ImageImport.load(applicationContext, uri,a.settings.pictures) }) }
            }
        }
    }

    /** The system is short of memory: free what can be drawn again, in a fixed order, never the notebook ([MemoryTrim]). */
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        val short = DryStrokes.pressureOf(level)
        val a = app
        if (short == StampMemory.Pressure.Critical && a != null) a.restMemory() else MemoryTrim.trim(short)
    }

    override fun onLowMemory() {
        super.onLowMemory()
        app?.restMemory() ?: MemoryTrim.trim(StampMemory.Pressure.Critical)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        pendingCamera = savedInstanceState?.getBundle("camera")
        if (savedInstanceState != null) {
            val id = savedInstanceState.getString(STATE_EXPORT_ID)
            val title = savedInstanceState.getString(STATE_EXPORT_TITLE)
            if (id != null && title != null) pendingExport = id to title
        }
        // Opened again from the list of recent apps, the intent is the old one: the file must not be imported a second time.
        if (savedInstanceState == null && intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY == 0) accept(intent)
        enableEdgeToEdge()
        setContent {
            var state by remember { mutableStateOf<AppState?>(null) }
            LaunchedEffect(Unit) {
                state = AppGraph.appState(applicationContext).also {
                    app = it
                    attachCapture(it)
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && AndroidBiometric.available(this@MainActivity)) it.vault.biometric = AndroidBiometric({ this@MainActivity.takeIf { a -> !a.isFinishing } }, File(noBackupFilesDir, "vault.key"))
                    it.study.reminders = AndroidReminders(applicationContext) { Build.VERSION.SDK_INT < 33 || askFor(android.Manifest.permission.POST_NOTIFICATIONS) }
                    it.study.saveCalendar = { name, text -> savingCalendar = text; createCalendar.launch("$name.ics") }
                    it.study.load()
                    val fresh = it.sync.platform == null
                    it.sync.platform = AndroidSync(applicationContext, { done -> syncFolder = done; syncTree.launch(null) }, ::askFor)
                    if (fresh) it.sync.load()
                    it.sound.devices = AndroidSound(applicationContext) { askFor(android.Manifest.permission.RECORD_AUDIO) }
                    it.capture.saveSound = { e, r -> savingSound = e to r; createSound.launch(Exporter.safeName(r.title) + ".wav") }
                    it.capture.camera = { newPage -> takePhoto(it,newPage) }
                    it.capture.pickSeveral = { several.launch(arrayOf("image/*")) }
                    it.books.pdfPages = { e ->
                        val file = PdfFiles.fileFor(applicationContext, e.notebookId)
                        if (e.state.meta.pdf == null || !file.exists()) null else runCatching { PdfBackgrounds(file) { e.requestRedraw() } }.getOrNull()
                            ?.let { b -> PdfPages({ i, w -> b.bitmap(i, w)?.asImageBitmap() }, b::close) }
                    }
                    it.capture.pickPdf = { addPdf.launch(arrayOf("application/pdf")) }
                    it.onNotebookDeleted = { id -> PdfFiles.fileFor(applicationContext, id).delete() }
                    it.copyNotebookFiles = { from, to ->
                        val pdf = PdfFiles.fileFor(applicationContext, from)
                        if (pdf.isFile) pdf.copyTo(PdfFiles.fileFor(applicationContext, to))
                    }
                    ready.set(it)
                    PerfHook.install(this@MainActivity, it)
                }
            }
            val s = state
            if (s == null) Box(Modifier.fillMaxSize())
            else { PerfHook.Host(); AnotellyRoot(s, platformActions(), onExit = { finish() }) }
        }
    }

    private fun platformActions() = PlatformActions(
        importPdf = { pickPdf.launch(arrayOf("application/pdf")) },
        export = { id, title, format ->
            pendingExport = id to title
            val name = Exporter.safeName(title)
            when (format) {
                ExportFormat.Pdf -> createPdf.launch("$name.pdf")
                ExportFormat.Png -> pickPngFolder.launch(null)
                ExportFormat.Text -> createText.launch("$name.txt")
                ExportFormat.Notebook -> createArchive.launch("$name.${NotebookArchive.EXTENSION}")
            }
        },
        importNotebookFile = { pickArchive.launch(arrayOf("*/*")) },
        backupAll = {
            val date = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
            createBackup.launch("anotelly-backup-$date.zip")
        },
        output = { id, action, pages ->
            ready.perform { state ->
                state.prepareOutput(id, pages) { book -> deliverPages(book, action) }
            }
        },
        chooseBackupFolder = { backupTree.launch(null) },
        scheduledBackup = { store, path, keep ->
            store.writeScheduledArchive(TreeArchiveFolder(contentResolver, Uri.parse(path)), keep, { id ->
                PdfFiles.fileFor(applicationContext, id).takeIf { it.isFile }?.inputStream()
            }, cacheDir)
        },
        testBackup = { store, path -> store.testNewestArchive(TreeArchiveFolder(contentResolver, Uri.parse(path)), cacheDir) },
        restoreBackup = { pickBackup.launch(arrayOf("application/zip", "application/octet-stream", "*/*")) },
        pickImage = { onPicked ->
            pendingImage = onPicked
            pickImage.launch(arrayOf("image/*", "application/pdf"))
        },
    )

    private fun importPdf(uri: Uri) = ready.perform { a ->
        a.launch {
            val imported = withContext(Dispatchers.IO) { PdfFiles.import(applicationContext, uri) }
            a.library.createPdfNotebook(imported.notebookId, imported.title, imported.pageSizes)
        }
    }

    private fun exportTo(uri: Uri, format: ExportFormat) {
        val pending = pendingExport
        pendingExport = null
        ready.perform { a -> exportNow(a, uri, format, pending) }
    }

    private fun exportNow(a: AppState, uri: Uri, format: ExportFormat, pending: Pair<String, String>?) {
        if (pending == null) {
            a.message = "The export could not be finished because Android restarted the app while you were choosing where to save. Try the export again."
            return
        }
        val (id, title) = pending
        val ctx = applicationContext
        // A PDF or PNG export reads the notebook page by page (memory stays at one page), shows its progress with a Cancel button,
        // and a cancelled export leaves nothing behind.
        a.capture.run("Exporting \"$title\"…") {
            a.editor?.takeIf { it.notebookId == id }?.session?.flush()
            a.message = "Exporting \"$title\"…"
            val capture = this
            val progress = { done: Int, total: Int -> if (capture.progress != null) capture.progress = "Exporting \"$title\" · page $done of $total" }
            try {
                val done = when (format) {
                    ExportFormat.Text -> {
                        val state = a.takeExportOverride(id) ?: a.onStore { load(id).state }
                        withContext(Dispatchers.IO) { Exporter.exportText(ctx, state, uri) }
                        "Exported reviewed text."
                    }
                    ExportFormat.Notebook -> {
                        a.onStore { Exporter.exportArchive(ctx, this, id, uri) }
                        "Exported \"$title\" as a notebook file."
                    }
                    ExportFormat.Pdf -> {
                        val state = Board.cropped(a.takeExportOverride(id) ?: a.onStore { loadForExport(id, a.io) })
                        withContext(Dispatchers.IO) {
                            val job = coroutineContext.job
                            Exporter.exportPdf(ctx, state, uri, progress) { !job.isActive }
                        }
                        "Exported \"$title\" as PDF."
                    }
                    ExportFormat.Png -> {
                        val state = Board.cropped(a.takeExportOverride(id) ?: a.onStore { loadForExport(id, a.io) })
                        val n = withContext(Dispatchers.IO) {
                            val job = coroutineContext.job
                            Exporter.exportPngs(ctx, state, title, uri, progress) { !job.isActive }
                        }
                        "Exported $n page image${if (n == 1) "" else "s"}."
                    }
                }
                a.message = done
            } catch (e: kotlinx.coroutines.CancellationException) {
                a.message = if (format == ExportFormat.Pdf) "PDF export cancelled." else "Export cancelled. Nothing was written."
                throw e
            } catch (e: OutOfMemoryError) {
                a.message = "The export ran out of memory. Close other notebooks and try again."
            }
        }
    }

    private fun backup(uri: Uri) = ready.perform { a ->
        val ctx = applicationContext
        a.launch {
            a.editor?.session?.flush()
            a.message = "Backing up…"
            val n = a.onStore { Exporter.backup(ctx, this, uri) }
            a.recordManualBackup()
            a.message = "Backed up $n notebook${if (n == 1) "" else "s"}."
        }
    }

    private fun restore(uri: Uri) = ready.perform restore@{ a ->
        if (a.editor != null) { a.message = "Close the open notebook before restoring."; return@restore }
        val ctx = applicationContext
        a.launch {
            a.message = "Checking backup…"
            val plan = a.onStore {
                checkNotNull(ctx.contentResolver.openInputStream(uri)).use { RestorePlan.inspect(this, it, ctx.cacheDir) }
            }
            a.previewBackup(RestorePreview(plan.items, plan.settingNames, plan::close) { store, choices, prefs ->
                plan.applyFiles(store, choices, prefs) { id -> PdfFiles.fileFor(ctx, id) }
                    .let { RestoreOutcome(it.restored, it.moved) }
            })
        }
    }

    private fun importArchive(uri: Uri) = ready.perform { a ->
        val ctx = applicationContext
        a.launch {
            val id = a.onStore { Exporter.importArchive(ctx, this, uri) }
            a.library.refresh()
            a.openNotebook(id)
        }
    }

    override fun dispatchTouchEvent(ev: android.view.MotionEvent): Boolean {
        PenDownTimes.observe(ev)
        return super.dispatchTouchEvent(ev)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBundle("camera",pendingCamera)
        pendingExport?.let { (id, title) ->
            outState.putString(STATE_EXPORT_ID, id)
            outState.putString(STATE_EXPORT_TITLE, title)
        }
    }

    override fun onStart() {
        super.onStart()
        app?.vault?.cameBack()
    }

    override fun onPause() {
        super.onPause()
        // Write a snapshot when leaving the app; the operation log is already on disk.
        // Text still being typed on the page is kept.
        app?.editor?.textFlush?.invoke()
        app?.onPause()
    }

    private companion object {
        const val ACTION_QUICK_NOTE = "app.anotelly.action.QUICK_NOTE"
        const val STATE_EXPORT_ID = "pendingExportId"
        const val STATE_EXPORT_TITLE = "pendingExportTitle"
    }
}
