package app.anotelly.core.ink.recognition

import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/**
 * What a word costs before looking at the ink: common words are cheap, rare ones dearer, and a word nobody knows is priced by how usual its
 * letters are next to each other, so names and new words can still be read. All prices are natural logarithms (0 is certain).
 */
class WordPrices(list: String, own: List<String> = emptyList(), pairs: String = "") {
    /** For each word, the line of those that often follow it. */
    private val follow: Map<String, String> = pairs.split('\n').filter { ' ' in it }.associate { it.substringBefore(' ') to it.substring(it.indexOf(' ')) }
    private val words: Array<String>
    private val share: FloatArray
    private val sums: DoubleArray
    private val habit = FloatArray(A * A * A * A)
    private val mine = own.map { it.trim() }.filter { it.isNotEmpty() }.associateBy { it.lowercase() }

    init {
        // Each line is a word and how often it is used: one sign, a step is a factor of about 1.3.
        val lines = list.split('\n').filter { it.length > 1 }
        val use = HashMap<String, Double>(lines.size * 2)
        for (l in lines) use[l.dropLast(1)] = exp((l.last().code - 33) * STEP)
        for (w in mine.keys) for (p in w.split(' ', '-', '\'')) if (p.isNotEmpty() && p.all { it in 'a'..'z' }) use[p] = max(use[p] ?: 0.0, OWN)
        words = use.keys.sorted().toTypedArray()
        val f = DoubleArray(words.size) { use.getValue(words[it]).pow(0.6) }
        val all = f.sum()
        share = FloatArray(f.size) { (f[it] / all).toFloat() }
        sums = DoubleArray(f.size + 1); for (i in f.indices) sums[i + 1] = sums[i] + share[i]
        habits(f, all)
    }

    private fun habits(f: DoubleArray, all: Double) {
        val n4 = FloatArray(A * A * A * A); val n3 = FloatArray(A * A * A); val n2 = FloatArray(A * A); val n1 = FloatArray(A)
        for ((i, w) in words.withIndex()) {
            val k = (f[i] / all * words.size).pow(0.5).toFloat(); var h = 0
            for (j in 0..w.length) {
                val c = if (j == w.length) 0 else code(w[j])
                n4[h * A + c] += k; n3[h % (A * A) * A + c] += k; n2[h % A * A + c] += k; n1[c] += k
                h = (h * A + c) % (A * A * A)
            }
        }
        fun mix(n: FloatArray, less: FloatArray) = FloatArray(n.size).also { p ->
            for (row in 0 until n.size / A) { var t = 0f; for (c in 0 until A) t += n[row * A + c]; for (c in 0 until A) p[row * A + c] = (n[row * A + c] + 20f * less[(row * A + c) % less.size]) / (t + 20f) }
        }
        val total = n1.sum(); for (c in 0 until A) n1[c] /= total
        val p = mix(n4, mix(n3, mix(n2, n1)))
        for (i in p.indices) habit[i] = ln(p[i])
    }

    private fun code(c: Char) = c - 'a' + 1
    private fun letters(s: String) = buildString { for (c in s) { val l = c.lowercaseChar(); if (l in 'a'..'z') append(l) } }
    private fun first(prefix: String): Int { var lo = 0; var hi = words.size; while (lo < hi) { val m = (lo + hi) ushr 1; if (words[m] < prefix) lo = m + 1 else hi = m }; return lo }
    private fun mass(prefix: String) = sums[first("$prefix{")] - sums[first(prefix)]
    private fun shareOf(w: String): Float { val i = first(w); return if (i < words.size && words[i] == w) share[i] else 0f }
    /** An ordinary word with a capital: neither "I" nor one of the user's own words. */
    fun capital(word: String): Boolean = word.length > 1 && word[0].isUpperCase() && word.drop(1).let { it == it.lowercase() } && shareOf(letters(word)) > 0f && word.trim(*EDGE).lowercase() !in mine
    fun knows(word: String): Boolean { val l = word.trim(*EDGE).lowercase(); return l in mine || letters(l).let { it.length == l.length && shareOf(it) > 0f } }

    private fun usual(w: String): Double { var h = 0; var r = 0.0; for (j in 0..w.length) { val c = if (j == w.length) 0 else code(w[j]); r += habit[h * A + c]; h = (h * A + c) % (A * A * A) }; return r }
    private fun chance(l: String): Double = shareOf(l) * KNOWN + NEW * exp(usual(l))

    /** How much likelier [word] is after [before], as a logarithm; 0 for words that are not known to go together. */
    fun after(before: String, word: String): Float {
        val a = before.trim().substringAfterLast(' ').trim(*EDGE).lowercase(); val w = word.trim(*EDGE).lowercase()
        if (a.isEmpty() || w.isEmpty() || before.trimEnd().last() in ".!?") return 0f
        val line = follow[a] ?: return 0f; var at = line.indexOf(" $w")
        while (at >= 0) { val end = at + 1 + w.length; if (end < line.length && line[end] !in 'a'..'z') return min((line[end].code - 33) * 0.25f, 6f); at = line.indexOf(" $w", at + 1) }
        return 0f
    }

    private val prices = HashMap<String, Float>()
    /** The price of a finished word with its capitals and signs. */
    fun word(w: String): Float {
        prices[w]?.let { return it }
        val core = w.trim(*EDGE); val l = core.lowercase()
        var r = when {
            core.isEmpty() -> -6.0
            core.none { it.isLetter() } -> -3.5 - 1.6 * core.length
            else -> {
                val z = letters(l)
                var p = if (z.isEmpty()) 1e-9 else chance(z)
                if (z.length != l.length) {
                    val parts = l.replace('\'', '-').split('-')
                    p = if (parts.all { it.isNotEmpty() }) 0.02 * parts.minOf { t -> if (t.all { it in 'a'..'z' }) chance(t) else 1e-9 } else p * 1e-3
                }
                val own = mine[l]
                if (own == core) ln(p + 1e-30) + 1.0 else ln(p + 1e-30) - when { core == l -> 0.0; core.drop(1) == l.drop(1) -> CAPITAL; core == core.uppercase() -> ALL_CAPS; else -> MIXED }
            }
        }
        r -= 0.9 * (w.length - core.length)
        if (prices.size > 50_000) prices.clear()
        return r.toFloat().also { prices[w] = it }
    }

    private val steps = HashMap<String, Float>()
    /** The price of [next] after the unfinished word [start]. */
    fun letter(start: String, next: Char): Float {
        val key = start + next
        steps[key]?.let { return it }
        val c = next.lowercaseChar()
        val r = if (c !in 'a'..'z') -2f else {
            val z = letters(start); var h = 0; for (x in z.takeLast(3)) h = h * A + code(x)
            val m = mass(z); val t = if (m > 0) mass(z + c) / m else 0.0
            ln(0.75 * t + 0.25 * exp(habit[h * A + code(c)].toDouble()) + 1e-9).toFloat()
        }
        if (steps.size > 100_000) steps.clear()
        steps[key] = r
        return r
    }

    /** Known words one letter away from [word], the most used first. */
    fun near(word: String, most: Int = 3): List<String> {
        val l = word.lowercase()
        if (l.length < 3 || l.any { it !in 'a'..'z' }) return emptyList()
        val out = HashSet<String>()
        for (i in l.indices) {
            out += l.removeRange(i, i + 1)
            for (c in 'a'..'z') { out += l.replaceRange(i, i + 1, c.toString()); out += l.substring(0, i) + c + l.substring(i) }
            if (i + 1 < l.length) out += l.substring(0, i) + l[i + 1] + l[i] + l.substring(i + 2)
        }
        out -= l
        return out.map { it to shareOf(it) }.filter { it.second > 0f }.sortedByDescending { it.second }.take(most).map { if (word[0].isUpperCase()) it.first.replaceFirstChar(Char::uppercaseChar) else it.first }
    }

    companion object {
        private const val A = 27
        const val STEP = 0.28
        private const val OWN = 5e8
        private const val KNOWN = 0.05; private const val NEW = 0.02
        private const val CAPITAL = 0.8; private const val ALL_CAPS = 1.6; private const val MIXED = 9.0
        private val EDGE = charArrayOf('.', ',', '!', '?', ';', ':', '"', '\'', '(', ')')
    }
}
