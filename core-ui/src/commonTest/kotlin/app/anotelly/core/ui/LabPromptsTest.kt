package app.anotelly.core.ui

import app.anotelly.core.storage.RecognitionSample
import kotlin.test.*

class LabPromptsTest {
    @Test fun stableDisjointDecksCoverRecordingPlan() {
        val all = mutableSetOf<String>()
        for (held in listOf(false, true)) {
            val deck = LabPrompts.forSet(held)
            assertEquals(deck, LabPrompts.forSet(held))
            assertTrue(deck.all { it.label.isNotBlank() && all.add(it.label.lowercase()) })
            assertEquals(15, deck.count { it.negative })
            assertTrue(deck.filter { it.negative }.all { it.label.startsWith("Draw ") })
            val sizes = deck.filterNot { it.negative }.map { it.label.split(' ').size }
            assertTrue(sizes.sum() in 300..600)
            assertTrue((1..4).all { it in sizes } && sizes.any { it > 4 })
            assertTrue(deck.any { '₹' in it.label } && deck.any { '/' in it.label })
        }
    }

    @Test fun resumeSkipsOnlyRecordedLabelsInCurrentLanguageAndSet() {
        for (held in listOf(false, true)) {
            val samples = LabPrompts.forSet(held).map {
                RecognitionSample("session", held, "en", it.label, it.negative, emptyList())
            }
            assertEquals(0, LabPrompts.resume(held, "fr", samples))
            assertEquals(0, LabPrompts.resume(!held, "en", samples))
            assertEquals(2, LabPrompts.resume(held, "en", samples.take(2)))
            assertEquals(7, LabPrompts.resume(held, "en", samples.take(2), 7))
            assertEquals(0, LabPrompts.resume(held, "en", samples.drop(1), samples.size))
            assertEquals(-1, LabPrompts.resume(held, "en", samples))
        }
    }
}
