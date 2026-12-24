package app.anotelly.windows

import app.anotelly.core.ink.recognition.*
import app.anotelly.core.ui.RecognitionScore
import app.anotelly.windows.recognition.WindowsRecognizer
import kotlinx.coroutines.runBlocking
import java.io.File
import java.util.Locale
import kotlin.random.Random

/** Explicit PC-only baseline. No prompts, traces or individual readings in the report. */
fun main(args: Array<String>) = runBlocking {
    val knownBoundary = args.singleOrNull() == "known-boundary"
    val root = File(requireNotNull(System.getenv("LOCALAPPDATA")), "AnotellyEvaluation")
    val samples = UjiCharacters.freeze(root.resolve("raw/uji2/ujipenchars2.txt"), root.resolve("uji-v1.manifest"))
    val engine = WindowsRecognizer()
    val options = ReadingOptions("en-US")
    check(engine.modelState(options.language) == ModelState.Ready)
    val selected = if (knownBoundary) samples.filterNot { it.heldOut } else samples
    for ((held, cohort) in selected.groupBy { it.heldOut }.toSortedMap()) {
        val writers = cohort.groupBy { it.session }
        var missing = 0
        var empty = 0
        var grouping = 0
        val rows = writers.values.map { group ->
            val score = RecognitionScore()
            var exact = 0
            for (sample in group) {
                val lines = if (knownBoundary) {
                    val m = InkSegmenter.metrics(sample.strokes)
                    listOf(InkLine(listOf(InkWord(sample.strokes, m)), m))
                } else InkSegmenter.segment(sample.strokes, options.gapShare, options.pauseMs)
                val readings = HandwritingReader.read(engine, lines, options)
                val groups = readings.flatMap { line -> line.words.map { it.alternates } }
                score.add(sample.label, groups)
                val output = groups.mapNotNull { it.firstOrNull()?.trim()?.takeIf(String::isNotEmpty) }
                if (output.isEmpty()) empty++
                if (output.singleOrNull() == sample.label) exact++
            }
            check(score.chars == group.size && score.words == group.size)
            missing += score.missing
            grouping += score.grouping
            intArrayOf(exact, score.charErrors, score.chars - score.charErrors, score.top3, score.top5)
        }
        check(writers.values.all { it.size == 194 })
        val random = Random(20261214)
        val boot = Array(10000) {
            val sum = IntArray(5)
            repeat(rows.size) {
                val row = rows.random(random)
                for (i in sum.indices) sum[i] += row[i]
            }
            sum
        }
        fun pct(n: Int) = String.format(Locale.ROOT, "%.2f", 100.0 * n / cohort.size)
        println("UJI public writers only held=$held writers=${rows.size} n=${cohort.size} skipped=0 empty=$empty missing=$missing grouping=$grouping")
        listOf("exact", "CER", "accuracy", "alignedTop3", "alignedTop5").forEachIndexed { i, name ->
            val total = rows.sumOf { it[i] }
            val dist = boot.map { it[i] }.sorted()
            println("UJI $name $total ${pct(total)} [${pct(dist[249])},${pct(dist[9749])}]")
        }
    }
}
