package app.anotelly.core.ui.shell

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import app.anotelly.core.ui.design.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.*
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.anotelly.core.model.CardSide
import app.anotelly.core.model.DeckStats
import app.anotelly.core.model.ElementKind
import app.anotelly.core.model.Flashcard
import app.anotelly.core.model.Grade
import app.anotelly.core.model.Srs
import app.anotelly.core.ui.*
import app.anotelly.core.ui.design.*

/*
 * The Study sheet: Recall (with the Tape tool's options), Cards (with the Card tool's status) and the Study timer.
 * docs/features/panels-in-shell.md, D. The three tabs are the editor's and shell's own open flags.
 */

private val STUDY_TABS = listOf("Recall", "Cards", "Timer")
private const val SHORT_WINDOW = 640f

internal fun studyOpen(ctx: ShellContext) = ctx.editor.recallOpen || ctx.editor.cardsOpen || ctx.shell.timerOpen

/** Shows the Study sheet on [tab] (0 Recall, 1 Cards, 2 Timer). */
internal fun openStudy(ctx: ShellContext, tab: Int) {
    ctx.editor.recallOpen = tab == 0
    ctx.editor.cardsOpen = tab == 1
    ctx.shell.timerOpen = tab == 2
}

internal fun closeStudy(ctx: ShellContext) = openStudy(ctx, -1)

@Composable
internal fun StudySheet(layout: ShellLayout, ctx: ShellContext, modifier: Modifier = Modifier, maxHeight: Dp = Dp.Unspecified) {
    val e = ctx.editor
    val tab = when { e.recallOpen -> 0; e.cardsOpen -> 1; else -> 2 }
    // The review that is going on, or null while the deck is shown.
    val review = ctx.shell.review
    LaunchedEffect(e.pageReview) {
        e.pageReview?.let { ctx.shell.review = ReviewSession(it); e.pageReview = null }
    }
    // Closed with a small review open: the review ends with it. In the full window it stands on its own.
    DisposableEffect(ctx.shell) { onDispose { if (!ctx.app.settings.reviewFull) ctx.shell.review = null } }
    // In a short window the Desk's sheet takes more of the height, so the Tape tool's row is in reach.
    val fraction = if (layout.heightDp < SHORT_WINDOW) 0.8f else 0.6f
    SheetFrame(
        "Study", layout, ctx, modifier, maxHeight, fraction = fraction, onClose = { closeStudy(ctx) },
        onBack = if (tab == 1 && review != null) ({ ctx.shell.review = null }) else null,
    ) {
        DsSegmented(STUDY_TABS, tab, { ctx.shell.review = null; openStudy(ctx, it) }, fill = true, modifier = Modifier.padding(horizontal = DsSpace.md, vertical = DsSpace.xs))
        SheetScroll(fade = true) {
            if (!e.pageStudy && review == null && tab == 1) DsButton("Study this page", {
                e.recallBeforeStudy = e.recallMode
                e.recallMode = true
                e.revealed = emptySet()
                e.pageStudy = true
                closeStudy(ctx)
            })
            when (tab) {
                0 -> RecallTab(layout, ctx)
                1 -> CardsTab(layout, ctx, review) { ctx.shell.review = it?.let(::ReviewSession) }
                else -> StudyTimer(ctx.app, onFocusMode = { ctx.app.focus.quiet = true; closeStudy(ctx) })
            }
        }
    }
}

@Composable
internal fun PageStudyBar(ctx: ShellContext) {
    val e = ctx.editor
    val page = e.viewport.layout.ids.getOrNull(e.viewport.currentPage)
    LaunchedEffect(page) { e.revealed = emptySet() }
    Row(Modifier.fillMaxWidth().background(Ds.colors.surfaceRaised)
        .horizontalScroll(rememberScrollState()).padding(DsSpace.xs),
        horizontalArrangement = Arrangement.spacedBy(DsSpace.sm)) {
        val index = e.viewport.currentPage
        val count = e.viewport.layout.ids.size
        fun turn(delta: Int) { e.changeStudyPage(delta) }
        app.anotelly.core.ui.design.DsTooltipHost("Previous page", "Alt+Page Up") {
            DsButton("Previous", { turn(-1) }, enabled = index > 0)
        }
        Text("Page ${index + 1} of $count", color = Ds.colors.onSurface)
        app.anotelly.core.ui.design.DsTooltipHost("Next page", "Alt+Page Down") {
            DsButton("Next", { turn(1) }, enabled = index + 1 < count)
        }
        DsButton("Hide all", { page?.let { e.setAllRevealed(it, false) } }, enabled = page != null)
        DsButton("Reveal all", { page?.let { e.setAllRevealed(it, true) } }, enabled = page != null)
        DsButton("Review cards", {
            val cards = e.state.cards.filter { it.front.pageId == page }
            e.pageReview = Srs.dueQueue(cards, e.session.clock()).map { it.id }.takeIf { it.isNotEmpty() }
            openStudy(ctx, 1)
        }, enabled = page != null, kind = DsButtonKind.Primary)
        val timer = ctx.app.focus
        @Suppress("UNUSED_EXPRESSION") timer.now
        DsButton(if (timer.active) "Timer ${PomodoroTimer.format(timer.remaining)}" else "Study timer", { openStudy(ctx, 2) })
        DsButton("End study", {
            closeStudy(ctx)
            e.pageStudy = false
            e.pageReview = null
            e.revealed = emptySet()
            e.recallMode = e.recallBeforeStudy
            e.requestRedraw()
        })
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RecallTab(layout: ShellLayout, ctx: ShellContext) {
    val e = ctx.editor
    val c = Ds.colors
    val t = e.tools
    @Suppress("UNUSED_EXPRESSION") e.version
    var confirmPage by remember { mutableStateOf<String?>(null) }
    var confirmAll by remember { mutableStateOf(false) }
    val vp = e.viewport
    val pageId = vp.layout.ids.getOrNull(vp.currentPage)
    val rows = e.allTapes()
    val onPage = rows.count { it.pageId == pageId }

    DeskGroup {
        DsToggleRow("Recall mode", e.recallMode, { e.recallMode = it; e.revealed = emptySet() }, help = "Hidden areas stay covered until you tap them.", flush = true)
        if (pageId != null) FlowRow(horizontalArrangement = Arrangement.spacedBy(DsSpace.sm)) {
            DsButton("Cover all on page", { e.setAllRevealed(pageId, false) })
            DsButton("Reveal all on page", { e.setAllRevealed(pageId, true) })
        }
    }

    DeskGroup {
    PopLabel("Tape tool lays")
    DsSegmented(listOf("Tape", "Hide area"), if (t.tapeHides) 1 else 0, { t.tapeHides = it == 1; t.tool = Tool.Tape }, fill = true)
    if (t.tapeHides) {
        Help("Drag to mark an area; it is covered while Recall mode is on. Tap to uncover.")
        val masks = pageId != null && e.elements(pageId).any { it.type == ElementKind.Mask }
        DsButton("Remove hidden areas on this page", { if (pageId != null) e.removeAll(pageId, ElementKind.Mask) }, kind = DsButtonKind.Quiet, enabled = masks)
    } else {
        ColourRow(if (t.tapeColor in TAPE_COLORS) TAPE_COLORS else TAPE_COLORS + t.tapeColor, { it == t.tapeColor }, "Tape") { t.tapeColor = it; t.tool = Tool.Tape }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(DsSpace.xs)) {
            for (p in app.anotelly.core.model.TapePattern.entries) {
                val id = p.id.takeIf { p != app.anotelly.core.model.TapePattern.Paper }
                DsChip(p.label, t.tapePattern == id, { t.tapePattern = id; t.tool = Tool.Tape }, compact = !LocalFingerSized.current, checkMark = false)
            }
        }
    }
    }

    DeskGroup {
    PopLabel("Tape (${rows.size})")
    if (rows.isEmpty()) Text("No tape in this notebook. Pick the Tape tool and drag over an answer.", style = DsType.body, color = c.onSurfaceMuted)
    var kind by rememberSaveable { mutableStateOf(TapeShow.All) }; var colour by rememberSaveable { mutableStateOf<Int?>(null) }
    val many = rows.size >= DECK_TOOLS; val colours = rows.map { it.tape.color }.distinct()
    val picked = if (colour in colours) colour else null
    val shown = if (many) tapes(rows, kind, picked, pageId) else rows
    if (many) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(DsSpace.xs)) { for (s in TapeShow.entries) DsChip(s.label, kind == s, { kind = s }, compact = !LocalFingerSized.current, checkMark = false) }
        if (colours.size > 1) FlowRow(horizontalArrangement = Arrangement.spacedBy(DsSpace.xs)) { for (x in colours) DsColorSwatch(x, selected = picked == x, onClick = { colour = if (picked == x) null else x }, name = "Only ${tapeColorName(x)} tape") }
        if (shown.isEmpty()) Text("No such tape.", style = DsType.body, color = c.onSurfaceMuted)
        else if (shown.size < rows.size) FlowRow(horizontalArrangement = Arrangement.spacedBy(DsSpace.sm)) {
            DsButton("Cover these ${shown.size}", { e.setTapesLifted(shown, false) }, kind = DsButtonKind.Quiet, enabled = shown.any { it.lifted }); DsButton("Lift these ${shown.size}", { e.setTapesLifted(shown, true) }, kind = DsButtonKind.Quiet, enabled = shown.any { !it.lifted })
        }
    }
    Column {
        val numbers = rows.withIndex().associate { it.value.tape.id to it.index + 1 }
        for (r in shown) key(r.tape.id) {
            val n = numbers.getValue(r.tape.id)
            Row(verticalAlignment = Alignment.CenterVertically) {
                val label = "Page ${r.pageIndex + 1} · ${tapeColorName(r.tape.color)}${if (r.lifted) " · lifted" else ""}"
                DsTarget(
                    name = "Go to tape $n, $label", tooltip = false, fillWidth = true, shape = DsShape.small, touchHeight = DsSize.touch,
                    modifier = Modifier.weight(1f),
                    onClick = {
                        t.tool = Tool.Tape
                        vp.scrollToPage(r.pageIndex)
                        e.selectedTape = TapeRef(r.pageId, r.tape.id)
                        if (layout.sheetOverPage) closeStudy(ctx)
                    },
                    look = { i -> DsLook(stateColor(Color.Transparent, c.onSurface, i)) },
                ) {
                    Row(Modifier.fillMaxWidth().padding(horizontal = DsSpace.xs), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(DsSpace.sm)) {
                        Box(Modifier.size(18.dp).background(Color(r.tape.color), RoundedCornerShape(3.dp)))
                        Text(label, style = DsType.body, color = c.onSurface, maxLines = 1)
                    }
                }
                DsIconButton(
                    DsIcon.Visible, { e.setTapeLifted(r.tape.id, !r.lifted) },
                    name = if (r.lifted) "Hide tape $n" else "Show tape $n", selected = r.lifted,
                )
                DsIconButton(DsIcon.Delete, { e.deleteTape(r.pageId, r.tape.id) }, name = "Delete tape $n")
            }
        }
    }

    val cp = confirmPage
    when {
        cp != null -> InlineConfirm(
            "All tape on this page will be removed. Undo brings it back.", "Remove", onCancel = { confirmPage = null },
        ) { e.removeAllTape(cp); confirmPage = null }
        confirmAll -> InlineConfirm(
            "All ${rows.size} tape strips in the notebook will be removed. Undo brings them back.", "Remove", onCancel = { confirmAll = false },
        ) { e.removeAllTape(null); confirmAll = false }
        else -> FlowRow(horizontalArrangement = Arrangement.spacedBy(DsSpace.sm)) {
            DsButton("Remove all on this page", { confirmPage = pageId }, kind = DsButtonKind.Quiet, enabled = onPage > 0)
            DsButton("Remove all in notebook", { confirmAll = true }, kind = DsButtonKind.Quiet, enabled = rows.isNotEmpty())
        }
    }
    }
    PopDisclosure("About recall tape") { Explain(TAPE_HELP) }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CardsTab(layout: ShellLayout, ctx: ShellContext, review: ReviewSession?, setReview: (List<String>?) -> Unit) {
    val e = ctx.editor
    val c = Ds.colors
    @Suppress("UNUSED_EXPRESSION") e.version
    if (review != null) {
        if (!ctx.app.settings.reviewFull) Column(verticalArrangement = Arrangement.spacedBy(DsSpace.sm)) { CardReview(ctx, review, compact = layout.sheetOverPage, full = false) { setReview(null) } }
        return
    }
    val front = e.cardFront
    if (front != null || e.tools.tool == Tool.Card) {
        Text(if (front == null) "Card tool: drag around the question, the front of a new card." else "Now drag around the answer: the back.", style = DsType.body, color = c.onSurface)
        if (front != null) DsButton("Cancel new card", { e.cardFront = null })
    } else {
        DsButton("Make a card", { e.tools.tool = Tool.Card; if (layout.sheetOverPage) closeStudy(ctx) }, icon = DsIcon.Add)
    }

    val now = e.session.clock()
    val cards = e.state.cards.toList()
    if (cards.isEmpty()) {
        Text("No cards yet. Pick the Card tool: circle a question, then circle its answer. Each pair becomes a card to review.", style = DsType.body, color = c.onSurfaceMuted)
        return
    }
    val s = DeckStats.of(cards, now)
    DeskGroup {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(DsSpace.md), verticalArrangement = Arrangement.spacedBy(DsSpace.xs)) {
        StudyStat("Cards", s.total.toString())
        StudyStat("Due now", s.dueNow.toString())
        StudyStat("New", s.new.toString())
        StudyStat("Learning", s.learning.toString())
        StudyStat("Mature", s.mature.toString())
        StudyStat("Reviews", s.reviews.toString())
        StudyStat("Correct", s.retention?.let { "${(it * 100).toInt()}%" } ?: "—")
        StudyStat("Forgotten", s.lapses.toString())
    }
    Explain("Due in the next 7 days: " + s.forecast.mapIndexed { d, n -> (if (d == 0) "today " else "+$d ") + n }.joinToString(" · "))
    FlowRow(horizontalArrangement = Arrangement.spacedBy(DsSpace.sm)) {
        DsButton(
            if (s.dueNow > 0) "Review ${s.dueNow} due" else "Nothing due", { setReview(Srs.dueQueue(cards, now).map { it.id }) },
            kind = DsButtonKind.Primary, enabled = s.dueNow > 0,
        )
        DsButton("Practise all", { setReview(cards.shuffled().map { it.id }) })
    }
    }
    DeskGroup {
        val here = e.pages.getOrNull(e.viewport.currentPage)?.id; var show by rememberSaveable { mutableStateOf(Deck.All) }; var sort by rememberSaveable { mutableStateOf(DeckSort.Page) }
        // A handful of cards needs no tools.
        val shown = if (cards.size < DECK_TOOLS) cards else deck(cards, show, sort, here, now) { id -> e.pages.indexOfFirst { it.id == id } }
        if (cards.size >= DECK_TOOLS) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(DsSpace.xs)) { for (d in Deck.entries) DsChip(d.label, show == d, { show = d }, compact = !LocalFingerSized.current, checkMark = false) }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(DsSpace.xs)) { Text("Sort by", style = DsType.caption, color = c.onSurfaceMuted); for (d in DeckSort.entries) DsChip(d.label, sort == d, { sort = d }, compact = !LocalFingerSized.current, checkMark = false) }
            if (show != Deck.All) { if (shown.isEmpty()) Text("No such cards.", style = DsType.body, color = c.onSurfaceMuted) else DsButton("Practise these ${shown.size}", { setReview(shown.shuffled().map { it.id }) }, kind = DsButtonKind.Quiet) }
        }
        val number = cards.withIndex().associate { it.value.id to it.index + 1 }
        Column(verticalArrangement = Arrangement.spacedBy(DsSpace.sm)) { for (card in shown) key(card.id) { CardRow(layout, ctx, card, number.getValue(card.id), now) } }
    }
}

private const val DECK_TOOLS = 5
internal enum class TapeShow(val label: String) { All("All"), Here("This page"), Covered("Covered"), Lifted("Lifted") }
/** The strips of the list to show; [color] null is every colour. */
internal fun tapes(rows: List<TapeRow>, show: TapeShow, color: Int?, here: String?): List<TapeRow> =
    rows.filter { (color == null || it.tape.color == color) && when (show) { TapeShow.All -> true; TapeShow.Here -> it.pageId == here; TapeShow.Covered -> !it.lifted; TapeShow.Lifted -> it.lifted } }

internal enum class Deck(val label: String) { All("All"), Due("Due"), New("New"), Hard("Hard"), Here("This page") }
internal enum class DeckSort(val label: String) { Page("Page"), Due("Due"), Hardest("Hardest") }
/** The cards of a deck to show. Hard ones were forgotten at least twice. */
internal fun deck(cards: List<Flashcard>, show: Deck, sort: DeckSort, here: String?, now: Long, pageOf: (String) -> Int): List<Flashcard> {
    val l = cards.filter { when (show) { Deck.All -> true; Deck.Due -> it.isDue(now); Deck.New -> it.isNew; Deck.Hard -> it.lapses >= 2; Deck.Here -> it.front.pageId == here } }
    return when (sort) { DeckSort.Page -> l.sortedWith(compareBy({ pageOf(it.front.pageId).let { p -> if (p < 0) Int.MAX_VALUE else p } }, { it.front.y }, { it.front.x })); DeckSort.Due -> l.sortedBy { it.due }; DeckSort.Hardest -> l.sortedWith(compareByDescending<Flashcard> { it.lapses }.thenBy { it.due }) }
}

@Composable
private fun CardRow(layout: ShellLayout, ctx: ShellContext, card: Flashcard, n: Int, now: Long) {
    val e = ctx.editor
    val c = Ds.colors
    val page = e.pages.indexOfFirst { it.id == card.front.pageId }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(DsSpace.sm)) {
        PageRegion(e, card.front, Modifier.width(96.dp).height(52.dp))
        Column(Modifier.weight(1f)) {
            Text(if (page >= 0) "Page ${page + 1}" else "Page deleted", style = DsType.bodyStrong, color = c.onSurface)
            val due = when {
                card.isNew -> "New"
                card.isDue(now) -> "Due now"
                else -> "Due in " + Srs.label((card.due - now).toFloat() / Srs.DAY_MS)
            }
            Text("$due · ${card.reviews} review${if (card.reviews == 1) "" else "s"}", style = DsType.caption, color = c.onSurfaceMuted)
        }
        DsIconButton(DsIcon.Visible, {
            e.viewport.scrollToPage(page)
            if (layout.sheetOverPage) closeStudy(ctx)
        }, name = "Show card $n on the page", enabled = page >= 0)
        DsIconButton(DsIcon.Delete, { e.deleteCard(card.id) }, name = "Delete card $n")
    }
}

@Composable
private fun StudyStat(label: String, value: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value, style = DsType.section, color = Ds.colors.onSurface)
        Text(label, style = DsType.caption, color = Ds.colors.onSurfaceMuted)
    }
}

/** One answer of a review, kept so it can be taken back: the card as it was before, and where it stood. */
internal class Answer(val before: Flashcard, val index: Int, val right: Boolean, val requeued: Boolean)

/** A review as it stands. It outlives the panel it began in, so it can move between the panel and the full window. */
@Stable
internal class ReviewSession(queue: List<String>) {
    val cards = mutableStateListOf<String>().apply { addAll(queue) }
    val answers = mutableStateListOf<Answer>()
    var index by mutableStateOf(0)
    var showBack by mutableStateOf(false)
}

/** The review in the whole window (docs/features/study-flow.md): large cards, nothing else in sight. */
@Composable
internal fun FullReview(ctx: ShellContext) {
    val s = ctx.shell.review ?: return
    if (!ctx.app.settings.reviewFull) return
    val c = Ds.colors; val end = { ctx.shell.review = null }
    TrackLayer(end)
    Box(Modifier.fillMaxSize().background(c.surface).blocksPen(ctx.editor, "review").pointerInput(Unit) { detectTapGestures { } }.semantics { paneTitle = Words.say("Review") }.windowInsetsPadding(WindowInsets.systemBars.union(WindowInsets.displayCutout)), Alignment.TopCenter) {
        Column(Modifier.widthIn(max = 1180.dp).fillMaxSize().appear(12.dp).padding(DsSpace.md), Arrangement.spacedBy(DsSpace.md), Alignment.CenterHorizontally) { CardReview(ctx, s, compact = false, full = true, onDone = end) }
    }
}

/** How often a card answered Again comes back in the same review. */
private const val MAX_RETURNS = 3

/**
 * A review of [queue] (docs/features/study-flow.md). Cards answered Again come back at the end; the last answer can be undone;
 * Space or Enter shows the answer and 1 to 4 grade it. The end offers the next notebook with cards due.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ColumnScope.CardReview(ctx: ShellContext, s: ReviewSession, compact: Boolean, full: Boolean, onDone: () -> Unit) {
    val e = ctx.editor
    val c = Ds.colors
    val session = s.cards; val answers = s.answers
    var index by s::index
    var showBack by s::showBack
    var revealFocused by remember(s) { mutableStateOf(false) }
    var handoffFocus by remember(s) { mutableStateOf(false) }
    var ratingAnchorFocused by remember(s) { mutableStateOf(false) }
    val ratingFocus = remember(s) { FocusRequester() }
    val ratingsInView = remember(s) { BringIntoViewRequester() }
    @Suppress("UNUSED_EXPRESSION") e.version
    // A card deleted meanwhile (undo, another panel) is passed over.
    while (index < session.size && e.state.card(session[index]) == null) index++
    val card = session.getOrNull(index)?.let { e.state.card(it) }

    fun answer(g: Grade) {
        val now = session.getOrNull(index)?.let { e.state.card(it) } ?: return
        if (!showBack) return
        val again = g == Grade.Again && session.count { it == now.id } <= MAX_RETURNS
        answers += Answer(now, index, g != Grade.Again, again)
        e.gradeCard(now, g, e.session.clock())
        ctx.app.activity.reviewed()
        if (again) session += now.id
        showBack = false
        index++
    }
    fun takeBack() {
        val last = answers.removeLastOrNull() ?: return
        e.performWithoutUndo(listOf(app.anotelly.core.model.oplog.Operation.PutCard(last.before)))
        if (last.requeued) session.lastIndexOf(last.before.id).let { if (it > last.index) session.removeAt(it) }
        index = last.index
        showBack = true
    }
    val keys = rememberUpdatedState { k: ReviewKey ->
        when (k) {
            ReviewKey.Show -> if (card != null && !showBack) { showBack = true; true } else false
            ReviewKey.TakeBack -> if (answers.isNotEmpty()) { takeBack(); true } else false
            else -> if (card != null && showBack) { answer(Grade.entries[k.ordinal]); true } else false
        }
    }
    DisposableEffect(ctx.shell) {
        val hook = { k: ReviewKey -> keys.value(k) }
        ctx.shell.onReviewKey = hook
        onDispose { if (ctx.shell.onReviewKey === hook) ctx.shell.onReviewKey = null }
    }

    @Composable fun undoButton() = DsButton("Undo answer", ::takeBack, kind = DsButtonKind.Quiet, icon = DsIcon.Undo, enabled = answers.isNotEmpty(), shortcut = "Backspace")
    if (card == null) {
        val seen = answers.map { it.before.id }.distinct().size
        val right = answers.count { it.right }
        Text("Done", style = DsType.section, color = c.onSurface)
        Text(
            if (answers.isEmpty()) "There was nothing left to review."
            else "You reviewed $seen card${if (seen == 1) "" else "s"} with ${answers.size} answer${if (answers.size == 1) "" else "s"}: ${right * 100 / answers.size}% right.",
            style = DsType.body, color = c.onSurface,
        )
        val streak = ctx.app.activity.log.streak(ctx.app.activity.today)
        if (ctx.app.shelf.streak && streak > 1) Text("$streak day streak.", style = DsType.body, color = c.onSurface)
        val next = rememberNextDue(ctx.app, e.notebookId)
        if (next != null) DsButton("Next: ${next.first.title} · ${next.second} due", { ctx.app.reviewNotebook(next.first.id) }, kind = DsButtonKind.Primary, icon = DsIcon.Forward)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(DsSpace.sm)) {
            DsButton("Back to the deck", onDone, kind = if (next == null) DsButtonKind.Primary else DsButtonKind.Secondary)
            if (answers.isNotEmpty()) undoButton()
        }
        return
    }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(DsSpace.sm)) {
        if (full) DsIconButton(DsIcon.Close, onDone, name = "Close the review", shortcut = "Esc")
        Text("Card ${index + 1} of ${session.size}", style = DsType.bodyStrong, color = c.onSurface)
        Box(Modifier.weight(1f).height(4.dp).background(c.surfaceSunken, DsShape.full)) {
            Box(Modifier.fillMaxWidth(index.toFloat() / session.size).fillMaxHeight().background(c.accent, DsShape.full))
        }
        DsIconButton(if (full) DsIcon.ChevronDown else DsIcon.Expand, { ctx.app.settings.updateReviewFull(!full); if (full) openStudy(ctx, 1) }, name = if (full) "Review in the panel" else "Review in the full window")
    }
    if (full) BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
        // Question and answer beside each other in a wide window, below each other in a tall one; the question alone has all the room.
        val side = maxWidth > maxHeight; val gap = DsSpace.md
        // The card is the piece of paper itself, as large as fits, without empty bars around it.
        @Composable fun one(at: CardSide, m: Modifier) = BoxWithConstraints(m, Alignment.Center) {
            val k = minOf(maxWidth.value / at.w, maxHeight.value / at.h).takeIf { it.isFinite() && it > 0f } ?: 1f
            PageRegion(e, at, Modifier.size((at.w * k).dp, (at.h * k).dp))
        }
        if (!showBack) key(index) { one(card.front, Modifier.fillMaxSize().appear(8.dp)) } else if (side) Row(Modifier.fillMaxSize(), Arrangement.spacedBy(gap)) { one(card.front, Modifier.weight(1f).fillMaxHeight()); key(index) { one(card.back, Modifier.weight(1f).fillMaxHeight().appear(8.dp)) } }
        else Column(Modifier.fillMaxSize(), Arrangement.spacedBy(gap)) { one(card.front, Modifier.weight(1f).fillMaxWidth()); key(index) { one(card.back, Modifier.weight(1f).fillMaxWidth().appear(8.dp)) } }
    } else Region(e, card.front)
    if (showBack) {
        if (!full) Region(e, card.back)
        var ratingsPlaced by remember(index) { mutableStateOf(false) }
        // The rating group is an inert focus target, not a default rating.
        FlowRow(
            Modifier.bringIntoViewRequester(ratingsInView)
                .onGloballyPositioned {
                    if (it.isAttached && it.size.width > 0 && it.size.height > 0) ratingsPlaced = true
                }
                .focusRequester(ratingFocus).onFocusChanged { ratingAnchorFocused = it.isFocused }
                .onPreviewKeyEvent { event ->
                    ratingAnchorFocused && (event.key == Key.Enter || event.key == Key.NumPadEnter || event.key == Key.Spacebar)
                }
                .then(if (ratingAnchorFocused) Modifier.border(DsSize.focusStroke, c.focusRing, DsShape.small) else Modifier)
                .focusable().semantics { paneTitle = Words.say("Rating controls") },
            horizontalArrangement = Arrangement.spacedBy(DsSpace.sm),
        ) {
            val shown = index
            // [shown] guards a held key or a second tap that arrives after the next card came up.
            if (full) Row(Modifier.widthIn(max = 560.dp).fillMaxWidth(), Arrangement.spacedBy(DsSpace.sm)) {
                for (g in Grade.entries) {
                    val time = Srs.label(Srs.nextInterval(card, g))
                    DsTarget(
                        name = "${g.name} · $time", onClick = { if (index == shown) answer(g) }, modifier = Modifier.weight(1f), shortcut = "${g.ordinal + 1}", tooltip = false, fillWidth = true,
                        shape = DsShape.small, visualHeight = 52.dp, look = { i -> DsLook(stateColor(c.surfaceRaised, c.onSurface, i), c.outline, 1.dp) },
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(g.name, style = DsType.bodyStrong, color = c.onSurface, maxLines = 1)
                            Text(time, style = DsType.caption, color = c.onSurfaceMuted, maxLines = 1)
                        }
                    }
                }
            } else for (g in Grade.entries) {
                DsButton("${g.name} · ${Srs.label(Srs.nextInterval(card, g))}", { if (index == shown) answer(g) }, shortcut = "${g.ordinal + 1}")
            }
        }
        // A newly composed group can receive focus before its scroll coordinates are ready.
        LaunchedEffect(index, ratingsPlaced) {
            if (!ratingsPlaced) return@LaunchedEffect
            if (handoffFocus) ratingFocus.requestFocus()
            if (compact) ratingsInView.bringIntoView()
        }
    } else {
        DsButton("Show answer", {
            handoffFocus = revealFocused
            showBack = true
        }, modifier = Modifier.onFocusChanged { revealFocused = it.isFocused }, kind = DsButtonKind.Primary, shortcut = "Space")
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(DsSpace.sm)) {
        DsButton("End review", onDone, kind = DsButtonKind.Quiet)
        if (answers.isNotEmpty()) undoButton()
    }
}

/** The notebook with the most cards due, other than [here], or null (also while it is being looked up). */
@Composable
private fun rememberNextDue(app: AppState, here: String): Pair<app.anotelly.core.storage.NotebookSummary, Int>? {
    val next by produceState<Pair<app.anotelly.core.storage.NotebookSummary, Int>?>(null, app, here) {
        value = try {
            val now = app.clock()
            app.onStore {
                val books = notebooks().filter { it.id != here }
                val due = dueCounts(books.map { it.id }, now)
                books.maxByOrNull { due[it.id] ?: 0 }?.let { b -> due[b.id]?.takeIf { it > 0 }?.let { b to it } }
            }
        } catch (cancel: kotlinx.coroutines.CancellationException) { throw cancel } catch (_: Exception) { null }
    }
    return next
}

@Composable
private fun Region(e: EditorState, side: CardSide) = PageRegion(e, side, Modifier.fillMaxWidth().height(160.dp))

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun StudyTimer(app: AppState, onFocusMode: (() -> Unit)?) {
    val f = app.focus
    val c = Ds.colors
    @Suppress("UNUSED_EXPRESSION") f.now
    DeskGroup {
    Text(f.phase.label, style = DsType.bodyStrong, color = c.onSurface)
    Text(PomodoroTimer.format(f.remaining), style = DsType.section.copy(fontSize = DsType.section.fontSize * 2.5f, lineHeight = DsType.section.lineHeight * 2.5f), color = c.onSurface)
    Explain("Session ${f.completedInCycle + if (f.phase == FocusPhase.Work) 1 else 0} of ${f.config.longEvery} before a long break")
    FlowRow(horizontalArrangement = Arrangement.spacedBy(DsSpace.sm)) {
        DsButton(if (f.running) "Pause" else if (f.active) "Resume" else "Start", { if (f.running) f.pause() else f.start() }, kind = DsButtonKind.Primary)
        DsButton("Skip", { f.skip() })
        DsButton("Reset", { f.reset() }, enabled = f.active)
    }
    if (onFocusMode != null) {
        DsButton("Start Focus mode", onFocusMode, icon = DsIcon.Visible)
        Help("Focus mode hides the toolbars; only the page stays. Esc brings them back. The timer keeps running.")
    } else Help("The timer keeps running while you write. Focus mode is in a notebook, under More.")
    }
    DeskGroup {
    PopDisclosure("Lengths") {
        val cfg = f.config
        TimerStepper("Focus", cfg.workMin, 5, 180, 5, "min") { f.updateConfig(cfg.copy(workMin = it)) }
        TimerStepper("Short break", cfg.shortMin, 1, 60, 1, "min") { f.updateConfig(cfg.copy(shortMin = it)) }
        TimerStepper("Long break", cfg.longMin, 5, 90, 5, "min") { f.updateConfig(cfg.copy(longMin = it)) }
        TimerStepper("Long break after", cfg.longEvery, 2, 12, 1, "sessions") { f.updateConfig(cfg.copy(longEvery = it)) }
    }
    val today = FocusToday.of(f.log, startOfLocalDay(app.clock()))
    Text("Today: ${today.sessions} focus session${if (today.sessions == 1) "" else "s"}, ${today.minutes} min", style = DsType.body, color = c.onSurface)
    if (f.log.isNotEmpty()) PopDisclosure("Past sessions") {
        for (s in f.log.takeLast(30).reversed()) {
            Explain("${formatDate(s.end)} · ${s.phase.label} · ${s.minutes.toInt()} of ${s.plannedMin} min" + if (s.completed) "" else " (stopped early)")
        }
    }
    }
}

@Composable
private fun TimerStepper(label: String, value: Int, min: Int, max: Int, step: Int, unit: String, onChange: (Int) -> Unit) {
    val c = Ds.colors
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = DsType.body, color = c.onSurface, modifier = Modifier.weight(1f))
        DsIconButton(DsIcon.Remove, { onChange((value - step).coerceAtLeast(min)) }, name = "Less: $label", enabled = value > min)
        Text("$value $unit", style = DsType.body, color = c.onSurface)
        DsIconButton(DsIcon.Add, { onChange((value + step).coerceAtMost(max)) }, name = "More: $label", enabled = value < max)
    }
}
