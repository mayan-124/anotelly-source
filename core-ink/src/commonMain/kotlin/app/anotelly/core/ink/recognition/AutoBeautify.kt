package app.anotelly.core.ink.recognition

import app.anotelly.core.model.BrushIds
import app.anotelly.core.model.Stroke
import kotlin.math.sqrt

enum class ConversionMode { Careful, Normal, Eager }

/** Independent held-out evidence for one specific engine, language and mode. */
data class ConversionEvidence(
    val engine: String, val language: String, val mode: ConversionMode,
    val eligible: Int, val converted: Int, val errors: Int,
    val negativeCases: Int, val falseConversions: Int,
) {
    fun sufficient(): Boolean {
        if (converted !in 1..eligible || errors !in 0..converted || negativeCases <= 0 || falseConversions != 0) return false
        val z = 1.96
        val n = converted.toDouble()
        val p = errors / n
        val upper = (p + z*z/(2*n) + z*sqrt((p*(1-p) + z*z/(4*n))/n)) / (1 + z*z/n)
        return upper < 0.01
    }
}

/** Immutable snapshot captured by a future editor integration, never inferred from idle time. */
data class ConversionContext(
    val notebook: String, val page: String, val revision: Long,
    val contactEpoch: Long, val penDown: Boolean?, val enabled: Boolean,
    val engine: String, val language: String, val mode: ConversionMode,
)

data class WordDecision(val reading: WordReading, val verifiedText: Boolean, val modePassed: Boolean)

/**
 * Called serially by the edit owner. Recognition may suspend. A contact change,
 * including a complete down/up cycle, must advance contactEpoch. Unknown contact
 * always blocks. No production caller until the platform can guarantee that contract.
 */
class AutoBeautify(private val clock: () -> Long, pauseMs: Long = 1000L) {
    private val delay = pauseMs.coerceIn(250L, 5000L)
    private class Pending(val state: ConversionContext, val ink: List<Stroke>, val at: Long)
    private var pending: Pending? = null
    private val restored = mutableSetOf<String>()
    private var inFlight: Pending? = null

    fun cancel() { pending = null }

    fun restoredInk(ids: Collection<String>) {
        cancel()
        restored.addAll(ids)
    }

    fun finished(state: ConversionContext, ink: List<Stroke>) {
        cancel()
        if (!state.enabled || state.penDown != false || ink.isEmpty()) return
        if (ink.any { it.brush.brushId == BrushIds.HIGHLIGHTER || it.points.size == 0 || it.id in restored }) return
        pending = Pending(state, ink.toList(), clock())
    }

    suspend fun evaluate(
        evidence: ConversionEvidence?,
        current: () -> ConversionContext,
        recognize: suspend (InkWord) -> WordDecision?,
        commit: (WordReading) -> Unit,
    ): Boolean {
        val job = pending ?: return false
        if (inFlight != null) return false
        val state = job.state
        if (current() != state || evidence == null || !evidence.sufficient() ||
            evidence.engine != state.engine || evidence.language != state.language || evidence.mode != state.mode) {
            cancel()
            return false
        }
        if (clock() - job.at < delay) return false
        val word = InkSegmenter.segment(job.ink).singleOrNull()?.words?.singleOrNull()
        if (word == null) { cancel(); return false }
        inFlight = job
        val result = try {
            recognize(word)
        } catch (failure: Throwable) {
            if (pending === job) cancel()
            throw failure
        } finally {
            inFlight = null
        }
        if (pending !== job) return false
        cancel()
        if (result == null || !result.verifiedText || !result.modePassed || result.reading.keepInk ||
            result.reading.word !== word || !result.reading.text.all { it.isLetter() } ||
            result.reading.text.isBlank() || current() != state || clock() - job.at < delay) return false
        commit(result.reading)
        return true
    }
}
