package app.anotelly.core.perf

import app.anotelly.core.ui.InkCulling
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.withFrameNanos
import app.anotelly.core.model.Stroke
import app.anotelly.core.ui.AppState
import app.anotelly.core.model.Rect as ModelRect
import app.anotelly.core.ui.EditorState
import app.anotelly.core.ui.EraserMode
import app.anotelly.core.ui.Screen
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.max
import kotlin.math.pow
import kotlin.time.TimeSource

/**
 * Runs measurement jobs inside the app's own composition, so they get the real frame clock on the
 * UI thread. The platform shows [Host] once and posts jobs with [post]. Debug builds and the
 * Windows developer run only.
 */
object PerfBridge {
    private val jobs = Channel<suspend (frame: suspend () -> Long) -> Unit>(Channel.UNLIMITED)

    @Composable
    fun Host() {
        LaunchedEffect(Unit) {
            for (job in jobs) {
                try {
                    job { withFrameNanos { it } }
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    println("PERF job failed: $e")
                }
            }
        }
    }

    fun post(job: suspend (frame: suspend () -> Long) -> Unit) { jobs.trySend(job) }
}

/**
 * The measurements that need the real app: open, scroll, zoom, edit, close, pages grid, search and
 * export. Everything is scripted (no input device) and uses the app's own open path, viewport and
 * editor, so the figures include what a user's gesture would trigger. Pen input code is not used:
 * strokes are added through [EditorState.addStroke], the call the pen's finished stroke ends in.
 */
class PerfSuite(
    private val app: AppState,
    private val host: PerfHost,
    val report: PerfReport,
    private val frame: suspend () -> Long,
) {
    /**
     * What counts as one frame for the "slow frame" share: the display's period, but never shorter
     * than a 60 Hz frame (a 180 Hz screen that the app does not drive at 180 Hz would call every
     * frame slow). A frame is slow when it takes more than 1.5 of these.
     */
    private val periodMs = maxOf(1000f / host.refreshHz.coerceAtLeast(30f), 1000f / 60f)

    /** Writes [shape] into the app's own store (unless it is there already) and refreshes the library. */
    suspend fun generate(shape: PerfShape): Boolean {
        val id = PerfGenerator.idFor(shape)
        val have = app.onStore { summary(id) != null }
        if (have) { host.log("${shape.label}: already generated"); return false }
        host.log("${shape.label}: generating")
        val made = app.onStore { PerfGenerator.generate(this, shape, host) { p -> host.log("  ${shape.label} $p") } }
        host.log("${shape.label}: generated in ${made.millis} ms")
        report.add("Generator", shape.label, "${made.millis / 1000f} s on this device, ${made.strokes} strokes, ${made.logEntries} log entries")
        app.library.refresh()
        return true
    }

    /** Deletes every `PERF-` notebook and its files. */
    suspend fun clean(): Int {
        closeIfOpen()
        val n = app.onStore { PerfGenerator.deleteAll(this, host) }
        app.library.refresh()
        host.log("deleted $n test notebooks")
        return n
    }

    /** Opens [shape] and leaves it open (for pen strokes sent from outside, which are not part of this suite). */
    suspend fun leaveOpen(shape: PerfShape) {
        generate(shape)
        closeIfOpen()
        if (open(shape, shape.label, "Open (left open)")) { frame(); frame() }
    }

    /** Scrolls the open notebook so page [index] (0-based) starts at the top. */
    suspend fun goto(index: Int) {
        val vp = app.editor?.viewport ?: return
        vp.fitWidth(animated = false)
        vp.scrollToPage(index)
        frame(); frame()
    }

    suspend fun closeNow() = closeIfOpen()

    private suspend fun closeIfOpen() {
        if (app.editor != null) { app.closeNotebook(); waitUntil(60_000) { app.editor == null } }
        delay(300)
    }

    private suspend fun waitUntil(limitMs: Long, cond: () -> Boolean): Boolean {
        val t = TimeSource.Monotonic.markNow()
        while (!cond()) {
            if (t.elapsedNow().inWholeMilliseconds > limitMs) return false
            delay(2)
        }
        return true
    }

    private fun ms(t: TimeSource.Monotonic.ValueTimeMark) = t.elapsedNow().inWholeMicroseconds / 1000f

    /** Everything on [shape] that is measured on the screen. Generates it first when missing. */
    suspend fun measure(shape: PerfShape, steps: Set<String> = ALL_STEPS) {
        generate(shape)
        val section = shape.label
        closeIfOpen()
        val baseline = host.memory(true)
        report.add(section, "Memory before opening", baseline.line())

        // ---- Open, twice: the first is the one that matters, the second shows what is cached ----
        if (!open(shape, section, "Open #1")) return
        val editor = app.editor ?: return
        val pages = editor.pages.size
        val afterOpen = host.memory(true)
        report.add(section, "Memory after open", afterOpen.line() + " (heap +${f(afterOpen.heapMb - baseline.heapMb)} MB)")
        report.add(section, "Notebook as loaded", "$pages pages, ${editor.state.strokeCount} strokes in memory, ${editor.state.unloadedPages.size} pages not read in yet")

        if ("scroll" in steps) {
            val series = Series(periodMs)
            val strokes = ArrayList<Float>()
            framesWaiting = 0
            host.startFrameMetrics()
            scroll(editor, series, strokes, pagesToCross = minOf(50, pages - 1).coerceAtLeast(1))
            val pipeline = host.stopFrameMetrics()
            report.add(section, "Scroll through ${minOf(50, pages - 1).coerceAtLeast(1)} pages, ${SCROLL_VIEWS_PER_S} screens per second (frame interval)", series.summary().line())
            pipeline?.let { report.add(section, "Scroll: full frame time from the system (FrameMetrics)", Series(periodMs).also { s -> it.forEach(s::add) }.summary().line()) }
            host.frameStages()?.let { report.add(section, "Scroll: where the frame time goes (median / p95 ms per stage)", it) }
            report.add(section, "Strokes on screen per frame while scrolling, after culling (median / max)", "${median(strokes).toInt()} / ${(strokes.maxOrNull() ?: 0f).toInt()}")
            report.add(section, "Scroll: frames drawn while a page on screen was still waiting for its ink", "$framesWaiting of ${strokes.size}")
            editor.session.pageMemory().let { report.add(section, "Pages in memory after scrolling", "${it.loadedPages} of ${editor.pages.size} (strokes ${mb(it.loadedStrokeBytes)}), read on the spot: ${it.onTheSpotLoads}") }
            // Walk the whole notebook so every page has been drawn once, then read the memory again.
            walkAll(editor)
            report.add(section, "Memory after walking every page", host.memory(true).line())
        }
        if ("still" in steps) {
            // The view does not move. First only the frame clock runs (what the script and Compose cost with nothing to draw),
            // then every frame also asks for a redraw of the unchanged view (the fixed cost of drawing it).
            val vp = editor.viewport
            vp.fitWidth(animated = false)
            vp.scrollToPage(pageWithInk(editor, pages / 3))
            frame(); frame(); frame()
            for ((label, redraw) in listOf("frame clock only" to false, "redraw of the unchanged view" to true)) {
                val series = Series(periodMs)
                host.startFrameMetrics()
                var prev = frame()
                repeat(300) {
                    if (redraw) editor.requestRedraw()
                    val now = frame()
                    series.add((now - prev) / 1e6f)
                    prev = now
                }
                val pipeline = host.stopFrameMetrics()
                report.add(section, "Still view, $label (frame interval)", series.summary().line())
                pipeline?.let { report.add(section, "Still view, $label: full frame time from the system (FrameMetrics)", Series(periodMs).also { s -> it.forEach(s::add) }.summary().line()) }
                host.frameStages()?.let { report.add(section, "Still view, $label: where the frame time goes (median / p95 ms per stage)", it) }
            }
        }
        if ("zoom" in steps) {
            val series = Series(periodMs)
            host.startFrameMetrics()
            val reached = zoom(editor, series, pageIndex = pageWithInk(editor, pages / 3))
            val pipeline = host.stopFrameMetrics()
            report.add(section, "Zoom 100 % to ${reached} % and back (frame interval)", series.summary().line())
            pipeline?.let { report.add(section, "Zoom: full frame time from the system (FrameMetrics)", Series(periodMs).also { s -> it.forEach(s::add) }.summary().line()) }
            host.frameStages()?.let { report.add(section, "Zoom: where the frame time goes (median / p95 ms per stage)", it) }
        }
        if ("edit" in steps) {
            edits(editor, section, "page 1", 0)
            if (pages > 1) edits(editor, section, "page ${(pages * 9 / 10).coerceAtLeast(2)} (of $pages)", pages * 9 / 10)
        }
        if ("pages" in steps) pagesGrid(editor, section)

        // ---- Close: the time to the final snapshot with one edit still pending ----
        val maker = StrokeMaker(shape)
        editor.addStroke(editor.pages.last().id, maker.stroke(1, 99_000))
        val c = TimeSource.Monotonic.markNow()
        editor.session.close()
        val closeMs = ms(c)
        report.add(section, "Close (final snapshot, cover picture, writes finished)", "${f(closeMs)} ms")
        app.closeNotebook()
        waitUntil(30_000) { app.editor == null }
        delay(400)
        if ("open2" in steps) {
            if (open(shape, section, "Open #2 (everything cached by the system)")) { delay(500); app.closeNotebook(); waitUntil(30_000) { app.editor == null } ; delay(400) }
        }
        val sizes = app.onStore { notebookSizes(PerfGenerator.idFor(shape)) }
        report.add(section, "On disk", "log ${mb(sizes.logBytes)} (${sizes.logEntries} entries), stroke data ${mb(sizes.strokeBytes)}, pictures ${mb(sizes.assetBytes)}, manifest ${mb(sizes.manifestBytes)}")
        host.log("${shape.label}: measured")
    }

    private suspend fun open(shape: PerfShape, section: String, label: String): Boolean {
        val id = PerfGenerator.idFor(shape)
        val t = TimeSource.Monotonic.markNow()
        app.openNotebook(id)
        val ok = waitUntil(240_000) { app.screen is Screen.Notebook && !app.busy && app.editor != null }
        if (!ok) { report.add(section, label, "FAILED: did not open within 240 s (${app.message ?: "no message"})"); return false }
        val loaded = ms(t)
        frame(); val first = ms(t)
        frame(); frame(); val third = ms(t)
        report.add(section, "$label: shown (all pages decoded)", "${f(loaded)} ms")
        report.add(section, "$label: first frame after that / third frame", "${f(first)} / ${f(third)} ms")
        return true
    }

    /** A page near [near] that has ink, so scrolling and zooming have something to draw. */
    private fun pageWithInk(editor: EditorState, near: Int): Int {
        val pages = editor.pages
        for (d in 0 until pages.size) {
            for (i in listOf(near + d, near - d)) if (i in pages.indices && editor.strokes(pages[i].id).isNotEmpty()) return i
        }
        return near.coerceIn(0, pages.lastIndex)
    }

    /** Frames in which a page on screen was still waiting to be read in (drawn without its ink). */
    private var framesWaiting = 0

    private fun strokesInView(editor: EditorState): Int {
        var waiting = false
        val vp = editor.viewport
        val layout = vp.layout
        var n = 0
        for (i in vp.rowsToDraw()) {
            val top = vp.pageOriginY(i)
            if (top > vp.viewHeight) break
            if (top + layout.heights[i] * vp.scale < 0f) continue
            if (editor.state.isLoaded(layout.ids[i])) {
                // Strokes the renderer is handed after culling: those whose bounds touch the screen.
                n += InkCulling.count(editor.state.strokes(layout.ids[i]), InkCulling.onScreen(vp.pageOriginX(i), top, vp.scale, vp.viewWidth, vp.viewHeight))
            } else waiting = true
        }
        if (waiting) framesWaiting++
        return n
    }

    /** A steady scroll down through [pagesToCross] pages (back and forth until enough frames are seen). */
    private suspend fun scroll(editor: EditorState, series: Series, strokes: MutableList<Float>, pagesToCross: Int) {
        val vp = editor.viewport
        vp.fitWidth(animated = false)
        var passes = 0
        var down = true
        var from = 0
        while (series.size < MIN_FRAMES && passes < 6) {
            val last = editor.pages.lastIndex
            val to = if (down) minOf(from + pagesToCross, last) else maxOf(from - pagesToCross, 0)
            vp.scrollToPage(from)
            frame(); frame()
            var prev = frame()
            while (if (down) vp.currentPage < to else vp.currentPage > to) {
                val now = frame()
                val dt = (now - prev) / 1e9f
                series.add(dt * 1000f)
                strokes += strokesInView(editor).toFloat()
                prev = now
                vp.pan(0f, (if (down) -1f else 1f) * vp.viewHeight * SCROLL_VIEWS_PER_S * dt)
                if (series.size > 4000) return
            }
            from = to
            down = !down
            passes++
            if (pagesToCross >= last) { from = if (down) 0 else last }
        }
    }

    /** Shows every page once (a jump of several pages per frame) so caches fill like after a long read. */
    private suspend fun walkAll(editor: EditorState) {
        val vp = editor.viewport
        val step = max(1, editor.pages.size / 200)
        var i = 0
        while (i < editor.pages.size) { vp.scrollToPage(i); frame(); i += step }
        vp.scrollToPage(0); frame()
    }

    private suspend fun zoom(editor: EditorState, series: Series, pageIndex: Int): Int {
        val vp = editor.viewport
        vp.fitWidth(animated = false)
        vp.scrollToPage(pageIndex)
        frame(); frame()
        val base = vp.scale
        val cx = vp.viewWidth / 2f
        val cy = vp.viewHeight / 2f
        var best = 1f
        for (direction in listOf(1f, -1f)) {
            var prev = frame()
            var t = 0f
            while (t < ZOOM_SECONDS) {
                val now = frame()
                val dt = (now - prev) / 1e9f
                series.add(dt * 1000f)
                prev = now
                t += dt
                vp.zoomBy(ZOOM_TO.pow(direction * dt / ZOOM_SECONDS), cx, cy)
                best = max(best, vp.scale / base)
            }
        }
        vp.fitWidth(animated = false)
        return (best * 100f).toInt()
    }

    /**
     * UI-thread cost of one stroke, one undo, one redo and one erase on the page at [index], and the
     * frame after the stroke: the median of [EDIT_TRIALS] trials after two warm-up rounds (the first
     * calls pay for the JIT, which a user who has been writing for a minute does not).
     */
    private suspend fun edits(editor: EditorState, section: String, label: String, index: Int) {
        val shape = PerfShape.entries.firstOrNull { PerfGenerator.idFor(it) == editor.notebookId } ?: PerfShape.Small
        val maker = StrokeMaker(shape)
        val pi = pageWithInk(editor, index.coerceIn(0, editor.pages.lastIndex))
        val vp = editor.viewport
        vp.fitWidth(animated = false)
        val scrolled = TimeSource.Monotonic.markNow()
        vp.scrollToPage(pi)
        frame(); frame(); frame()
        val ready = waitUntil(20_000) { editor.state.isLoaded(editor.pages[pi].id) }
        report.add(section, "Page ${pi + 1} (of ${editor.pages.size}) in memory after scrolling to it", if (ready) "${f(ms(scrolled))} ms" else "NOT within 20 s")
        val page = editor.pages[pi]
        val before = editor.strokes(page.id).size
        val add = ArrayList<Float>(); val after = ArrayList<Float>(); val undo = ArrayList<Float>(); val redo = ArrayList<Float>(); val erase = ArrayList<Float>()
        for (trial in -2 until EDIT_TRIALS) {
            val record = trial >= 0
            val mark = TimeSource.Monotonic.markNow()
            editor.addStroke(page.id, maker.stroke(pi, 80_000 + trial + 2))
            if (record) add += ms(mark)
            val m2 = TimeSource.Monotonic.markNow()
            frame()
            if (record) after += ms(m2)
            val m3 = TimeSource.Monotonic.markNow()
            editor.undo()
            if (record) undo += ms(m3)
            frame()
            val m4 = TimeSource.Monotonic.markNow()
            editor.redo()
            if (record) redo += ms(m4)
            frame()
            // Erase an old stroke along its first segment, then undo it so the page keeps its ink.
            val victim = editor.strokes(page.id).firstOrNull()
            if (victim != null && victim.points.size > 1) {
                val m5 = TimeSource.Monotonic.markNow()
                editor.beginErase()
                editor.eraseAlong(page.id, victim.points.x(0), victim.points.y(0), victim.points.x(1), victim.points.y(1), 1.5f, EraserMode.Stroke)
                editor.endErase()
                if (record) erase += ms(m5)
                frame()
                editor.undo()
                frame()
            }
        }
        val parts = buildString {
            append("stroke ${f(median(add))} ms (frame after it ${f(median(after))} ms)")
            append(", erase ${if (erase.isEmpty()) "n/a (no ink)" else f(median(erase)) + " ms"}")
            append(", undo ${f(median(undo))} ms, redo ${f(median(redo))} ms (median of $EDIT_TRIALS)")
        }
        report.add(section, "UI-thread time on $label with $before strokes on the page", parts)
    }

    private suspend fun pagesGrid(editor: EditorState, section: String) {
        val n = editor.pages.size
        val t = TimeSource.Monotonic.markNow()
        editor.pagesOpen = true
        frame(); val one = ms(t)
        frame(); frame(); val three = ms(t)
        val series = Series(periodMs)
        var prev = frame()
        repeat(60) { val now = frame(); series.add((now - prev) / 1e6f); prev = now }
        report.add(section, "Pages grid of $n pages: first frame / third frame after opening", "${f(one)} / ${f(three)} ms")
        report.add(section, "Pages grid: 60 frames after opening, nothing moving", series.summary().line())
        editor.pagesOpen = false
        frame()
    }

    /** In-notebook search: how long it takes and how far it gets within [limitMs]. */
    suspend fun search(shape: PerfShape, limitMs: Long = 180_000) {
        val section = shape.label
        generate(shape)
        closeIfOpen()
        if (!open(shape, section, "Open for search")) return
        val editor = app.editor ?: return
        val query = if (shape.pdfPages > 0) PerfPdf.NEEDLE else "perf"
        val s = editor.pdfSearch
        s.query = query
        val t = TimeSource.Monotonic.markNow()
        s.search()
        val done = waitUntil(limitMs) { !s.running }
        val note = if (shape.pdfPages > 0) "PDF text plus handwriting" else "handwriting recognition on dummy strokes (no real words; this is the cost of reading every page)"
        report.add(section, "Search for \"$query\" ($note)", (if (done) "finished" else "stopped after ${limitMs / 1000} s") +
            " in ${f(ms(t))} ms; pages ${s.pagesDone}/${s.pagesTotal}; ${s.hits.size} hits; ${s.error ?: "no error"}")
        s.clear()
        app.closeNotebook()
        waitUntil(30_000) { app.editor == null }
        delay(400)
    }

    /** Export to a scratch file, with the peak memory seen while it ran. */
    suspend fun export(shape: PerfShape, formats: List<String> = listOf("pdf", "png")) {
        val section = shape.label
        generate(shape)
        closeIfOpen()
        val id = PerfGenerator.idFor(shape)
        for (format in formats) {
            host.memory(true)
            var peak = 0f
            val scope = CoroutineScope(Dispatchers.Default)
            val sampler = scope.launch {
                while (true) { val m = host.memory(false); peak = max(peak, m.rssMb ?: m.heapMb); delay(50) }
            }
            var lastPage = 0
            val t = TimeSource.Monotonic.markNow()
            val outcome = withContext(Dispatchers.Default) {
                try { host.export(id, format) { lastPage = it } } catch (e: Throwable) { ExportOutcome(0, lastPage, "${e::class.simpleName}: ${e.message}") }
            }
            val took = ms(t)
            sampler.cancel()
            when {
                outcome == null -> report.add(section, "Export ${format.uppercase()}", "not measured: this platform has no scripted export")
                outcome.failure != null -> report.add(section, "Export ${format.uppercase()}", "FAILED after ${f(took / 1000f)} s at page $lastPage of ${shape.pages}: ${outcome.failure}; peak memory ${f(peak)} MB")
                else -> report.add(section, "Export ${format.uppercase()}", "${f(took / 1000f)} s for ${outcome.pages} pages, ${mb(outcome.bytes)} written, peak memory seen ${f(peak)} MB")
            }
        }
    }

    companion object {
        val ALL_STEPS = setOf("scroll", "zoom", "edit", "pages", "open2")
        /** Not in the standard run: the still-view frame cost. */
        val OPTIONAL_STEPS = setOf("still")
        const val SCROLL_VIEWS_PER_S = 2.5f
        private const val ZOOM_SECONDS = 2.0f
        private const val ZOOM_TO = 4f
        private const val MIN_FRAMES = 240
        private const val EDIT_TRIALS = 7
    }
}
