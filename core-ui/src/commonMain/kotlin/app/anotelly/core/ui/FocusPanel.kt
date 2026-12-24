package app.anotelly.core.ui

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * App-wide focus timer: keeps running while you move between notebooks and the library. The
 * configuration and the session log are kept in the settings table.
 */
@Stable
class FocusState(private val app: AppState) {
    private val timer = PomodoroTimer()

    /** Clock reading of the last tick; reading it in composition redraws the countdown. */
    var now by mutableLongStateOf(0L)
        private set
    var config by mutableStateOf(FocusConfig.Default)
        private set
    var log by mutableStateOf(emptyList<FocusSession>())
        private set
    /** Quiet screen: the writing screen hides its bars and shows only the page and the timer. */
    var quiet by mutableStateOf(false)
    var running by mutableStateOf(false)
        private set
    var phase by mutableStateOf(FocusPhase.Work)
        private set
    var completedInCycle by mutableStateOf(0)
        private set

    private var job: Job? = null

    val remaining: Long get() = timer.remaining(now)
    /** True when the timer has been started and not reset (running or paused). */
    val active: Boolean get() = running || remaining != config.minutes(phase) * 60_000L

    internal fun loadFrom(configText: String?, logText: String?) {
        config = FocusConfig.decode(configText)
        timer.config = config
        log = FocusSession.decode(logText)
        now = app.clock()
    }

    fun start() { timer.start(app.clock()); sync(); ensureTicking() }
    fun pause() { timer.pause(app.clock()); sync() }
    fun reset() { timer.reset(); sync() }
    fun skip() {
        timer.skip(app.clock())?.let(::record)
        sync()
        ensureTicking()
    }

    fun updateConfig(c: FocusConfig) {
        config = c
        timer.config = c
        app.settings.saveRaw(KEY_CONFIG, c.encode())
        sync()
    }

    private fun sync() {
        now = app.clock()
        running = timer.running
        phase = timer.phase
        completedInCycle = timer.completedInCycle
    }

    private fun record(s: FocusSession) {
        log = (log + s).takeLast(FocusSession.MAX_LOG)
        app.settings.saveRaw(KEY_LOG, FocusSession.encode(log))
        if (s.phase == FocusPhase.Work && s.minutes >= 1f) app.activity.focused(s.minutes.toInt())
    }

    private fun ensureTicking() {
        if (job?.isActive == true || !timer.running) return
        job = app.appScope.launch {
            while (timer.running) {
                delay(250)
                val done = timer.tick(app.clock())
                if (done != null) {
                    record(done)
                    app.message = if (done.phase == FocusPhase.Work) {
                        "Focus session done. ${timer.phase.label}: ${config.minutes(timer.phase)} min."
                    } else {
                        "Break over. Start the next focus session when you are ready."
                    }
                }
                sync()
            }
        }
    }

    internal companion object {
        const val KEY_CONFIG = "focus.config"
        const val KEY_LOG = "focus.log"
    }
}
