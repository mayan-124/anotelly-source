package app.anotelly.core.ink.recognition

import app.anotelly.core.model.BrushSpec
import app.anotelly.core.model.Stroke
import app.anotelly.core.model.StrokePoints
import kotlin.coroutines.Continuation
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.coroutines.startCoroutine
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** A zig-zag "letter": 6 units wide, from y (top) to y + 10 (baseline). */
private fun letter(id: String, x: Float, y: Float = 100f, start: Long = 0L): Stroke {
    val b = StrokePoints.Builder()
    val xs = floatArrayOf(0f, 1.5f, 3f, 4.5f, 6f)
    var t = 0
    for (k in xs.indices) {
        val from = if (k % 2 == 0) y else y + 10
        val to = if (k % 2 == 0) y + 10 else y
        for (i in 0..5) { b.add(x + xs[k] * i / 5f, from + (to - from) * i / 5f, 0.5f, timeMs = t); t += 4 }
    }
    return Stroke(id, BrushSpec("pen", -16777216, 1f), b.build(), start)
}

private fun <T> sync(block: suspend () -> T): T {
    var result: Result<T>? = null
    block.startCoroutine(Continuation(EmptyCoroutineContext) { result = it })
    return result!!.getOrThrow()
}

private fun ids(lines: List<InkLine>) = lines.map { l -> l.words.map { w -> w.strokes.joinToString("") { it.id } } }

class RecognitionTest {
    @Test
    fun textStopsAtThePageEdge() {
        val font = object : FontMetrics {
            override val xHeight = 0.5f
            override val capHeight = 0.7f
            override fun shape(text: String) = TextShape(0f, -0.5f, text.length * 0.5f, 0f)
        }
        val ink = InkMetrics(500f, 80f, 590f, 100f, 100f, 10f)
        val items = listOf(Typesetter.Item(ink, "moonmoonmoon"))
        fun right(maxRight: Float) = Typesetter.place(ink, items, font, TypesetOptions(snapping = 1f), maxRight)[0]!!
            .let { it.originX + 12 * 0.5f * it.size * it.stretch }
        assertTrue(right(Float.POSITIVE_INFINITY) > 595f)
        assertTrue(right(595f) <= 595.01f)
    }

    @Test
    fun wordsAreSplitByGapAndLinesByHeight() {
        val strokes = listOf(
            letter("a", 10f), letter("b", 17f), letter("c", 40f),
            letter("d", 10f, 130f), letter("e", 17f, 130f),
        )
        assertEquals(listOf(listOf("ab", "c"), listOf("de")), ids(InkSegmenter.segment(strokes)))
    }

    @Test
    fun aPauseLetsASmallerGapSeparateWords() {
        // A gap of 6 units between 10-unit letters is under the 0.9 share on its own.
        fun pair(pause: Long) = listOf(letter("a", 10f, start = 1000), letter("b", 22f, start = 1000 + 116 + pause))
        assertEquals(listOf(listOf("ab")), ids(InkSegmenter.segment(pair(100))))
        assertEquals(listOf(listOf("a", "b")), ids(InkSegmenter.segment(pair(900))))
        // Without start times only the geometry counts.
        assertEquals(listOf(listOf("ab")), ids(InkSegmenter.segment(listOf(letter("a", 10f), letter("b", 22f)))))
    }

    @Test
    fun aLateDotJoinsTheWordItSitsOver() {
        val dot = Stroke("i", BrushSpec("pen", -16777216, 1f), StrokePoints.Builder().apply { add(12f, 95f, 0.5f); add(12.5f, 95.5f, 0.5f, timeMs = 4) }.build())
        val lines = InkSegmenter.segment(listOf(letter("a", 10f), letter("b", 40f), dot))
        assertEquals(listOf(listOf("ai", "b")), ids(lines))
    }

    @Test
    fun baselineAndLetterHeightOfFlatWriting() {
        val m = InkSegmenter.metrics(listOf(letter("a", 10f), letter("b", 17f)))
        assertEquals(110f, m.baseline, 0.5f)
        assertEquals(10f, m.xHeight, 0.5f)
    }

    @Test
    fun theUsersWordsArePreferred() {
        assertEquals(listOf("Zoomli", "200mli"), applyDictionary(listOf("200mli", "zoomli"), listOf("Zoomli")))
        // Close to the best reading: offered, not chosen.
        assertEquals(listOf("200mli", "Zoomli"), applyDictionary(listOf("200mli"), listOf("Zoomli")))
        assertEquals(listOf("cat"), applyDictionary(listOf("cat", "cat", " "), listOf("Zoomli")))
        assertTrue(isNumberOrSymbol("3,14"))
        assertFalse(isNumberOrSymbol("a1"))
    }

    private class Fake(val answers: (RecognitionRequest) -> List<String>) : HandwritingRecognizer {
        val requests = ArrayList<RecognitionRequest>()
        override val languages = listOf(RecognitionLanguage("en-US", "English"))
        override val downloadable = false
        override suspend fun modelState(tag: String) = ModelState.Ready
        override suspend fun recognize(tag: String, request: RecognitionRequest): List<String> {
            requests += request
            return answers(request)
        }
    }

    @Test
    fun theLineIsContextAndNumbersStayInk() {
        val lines = InkSegmenter.segment(listOf(letter("a", 10f), letter("b", 40f)))
        val fake = Fake { r -> if (r.strokes.size == 2) listOf("the 42") else if (r.strokes[0].id == "a") listOf("tho", "the") else listOf("42") }
        val words = sync { HandwritingReader.read(fake, lines, ReadingOptions("en-US")) }[0].words
        assertEquals("the", words[0].text) // the line's reading wins over the word's own
        assertEquals(listOf("the", "tho"), words[0].alternates)
        assertTrue(words[1].keepInk)
        assertEquals("the", fake.requests.last().preContext)
        assertTrue(fake.requests.all { it.areaWidth > 0f && it.areaHeight > 0f })
    }

    /** Letters with tails and bars stay in their line; two real lines stay two. */
    @Test
    fun tailsBelongToTheirLine() {
        fun box(id: String, l: Float, t: Float, r: Float, b: Float) = Stroke(id, app.anotelly.core.model.BrushSpec("pen", 0, 1f), app.anotelly.core.model.StrokePoints.Builder().apply { for (i in 0..12) { val k = i / 12f; add(l + (r - l) * k, if (i % 6 < 3) t + (b - t) * (i % 6) / 3f else b - (b - t) * (i % 6 - 3) / 3f, .5f, timeMs = i * 8) } }.build())
        // g e n r e, as someone really wrote it.
        val genre = listOf(box("g", 60f, 108f, 82f, 151f), box("e", 88f, 109f, 100f, 121f), box("n", 103f, 109f, 129f, 121f), box("r", 134f, 107f, 145f, 120f), box("e2", 154f, 110f, 178f, 121f))
        assertEquals(listOf(listOf("g", "e", "n", "r", "e2")), InkSegmenter.segment(genre).map { l -> l.words.flatMap { it.strokes }.map { it.id } })
        val below = genre.map { s -> s.copy(id = s.id + "b", points = app.anotelly.core.model.StrokePoints.Builder().apply { for (i in 0 until s.points.size) add(s.points.x(i), s.points.y(i) + 46f, .5f) }.build()) }
        assertEquals(listOf(5, 5), InkSegmenter.segment(genre + below).map { l -> l.words.sumOf { it.strokes.size } })
    }

    /** Found on a friend's phone: words written under each other, close, with tall capitals and tails, were read as one. */
    @Test
    fun wordsUnderEachOtherStayOnTheirOwnLines() {
        // A cursive word in one stroke: a capital rising 14 above the baseline, four letters 10 high and a tail 12 below.
        fun word(id: String, base: Float, start: Long) = Stroke(id, BrushSpec("pen", 0, 1f), StrokePoints.Builder().apply {
            val shape = listOf(0f to 0f, 3f to -24f, 8f to -12f, 12f to 0f) + (0..15).map { 14f + it * 2.5f to if (it % 2 == 0) -10f else 0f } + listOf(54f to -10f, 55f to 12f, 50f to 8f, 62f to -10f, 66f to 0f)
            var t = 0
            for ((a, b) in shape.zipWithNext()) for (k in 0 until 6) { add(20f + a.first + (b.first - a.first) * k / 6f, base + a.second + (b.second - a.second) * k / 6f, .5f, timeMs = t); t += 8 }
        }.build(), startMs = start)
        for (pitch in listOf(22f, 26f, 32f)) {
            val three = (0..2).map { word("w$it", 100f + it * pitch, 1_000L + it * 2_000L) }
            assertEquals(listOf(listOf("w0"), listOf("w1"), listOf("w2")), ids(InkSegmenter.segment(three)), "lines $pitch apart")
        }
    }

    /** A fresh copy of the code on Windows can give the word lists Windows line ends: every word then had a stray sign. */
    @Test
    fun wordListsWithWindowsLineEndsAreRead() {
        val prices = WordPrices("the!\r\ncat#\r\n", pairs = "the cat5\r\n")
        assertTrue(prices.knows("cat") && prices.knows("the"))
        assertTrue(prices.word("cat") > prices.word("qzx"))
    }

    private val font = object : FontMetrics {
        override val xHeight = 0.5f
        override val capHeight = 0.7f
        override fun shape(text: String) = TextShape(0f, -0.7f, text.length * 0.5f, 0f)
    }

    @Test
    fun snappingMovesBetweenTheInkAndAStraightLine() {
        val line = InkMetrics(0f, 0f, 100f, 25f, baseline = 20f, xHeight = 10f)
        val items = listOf(
            Typesetter.Item(InkMetrics(0f, 8f, 30f, 18f, 18f, 8f), "one"),
            Typesetter.Item(InkMetrics(60f, 10f, 95f, 22f, 22f, 12f), "two"),
        )
        val asWritten = Typesetter.place(line, items, font, TypesetOptions(unifySize = false, snapping = 0f))
        assertEquals(18f, asWritten[0]!!.baseline)
        assertEquals(60f, asWritten[1]!!.originX)
        // Between what the height asks for (16 and 24) and what the width asks for (20 and 23.3).
        assertEquals(kotlin.math.sqrt(16f * 20f), asWritten[0]!!.size, 0.01f)
        assertEquals(kotlin.math.sqrt(24f * 35f / 1.5f), asWritten[1]!!.size, 0.01f)
        val straight = Typesetter.place(line, items, font, TypesetOptions(unifySize = true, snapping = 1f))
        assertEquals(straight[0]!!.baseline, straight[1]!!.baseline)
        assertEquals(straight[0]!!.size, straight[1]!!.size)
        assertEquals(1f, straight[1]!!.stretch)
        // A kept word is not placed and does not drag its neighbour.
        val kept = Typesetter.place(line, listOf(Typesetter.Item(items[0].ink, null), items[1]), font, TypesetOptions(snapping = 0f))
        assertEquals(null, kept[0])
        assertEquals(60f, kept[1]!!.originX)
    }
}
