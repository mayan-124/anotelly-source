package app.anotelly.core.ui.ai

import androidx.compose.runtime.*
import app.anotelly.core.ink.recognition.HandwritingReader
import app.anotelly.core.ink.recognition.InkSegmenter
import app.anotelly.core.ink.recognition.ModelState
import app.anotelly.core.model.*
import app.anotelly.core.model.oplog.HistoryKind
import app.anotelly.core.model.oplog.Operation
import app.anotelly.core.storage.LineHttp
import app.anotelly.core.storage.SecretBox
import app.anotelly.core.ui.*
import kotlinx.coroutines.*
import kotlinx.serialization.json.*
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi

/** One line of the talk as it is shown. */
class AiLine(val mine: Boolean, text: String, /** What was asked with it: the notes' name. */ val about: String = "", /** What the service got; the shown [text] is shorter. */ val sent: String = text, val picture: AiPicture? = null) {
    var text by mutableStateOf(text)
}

/** A quiz being played. */
@Stable
class QuizGame(val questions: List<QuizQuestion>) {
    var at by mutableIntStateOf(0); var picked by mutableStateOf<Int?>(null); val wrong = mutableStateListOf<QuizQuestion>()
    val right get() = at + (if (picked != null) 1 else 0) - wrong.size
    val done get() = at >= questions.size
    fun pick(i: Int) { if (picked == null && !done) { picked = i; if (i != questions[at].right) wrong += questions[at] } }
    fun next() { picked = null; at++ }
}

/** The AI study helper (docs/features/ai-study.md). UI thread. */
@OptIn(ExperimentalEncodingApi::class)
@Stable
class AiState(private val app: AppState) {
    /** Given by the platform; without them the helper is not offered. */
    var net: LineHttp? = null
    var box: SecretBox? = null
    val available get() = net != null && box != null

    var service by mutableStateOf(AiService.Claude); private set
    private var accounts by mutableStateOf(AiService.entries.associateWith { AiAccount(it) })
    private var sealed by mutableStateOf(emptyMap<AiService, String>())
    var depth by mutableStateOf(AiDepth.Normal); private set
    var language by mutableStateOf(""); private set
    var own by mutableStateOf(""); private set
    var picture by mutableStateOf(false); private set
    var scope by mutableStateOf(AiScope.Page)

    val account get() = accounts.getValue(service)
    fun hasKey(s: AiService = service) = s in sealed
    /** A question can be asked now. */
    val ready get() = available && (hasKey() || !service.needsKey) && account.model.isNotBlank()

    val lines = mutableStateListOf<AiLine>()
    var busy by mutableStateOf(false); private set
    var trouble by mutableStateOf<String?>(null)
    var game by mutableStateOf<QuizGame?>(null)
    var cards by mutableStateOf<List<CardText>?>(null)
    private var job: Job? = null
    private var again: (() -> Unit)? = null
    private var book: String? = null

    // ---- settings ----
    internal fun loadFrom(text: String?) {
        val o = text?.let { runCatching { Json.parseToJsonElement(it).jsonObject }.getOrNull() } ?: return
        fun s(k: String) = (o[k] as? JsonPrimitive)?.contentOrNull
        service = AiService.of(s("service")) ?: service; depth = AiDepth.entries.firstOrNull { it.name == s("depth") } ?: depth; language = s("language").orEmpty(); own = s("own").orEmpty(); picture = s("picture") == "true"
        accounts = AiService.entries.associateWith { a -> AiAccount(a, s("${a.id}.model") ?: a.model, s("${a.id}.address") ?: a.address) }
        sealed = AiService.entries.mapNotNull { a -> s("${a.id}.key")?.takeIf { it.isNotEmpty() }?.let { a to it } }.toMap()
    }
    private fun save() = app.settings.saveRaw(KEY, buildJsonObject {
        put("service", service.id); put("depth", depth.name); put("language", language); put("own", own); put("picture", picture.toString())
        for ((s, a) in accounts) { put("${s.id}.model", a.model); put("${s.id}.address", a.address); sealed[s]?.let { put("${s.id}.key", it) } }
    }.toString())
    fun use(s: AiService) { service = s; trouble = null; save() }
    fun updateModel(m: String) { accounts = accounts + (service to account.copy(model = m.trim())); save() }
    /** A key belongs to the address it was entered for: another address starts without one. */
    fun updateAddress(a: String) { if (a.trim() != account.address) { accounts = accounts + (service to account.copy(address = a.trim())); sealed = sealed - service; save() } }
    fun updateDepth(d: AiDepth) { depth = d; save() }
    fun updateLanguage(l: String) { language = l.take(40); save() }
    fun updateOwn(t: String) { own = t.take(1500); save() }
    fun updatePicture(p: Boolean) { picture = p; save() }
    fun updateKey(k: String) {
        val b = box ?: return
        sealed = if (k.isBlank()) sealed - service else runCatching { sealed + (service to Base64.encode(b.seal(k.trim().encodeToByteArray()))) }.getOrElse { app.message = "The key could not be stored safely, so it was not kept."; return }
        save()
    }
    private fun key(): String = sealed[service]?.let { s -> runCatching { box?.open(Base64.decode(s))?.decodeToString() }.getOrNull() }.orEmpty()

    /** The models the service offers to this key. */
    suspend fun models(): List<String> = AiClient(net ?: return emptyList()).models(account, key())

    // ---- the talk ----
    /** Shows the talk of [id]; the one before is saved. */
    fun open(id: String) {
        if (book == id) return
        stop(); book = id; lines.clear(); game = null; cards = null; trouble = null
        app.launch { val t = app.onStore { getSetting(CHAT + id) }; if (book == id && lines.isEmpty()) lines += read(t) }
    }
    private fun read(t: String?): List<AiLine> = runCatching { Json.parseToJsonElement(t.orEmpty()).jsonArray.map { it.jsonObject }.map { AiLine(it.said("mine") == "true", it.said("text"), it.said("about")) } }.getOrDefault(emptyList())
    private fun JsonObject.said(k: String) = (this[k] as? JsonPrimitive)?.contentOrNull.orEmpty()
    private fun keep() {
        val id = book ?: return
        // What was said about a locked notebook is not written down.
        if (app.vault.isProtected(id)) return
        app.settings.saveRaw(CHAT + id, buildJsonArray { for (l in lines.takeLast(40)) addJsonObject { put("mine", l.mine.toString()); put("text", l.text.take(12_000)); put("about", l.about) } }.toString())
    }
    fun clear() { stop(); lines.clear(); game = null; cards = null; trouble = null; keep() }
    fun stop() { job?.cancel(); job = null; busy = false }
    fun retry() { again?.invoke() }

    private fun history(): List<AiTurn> {
        // Turns must go to and fro and begin with a question; the newest matter most.
        val out = ArrayList<AiTurn>()
        for (l in lines.takeLast(16)) { if (l.text.isBlank()) continue; val t = AiTurn(l.mine, l.sent.ifEmpty { l.text }.let { s -> if (l.mine) s else l.text }, l.picture); if (out.lastOrNull()?.mine == t.mine) out[out.lastIndex] = t else if (out.isNotEmpty() || t.mine) out += t }
        return out
    }

    fun task(e: EditorState, t: AiTask) = when (t) {
        AiTask.Quiz -> ask(e, "Quiz me", AiStudy.quiz(6), t)
        AiTask.Cards -> ask(e, "Make flashcards", AiStudy.cards(12), t)
        AiTask.Translate -> ask(e, "Translate" + language.let { if (it.isBlank()) " into English" else " into $it" }, "Translate the notes into ${language.ifBlank { "English" }}. Keep the order and the meaning; give hard terms in brackets in the original language.", t)
        else -> ask(e, t.label, t.ask, t)
    }

    /** Asks [say] about the chosen notes; [shown] is what stands in the talk. */
    fun ask(e: EditorState, shown: String, say: String = shown, task: AiTask? = null) {
        if (busy || shown.isBlank()) return
        val client = AiClient(net ?: return)
        trouble = null; cards = null; game = null; busy = true
        again = { again = null; if (lines.lastOrNull()?.mine == false) lines.removeAt(lines.lastIndex); if (lines.lastOrNull()?.mine == true) lines.removeAt(lines.lastIndex); ask(e, shown, say, task) }
        job = app.launch {
            var answer: AiLine? = null
            try {
                val notes = AiNotes.gather(app, e, scope)
                if (scope != AiScope.Nothing && notes.words.isBlank() && !picture) throw AiTrouble(if (scope == AiScope.Selection) "Select something with the Lasso first, or choose This page." else "There is nothing to read here yet. Write something, or switch on \"Send a picture too\" for drawings.")
                val pic = if (picture && scope != AiScope.Nothing) AiNotes.picture(app, e, scope) else null
                if (scope != AiScope.Nothing && notes.words.isBlank() && pic == null) throw AiTrouble("The notes could not be read.")
                val about = notes.name + if (pic != null) " + picture" else ""
                lines += AiLine(true, shown, about, AiStudy.withNotes(say, notes.words, notes.name), pic)
                val structured = task == AiTask.Quiz || task == AiTask.Cards
                val line = AiLine(false, "", about); answer = line; if (!structured) lines += line
                val whole = StringBuilder()
                val end = client.ask(account, key(), AiStudy.system(depth, language, own), if (structured) listOf(AiTurn(true, lines.last().sent, pic)) else history()) { w -> whole.append(w); if (!structured) app.appScope.launch { if (busy && line in lines) line.text = whole.toString() } }
                if (structured) {
                    if (end == AiEnd.Declined) throw AiTrouble("${service.label} did not want to answer this. Ask it in another way.")
                    if (task == AiTask.Quiz) { val q = AiStudy.readQuiz(whole.toString()); if (q.isEmpty()) throw AiTrouble("The quiz could not be read. Try again."); game = QuizGame(q); lines += AiLine(false, "A quiz with ${q.size} questions.", about) }
                    else { val c = AiStudy.readCards(whole.toString()); if (c.isEmpty()) throw AiTrouble("The flashcards could not be read. Try again."); cards = c; lines += AiLine(false, "${c.size} flashcards, ready to be put into the notebook.", about) }
                } else {
                    line.text = whole.toString().trim()
                    if (end == AiEnd.TooLong) trouble = "The answer was cut off because it was too long. Ask \"Go on\"."
                    if (end == AiEnd.Declined) { if (line.text.isBlank()) lines -= line; trouble = "${service.label} did not want to answer this. Ask it in another way." }
                }
                keep()
            } catch (c: CancellationException) { answer?.let { if (it.text.isBlank()) lines -= it }; throw c } catch (x: AiTrouble) { answer?.let { if (it.text.isBlank()) lines -= it }; trouble = x.message } finally { if (isActive) busy = false }
        }
    }

    companion object { const val KEY = "ai"; const val CHAT = "ai.chat." }
}

/** What the helper reads of a notebook. */
internal object AiNotes {
    class Notes(val name: String, val words: String)

    suspend fun gather(app: AppState, e: EditorState, scope: AiScope): Notes = when (scope) {
        AiScope.Nothing -> Notes("", "")
        AiScope.Selection -> {
            val s = e.liveSelection()
            if (s == null) Notes("Selection", "") else Notes("Selection on page ${e.pages.indexOfFirst { it.id == s.pageId } + 1}", page(app, e.selectedStrokes(s), s.elementIds.mapNotNull { e.state.element(s.pageId, it) }))
        }
        AiScope.Page -> e.pages.getOrNull(e.viewport.currentPage).let { p -> if (p == null) Notes("", "") else Notes("Page ${e.viewport.currentPage + 1}", whole(app, e, p)) }
        AiScope.Notebook -> {
            val out = StringBuilder()
            for ((i, p) in e.pages.withIndex()) { val t = whole(app, e, p); if (t.isNotBlank()) out.append("[Page ${i + 1}]\n").append(t).append("\n\n"); if (out.length > AiStudy.MOST) break; yield() }
            // Said openly: the answer would otherwise seem to cover all of it.
            if (out.length > AiStudy.MOST) app.message = "This notebook is very long. The AI got its first part (${AiStudy.MOST / 1000},000 letters)."
            Notes(e.title.ifBlank { "Notebook" }, out.toString())
        }
    }

    private suspend fun whole(app: AppState, e: EditorState, p: PageInfo): String {
        val pdf = p.pdfPageIndex?.let { e.pdfTexts.load(it)?.text }.orEmpty().trim()
        return listOf(pdf, page(app, e.state.visibleStrokes(p.id), e.state.elements(p.id))).filter { it.isNotBlank() }.joinToString("\n")
    }

    /** Typed words, tables and handwriting of one page from top to bottom. */
    private suspend fun page(app: AppState, ink: List<Stroke>, elements: List<PageElement>): String {
        val rows = ArrayList<Pair<Rect, String>>()
        for (x in elements) if (x.type != ElementKind.Bookmark && x.type != ElementKind.InkHeading) x.text?.takeIf { it.isNotBlank() }?.let { rows += x.bounds to it.trim() }
        val covered = elements.filter { it.type == ElementKind.InkText }.flatMap { it.strokeIds.orEmpty() }.toSet(); val hand = ink.filter { it.id !in covered && it.brush.brushId != BrushIds.HIGHLIGHTER && it.points.size > 0 }
        if (hand.isNotEmpty()) app.readLines(hand)?.let { rows += it }
        // Things that stand side by side are one line, read from left to right.
        val out = StringBuilder(); var last: Rect? = null
        for ((r, t) in rows.sortedWith(compareBy({ (it.first.top / 14f).toInt() }, { it.first.left }))) { if (out.isNotEmpty()) out.append(if (last != null && r.top < last.top + 10f && r.left > last.left) "   " else "\n"); out.append(t); last = r }
        return out.toString()
    }

    /** The page or the selection as a picture, at most about 1500 pixels on its longer side. */
    suspend fun picture(app: AppState, e: EditorState, scope: AiScope): AiPicture? {
        val draw = app.capture.renderSelection ?: return null
        val q = (if (scope == AiScope.Selection) e.selectionPictureRequest(2) else e.pages.getOrNull(e.viewport.currentPage)?.let { e.pagePictureRequest(it, 1500f) }) ?: return null
        return withContext(Dispatchers.Default) { runCatching { draw(q) }.getOrNull() }?.let(::AiPicture)
    }
}

/** Puts [text] on the page in view as a text box that fits it. */
internal fun EditorState.putText(text: String): Boolean {
    val t = text.trim().take(6000); if (t.isEmpty()) return false
    val at = placement() ?: return false; val page = state.page(at.id) ?: return false; val size = 13f; val w = minOf(page.width - 60f, 420f); val each = (w / (size * .5f)).toInt().coerceAtLeast(10)
    val h = minOf(t.lines().sumOf { maxOf(1, (it.length + each - 1) / each) } * size * 1.4f + 14f, page.height - 48f)
    val box = PageElement(newId(), ElementKind.Text.id, (at.x - w / 2).coerceIn(24f, page.width - w - 24f), (at.y - h / 2).coerceIn(24f, maxOf(24f, page.height - h - 24f)), w, h, text = t, color = tools.textColor, fontSize = size)
    perform(listOf(Operation.PutElement(at.id, box)), HistoryKind.Text, "Answer on the page"); tools.tool = Tool.Lasso; selection = Selection(at.id, emptySet(), setOf(box.id)); return true
}

/** New pages after the current one with [list] as question and answer beside each other, and a review card for each. One undo step. */
internal fun EditorState.putCards(list: List<CardText>, now: Long = session.clock()): Int { val before = pages.size; addCards(list, null, "Flashcards from the AI", now); return pages.size - before }

/** Like [putCards], but goes on below the cards of page [onto] while there is room. Returns the page of the last card. */
internal fun EditorState.addCards(list: List<CardText>, onto: String?, label: String, now: Long = session.clock()): String? {
    if (list.isEmpty()) return onto
    val size = state.meta.pageSize; val m = 32f; val gap = 14f; val w = (size.width - 2 * m - gap) / 2; val font = 12f; val each = (w / (font * .52f)).toInt().coerceAtLeast(8)
    fun tall(t: String) = t.lines().sumOf { maxOf(1, (it.length + each - 1) / each) } * font * 1.45f + 14f
    val ops = ArrayList<Operation>(); var page = onto?.let { state.page(it) }; val old = page?.id; var y = page?.let { p -> maxOf(state.elements(p.id).maxOfOrNull { it.y + it.h } ?: 0f, state.visibleStrokes(p.id).maxOfOrNull { it.bounds().bottom } ?: 0f, m - 12f) + 12f } ?: 0f
    var index = (page?.let { state.pageIndex(it.id) } ?: viewport.currentPage) + 1; var made = 0
    for (c in list) {
        val h = maxOf(tall(c.front), tall(c.back)).coerceIn(30f, size.height - 2 * m)
        if (page == null || y + h > page.height - m) { page = PageInfo(id = newId(), template = Template.Blank, width = size.width, height = size.height); ops += Operation.AddPage(page, index.coerceIn(0, pages.size + made)); index++; made++; y = m }
        val p = page
        fun box(x: Float, t: String) = PageElement(newId(), ElementKind.Text.id, x, y, w, h, text = t, color = 0xFF1F2328.toInt(), fontSize = font)
        val a = box(m, c.front); val b = box(m + w + gap, c.back)
        ops += Operation.PutElement(p.id, a); ops += Operation.PutElement(p.id, b)
        ops += Operation.PutCard(Flashcard(newId(), CardSide(p.id, a.x, a.y, a.w, a.h), CardSide(p.id, b.x, b.y, b.w, b.h), createdAt = now)); y += h + 12f
    }
    perform(ops, HistoryKind.Page, label); return page?.id ?: old
}
