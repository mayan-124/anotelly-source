package app.anotelly.core.ui

/*
 * How the settings search reads what is typed (docs/features/settings.md): every word that matters has to be found,
 * a setting's own name counts for more than the words around it, and a slip of the finger is forgiven when nothing
 * matches as typed.
 */

/** Words that say nothing about which setting is meant: "how to turn on dark mode" is a search for "dark mode". */
private val FILLER = setOf("a", "an", "and", "are", "can", "change", "do", "for", "how", "i", "in", "is", "my", "of", "off", "on", "option", "options", "set", "setting", "settings", "the", "to", "turn")

// Marks stay with their letters, or Hindi words would fall apart.
private val BETWEEN = Regex("[^\\p{L}\\p{M}\\p{N}]+")

private fun words(text: String) = text.lowercase().split(BETWEEN).filter { it.isNotEmpty() }

/** The words of [query] that are looked for. */
internal fun searchTerms(query: String): List<String> = words(query).let { all -> all.filter { it !in FILLER }.ifEmpty { all } }

/**
 * How well [query] fits a setting called [name], found by [keywords] and kept in [place]; 0 when some word of it is
 * nowhere. With [typos], a letter wrong, missing or extra still counts.
 */
internal fun searchScore(query: String, name: String, keywords: String, place: String, typos: Boolean = false): Int {
    val terms = searchTerms(query)
    if (terms.isEmpty()) return 0
    val fields = listOf(words(name) to 4, words(keywords) to 2, words(place) to 1)
    var total = 0
    for (term in terms) {
        val best = fields.maxOf { (field, weight) -> weight * (field.maxOfOrNull { fit(term, it, typos) } ?: 0) }
        if (best == 0) return 0
        total += best
    }
    return total
}

private fun fit(term: String, word: String, typos: Boolean): Int = when {
    word == term -> 4
    word.startsWith(term) -> 3
    term.length >= 3 && term in word -> 2
    typos && term.length >= 4 && close(term, word, if (term.length >= 8) 2 else 1) -> 1
    else -> 0
}

/** Whether [term] is within [slips] edits of [word] or of the start of it (a word still being typed). */
private fun close(term: String, word: String, slips: Int): Boolean {
    var before = IntArray(word.length + 1)
    var row = IntArray(word.length + 1) { it }
    for (i in 1..term.length) {
        val next = IntArray(word.length + 1)
        next[0] = i
        for (j in 1..word.length) {
            next[j] = minOf(next[j - 1] + 1, row[j] + 1, row[j - 1] + if (term[i - 1] == word[j - 1]) 0 else 1)
            // Two letters the wrong way round are one slip.
            if (i > 1 && j > 1 && term[i - 1] == word[j - 2] && term[i - 2] == word[j - 1]) next[j] = minOf(next[j], before[j - 2] + 1)
        }
        before = row
        row = next
    }
    return (maxOf(0, term.length - slips)..word.length).any { row[it] <= slips }
}
