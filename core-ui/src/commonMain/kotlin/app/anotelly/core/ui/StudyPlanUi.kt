package app.anotelly.core.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import app.anotelly.core.ui.design.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.anotelly.core.model.*
import app.anotelly.core.storage.NotebookSummary
import app.anotelly.core.ui.design.*
import app.anotelly.core.ui.shell.BenchFrame
import kotlinx.coroutines.delay
import kotlin.math.ceil
import kotlin.math.roundToInt

/** Tells the user at a set time what is planned, also when no notebook is open. */
interface Reminders {
    /** Asks for the system's permission when it is needed. */
    suspend fun allow(): Boolean
    /** [words] has a sentence for each day that has work; [minute] is the minute of the day, null switches reminders off. */
    fun set(minute: Int?, words: Map<Long, String>)
}

@Stable
class StudyState(private val app: AppState) {
    var plan by mutableStateOf(StudyPlan())
        private set
    var schedule by mutableStateOf(StudySchedule(emptyList(), emptyMap()))
        private set
    var titles by mutableStateOf(emptyMap<String, String>())
        private set
    private var pages by mutableStateOf(emptyMap<String, List<String>>())
    var due by mutableStateOf(emptyMap<String, Int>())
        private set
    var reminders: Reminders? by mutableStateOf(null)
    /** Asks where to and writes the calendar file. */
    var saveCalendar: ((name: String, text: String) -> Unit)? = null
    /** The page to show when the study window was opened from a card. */
    var open by mutableStateOf(false)

    suspend fun load() { plan = StudyPlan.decode(app.onStore { getSetting(KEY) }); refresh() }

    /** Reads the notebooks' pages again: they may have been written in, locked or deleted. */
    suspend fun refresh() {
        val ids = plan.exams.flatMap { it.books }.map { it.id }.distinct()
        if (ids.isNotEmpty()) {
            val now = app.clock()
            val (p, t, d) = app.onStore { Triple(ids.associateWith { runCatching { openLibraryFind(it).pageIds }.getOrDefault(emptyList()) }, ids.mapNotNull { id -> summary(id)?.let { id to it.title } }.toMap(), dueCounts(ids, now)) }
            pages = p; titles = t; due = d
        }
        work()
    }
    private fun work() {
        schedule = StudyPlanner.schedule(plan, app.activity.today) { pages[it].orEmpty() }
        reminders?.set(plan.remindAt, schedule.days.associate { d -> d.day to "About ${ceil(d.minutes).toInt()} minutes: " + d.tasks.mapNotNull { plan.exam(it.exam)?.name }.distinct().joinToString(", ") })
    }
    fun change(next: StudyPlan) { plan = next; app.settings.saveRaw(KEY, next.encode()); app.launch { refresh() } }
    private fun mark(next: StudyPlan) { plan = next; app.settings.saveRaw(KEY, next.encode()); work() }

    fun tick(t: StudyTask) {
        val e = plan.exam(t.exam) ?: return; val today = app.activity.today
        if (!t.done) app.activity.reviewed(t.pages.size)
        mark(plan.with(e.copy(marks = if (t.done) e.marks - t.keys.toSet() else e.marks + t.keys.associateWith { today })))
    }
    /** Not needed: gone from the plan without counting as work of today. */
    fun skip(t: StudyTask) { val e = plan.exam(t.exam) ?: return; mark(plan.with(e.copy(marks = e.marks + t.keys.associateWith { 0L }))) }
    fun startOver(e: Exam) = mark(plan.with(e.copy(marks = emptyMap())))
    fun progress(e: Exam) = StudyPlanner.progress(e) { pages[it].orEmpty() }
    fun pageCount(id: String) = pages[id]?.size ?: 0

    fun go(t: StudyTask) {
        open = false
        val page = t.pages.firstOrNull()?.second ?: return
        app.openNotebook(t.book)
        app.launch {
            repeat(200) { if (app.editor?.notebookId == t.book) return@repeat; delay(25) }
            val e = app.editor?.takeIf { it.notebookId == t.book } ?: return@launch
            delay(150)
            e.pages.indexOfFirst { it.id == page }.takeIf { it >= 0 }?.let { e.viewport.scrollToPage(it) }
        }
    }
    companion object { const val KEY = "study.plan.v1" }
}

private fun minutesText(m: Float): String = ceil(m).toInt().let { if (it < 60) "$it min" else if (it % 60 == 0) "${it / 60} h" else "${it / 60} h ${it % 60} min" }
private fun daysLeft(day: Long, today: Long) = when (val n = day - today) { 0L -> "Today"; 1L -> "Tomorrow"; else -> if (n < 0) "Over" else "In $n days" }

/** One line of a day's work. */
@Composable
private fun TaskRow(app: AppState, t: StudyTask, change: Boolean) {
    val s = app.study; val c = Ds.colors
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
        val title = s.titles[t.book] ?: "Notebook"
        val what = if (t.again) "Second look, pages ${t.range}" else if (t.pages.size == 1) "Page ${t.range}" else "Pages ${t.range}"
        if (change) Checkbox(t.done, { s.tick(t) }, Modifier.semantics { contentDescription = Words.say("$title, $what, done") })
        Column(Modifier.weight(1f).clickable { s.go(t) }.padding(vertical = DsSpace.xs)) {
            Verbatim(title, style = if (t.done) DsType.bodyStrong.copy(textDecoration = TextDecoration.LineThrough) else DsType.bodyStrong, color = c.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(what, style = DsType.caption, color = c.onSurfaceMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Text(minutesText(t.minutes), style = DsType.caption, color = c.onSurfaceMuted)
        if (change && !t.done) DsIconButton(DsIcon.Close, { s.skip(t) }, name = "Skip these pages", iconSize = DsSize.iconChrome)
    }
}

/** Today's work on the home screen, once there is a plan. */
@Composable
internal fun StudyToday(app: AppState) {
    val s = app.study; val today = app.activity.today; val c = Ds.colors
    LaunchedEffect(app.library.notebooks, today) { s.refresh() }
    val next = s.plan.exams.firstOrNull { it.day >= today } ?: return
    val tasks = s.schedule.on(today)
    Column(Modifier.fillMaxWidth().padding(vertical = DsSpace.xs).background(Hue.Teal.ground(c.dark), RoundedCornerShape(DeskRadius.shelf)).padding(horizontal = DsSpace.md, vertical = DsSpace.sm)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(if (tasks.isEmpty()) "Nothing planned today" else if (tasks.all { it.done }) "Done for today" else "Today's plan: ${minutesText(tasks.filter { !it.done }.sumOf { it.minutes.toDouble() }.toFloat())}", style = DsType.section, color = c.onSurface)
                Row { Verbatim(next.name, style = DsType.caption, color = c.onSurfaceMuted, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false)); Text(daysLeft(next.day, today), Modifier.padding(start = DsSpace.sm), style = DsType.caption, color = c.onSurfaceMuted) }
            }
            DsButton("Study plan", { s.open = true }, icon = DsIcon.Calendar, kind = DsButtonKind.Quiet)
        }
        for (t in tasks.take(4)) TaskRow(app, t, true)
        if (tasks.size > 4) Text("${tasks.size - 4} more", style = DsType.caption, color = c.onSurfaceMuted)
    }
}

/** The whole plan: exams, today, the days to come, and the minutes. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun StudyPlanWindow(app: AppState) {
    val s = app.study
    if (!s.open) return
    val c = Ds.colors; val today = app.activity.today
    var editing by remember { mutableStateOf<Exam?>(null) }
    LaunchedEffect(Unit) { s.refresh() }
    CountsAsDialog(app)
    editing?.let { ExamEditor(app, it, { editing = null }); return }
    val new = { editing = Exam(newId(), "", today + 14) }
    BenchFrame("Study plan", { s.open = false }, wide = 860.dp, tall = 860.dp, action = if (s.plan.exams.isEmpty()) null else "New exam", onAction = new) {
        if (s.plan.exams.isEmpty()) Column(Modifier.fillMaxSize(), Arrangement.spacedBy(DsSpace.md, Alignment.CenterVertically), Alignment.CenterHorizontally) {
            DsIconImage(DsIcon.Calendar, c.accent, Modifier.size(56.dp))
            Text("Say when the exam is and which notebooks it covers. The pages are spread over the days you have, with a second look before the exam.", style = DsType.body, color = c.onSurface, modifier = Modifier.widthIn(max = 460.dp))
            DsButton("New exam", new, kind = DsButtonKind.Primary)
        } else Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(bottom = DsSpace.lg), Arrangement.spacedBy(DsSpace.sm)) {
            for (e in s.plan.exams) Column(Modifier.fillMaxWidth().background(c.surfaceSunken, DsShape.medium).clickable { editing = e }.padding(DsSpace.md), Arrangement.spacedBy(DsSpace.xs)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Verbatim(e.name, Modifier.weight(1f), style = DsType.section, color = c.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(daysLeft(e.day, today), style = DsType.body, color = c.onSurface)
                }
                val p = s.progress(e)
                LinearProgressIndicator({ p }, Modifier.fillMaxWidth(), color = c.accent, trackColor = c.outline)
                Text("${(p * 100).roundToInt()} % done", style = DsType.caption, color = c.onSurfaceMuted)
                s.schedule.short[e.id]?.let { m ->
                    val days = (today until e.day).count { s.plan.minutes[StudyPlan.weekday(it)] > 0 }
                    Text(if (days == 0) "There is no study time before this exam." else "Not enough time: ${minutesText(m)} are missing. About ${ceil(m / days).toInt()} minutes more a day would do.", style = DsType.body, color = c.danger)
                }
                for (b in e.books) s.due[b.id]?.takeIf { it > 0 }?.let { n ->
                    Row(verticalAlignment = Alignment.CenterVertically) { Text(if (n == 1) "1 card due" else "$n cards due", Modifier.weight(1f), style = DsType.body, color = c.onSurface); DsButton("Review", { s.open = false; app.openNotebook(b.id, reviewCards = true) }, kind = DsButtonKind.Quiet) }
                }
            }
            for (d in s.schedule.days.take(21)) {
                DsSectionHeader(if (d.day == today) "Today" else formatDay(d.day))
                for (t in d.tasks) TaskRow(app, t, d.day == today)
            }
            if (s.schedule.days.size > 21) Text("${s.schedule.days.size - 21} more days", style = DsType.caption, color = c.onSurfaceMuted)
            DsSectionHeader("Time to study")
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(DsSpace.xs)) {
                for (i in 0 until 7) {
                    var text by remember(s.plan.minutes) { mutableStateOf(s.plan.minutes[i].toString()) }
                    OutlinedTextField(text, { v -> text = v.filter { it.isDigit() }.take(3); val m = (text.toIntOrNull() ?: 0).coerceAtMost(720); if (m != s.plan.minutes[i]) s.change(s.plan.copy(minutes = s.plan.minutes.toMutableList().also { it[i] = m })) },
                        Modifier.weight(1f), label = { Verbatim(weekdayLetter(i + 4L)) }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                }
            }
            Text("Minutes for each day. 0 keeps a day free.", style = DsType.caption, color = c.onSurfaceMuted)
            s.reminders?.let { r ->
                DsSectionHeader("Reminder")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(DsSpace.sm)) {
                    for (m in listOf(null, 7 * 60, 16 * 60, 18 * 60, 20 * 60)) DsChip(if (m == null) "Off" else "${m / 60}:00", s.plan.remindAt == m, { if (m == null) s.change(s.plan.copy(remindAt = null)) else app.launch { if (r.allow()) s.change(s.plan.copy(remindAt = m)) else app.message = "Notifications are off for Anotelly. Allow them in the system's settings." } }, checkMark = false)
                }
            }
            if (s.saveCalendar != null && s.schedule.days.isNotEmpty()) DsButton("Save as calendar file", {
                s.saveCalendar?.invoke("Study plan", StudyPlanner.calendar(s.plan, s.schedule, isoStamp(app.clock()), ::isoDay) { s.titles[it] ?: "Notebook" })
            }, kind = DsButtonKind.Quiet)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ExamEditor(app: AppState, first: Exam, close: () -> Unit) {
    val s = app.study; val c = Ds.colors; val today = app.activity.today
    var e by remember { mutableStateOf(first) }
    var date by remember { mutableStateOf(false) }
    var sure by remember { mutableStateOf(false) }
    val old = s.plan.exam(first.id) != null
    val books by produceState<List<NotebookSummary>>(emptyList()) { value = app.onStore { notebooks() }.filter { !app.vault.isLocked(it.id) }.sortedBy { it.title.lowercase() } }
    BenchFrame(if (old) "Exam" else "New exam", close, wide = 720.dp, tall = 860.dp, action = "Save", enabled = e.name.isNotBlank() && e.books.isNotEmpty() && e.day > today, onAction = { s.change(s.plan.with(e.copy(name = e.name.trim()))); close() }) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(bottom = DsSpace.lg), Arrangement.spacedBy(DsSpace.sm)) {
            OutlinedTextField(e.name, { e = e.copy(name = it.take(100)) }, Modifier.fillMaxWidth(), label = { Text("Name") }, singleLine = true)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(DsSpace.sm)) { DsButton(formatDay(e.day), { date = true }, icon = DsIcon.Calendar); Text(daysLeft(e.day, today), style = DsType.body, color = if (e.day > today) c.onSurfaceMuted else c.danger) }
            DsSectionHeader("Notebooks")
            for (b in books) {
                val on = e.books.firstOrNull { it.id == b.id }
                Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(DsSpace.xs), Alignment.CenterVertically) {
                    Checkbox(on != null, { v -> e = e.copy(books = if (v) e.books + ExamBook(b.id) else e.books.filter { it.id != b.id }) }, Modifier.semantics { contentDescription = b.title })
                    Verbatim(b.title, Modifier.weight(1f), style = DsType.body, color = c.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (on == null) Text(if (b.pageCount == 1) "1 page" else "${b.pageCount} pages", style = DsType.caption, color = c.onSurfaceMuted)
                    else for (end in listOf(false, true)) {
                        val shown = if (end) on.to else on.from
                        OutlinedTextField(if (end && shown == 0) "" else shown.toString(), { v -> val n = (v.filter { it.isDigit() }.take(4).toIntOrNull() ?: 0).coerceAtMost(b.pageCount); e = e.copy(books = e.books.map { if (it.id != b.id) it else if (end) it.copy(to = n) else it.copy(from = maxOf(1, n)) }) },
                            Modifier.width(76.dp), label = { Text(if (end) "To" else "From") }, placeholder = { if (end) Text("End") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                    }
                }
            }
            DsSliderRow("Time for a page", minutesText(e.perPage), e.perPage, { e = e.copy(perPage = it.roundToInt().toFloat()) }, valueRange = 1f..20f)
            Text("Second look before the exam", style = DsType.body, color = c.onSurface)
            val looks = listOf(0f, .25f, .4f, .7f)
            DsSegmented(listOf("None", "Quick", "Normal", "Full"), looks.indexOf(e.again).coerceAtLeast(0), { e = e.copy(again = looks[it]) })
            if (old) Row(horizontalArrangement = Arrangement.spacedBy(DsSpace.sm)) {
                DsButton("Start over", { s.startOver(e); close() }, kind = DsButtonKind.Quiet, enabled = e.marks.isNotEmpty())
                if (sure) { DsButton("Delete", { s.change(s.plan.copy(exams = s.plan.exams.filter { it.id != e.id })); close() }, kind = DsButtonKind.Danger); DsButton("Keep", { sure = false }) } else DsButton("Delete exam…", { sure = true }, kind = DsButtonKind.Quiet)
            }
        }
    }
    if (date) {
        val state = rememberDatePickerState(initialSelectedDateMillis = e.day * DAY)
        DatePickerDialog({ date = false }, { TextButton({ state.selectedDateMillis?.let { e = e.copy(day = it / DAY) }; date = false }) { Text("Choose") } }, dismissButton = { TextButton({ date = false }) { Text("Cancel") } }) { DatePicker(state) }
    }
}
private const val DAY = 86_400_000L
