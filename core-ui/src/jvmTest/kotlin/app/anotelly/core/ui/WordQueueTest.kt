package app.anotelly.core.ui

import app.anotelly.core.ink.recognition.*
import app.anotelly.core.model.*
import kotlinx.coroutines.*
import kotlin.test.*

class WordQueueTest {
    private var now = 0L
    private var state = ConversionContext("book", "page", 1, 0, false, true, "fake", "en", ConversionMode.Careful)
    private val proof = ConversionEvidence("fake", "en", state.mode, 1000, 900, 0, 300, 0)
    private val edits = mutableListOf<String>()
    private fun ink(id: String, x: Float, y: Float = 0f) = Stroke(id, BrushSpec("pen", -1, 1f),
        StrokePoints.Builder().apply {
            add(x, y, 0.5f, timeMs = 0)
            add(x + 5, y + 12, 0.5f, timeMs = 30)
        }.build())
    private fun answer(word: InkWord) = WordDecision(WordReading(word, "text", emptyList(), false), true, true)
    private fun start(queue: WordQueue, x: Float, y: Float = 0f) {
        state = state.copy(penDown = true, contactEpoch = state.contactEpoch + 1)
        queue.start(state, x, y)
    }
    private fun lift(queue: WordQueue, vararg strokes: Stroke) {
        state = state.copy(penDown = false, revision = state.revision + 1)
        queue.lift(state, strokes.toList())
    }
    private suspend fun tick(queue: WordQueue, busy: () -> Boolean = { false }, unchanged: Boolean = true) =
        queue.tick({ state }, busy, { unchanged }) {
            edits.add(it.word.strokes.first().id)
            state = state.copy(revision = state.revision + 1)
            state
        }

    @Test fun twoToFourWordsAndLineBreak() = runBlocking {
        val owner = Thread.currentThread()
        for (length in 2..4) {
            edits.clear()
            val queue = WordQueue(this, { now }, proof, {
                assertNotSame(owner, Thread.currentThread())
                answer(it)
            })
            lift(queue, ink("1", 0f))
            for (i in 2..length) {
                val x = if (i == 4) 0f else 40f * i
                val y = if (i == 4) 40f else 0f
                now += 80
                start(queue, x, y)
                coroutineContext.job.children.toList().joinAll()
                assertFalse(tick(queue))
                lift(queue, ink(i.toString(), x, y))
                now += 699
                assertFalse(tick(queue))
                now++
                assertTrue(tick(queue))
                assertEquals((1 until i).map { it.toString() }, edits)
            }
            now += 300
            tick(queue)
            coroutineContext.job.children.toList().joinAll()
            tick(queue)
            assertEquals((1..length).map { it.toString() }, edits)
        }
    }

    @Test fun lateMarksCancelSuspendedReadAndRestartIdle() = runBlocking {
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val queue = WordQueue(this, { now }, proof, {
            started.complete(Unit)
            withContext(NonCancellable) { release.await() }
            answer(it)
        })
        val source = ink("first", 0f)
        lift(queue, source)
        now = 1000
        assertFalse(tick(queue))
        withTimeout(5000) { started.await() }
        start(queue, 2f, -2f)
        release.complete(Unit)
        coroutineContext.job.children.toList().joinAll()
        lift(queue, source, ink("dot", 2f))
        now += 900
        start(queue, 3f, 6f)
        lift(queue, source, ink("dot", 2f), ink("cross", 3f))
        now += 999
        assertFalse(tick(queue))
        assertTrue(edits.isEmpty())
        now++
        tick(queue)
        coroutineContext.job.children.toList().joinAll()
        tick(queue)
        assertEquals(listOf("first"), edits)
        queue.restore(listOf("first"))
        lift(queue, source)
        now += 2000
        assertFalse(tick(queue))
    }

    @Test fun finalGuardAndInvalidation() = runBlocking {
        for (case in 0..8) {
            val queue = WordQueue(this, { now }, proof, { answer(it) })
            lift(queue, ink("first", 0f))
            start(queue, 40f)
            lift(queue, ink("next", 40f))
            now += 800
            coroutineContext.job.children.toList().joinAll()
            when (case) {
                0 -> state = state.copy(page = "other")
                1 -> state = state.copy(notebook = "elsewhere")
                2 -> state = state.copy(revision = state.revision + 1)
                3 -> state = state.copy(enabled = false)
                4 -> state = state.copy(penDown = null)
                5 -> queue.restore(listOf("first"))
                6 -> queue.cancel()
            }
            var checks = 0
            assertFalse(tick(queue, { case == 7 && ++checks == 2 }, case != 8))
            assertTrue(edits.isEmpty())
            state = state.copy(enabled = true, penDown = false)
        }
    }

    @Test fun incompleteOrRecentSignalsStayBusy() {
        assertTrue(PenBusy.windows(false, false))
        assertTrue(PenBusy.android(false, 1000))
        for (value in listOf(true, null)) {
            assertTrue(PenBusy.windows(value, false, true))
            assertTrue(PenBusy.windows(false, value, true))
            assertTrue(PenBusy.android(value, 900, true))
        }
        assertTrue(PenBusy.android(false, 699, true))
        assertTrue(PenBusy.android(false, null, true))
        assertFalse(PenBusy.android(false, 700, true))
        assertFalse(PenBusy.windows(false, false, true))
    }
}
