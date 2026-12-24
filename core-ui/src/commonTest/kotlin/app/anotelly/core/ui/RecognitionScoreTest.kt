package app.anotelly.core.ui

import kotlin.test.*
import app.anotelly.core.ink.recognition.*
import app.anotelly.core.model.*
import app.anotelly.core.storage.RecognitionSample
import kotlinx.coroutines.test.runTest

class RecognitionScoreTest {
    @Test fun freezeSeparatesPersonalResultsAndRejectsDriftBeforeReading() = runTest {
        val settings = mutableMapOf<String, String>()
        val stroke = Stroke("one", BrushSpec("pen", -1, 1f), StrokePoints.Builder().apply {
            add(1f, 2f, 0.5f, timeMs = 0)
            add(6f, 14f, 0.5f, timeMs = 10)
        }.build())
        val tune = RecognitionSample("one", false, "en", "first", false, listOf(stroke))
        val held = tune.copy(session = "two", heldOut = true, label = "second")
        var calls = 0
        var answer = "first"
        val engine = object : HandwritingRecognizer {
            override val languages = listOf(RecognitionLanguage("en", "English"))
            override val downloadable = false
            override suspend fun modelState(tag: String) = ModelState.Ready
            override suspend fun recognize(tag: String, request: RecognitionRequest): List<String> {
                assertTrue(settings.containsKey("lab.freeze.Test.en"))
                calls++
                return listOf(answer)
            }
        }
        suspend fun compare(hash: String = "fixed", pause: Int = 400) =
            comparePersonal(engine, ReadingOptions("en", pauseMs = pause), "Test", hash,
                listOf(tune, held), { settings[it] }, { k, v -> settings[k] = v })
        val initial = compare()
        assertTrue(initial.contains("Personal · Test") && initial.contains("Baseline saved"))
        val baseline = settings.toMap()
        assertTrue(compare("new").contains("changed"))
        assertTrue(compare(pause = 500).contains("changed"))
        assertEquals(2, calls)
        answer = "second"
        val again = compare()
        assertTrue(again.contains("Frozen baseline") && again.contains("Held out") && again.contains("Tune"))
        assertEquals(4, calls)
        assertEquals(baseline, settings)
    }

    @Test fun runnerUsesStoredInkAndIsolation() = runTest {
        val points = StrokePoints.Builder()
        points.add(1f, 1f, 0.5f, timeMs = 0)
        points.add(4f, 20f, 0.5f, timeMs = 41)
        val stroke = Stroke("one", BrushSpec("pen", -1, 2f), points.build(), 123L)
        val engine = object : HandwritingRecognizer {
            override val languages = listOf(RecognitionLanguage("en", "English"))
            override val downloadable = false
            override suspend fun modelState(tag: String) = ModelState.Ready
            override suspend fun recognize(tag: String, request: RecognitionRequest): List<String> {
                assertSame(stroke, request.strokes.single())
                assertTrue(request.words.isEmpty())
                return listOf("test", "text")
            }
        }
        val sample = RecognitionSample("a", false, "en", "text", false, listOf(stroke))
        val options = ReadingOptions("en", listOf("private"))
        val score = scoreSamples(engine, options, listOf(sample))
        assertEquals(1, score.top3)
        assertEquals(1, score.charErrors)
        assertFailsWith<IllegalArgumentException> {
            scoreSamples(engine, options, listOf(sample, sample.copy(heldOut = true)))
        }
    }
    @Test fun shiftedCandidatesAndDeletions() {
        val score = RecognitionScore()
        score.add("One two three", listOf(listOf("extra"), listOf("One"), listOf("too", "two"), listOf("three")))
        assertEquals(2, score.wordErrors)
        assertEquals(2, score.exact)
        assertEquals(3, score.top3)
        assertEquals(1, score.grouping)
        score.add("lost", listOf(emptyList()))
        assertEquals(1, score.missing)
        assertEquals(3, score.wordErrors)
        score.add("five", listOf(listOf("a","b","c","d","five")))
        assertEquals(3, score.top3)
        assertEquals(4, score.top5)
    }

    @Test fun emptyNonTextAndUnicode() {
        val score = RecognitionScore()
        assertTrue("n/a" in score.toString())
        score.add("shape", listOf(listOf("A")), true)
        assertEquals(1, score.falseReads)
        assertEquals(0, score.words)
        score.add(" A   😀 ", listOf(listOf("A"), listOf("😀")))
        assertEquals(3, score.chars)
        assertEquals(0, score.charErrors)
        assertEquals(2, score.exact)
    }
}
