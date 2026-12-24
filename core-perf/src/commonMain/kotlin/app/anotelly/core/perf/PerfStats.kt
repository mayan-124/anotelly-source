package app.anotelly.core.perf

import kotlin.math.max

/** What a series of timings came to, in milliseconds. */
data class Summary(
    val count: Int,
    val median: Float,
    val p95: Float,
    val p99: Float,
    val max: Float,
    /** Share of values above 1.5 display periods (a frame the user could see as a stutter), 0..1. */
    val slowShare: Float,
    /** Share of values above 20 ms (the provisional budget line), 0..1. */
    val over20Share: Float,
) {
    fun line(): String = if (count == 0) "no data" else
        "median ${f(median)} / p95 ${f(p95)} / p99 ${f(p99)} / max ${f(max)} ms; slow ${pct(slowShare)}, over 20 ms ${pct(over20Share)}; $count frames"

    companion object {
        val Empty = Summary(0, 0f, 0f, 0f, 0f, 0f, 0f)
    }
}

/** Frame intervals (or any timings) in ms, summarised with percentiles. */
class Series(private val periodMs: Float) {
    private val values = ArrayList<Float>()
    fun add(ms: Float) { values += ms }
    val size: Int get() = values.size
    fun clear() = values.clear()

    fun summary(): Summary {
        if (values.isEmpty()) return Summary.Empty
        val s = values.sorted()
        fun at(q: Float) = s[((s.size - 1) * q).toInt()]
        val slow = s.count { it > periodMs * 1.5f }
        val over = s.count { it > 20f }
        return Summary(s.size, at(0.5f), at(0.95f), at(0.99f), s.last(), slow / s.size.toFloat(), over / s.size.toFloat())
    }
}

/** Median of a list (0 when empty). */
fun median(values: List<Float>): Float = if (values.isEmpty()) 0f else values.sorted()[(values.size - 1) / 2]

internal fun f(v: Float): String {
    val r = kotlin.math.round(v * 100f) / 100f
    return r.toString()
}

internal fun pct(v: Float): String = "${kotlin.math.round(v * 1000f) / 10f} %"

/** Decimal units (1 MB = 1,000,000 bytes), the same unit the memory figures use. */
fun mb(bytes: Long): String = if (bytes >= 1_000_000L) f(bytes / 1_000_000f) + " MB" else f(bytes / 1_000f) + " KB"

/** One run of measurements: a flat list of (section, measure, value) rows that is written as text and as a table. */
class PerfReport(val device: String, val build: String) {
    class Row(val section: String, val measure: String, val value: String)

    private val rows = ArrayList<Row>()
    val all: List<Row> get() = rows

    fun add(section: String, measure: String, value: String) {
        rows += Row(section, measure, value)
    }

    /** `section | measure | value` lines: easy to read in a log and to parse with a script. */
    fun toText(): String = buildString {
        appendLine("device: $device")
        appendLine("build: $build")
        for (r in rows) appendLine("${r.section} | ${r.measure} | ${r.value}")
    }

    fun toMarkdown(): String = buildString {
        var section = ""
        for (r in rows) {
            if (r.section != section) {
                section = r.section
                appendLine()
                appendLine("**$section**")
                appendLine()
                appendLine("| Measure | Value |")
                appendLine("|---|---|")
            }
            appendLine("| ${r.measure} | ${r.value.replace("|", "/")} |")
        }
    }

    companion object {
        fun peak(a: Float, b: Float) = max(a, b)
    }
}
