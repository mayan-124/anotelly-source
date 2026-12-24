package app.anotelly.windows

import app.anotelly.core.ink.recognition.*
import app.anotelly.core.model.BrushSpec
import app.anotelly.core.model.Stroke
import app.anotelly.core.model.StrokePoints
import app.anotelly.windows.recognition.WindowsRecognizer
import kotlinx.coroutines.runBlocking
import java.io.File

/** One benchmark sample per line: id, start times, strokes ("x,y,ms x,y,ms;..."), separated by tabs (docs/features/beautify-reader.md). */
internal fun benchSamples(file: File): Sequence<Pair<String, List<Stroke>>> = file.readLines().asSequence().filter { it.isNotBlank() }.map { line ->
    val (id, starts, ink) = line.split('\t')
    val at = starts.split(',').map { it.toLong() }
    id to ink.split(';').mapIndexed { i, s ->
        val b = StrokePoints.Builder(); for (p in s.split(' ')) { val v = p.split(','); b.add(v[0].toFloat(), v[1].toFloat(), .5f, timeMs = v[2].toInt()) }
        Stroke("s$i", BrushSpec("ballpoint", -16777216, 1.6f), b.build(), startMs = at[i])
    }
}

/** Reads a benchmark file as the app does and writes id, time, reading, whole-line readings, words' readings. Not a test: started by hand. */
fun main(args: Array<String>) {
    if (args.size > 2) { newReader(args); kotlin.system.exitProcess(0) }
    runBlocking {
        val engine = WindowsRecognizer(); val options = ReadingOptions("en-US", keepNumbers = false)
        File(args[1]).printWriter(Charsets.UTF_8).use { out ->
            for ((id, strokes) in benchSamples(File(args[0]))) {
                val t = System.nanoTime()
                val read = HandwritingReader.read(engine, InkSegmenter.segment(strokes, options.gapShare, options.pauseMs), options)
                val ms = (System.nanoTime() - t) / 1e6
                val whole = engine.recognize("en-US", RecognitionRequest(strokes))
                out.println(listOf(id, "%.1f".format(java.util.Locale.ROOT, ms), read.joinToString(" ") { l -> l.words.joinToString(" ") { it.text } }, whole.joinToString("\u001f"),
                    read.flatMap { it.words }.joinToString("\u001e") { it.alternates.joinToString("\u001f") }).joinToString("\t"))
            }
        }
    }
    kotlin.system.exitProcess(0)
}

/** The app's own reader: args are samples, results, networks (with commas between), words.txt, "alone" or "both" (with the Windows engine) and the weights. */
private fun newReader(args: Array<String>) = runBlocking {
    val engine = WindowsRecognizer().takeIf { args.getOrNull(4) != "alone" }
    val reader = InkReader(args[2].split(',').map { InkNet.decode(File(it).readBytes()) }, WordPrices(File(args[3]).readText(), emptyList(), File(File(args[3]).parentFile, "pairs.txt").readText()), ReaderWeights.decode(File(args[5]).readText()))
    val seen = ArrayList<List<Pair<String, FloatArray>>>(); reader.trace = { seen += it }
    // "learn": ids are writer~text~number, in the order they were written. Words the reader is sure of are remembered as it read them; of the others and of the wrong ones every second is corrected.
    val learn = args.getOrNull(6) == "learn"; var writer = ""; var hand = HandMemory(); var n = 0
    File(args[1]).printWriter(Charsets.UTF_8).use { out ->
        for ((id, strokes) in benchSamples(File(args[0]))) {
            if (learn && id.substringBefore('~') != writer) { writer = id.substringBefore('~'); hand = HandMemory(); reader.remember(hand) }
            seen.clear(); val t = System.nanoTime()
            val words = InkSegmenter.segment(strokes).flatMap { l -> reader.line(l.words.flatMap { it.strokes }.sortedBy { it.startMs }, engine?.let { e -> { ink, before -> e.recognize("en-US", RecognitionRequest(ink, before)) } }) }
            val ms = (System.nanoTime() - t) / 1e6
            if (learn) { val said = id.split('~')[1]; val w = words.singleOrNull(); val right = w != null && w.text == said; val help = n++ % 2 == 0
                val text = if (!right && help) said else if (w != null && w.sure >= 0.9f) w.text else null
                if (text != null) HandWord.of(text, strokes, !right && help)?.let { hand = hand.with(HandWord(it.text, it.ink, it.taught, id)); reader.remember(hand) } }
            out.println(listOf(id, "%.1f".format(java.util.Locale.ROOT, ms), words.joinToString(" ") { it.text }, "", words.joinToString("\u001e") { w -> (listOf("%.3f".format(java.util.Locale.ROOT, w.sure), w.why.joinToString(",")) + w.alternates).joinToString("\u001f") }, seen.joinToString("\u001e") { l -> l.joinToString("\u001f") { (w, x) -> "$w\u001d${x.joinToString(",")}" } }).joinToString("\t"))
        }
    }
}
