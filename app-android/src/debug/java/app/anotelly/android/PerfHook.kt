package app.anotelly.android

import android.app.Activity
import android.app.ActivityManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ApplicationInfo
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.os.Build
import android.os.Debug
import android.os.Handler
import android.os.Looper
import android.view.FrameMetrics
import android.view.WindowManager
import androidx.compose.runtime.Composable
import app.anotelly.android.export.Exporter
import app.anotelly.android.pdf.PdfFiles
import app.anotelly.core.perf.ExportOutcome
import app.anotelly.core.perf.MadePicture
import app.anotelly.core.perf.MemorySample
import app.anotelly.core.perf.PerfBridge
import app.anotelly.core.perf.PerfHost
import app.anotelly.core.perf.PerfReport
import app.anotelly.core.perf.PerfScript
import app.anotelly.core.storage.Backup
import app.anotelly.core.storage.loadForExport
import app.anotelly.core.storage.NoteStore
import app.anotelly.core.storage.AndroidStore
import app.anotelly.core.ui.AppState
import app.cash.sqldelight.db.SqlDriver
import java.io.File
import java.io.OutputStream
import kotlin.random.Random

/**
 * Debug-only entry for the big-notebooks measurements (docs/features/big-notebooks.md, Phase 0).
 * Does nothing in a release build or in an app that is not debuggable. Driven by
 * `scripts/perf-android.ps1`, which sends:
 *
 *     adb shell am broadcast -a app.anotelly.android.PERF --es cmd "measure:small,store:small" --es commit abc1234
 *
 * (commands: see [PerfScript]). The report is kept in `Android/data/<pkg>/files/perf/perf-android.txt` and the state
 * in `files/perf/status.txt`; the script reads both with adb shell cat.
 */
object PerfHook {
    const val ACTION = "app.anotelly.android.PERF"

    @Volatile private var running = false

    fun install(activity: Activity, app: AppState) {
        val context = activity.applicationContext
        if (context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE == 0 && !context.packageName.endsWith(".perf")) return
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) {
                val cmd = i.getStringExtra("cmd") ?: return
                if (running) { AndroidPerfHost(activity, app, "").status("busy: a run is still going"); return }
                running = true
                val host = AndroidPerfHost(activity, app, i.getStringExtra("commit") ?: "unknown")
                val report = PerfReport(host.device, host.build)
                PerfBridge.post { frame ->
                    try {
                        PerfScript.run(app, host, report, frame, cmd.split(',').map { it.trim() }.filter { it.isNotEmpty() })
                    } finally {
                        running = false
                    }
                }
            }
        }
        val filter = IntentFilter(ACTION)
        if (Build.VERSION.SDK_INT >= 33) context.registerReceiver(receiver, filter, Context.RECEIVER_EXPORTED)
        else androidx.core.content.ContextCompat.registerReceiver(context, receiver, filter, androidx.core.content.ContextCompat.RECEIVER_EXPORTED)
    }

    @Composable
    fun Host() { PerfBridge.Host() }
}

private class AndroidPerfHost(private val activity: Activity, private val app: AppState, commit: String) : PerfHost {
    private val context: Context = activity.applicationContext
    private val dir = File(context.getExternalFilesDir(null) ?: context.filesDir, "perf").also { it.mkdirs() }

    @Suppress("DEPRECATION")
    override val refreshHz: Float = (context.getSystemService(Context.WINDOW_SERVICE) as WindowManager).defaultDisplay.refreshRate

    override val device: String = run {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val info = ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }
        val dm = context.resources.displayMetrics
        "${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}), " +
            "${info.totalMem / 1_000_000} MB RAM, heap limit ${am.memoryClass} MB (large ${am.largeMemoryClass} MB), " +
            "screen ${dm.widthPixels}x${dm.heightPixels} @ ${"%.0f".format(refreshHz)} Hz, ${dm.densityDpi} dpi"
    }
    override val build: String = ((if (context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0) "debug build" else "release-optimised build (not debuggable, not minified)") + ", commit $commit, largeHeap=") +
        ((context.applicationInfo.flags and ApplicationInfo.FLAG_LARGE_HEAP) != 0)
    override val workDir: String = File(context.getDatabasePath("x").parentFile!!, "perf-bench").also { it.mkdirs() }.absolutePath

    override fun memory(settle: Boolean): MemorySample {
        if (settle) { Runtime.getRuntime().gc(); Thread.sleep(200); Runtime.getRuntime().gc() }
        val rt = Runtime.getRuntime()
        return MemorySample(
            (rt.totalMemory() - rt.freeMemory()) / 1_000_000f,
            Debug.getNativeHeapAllocatedSize() / 1_000_000f,
            Debug.getPss() / 1000f,
        )
    }

    override fun makePicture(width: Int, height: Int, seed: Int): MadePicture {
        val rnd = Random(seed)
        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.shader = LinearGradient(0f, 0f, width.toFloat(), height.toFloat(), Color.rgb(rnd.nextInt(256), rnd.nextInt(256), rnd.nextInt(256)), Color.rgb(rnd.nextInt(256), rnd.nextInt(256), rnd.nextInt(256)), Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, width.toFloat(), height.toFloat(), p)
        p.shader = null
        repeat(260) {
            p.color = Color.argb(60 + rnd.nextInt(120), rnd.nextInt(256), rnd.nextInt(256), rnd.nextInt(256))
            val x = rnd.nextInt(width).toFloat(); val y = rnd.nextInt(height).toFloat()
            c.drawOval(x, y, x + 40 + rnd.nextInt(width / 5), y + 40 + rnd.nextInt(height / 5), p)
        }
        val out = java.io.ByteArrayOutputStream()
        check(bmp.compress(Bitmap.CompressFormat.JPEG, 85, out))
        bmp.recycle()
        return MadePicture("image/jpeg", out.toByteArray(), width, height)
    }

    override fun writePdf(notebookId: String, bytes: ByteArray) { PdfFiles.fileFor(context, notebookId).writeBytes(bytes) }
    override fun deletePdf(notebookId: String) { PdfFiles.fileFor(context, notebookId).delete() }
    override fun pdfBytes(notebookId: String): Long = PdfFiles.fileFor(context, notebookId).takeIf { it.exists() }?.length() ?: 0L

    override fun openBenchStore(file: String, wrap: (SqlDriver) -> SqlDriver): NoteStore =
        AndroidStore.openScratch(context, file, wrap, System::currentTimeMillis)

    override fun databaseBytes(): Long = fileBytes(context.getDatabasePath(AndroidStore.DB_NAME).absolutePath)
    override fun fileBytes(path: String): Long = listOf("", "-wal", "-shm", "-journal").sumOf { File(path + it).takeIf { f -> f.isFile }?.length() ?: 0L }
    override fun deleteFile(path: String) { for (s in listOf("", "-wal", "-shm", "-journal")) File(path + s).delete() }

    private class Counting : OutputStream() {
        var n = 0L
        override fun write(b: Int) { n++ }
        override fun write(b: ByteArray, off: Int, len: Int) { n += len }
    }

    override fun backupBytes(store: NoteStore): Long {
        val sink = Counting()
        Backup.write(store, { null }, sink)
        return sink.n
    }

    override suspend fun export(notebookId: String, format: String, progress: (Int) -> Unit): ExportOutcome? {
        val state = kotlinx.coroutines.withContext(app.io) { app.store.loadForExport(notebookId, app.io) }
        return kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            val sink = Counting()
            when (format) {
                "pdf" -> { Exporter.writePdf(context, state, sink) { false }; ExportOutcome(sink.n, state.pages.size) }
                else -> { val n = Exporter.writePngs(context, state, "perf") { sink }; ExportOutcome(sink.n, n) }
            }
        }
    }

    private val durations = ArrayList<Float>()
    private val stageNames = listOf("waiting for the screen thread", "input", "animation", "layout", "recording the draw", "sync to render thread", "GPU commands", "swap buffers")
    private val stageIds = intArrayOf(
        FrameMetrics.UNKNOWN_DELAY_DURATION, FrameMetrics.INPUT_HANDLING_DURATION, FrameMetrics.ANIMATION_DURATION,
        FrameMetrics.LAYOUT_MEASURE_DURATION, FrameMetrics.DRAW_DURATION, FrameMetrics.SYNC_DURATION,
        FrameMetrics.COMMAND_ISSUE_DURATION, FrameMetrics.SWAP_BUFFERS_DURATION,
    )
    private val stages = List(stageIds.size) { ArrayList<Float>() }
    private var listener: android.view.Window.OnFrameMetricsAvailableListener? = null

    override fun startFrameMetrics() {
        durations.clear()
        stages.forEach { it.clear() }
        val l = android.view.Window.OnFrameMetricsAvailableListener { _, m, _ ->
            durations += m.getMetric(FrameMetrics.TOTAL_DURATION) / 1e6f
            for (i in stageIds.indices) stages[i] += m.getMetric(stageIds[i]) / 1e6f
        }
        listener = l
        activity.window.addOnFrameMetricsAvailableListener(l, Handler(Looper.getMainLooper()))
    }

    override fun stopFrameMetrics(): List<Float>? {
        listener?.let { activity.window.removeOnFrameMetricsAvailableListener(it) }
        listener = null
        return durations.toList()
    }

    override fun frameStages(): String? {
        if (durations.isEmpty()) return null
        fun pct(v: List<Float>, q: Float) = v.sorted().let { it[((it.size - 1) * q).toInt()] }
        return stageNames.indices.joinToString("; ") { i -> "${stageNames[i]} ${"%.1f".format(pct(stages[i], 0.5f))} / ${"%.1f".format(pct(stages[i], 0.95f))}" }
    }

    override fun saveReport(text: String) { File(dir, "perf-android.txt").writeText(text) }
    override fun status(text: String) { File(dir, "status.txt").writeText(text) }
    override fun log(line: String) { android.util.Log.i("AnotellyPerfRun", line) }
}
