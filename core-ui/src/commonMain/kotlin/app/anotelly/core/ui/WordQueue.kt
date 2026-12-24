package app.anotelly.core.ui

import app.anotelly.core.ink.recognition.*
import app.anotelly.core.model.*
import kotlinx.coroutines.*

/** Offline simulator. All calls except recognition belong to one serialized edit owner.
 * Only explicit, adjacent user strokes may advance the snapshot. All other edits cancel. */
internal class WordQueue(
    private val scope: CoroutineScope,
    private val now: () -> Long,
    private val evidence: ConversionEvidence,
    private val recognize: suspend (InkWord) -> WordDecision?,
    idleMs: Long = 1000,
    settleMs: Long = 300,
) {
    private val idle = idleMs.coerceIn(250, 5000)
    private val settle = settleMs.coerceIn(100, 2000)
    private class Candidate(val word: InkWord, var result: Deferred<WordDecision?>? = null)
    private val waiting = mutableListOf<Candidate>()
    private val suppressed = mutableSetOf<String>()
    private var last: Candidate? = null
    private var snapshot: ConversionContext? = null
    private var lifted: Long? = null

    fun cancel() {
        waiting.forEach { it.result?.cancel() }
        waiting.clear()
        last = null
        lifted = null
        snapshot = null
    }

    fun restore(ids: Collection<String>) {
        cancel()
        suppressed.addAll(ids)
    }

    private fun valid(s: ConversionContext) = s.enabled && s.penDown != null &&
        s.mode == ConversionMode.Careful && evidence.mode == s.mode &&
        evidence.engine == s.engine && evidence.language == s.language && evidence.sufficient()

    private fun begin(candidate: Candidate) {
        if (candidate.result != null) return
        candidate.result = scope.async(Dispatchers.Default) {
            try { recognize(candidate.word) }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { null }
        }
        waiting.add(candidate)
    }

    private fun separate(word: InkWord, x: Float, y: Float, elapsed: Long): Boolean {
        val m = word.metrics
        val h = (m.bottom - m.top).coerceAtLeast(1f)
        if (!x.isFinite() || !y.isFinite() || elapsed < 0) return false
        val gap = if (elapsed < 100) h else 0.75f * h
        return (x >= m.right + gap && y in (m.top - h/2)..(m.bottom + h/2)) ||
            (y >= m.bottom + gap && x <= m.right)
    }

    fun start(state: ConversionContext, x: Float, y: Float) {
        val previous = snapshot ?: return
        val elapsed = now() - (lifted ?: return cancel())
        if (!valid(state) || state.penDown != true || state.contactEpoch <= previous.contactEpoch ||
            previous.copy(penDown = true, contactEpoch = state.contactEpoch) != state) return cancel()
        snapshot = state
        lifted = null
        waiting.removeAll {
            val near = !separate(it.word, x, y, elapsed)
            if (near) it.result?.cancel()
            near
        }
        last?.let { if (separate(it.word, x, y, elapsed)) begin(it) }
        last = null
    }

    /** The owner supplies the complete current word and confirms unrelated ink hasn't changed. */
    fun lift(state: ConversionContext, strokes: List<Stroke>) {
        if (!valid(state) || state.penDown != false || strokes.isEmpty()) return cancel()
        val previous = snapshot
        if (previous != null && (previous.penDown != true || state.revision <= previous.revision ||
                previous.copy(penDown = false, revision = state.revision) != state)) cancel()
        if (strokes.any { it.id in suppressed || it.points.size == 0 || it.brush.brushId == BrushIds.HIGHLIGHTER })
            return cancel()
        val word = InkSegmenter.segment(strokes).singleOrNull()?.words?.singleOrNull() ?: return cancel()
        waiting.removeAll { candidate ->
            val overlaps = candidate.word.strokes.any { a -> strokes.any { b -> a.id == b.id } }
            if (overlaps) candidate.result?.cancel()
            overlaps
        }
        last = Candidate(word)
        snapshot = state
        lifted = now()
    }

    /** Nonblocking tick. Caller must serialize final reads and commit together. */
    suspend fun tick(
        current: () -> ConversionContext,
        busy: () -> Boolean,
        eligibleAndUnchanged: (InkWord) -> Boolean,
        commit: (WordReading) -> ConversionContext,
    ): Boolean {
        val state = snapshot ?: return false
        if (current() != state || !valid(state)) { cancel(); return false }
        val up = lifted ?: return false
        if (now() - up >= idle) {
            last?.let(::begin)
            last = null
        }
        val candidate = waiting.firstOrNull() ?: return false
        val work = candidate.result ?: return false
        if (!work.isCompleted || now() - up < maxOf(settle, 700L) || busy()) return false
        waiting.removeAt(0)
        if (work.isCancelled) return false
        val decision = work.await() ?: return false
        val reading = decision.reading
        if (!decision.verifiedText || !decision.modePassed || reading.keepInk || reading.word !== candidate.word ||
            reading.text.isBlank() || !reading.text.all { it.isLetter() } ||
            !eligibleAndUnchanged(candidate.word) || current() != state || snapshot != state ||
            now() - up < maxOf(settle, 700L) || busy()) return false
        currentCoroutineContext().ensureActive()
        val edited = commit(reading)
        if (edited.revision > state.revision && state.copy(revision = edited.revision) == edited)
            snapshot = edited
        else cancel()
        return true
    }
}
