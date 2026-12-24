package app.anotelly.core.ui

/** Phases of a Pomodoro cycle. */
enum class FocusPhase(val label: String) { Work("Focus"), ShortBreak("Short break"), LongBreak("Long break") }

/** Lengths in minutes; a long break after every [longEvery] focus sessions. */
data class FocusConfig(val workMin: Int = 25, val shortMin: Int = 5, val longMin: Int = 15, val longEvery: Int = 4) {
    fun minutes(p: FocusPhase) = when (p) {
        FocusPhase.Work -> workMin
        FocusPhase.ShortBreak -> shortMin
        FocusPhase.LongBreak -> longMin
    }

    fun encode() = "$workMin,$shortMin,$longMin,$longEvery"

    companion object {
        val Default = FocusConfig()
        fun decode(text: String?): FocusConfig {
            val p = text?.split(',')?.mapNotNull { it.toIntOrNull() } ?: return Default
            if (p.size != 4 || p.any { it <= 0 }) return Default
            return FocusConfig(p[0].coerceAtMost(180), p[1].coerceAtMost(60), p[2].coerceAtMost(90), p[3].coerceAtMost(12))
        }
    }
}

/** One finished (or skipped) phase, for the session log. */
data class FocusSession(val start: Long, val end: Long, val phase: FocusPhase, val plannedMin: Int, val completed: Boolean) {
    val minutes: Float get() = (end - start) / 60_000f

    companion object {
        const val MAX_LOG = 200

        fun encode(list: List<FocusSession>): String =
            list.joinToString(";") { "${it.start},${it.end},${it.phase.name},${it.plannedMin},${if (it.completed) 1 else 0}" }

        fun decode(text: String?): List<FocusSession> = text.orEmpty().split(';').mapNotNull { e ->
            val p = e.split(',')
            if (p.size != 5) return@mapNotNull null
            val phase = FocusPhase.entries.firstOrNull { it.name == p[2] } ?: return@mapNotNull null
            FocusSession(p[0].toLongOrNull() ?: return@mapNotNull null, p[1].toLongOrNull() ?: return@mapNotNull null, phase, p[3].toIntOrNull() ?: 0, p[4] == "1")
        }
    }
}

/**
 * Pomodoro timer logic with an explicit clock (epoch ms), so it is testable and survives being
 * driven at any tick rate. A finished focus session starts its break at once; a finished break
 * waits for the user to start the next focus session.
 */
class PomodoroTimer(var config: FocusConfig = FocusConfig.Default) {
    var phase = FocusPhase.Work
        private set
    var running = false
        private set
    /** Focus sessions completed since the last long break. */
    var completedInCycle = 0
        private set
    private var endsAt = 0L
    private var phaseStart = 0L
    private var pausedRemaining: Long? = null

    fun remaining(now: Long): Long = when {
        running -> (endsAt - now).coerceAtLeast(0)
        else -> pausedRemaining ?: config.minutes(phase) * 60_000L
    }

    fun start(now: Long) {
        if (running) return
        val left = pausedRemaining ?: (config.minutes(phase) * 60_000L)
        if (pausedRemaining == null) phaseStart = now
        endsAt = now + left
        pausedRemaining = null
        running = true
    }

    fun pause(now: Long) {
        if (!running) return
        pausedRemaining = (endsAt - now).coerceAtLeast(0)
        running = false
    }

    /** Back to a fresh focus session; the cycle count restarts. */
    fun reset() {
        running = false
        pausedRemaining = null
        phase = FocusPhase.Work
        completedInCycle = 0
    }

    /** Ends the current phase early; it is logged as not completed if it had started. */
    fun skip(now: Long): FocusSession? {
        val started = running || pausedRemaining != null
        val record = if (started) FocusSession(phaseStart, now, phase, config.minutes(phase), completed = false) else null
        advance(now, completed = false)
        return record
    }

    /** Call regularly. Returns the session that just finished, if one did. */
    fun tick(now: Long): FocusSession? {
        if (!running || now < endsAt) return null
        val done = FocusSession(phaseStart, endsAt, phase, config.minutes(phase), completed = true)
        advance(endsAt, completed = true)
        return done
    }

    private fun advance(now: Long, completed: Boolean) {
        val wasWork = phase == FocusPhase.Work
        if (wasWork && completed) completedInCycle++
        phase = when {
            !wasWork -> FocusPhase.Work
            completedInCycle >= config.longEvery -> FocusPhase.LongBreak
            else -> FocusPhase.ShortBreak
        }
        if (phase == FocusPhase.LongBreak) completedInCycle = 0
        pausedRemaining = null
        running = false
        // A break follows a finished focus session straight away.
        if (wasWork && completed) start(now)
    }

    companion object {
        fun format(ms: Long): String {
            val s = (ms + 999) / 1000
            return "${s / 60}:${(s % 60).toString().padStart(2, '0')}"
        }
    }
}

/** Today's totals from the log. */
data class FocusToday(val sessions: Int, val minutes: Int) {
    companion object {
        fun of(log: List<FocusSession>, dayStart: Long) = log.filter { it.phase == FocusPhase.Work && it.end >= dayStart }.let { l ->
            FocusToday(l.count { it.completed }, l.sumOf { it.minutes.toDouble() }.toInt())
        }
    }
}
