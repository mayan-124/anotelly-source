package app.anotelly.core.ui

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.anotelly.core.model.Asset
import app.anotelly.core.model.audio.Adpcm
import app.anotelly.core.model.audio.Recording
import app.anotelly.core.model.audio.SilenceSkipper
import app.anotelly.core.model.audio.Sound
import app.anotelly.core.model.audio.SoundMark
import app.anotelly.core.model.audio.SoundPiece
import app.anotelly.core.model.audio.SpeedChanger
import app.anotelly.core.model.audio.Wav
import app.anotelly.core.model.newId
import app.anotelly.core.model.oplog.HistoryKind
import app.anotelly.core.model.oplog.Operation
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.concurrent.Volatile

/** The platform's microphone and speaker: 16 kHz, one channel, 16 bits. Calls block, so they are made on a worker thread. */
interface SoundDevices {
    /** Asks for the microphone if the system wants that; false when it was refused. */
    suspend fun allowed(): Boolean = true
    /** Opens the microphone; throws with a message for the user. */
    fun microphone(): SoundIn
    fun speaker(): SoundOut
    /** Called, on any thread, when playing should pause: a call came in, or the headphones were pulled out. */
    var interrupted: (() -> Unit)?
        get() = null
        set(_) {}
}
interface SoundIn {
    /** Fills [into]; how many samples came, 0 when there are none yet (it never waits long), or -1 when the microphone is gone. */
    fun read(into: ShortArray): Int
    /** The system gives only silence for now, because a call or another app has the microphone. */
    val silenced: Boolean get() = false
    fun close()
}
interface SoundOut { /** Waits until there is room. */ fun write(pcm: ShortArray, n: Int); /** Plays out what was written, or drops it. */ fun close(drain: Boolean) }

/** Recording and playing in the open notebook (docs/features/audio-notes.md). One recording or one playback at a time. */
@Stable
class SoundState(private val app: AppState, internal val worker: CoroutineDispatcher = Dispatchers.Default) {
    /** Set by the platform; null hides everything about sound. */
    var devices: SoundDevices? by mutableStateOf(null)

    enum class Mode { Off, Recording, RecordingPaused, Playing, Paused }
    var mode by mutableStateOf(Mode.Off)
        private set
    /** Loudness of the microphone, 0..1. */
    var level by mutableStateOf(0f)
        private set
    /** The recording being made or played. */
    var current by mutableStateOf<Recording?>(null)
        private set
    /** Where playing is, or how long the recording is so far. */
    var positionMs by mutableStateOf(0L)
        private set
    var speed by mutableStateOf(1f)
        private set
    var skipSilence by mutableStateOf(false)
    var louder by mutableStateOf(false)
    /** Ink written after the moment being played is faded. */
    var replay by mutableStateOf(true)
    /** The list of recordings is open. */
    var listOpen by mutableStateOf(false)

    /** The microphone is taken (a call, another app) or gone (unplugged). Recording goes on by itself when it is back. */
    var waiting by mutableStateOf(false)
        private set

    private var book: EditorState? = null
    private var job: Job? = null
    @Volatile private var holding = false
    @Volatile private var seekTo = -1L

    val recording: Boolean get() = mode == Mode.Recording || mode == Mode.RecordingPaused
    val playing: Boolean get() = mode == Mode.Playing || mode == Mode.Paused
    /** [mode] is read first: the screen only hears of a change in what it has read, and [book] tells nobody. */
    fun active(e: EditorState) = mode != Mode.Off && book === e

    // ---- Recording ----

    fun record() {
        val e = app.editor ?: return
        val dev = devices ?: return
        if (recording) return
        stop()
        book = e
        mode = Mode.Recording
        positionMs = 0
        job = app.launch {
            var mic: SoundIn? = null
            try {
                if (!dev.allowed()) { app.message = "Anotelly may not use the microphone. Allow it in the system's settings."; return@launch }
                val start = app.clock()
                val rec = Recording(newId(), "Recording, " + formatDateTime(start), start)
                current = rec
                mic = withContext(worker) { dev.microphone() }
                holding = false
                withContext(worker) { capture(e, mic!!, dev) { mic = it } }
            } catch (x: SoundException) { app.message = x.message } finally {
                withContext(kotlinx.coroutines.NonCancellable + worker) { runCatching { mic?.close() } }
                if (book === e) { val made = current; val missed = waiting; reset(); if (missed && made != null && made.pieces.isEmpty()) app.message = "Nothing was recorded. The microphone was in use or not connected."; if (made != null && made.pieces.isNotEmpty()) app.offer("Recorded ${clock(made.lengthMs)}.", "Play") { play(made.id) } }
            }
        }
    }

    /** Runs on the worker. Every [Sound.PIECE] samples go to the notebook, so at most that much can be lost. */
    private suspend fun capture(e: EditorState, first: SoundIn, dev: SoundDevices, opened: (SoundIn) -> Unit) {
        var mic = first; var idle = 0L
        val piece = ShortArray(Sound.PIECE); var n = 0; var began = 0L
        val buf = ShortArray(Sound.RATE / 20)
        suspend fun keep() {
            if (n < Sound.RATE / 5) { n = 0; return }
            val pcm = piece.copyOf(n); n = 0
            val at = began
            val asset = Asset(newId(), Sound.MIME, Adpcm.encode(pcm))
            val loud = Recording.loudness(pcm)
            withContext(app.appScope.coroutineContext.minusKey(Job)) { add(e, asset, SoundPiece(asset.id, at, pcm.size, loud)) }
        }
        try {
            while (kotlin.coroutines.coroutineContext.isActive && !ending) {
                val got = try { mic.read(buf) } catch (_: Exception) { -1 }
                if (got < 0 || idle >= LOST) {
                    // Keep what was heard, then try again until the microphone is back or Stop is pressed.
                    if (n > 0) keep()
                    waiting = true; level = 0f
                    var rest = RETRY; while (rest > 0 && !ending) { delay(50); rest -= 50 }
                    if (ending) break
                    val next = try { dev.microphone() } catch (_: Exception) { null } ?: continue
                    val old = mic; mic = next; idle = 0; opened(next); runCatching { old.close() }
                    continue
                }
                if (got == 0) { delay(5); idle += 5; continue }
                idle = 0
                if (mic.silenced) { if (n > 0) keep(); waiting = true; level = 0f; continue }
                waiting = false
                if (holding) { if (n > 0) keep(); level = 0f; continue }
                if (n == 0) began = app.clock() - Sound.ms(got.toLong())
                val k = minOf(got, piece.size - n)
                buf.copyInto(piece, n, 0, k); n += k
                level = Recording.level(buf, 0, got)
                positionMs = (current?.lengthMs ?: 0) + Sound.ms(n.toLong())
                if (n == piece.size) keep()
            }
        } finally { withContext(kotlinx.coroutines.NonCancellable) { keep() }; ending = false }
    }
    @Volatile private var ending = false

    /** On the UI thread: the piece goes into the notebook, then its bytes leave memory. */
    private suspend fun add(e: EditorState, asset: Asset, p: SoundPiece) {
        val rec = current ?: return
        val next = rec.copy(pieces = rec.pieces + p)
        current = next
        e.performWithoutUndo(listOf(Operation.PutAsset(asset), Operation.EditMeta(Recording.META + next.id, next.encode())))
        e.session.flush()
        app.onStore { storedSound(e.notebookId, asset.id) }?.let(e.state::letGo)
    }

    fun pauseRecording() { if (mode == Mode.Recording) { holding = true; mode = Mode.RecordingPaused } }
    fun resumeRecording() { if (mode == Mode.RecordingPaused) { holding = false; mode = Mode.Recording } }

    // ---- Playing ----

    fun recordings(e: EditorState): List<Recording> = e.state.meta.audio.values.mapNotNull(Recording::decode).sortedBy { it.startedAt }

    fun play(id: String, fromMs: Long = 0) {
        val e = app.editor ?: return
        val dev = devices ?: return
        if (recording) { app.message = "Stop recording first."; return }
        val rec = recordings(e).firstOrNull { it.id == id } ?: return
        if (current?.id == id && playing && book === e) { seek(fromMs); resume(); return }
        stop()
        book = e; current = rec; positionMs = fromMs.coerceIn(0, rec.lengthMs); seekTo = Sound.samples(positionMs); mode = Mode.Playing; holding = false
        job = app.launch {
            var out: SoundOut? = null
            var done = false
            try {
                dev.interrupted = { app.launch { pause() } }
                out = withContext(worker) { dev.speaker() }
                done = withContext(worker) { feed(e, rec, out) }
            } catch (x: SoundException) { app.message = x.message } finally {
                withContext(kotlinx.coroutines.NonCancellable + worker) { runCatching { out?.close(done) } }
                if (book === e && current?.id == rec.id) { if (done) { mode = Mode.Paused; positionMs = 0; seekTo = 0; holding = true; job = null } else reset() }
            }
        }
    }

    /** Runs on the worker; true when the end was reached. */
    private suspend fun feed(e: EditorState, rec: Recording, out: SoundOut): Boolean {
        var at = 0L; var piece = ShortArray(0); var from = -1L
        var turned = 0f; var stretch = SpeedChanger(1f); var skip = SilenceSkipper()
        while (kotlin.coroutines.coroutineContext.isActive) {
            val jump = seekTo
            if (jump >= 0) { seekTo = -1; at = jump; stretch = SpeedChanger(speed); skip = SilenceSkipper() }
            if (holding) { delay(30); continue }
            if (turned != speed) { turned = speed; stretch = SpeedChanger(speed) }
            val (i, start) = rec.pieceAt(at) ?: return true
            if (start != from) {
                val asset = e.state.asset(rec.pieces[i].asset)
                piece = if (asset == null) ShortArray(rec.pieces[i].samples) else Adpcm.decode(app.onStore { asset.bytes }).let { if (it.size == rec.pieces[i].samples) it else it.copyOf(rec.pieces[i].samples) }
                from = start
            }
            val k = (at - start).toInt(); val n = minOf(CHUNK, piece.size - k)
            var pcm = piece.copyOfRange(k, k + n)
            at += n
            if (skipSilence) pcm = skip.push(pcm)
            if (louder) for (x in pcm.indices) pcm[x] = (pcm[x] * 2.5f).toInt().coerceIn(-32768, 32767).toShort()
            val ready = stretch.push(pcm)
            if (ready.isNotEmpty()) out.write(ready, ready.size)
            if (seekTo < 0) positionMs = Sound.ms(at)
        }
        return false
    }

    fun pause() { if (mode == Mode.Playing) { holding = true; mode = Mode.Paused } }
    fun resume() {
        if (mode != Mode.Paused) return
        val rec = current ?: return
        if (job?.isActive != true) { val from = positionMs; reset(); play(rec.id, from) } else { holding = false; mode = Mode.Playing }
    }
    fun seek(ms: Long) { val r = current ?: return; positionMs = ms.coerceIn(0, r.lengthMs); seekTo = Sound.samples(positionMs) }
    fun skip(byMs: Long) = seek(positionMs + byMs)
    fun changeSpeed(s: Float) { speed = s.coerceIn(0.5f, 3f) }

    /** Stops whatever runs. A recording keeps its last seconds. */
    fun stop() {
        if (recording) { ending = true; holding = false; return }
        job?.cancel(); reset()
    }

    /** Stops and waits until the last piece is in the notebook (the notebook is about to close). */
    suspend fun finish() { val j = job; stop(); j?.join() }

    private fun reset() { mode = Mode.Off; current = null; level = 0f; positionMs = 0; waiting = false; book = null; job = null; holding = false; seekTo = -1; ending = false }

    // ---- Changes to recordings: ordinary undo steps ----

    private fun change(e: EditorState, r: Recording, label: String) {
        val op = listOf(Operation.EditMeta(Recording.META + r.id, r.encode()))
        // While it is still being made this must not become an undo step: undoing it later would bring back the shorter recording.
        if (recording && current?.id == r.id) e.performWithoutUndo(op) else e.perform(op, HistoryKind.Other, label)
        if (current?.id == r.id) current = r
    }
    fun rename(e: EditorState, r: Recording, title: String) = change(e, r.copy(title = title.trim().ifEmpty { r.title }), "Rename recording")
    fun delete(e: EditorState, r: Recording) {
        // One that is still running is ended first, or its last seconds would bring it back.
        if (recording && current?.id == r.id) { app.launch { finish(); recordings(e).firstOrNull { it.id == r.id }?.let { delete(e, it) } }; return }
        if (current?.id == r.id) stop()
        e.perform(listOf(Operation.EditMeta(Recording.META + r.id, null)), HistoryKind.Other, "Delete recording")
        app.offer("Recording deleted.", "Undo") { e.undo() }
    }
    fun mark(label: String) {
        val e = book ?: return; val r = current ?: return
        val m = SoundMark(positionMs, label.trim().ifEmpty { "Mark at ${clock(positionMs)}" })
        change(e, r.copy(marks = (r.marks + m).sortedBy { it.ms }), "Mark sound")
    }
    fun unmark(e: EditorState, r: Recording, m: SoundMark) = change(e, r.copy(marks = r.marks - m), "Remove mark")

    /** The recording in which something written at [wall] was heard, and when. */
    fun heardAt(e: EditorState, wall: Long): Pair<Recording, Long>? = if (wall <= 0) null else recordings(e).firstNotNullOfOrNull { r -> r.playTimeAt(wall)?.let { r to it } }

    /** The whole recording as a WAV file, piece by piece into [write]. */
    suspend fun export(e: EditorState, r: Recording, write: (ByteArray) -> Unit) {
        write(Wav.header(r.samples))
        for (p in r.pieces) {
            val a = e.state.asset(p.asset)
            val pcm = if (a == null) ShortArray(p.samples) else Adpcm.decode(app.onStore { a.bytes }).let { if (it.size == p.samples) it else it.copyOf(p.samples) }
            withContext(worker) { write(Wav.bytes(pcm)) }
        }
    }

    companion object {
        private const val CHUNK = Sound.RATE / 20
        /** Not one sample for this many milliseconds: the microphone is gone. */
        private const val LOST = 3000L
        /** The time between two tries to open it again. */
        private const val RETRY = 500L
        val SPEEDS = listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f, 3f)
        fun clock(ms: Long): String { val s = ms / 1000; val h = s / 3600; val m = s / 60 % 60; val x = (s % 60).toString().padStart(2, '0'); return if (h > 0) "$h:${m.toString().padStart(2, '0')}:$x" else "$m:$x" }
    }
}

/** A sound problem in words for the user. */
class SoundException(message: String) : Exception(message)
