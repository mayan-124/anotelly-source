package app.anotelly.android.ink

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ApplicationInfo
import android.os.Build
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.sin
import kotlin.random.Random

/**
 * Measurement harness for the writing lag (debug builds only; does nothing in a release build).
 * It feeds the drawing view stylus strokes the way a fast writer would, in real time, through
 * the same `onTouch` path a real pen uses (pen input code is not touched), while the frame-time
 * panel / `AnotellyPerf` log lines record what the drawing costs.
 *
 *     adb shell am broadcast -a app.anotelly.android.STRESS --ei strokes 500 --ez cache true
 *
 * `strokes`: how many (default 400); `gap`: milliseconds between strokes (default 90);
 * `cache`: false draws finished ink pens the old way (every frame, no cached images) for a
 * before / after comparison; `stop`: true stops a run.
 */
object PerfStress {
    const val ACTION = "app.anotelly.android.STRESS"

    /** Draw finished ink pen strokes from cached images (the fix); false = the old per-frame vector drawing. */
    // Measured on the tablet with the Fountain pen at about 300 strokes on a page: drawing every finished
    // ink-pen stroke as vectors each frame took 15 ms (p95 35 ms) and delayed input by up to 144 ms;
    // drawing cached images takes 2 ms (p95 6 ms) and input waits under 8 ms. A stress run can turn it off for comparison.
    @Volatile var inkImages = true
    /** Logs why a stroke did not use the live layer. Debug builds only. */
    @Volatile var verbose = false

    private var job: Job? = null

    /** Registers the receiver for [view]; returns what undoes it. Only in debuggable apps. */
    fun install(context: Context, view: View, scope: CoroutineScope): () -> Unit {
        if (context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE == 0) return {}
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) {
                if (i.hasExtra("cache")) inkImages = i.getBooleanExtra("cache", true)
                if (i.getBooleanExtra("stop", false)) { job?.cancel(); return }
                job?.cancel()
                job = scope.launch(kotlinx.coroutines.Dispatchers.Main) { run(view, i.getIntExtra("strokes", 400), i.getIntExtra("gap", 90)) }
            }
        }
        val filter = IntentFilter(ACTION)
        if (Build.VERSION.SDK_INT >= 33) context.registerReceiver(receiver, filter, Context.RECEIVER_EXPORTED)
        else androidx.core.content.ContextCompat.registerReceiver(context, receiver, filter, androidx.core.content.ContextCompat.RECEIVER_EXPORTED)
        return { runCatching { context.unregisterReceiver(receiver) }; job?.cancel() }
    }

    private suspend fun run(view: View, strokes: Int, gapMs: Int) {
        val rnd = Random(11)
        val w = view.width.toFloat(); val h = view.height.toFloat()
        val props = arrayOf(MotionEvent.PointerProperties().apply { id = 0; toolType = MotionEvent.TOOL_TYPE_STYLUS })
        for (n in 0 until strokes) {
            if (!kotlinx.coroutines.currentCoroutineContext().isActive) return
            // A word-like squiggle, 60-110 samples, 4 ms apart (about 250 Hz), 100-280 px long.
            val samples = 60 + rnd.nextInt(50)
            val x0 = w * (0.12f + 0.75f * rnd.nextFloat())
            val y0 = h * (0.12f + 0.75f * rnd.nextFloat())
            val len = 100f + 180f * rnd.nextFloat()
            val amp = 10f + 25f * rnd.nextFloat()
            val waves = 2f + 4f * rnd.nextFloat()
            val downTime = SystemClock.uptimeMillis()
            fun at(k: Int): FloatArray {
                val t = k / (samples - 1f)
                val pressure = (0.25f + 0.6f * sin(PI.toFloat() * t)).coerceIn(0.05f, 1f)
                return floatArrayOf(x0 + len * t, y0 + amp * sin(2f * PI.toFloat() * waves * t), pressure)
            }
            fun coords(p: FloatArray) = arrayOf(MotionEvent.PointerCoords().apply {
                x = p[0]; y = p[1]; pressure = p[2]; size = 0.1f
                setAxisValue(MotionEvent.AXIS_TILT, 0.5f); setAxisValue(MotionEvent.AXIS_ORIENTATION, 0f)
            })
            fun obtain(action: Int, time: Long, p: FloatArray) = MotionEvent.obtain(
                downTime, time, action, 1, props, coords(p), 0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_STYLUS, 0,
            )
            view.dispatchTouchEvent(obtain(MotionEvent.ACTION_DOWN, downTime, at(0)).also { })
            // One batch per 16 ms frame: the first sample is the event, the rest are history.
            var k = 1
            while (k < samples - 1) {
                val frameEnd = minOf(k + 4, samples - 1)
                val first = at(k)
                val ev = obtain(MotionEvent.ACTION_MOVE, downTime + k * 4L, first)
                for (j in k + 1 until frameEnd) {
                    val p = at(j)
                    ev.addBatch(downTime + j * 4L, coords(p), 0)
                }
                view.dispatchTouchEvent(ev)
                ev.recycle()
                k = frameEnd
                val wait = downTime + k * 4L - SystemClock.uptimeMillis()
                if (wait > 0) delay(wait)
            }
            view.dispatchTouchEvent(obtain(MotionEvent.ACTION_UP, downTime + (samples - 1) * 4L, at(samples - 1)))
            delay(gapMs.toLong())
        }
    }
}
