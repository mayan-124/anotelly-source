package app.anotelly.android

import android.os.SystemClock
import android.view.MotionEvent
import kotlin.math.hypot

/**
 * When recent pen-downs happened, so a finished stroke can be saved with its start time. It only
 * reads events as the activity passes them on; the pen input code is not involved.
 */
object PenDownTimes {
    private class Down(val x: Float, val y: Float, val uptime: Long)

    private val downs = ArrayDeque<Down>()

    fun observe(e: MotionEvent) {
        val action = e.actionMasked
        if (action != MotionEvent.ACTION_DOWN && action != MotionEvent.ACTION_POINTER_DOWN) return
        val i = e.actionIndex
        downs.addLast(Down(e.getX(i), e.getY(i), e.eventTime))
        while (downs.size > 64) downs.removeFirst()
    }

    /**
     * Epoch ms of the pen-down at window position ([x], [y]) of a stroke that lasted
     * [durationMs]. Falls back to "now minus the duration" when no pen-down matches.
     */
    fun startOf(x: Float, y: Float, durationMs: Int): Long {
        val now = System.currentTimeMillis()
        val i = downs.indexOfLast { hypot(it.x - x, it.y - y) < MATCH_PX }
        if (i < 0) return now - durationMs
        val down = downs.removeAt(i)
        return now - (SystemClock.uptimeMillis() - down.uptime)
    }

    private const val MATCH_PX = 6f
}
