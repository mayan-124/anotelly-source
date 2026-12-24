package app.anotelly.android.ink

import android.annotation.SuppressLint
import android.view.MotionEvent
import android.view.View

/**
 * Sits in front of the phase 1 [PenInputController] (which is not modified) and decides who
 * gets each gesture:
 * - **Erase**: stylus eraser end, stylus with the side button held, the Eraser tool, or a
 *   finger with the Eraser tool when fingers may draw.
 * - **Pan/zoom**: fingers when finger drawing is off, and any two-finger gesture.
 * - **Forward**: everything else goes to the controller unchanged, which keeps its own
 *   palm-rejection rules.
 *
 * Fingers never erase or pan while a stylus is hovering, touching or was seen within
 * [PenInputController.STYLUS_GRACE_MS] (same palm rule as the controller).
 */
class CanvasTouchRouter(
    private val controller: PenInputController,
    private val callbacks: Callbacks,
) : View.OnTouchListener, View.OnHoverListener {

    interface Callbacks {
        /** Current tool is the eraser. */
        fun eraserToolSelected(): Boolean
        /** Name of the selected tool, for logging. */
        fun toolName(): String
        /** Fingers draw (and erase); when false they pan and zoom. */
        fun fingerDraws(): Boolean
        fun eraseBegin()
        /** Eraser moved from (x0, y0) to (x1, y1) in view px. */
        fun eraseMove(x0: Float, y0: Float, x1: Float, y1: Float)
        fun eraseEnd()
        fun panZoomBegin()
        /** Pan by (dx, dy) px and zoom by [scale] around ([fx], [fy]). */
        fun panZoom(dx: Float, dy: Float, scale: Float, fx: Float, fy: Float)
        /** [cancelled] = a stylus arrived right after the gesture began (it was a palm). */
        fun panZoomEnd(cancelled: Boolean)
    }

    private enum class Mode { Idle, Forward, Erase, Pan, Ignore }

    private var mode = Mode.Idle
    private var erasePointerId = -1
    private var lastX = 0f
    private var lastY = 0f

    private var stylusHovering = false
    private var stylusLastSeenMs = Long.MIN_VALUE / 2

    private val pan = PanTracker()
    private var panStartMs = 0L
    private var gestureEvents = 0

    // The ink surface is a drawing area, not a clickable control.
    @SuppressLint("ClickableViewAccessibility")
    override fun onTouch(view: View, event: MotionEvent): Boolean {
        val action = event.actionMasked
        noteStylus(event)
        if (action == MotionEvent.ACTION_DOWN) {
            mode = decide(event)
            gestureEvents = 0
            InputLog.gestureStart(
                event.pointerKindAt(0), callbacks.toolName(), callbacks.fingerDraws(), route(mode),
                event.x, event.y,
            )
        } else if (action == MotionEvent.ACTION_POINTER_DOWN) {
            InputLog.pointerDown(event.pointerKindAt(event.actionIndex), route(mode))
        }
        gestureEvents++

        when (mode) {
            Mode.Forward -> {
                // A second finger while fingers draw turns the gesture into pan/zoom.
                if (action == MotionEvent.ACTION_POINTER_DOWN && allFingers(event) && callbacks.fingerDraws()) {
                    cancelForwarded(view, event)
                    startPan(event)
                } else {
                    controller.onTouch(view, event)
                }
            }
            Mode.Erase -> erase(event)
            Mode.Pan -> {
                if (hasStylus(event)) {
                    endPan(event.eventTime)
                    mode = Mode.Ignore
                } else {
                    panMove(event)
                }
            }
            Mode.Ignore, Mode.Idle -> Unit
        }

        if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
            InputLog.gestureEnd(if (action == MotionEvent.ACTION_UP) "UP" else "CANCEL", route(mode), gestureEvents)
            if (mode == Mode.Erase) callbacks.eraseEnd()
            if (mode == Mode.Pan) endPan(event.eventTime)
            mode = Mode.Idle
        }
        return true
    }

    override fun onHover(view: View, event: MotionEvent): Boolean {
        if (event.pointerKindAt(0).isPen) {
            when (event.actionMasked) {
                MotionEvent.ACTION_HOVER_ENTER, MotionEvent.ACTION_HOVER_MOVE -> stylusHovering = true
                MotionEvent.ACTION_HOVER_EXIT -> stylusHovering = false
            }
            stylusLastSeenMs = event.eventTime
            if (mode == Mode.Pan) {
                endPan(event.eventTime)
                mode = Mode.Ignore
            }
        }
        return controller.onHover(view, event)
    }

    /** How a gesture is handled, as logged: passed on to the pen controller or consumed here. */
    private fun route(m: Mode) = when (m) {
        Mode.Forward -> "passed to pen controller"
        Mode.Erase -> "consumed: eraser"
        Mode.Pan -> "consumed: pan/zoom"
        Mode.Ignore -> "consumed: ignored (palm)"
        Mode.Idle -> "idle"
    }

    private fun decide(event: MotionEvent): Mode {
        val kind = event.pointerKindAt(0)
        val stylusButton = (event.buttonState and MotionEvent.BUTTON_STYLUS_PRIMARY) != 0
        return when (kind) {
            PointerKind.StylusEraser -> startErase(event)
            PointerKind.Stylus, PointerKind.Tablet ->
                if (stylusButton || callbacks.eraserToolSelected()) startErase(event) else Mode.Forward
            PointerKind.Finger, PointerKind.Mouse -> when {
                stylusRecentlySeen(event.eventTime) -> Mode.Ignore // palm
                !callbacks.fingerDraws() -> startPan(event)
                callbacks.eraserToolSelected() -> startErase(event)
                else -> Mode.Forward
            }
        }
    }

    // ---- Erase ----

    private fun startErase(event: MotionEvent): Mode {
        erasePointerId = event.getPointerId(0)
        lastX = event.getX(0)
        lastY = event.getY(0)
        callbacks.eraseBegin()
        callbacks.eraseMove(lastX, lastY, lastX, lastY)
        return Mode.Erase
    }

    private fun erase(event: MotionEvent) {
        if (event.actionMasked != MotionEvent.ACTION_MOVE && event.actionMasked != MotionEvent.ACTION_UP) return
        val i = event.findPointerIndex(erasePointerId)
        if (i < 0) return
        for (h in 0 until event.historySize) step(event.getHistoricalX(i, h), event.getHistoricalY(i, h))
        step(event.getX(i), event.getY(i))
    }

    private fun step(x: Float, y: Float) {
        if (x == lastX && y == lastY) return
        callbacks.eraseMove(lastX, lastY, x, y)
        lastX = x
        lastY = y
    }

    // ---- Pan / zoom ----

    private fun startPan(event: MotionEvent): Mode {
        pan.reset(event)
        panStartMs = event.eventTime
        callbacks.panZoomBegin()
        mode = Mode.Pan
        return Mode.Pan
    }

    private fun panMove(event: MotionEvent) {
        when (event.actionMasked) {
            MotionEvent.ACTION_POINTER_DOWN, MotionEvent.ACTION_POINTER_UP -> pan.reset(event, excludeIndex =
                if (event.actionMasked == MotionEvent.ACTION_POINTER_UP) event.actionIndex else -1)
            MotionEvent.ACTION_MOVE -> {
                val d = pan.update(event) ?: return
                callbacks.panZoom(d.dx, d.dy, d.scale, d.fx, d.fy)
            }
        }
    }

    private fun endPan(now: Long) {
        callbacks.panZoomEnd(cancelled = now - panStartMs < PenInputController.PALM_CANCEL_WINDOW_MS * 3)
    }

    /** Ends the controller's finger strokes (it cancels everything on ACTION_CANCEL). */
    private fun cancelForwarded(view: View, event: MotionEvent) {
        val cancel = MotionEvent.obtain(event)
        cancel.action = MotionEvent.ACTION_CANCEL
        controller.onTouch(view, cancel)
        cancel.recycle()
    }

    // ---- Stylus presence ----

    private fun noteStylus(event: MotionEvent) {
        if (hasStylus(event)) stylusLastSeenMs = event.eventTime
    }

    private fun hasStylus(event: MotionEvent): Boolean {
        for (i in 0 until event.pointerCount) if (event.pointerKindAt(i).isPen) return true
        return false
    }

    private fun allFingers(event: MotionEvent): Boolean {
        for (i in 0 until event.pointerCount) if (event.pointerKindAt(i) != PointerKind.Finger) return false
        return true
    }

    private fun stylusRecentlySeen(now: Long) =
        stylusHovering || now - stylusLastSeenMs < PenInputController.STYLUS_GRACE_MS
}

/** Centroid / span tracking for pan and pinch. */
private class PanTracker {
    class Delta(val dx: Float, val dy: Float, val scale: Float, val fx: Float, val fy: Float)

    private var cx = 0f
    private var cy = 0f
    private var span = 0f
    private var count = 0

    fun reset(event: MotionEvent, excludeIndex: Int = -1) {
        measure(event, excludeIndex)
    }

    fun update(event: MotionEvent): Delta? {
        val ox = cx; val oy = cy; val os = span; val oc = count
        measure(event, -1)
        if (count != oc || count == 0) return null
        val scale = if (count >= 2 && os > 10f && span > 10f) span / os else 1f
        return Delta(cx - ox, cy - oy, scale, cx, cy)
    }

    private fun measure(event: MotionEvent, excludeIndex: Int) {
        var sx = 0f; var sy = 0f; var n = 0
        for (i in 0 until event.pointerCount) {
            if (i == excludeIndex) continue
            sx += event.getX(i); sy += event.getY(i); n++
        }
        count = n
        if (n == 0) return
        cx = sx / n; cy = sy / n
        var sum = 0f
        for (i in 0 until event.pointerCount) {
            if (i == excludeIndex) continue
            val dx = event.getX(i) - cx; val dy = event.getY(i) - cy
            sum += kotlin.math.sqrt(dx * dx + dy * dy)
        }
        span = sum / n
    }
}
