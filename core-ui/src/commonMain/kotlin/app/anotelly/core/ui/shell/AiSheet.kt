package app.anotelly.core.ui.shell

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.*
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.anotelly.core.ui.*
import app.anotelly.core.ui.ai.*
import app.anotelly.core.ui.design.*
import kotlinx.coroutines.launch

/** The AI study helper beside the page (docs/features/ai-study.md). */
@Composable
internal fun AiSheet(layout: ShellLayout, ctx: ShellContext, modifier: Modifier, maxHeight: Dp) {
    val app = ctx.app; val e = ctx.editor; val ai = app.ai
    LaunchedEffect(e.notebookId) { ai.open(e.notebookId) }
    var setUp by remember { mutableStateOf(false) }
    // Notes of a locked notebook leave the device only after a clear yes.
    var allowed by remember(e.notebookId) { mutableStateOf(!app.vault.isProtected(e.notebookId)) }
    SheetFrame(
        "AI study helper", layout, ctx, modifier, maxHeight, onClose = { ctx.shell.aiOpen = false }, onBack = if (setUp) ({ setUp = false }) else null, fraction = 0.75f, width = 380.dp,
        headerActions = {
            if (!setUp && ai.lines.isNotEmpty()) DsIconButton(DsIcon.Delete, { ai.clear() }, name = "Clear this talk")
            if (!setUp) DsIconButton(DsIcon.Settings, { setUp = true }, name = "AI settings")
        },
    ) {
        when {
            setUp -> SheetScroll(fade = true) { AiSetup(ctx) { setUp = false } }
            !allowed -> SheetScroll { DeskGroup {
                Text("This notebook is locked. What you ask about it is sent to the AI you choose, outside this device.", style = DsType.body, color = Ds.colors.onSurface)
                DsButton("Use AI with this notebook", { allowed = true }, kind = DsButtonKind.Primary)
            } }
            !ai.ready -> SheetScroll(fade = true) { AiWelcome(ctx) { setUp = true } }
            ai.game != null -> SheetScroll { QuizView(ctx, ai.game!!) }
            ai.cards != null -> SheetScroll(fade = true) { CardsView(ctx, ai.cards!!) }
            else -> Talk(ctx)
        }
    }
}

/** The subscription way: the question goes to the AI's own website, where the user is signed in. */
private class AiSite(val label: String, val url: String)
private val AI_SITES = listOf(AiSite("ChatGPT", "https://chatgpt.com/"), AiSite("Claude", "https://claude.ai/new"), AiSite("Gemini", "https://gemini.google.com/app"))

private fun onWebsite(ctx: ShellContext, site: AiSite, ask: String) {
    val app = ctx.app
    app.launch {
        val n = AiNotes.gather(app, ctx.editor, app.ai.scope); val copy = app.capture.writeMarker
        if (copy == null) { app.message = "Copying is not available here."; return@launch }
        copy(AiStudy.withNotes(ask, n.words, n.name)); app.web.open(site.url); ctx.shell.webOpen = true
        app.message = "The question and your notes are copied. Paste them into ${site.label}."
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AiWelcome(ctx: ShellContext, setUp: () -> Unit) {
    val c = Ds.colors; val ai = ctx.app.ai; var task by remember { mutableStateOf(AiTask.Explain) }
    DeskGroup {
        PopLabel("With your subscription")
        Text("Use ChatGPT, Claude or Gemini with the account you already have. Anotelly copies the question and your notes and opens the website beside the page.", style = DsType.body, color = c.onSurface)
        ScopeRow(ctx)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(DsSpace.xs), verticalArrangement = Arrangement.spacedBy(DsSpace.xs)) { for (t in WEB_TASKS) DsChip(t.label, task == t, { task = t }) }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(DsSpace.sm), verticalArrangement = Arrangement.spacedBy(DsSpace.xs)) { for (s in AI_SITES) DsButton("Ask ${s.label}", { onWebsite(ctx, s, task.ask) }) }
        PasteAnswer(ctx)
    }
    DeskGroup {
        PopLabel("Answers right here")
        Text("With an API key${if (ctx.app.pointerName == "Mouse") ", or free with Ollama on your own computer," else ""} answers appear beside the page, with quizzes and flashcards made from your notes. A key is separate from a subscription and is paid by use.", style = DsType.body, color = c.onSurface)
        DsButton("Set up", setUp, kind = DsButtonKind.Primary, icon = DsIcon.Spark)
    }
    Text("Notes are sent only when you press a button here, and only the part you choose.", style = DsType.caption, color = c.onSurfaceMuted)
}
private val WEB_TASKS = AiTask.entries.filter { it.ask.isNotEmpty() }

/** What was copied on a website goes on the page. */
@Composable
private fun PasteAnswer(ctx: ShellContext) {
    @Suppress("DEPRECATION") val clip = androidx.compose.ui.platform.LocalClipboardManager.current
    DsButton("Put copied answer on the page", { val t = clip.getText()?.text.orEmpty(); if (t.isBlank()) ctx.app.message = "Copy the answer on the website first." else if (ctx.editor.putText(AiStudy.plain(t))) ctx.app.message = "The answer is on the page." }, kind = DsButtonKind.Quiet, icon = DsIcon.Paste)
}

/** What the AI gets of the notes: always in sight, never a surprise. */
@Composable
private fun ScopeRow(ctx: ShellContext) {
    val ai = ctx.app.ai; val has = ctx.editor.liveSelection() != null
    Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(DsSpace.xs), Alignment.CenterVertically) {
        for (s in AiScope.entries) DsChip(s.label, ai.scope == s, { ai.scope = s }, enabled = s != AiScope.Selection || has)
        if (ctx.app.capture.renderSelection != null) DsChip("Picture too", ai.picture, { ai.updatePicture(!ai.picture) }, leadingIcon = DsIcon.Image)
    }
}

@Composable
private fun ColumnScope.Talk(ctx: ShellContext) {
    val ai = ctx.app.ai; val e = ctx.editor; val c = Ds.colors; val list = rememberLazyListState(); var typed by remember { mutableStateOf("") }
    LaunchedEffect(ai.lines.size, ai.lines.lastOrNull()?.text?.length?.div(160)) { if (ai.lines.isNotEmpty() && (ai.busy || !list.canScrollForward)) list.scrollToItem(ai.lines.lastIndex, Int.MAX_VALUE / 2) }
    fun send() { val t = typed.trim(); if (t.isNotEmpty() && !ai.busy) { ai.ask(e, t); typed = "" } }
    if (ai.lines.isEmpty()) Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = DsSpace.md, vertical = DsSpace.sm), Arrangement.spacedBy(DsSpace.sm)) {
        Text("What do you want to understand?", style = DsType.section, color = c.onSurface)
        for (row in AiTask.entries.chunked(2)) Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(DsSpace.sm)) { for (t in row) DsButton(t.label, { ai.task(e, t) }, Modifier.weight(1f), enabled = !ai.busy) }
        Text("Or ask anything below. The AI can be wrong: check what matters.", style = DsType.caption, color = c.onSurfaceMuted)
    } else LazyColumn(Modifier.weight(1f).fillMaxWidth().padding(horizontal = DsSpace.md), list, verticalArrangement = Arrangement.spacedBy(DsSpace.sm), contentPadding = PaddingValues(vertical = DsSpace.sm)) {
        itemsIndexed(ai.lines) { i, l -> Bubble(ctx, l, last = i == ai.lines.lastIndex) }
    }
    if (ai.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
    ai.trouble?.let { t ->
        Row(Modifier.fillMaxWidth().padding(horizontal = DsSpace.md, vertical = DsSpace.xs).semantics { liveRegion = LiveRegionMode.Polite }, verticalAlignment = Alignment.CenterVertically) {
            Text(t, style = DsType.body, color = c.danger, modifier = Modifier.weight(1f)); DsButton("Try again", { ai.retry() }, kind = DsButtonKind.Quiet)
        }
    }
    Column(Modifier.fillMaxWidth().padding(DsSpace.md, DsSpace.xs, DsSpace.md, DsSpace.md), Arrangement.spacedBy(DsSpace.xs)) {
        ScopeRow(ctx)
        if (ai.lines.isNotEmpty()) Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(DsSpace.xs)) { for (t in AiTask.entries) DsChip(t.label, false, { ai.task(e, t) }, enabled = !ai.busy, choice = false) }
        Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(DsSpace.xs)) {
            BasicTextField(
                typed, { typed = it.take(8000) }, textStyle = DsType.body.copy(color = c.onSurface), cursorBrush = SolidColor(c.accent), maxLines = 6,
                modifier = Modifier.weight(1f).leavesWithKeyboard().tracksTyping(ctx.shell).semantics { contentDescription = Words.say("Your question") }.onPreviewKeyEvent { k -> if (k.type == KeyEventType.KeyDown && k.key == Key.Enter && !k.isShiftPressed) { send(); true } else false },
                decorationBox = { inner -> Box(Modifier.fillMaxWidth().heightIn(min = DsSize.touch).background(c.surfaceSunken, DsShape.small).border(1.dp, c.outline, DsShape.small).padding(DsSpace.sm), contentAlignment = Alignment.CenterStart) { if (typed.isEmpty()) Text("Ask about ${ai.scope.label.lowercase().let { if (it == "no notes") "anything" else it }}", style = DsType.body, color = c.onSurfaceMuted); inner() } },
            )
            if (ai.busy) DsIconButton(DsIcon.Stop, { ai.stop() }, name = "Stop") else DsIconButton(DsIcon.ArrowUp, ::send, name = "Ask", enabled = typed.isNotBlank())
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Bubble(ctx: ShellContext, l: AiLine, last: Boolean) {
    val c = Ds.colors; val shape = RoundedCornerShape(14.dp)
    Column(Modifier.fillMaxWidth(), horizontalAlignment = if (l.mine) Alignment.End else Alignment.Start) {
        Column(Modifier.widthIn(max = 520.dp).background(if (l.mine) c.accentSoft else c.surface, shape).then(if (l.mine) Modifier else Modifier.border(1.dp, c.outline, shape)).padding(DsSpace.sm + 4.dp)) {
            if (l.text.isEmpty()) Text("Reading and thinking…", style = DsType.body, color = c.onSurfaceMuted) else SelectionContainer { if (l.mine) Verbatim(l.text, style = DsType.body, color = c.onSurface) else RichText(l.text, c.onSurface) }
        }
        if (l.mine && l.about.isNotEmpty()) Text(l.about, style = DsType.caption, color = c.onSurfaceMuted)
        if (!l.mine && l.text.isNotEmpty() && !(last && ctx.app.ai.busy)) FlowRow(horizontalArrangement = Arrangement.spacedBy(DsSpace.xs)) {
            DsButton("Put on page", { if (ctx.editor.putText(AiStudy.plain(l.text))) ctx.app.message = "The answer is on the page. Undo takes it back." }, kind = DsButtonKind.Quiet)
            ctx.app.capture.writeMarker?.let { copy -> DsButton("Copy", { copy(AiStudy.plain(l.text)); ctx.app.message = "Copied." }, kind = DsButtonKind.Quiet) }
        }
    }
}

@Composable
private fun QuizView(ctx: ShellContext, g: QuizGame) {
    val c = Ds.colors; val ai = ctx.app.ai
    if (g.done) DeskGroup {
        Text("${g.right} of ${g.questions.size} right", style = DsType.title, color = c.onSurface)
        Text(if (g.wrong.isEmpty()) "Everything right. Well done." else "Look at these again:", style = DsType.body, color = c.onSurfaceMuted)
        for (q in g.wrong) { Verbatim(q.question, style = DsType.bodyStrong, color = c.onSurface); Verbatim(q.options[q.right] + if (q.why.isBlank()) "" else ". ${q.why}", style = DsType.body, color = c.onSurface) }
        if (g.wrong.isNotEmpty()) DsButton("Make flashcards of these", { val n = ctx.editor.putCards(g.wrong.map { CardText(it.question, it.options[it.right]) }); ctx.app.message = "Flashcards added on $n new ${if (n == 1) "page" else "pages"}."; ai.game = null })
        Row(horizontalArrangement = Arrangement.spacedBy(DsSpace.sm)) { DsButton("New quiz", { ai.game = null; ai.task(ctx.editor, AiTask.Quiz) }, kind = DsButtonKind.Primary); DsButton("Done", { ai.game = null }, kind = DsButtonKind.Quiet) }
    } else DeskGroup {
        val q = g.questions[g.at]; val p = g.picked
        Text("Question ${g.at + 1} of ${g.questions.size}", style = DsType.caption, color = c.onSurfaceMuted)
        Verbatim(q.question, style = DsType.section, color = c.onSurface)
        for ((i, o) in q.options.withIndex()) {
            val good = p != null && i == q.right; val bad = p == i && i != q.right
            DsTarget(name = o + if (good) ", right" else if (bad) ", wrong" else "", onClick = { g.pick(i) }, enabled = p == null || good || bad, shape = DsShape.small, visualHeight = DsSize.touch, tooltip = false, modifier = Modifier.fillMaxWidth().border(if (good || bad) 2.dp else 1.dp, if (good) c.accent else if (bad) c.danger else c.outline, DsShape.small), look = { s -> DsLook(stateColor(if (good) c.accentSoft else c.surfaceRaised, c.onSurface, s)) }) {
                Row(Modifier.fillMaxWidth().padding(DsSpace.sm), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(DsSpace.sm)) { Verbatim(o, style = DsType.body, color = c.onSurface, modifier = Modifier.weight(1f)); if (good) DsIconImage(DsIcon.Check, c.accent, Modifier.size(20.dp)) else if (bad) DsIconImage(DsIcon.Close, c.danger, Modifier.size(20.dp)) }
            }
        }
        if (p != null) { if (q.why.isNotBlank()) Verbatim(q.why, style = DsType.body, color = c.onSurfaceMuted); DsButton(if (g.at == g.questions.lastIndex) "See result" else "Next", { g.next() }, kind = DsButtonKind.Primary) }
        DsButton("Leave the quiz", { ai.game = null }, kind = DsButtonKind.Quiet)
    }
}

@Composable
private fun CardsView(ctx: ShellContext, list: List<CardText>) {
    val c = Ds.colors; val ai = ctx.app.ai; val off = remember(list) { mutableStateListOf<Int>() }
    Row(horizontalArrangement = Arrangement.spacedBy(DsSpace.sm)) {
        DsButton("Add ${list.size - off.size} to the notebook", { val n = ctx.editor.putCards(list.filterIndexed { i, _ -> i !in off }); ai.cards = null; ctx.app.message = "Flashcards added on $n new ${if (n == 1) "page" else "pages"} after this one. Review them in Study." }, kind = DsButtonKind.Primary, enabled = off.size < list.size)
        DsButton("Leave", { ai.cards = null }, kind = DsButtonKind.Quiet)
    }
    for ((i, k) in list.withIndex()) DeskGroup {
        Row(verticalAlignment = Alignment.CenterVertically) { Verbatim(k.front, style = DsType.bodyStrong, color = c.onSurface, modifier = Modifier.weight(1f)); DsChip("Add", i !in off, { if (i in off) off -= i else off += i }) }
        Verbatim(k.back, style = DsType.body, color = c.onSurface)
    }
}

/** Which AI, its key and model, and how it answers. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AiSetup(ctx: ShellContext, done: () -> Unit) {
    val ai = ctx.app.ai; val c = Ds.colors; val s = ai.service; val go = rememberCoroutineScope(); val uri = LocalUriHandler.current
    var key by remember(s) { mutableStateOf("") }; var address by remember(s) { mutableStateOf(ai.account.address) }
    var models by remember(s) { mutableStateOf<List<String>>(emptyList()) }; var busy by remember(s) { mutableStateOf(false) }; var note by remember(s) { mutableStateOf<String?>(null) }; var bad by remember(s) { mutableStateOf(false) }
    fun look() { busy = true; note = null; go.launch { try { models = ai.models(); bad = models.isEmpty(); note = if (bad) "It answered, but listed no models." else "It works. Choose a model." } catch (x: AiTrouble) { bad = true; note = x.message } finally { busy = false } } }
    DeskGroup {
        PopLabel("Which AI")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(DsSpace.xs), verticalArrangement = Arrangement.spacedBy(DsSpace.xs)) { for (a in AiService.entries) if (a != AiService.Ollama || ctx.app.pointerName == "Mouse") DsChip(a.label, a == s, { ai.use(a) }) }
        Text(s.help, style = DsType.body, color = c.onSurface)
        if (s.keyPage.isNotEmpty()) DsButton(if (s == AiService.Ollama) "Get Ollama" else "Where to get a key", { runCatching { uri.openUri(s.keyPage) } }, kind = DsButtonKind.Quiet, icon = DsIcon.Link)
        if (s == AiService.Other || s == AiService.Ollama) ShellField(address, { address = it; }, "Address", ctx.shell, Modifier.fillMaxWidth(), onDone = { ai.updateAddress(address) })
        if (s != AiService.Ollama) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(DsSpace.sm)) {
                BasicTextField(key, { key = it.take(400) }, singleLine = true, visualTransformation = PasswordVisualTransformation(), textStyle = DsType.body.copy(color = c.onSurface), cursorBrush = SolidColor(c.accent), modifier = Modifier.weight(1f).leavesWithKeyboard().tracksTyping(ctx.shell).semantics { contentDescription = Words.say("Key for ${s.label}") }, decorationBox = { inner -> Box(Modifier.fillMaxWidth().heightIn(min = DsSize.touch).background(c.surfaceSunken, DsShape.small).border(1.dp, c.outline, DsShape.small).padding(DsSpace.sm), contentAlignment = Alignment.CenterStart) { if (key.isEmpty()) Text(if (ai.hasKey()) "A key is saved" else "Paste your key", style = DsType.body, color = c.onSurfaceMuted); inner() } })
                DsButton("Save", { ai.updateAddress(address); ai.updateKey(key); key = ""; look() }, kind = DsButtonKind.Primary, enabled = key.isNotBlank())
            }
            if (ai.hasKey()) DsButton("Remove the key", { ai.updateKey(""); models = emptyList(); note = "The key is deleted from this device." ; bad = false }, kind = DsButtonKind.Quiet)
            Text("The key is locked by ${if (ctx.app.pointerName == "Mouse") "Windows" else "Android"} for you alone, and goes only to ${s.label}.", style = DsType.caption, color = c.onSurfaceMuted)
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(DsSpace.sm)) {
            DsButton(if (busy) "Asking…" else "Test and list models", { ai.updateAddress(address); look() }, enabled = !busy && (ai.hasKey() || !s.needsKey))
            if (ai.ready) DsButton("Start", done, kind = DsButtonKind.Primary)
        }
        note?.let { Text(it, style = DsType.body, color = if (bad) c.danger else c.onSurface, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }) }
        PopLabel("Model")
        ShellField(ai.account.model, { ai.updateModel(it) }, "Model", ctx.shell, Modifier.fillMaxWidth())
        if (models.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(DsSpace.xs), verticalArrangement = Arrangement.spacedBy(DsSpace.xs)) { for (m in models.take(40)) DsChip(m, m == ai.account.model, { ai.updateModel(m) }) }
    }
    DeskGroup {
        PopLabel("Answers")
        DsSegmented(AiDepth.entries.map { it.label }, ai.depth.ordinal, { ai.updateDepth(AiDepth.entries[it]) })
        ShellField(ai.language, { ai.updateLanguage(it) }, "Answer in this language (empty: as you ask)", ctx.shell, Modifier.fillMaxWidth())
        ShellField(ai.own, { ai.updateOwn(it) }, "About you, for example: class 12, preparing for NEET", ctx.shell, Modifier.fillMaxWidth())
    }
}
