package app.anotelly.core.ui

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.anotelly.core.ink.recognition.HandMemory
import app.anotelly.core.ink.recognition.InkMetrics
import app.anotelly.core.ink.recognition.InkNet
import app.anotelly.core.ink.recognition.InkReader
import app.anotelly.core.ink.recognition.InkSegmenter
import app.anotelly.core.ink.recognition.ModelState
import app.anotelly.core.ink.recognition.ReadWord
import app.anotelly.core.ink.recognition.ReaderWeights
import app.anotelly.core.ink.recognition.RecognitionRequest
import app.anotelly.core.ink.recognition.Typesetter
import app.anotelly.core.ink.recognition.WordPrices
import app.anotelly.core.ink.recognition.isNumberOrSymbol
import app.anotelly.core.model.BrushIds
import app.anotelly.core.model.ElementKind
import app.anotelly.core.model.Rect
import app.anotelly.core.model.Stroke
import app.anotelly.core.model.oplog.HistoryKind
import app.anotelly.core.model.oplog.Operation
import app.anotelly.core.model.union
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.max

/**
 * A reader the user can choose. They are listed in `ink/models.txt`, so one can be added, exchanged or taken out without touching code:
 * a line with id, name, what to say about it, its networks (more than one with commas: they are asked together) and its weights.
 */
class ReaderModel(val id: String, val label: String, val hint: String, val nets: List<String>, val weights: String) {
    companion object {
        fun parse(text: String): List<ReaderModel> = text.lines().filter { it.isNotBlank() && !it.startsWith("#") }.map { l -> val v = l.split('|').map { it.trim() }; ReaderModel(v[0], v[1], v[2], v[3].split(','), v[4]) }
        /** The first is used until the user chooses. */
        // A public build leaves some readers out (-PpublicBuild, docs/features/android-release.md); those are not offered.
        val all: List<ReaderModel> by lazy { parse(resourceBytes("ink/models.txt").decodeToString()).filter { runCatching { resourceBytes("ink/${it.weights}") }.isSuccess } }
        /** The model with [id]; the first when it is not there (any more). */
        fun of(id: String): ReaderModel = all.firstOrNull { it.id == id } ?: all.first()
    }
}

/** The app's own reader, loaded when it is first needed and kept while the user's words and the chosen model stay the same. */
internal class ReaderShelf(private val app: AppState) {
    private val nets = HashMap<String, InkNet>()
    private var made: Triple<List<String>, String, InkReader>? = null
    private val lock = kotlinx.coroutines.sync.Mutex()
    /** Not needed for now: the reader goes from memory (some 30 MB) and is read again from the app when a word is next looked at. */
    fun rest() { if (lock.tryLock()) try { made = null; nets.clear() } finally { lock.unlock() } }

    /** The network knows Latin letters and the word list is English; other languages use the device's engine alone. */
    fun reads(language: String) = use && language.startsWith("en", ignoreCase = true)
    /** Off: the device's engine alone (tests with made-up readings). */
    internal var use = true

    suspend fun get(words: List<String> = app.handwriting.config.dictionary, model: ReaderModel = ReaderModel.of(app.handwriting.config.reader)): InkReader = withContext(Dispatchers.Default) {
        lock.lock()
        try {
            made?.takeIf { it.first == words && it.second == model.id }?.third ?: run {
                nets.keys.retainAll(model.nets.toSet())
                val n = model.nets.map { f -> nets.getOrPut(f) { InkNet.decode(resourceBytes("ink/$f")) } }
                InkReader(n, WordPrices(resourceBytes("ink/words.txt").decodeToString(), words, resourceBytes("ink/pairs.txt").decodeToString()), ReaderWeights.decode(resourceBytes("ink/${model.weights}").decodeToString())).also { made = Triple(words, model.id, it); warm() }
            }
        } finally { lock.unlock() }
    }

    private var warming: Job? = null
    private val one = kotlinx.coroutines.sync.Mutex()
    /** Shows the reader what is known of the user's hand, beside everything else: until a word was looked at it just does not count yet. */
    fun warm() {
        warming?.cancel()
        warming = app.appScope.launch(Dispatchers.Default) {
            val r = made?.third ?: return@launch; val hand = if (app.handwriting.config.adapt) app.hand.memory else HandMemory()
            one.lock(); try { r.remember(hand) { isActive } } finally { one.unlock() }
        }
    }

    /** The device's own engine as a second opinion, or null when it cannot be asked now. */
    suspend fun second(): (suspend (List<Stroke>, String) -> List<String>)? {
        val engine = app.recognizer ?: return null; val language = app.handwriting.language()
        if (engine.modelState(language) != ModelState.Ready) return null
        val words = app.handwriting.config.dictionary
        return { ink, before ->
            val b = union(ink.map { it.points.bounds() })
            try { engine.recognize(language, RecognitionRequest(ink, before, b?.width ?: 0f, b?.height ?: 0f, words)) } catch (c: CancellationException) { throw c } catch (_: Exception) { emptyList() }
        }
    }
}

/** How sure a word must be before it changes by itself. */
enum class LiveCare(val label: String, val sure: Float) { Careful("Careful", 0.93f), Normal("Normal", 0.8f), Eager("Eager", 0.5f) }

/**
 * Beautify while writing (docs/features/live-beautify.md): when the pen goes on to the next word, the word before it is set in the chosen
 * font. It only hears of strokes that are finished and stored, so writing never waits for it. Everything but [read] runs on the UI thread.
 */
@Stable
class LiveBeautify(private val app: AppState, private val editor: EditorState, private val worker: CoroutineDispatcher = Dispatchers.Default) {
    /** A word of this sitting: its ink and, once it was changed, its element. */
    private class Word(val page: String, val strokes: List<String>, val box: InkMetrics, val text: String, val element: String?, /** The font size its ink asks for. */ val size: Float = 0f)

    private val words = ArrayList<Word>()
    /** Ink not decided yet, in the order it was written. */
    private val fresh = LinkedHashMap<String, String>()
    /** Ink the user wants to keep: a change was undone or taken back. */
    private val kept = HashSet<String>()
    private var job: Job? = null
    private var dirty = false
    private var newest: String? = null

    /** A word is being read. */
    var busy by mutableStateOf(false)
        private set
    /** Words changed since the notebook was opened, for the switch's hint. */
    var changed by mutableStateOf(0)
        private set
    /** The last change, for the small bar with other readings. */
    var last by mutableStateOf<Pair<String, String>?>(null)
        private set

    /** A word the reader was not sure enough about: it stayed ink, and its readings are offered. */
    class Unsure internal constructor(val page: String, val readings: List<String>, internal val word: ReadWord, internal val box: InkMetrics)

    /** The words left as ink, the newest last. */
    var unsure by mutableStateOf<List<Unsure>>(emptyList())
        private set

    /** Those on [page] whose ink is still there and still ink. */
    fun unsureOn(page: String): List<Unsure> = unsure.filter { u -> u.page == page && u.word.strokes.all { editor.state.stroke(page, it.id) != null } && words.none { w -> w.page == page && w.element != null && w.strokes.any { id -> u.word.strokes.any { it.id == id } } } }

    /** The user says which word it is: it changes, and the ink is remembered as theirs. */
    fun accept(u: Unsure, reading: String) {
        val w = ReadWord(u.word.strokes, reading, u.readings, 1f)
        unsure = unsure - u
        if (change(u.page, w, u.box, null)) app.hand.learn(reading, w.strokes, taught = true)
    }

    private val config get() = app.handwriting.config
    val on: Boolean get() = config.live && app.reader.reads(app.handwriting.language())

    /** A stroke was finished and stored on [page]. */
    internal fun wrote(page: String, stroke: Stroke) {
        if (!on || stroke.brush.brushId == BrushIds.HIGHLIGHTER || stroke.points.size == 0 || editor.state.stroke(page, stroke.id) == null) return
        forget()
        fresh[stroke.id] = page; newest = stroke.id; dirty = true
        if (job?.isActive == true && busy) return
        job?.cancel()
        job = editor.scope.launch { work() }
    }

    /** Changes that were undone or taken back since the last stroke: their ink stays ink. */
    private fun forget() {
        val gone = words.filter { w -> w.element != null && editor.state.element(w.page, w.element) == null }
        for (w in gone) { words -= w; w.strokes.firstOrNull()?.let(app.hand::unlearn); kept += w.strokes.filter { editor.state.stroke(w.page, it) != null } }
        words.removeAll { w -> w.strokes.none { editor.state.stroke(w.page, it) != null } }
        val live = fresh.entries.iterator(); while (live.hasNext()) { val (id, page) = live.next(); if (id in kept || editor.state.stroke(page, id) == null) live.remove() }
        while (words.size > 400) words.removeAt(0)
    }

    private suspend fun work() {
        while (true) {
            while (dirty) { dirty = false; step(done = false) }
            delay(config.liveWait.toLong())
            if (dirty) continue
            step(done = true)
            if (!dirty) return
        }
    }

    /** Reads what is new. With [done] the last word counts as finished too: the pen has rested. */
    private suspend fun step(done: Boolean) {
        forget()
        val page = fresh.values.lastOrNull() ?: return
        val ink = editor.state.strokes(page).associateBy { it.id }
        val open = fresh.keys.mapNotNull(ink::get)
        if (open.isEmpty()) return
        busy = true
        try {
            // Whole lines at once; a line the pen has left is finished.
            val lines = withContext(worker) { InkSegmenter.segment(open) }.map { l -> l.words.flatMap { it.strokes } }
            val now = lines.firstOrNull { l -> l.any { it.id == newest } }
            for (line in lines) if ((done || line !== now || movedOn(line)) && !readLine(page, line, ink, finished = done || line !== now)) return
        } catch (c: CancellationException) { throw c } catch (_: Exception) { /* The ink stays as it is. */ } finally { busy = false }
    }

    /** The newest stroke stands apart from what was written before it: only then can a word be finished, and only then is it worth reading. */
    private fun movedOn(line: List<Stroke>): Boolean {
        val m = InkSegmenter.metrics(line); val sorted = line.map { it.id to it.points.bounds() }.sortedBy { it.second.left }
        var right = sorted[0].second.right; var apart = false
        for ((id, b) in sorted) { if (b.left - right > 0.18f * m.xHeight) apart = true; if (id == newest) return apart; right = max(right, b.right) }
        return false
    }

    /** False when the page changed so much meanwhile that the rest is not worth doing. */
    private suspend fun readLine(page: String, line: List<Stroke>, ink: Map<String, Stroke>, finished: Boolean): Boolean {
        val m = InkSegmenter.metrics(line); val order = ink.keys.withIndex().associate { it.value to it.index }
        // A word right beside the new ink may go on in it, or get a late dot or bar.
        val boxes = line.map { it.points.bounds() }
        val beside = words.filter { w -> w.page == page && boxes.any { b ->
            // On the same line, or a small mark over the word.
            (abs(w.box.baseline - m.baseline) < 0.8f * m.xHeight || b.height < 0.6f * m.xHeight && b.bottom > w.box.top - 0.9f * m.xHeight && b.top < w.box.baseline) && b.left < w.box.right + REACH * m.xHeight && b.right > w.box.left - REACH * m.xHeight } }
        val all = (line + beside.flatMap { w -> w.strokes.mapNotNull(ink::get) }).distinctBy { it.id }.sortedBy { order[it.id] }
        val before = words.filter { w -> w.page == page && w !in beside && abs(w.box.baseline - m.baseline) < 0.8f * m.xHeight && w.box.right < m.left + m.xHeight }.maxByOrNull { it.box.right }?.text.orEmpty()
        val read = withContext(worker) { val r = app.reader.get(); r.line(all, app.reader.second(), before) }
        if (read.isEmpty()) return true
        val last = read.indexOfFirst { w -> w.strokes.any { it.id == newest } }
        for ((i, w) in read.withIndex()) {
            val ids = w.strokes.map { it.id }
            if (words.any { it.page == page && it.strokes.toSet() == ids.toSet() }) { ids.forEach(fresh::remove); continue }
            val next = read.getOrNull(i + 1)
            // Letters set wide apart look like two words for a moment: without a real gap the pen may still be in this word.
            val box = InkSegmenter.metrics(w.strokes, m.xHeight); val gap = next?.let { InkSegmenter.metrics(it.strokes, m.xHeight).left - box.right } ?: 0f
            if (!finished && (i == last || last < 0 || i == last - 1 && gap < 0.42f * m.xHeight)) continue
            ids.forEach(fresh::remove)
            val text = w.text
            if (!worth(w, box, m)) { offer(page, w, box); words.removeAll { it.page == page && it.element == null && it.strokes.any(ids::contains) }; words += Word(page, ids, box, text, null); continue }
            if (!penUp()) { for (id in ids) fresh[id] = page; return true }
            if (!change(page, w, box, next?.let { InkSegmenter.metrics(it.strokes, m.xHeight) })) return editor.state.page(page) != null
        }
        return true
    }

    /** Keeps a word that stayed ink to be offered; what cannot be a word (kept ink, a symbol, the highlighter) is not. */
    private fun offer(page: String, w: ReadWord, box: InkMetrics) {
        val ids = w.strokes.map { it.id }.toSet()
        val others = unsure.filterNot { u -> u.page == page && u.word.strokes.any { it.id in ids } }
        // A sure word can stay ink too (too big or too wide for one word): it must be offered as well, or nothing can be done with it.
        val doubtful = w.text.any { it.isLetter() } && config.font.canDisplay(w.text) && w.strokes.none { it.brush.brushId == BrushIds.HIGHLIGHTER || it.id in kept }
        unsure = if (doubtful) (others + Unsure(page, (listOf(w.text) + w.alternates).distinct().take(5), w, box)).takeLast(6) else others
    }

    private fun worth(w: ReadWord, box: InkMetrics, line: InkMetrics): Boolean {
        val text = w.text
        if (text.isBlank() || !config.font.canDisplay(text) || w.strokes.any { it.brush.brushId == BrushIds.HIGHLIGHTER || it.id in kept }) return false
        if (isNumberOrSymbol(text) && (!config.liveNumbers || text.none { it.isDigit() })) return false
        // Ink of two lines or far too much ink for the word: something was put together wrongly.
        if (box.bottom - box.top > 5.5f * line.xHeight || box.width > 1.9f * line.xHeight * (text.length + 1)) return false
        val need = if (text.length == 1 && text !in SINGLE) max(config.liveCare.sure, 0.95f) else config.liveCare.sure
        // Far bigger than the writing around it: rather a drawing than a word.
        val usual = words.takeLast(12).map { it.box.xHeight }.sorted().let { if (it.size < 4) null else it[it.size / 2] }
        return w.sure >= need && (usual == null || box.xHeight < 2.6f * usual)
    }

    /** Waits for the pen to leave the page: a word must not change under a stroke that is being drawn. */
    private suspend fun penUp(): Boolean { var waited = 0; while (editor.penDown()) { if (waited > 6000) return false; delay(25); waited += 25 }; return true }

    private fun change(page: String, w: ReadWord, box: InkMetrics, next: InkMetrics?): Boolean {
        val ids = w.strokes.map { it.id }; val p = editor.state.page(page) ?: return false
        // Something else happened to this ink, or the user is going back through the history: leave it.
        if (ids.any { editor.state.stroke(page, it) == null } || editor.canRedo) return false
        val old = words.filter { it.page == page && it.strokes.any(ids::contains) }
        if (old.any { it.element == null && it.strokes.any(kept::contains) }) return false
        val same = words.filter { it.page == page && it !in old && abs(it.box.baseline - box.baseline) < 0.9f * box.xHeight }
        fun middle(v: List<Float>) = v.sorted()[v.size / 2]
        // Every word asks for a size, by its height and by its width; the page settles on the middle one, so the text looks even.
        val asks = Typesetter.sizeFor(box, w.text, config.font.metrics)
        val set = words.filter { it.page == page && it.size > 0f && it !in old }.takeLast(14).map { it.size }.ifEmpty { earlier(page) }
        val size = if (!config.unifySize) asks else if (set.isEmpty()) asks else middle(set + asks).let { m -> if (asks in 0.45f * m..2.2f * m) m else asks }
        val base = if (same.isEmpty()) box.baseline else middle(same.map { it.box.baseline } + box.baseline)
        val snap = config.snapping
        val item = box
        val items = listOfNotNull(Typesetter.Item(item, w.text), next?.let { Typesetter.Item(it, null) })
        val place = Typesetter.place(item.copy(baseline = base), items, config.font.metrics, app.handwriting.typesetOptions().copy(snapping = snap), p.width, size).first() ?: return true
        val built = buildInkText(w.text, config.font, place, colorOf(w.strokes), ids, app.handwriting.language(), w.alternates) ?: return true
        val ops = old.mapNotNull { it.element }.map { Operation.RemoveElement(page, it) } + listOf(Operation.PutAsset(built.asset), Operation.PutElement(page, built.element))
        editor.perform(ops, HistoryKind.Text, "Beautify \"${w.text}\"")
        words -= old.toSet(); words += Word(page, ids, box, w.text, built.element.id, asks)
        unsure = unsure.filterNot { u -> u.page == page && u.word.strokes.any { it.id in ids } }
        changed++; last = page to built.element.id
        if (w.sure >= LEARN) app.hand.learn(w.text, w.strokes, taught = false)
        return true
    }

    /** The sizes of words set on this page before, when the notebook is opened again. */
    private fun earlier(page: String): List<Float> = editor.state.elements(page).filter { it.type == ElementKind.InkText && it.font?.family == config.font.family }.takeLast(9).mapNotNull { it.fontSize }

    /** The user corrected a word: what is in it is remembered as theirs, and it is not read again. */
    internal fun corrected(page: String, element: String, text: String) {
        val i = words.indexOfFirst { it.page == page && it.element == element }
        if (i >= 0) words[i] = words[i].let { Word(it.page, it.strokes, it.box, text, it.element, it.size) }
    }

    companion object {
        /** How near new ink must be to a changed word, in letter heights, to be read together with it. */
        private const val REACH = 0.75f
        /** So sure that the ink is remembered as an example of the user's hand: about 99 of 100 are right. */
        const val LEARN = 0.95f
        private val SINGLE = setOf("a", "I", "A", "i")
    }
}

/** A word was changed by hand from [from] to [to]: unusual words are remembered, so they are read right the next time. */
internal fun AppState.learn(from: String, to: String) {
    val w = to.trim(' ', '.', ',', '!', '?', ';', ':', '"', '(', ')')
    if (!handwriting.config.learn || w == from || w.length < 2 || w.any { it.isWhitespace() } || w.none { it.isLetter() } || w.any { !it.isLetter() && it != '-' && it != '\'' }) return
    launch { if (!reader.get().knows(w)) handwriting.addWord(w) }
}

/** Sets a converted word to [text] and learns it when it is a new one. */
internal fun AppState.correctWord(e: EditorState, page: String, w: app.anotelly.core.model.PageElement, text: String) {
    if (text.isBlank() || text == w.text) return
    e.retypeInkText(page, w.id, text, BeautifyFont.of(w.font))
    e.live?.corrected(page, w.id, text)
    learn(w.text.orEmpty(), text)
    hand.learn(text, e.inkOf(page, w), taught = true)
}

/** The user's ink instead of the word; it is not changed again. */
internal fun EditorState.inkBack(page: String, w: app.anotelly.core.model.PageElement) { perform(listOf(Operation.RemoveElement(page, w.id)), HistoryKind.Text, "Show original ink") }

/** Switches Beautify while writing on or off, and says so. */
fun AppState.toggleLive() {
    val h = handwriting
    if (!reader.reads(h.language())) { message = "Beautify while writing works for English only. Choose English in handwriting settings."; return }
    h.update(h.config.copy(live = !h.config.live))
    message = if (h.config.live) "Beautify while I write is on. Each word changes when you go on to the next." else "Beautify while I write is off."
}
