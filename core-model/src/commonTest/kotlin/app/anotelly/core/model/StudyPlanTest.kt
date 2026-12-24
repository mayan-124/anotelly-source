package app.anotelly.core.model

import kotlin.math.abs
import kotlin.test.*

class StudyPlanTest {
    private val books = mapOf("bio" to List(30) { "b$it" }, "hist" to List(12) { "h$it" })
    private val monday = 20_451L // 29 December 2025
    private fun exam(id: String, days: Int, vararg b: String) = Exam(id, id, monday + days, b.map { ExamBook(it) }, perPage = 4f, again = .5f)
    private fun run(p: StudyPlan, today: Long = monday) = StudyPlanner.schedule(p, today) { books[it].orEmpty() }
    private fun mark(p: StudyPlan, t: StudyTask, day: Long) = p.with(p.exam(t.exam)!!.let { e -> e.copy(marks = e.marks + t.keys.associateWith { day }) })

    @Test fun weekdays() { assertEquals(0, StudyPlan.weekday(monday)); assertEquals(3, StudyPlan.weekday(0)); assertEquals(6, StudyPlan.weekday(-4)) }

    @Test fun everyPageIsReadOnceThenSeenAgainInsideTheMinutes() {
        val p = StudyPlan(listOf(exam("Biology", 14, "bio")), minutes = listOf(30, 30, 0, 30, 30, 60, 0)); val s = run(p)
        assertTrue(s.short.isEmpty(), "${s.short}")
        val all = s.days.flatMap { it.tasks }; for (again in listOf(false, true)) assertEquals(books.getValue("bio"), all.filter { it.again == again }.flatMap { t -> t.pages.map { it.second } })
        assertTrue(s.days.none { StudyPlan.weekday(it.day) in listOf(2, 6) || it.day >= monday + 14 }, "free days stay free")
        for (d in s.days) assertTrue(d.minutes <= p.minutes[StudyPlan.weekday(d.day)] + 4, "$d")
        val week = s.days.filter { p.minutes[StudyPlan.weekday(it.day)] == 30 }.map { it.minutes }; assertTrue(week.max() <= week.min() * 2 + 4, "$week")
    }

    @Test fun tickingOffDoesNotBringNewWorkToday() {
        var p = StudyPlan(listOf(exam("Biology", 10, "bio"))); val before = run(p).on(monday)
        for (t in before) p = mark(p, t, monday)
        val after = run(p).on(monday); assertEquals(before.flatMap { it.keys }, after.flatMap { it.keys }); assertTrue(after.all { it.done })
        assertTrue(run(p, monday + 1).days.flatMap { it.tasks }.flatMap { it.keys }.none { k -> before.any { k in it.keys } })
    }

    @Test fun aMissedDayIsSharedOut() {
        val p = StudyPlan(listOf(exam("Biology", 10, "bio"))); val a = run(p); val b = run(p, monday + 3)
        assertEquals(a.days.flatMap { d -> d.tasks.flatMap { it.keys } }.toSet(), b.days.flatMap { d -> d.tasks.flatMap { it.keys } }.toSet())
        assertTrue(b.days.first().minutes > a.days.first().minutes)
    }

    @Test fun tooLittleTimeIsSaidHonestlyAndTheNearerExamGoesFirst() {
        val s = run(StudyPlan(listOf(exam("Later", 20, "hist"), exam("Soon", 3, "bio")), minutes = List(7) { 20 }))
        assertTrue(abs(s.short.getValue("Soon") - (30 * 6 - 60)) < 8, "${s.short}"); assertNull(s.short["Later"])
        assertTrue(s.days.filter { it.day < monday + 3 }.flatMap { it.tasks }.all { it.exam == "Soon" })
    }

    @Test fun strangeInput() {
        assertTrue(run(StudyPlan()).days.isEmpty()); assertTrue(run(StudyPlan(listOf(exam("Past", -2, "bio"), exam("Today", 0, "bio")))).days.isEmpty())
        assertTrue(run(StudyPlan(listOf(exam("None", 5, "gone")))).days.isEmpty()); assertTrue(run(StudyPlan(listOf(exam("NoTime", 5, "bio")), minutes = List(7) { 0 })).let { it.days.isEmpty() && it.short.isNotEmpty() })
        // A page that takes longer than the day allows still gets its turn.
        assertTrue(run(StudyPlan(listOf(exam("Slow", 40, "hist").copy(perPage = 25f)), minutes = List(7) { 15 })).days.isNotEmpty())
        assertEquals(StudyPlan(), StudyPlan.decode("nonsense")); assertEquals(7, StudyPlan.decode("{\"minutes\":[5]}").minutes.size)
        val p = StudyPlan(listOf(exam("A", 5, "bio").copy(marks = mapOf("1/bio/b0" to monday))), remindAt = 1080); assertEquals(p, StudyPlan.decode(p.encode()))
        assertEquals("1-3, 7", StudyTask("e", "b", false, listOf(1, 2, 3, 7).map { it to "p$it" }, 1f, false).range)
    }

    @Test fun calendarFileFollowsTheRules() {
        val p = StudyPlan(listOf(exam("Biology; cells, plants", 4, "bio").copy(books = listOf(ExamBook("bio", 2, 5)))))
        val s = run(p); assertEquals((1..4).map { "b$it" }, s.days.flatMap { d -> d.tasks.filter { !it.again }.flatMap { t -> t.pages.map { it.second } } })
        val t = StudyPlanner.calendar(p, s, "20251229T080000Z", { "D$it" }) { "जीव विज्ञान की बहुत लंबी नोटबुक 😀 with a long title to fold" }
        assertTrue(t.startsWith("BEGIN:VCALENDAR\r\n") && t.endsWith("END:VCALENDAR\r\n")); assertTrue("SUMMARY:Biology\\; cells\\, plants\r\n" in t)
        assertTrue(t.split("\r\n").all { it.encodeToByteArray().size <= 75 }); assertTrue("😀" in t.replace("\r\n ", ""))
        assertEquals(t.split("BEGIN:VEVENT").size, t.split("END:VEVENT").size); assertEquals(1 + s.days.size, t.split("BEGIN:VEVENT").size - 1)
    }
}
