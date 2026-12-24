package app.anotelly.core.perf

import app.anotelly.core.storage.NoteStore
import app.cash.sqldelight.db.SqlDriver

/** Process memory in MB. [native] and [rss] are null where the platform cannot tell. */
data class MemorySample(val heapMb: Float, val nativeMb: Float?, val rssMb: Float?) {
    fun line(): String = "heap ${f(heapMb)} MB" + (nativeMb?.let { ", native ${f(it)} MB" } ?: "") + (rssMb?.let { ", process ${f(it)} MB" } ?: "")
}

/** A picture the platform encoded (JPEG), sized [width] x [height]. */
class MadePicture(val mime: String, val bytes: ByteArray, val width: Int, val height: Int)

/** What the generator and the measurements need from the platform. */
interface PerfHost {
    /** A line for the report: the device, OS and screen. */
    val device: String
    /** A line for the report: the build (debug or release, commit if known). */
    val build: String
    /** Display refresh rate in Hz, for the "slow frame" line. */
    val refreshHz: Float

    /** Memory now. [settle] asks for a garbage collection first so figures are comparable. */
    fun memory(settle: Boolean): MemorySample

    /** Encodes a synthetic photo-like picture (JPEG); the same seed gives the same picture. */
    fun makePicture(width: Int, height: Int, seed: Int): MadePicture

    /** Stores the PDF background of notebook [notebookId] where the app looks for it. */
    fun writePdf(notebookId: String, bytes: ByteArray)

    /** Removes that PDF again. */
    fun deletePdf(notebookId: String)

    /** Opens a separate store on [file] for headless measurements, wrapping its driver with [wrap]. */
    fun openBenchStore(file: String, wrap: (SqlDriver) -> SqlDriver): NoteStore

    /** A folder for scratch files and results (already exists). */
    val workDir: String

    /** Size in bytes of the app's working database with its journal, or -1 if unknown. */
    fun databaseBytes(): Long

    /** Size in bytes of the file [path] and its `-wal` / `-journal` companions together; 0 if none. */
    fun fileBytes(path: String): Long

    /** Deletes [path] and its `-wal` / `-shm` / `-journal` companions. */
    fun deleteFile(path: String)

    /** Size in bytes of a backup of everything in [store] (the app's own backup writer, nothing is kept). */
    fun backupBytes(store: NoteStore): Long

    /** Size in bytes of the PDF file of a notebook, 0 if none. */
    fun pdfBytes(notebookId: String): Long

    /**
     * Exports notebook [notebookId] as [format] ("pdf" or "png") to a scratch file and returns the
     * result; null when the platform has no export to measure. The scratch output is deleted afterwards.
     */
    suspend fun export(notebookId: String, format: String, progress: (Int) -> Unit): ExportOutcome?

    /** Starts recording the platform's own per-frame totals (Android FrameMetrics); no-op where there is none. */
    fun startFrameMetrics() {}

    /** Stops that and returns each frame's total time in ms, or null when the platform has no such figures. */
    fun stopFrameMetrics(): List<Float>? = null

    /**
     * Where the frames of the last [stopFrameMetrics] spent their time: one line, the median and 95th percentile in ms of each stage
     * the platform reports (Android: waiting for the screen thread, input, animation, layout, recording the draw, sync to the render
     * thread, issuing GPU commands, swapping buffers). Null when there is none.
     */
    fun frameStages(): String? = null

    /** Keeps the report so far where the person running the measurements can read it. */
    fun saveReport(text: String)

    /** What the run is doing now ("running measure:huge", "done"), where a script can poll it. */
    fun status(text: String) {}

    /** One line of progress for the console / log. */
    fun log(line: String)
}

class ExportOutcome(val bytes: Long, val pages: Int, val failure: String? = null)
