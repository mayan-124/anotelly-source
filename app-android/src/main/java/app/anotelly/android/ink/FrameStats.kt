package app.anotelly.android.ink

/** Drawing times for the frame-time overlay. Written from the UI and render threads. */
object FrameStats {
    class Ring(private val size: Int = 120) {
        private val values = FloatArray(size)
        private var count = 0
        private var next = 0

        @Synchronized fun add(v: Float) {
            values[next] = v
            next = (next + 1) % size
            if (count < size) count++
        }

        @Synchronized fun clear() { count = 0; next = 0 }

        /** "average / 95th percentile / worst" in ms, or a dash. */
        @Synchronized fun summary(): String {
            if (count == 0) return "—"
            val s = values.copyOf(count).also { it.sort() }
            return "%.1f / %.1f / %.1f".format(s.average(), s[((count - 1) * 0.95f).toInt()], s[count - 1])
        }
    }

    /** UI thread: placing and rasterising the new part of the live stroke. */
    val liveRaster = Ring()
    /** Render thread: copying it to the front buffer. */
    val frontDraw = Ring()
    /** Time between front-buffer draws while a stroke is down. */
    val interval = Ring()
    /** UI thread: drawing the pages (finished strokes). */
    val pageDraw = Ring()
    /** UI thread: gap between two frames (a long one means the UI thread was busy and input waited). */
    val uiGap = Ring()
    /** UI thread: time input events wait before the live layer gets them (event time to our code), ms. */
    val inputDelay = Ring()
    /** UI thread: rendering one finished stamp stroke. */
    val dryRender = Ring()
}
