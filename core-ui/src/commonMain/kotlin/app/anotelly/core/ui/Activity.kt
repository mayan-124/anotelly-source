package app.anotelly.core.ui

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** What happened on one local day (docs/features/study-flow.md): counts only, never what was written. */
data class ActivityDay(val day: Long, val edits: Int = 0, val reviews: Int = 0, val focusMin: Int = 0) {
    val active: Boolean get() = edits > 0 || reviews > 0 || focusMin > 0
}

/** The days with activity, oldest first, one entry per day. */
data class ActivityLog(val days: List<ActivityDay> = emptyList()) {
    private val byDay = days.associateBy { it.day }

    fun on(day: Long): ActivityDay = byDay[day] ?: ActivityDay(day)

    fun add(day: Long, edits: Int = 0, reviews: Int = 0, focusMin: Int = 0): ActivityLog {
        if (edits <= 0 && reviews <= 0 && focusMin <= 0) return this
        val old = on(day)
        val next = ActivityDay(day, plus(old.edits, edits), plus(old.reviews, reviews), plus(old.focusMin, focusMin))
        return ActivityLog((days.filter { it.day != day } + next).sortedBy { it.day }.takeLast(MAX_DAYS))
    }

    private fun plus(a: Int, b: Int) = (a.toLong() + b.coerceAtLeast(0)).coerceAtMost(MAX_COUNT.toLong()).toInt()

    /** Days in a row up to [today]. Today without activity yet does not break the streak; it just is not counted. */
    fun streak(today: Long): Int {
        var d = if (on(today).active) today else today - 1
        var n = 0
        while (on(d).active) { n++; d-- }
        return n
    }

    /** The longest run of days in the log. */
    fun best(): Int {
        var best = 0
        var run = 0
        var last = Long.MIN_VALUE
        for (d in days) {
            if (!d.active) continue
            run = if (d.day == last + 1) run + 1 else 1
            last = d.day
            best = maxOf(best, run)
        }
        return best
    }

    /** The [count] days ending with [today], oldest first. */
    fun window(today: Long, count: Int): List<ActivityDay> = (count - 1 downTo 0).map { on(today - it) }

    fun encode(): String = days.joinToString(";") { "${it.day},${it.edits},${it.reviews},${it.focusMin}" }

    companion object {
        const val MAX_DAYS = 400
        private const val MAX_COUNT = 1_000_000

        /** Skips entries it cannot read, so one bad entry does not lose the streak. */
        fun decode(text: String?): ActivityLog {
            val out = LinkedHashMap<Long, ActivityDay>()
            for (entry in text.orEmpty().split(';')) {
                val p = entry.split(',')
                if (p.size != 4) continue
                val day = p[0].toLongOrNull() ?: continue
                val n = p.drop(1).map { it.toIntOrNull()?.takeIf { v -> v in 0..MAX_COUNT } ?: -1 }
                if (n.any { it < 0 }) continue
                out[day] = ActivityDay(day, n[0], n[1], n[2])
            }
            return ActivityLog(out.values.sortedBy { it.day }.takeLast(MAX_DAYS))
        }
    }
}

/** The activity log of this device, kept in its settings table. */
@Stable
class ActivityState(private val app: AppState) {
    var log by mutableStateOf(ActivityLog())
        private set

    /** Today's day number. */
    val today: Long get() = localDay(app.clock())

    internal fun loadFrom(text: String?) { log = ActivityLog.decode(text) }

    private fun change(next: ActivityLog) {
        if (next == log) return
        log = next
        app.settings.saveActivity(next.encode())
    }

    fun edited(steps: Int) = change(log.add(today, edits = steps))
    fun reviewed(cards: Int = 1) = change(log.add(today, reviews = cards))
    fun focused(minutes: Int) = change(log.add(today, focusMin = minutes))
    fun reset() = change(ActivityLog())

    internal companion object { const val KEY = "study.activity.v1" }
}
