package app.anotelly.core.perf

import app.anotelly.core.model.oplog.Operation
import app.anotelly.core.storage.NoteStore
import app.anotelly.core.storage.NotebookSession
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.withContext
import kotlin.time.TimeSource

/**
 * Measurements that need no screen: they run on a separate scratch database made with the same
 * generator and the same store and session code the app uses. Same figures on Android and Windows
 * because the code is shared; only the SQLite driver and the disk differ.
 */
object StoreBench {
    private const val TRIALS = 5

    /** Time of [block] in ms. */
    private inline fun <T> timed(block: () -> T, ms: (Float) -> Unit): T {
        val t = TimeSource.Monotonic.markNow()
        val r = block()
        ms(t.elapsedNow().inWholeMicroseconds / 1000f)
        return r
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    suspend fun run(host: PerfHost, shape: PerfShape, report: PerfReport) = withContext(Dispatchers.Default) {
        val section = "Store: ${shape.label}"
        val path = host.workDir + "/bench-${shape.key}.db"
        host.deleteFile(path)
        val writes = WriteCounter()
        val store = host.openBenchStore(path) { CountingDriver(it, writes) }
        try {
            // ---- Making it (also tells how heavy the generator is on this device) ----
            val made = timed({ PerfGenerator.generate(store, shape, host) }) { report.add(section, "Generated in", "${f(it / 1000f)} s") }
            report.add(section, "Shape", "${shape.pages} pages, ${made.strokes} strokes written, ${made.logEntries} log entries" +
                if (shape.pictures) ", ${mb(made.pictureBytes)} of pictures" else "")
            report.add(section, "Bytes handed to SQLite while generating", mb(writes.bytes))
            val id = made.id

            // ---- Files ----
            val sizes = store.notebookSizes(id)
            report.add(section, "Stroke data (page blobs)", mb(sizes.strokeBytes))
            report.add(section, "Log (${sizes.logEntries} entries)", mb(sizes.logBytes) + (if (sizes.strokeBytes > 0) ", ${f(sizes.logBytes / sizes.strokeBytes.toFloat())} x the stroke data" else ""))
            report.add(section, "Pictures stored as assets", mb(sizes.assetBytes) + " (the same bytes are also inside the log)")
            report.add(section, "Manifest", mb(sizes.manifestBytes))
            report.add(section, "Database file on disk", mb(host.fileBytes(path)))
            if (shape.pdfPages > 0) report.add(section, "PDF file", mb(host.pdfBytes(id)))
            if (shape in listOf(PerfShape.Small, PerfShape.Dense, PerfShape.Huge, PerfShape.Pictures)) {
                val backup = timed({ host.backupBytes(store) }) { report.add(section, "Backup time", "${f(it)} ms") }
                report.add(section, "Backup size", mb(backup))
            }

            // ---- Cold load (a second store on the same file: no caches of ours) ----
            val reader = host.openBenchStore(path) { it }
            val loads = ArrayList<Float>()
            repeat(3) {
                timed({ reader.load(id) }) { loads += it }
            }
            val loaded = reader.load(id)
            report.add(section, "Load: decode every page and replay", "${loads.joinToString(" / ") { f(it) }} ms (runs 1, 2, 3); clean=${loaded.report.clean}")
            timed({ reader.loadHistory(id, 200) }) { report.add(section, "Undo history read from the log (200 steps)", "${f(it)} ms") }
            val state = loaded.state
            report.add(section, "Loaded", "${state.pages.size} pages, ${state.strokeCount} strokes, ${state.assets.size} pictures in memory (${mb(state.assets.values.sumOf { it.bytes.size.toLong() })})")

            // ---- One-stroke save, close, and what it writes ----
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
            val io = Dispatchers.Default.limitedParallelism(1)
            var clock = 1_800_000_000_000L
            val session = NotebookSession(store, store.load(id), scope, io, { clock++ }, snapshotDelayMs = 3_600_000L)
            val maker = StrokeMaker(shape)
            val logBytes = ArrayList<Float>(); val logMs = ArrayList<Float>()
            val snapBytes = ArrayList<Float>(); val snapMs = ArrayList<Float>(); val listStmt = ArrayList<Float>()
            val pages = session.state.pages
            for (trial in 1..TRIALS) {
                val page = pages[(pages.size * trial / (TRIALS + 1)).coerceIn(0, pages.lastIndex)]
                writes.reset()
                val t0 = TimeSource.Monotonic.markNow()
                session.apply(Operation.AddStroke(page.id, maker.stroke(pages.indexOf(page), 90_000 + trial)))
                session.flush()
                logMs += t0.elapsedNow().inWholeMicroseconds / 1000f
                logBytes += writes.bytes.toFloat()
                writes.reset()
                val t1 = TimeSource.Monotonic.markNow()
                session.snapshotNow()
                session.flush()
                snapMs += t1.elapsedNow().inWholeMicroseconds / 1000f
                snapBytes += writes.bytes.toFloat()
                listStmt += writes.statements.toFloat()
            }
            report.add(section, "One stroke: append to the log", "${f(median(logMs))} ms, ${mb(median(logBytes).toLong())} handed to SQLite")
            report.add(section, "One stroke: snapshot after it (median of $TRIALS)", "${f(median(snapMs))} ms, ${mb(median(snapBytes).toLong())} handed to SQLite, ${median(listStmt).toInt()} statements (no cover picture: the app adds one)")
            // Close = the final snapshot after one more edit.
            session.apply(Operation.AddStroke(pages.last().id, maker.stroke(1, 95_000)))
            timed({ session.close() }) { report.add(section, "Close with one pending edit (final snapshot, no cover)", "${f(it)} ms") }
            scope.cancel()
        } finally {
            // The scratch database is left in place for the file-size figures only until the next run.
            host.deleteFile(path)
        }
    }

    /** The library: [count] notebooks of 10 pages and 100 strokes each; time to list them and to read each one's due count. */
    suspend fun library(host: PerfHost, report: PerfReport, count: Int = 100) = withContext(Dispatchers.Default) {
        val section = "Library ($count notebooks)"
        val path = host.workDir + "/bench-library.db"
        host.deleteFile(path)
        val store = host.openBenchStore(path) { it }
        try {
            val maker = StrokeMaker(PerfShape.Small)
            var clock = 1_800_000_000_000L
            timed({
                for (n in 0 until count) {
                    val id = store.createNotebook("PERF-Library ${n + 1}", pageCount = 10)
                    val pages = store.load(id).state.pages
                    val dirty = HashMap<String, List<app.anotelly.core.model.Stroke>>()
                    var seq = 0L
                    for ((pi, page) in pages.withIndex()) {
                        val strokes = (0 until 100).map { maker.stroke(n * 10 + pi, it) }
                        seq = store.append(id, strokes.map { Operation.AddStroke(page.id, it) }, clock++)
                        dirty[page.id] = strokes
                    }
                    val meta = store.load(id).state.meta
                    store.writeSnapshot(id, seq, app.anotelly.core.storage.SnapshotData(meta, pages, dirty, emptySet()))
                }
            }) { report.add(section, "Made in", "${f(it / 1000f)} s") }
            timed({ store.notebooks() }) { report.add(section, "List the notebooks (names, page counts)", "${f(it)} ms") }
            val ids = store.notebooks().map { it.id }
            val per = ArrayList<Float>()
            timed({ for (id in ids) timed({ store.dueCount(id, clock) }) { per += it } }) { report.add(section, "Due count for all of them, first time (reads each manifest, no pages)", "${f(it)} ms in total") }
            report.add(section, "Due count per notebook (median / max)", "${f(median(per))} / ${f(per.maxOrNull() ?: 0f)} ms")
            val again = ArrayList<Float>()
            for (id in ids) timed({ store.dueCount(id, clock) }) { again += it }
            report.add(section, "Due count a second time (cached dates)", "${f(median(again))} ms per notebook")
            // A new process: nothing in memory, only what is kept next to the listing.
            val restarted = host.openBenchStore(path) { it }
            val kept = ArrayList<Float>()
            timed({ for (id in ids) timed({ restarted.dueCount(id, clock) }) { kept += it } }) { report.add(section, "Due count after a restart (counts kept next to the listing)", "${f(it)} ms in total, ${f(median(kept))} ms per notebook") }
            val fresh = host.openBenchStore(path) { it }
            timed({ fresh.dueCounts(ids, clock) }) { report.add(section, "Due counts for all, one call, after a restart", "${f(it)} ms in total") }
        } finally {
            host.deleteFile(path)
        }
    }
}
