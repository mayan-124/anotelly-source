package app.anotelly.core.ui

import app.anotelly.core.ink.recognition.*
import app.anotelly.core.model.*
import app.anotelly.core.model.oplog.Operation
import app.anotelly.core.storage.JvmStore
import kotlinx.coroutines.runBlocking
import kotlin.test.*

class PageTimingTest {
    @Test fun syntheticLayoutAndOutlineCost() = runBlocking {
        val db = JvmStore.open(null) { 1L }
        val state = db.load(db.createNotebook("Dummy", pageCount = 1, template = Template.Blank)).state
        val page = state.pages.single()
        for (i in 0 until 40) {
            val x = 20f + (i % 4) * 100
            val y = 40f + (i / 4) * 45
            val points = StrokePoints.Builder()
            for (k in 0..12) points.add(x + 2*k, y + 10*(k%2), 0.5f, timeMs = k*10)
            state.apply(Operation.AddStroke(page.id, Stroke("s$i", BrushSpec("pen", -1, 1f), points.build(), 1000L + 500*i)))
        }
        val engine = object : HandwritingRecognizer {
            override val languages = listOf(RecognitionLanguage("en", "English"))
            override val downloadable = false
            override suspend fun modelState(tag: String) = ModelState.Ready
            override suspend fun recognize(tag: String, request: RecognitionRequest) = listOf("word")
        }
        val times = List(23) {
            val start = System.nanoTime()
            val result = beautifiedCopy(state, engine, HandwritingConfig(), "en", ReadingOptions("en"), TypesetOptions())
            assertEquals(40, result?.wordsConverted)
            assertTrue(state.elements(page.id).isEmpty())
            (System.nanoTime() - start) / 1e6
        }.drop(3).sorted()
        println("Synthetic 40-word page, fake engine, n=20, median=${(times[9]+times[10])/2} ms, p95=${times[18]} ms")
    }
}
