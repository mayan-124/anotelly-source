package app.anotelly.core.ui

import app.anotelly.core.ink.recognition.*
import app.anotelly.core.storage.RecognitionSample

private fun tokens(text: String) = text.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }

private fun points(text: String) = buildList {
    var i = 0
    while (i < text.length) {
        val start = i++
        if (text[start].isHighSurrogate() && i < text.length && text[i].isLowSurrogate()) i++
        add(text.substring(start, i))
    }
}

// Linear space. Resolve equal-cost alignments by retaining more exact hits.
private data class Alignment(val edits: Int, val exact: Int = 0, val three: Int = 0, val five: Int = 0)
private val best = compareBy<Alignment> { it.edits }.thenByDescending { it.exact }

private fun align(ref: List<String>, actual: List<String>, candidates: List<List<String>>? = null): Alignment {
    val row = Array(actual.size + 1) { Alignment(it) }
    for ((i, word) in ref.withIndex()) {
        var previous = row[0]
        row[0] = Alignment(i + 1)
        for (j in actual.indices) {
            val above = row[j + 1]
            val left = row[j]
            val match = actual[j] == word
            val rank = candidates?.get(j)?.indexOf(word) ?: -1
            val diagonal = Alignment(previous.edits + if (match) 0 else 1,
                previous.exact + if (match) 1 else 0,
                previous.three + if (rank in 0..2) 1 else 0,
                previous.five + if (rank in 0..4) 1 else 0)
            row[j + 1] = minOf(diagonal, above.copy(edits = above.edits + 1),
                left.copy(edits = left.edits + 1), best)
            previous = above
        }
    }
    return row.last()
}

class RecognitionScore {
    var words = 0
    var chars = 0
    var wordErrors = 0
    var charErrors = 0
    var exact = 0
    var top3 = 0
    var top5 = 0
    var missing = 0
    var grouping = 0
    var negatives = 0
    var falseReads = 0
    var samples = 0

    fun add(label: String, groups: List<List<String>>, negative: Boolean = false) {
        samples++
        val choices = groups.map { group -> group.map { it.trim() }.filter { it.isNotBlank() }.distinct() }
        val output = choices.flatMap { tokens(it.firstOrNull().orEmpty()) }
        if (negative) {
            negatives++
            if (output.isNotEmpty()) falseReads++
            return
        }
        val reference = tokens(label)
        if (reference.size != groups.size) grouping++
        missing += choices.count { it.isEmpty() } + (reference.size - groups.size).coerceAtLeast(0)
        // Phrase candidates cannot stand in for a single word alternative.
        val ranks = choices.flatMap { group ->
            val parts = tokens(group.firstOrNull().orEmpty())
            if (parts.size == 1) listOf(group) else parts.map { listOf(it) }
        }
        val result = align(reference, output, ranks)
        words += reference.size
        wordErrors += result.edits
        exact += result.exact
        top3 += result.three
        top5 += result.five
        val expected = points(reference.joinToString(" "))
        chars += expected.size
        charErrors += align(expected, points(output.joinToString(" "))).edits
    }

    override fun toString(): String {
        fun rate(n: Int, d: Int) = if (d == 0) "n/a" else "${kotlin.math.round(10000.0 * n / d) / 100}% ($n/$d)"
        return "$samples samples · WER ${rate(wordErrors, words)} · CER ${rate(charErrors, chars)}\n" +
            "Character accuracy ${rate(chars - charErrors, chars)} · Exact ${rate(exact, words)}\n" +
            "Top 3 ${rate(top3, words)} · Top 5 ${rate(top5, words)}\n" +
            "$missing missing · $grouping group count mismatches · Non-text read ${rate(falseReads, negatives)}"
    }
}

internal suspend fun scoreSamples(
    engine: HandwritingRecognizer, options: ReadingOptions, samples: List<RecognitionSample>,
): RecognitionScore {
    require(samples.all { it.language == options.language } && samples.map { it.heldOut }.distinct().size <= 1)
    val score = RecognitionScore()
    for (sample in samples) {
        val lines = InkSegmenter.segment(sample.strokes, options.gapShare, options.pauseMs)
        val readings = HandwritingReader.read(engine, lines, options.copy(dictionary = emptyList()))
        score.add(sample.label, readings.flatMap { line -> line.words.map { it.alternates } }, sample.negative)
    }
    return score
}

/** Keep the first report immutable. No stroke or reference text enters the settings store. */
internal suspend fun comparePersonal(
    engine: HandwritingRecognizer, options: ReadingOptions, platform: String,
    digest: String, samples: List<RecognitionSample>,
    read: suspend (String) -> String?, write: suspend (String, String) -> Unit,
): String {
    val key = "lab.freeze.$platform.${options.language}"
    val identity = "$digest/${options.gapShare}/${options.pauseMs}/${options.keepNumbers}"
    val frozen = read(key)
    if (!frozen.isNullOrEmpty() && frozen != identity)
        return "Samples or settings changed. Restore them or reset the freeze."
    require(samples.all { it.language == options.language })
    require(listOf(false, true).all { held -> samples.any { it.heldOut == held && !it.negative } })
    if (engine.modelState(options.language) != ModelState.Ready) return "Language unavailable"
    if (frozen.isNullOrEmpty()) write(key, identity)
    val report = listOf(false, true).map { test ->
        val split = if (test) "Held out" else "Tune"
        "$split · " + scoreSamples(engine, options, samples.filter { it.heldOut == test })
    }.joinToString("\n")
    val previous = read("$key.baseline")
    if (previous.isNullOrEmpty()) write("$key.baseline", report)
    return "Personal · $platform · ${options.language}\n$report" +
        if (previous.isNullOrEmpty()) "\nBaseline saved" else "\nFrozen baseline\n$previous"
}
