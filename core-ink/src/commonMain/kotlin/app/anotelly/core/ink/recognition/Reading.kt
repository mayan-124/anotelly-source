package app.anotelly.core.ink.recognition

/** Recognition options the user sets. */
data class ReadingOptions(
    val language: String,
    val dictionary: List<String> = emptyList(),
    val keepNumbers: Boolean = true,
    val gapShare: Float = 0.9f,
    val pauseMs: Int = 400,
)

/** What was read for one word of ink. */
data class WordReading(
    val word: InkWord,
    /** The chosen reading; empty when the engine read nothing. */
    val text: String,
    /** Other readings, best first, [text] included. */
    val alternates: List<String>,
    /** Suggested: leave the ink as it is. */
    val keepInk: Boolean,
    /** How sure the reading is (0 to 1), when the app's own reader made it. */
    val sure: Float? = null,
)

data class LineReading(val line: InkLine, val words: List<WordReading>)

private const val MAX_ALTERNATES = 6

/** True for text with no letters: numbers, sums, punctuation. */
fun isNumberOrSymbol(text: String): Boolean = text.isNotEmpty() && text.none { it.isLetter() }

fun editDistance(a: String, b: String): Int {
    val row = IntArray(b.length + 1) { it }
    for (i in 1..a.length) {
        var prev = row[0]
        row[0] = i
        for (j in 1..b.length) {
            val next = minOf(row[j] + 1, row[j - 1] + 1, prev + if (a[i - 1] == b[j - 1]) 0 else 1)
            prev = row[j]
            row[j] = next
        }
    }
    return row[b.length]
}

/**
 * Orders a word's [candidates] with the user's words: a reading that is one of them (in any case)
 * wins and takes their spelling; a user word close to the best reading is offered second.
 */
fun applyDictionary(candidates: List<String>, dictionary: List<String>): List<String> {
    val clean = candidates.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
    if (clean.isEmpty() || dictionary.isEmpty()) return clean.take(MAX_ALTERNATES)
    for (c in clean) {
        val own = dictionary.firstOrNull { it.equals(c, ignoreCase = true) } ?: continue
        return (listOf(own) + clean.filter { !it.equals(own, ignoreCase = true) }).take(MAX_ALTERNATES)
    }
    val top = clean[0].lowercase()
    val near = dictionary
        .map { it to editDistance(it.lowercase(), top) }
        .filter { (w, d) -> w.length >= 4 && d <= if (w.length >= 6) 3 else 1 }
        .sortedBy { it.second }
        .take(2)
        .map { it.first }
    return (listOf(clean[0]) + near + clean.drop(1)).distinct().take(MAX_ALTERNATES)
}

/** Reads handwriting word by word, using the whole line as context. */
object HandwritingReader {
    suspend fun read(
        recognizer: HandwritingRecognizer,
        lines: List<InkLine>,
        options: ReadingOptions,
        /** The app's own reader with the device engine's opinion, for languages it knows. */
        reader: InkReader? = null, second: (suspend (List<app.anotelly.core.model.Stroke>, String) -> List<String>)? = null,
        onProgress: (done: Int, total: Int) -> Unit = { _, _ -> },
    ): List<LineReading> {
        if (reader != null) {
            var ready = 0; val all = lines.sumOf { it.words.size }
            return lines.map { line ->
                val order = line.words.flatMap { it.strokes }.sortedBy { it.startMs }
                val words = reader.line(order, second).map { w ->
                    val options1 = applyDictionary(w.alternates, options.dictionary)
                    val text = options1.firstOrNull().orEmpty()
                    WordReading(InkWord(w.strokes, InkSegmenter.metrics(w.strokes, line.metrics.xHeight)), text, options1, text.isEmpty() || options.keepNumbers && isNumberOrSymbol(text), w.sure)
                }
                ready += line.words.size; onProgress(ready, all)
                LineReading(line, words)
            }
        }
        val total = lines.sumOf { it.words.size }
        var done = 0
        return lines.map { line ->
            val m = line.metrics
            val width = m.width
            val height = m.xHeight * 3
            fun request(strokes: List<app.anotelly.core.model.Stroke>, before: String) =
                RecognitionRequest(strokes, before, width, height, options.dictionary)

            // The whole line first: its words are used when it splits into as many as we found.
            val whole = if (line.words.size < 2) emptyList() else
                recognizer.recognize(options.language, request(line.words.flatMap { it.strokes }, ""))
            val tokens = whole.firstOrNull()?.trim()?.split(Regex("\\s+"))?.takeIf { it.size == line.words.size }
            var before = ""
            val words = line.words.mapIndexed { i, word ->
                val own = recognizer.recognize(options.language, request(word.strokes, before))
                val candidates = applyDictionary(listOfNotNull(tokens?.get(i)) + own, options.dictionary)
                val text = candidates.firstOrNull().orEmpty()
                before = (if (before.isEmpty()) text else "$before $text").takeLast(40)
                onProgress(++done, total)
                WordReading(word, text, candidates, keepInk = text.isEmpty() || (options.keepNumbers && isNumberOrSymbol(text)))
            }
            LineReading(line, words)
        }
    }
}
