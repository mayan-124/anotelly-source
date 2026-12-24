package app.anotelly.windows.app

import app.anotelly.core.storage.recoverRestore
import app.anotelly.core.model.newId
import app.anotelly.core.storage.JvmLineHttp
import app.anotelly.core.storage.JvmStore
import app.anotelly.core.storage.JvmVault
import app.anotelly.core.storage.FileSearchCache
import app.anotelly.core.storage.LocalSamples
import app.anotelly.core.storage.NoteStore
import app.anotelly.core.storage.systemClock
import app.anotelly.core.ui.AppState
import app.anotelly.windows.web.AtlasView
import app.anotelly.windows.web.BrowserPanel
import app.anotelly.windows.web.WindowsBrowser
import app.anotelly.windows.export.Covers
import app.anotelly.windows.recognition.WindowsPictureReader
import app.anotelly.windows.recognition.WindowsRecognizer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.swing.Swing
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.Executors

/**
 * Where the Windows app keeps its data. Same layout as Android's app storage: one SQLite
 * database and a `pdf` folder with each PDF notebook's background as `<notebookId>.pdf`.
 * Default: `%APPDATA%\Anotelly`; `ANOTELLY_HOME` overrides it (tests, portable use).
 *
 * Version 1.0.0 kept data in `%LOCALAPPDATA%\Anotelly`, which is also where the per-user
 * installer puts the program. [migrateFrom] copies it out once (see [default]).
 */
class AppFiles(val home: File) {
    val database: File get() = File(home, "anotelly.db")
    private val pdfDir: File get() = File(home, "pdf").apply { mkdirs() }

    fun pdfFor(notebookId: String): File = File(pdfDir, "$notebookId.pdf")

    /** A scratch file next to the data, for writes that must not leave half a file behind. */
    fun tempFile(): File = File(home, "tmp-${newId()}").also { home.mkdirs() }

    /**
     * Copies the database and PDFs from [old] (the 1.0.0 location) when this folder has no
     * database yet. The old database is renamed to `anotelly.db.moved`, not deleted. Returns a
     * line for the log, or null when there was nothing to do. Call before opening the database.
     */
    fun migrateFrom(old: File): String? {
        val oldDb = File(old, "anotelly.db")
        if (!oldDb.isFile || database.exists() || old.absoluteFile == home.absoluteFile) return null
        home.mkdirs()
        for (suffix in listOf("", "-wal", "-shm", "-journal")) {
            val f = File(old, "anotelly.db$suffix")
            if (f.isFile) f.copyTo(File(home, f.name))
        }
        check(database.length() == oldDb.length()) { "copied database has the wrong size" }
        File(old, "pdf").takeIf { it.isDirectory }?.copyRecursively(File(home, "pdf"), overwrite = false)
        val kept = File(old, "anotelly.db.moved")
        oldDb.renameTo(kept)
        return "moved notebooks from ${old.path} to ${home.path} (the old database is kept as ${kept.name})"
    }

    companion object {
        fun default(): AppFiles {
            System.getenv("ANOTELLY_HOME")?.takeIf { it.isNotBlank() }?.let { return AppFiles(File(it)) }
            val base = System.getenv("APPDATA")?.takeIf { it.isNotBlank() } ?: System.getProperty("user.home")
            return AppFiles(File(base, "Anotelly"))
        }

        /** Where 1.0.0 kept data (the per-user install folder). */
        fun legacyHome(): File? =
            System.getenv("LOCALAPPDATA")?.takeIf { it.isNotBlank() && System.getenv("ANOTELLY_HOME").isNullOrBlank() }
                ?.let { File(it, "Anotelly") }
    }
}

/** Process-wide objects. The store lives on one background thread; the UI never touches SQLite. */
class AppGraph(val files: AppFiles = AppFiles.default()) {
    /** Single thread for every NoteStore call (NoteStore is not thread-safe). */
    val io = Executors.newSingleThreadExecutor { r -> Thread(r, "anotelly-store").apply { isDaemon = true } }
        .asCoroutineDispatcher()

    /** Outlives screens so pending saves always finish. Runs on the Swing event thread. */
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Swing)

    private var app: AppState? = null

    /** Opens the database on the store thread (first call) and returns the app state. */
    suspend fun appState(): AppState {
        app?.let { return it }
        files.home.mkdirs()
        val store: NoteStore = withContext(io) { JvmStore.open(files.database.absolutePath).also { db ->
            recoverRestore(db, files::pdfFor)
        } }
        return AppState(
            store = store,
            io = io,
            appScope = appScope,
            clock = systemClock,
            coverRenderer = Covers.renderer(files),
            pointerName = "Mouse",
            pointerDrawsDefault = true,
            stampBrushes = true,
            historyShortcuts = true,
            recognizer = WindowsRecognizer(),
            conservingPower = ::onBattery,
            heapLimitBytes = Runtime.getRuntime().maxMemory(),
            searchCache = FileSearchCache(File(files.home, "ink-search"), "windows-v1"),
            recognitionSamples = System.getenv("LOCALAPPDATA")?.takeIf {
                it.isNotBlank() && System.getenv("ANOTELLY_RECOGNITION_DEV") == "1" &&
                    System.getenv("ANOTELLY_SELFTEST") != "1"
            }?.let { LocalSamples(File(it, "AnotellyRecognition"), "Windows") },
        ).also {
            it.onNotebookDeleted = { id -> files.pdfFor(id).delete() }
            it.copyNotebookFiles = { from, to -> files.pdfFor(from).let { pdf -> if (pdf.isFile) pdf.copyTo(files.pdfFor(to)) } }
            it.ai.net = JvmLineHttp(); it.ai.box = WindowsSecrets
            it.web.outside = { url -> SideBrowser.open(url, SideBrowser.beside(java.awt.Window.getWindows().firstOrNull { w -> w.isShowing })) }
            WindowsBrowser.open(files.home)?.let { b -> it.web.browser = { page, m -> BrowserPanel(b, it.web, page, m) }; it.web.forget = b::forget; it.atlas.view = { a, m -> AtlasView(b, it.web, a, m) } }
            it.settings.load()
            it.freeBytes = { files.home.usableSpace.takeIf { b -> b > 0 } }
            it.pictureReader = WindowsPictureReader()
            it.vault.engine = JvmVault(store, files::pdfFor)
            it.vault.load()
            it.books.load()
            app = it
        }
    }
}
