package app.anotelly.android

import app.anotelly.android.pdf.PdfFiles
import app.anotelly.core.storage.JvmLineHttp
import app.anotelly.core.storage.recoverRestore
import android.content.Context
import app.anotelly.android.recognition.MlKitPictureReader
import app.anotelly.android.recognition.MlKitRecognizer
import app.anotelly.core.storage.AndroidStore
import app.anotelly.core.storage.FileSearchCache
import app.anotelly.core.storage.JvmVault
import app.anotelly.core.storage.LocalSamples
import app.anotelly.core.storage.NoteStore
import app.anotelly.core.storage.systemClock
import app.anotelly.core.ui.Updates
import app.anotelly.core.ui.AppState
import app.anotelly.core.storage.CrashFile
import app.anotelly.core.ui.CrashGuard
import app.anotelly.core.ui.recover
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.withContext
import java.util.concurrent.Executors

/** Process-wide objects. The store lives on one background thread; the UI never touches SQLite. */
object AppGraph {
    /** Single thread for every NoteStore call (NoteStore is not thread-safe). */
    val io = Executors.newSingleThreadExecutor { r -> Thread(r, "anotelly-store") }.asCoroutineDispatcher()

    /** Outlives activities so pending saves always finish. Runs on the main thread. */
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private var app: AppState? = null

    /** Opens the database on the store thread (first call) and returns the app state. */
    suspend fun appState(context: Context): AppState {
        app?.let { return it }
        val store: NoteStore = withContext(io) { AndroidStore.open(context.applicationContext).also { db ->
            recoverRestore(db, { id -> PdfFiles.fileFor(context, id) })
        } }
        val power = context.applicationContext.getSystemService(android.os.PowerManager::class.java)
        return app ?: AppState(
            store = store,
            io = io,
            appScope = appScope,
            clock = systemClock,
            pointerDrawsDefault = true, // a finger writes as soon as a notebook is open; two fingers move the page
            coverRenderer = Covers.renderer(context.applicationContext),
            stampBrushes = true,
            fingerTapGestures = true,
            brushQualitySetting = true,
            recognizer = MlKitRecognizer(context.applicationContext),
            searchCache = FileSearchCache(java.io.File(context.cacheDir, "ink-search"), "mlkit-v1"),
            conservingPower = { power?.isPowerSaveMode == true },
            heapLimitBytes = Runtime.getRuntime().maxMemory(),
            recognitionSamples = if ((context.applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0)
                LocalSamples(java.io.File(context.noBackupFilesDir, "AnotellyRecognition"), "Android") else null,
        ).also {
            it.ai.net = JvmLineHttp(); it.ai.box = AndroidSecrets
            it.web.browser = { page, m -> AndroidBrowser(it.web, page, m) }; it.web.forget = ::forgetWeb
            it.atlas.view = { a, m -> AndroidAtlas(a, m) }
            it.settings.load()
            it.freeBytes = { context.filesDir.usableSpace.takeIf { b -> b > 0 } }
            watch(context, it)
            it.pictureReader = MlKitPictureReader(context.applicationContext)
            it.vault.engine = JvmVault(store, { id -> PdfFiles.fileFor(context, id) })
            it.vault.load()
            it.books.load()
            app = it
        }
    }

    /** When the app breaks: write down why and save what is still waiting; the next start opens the notebook again (docs/features/safe-notes.md). */
    private fun watch(context: Context, a: AppState) {
        val version = runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull() ?: "?"
        val guard = CrashGuard(CrashFile(java.io.File(context.noBackupFilesDir, "crash/last.txt")), version, "Android ${android.os.Build.VERSION.RELEASE}, ${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL}") { System.currentTimeMillis() }
        a.crash = guard; guard.openBook = { a.editor?.notebookId }
        val before = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            guard.caught(e)
            runCatching { val s = a.editor?.session; if (s != null) { if (t === android.os.Looper.getMainLooper().thread) s.snapshotNow(); kotlinx.coroutines.runBlocking { kotlinx.coroutines.withTimeoutOrNull(3000) { s.flush() } } } }
            before?.uncaughtException(t, e)
        }
        a.recover()
        // Only the app as handed out: a debug or measuring build could not be replaced by a released file.
        if (context.packageName == "app.anotelly.android" && context.applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE == 0) {
            a.updates = Updates(a, AndroidUpdates(context.applicationContext), version) { System.currentTimeMillis() }.also { it.start() }
        }
    }
}
