package app.anotelly.core.ui

import kotlin.math.hypot

/** A finger or pen contact that is down right now. [finger] is false for a stylus, eraser end or mouse. */
class TapPointer(val id: Int, val x: Float, val y: Float, val finger: Boolean)

/** How quickly the fingers must come and go for a tap. Longer touches are pans, pinches or writing. */
enum class TapSpeed(val label: String, val maxMs: Long, val detail: String) {
    Fast("Fast", 200L, "Only quick taps count. Fewest accidental undos."),
    Normal("Normal", 300L, "A normal quick tap."),
    Relaxed("Relaxed", 450L, "Slower taps count too. More accidental undos while resting fingers on the screen.");

    companion object {
        fun fromName(name: String?) = entries.firstOrNull { it.name == name } ?: Normal
    }
}

/** The finger-tap shortcuts: a two-finger tap undoes, a three-finger tap redoes. Saved with the settings. */
data class FingerTapSettings(
    val twoFingerUndo: Boolean = true,
    val threeFingerRedo: Boolean = true,
    val speed: TapSpeed = TapSpeed.Normal,
) {
    val any get() = twoFingerUndo || threeFingerRedo
}

/**
 * Recognises a two-finger or three-finger tap from the contacts that are down. It only watches:
 * it never consumes touches, so panning, zooming, finger drawing and palm rejection work as before.
 *
 * A tap needs all of this, otherwise it is something else and nothing happens:
 * - 2 or 3 fingers, nothing else. Any stylus, eraser end or mouse contact, a stylus in range
 *   ([update]'s `stylusNear`) or a fourth finger cancels it (a resting palm is not a tap);
 * - the fingers land within [LAND_WINDOW_MS] of each other and lift within [LIFT_WINDOW_MS];
 * - the whole touch lasts at most [maxDurationMs];
 * - no finger moves more than [slopPx] (a pan or pinch moves);
 * - once one finger lifted, no finger lands again.
 *
 * [onStart] runs when the first finger lands, [onTap] when the last one lifts after a valid tap.
 * Platform code feeds every touch event to [update] and [cancel].
 */
class FingerTapDetector(
    private val onStart: () -> Unit,
    private val onTap: (fingers: Int) -> Unit,
) {
    /** Longest touch that still counts as a tap. */
    var maxDurationMs: Long = TapSpeed.Normal.maxMs
    /** How far a finger may move, in px (about 10 dp). */
    var slopPx: Float = 24f

    private class Start(val x: Float, val y: Float)

    private var active = false
    private var valid = false
    private var startMs = 0L
    private var firstLandMs = 0L
    private var liftMs = -1L
    private var lastCount = 0
    private var maxCount = 0
    private val starts = HashMap<Int, Start>()

    /**
     * [pointers]: every contact that is still down after this event (the one that just lifted
     * excluded). An empty list means the last contact lifted.
     */
    fun update(timeMs: Long, pointers: List<TapPointer>, stylusNear: Boolean) {
        if (pointers.isEmpty()) {
            if (active) finish(timeMs)
            return
        }
        if (!active) {
            active = true
            valid = true
            startMs = timeMs
            firstLandMs = timeMs
            liftMs = -1L
            lastCount = 0
            maxCount = 0
            starts.clear()
            onStart()
        }
        if (stylusNear || pointers.any { !it.finger }) valid = false
        if (pointers.size > MAX_FINGERS) valid = false
        if (timeMs - startMs > maxDurationMs) valid = false
        for (p in pointers) {
            val s = starts[p.id]
            if (s == null) {
                // A finger landing late is the start of something else (a pan), or a second try.
                if (starts.isNotEmpty() && timeMs - firstLandMs > LAND_WINDOW_MS) valid = false
                if (liftMs >= 0) valid = false
                starts[p.id] = Start(p.x, p.y)
            } else if (hypot(p.x - s.x, p.y - s.y) > slopPx) {
                valid = false
            }
        }
        if (pointers.size < lastCount && liftMs < 0) liftMs = timeMs
        if (pointers.size > lastCount && liftMs >= 0) valid = false
        lastCount = pointers.size
        if (pointers.size > maxCount) maxCount = pointers.size
    }

    /** The system cancelled the touch (a palm rejected by Android, a dialog opened). No tap. */
    fun cancel() {
        valid = false
        if (active) finish(startMs)
    }

    private fun finish(timeMs: Long) {
        val fingers = starts.size
        val ok = valid && fingers in 2..MAX_FINGERS && maxCount == fingers &&
            timeMs - startMs <= maxDurationMs &&
            (liftMs < 0 || timeMs - liftMs <= LIFT_WINDOW_MS)
        active = false
        valid = false
        starts.clear()
        if (ok) onTap(fingers)
    }

    companion object {
        const val MAX_FINGERS = 3
        const val LAND_WINDOW_MS = 200L
        const val LIFT_WINDOW_MS = 200L
    }
}
