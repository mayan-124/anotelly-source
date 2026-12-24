package app.anotelly.core.ink.recognition

import app.anotelly.core.model.*
import kotlin.test.*
import kotlin.coroutines.*

class AutoBeautifyTest {
    private var now = 0L
    private val gate = AutoBeautify({ now })
    private val context = ConversionContext("book", "page", 2, 5, false, true, "fake", "en", ConversionMode.Normal)
    private val evidence = ConversionEvidence("fake", "en", context.mode, 1100, 1000, 0, 300, 0)
    private fun ink(id: String, x: Float) = Stroke(id, BrushSpec("pen", -1, 1f),
        StrokePoints.Builder().apply {
            add(x, 1f, 0.5f, timeMs = 0)
            add(x + 4f, 14f, 0.5f, timeMs = 40)
        }.build(), 5)
    private val source = listOf(ink("one", 3f))
    private fun decision(word: InkWord) = WordDecision(WordReading(word, "word", listOf("word"), false), true, true)

    private fun run(block: suspend () -> Unit) {
        var result: Result<Unit>? = null
        block.startCoroutine(object : Continuation<Unit> {
            override val context = EmptyCoroutineContext
            override fun resumeWith(value: Result<Unit>) { result = value }
        })
        result!!.getOrThrow()
    }

    @Test fun pauseRestartsAndRestoredInkIsSuppressed() = run {
        var commits = 0
        suspend fun tryNow() = gate.evaluate(evidence, { context }, { decision(it) }) { commits++ }
        gate.finished(context, source)
        now = 900
        gate.finished(context, source + ink("dot", 5f))
        now = 1100
        assertFalse(tryNow())
        now = 1900
        assertTrue(tryNow())
        assertFalse(tryNow())
        gate.restoredInk(listOf("one"))
        gate.finished(context, source)
        now += 2000
        assertFalse(tryNow())
        assertEquals(1, commits)
    }

    @Test fun staleAndUnknownStateNeverCommit() = run {
        for (next in listOf(context.copy(penDown = true), context.copy(penDown = null),
            context.copy(contactEpoch = 6), context.copy(revision = 3), context.copy(page = "other"),
            context.copy(notebook = "other"), context.copy(enabled = false))) {
            var live = context
            gate.finished(context, source)
            now += 1000
            assertFalse(gate.evaluate(evidence, { live }, { live = next; decision(it) }) { fail() })
        }
        gate.finished(context.copy(penDown = null), source)
        now += 1000
        assertFalse(gate.evaluate(evidence, { context }, { fail() }) { fail() })
    }

    @Test fun requiresValidationAndOneConfidentTextWord() = run {
        for (invalid in listOf(null, evidence.copy(converted = 0), evidence.copy(converted = 5),
            evidence.copy(falseConversions = 1), evidence.copy(errors = 15), evidence.copy(mode = ConversionMode.Eager))) {
            gate.finished(context, source)
            now += 1000
            assertFalse(gate.evaluate(invalid, { context }, { fail() }) { fail() })
        }
        gate.finished(context, source + ink("next", 300f))
        now += 1000
        assertFalse(gate.evaluate(evidence, { context }, { fail() }) { fail() })
        gate.finished(context, source)
        now += 1000
        assertFalse(gate.evaluate(evidence, { context }, { decision(it).copy(verifiedText = false) }) { fail() })
    }
}
