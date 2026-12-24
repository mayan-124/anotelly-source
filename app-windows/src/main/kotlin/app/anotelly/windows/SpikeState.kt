package app.anotelly.windows

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.anotelly.core.ink.PointerKind
import app.anotelly.windows.debug.DebugStats
import app.anotelly.windows.ink.InkController
import app.anotelly.windows.input.AwtPenHost
import app.anotelly.windows.input.BackendId
import app.anotelly.windows.input.WindowsInkBackend
import app.anotelly.windows.input.WintabBackend
import app.anotelly.windows.input.PenBackend
import app.anotelly.windows.input.PenEvent
import java.awt.Window
import java.util.prefs.Preferences

/**
 * Owns the active backend and routes every sample to the stats and the ink. UI-thread only,
 * except [onPen], which backends call from their own threads.
 */
class SpikeState(private val prefs: Preferences = Preferences.userRoot().node("app/anotelly/windows-spike")) {
    val stats = DebugStats()
    val ink = InkController(stats)
    val settings = PenSettings(ink, prefs)
    var backendId by mutableStateOf(BackendId.Mouse)
        private set
    var backendError by mutableStateOf<String?>(null)
        private set

    /** Self-test tap: every sample that reaches the app, and whether it came from Compose (mouse). */
    @Volatile
    var probe: ((PenEvent, Boolean) -> Unit)? = null

    private var host: AwtPenHost? = null
    private var backend: PenBackend? = null

    /** Called once the window is showing. Restores the last backend used. */
    fun attach(window: Window) {
        host = AwtPenHost(window)
        val saved = runCatching { BackendId.valueOf(prefs.get(KEY_BACKEND, BackendId.Mouse.name)) }.getOrDefault(BackendId.Mouse)
        select(saved)
    }

    fun select(id: BackendId) {
        backend?.let { runCatching { it.stop() } }
        backend = null
        backendError = null
        ink.onEvent(PenEvent(app.anotelly.windows.input.PenPhase.Leave, PointerKind.Tablet, 0f, 0f, null))
        backendId = id
        prefs.put(KEY_BACKEND, id.name)
        val h = host ?: return
        if (id == BackendId.Mouse) {
            stats.backendStatus = "Mouse only (Compose pointer events, no pen data)"
            return
        }
        var b: PenBackend? = null
        try {
            b = create(id)
            stats.backendStatus = b.start(h, ::onPen)
            backend = b
        } catch (t: Throwable) {
            b?.let { runCatching { it.stop() } }
            backendError = "${id.label} failed: ${t.message ?: t.toString()}"
            stats.backendStatus = backendError!!
            System.err.println("[spike] ${id.label} failed to start: $t")
        }
    }

    /** From any thread. */
    fun onPen(e: PenEvent) {
        probe?.invoke(e, false)
        stats.onEvent(e)
        // Mouse comes through Compose; a backend's own mouse reports are shown but not drawn.
        if (e.kind != PointerKind.Mouse) ink.onEvent(e)
    }

    /**
     * Compose (AWT) pointer events. With a pen backend active, the pen's own promoted mouse
     * messages arrive here too, so they are dropped while the pen is in range or was just seen.
     */
    fun onMouse(e: PenEvent) {
        if (backendId != BackendId.Mouse && stats.penRecentlyActive(PEN_GRACE_MS)) return
        probe?.invoke(e, true)
        val m = e.copy(kind = PointerKind.Mouse)
        stats.onEvent(m)
        if (settings.mouseDraws) ink.onEvent(m)
    }

    fun canvasOriginOnScreen() = host?.clientOrigin()

    var reportMessage by mutableStateOf<String?>(null)
        private set

    /** Appends the overlay text to tablet-report.txt (in the folder the app was started from). */
    fun saveReport() {
        val file = java.io.File(System.getenv("ANOTELLY_REPORT") ?: "tablet-report.txt").absoluteFile
        val text = buildString {
            appendLine("=== ${java.time.LocalDateTime.now().withNano(0)}  input: ${backendId.label}")
            appendLine("settings: curve %.2f  width %.1f  smoothing %.2f".format(settings.curveExponent, settings.width, settings.streamline))
            appendLine(app.anotelly.windows.ui.format(stats.snapshot()).trimEnd())
            appendLine()
        }
        runCatching { file.appendText(text) }
            .onSuccess { reportMessage = "Saved to ${file.path}" }
            .onFailure { reportMessage = "Could not save: ${it.message}" }
    }

    fun dispose() {
        backend?.let { runCatching { it.stop() } }
        backend = null
    }

    private fun create(id: BackendId): PenBackend = when (id) {
        BackendId.WindowsInk -> WindowsInkBackend()
        BackendId.Wintab -> WintabBackend()
        BackendId.Mouse -> error("Mouse has no backend")
    }

    companion object {
        const val PEN_GRACE_MS = 300L
        private const val KEY_BACKEND = "backend"
    }
}
