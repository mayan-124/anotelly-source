package app.anotelly.android.ink

import android.annotation.SuppressLint
import android.os.Build
import android.view.MotionEvent
import android.view.View
import androidx.annotation.RequiresApi
import androidx.input.motionprediction.MotionEventPredictor
import app.anotelly.core.ink.BrushQuality
import app.anotelly.core.model.BrushSpec
import kotlin.math.PI

/**
 * Feeds [LiveEngineLayer] from the same events the pen controller gets. It decides nothing about
 * input: every event goes to [router] (and from there to the controller) first and unchanged. A
 * live stroke starts only when the controller asked for a brush during that event, which is how
 * it says it accepted the pointer ([request]).
 */
@RequiresApi(Build.VERSION_CODES.Q)
class EngineInput(
    private val view: View,
    private val router: View.OnTouchListener,
    private val hover: View.OnHoverListener,
    private val layer: LiveEngineLayer,
    private val page: (x: Float, y: Float) -> LivePage?,
    private val quality: () -> BrushQuality,
    private val prediction: (BrushSpec) -> Boolean,
) : View.OnTouchListener, View.OnHoverListener {
    private val predictor = MotionEventPredictor.newInstance(view)
    private var requested: BrushSpec? = null
    private var pointer = -1
    private var finger = false
    private var predict = false
    private var startMs = 0L

    /** From a brush callback: the controller is starting a stroke that this layer should draw. */
    fun request(spec: BrushSpec) { requested = spec }

    @SuppressLint("ClickableViewAccessibility") // drawing surface, not a button
    override fun onTouch(v: View, event: MotionEvent): Boolean {
        predictor.record(event)
        requested = null
        // Another pointer joining a finger stroke: a pen (palm rule) or a second finger (pan). Dropped
        // before the controller sees it, so a pen arriving now can be drawn here.
        if (event.actionMasked == MotionEvent.ACTION_POINTER_DOWN && layer.isDrawing && finger) drop()
        val handled = router.onTouch(v, event)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                val spec = requested
                if (spec != null) start(spec, event, event.actionIndex)
                else if (event.actionMasked == MotionEvent.ACTION_DOWN) drop()
            }
            MotionEvent.ACTION_MOVE -> { FrameStats.inputDelay.add((android.os.SystemClock.uptimeMillis() - event.eventTime).toFloat()); move(event) }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> {
                if (pointer >= 0 && event.getPointerId(event.actionIndex) == pointer) {
                    val cancelled = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && (event.flags and MotionEvent.FLAG_CANCELED) != 0
                    if (cancelled) drop() else {
                        layer.add(listOf(sample(event, event.actionIndex, -1)))
                        layer.end()
                        pointer = -1
                    }
                }
            }
            MotionEvent.ACTION_CANCEL -> drop()
        }
        return handled
    }

    /** A pen coming into hover range ends a finger stroke (the controller's palm rule). */
    override fun onHover(v: View, event: MotionEvent): Boolean {
        if (layer.isDrawing && finger && event.pointerKindAt(0).isPen) drop()
        return hover.onHover(v, event)
    }

    private fun start(spec: BrushSpec, event: MotionEvent, index: Int) {
        val x = event.getX(index)
        val y = event.getY(index)
        val p = page(x, y) ?: return
        if (!layer.begin(spec, p, quality())) return
        pointer = event.getPointerId(index)
        finger = !event.pointerKindAt(index).isPen
        predict = !finger && prediction(spec)
        startMs = event.eventTime
        layer.add(listOf(sample(event, index, -1)))
    }

    private fun move(event: MotionEvent) {
        if (pointer < 0) return
        val i = event.findPointerIndex(pointer)
        if (i < 0) return
        val samples = ArrayList<LiveSample>(event.historySize + 1)
        for (h in 0 until event.historySize) samples += sample(event, i, h)
        samples += sample(event, i, -1)
        var ahead: List<LiveSample> = emptyList()
        if (predict) predictor.predict()?.let { guess ->
            val j = guess.findPointerIndex(pointer)
            if (j >= 0) {
                ahead = (0 until guess.historySize).map { sample(guess, j, it) } + sample(guess, j, -1)
            }
            guess.recycle()
        }
        layer.add(samples, ahead)
    }

    fun drop() {
        layer.cancel()
        pointer = -1
    }

    /** One sample of pointer [index]; [history] -1 = the current one. Angles as Jetpack Ink stores them. */
    private fun sample(e: MotionEvent, index: Int, history: Int): LiveSample {
        val current = history < 0
        val x = if (current) e.getX(index) else e.getHistoricalX(index, history)
        val y = if (current) e.getY(index) else e.getHistoricalY(index, history)
        val pressure = if (!e.pointerKindAt(index).isPen) 1f
        else if (current) e.getPressure(index) else e.getHistoricalPressure(index, history)
        val tilt = if (current) e.getAxisValue(MotionEvent.AXIS_TILT, index) else e.getHistoricalAxisValue(MotionEvent.AXIS_TILT, index, history)
        val orientation = if (current) e.getOrientation(index) else e.getHistoricalOrientation(index, history)
        val full = (2 * PI).toFloat()
        val azimuth = ((orientation - full / 4f) % full + full) % full
        val time = if (current) e.eventTime else e.getHistoricalEventTime(history)
        return LiveSample(x, y, pressure.coerceIn(0f, 1f), tilt, azimuth, (time - startMs).coerceAtLeast(0L))
    }
}
