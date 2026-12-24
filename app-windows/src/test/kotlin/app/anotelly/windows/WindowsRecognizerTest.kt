package app.anotelly.windows

import app.anotelly.core.ink.recognition.ModelState
import app.anotelly.core.ink.recognition.RecognitionRequest
import app.anotelly.core.model.BrushSpec
import app.anotelly.core.model.Stroke
import app.anotelly.core.model.StrokePoints
import app.anotelly.windows.recognition.WindowsRecognizer
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertTrue

/** Runs the real Windows recogniser; skips what a PC without English handwriting cannot do. */
class WindowsRecognizerTest {
    private fun line(vararg xy: Float): Stroke {
        val b = StrokePoints.Builder()
        for (k in 0 until xy.size / 2 - 1) {
            for (i in 0..10) b.add(xy[2 * k] + (xy[2 * k + 2] - xy[2 * k]) * i / 10f, xy[2 * k + 1] + (xy[2 * k + 3] - xy[2 * k + 1]) * i / 10f, 0.5f)
        }
        return Stroke("s${xy.contentHashCode()}", BrushSpec("pen", -16777216, 1f), b.build())
    }

    /** "HIT" in capitals, 30 units tall. */
    private val hit = listOf(
        line(10f, 10f, 10f, 40f), line(30f, 10f, 30f, 40f), line(10f, 25f, 30f, 25f),
        line(45f, 10f, 45f, 40f),
        line(58f, 10f, 82f, 10f), line(70f, 10f, 70f, 40f),
    )

    @Test
    fun readsInkAndOffersAlternates() = runBlocking {
        val recognizer = WindowsRecognizer()
        if (recognizer.modelState("en-US") != ModelState.Ready) return@runBlocking
        val read = recognizer.recognize("en-US", RecognitionRequest(hit))
        println("read: $read")
        assertTrue(read.first().equals("HIT", ignoreCase = true), "read $read")
        assertTrue(read.size > 1, "no alternates: $read")
        // Context and a word list are accepted.
        val again = recognizer.recognize("en-US", RecognitionRequest(hit, preContext = "a big", words = listOf("Zoomli", "Rahul")))
        println("with context: $again")
        assertTrue(again.isNotEmpty())
    }

    @Test
    fun aLanguageWithoutARecogniserSaysWhatToDo() = runBlocking {
        val state = WindowsRecognizer(emptyList()).modelState("hi")
        assertTrue(state is ModelState.Unavailable && "Settings" in state.reason)
    }
}
