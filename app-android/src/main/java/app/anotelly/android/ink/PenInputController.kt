package app.anotelly.android.ink

import android.annotation.SuppressLint
import android.os.Build
import android.view.MotionEvent
import android.view.View
import androidx.ink.authoring.InProgressStrokeId
import androidx.ink.authoring.InProgressStrokesView
import androidx.ink.brush.Brush
import androidx.input.motionprediction.MotionEventPredictor

/** Input settings the UI can change at runtime. */
class InputSettings {
    /** When true, finger touches never draw (they are ignored for now; pan/zoom comes in phase 3). */
    @Volatile var stylusOnly: Boolean = false
}

/**
 * Routes raw [MotionEvent]s into Jetpack Ink's [InProgressStrokesView] (the low-latency
 * wet-ink layer) and applies the plan's palm-rejection rules:
 *
 * 1. While a stylus is hovering, touching, or was seen within [STYLUS_GRACE_MS], finger
 *    input is ignored.
 * 2. When the stylus arrives, any finger stroke begun less than [PALM_CANCEL_WINDOW_MS]
 *    earlier is cancelled (it was almost certainly the palm). Older finger strokes are
 *    finished where they are and receive no more points.
 * 3. Touches Android itself flags as accidental (FLAG_CANCELED, API 33+) are cancelled
 *    instead of finished.
 *
 * Every historical sample is used: [InProgressStrokesView.addToStroke] consumes the whole
 * batched event. Predicted points go only to the live layer and are replaced by the
 * next real event.
 */
class PenInputController(
    private val inkView: InProgressStrokesView,
    private val settings: InputSettings,
    private val stats: DebugStats,
    private val penBrush: () -> Brush,
    private val fingerBrush: () -> Brush,
) : View.OnTouchListener, View.OnHoverListener {

    private class ActiveStroke(
        val id: InProgressStrokeId,
        val kind: PointerKind,
        val startTimeMs: Long,
    ) {
        /** Copy of the latest event that moved this finger stroke, used to finish it early. */
        var lastEvent: MotionEvent? = null

        fun clearLastEvent() {
            lastEvent?.recycle()
            lastEvent = null
        }
    }

    private val active = HashMap<Int, ActiveStroke>()
    private val predictor = MotionEventPredictor.newInstance(inkView)

    private var stylusHovering = false
    private var stylusLastSeenMs = Long.MIN_VALUE / 2

    // The ink surface is a drawing area, not a clickable control, so there is no click to perform.
    @SuppressLint("ClickableViewAccessibility")
    override fun onTouch(view: View, event: MotionEvent): Boolean {
        predictor.record(event)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> onPointerDown(view, event)
            MotionEvent.ACTION_MOVE -> onMove(event)
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> onPointerUp(event)
            MotionEvent.ACTION_CANCEL -> cancelAll(event)
        }
        stats.onStrokeCountChanged(active.size)
        return true
    }

    override fun onHover(view: View, event: MotionEvent): Boolean {
        val kind = event.pointerKindAt(0)
        if (!kind.isPen) return false
        when (event.actionMasked) {
            MotionEvent.ACTION_HOVER_ENTER, MotionEvent.ACTION_HOVER_MOVE -> {
                if (!stylusHovering) onStylusArrived(event.eventTime, triggeringEvent = null)
                stylusHovering = true
                stylusLastSeenMs = event.eventTime
            }
            MotionEvent.ACTION_HOVER_EXIT -> {
                stylusHovering = false
                stylusLastSeenMs = event.eventTime
            }
        }
        stats.onHover(event, stylusHovering)
        return true
    }

    private fun onPointerDown(view: View, event: MotionEvent) {
        val index = event.actionIndex
        val pointerId = event.getPointerId(index)
        val kind = event.pointerKindAt(index)
        val now = event.eventTime
        stats.onPointer(event, index)

        if (event.actionMasked == MotionEvent.ACTION_DOWN) {
            // Deliver MOVE events as soon as they arrive instead of once per frame.
            view.requestUnbufferedDispatch(event)
            stats.resetRateWindow()
        }

        when (kind) {
            PointerKind.Stylus -> {
                onStylusArrived(now, triggeringEvent = event)
                startStroke(event, pointerId, kind, penBrush())
            }
            PointerKind.StylusEraser -> {
                // Eraser end: counts as "stylus present" for palm rejection.
                // Erasing itself is a phase 3 feature, so nothing is drawn.
                onStylusArrived(now, triggeringEvent = event)
            }
            PointerKind.Finger, PointerKind.Mouse, PointerKind.Tablet -> {
                if (settings.stylusOnly || isStylusInRange(now)) {
                    stats.onFingerRejected()
                } else {
                    startStroke(event, pointerId, kind, fingerBrush())
                }
            }
        }
    }

    private fun startStroke(event: MotionEvent, pointerId: Int, kind: PointerKind, brush: Brush) {
        val id = inkView.startStroke(event, pointerId, brush)
        val stroke = ActiveStroke(id, kind, event.eventTime)
        if (!kind.isPen) stroke.lastEvent = MotionEvent.obtain(event)
        active[pointerId] = stroke
    }

    private fun onMove(event: MotionEvent) {
        stats.onMove(event)
        if (active.isEmpty()) return

        val hasPen = active.values.any { it.kind.isPen }
        val predicted = if (hasPen) predictor.predict() else null
        try {
            for ((pointerId, stroke) in active) {
                if (event.findPointerIndex(pointerId) < 0) continue
                val prediction = predicted?.takeIf {
                    stroke.kind.isPen && it.findPointerIndex(pointerId) >= 0
                }
                inkView.addToStroke(event, pointerId, stroke.id, prediction)
                if (!stroke.kind.isPen) {
                    stroke.clearLastEvent()
                    stroke.lastEvent = MotionEvent.obtain(event)
                }
            }
        } finally {
            predicted?.recycle()
        }
    }

    private fun onPointerUp(event: MotionEvent) {
        val index = event.actionIndex
        val pointerId = event.getPointerId(index)
        val kind = event.pointerKindAt(index)
        if (kind.isPen) stylusLastSeenMs = event.eventTime

        val stroke = active.remove(pointerId) ?: return
        if (isFlaggedAccidental(event)) {
            inkView.cancelStroke(stroke.id, event)
            if (!stroke.kind.isPen) stats.onFingerCancelled()
        } else {
            inkView.finishStroke(event, pointerId, stroke.id)
        }
        stroke.clearLastEvent()
    }

    private fun cancelAll(event: MotionEvent) {
        for (stroke in active.values) {
            inkView.cancelStroke(stroke.id, event)
            stroke.clearLastEvent()
        }
        active.clear()
    }

    /**
     * Palm rule: the stylus just came into range (hover) or touched down.
     * Cancel very recent finger strokes; freeze older ones by finishing them at
     * their last real position.
     */
    private fun onStylusArrived(now: Long, triggeringEvent: MotionEvent?) {
        stylusLastSeenMs = now
        val iterator = active.entries.iterator()
        while (iterator.hasNext()) {
            val (pointerId, stroke) = iterator.next()
            if (stroke.kind.isPen) continue

            val recent = now - stroke.startTimeMs < PALM_CANCEL_WINDOW_MS
            val last = stroke.lastEvent
            when {
                recent -> {
                    inkView.cancelStroke(stroke.id, triggeringEvent)
                    stats.onFingerCancelled()
                }
                last != null && last.findPointerIndex(pointerId) >= 0 ->
                    inkView.finishStroke(last, pointerId, stroke.id)
                else -> inkView.cancelStroke(stroke.id, triggeringEvent)
            }
            stroke.clearLastEvent()
            iterator.remove()
        }
    }

    private fun isStylusInRange(now: Long): Boolean =
        stylusHovering ||
            active.values.any { it.kind.isPen } ||
            now - stylusLastSeenMs < STYLUS_GRACE_MS

    private fun isFlaggedAccidental(event: MotionEvent): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            (event.flags and MotionEvent.FLAG_CANCELED) != 0

    companion object {
        /** Finger strokes younger than this when the stylus arrives are treated as palm. Tune on device. */
        const val PALM_CANCEL_WINDOW_MS = 100L

        /** Keep rejecting fingers this long after the stylus lifts or leaves hover range. Tune on device. */
        const val STYLUS_GRACE_MS = 300L
    }
}
