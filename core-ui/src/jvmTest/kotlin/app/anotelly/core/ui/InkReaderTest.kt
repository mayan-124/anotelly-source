package app.anotelly.core.ui

import app.anotelly.core.ink.recognition.*
import app.anotelly.core.model.BrushSpec
import app.anotelly.core.model.Stroke
import app.anotelly.core.model.StrokePoints
import kotlinx.coroutines.runBlocking
import kotlin.math.abs
import kotlin.test.*

/** The app must read ink exactly as the network was trained: the example was worked out by scripts/beautify-reader/export.py. */
class InkReaderTest {
    private val example = resourceBytes("reader-example.txt").decodeToString().trim().lines()
    private val strokes = example[1].split(';').mapIndexed { i, s ->
        val b = StrokePoints.Builder(); for (p in s.split(' ')) { val v = p.split(','); b.add(v[0].toFloat(), v[1].toFloat(), .5f, timeMs = v[2].toInt()) }
        Stroke("s$i", BrushSpec("ballpoint", -16777216, 1.6f), b.build())
    }
    private val net = InkNet.decode(resourceBytes("ink/reader.bin")); private val words = resourceBytes("ink/words.txt").decodeToString()

    @Test fun featuresAndNetworkAgreeWithTheTraining() {
        val f = StrokeFeatures.of(strokes)!!; val (points, steps) = example[2].split(' ').map { it.toInt() }
        assertEquals(points, f.points)
        val want = example[3].split(' ').map { it.toFloat() }; var worst = 0f
        for (i in want.indices) worst = maxOf(worst, abs(want[i] - f.values[i / StrokeFeatures.SIZE * 37 * StrokeFeatures.SIZE + i % StrokeFeatures.SIZE]))
        assertTrue(worst < 0.002f, "features differ by $worst")
        val o = net.run(f); assertEquals(steps, o.steps)
        val same = example[5].split(' ').mapIndexed { t, k -> (0 until o.width).maxBy { o.log[t * o.width + it] } == k.toInt() }
        assertTrue(same.count { it } >= same.size * 0.97, "the likeliest letter agrees in ${same.count { it }} of ${same.size} steps")
        val t = System.nanoTime(); repeat(10) { net.run(f) }; println("network ${(System.nanoTime() - t) / 1e7} ms for ${o.steps} steps")
    }
    @Test fun pricesKnowWordsAndLetYouAddYourOwn() {
        val p = WordPrices(words); assertTrue(p.word("because") > p.word("becaude") + 2); assertTrue(p.word("the") > p.word("thy")); assertTrue(p.word("The") < p.word("the")); assertTrue(p.word("tHe") < p.word("The") - 5)
        assertTrue(p.knows("Water,") && !p.knows("Zoomli")); val own = WordPrices(words, listOf("Zoomli", "Zora Quill")); assertTrue(own.knows("zoomli")); assertTrue(own.word("Zoomli") > p.word("Zoomli") + 4)
        assertTrue("water" in p.near("waber")); assertTrue(p.near("xx").isEmpty()); assertTrue(p.letter("wat", 'e') > p.letter("wat", 'q'))
    }
    @Test fun wordsThatGoTogether() {
        val p = WordPrices(words, pairs = resourceBytes("ink/pairs.txt").decodeToString())
        assertTrue(p.after("action has", "an") > 2f); assertTrue(p.after("travel in", "a") > 2f); assertEquals(0f, p.after("has", "am")); assertEquals(0f, p.after("It has.", "an")); assertEquals(0f, p.after("", "an")); assertEquals(0f, p.after("qqq", "an"))
        assertEquals(p.after("has", "an"), p.after("Has", "An"))
    }
    @Test fun aLineIsReadWordByWord() = runBlocking<Unit> {
        val r = InkReader(net, WordPrices(words), ReaderWeights.decode(resourceBytes("ink/reader.txt").decodeToString())); val t = System.nanoTime(); val read = r.line(strokes); println("line ${(System.nanoTime() - t) / 1000000} ms: ${read.joinToString(" ") { it.text + " %.2f".format(it.sure) }} <- ${example[0]}")
        assertEquals(strokes.map { it.id }.toSet(), read.flatMap { w -> w.strokes.map { it.id } }.toSet()); assertEquals(strokes.size, read.sumOf { it.strokes.size })
        assertTrue(r.line(emptyList()).isEmpty())
        val dot = Stroke("d", BrushSpec("ballpoint", 0, 1f), StrokePoints.Builder().add(5f, 5f, .5f).build()); r.line(listOf(dot))
    }
    @Test fun everyListedReaderIsThereAndReads() = runBlocking<Unit> {
        assertEquals("strong", ReaderModel.of("").id); assertEquals("standard", ReaderModel.of("standard").id); assertEquals(ReaderModel.all.first(), ReaderModel.of("gone"))
        for (m in ReaderModel.all) {
            assertTrue(m.label.isNotBlank() && m.hint.isNotBlank())
            val r = InkReader(m.nets.map { InkNet.decode(resourceBytes("ink/$it")) }, WordPrices(words), ReaderWeights.decode(resourceBytes("ink/${m.weights}").decodeToString()))
            val read = r.line(strokes).joinToString(" ") { it.text }; val right = example[0].lowercase().split(' ').count { it in read.lowercase().split(' ') }; assertTrue(right >= 6, "${m.id}: $read")
        }
        assertFailsWith<IllegalArgumentException> { ReaderWeights.decode("judge=1 2") }
    }
    @Test fun theHandIsRememberedAndForgotten() = runBlocking<Unit> {
        fun ink(n: Int) = strokes.take(3).map { it.copy(id = "$n-${it.id}") }
        var m = HandMemory(); assertNull(HandWord.of("two words", ink(0), true)); assertNull(HandWord.of("a", emptyList(), true))
        for (i in 0 until 10) m = m.with(HandWord.of("same", ink(i), taught = i == 0)!!)
        assertEquals(HandMemory.SAME, m.words.size); assertTrue(m.words.any { it.taught }, "what the user taught stays longest")
        val back = HandMemory.decode(m.encode()); assertEquals(m.encode(), back.encode()); assertEquals("same", back.words[0].text); assertTrue(back.words[0].strokes().size == 3)
        assertEquals(m.words.size - 1, m.without("9-s0").words.size); assertSame(m, m.without("nobody"))
        for (i in 0 until 400) m = m.with(HandWord.of("w$i", ink(100 + i), taught = false)!!); assertEquals(HandMemory.MOST, m.words.size)
        assertTrue(HandMemory.decode(null).words.isEmpty() && HandMemory.decode("rubbish\nt\tx").words.isEmpty())
    }
    @Test fun gettingUsedToAHandReadsTheSameInkSurer() = runBlocking<Unit> {
        val m = ReaderModel.of("standard"); val r = InkReader(net, WordPrices(words), ReaderWeights.decode(resourceBytes("ink/${m.weights}").decodeToString()))
        val before = r.line(strokes); var hand = HandMemory(); val said = example[0].split(' ')
        if (before.size == said.size) for ((w, t) in before.zip(said)) hand = hand.with(HandWord.of(t, w.strokes, true)!!)
        assertTrue(hand.words.size >= 6); r.remember(hand)
        val after = r.line(strokes); assertEquals(example[0].lowercase(), after.joinToString(" ") { it.text }.lowercase()); assertTrue(after.sumOf { it.sure.toDouble() } >= before.sumOf { it.sure.toDouble() } - 0.02)
        r.remember(HandMemory()); assertEquals(before.map { it.text to it.sure }, r.line(strokes).map { it.text to it.sure }, "forgotten means forgotten")
    }
}
