package app.anotelly.windows.app

import app.anotelly.core.perf.ExportOutcome
import app.anotelly.core.perf.MadePicture
import app.anotelly.core.perf.MemorySample
import app.anotelly.core.perf.PerfBridge
import app.anotelly.core.perf.PerfGenerator
import app.anotelly.core.perf.PerfHost
import app.anotelly.core.perf.PerfReport
import app.anotelly.core.perf.PerfScript
import app.anotelly.core.perf.PerfShape
import app.anotelly.core.perf.PerfSuite
import app.anotelly.core.perf.StoreBench
import app.anotelly.core.storage.Backup
import app.anotelly.core.storage.loadForExport
import app.anotelly.core.storage.NoteStore
import app.anotelly.core.storage.db.AnotellyDb
import app.anotelly.core.ui.AppState
import app.anotelly.windows.export.Exporter
import app.cash.sqldelight.db.SqlDriver
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import com.sun.jna.platform.win32.Kernel32
import com.sun.jna.Library
import com.sun.jna.Native
import com.sun.jna.Pointer
import com.sun.jna.Structure
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.awt.Color
import java.awt.GraphicsEnvironment
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.io.File
import java.io.OutputStream
import java.util.Properties
import javax.imageio.ImageIO
import kotlin.random.Random
import kotlin.system.exitProcess

/**
 * Developer run of the big-notebooks measurements on this PC (docs/features/big-notebooks.md,
 * Phase 0). Off unless `ANOTELLY_PERF` is set; `scripts/perf-windows.ps1` sets it, with a fresh
 * data folder so no real notebook is touched. It is code in the Windows app only because the
 * measurements must run on the real canvas; nothing happens without the switch.
 *
 * `ANOTELLY_PERF` is a comma list of commands: `clean`, `gen:<shape>`, `measure:<shape>`,
 * `search:<shape>`, `export:<shape>`, `store:<shape>`, `library`, or `baseline` for the standard
 * set. `ANOTELLY_PERF_OUT` is the folder for `perf-windows.txt`.
 */
object PerfRun {
    val enabled: Boolean get() = !System.getenv("ANOTELLY_PERF").isNullOrBlank()

    fun start(app: AppState, files: AppFiles, window: java.awt.Window) {
        val out = File(System.getenv("ANOTELLY_PERF_OUT") ?: "perf").also { it.mkdirs() }
        val host = WindowsPerfHost(app, files, out)
        val report = PerfReport(host.device, host.build)
        val commands = System.getenv("ANOTELLY_PERF").orEmpty().split(',').map { it.trim() }.filter { it.isNotEmpty() }
        PerfBridge.post { frame ->
            PerfScript.run(app, host, report, frame, commands)
            host.log("done; ${File(out, "perf-windows.txt").absolutePath}")
            exitProcess(0)
        }
    }
}

private class WindowsPerfHost(private val app: AppState, private val files: AppFiles, private val out: File) : PerfHost {
    override val device: String = run {
        val mode = GraphicsEnvironment.getLocalGraphicsEnvironment().defaultScreenDevice.displayMode
        "${System.getProperty("os.name")} ${System.getProperty("os.version")}, ${System.getenv("PROCESSOR_IDENTIFIER") ?: "unknown CPU"}, " +
            "${Runtime.getRuntime().availableProcessors()} threads, ${Runtime.getRuntime().maxMemory() / 1_000_000} MB max heap, " +
            "display ${mode.width}x${mode.height} @ ${mode.refreshRate} Hz, JDK ${System.getProperty("java.version")}"
    }
    override val build: String = "developer run (java -cp, scripts/perf-windows.ps1), commit ${System.getenv("ANOTELLY_PERF_COMMIT") ?: "unknown"}"
    override val refreshHz: Float = GraphicsEnvironment.getLocalGraphicsEnvironment().defaultScreenDevice.displayMode.refreshRate
        .let { if (it <= 0) 60f else it.toFloat() }
    override val workDir: String = File(out, "work").also { it.mkdirs() }.absolutePath

    override fun memory(settle: Boolean): MemorySample {
        if (settle) { System.gc(); Thread.sleep(150); System.gc() }
        val rt = Runtime.getRuntime()
        val heap = (rt.totalMemory() - rt.freeMemory()) / 1_000_000f
        val pmc = Pmc().also { it.cb = it.size() }
        val rss = if (psapi.GetProcessMemoryInfo(Kernel32.INSTANCE.GetCurrentProcess().pointer, pmc, pmc.cb)) pmc.WorkingSetSize / 1_000_000f else null
        return MemorySample(heap, null, rss)
    }

    override fun makePicture(width: Int, height: Int, seed: Int): MadePicture {
        val rnd = Random(seed)
        val img = BufferedImage(width, height, BufferedImage.TYPE_INT_RGB)
        val g = img.createGraphics()
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
        g.paint = java.awt.GradientPaint(0f, 0f, Color(rnd.nextInt(256), rnd.nextInt(256), rnd.nextInt(256)), width.toFloat(), height.toFloat(), Color(rnd.nextInt(256), rnd.nextInt(256), rnd.nextInt(256)))
        g.fillRect(0, 0, width, height)
        repeat(260) {
            g.color = Color(rnd.nextInt(256), rnd.nextInt(256), rnd.nextInt(256), 60 + rnd.nextInt(120))
            val w = 40 + rnd.nextInt(width / 5); val h = 40 + rnd.nextInt(height / 5)
            g.fillOval(rnd.nextInt(width), rnd.nextInt(height), w, h)
        }
        g.dispose()
        val bytes = java.io.ByteArrayOutputStream().also { ImageIO.write(img, "jpg", it) }.toByteArray()
        return MadePicture("image/jpeg", bytes, width, height)
    }

    override fun writePdf(notebookId: String, bytes: ByteArray) { files.pdfFor(notebookId).writeBytes(bytes) }
    override fun deletePdf(notebookId: String) { files.pdfFor(notebookId).delete() }
    override fun pdfBytes(notebookId: String): Long = files.pdfFor(notebookId).takeIf { it.exists() }?.length() ?: 0L

    override fun openBenchStore(file: String, wrap: (SqlDriver) -> SqlDriver): NoteStore =
        NoteStore(wrap(JdbcSqliteDriver("jdbc:sqlite:$file", Properties(), AnotellyDb.Schema)), System::currentTimeMillis)

    override fun databaseBytes(): Long = fileBytes(files.database.absolutePath)
    override fun fileBytes(path: String): Long = listOf("", "-wal", "-shm", "-journal").sumOf { File(path + it).takeIf { f -> f.isFile }?.length() ?: 0L }
    override fun deleteFile(path: String) { for (s in listOf("", "-wal", "-shm", "-journal")) File(path + s).delete() }

    override fun backupBytes(store: NoteStore): Long {
        var n = 0L
        val sink = object : OutputStream() {
            override fun write(b: Int) { n++ }
            override fun write(b: ByteArray, off: Int, len: Int) { n += len }
        }
        Backup.write(store, { null }, sink)
        return n
    }

    override suspend fun export(notebookId: String, format: String, progress: (Int) -> Unit): ExportOutcome? {
        val state = withContext(app.io) { app.store.loadForExport(notebookId, app.io) }
        val dir = File(workDir, "export").also { it.deleteRecursively(); it.mkdirs() }
        return withContext(Dispatchers.IO) {
            try {
                when (format) {
                    "pdf" -> { val f = File(dir, "perf.pdf"); Exporter.exportPdf(files, state, f); ExportOutcome(f.length(), state.pages.size) }
                    else -> { val n = Exporter.exportPngs(files, state, "perf", dir); ExportOutcome(dir.listFiles()?.sumOf { it.length() } ?: 0L, n) }
                }
            } finally { dir.deleteRecursively() }
        }
    }

    override fun saveReport(text: String) { File(out, "perf-windows.txt").writeText(text) }
    override fun log(line: String) = println("[perf] $line")
}

interface PsapiLib : Library {
    fun GetProcessMemoryInfo(process: Pointer, counters: Pmc, size: Int): Boolean
}

private val psapi by lazy { Native.load("psapi", PsapiLib::class.java) }

/** PROCESS_MEMORY_COUNTERS (64-bit): the working set is the process's resident memory. */
@Structure.FieldOrder("cb", "PageFaultCount", "PeakWorkingSetSize", "WorkingSetSize", "QuotaPeakPagedPoolUsage", "QuotaPagedPoolUsage", "QuotaPeakNonPagedPoolUsage", "QuotaNonPagedPoolUsage", "PagefileUsage", "PeakPagefileUsage")
class Pmc : Structure() {
    @JvmField var cb = 0
    @JvmField var PageFaultCount = 0
    @JvmField var PeakWorkingSetSize = 0L
    @JvmField var WorkingSetSize = 0L
    @JvmField var QuotaPeakPagedPoolUsage = 0L
    @JvmField var QuotaPagedPoolUsage = 0L
    @JvmField var QuotaPeakNonPagedPoolUsage = 0L
    @JvmField var QuotaNonPagedPoolUsage = 0L
    @JvmField var PagefileUsage = 0L
    @JvmField var PeakPagefileUsage = 0L
}
