package app.anotelly.core.model

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlin.math.ceil

/** A notebook to learn for an exam. Pages [from] to [to], counted from 1; 0 means to the end. */
@Serializable data class ExamBook(val id: String, val from: Int = 1, val to: Int = 0)

/** [day] is the exam's day as days since 1970. [marks] holds the pages already done: key to the day it was done. */
@Serializable data class Exam(
    val id: String, val name: String, val day: Long, val books: List<ExamBook> = emptyList(),
    /** Minutes for reading one page, and the share of that for the second look before the exam (0: no second look). */
    val perPage: Float = 3f, val again: Float = 0.4f, val marks: Map<String, Long> = emptyMap(),
)

/** [minutes] are for Monday to Sunday; [remindAt] is the minute of the day, or null. */
@Serializable data class StudyPlan(val exams: List<Exam> = emptyList(), val minutes: List<Int> = listOf(45, 45, 45, 45, 45, 60, 60), val remindAt: Int? = null) {
    fun encode(): String = json.encodeToString(serializer(), this)
    fun exam(id: String) = exams.firstOrNull { it.id == id }
    fun with(e: Exam) = copy(exams = (exams.filter { it.id != e.id } + e).sortedBy { it.day })
    companion object {
        private val json = Json { ignoreUnknownKeys = true }
        fun decode(text: String?): StudyPlan = text?.let { runCatching { json.decodeFromString(serializer(), it) }.getOrNull() }?.let { p ->
            p.copy(minutes = List(7) { (p.minutes.getOrNull(it) ?: 0).coerceIn(0, 720) }, exams = p.exams.map { it.copy(perPage = it.perPage.coerceIn(.25f, 60f), again = it.again.coerceIn(0f, 1f)) })
        } ?: StudyPlan()
        /** Monday is 0. */
        fun weekday(day: Long): Int = (day + 3).mod(7L).toInt()
    }
}

/** Something to do on one day: some pages of one notebook, read or looked at [again]. */
data class StudyTask(val exam: String, val book: String, val again: Boolean, val pages: List<Pair<Int, String>>, val minutes: Float, val done: Boolean) {
    val keys: List<String> get() = pages.map { key(book, it.second, again) }
    /** "3-7, 9" */
    val range: String get() {
        val out = ArrayList<IntArray>()
        for ((n, _) in pages) if (out.isNotEmpty() && out.last()[1] == n - 1) out.last()[1] = n else out += intArrayOf(n, n)
        return out.joinToString(", ") { if (it[0] == it[1]) "${it[0]}" else "${it[0]}-${it[1]}" }
    }
    companion object { fun key(book: String, page: String, again: Boolean) = (if (again) "2/" else "1/") + book + "/" + page }
}
data class StudyDay(val day: Long, val tasks: List<StudyTask>) { val minutes: Float get() = tasks.sumOf { it.minutes.toDouble() }.toFloat() }
/** [short]: minutes that do not fit before the exam, by exam. */
data class StudySchedule(val days: List<StudyDay>, val short: Map<String, Float>) { fun on(day: Long) = days.firstOrNull { it.day == day }?.tasks.orEmpty() }

/** Spreads the pages over the days that are left (docs/features/study-plan.md). */
object StudyPlanner {
    private class Item(val book: String, val number: Int, val page: String, val again: Boolean, val minutes: Float) { val key get() = StudyTask.key(book, page, again) }

    /**
     * [pages] gives a notebook's page ids in order. What was done today still counts as today's work, so the list does not fill up again
     * as it is ticked off; what was missed on earlier days is shared out over the days to come.
     */
    fun schedule(plan: StudyPlan, today: Long, pages: (String) -> List<String>): StudySchedule {
        class Work(val exam: Exam, val queue: ArrayDeque<Item>, val doneToday: Set<String>) { var left = queue.sumOf { it.minutes.toDouble() }.toFloat() }
        fun room(day: Long) = plan.minutes[StudyPlan.weekday(day)].toFloat()
        val work = plan.exams.filter { it.day > today }.sortedBy { it.day }.map { e ->
            val all = e.books.flatMap { b -> pages(b.id).withIndex().filter { (i, _) -> i + 1 >= b.from && (b.to <= 0 || i + 1 <= b.to) }.map { (i, p) -> Triple(b.id, i + 1, p) } }
            val queue = ArrayDeque<Item>()
            for (again in listOf(false, true)) if (!again || e.again > 0f) for ((b, n, p) in all) {
                val done = e.marks[StudyTask.key(b, p, again)]
                if (done == null || done == today) queue += Item(b, n, p, again, e.perPage * if (again) e.again else 1f)
            }
            Work(e, queue, e.marks.filterValues { it == today }.keys)
        }
        val days = ArrayList<StudyDay>()
        val last = work.maxOfOrNull { it.exam.day } ?: return StudySchedule(emptyList(), emptyMap())
        for (day in today until minOf(last, today + 730)) {
            var free = room(day)
            val got = ArrayList<Pair<Work, List<Item>>>()
            if (free > 0) for (w in work) {
                if (day >= w.exam.day || w.queue.isEmpty() || free <= 0.01f) continue
                // An even share of what is left over the days that are left, more on days with more time.
                val ahead = (day until w.exam.day).sumOf { room(it).toDouble() }.toFloat()
                val share = minOf(free, w.left * room(day) / ahead)
                val take = ArrayList<Item>(); var used = 0f
                while (w.queue.isNotEmpty() && (used + w.queue.first().minutes / 2 <= share || take.isEmpty() && used == 0f && free >= w.queue.first().minutes / 2) && (used + w.queue.first().minutes <= free + .01f || take.isEmpty())) { val i = w.queue.removeFirst(); take += i; used += i.minutes }
                w.left -= used; free -= used
                if (take.isNotEmpty()) got += w to take
            }
            val tasks = got.flatMap { (w, items) -> items.groupBy { Triple(it.book, it.again, day == today && it.key in w.doneToday) }.map { (k, l) -> StudyTask(w.exam.id, k.first, k.second, l.map { it.number to it.page }, l.sumOf { it.minutes.toDouble() }.toFloat(), k.third) } }
            if (tasks.isNotEmpty()) days += StudyDay(day, tasks)
        }
        return StudySchedule(days, work.filter { it.queue.isNotEmpty() }.associate { w -> w.exam.id to w.queue.sumOf { it.minutes.toDouble() }.toFloat() })
    }

    /** Share of the exam's pages that are done, 0 to 1. */
    fun progress(e: Exam, pages: (String) -> List<String>): Float {
        val keys = e.books.flatMap { b -> pages(b.id).withIndex().filter { (i, _) -> i + 1 >= b.from && (b.to <= 0 || i + 1 <= b.to) }.flatMap { (_, p) -> listOf(false, true).filter { !it || e.again > 0f }.map { StudyTask.key(b.id, p, it) } } }
        return if (keys.isEmpty()) 0f else keys.count { it in e.marks }.toFloat() / keys.size
    }

    /** The plan as a calendar file (RFC 5545): one entry a day and one for each exam. [date] writes a day as 20261224. */
    fun calendar(plan: StudyPlan, s: StudySchedule, stamp: String, date: (Long) -> String, title: (String) -> String): String {
        fun safe(t: String) = t.replace("\\", "\\\\").replace(";", "\\;").replace(",", "\\,").replace("\r", "").replace("\n", "\\n")
        val out = StringBuilder()
        fun line(t: String) {
            // Lines hold at most 75 bytes; the rest goes on in the next one after a space.
            var used = 0
            for (ch in codes(t)) { val n = ch.encodeToByteArray().size; if (used + n > 74) { out.append("\r\n "); used = 1 }; out.append(ch); used += n }
            out.append("\r\n")
        }
        line("BEGIN:VCALENDAR"); line("VERSION:2.0"); line("PRODID:-//Anotelly//Study plan//EN")
        fun event(id: String, day: Long, name: String, about: String) { line("BEGIN:VEVENT"); line("UID:$id@anotelly"); line("DTSTAMP:$stamp"); line("DTSTART;VALUE=DATE:" + date(day)); line("DTEND;VALUE=DATE:" + date(day + 1)); line("SUMMARY:" + safe(name)); if (about.isNotEmpty()) line("DESCRIPTION:" + safe(about)); line("TRANSP:TRANSPARENT"); line("END:VEVENT") }
        for (e in plan.exams) event("exam-" + e.id, e.day, e.name, "")
        for (d in s.days) event("day-" + d.day, d.day, "Study " + ceil(d.minutes).toInt() + " min", d.tasks.joinToString("\n") { t -> (plan.exam(t.exam)?.name ?: "") + ": " + title(t.book) + ", " + (if (t.again) "second look at pages " else "pages ") + t.range })
        line("END:VCALENDAR")
        return out.toString()
    }
    private fun codes(t: String): List<String> { val o = ArrayList<String>(); var i = 0; while (i < t.length) { val n = if (t[i].isHighSurrogate() && i + 1 < t.length) 2 else 1; o += t.substring(i, i + n); i += n }; return o }
}
