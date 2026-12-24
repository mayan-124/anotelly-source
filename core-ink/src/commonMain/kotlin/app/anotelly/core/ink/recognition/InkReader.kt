package app.anotelly.core.ink.recognition

import app.anotelly.core.model.Stroke
import app.anotelly.core.model.StrokePoints
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min

/** One word found in a line of ink. */
class ReadWord(
    val strokes: List<Stroke>, val text: String,
    /** Other readings, the likeliest first, [text] included. */
    val alternates: List<String>,
    /** How sure the reading is, 0 to 1: measured on handwriting of people the reader had never seen. */
    val sure: Float,
    /** What [sure] was worked out from, for scripts/beautify-reader/tune.py. */
    val why: FloatArray = FloatArray(0),
)

/**
 * Reads a line of ink with one network or several together, the prices of words and, when there is one, the readings of the device's own
 * engine. [weights] belong to the networks: each model brings its own (ink/<model>.txt).
 */
class InkReader(private val nets: List<InkNet>, private val prices: WordPrices, private val weights: ReaderWeights) {
    constructor(net: InkNet, prices: WordPrices, weights: ReaderWeights) : this(listOf(net), prices, weights)
    private val net = nets.first()
    /** Hears every reading of a word that was weighed and what spoke for it, for scripts/beautify-reader/fit.py. */
    var trace: ((List<Pair<String, FloatArray>>) -> Unit)? = null

    /** What every network makes of the ink. Each scores whole readings: letter by letter they do not keep step with each other. */
    private fun run(f: StrokeFeatures): List<InkNet.Output> { val known = known; return nets.mapIndexed { i, n -> n.run(f).let { o -> if (known.isEmpty()) o else letters[i].apply(o, known.map { it.second[i] }) } } }

    private val letters = nets.map { LetterMemory(it.sight) }
    /** The words of the user's hand that are ready, with their letters as each network sees them. */
    @kotlin.concurrent.Volatile private var known: List<Pair<HandWord, List<LetterMemory.Word>>> = emptyList()

    /** Gets used to the user's hand. New words are looked at one by one and count as soon as they are ready; not on the UI thread. */
    fun remember(hand: HandMemory, go: () -> Boolean = { true }) {
        val old = known.associate { it.first to it.second }
        known = hand.words.mapNotNull { w -> old[w]?.let { w to it } }
        for (w in hand.words.asReversed()) if (w !in old) {
            if (!go()) return
            val f = StrokeFeatures.of(w.strokes()) ?: continue; val y = IntArray(w.text.length) { net.letters.indexOf(w.text[it]) + 1 }
            if (y.any { it == 0 }) continue
            known = known + (w to nets.mapIndexed { i, n -> val o = n.run(f); if (o.steps < 2 * y.size) return@mapIndexed LetterMemory.Word(FloatArray(0), IntArray(0)); letters[i].word(o, align(o, w.text), y) })
        }
    }

    /** The word is in the dictionary or one of the user's own. */
    fun knows(word: String) = prices.knows(word)

    private class Path(val done: String, val open: String, var blank: Float, var letter: Float, val paid: Float, val part: Float) {
        val ink get() = lse(blank, letter)
        val key get() = "$done\u0000$open"
    }

    /** The likeliest texts of the ink with their scores. */
    fun beam(o: InkNet.Output, from: Int = 0, to: Int = o.steps, most: Int = 6, /** How much the price of the words counts. */ words: Float = WORDS, width: Int = WIDTH): List<Pair<String, Float>> {
        var paths = listOf(Path("", "", 0f, NONE, 0f, 0f))
        val best = IntArray(TOP)
        for (t in from until to) {
            val row = t * o.width; val nothing = o.log[row]
            if (nothing > -0.002f) { for (p in paths) { p.blank = p.ink + nothing; p.letter = NONE }; continue }
            val n = pick(o, row, best)
            val next = LinkedHashMap<String, Path>()
            fun add(done: String, open: String, blank: Float, letter: Float, paid: Float, part: Float) {
                val old = next["$done\u0000$open"]
                if (old == null) next["$done\u0000$open"] = Path(done, open, blank, letter, paid, part) else { old.blank = lse(old.blank, blank); old.letter = lse(old.letter, letter) }
            }
            for (p in paths) {
                val all = p.ink; val last = if (p.open.isNotEmpty()) p.open.last() else if (p.done.isNotEmpty()) ' ' else '\u0000'
                add(p.done, p.open, all + nothing, NONE, p.paid, p.part)
                for (i in 0 until n) {
                    val c = net.letters[best[i] - 1]; val v = o.log[row + best[i]]
                    if (c == last) add(p.done, p.open, NONE, p.letter + v, p.paid, p.part)
                    val q = if (c == last) p.blank else all
                    if (q < -1e20f) continue
                    if (c == ' ') { if (p.open.isNotEmpty()) add(p.done + p.open + " ", "", NONE, q + v, p.paid + prices.word(p.open) + WORD, 0f) }
                    else add(p.done, p.open + c, NONE, q + v, p.paid, p.part + prices.letter(p.open, c))
                }
            }
            paths = next.values.sortedByDescending { it.ink + words * (it.paid + it.part) }.take(width)
        }
        val out = HashMap<String, Float>()
        for (p in paths) {
            val text = (p.done + p.open).trim()
            if (text.isEmpty()) continue
            val s = p.ink + words * (p.paid + if (p.open.isEmpty()) 0f else prices.word(p.open) + WORD)
            if (s > (out[text] ?: NONE)) out[text] = s
        }
        return out.entries.map { it.key to it.value }.sortedByDescending { it.second }.take(most)
    }

    private fun pick(o: InkNet.Output, row: Int, best: IntArray): Int {
        var n = 0
        for (k in 1 until o.width) {
            val v = o.log[row + k]
            if (v < -9f) continue
            var i = min(n, TOP - 1)
            if (n == TOP && v <= o.log[row + best[i]]) continue
            while (i > 0 && o.log[row + best[i - 1]] < v) { best[i] = best[i - 1]; i-- }
            best[i] = k
            if (n < TOP) n++
        }
        return n
    }

    /** How well the ink fits [text], whatever the text costs. */
    fun fit(o: InkNet.Output, text: String, from: Int = 0, to: Int = o.steps): Float {
        val y = IntArray(text.length) { net.letters.indexOf(text[it]) + 1 }
        if (y.any { it == 0 } || to <= from) return NONE
        val s = 2 * y.size + 1; var a = FloatArray(s) { NONE }; var b = FloatArray(s)
        a[0] = o.log[from * o.width]; if (s > 1) a[1] = o.log[from * o.width + y[0]]
        for (t in from + 1 until to) {
            val row = t * o.width
            for (i in 0 until s) {
                var v = a[i]
                if (i > 0) v = lse(v, a[i - 1])
                if (i > 1 && i % 2 == 1 && y[i / 2] != y[i / 2 - 1]) v = lse(v, a[i - 2])
                b[i] = v + o.log[row + if (i % 2 == 1) y[i / 2] else 0]
            }
            val x = a; a = b; b = x
        }
        return if (s > 1) lse(a[s - 1], a[s - 2]) else a[0]
    }

    /** The step at which each letter of [text] is read on the best way through. */
    private fun align(o: InkNet.Output, text: String): IntArray {
        val y = IntArray(text.length) { net.letters.indexOf(text[it]) + 1 }
        val s = 2 * y.size + 1; val n = o.steps; val back = Array(n) { ByteArray(s) }
        var a = FloatArray(s) { NONE }; var b = FloatArray(s)
        a[0] = o.log[0]; a[1] = o.log[y[0]]
        for (t in 1 until n) {
            for (i in 0 until s) {
                var v = a[i]; var k = 0
                if (i > 0 && a[i - 1] > v) { v = a[i - 1]; k = 1 }
                if (i > 1 && i % 2 == 1 && y[i / 2] != y[i / 2 - 1] && a[i - 2] > v) { v = a[i - 2]; k = 2 }
                b[i] = v + o.log[t * o.width + if (i % 2 == 1) y[i / 2] else 0]; back[t][i] = k.toByte()
            }
            val x = a; a = b; b = x
        }
        val at = IntArray(y.size); var i = if (a[s - 1] > a[s - 2]) s - 1 else s - 2
        for (t in n - 1 downTo 0) { if (i % 2 == 1) at[i / 2] = t; i -= back[t][i] }
        return at
    }

    /**
     * Reads one line. [engine] gives the device engine's readings of some of the strokes; it is asked for each word once the words are known.
     */
    suspend fun line(strokes: List<Stroke>, engine: (suspend (List<Stroke>, before: String) -> List<String>)? = null, /** What stands before this ink on the line. */ start: String = ""): List<ReadWord> {
        // A mouse or a finger draws shaky lines: a steadied copy is read, and the words keep the ink as it was written.
        val written = strokes.filter { it.points.size > 0 }.associateBy { it.id }
        return read(written.values.map(::steadied), engine, start).map { w -> ReadWord(w.strokes.map { written.getValue(it.id) }, w.text, w.alternates, w.sure, w.why) }
    }

    /** Smoothed twice over when the pressure never changes, which is what a mouse or a finger gives; a pen's ink is read as it is. */
    private fun steadied(s: Stroke): Stroke {
        val p = s.points; val n = p.size
        if (n < 3 || (1 until n).any { p.pressure(it) != p.pressure(0) }) return s
        var x = FloatArray(n) { p.x(it) }; var y = FloatArray(n) { p.y(it) }
        repeat(2) {
            val nx = x.copyOf(); val ny = y.copyOf()
            for (i in 1 until n - 1) { nx[i] = (x[i - 1] + 2 * x[i] + x[i + 1]) / 4; ny[i] = (y[i - 1] + 2 * y[i] + y[i + 1]) / 4 }
            x = nx; y = ny
        }
        return s.copy(points = StrokePoints.Builder(n).apply { for (i in 0 until n) add(x[i], y[i], p.pressure(i), p.tilt(i), p.azimuth(i), p.timeMs(i)) }.build())
    }

    private suspend fun read(strokes: List<Stroke>, engine: (suspend (List<Stroke>, before: String) -> List<String>)?, start: String): List<ReadWord> {
        val ink = strokes
        val f = StrokeFeatures.of(ink) ?: return emptyList()
        val all = run(f); val o = all[0]
        // The engine may have seen the whole line better: the ink and the language decide.
        val whole = engine?.invoke(ink, start).orEmpty(); val own = readings(all)
        // A space needs a gap on the paper: a reading that cuts where the letters touch is worth much less.
        val height = InkSegmenter.metrics(ink).xHeight
        val text = judge(all, whole, own, start, apart = true).take(8).maxByOrNull { (t, s) -> if (' ' in t && narrowest(split(o, f, ink, t).map { it.second }) < GAP * height) s - TOUCH else s }?.first
        if (text == null) return emptyList()
        val parts = split(o, f, ink, text)
        if (parts.size == 1) return listOf(word(all, ink, whole, start, own))
        var before = start
        return parts.mapIndexed { i, (said, own) ->
            // Read again on its own: its size is then its own and nothing next to it disturbs it.
            val alone = run(StrokeFeatures.of(own)!!)
            word(alone, own, engine?.invoke(own, before).orEmpty(), before, hint = said, next = parts.getOrNull(i + 1)?.first).also { before = "$before ${it.text}".trim().takeLast(40) }
        }.filter { it.text.isNotEmpty() || it.strokes.isNotEmpty() }
    }

    /** The smallest gap between neighbouring words. */
    private fun narrowest(words: List<List<Stroke>>): Float {
        val spans = words.map { w -> val b = w.map { it.points.bounds() }; b.minOf { it.left } to b.maxOf { it.right } }
        return if (words.size < 2) 0f else spans.zipWithNext { a, b -> b.first - a.second }.min()
    }

    /** Each word of [text] with its strokes. */
    private fun split(o: InkNet.Output, f: StrokeFeatures, ink: List<Stroke>, text: String): List<Pair<String, List<Stroke>>> {
        if (' ' !in text) return listOf(text to ink)
        val at = align(o, text); val cuts = ArrayList<Int>()
        for (i in text.indices) if (text[i] == ' ') cuts += at[i]
        val votes = Array(ink.size) { IntArray(cuts.size + 1) }
        for (p in 0 until f.points) { val step = min(p / 4, o.steps - 1); votes[f.stroke[p]][cuts.count { step >= it }]++ }
        val word = IntArray(ink.size) { s -> votes[s].indices.maxBy { votes[s][it] } }
        // A dot or bar put in later belongs to the word it stands over.
        val boxes = ink.map { it.points.bounds() }
        val tall = boxes.map { it.height }.sorted().let { it[it.size * 3 / 4] }
        val body = ink.indices.filter { boxes[it].height > 0.45f * tall || boxes[it].width > 1.5f * tall }
        fun span(w: Int): ClosedFloatingPointRange<Float>? = body.filter { word[it] == w }.takeIf { it.isNotEmpty() }?.let { l -> l.minOf { boxes[it].left }..l.maxOf { boxes[it].right } }
        val spans = List(cuts.size + 1) { span(it) }
        for (s in ink.indices) if (s !in body) {
            val x = (boxes[s].left + boxes[s].right) / 2
            fun far(w: Int) = spans[w]?.let { max(it.start - x, x - it.endInclusive) } ?: Float.MAX_VALUE
            val near = spans.indices.minBy { far(it) }
            if (far(near) < far(word[s]) - 0.1f * tall && far(near) < 0.3f * tall) word[s] = near
        }
        val said = text.split(' ')
        return spans.indices.map { w -> said[w] to ink.filterIndexed { i, _ -> word[i] == w } }.filter { it.second.isNotEmpty() }
    }

    /** The networks' own readings, those of the first in front. */
    private fun readings(all: List<InkNet.Output>) = all.flatMap { beam(it, most = 8) }.distinctBy { it.first }

    /**
     * Our guesses and the engine's in one order: how well the ink fits, what the words cost, how high the engine ranked it and what stands
     * around it. The engine knows more kinds of handwriting than ours, ours tells close words apart better; how much each counts is learned
     * from readings (scripts/beautify-reader/fit.py). [hint] is how the whole line read this word.
     */
    private fun judge(all: List<InkNet.Output>, engine: List<String>, own: List<Pair<String, Float>>, before: String, hint: String? = null, apart: Boolean = false, next: String? = null): List<Pair<String, Float>> {
        val said = engine.map { it.trim().replace(SPACES, " ") }.filter { it.isNotEmpty() }.distinct()
        val low = said.map { it.lowercase() }; val opens = before.isEmpty() || before.last() in ".!?"
        var texts = (own.map { it.first } + said + low + listOfNotNull(hint)).distinct()
        if (apart) texts = (texts + texts.take(4).flatMap(::apart)).distinct()
        val first = own.firstOrNull()?.first?.lowercase()
        val seen = texts.mapNotNull { t ->
            var ink = 0f; for (o in all) ink += fit(o, t) / all.size
            if (ink < NONE / 4) return@mapNotNull null
            val words = t.split(' '); val l = t.lowercase(); val exact = said.indexOf(t); val k = if (exact >= 0) exact else low.indexOf(l); val new = words.any { w -> w.any { it.isLetter() } && !prices.knows(w) }
            var last = before; var follow = 0f
            for (w in words) { follow += prices.after(last, w); last = w }
            if (next != null) follow += prices.after(last, next)
            t to floatArrayOf(
                ink, words.sumOf { prices.word(it).toDouble() }.toFloat(), words.size.toFloat(),
                if (k >= 0) 1f else 0f, if (k >= 0) -min(k, 6).toFloat() else 0f, if (k >= 0 && exact < 0) 1f else 0f,
                if (hint == null) 0f else if (t == hint) 1f else if (l == hint.lowercase()) 0.8f else 0f,
                if (opens || !prices.capital(words[0])) 0f else 1f, follow,
                if (new) 1f else 0f, if (new && k == 0) 1f else 0f, if (l == first) 1f else 0f,
            )
        }
        if (!apart) trace?.invoke(seen)
        val w = if (said.isEmpty()) weights.alone else weights.judge
        return seen.map { (t, x) -> var v = 0f; for (i in x.indices) v += w[i] * x[i]; t to v }.sortedByDescending { it.second }
    }

    /** [text] with a space more, where two words that often stand together were read as one. */
    private fun apart(text: String): List<String> {
        val words = text.split(' '); val out = ArrayList<String>()
        for ((i, w) in words.withIndex()) if (w.length in 3..14) for (k in 1 until w.length) {
            val a = w.substring(0, k); val b = w.substring(k)
            val pair = prices.after(a, b)
            if (pair > 0f && prices.word(a) + prices.word(b) + pair > prices.word(w)) out += (words.take(i) + a + b + words.drop(i + 1)).joinToString(" ")
        }
        return out
    }

    private fun word(all: List<InkNet.Output>, strokes: List<Stroke>, engine: List<String>, before: String, own: List<Pair<String, Float>> = readings(all), hint: String? = null, next: String? = null): ReadWord {
        // A second look that cares less for the dictionary, so names and new words are among the readings too.
        val open = all.flatMap { beam(it, most = 6, words = OPEN, width = 12) }
        val ranked = judge(all, engine, own + open, before, hint, next = next)
        val best = ranked.firstOrNull() ?: return ReadWord(strokes, "", emptyList(), 0f)
        val why = why(all, best, ranked, own, engine)
        val scale = if (engine.isEmpty()) weights.sureAlone else weights.sure; var x = scale[0]; for (i in why.indices) x += scale[i + 1] * why[i]
        return ReadWord(strokes, best.first, ranked.map { it.first }.distinct().take(6), 1f / (1f + exp(-x)), why)
    }

    private fun why(all: List<InkNet.Output>, best: Pair<String, Float>, ranked: List<Pair<String, Float>>, own: List<Pair<String, Float>>, engine: List<String>): FloatArray {
        val text = best.first; val low = text.lowercase()
        val lead = min(best.second - (ranked.firstOrNull { it.first.lowercase() != low }?.second ?: (best.second - 12f)), 12f)
        val clear = (all.sumOf { fit(it, text).toDouble() }.toFloat() / all.size / max(1, text.length)).coerceIn(-4f, 0f)
        val both = if (own.firstOrNull()?.first?.lowercase() == low) 1f else 0f
        val said = if (engine.isEmpty()) 0f else if (engine[0].trim().lowercase() == low) 1f else -1f
        val any = if (engine.any { it.trim().lowercase() == low }) 1f else 0f; val new = if (prices.knows(text) || text.none { it.isLetter() }) 0f else 1f
        // Words nobody knows are judged by a scale of their own.
        return floatArrayOf(lead, clear, both, said, new, min(text.length, 8).toFloat(), any, new * lead, new * clear, new * both, new * said)
    }

    companion object {
        private const val NONE = -1e30f
        private const val TOP = 12
        const val WIDTH = 24
        private const val GAP = 0.38f; private const val TOUCH = 6f
        /** While searching: how much the price of the words weighs against the ink, and what finishing a word earns. */
        private const val WORDS = 0.55f; private const val OPEN = 0.12f; private const val WORD = 5f
        private val SPACES = Regex("\\s+")

        internal fun lse(a: Float, b: Float): Float {
            val hi = max(a, b); val lo = min(a, b)
            return if (lo < -1e20f || hi - lo > 20f) hi else hi + ln(1f + exp(lo - hi))
        }
    }
}

/**
 * What goes with a network: how much each thing counts when readings are compared ([judge]; [alone] without a device engine), and how the
 * outcome turns into "how sure" ([sure], [sureAlone]; the first number stands alone). Written by scripts/beautify-reader/fit.py.
 */
class ReaderWeights(val judge: FloatArray, val alone: FloatArray, val sure: FloatArray, val sureAlone: FloatArray) {
    companion object {
        const val JUDGE = 12; const val SURE = 12
        /** One `name=number number …` per line; # starts a remark. */
        fun decode(text: String): ReaderWeights {
            val v = text.lines().filter { '=' in it && !it.startsWith("#") }.associate { l -> l.substringBefore('=').trim() to l.substringAfter('=').trim().split(' ').map { it.toFloat() }.toFloatArray() }
            fun get(name: String, n: Int) = requireNotNull(v[name]) { "no $name" }.also { require(it.size == n) { "$name has ${it.size} numbers, not $n" } }
            return ReaderWeights(get("judge", JUDGE), get("alone", JUDGE), get("sure", SURE), get("sureAlone", SURE))
        }
    }
}
