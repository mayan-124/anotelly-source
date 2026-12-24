package app.anotelly.core.perf

import app.anotelly.core.ui.AppState

/**
 * The command list both platforms understand (Windows: the `ANOTELLY_PERF` variable, Android: the
 * `app.anotelly.android.PERF` broadcast). Commands, comma separated:
 *
 * - `clean`: delete every `PERF-` notebook and its files
 * - `gen:<shape>`: generate into the app's own library
 * - `measure:<shape>` or `measure:<shape>:<steps>`: open, scroll, zoom, edit, pages grid, close, open again
 *   (steps: scroll, zoom, edit, pages, open2, joined with `+`)
 * - `search:<shape>`, `export:<shape>`: the slow ones, run on their own
 * - `store:<shape>`, `library`: headless store measurements on a scratch database
 * - `open:<shape>`, `goto:<page>`, `close`: leave a notebook open on a page, for scripted pen strokes
 * - `baseline`: the standard set
 */
object PerfScript {
    val BASELINE: List<String> = PerfShape.entries.map { "store:${it.key}" } + "library" +
        PerfShape.entries.map { "measure:${it.key}" } + listOf("search:huge", "search:pdf", "export:huge", "clean")

    /** The standard run as groups for the scripts: each group is a fresh app process (`;` separates them). */
    const val BASELINE_GROUPS = "store:small,store:dense,store:large,store:huge,store:textured,store:pictures,store:pdf,store:old,library;" +
        "gen:small;measure:small;clean;gen:dense;measure:dense;clean;gen:large;measure:large;clean;gen:huge;measure:huge;search:huge;export:huge;clean;" +
        "gen:textured;measure:textured;clean;gen:pictures;measure:pictures;clean;gen:pdf;measure:pdf;search:pdf;clean;gen:old;measure:old;clean"

    suspend fun run(app: AppState, host: PerfHost, report: PerfReport, frame: suspend () -> Long, commands: List<String>) {
        val suite = PerfSuite(app, host, report, frame)
        for (c in commands.flatMap { if (it == "baseline") BASELINE else listOf(it) }) {
            host.log("== $c")
            host.status("running $c")
            try {
                val parts = c.split(':')
                val shape = parts.getOrNull(1)?.let { PerfShape.fromKey(it) }
                when (parts[0]) {
                    "clean" -> suite.clean()
                    "gen" -> suite.generate(shape!!)
                    "measure" -> suite.measure(shape!!, parts.getOrNull(2)?.split('+')?.toSet() ?: PerfSuite.ALL_STEPS)
                    "search" -> suite.search(shape!!)
                    "export" -> suite.export(shape!!)
                    "store" -> StoreBench.run(host, shape!!, report)
                    "library" -> StoreBench.library(host, report)
                    "open" -> suite.leaveOpen(shape!!)
                    "goto" -> suite.goto(parts[1].toInt())
                    "close" -> suite.closeNow()
                    else -> report.add("Script", c, "unknown command")
                }
            } catch (t: Throwable) {
                report.add("Script", c, "FAILED: ${t::class.simpleName}: ${t.message}")
                host.log("FAILED $c: $t")
            }
            host.saveReport(report.toText())
        }
        host.status("done")
    }
}
