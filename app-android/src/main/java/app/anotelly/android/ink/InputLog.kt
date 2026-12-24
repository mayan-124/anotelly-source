package app.anotelly.android.ink

import android.util.Log
import app.anotelly.core.model.Stroke

/**
 * Input diagnostics, tag "AnotellyInput". Logs once per gesture start/end and per committed
 * stroke, never per move event, so it does not add latency. View with:
 *   adb logcat -s AnotellyInput
 */
object InputLog {
    const val TAG = "AnotellyInput"

    fun gestureStart(kind: PointerKind, tool: String, fingerDraws: Boolean, route: String, x: Float, y: Float) {
        Log.d(TAG, "DOWN pointer=$kind tool=$tool fingerDraws=$fingerDraws -> $route at (%.0f, %.0f)".format(x, y))
    }

    fun pointerDown(kind: PointerKind, route: String) {
        Log.d(TAG, "POINTER_DOWN pointer=$kind during $route")
    }

    fun gestureEnd(action: String, route: String, events: Int) {
        Log.d(TAG, "$action route=$route events=$events")
    }

    fun commit(screenX: Float, screenY: Float, pageIndex: Int, stroke: Stroke, scale: Float) {
        val p = stroke.points
        if (p.size == 0) return
        Log.d(
            TAG,
            "COMMIT screen=(%.0f, %.0f) -> page %d at (%.1f, %.1f) units, %d points, width %.2f units, scale %.3f px/unit"
                .format(screenX, screenY, pageIndex + 1, p.x(0), p.y(0), p.size, stroke.brush.baseWidth, scale),
        )
    }

    fun settings(fingerDraws: Boolean) {
        Log.d(TAG, "settings fingerDraws=$fingerDraws (controller stylusOnly=${!fingerDraws})")
    }
}
