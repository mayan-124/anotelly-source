package app.anotelly.core.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import app.anotelly.core.ui.design.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.anotelly.core.storage.NotebookSummary
import app.anotelly.core.ui.design.*

/*
 * The Today row of the library (docs/features/home-shelf.md 1) and the activity panel it opens (study-flow.md 6 to 8).
 */

/** Notebooks with cards due, most first, or null while they are being counted. */
internal class DueCards(val books: List<Pair<NotebookSummary, Int>>, val unavailable: Int) {
    val total: Int get() = books.sumOf { it.second }
}

/** Counts due cards when [books] changes. No notebook is opened: the counts are kept next to the listing. */
@Composable
internal fun rememberDueCards(app: AppState, books: List<NotebookSummary>): DueCards? {
    val out by produceState<DueCards?>(null, app, books) {
        value = try {
            val now = app.clock()
            val counts = app.onStore { dueCounts(books.map { it.id }, now) }
            DueCards(books.mapNotNull { b -> counts[b.id]?.takeIf { it > 0 }?.let { b to it } }.sortedByDescending { it.second }, books.count { it.id !in counts })
        } catch (cancel: kotlinx.coroutines.CancellationException) {
            throw cancel
        } catch (_: Exception) { DueCards(emptyList(), books.size) }
    }
    return out
}

/** [cloth] darkened until white words on it can be read easily. */
private fun deepOf(cloth: Color): Color {
    var out = cloth
    while (contrastRatio(Color.White, out) < 6.5) out = androidx.compose.ui.graphics.lerp(out, Color(0xFF0B1020), 0.08f)
    return out
}

/** Below this width Continue takes a row of its own. */
private val TODAY_ONE_ROW = 640.dp

@Composable
internal fun TodayRow(app: AppState, books: List<NotebookSummary>, onReview: () -> Unit, onWeek: () -> Unit) {
    val recent = recentBook(books)
    val due = rememberDueCards(app, books)
    val dark = Ds.colors.dark
    BoxWithConstraints(Modifier.fillMaxWidth().padding(vertical = DsSpace.xs)) {
        val roomy = maxWidth >= TODAY_ONE_ROW || maxWidth < 340.dp
        @Composable fun continueCard(m: Modifier) = recent?.let { nb ->
            // The notebook's own colour, deep enough for white words.
            val ground = deepOf(lookOf(nb).cloth)
            TodayCard("Continue where you left off", ground, Color.White, m, { app.openNotebook(nb.id) }) {
                NotebookCover(nb, lookOf(nb), names = false, small = true, modifier = Modifier.height(64.dp).aspectRatio(COVER_RATIO))
                CardWords("Continue", nb.title, "Opened ${formatDate(nb.openedAt)}", ink = Color.White, soft = Color(0xE6FFFFFF))
            }
        }
        @Composable fun reviewCard(m: Modifier) = TodayCard("Ready to review", Hue.Coral.ground(dark), Ds.colors.onSurface, m, onReview) {
            CardDisc(DsIcon.Cards, if ((due?.total ?: 0) > 0) Hue.Coral else Hue.Grey, if (roomy) 44.dp else 36.dp)
            CardWords("Review", when { due == null -> "Counting…"; due.total == 0 -> "All caught up"; due.total == 1 -> "1 card due"; else -> "${due.total} cards due" },
                due?.books?.takeIf { it.isNotEmpty() }?.let { if (it.size == 1) it[0].first.title else "in ${it.size} notebooks" }, tight = !roomy)
        }
        @Composable fun weekCard(m: Modifier) = TodayCard("Your week", Hue.Blue.ground(dark), Ds.colors.onSurface, m, onWeek) {
            val streak = app.activity.log.streak(app.activity.today)
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(if (streak == 0) "Your week" else if (streak == 1) "1 day streak" else "$streak day streak", style = DsType.section, color = Ds.colors.onSurface, maxLines = 1)
                WeekDots(app.activity)
            }
        }
        val streak = app.shelf.streak
        val pair = maxWidth >= 340.dp
        val gap = Arrangement.spacedBy(DsSpace.sm + 4.dp)
        if (maxWidth >= TODAY_ONE_ROW) Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = gap) {
            if (recent != null) continueCard(Modifier.weight(1.3f).fillMaxHeight())
            reviewCard(Modifier.weight(1f).fillMaxHeight())
            if (streak) weekCard(Modifier.weight(1.1f).fillMaxHeight())
        } else Column(verticalArrangement = gap) {
            if (recent != null) continueCard(Modifier.fillMaxWidth())
            // Two side by side when there is room for the week's seven days, else one under the other.
            if (streak && pair) Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = gap) {
                reviewCard(Modifier.weight(0.9f).fillMaxHeight()); weekCard(Modifier.weight(1.1f).fillMaxHeight())
            } else { reviewCard(Modifier.fillMaxWidth()); if (streak) weekCard(Modifier.fillMaxWidth()) }
        }
    }
}

/** A card on [ground]; over it hover and press darken or lighten it with [ink]. */
@Composable
private fun TodayCard(name: String, ground: Color, ink: Color, modifier: Modifier, onClick: () -> Unit, content: @Composable RowScope.() -> Unit) = DsTarget(
    name = name, onClick = onClick, modifier = modifier, fillWidth = true, tooltip = false, shape = RoundedCornerShape(DeskRadius.shelf), visualHeight = 84.dp,
    look = { i -> DsLook(stateColor(ground, ink, i)) },
) {
    Row(Modifier.fillMaxWidth().padding(horizontal = DsSpace.sm + 4.dp, vertical = DsSpace.sm), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp), content = content)
}

@Composable
private fun CardWords(kicker: String, title: String, more: String?, tight: Boolean = false, ink: Color = Ds.colors.onSurface, soft: Color = Ds.colors.onSurfaceMuted) = Column {
    Text(kicker, style = DsType.caption, color = soft, maxLines = 1)
    Text(title, style = if (tight) DsType.bodyStrong else DsType.section, color = ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
    if (more != null) Text(more, style = DsType.caption, color = soft, maxLines = 1, overflow = TextOverflow.Ellipsis)
}

@Composable
private fun CardDisc(icon: DsIcon, hue: Hue, size: androidx.compose.ui.unit.Dp) = Box(Modifier.size(size).background(hue.tile, DsShape.full), contentAlignment = Alignment.Center) {
    DsIconImage(icon, Color.White, Modifier.size(24.dp))
}

/** The last seven days by their letters. Days in a row with work in them are joined by one highlighter stroke; today is in bold. */
@Composable
private fun WeekDots(activity: ActivityState) {
    val c = Ds.colors
    val today = activity.today
    val days = activity.log.window(today, 7)
    Row(Modifier.fillMaxWidth().widthIn(max = 196.dp).height(24.dp).drawBehind {
        val cell = size.width / days.size
        var from = -1
        for (k in 0..days.size) {
            val on = k < days.size && days[k].active
            if (on && from < 0) from = k
            if (!on && from >= 0) { markerStroke(c.marker, from * cell, k * cell); from = -1 }
        }
    }, verticalAlignment = Alignment.CenterVertically) {
        for (d in days) Text(
            weekdayLetter(d.day), Modifier.weight(1f), style = if (d.day == today) DsType.bodyStrong else DsType.body, textAlign = TextAlign.Center,
            color = if (d.active) c.onMarker else if (d.day == today) c.onSurface else c.onSurfaceMuted, maxLines = 1,
        )
    }
}

private const val WEEKS = 12

/** Streaks, totals and twelve weeks of activity. */
@Composable
internal fun ActivityDialog(app: AppState, onDismiss: () -> Unit) {
    val c = Ds.colors
    val log = app.activity.log
    val today = app.activity.today
    var confirm by remember { mutableStateOf(false) }
    LayerAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Your week") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(DsSpace.md)) {
                val week = log.window(today, 7)
                Row(horizontalArrangement = Arrangement.spacedBy(DsSpace.lg)) {
                    Figure(log.streak(today).toString(), "day streak")
                    Figure(log.best().toString(), "longest")
                    Figure(week.count { it.active }.toString(), "active days this week")
                }
                Text(
                    "Last 7 days: ${week.sumOf { it.edits }} changes to pages, ${week.sumOf { it.reviews }} cards answered, ${week.sumOf { it.focusMin }} minutes of focus.",
                    style = DsType.body, color = c.onSurface,
                )
                DsButton("Study plan…", { onDismiss(); app.study.open = true }, icon = DsIcon.Calendar)
                Heatmap(log, today)
                Text("A day counts when you change a page, answer a card or finish a focus session. Only these counts are kept, on this device.", style = DsType.caption, color = c.onSurfaceMuted)
                if (confirm) {
                    Text("Clear the streak and all activity? This cannot be undone.", style = DsType.body, color = c.onSurface)
                    Row(horizontalArrangement = Arrangement.spacedBy(DsSpace.sm)) {
                        DsButton("Clear", { app.activity.reset(); confirm = false }, kind = DsButtonKind.Danger)
                        DsButton("Keep", { confirm = false })
                    }
                } else DsButton("Clear activity…", { confirm = true }, kind = DsButtonKind.Quiet, enabled = log.days.isNotEmpty())
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
    )
}

@Composable
private fun Figure(value: String, label: String) {
    Column {
        Text(value, style = DsType.title, color = Ds.colors.onSurface)
        Text(label, style = DsType.caption, color = Ds.colors.onSurfaceMuted)
    }
}

/** One square a day, weeks left to right, ending today. Darker is busier; the words above say the same for screen readers. */
@Composable
private fun Heatmap(log: ActivityLog, today: Long) {
    val c = Ds.colors
    val days = log.window(today, WEEKS * 7)
    val square = androidx.compose.foundation.shape.RoundedCornerShape(4.dp)
    val most = days.maxOf { load(it) }.coerceAtLeast(1)
    Row(Modifier.clearAndSetSemantics { }, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
        for (week in days.chunked(7)) Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
            for (d in week) {
                val part = load(d).toFloat() / most
                val fill: Color = if (!d.active) c.surfaceSunken else c.accent.copy(alpha = 0.35f + 0.65f * part)
                Box(Modifier.size(15.dp).background(fill, square).border(1.dp, if (d.day == today) c.accent else c.outline, square))
            }
        }
    }
}

/** Rough weight of a day: one answered card or one focus minute is worth a few pen strokes. */
private fun load(d: ActivityDay): Int = (d.edits + d.reviews * 4 + d.focusMin * 4).coerceAtMost(400)
