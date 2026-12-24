package app.anotelly.core.ink.stamp

/**
 * How much memory the stamp-stroke caches (images of finished strokes, their placed dabs and the
 * scratch space of one render) may use, worked out from the heap limit of the device. The same
 * figures on Android and Windows, so a 256 MB tablet and a PC run with the same limit behave the
 * same way.
 */
class StampMemory(val heapLimitBytes: Long) {
    /** Images of finished strokes, in bytes of pixels (4 per pixel). */
    val imageBytes: Long = (heapLimitBytes / 6).coerceIn(MIN_IMAGE_BYTES, MAX_IMAGE_BYTES)

    /** Placed dabs of strokes, in bytes of their float arrays (what is really held, not what is used). */
    val preparedBytes: Long = (heapLimitBytes / 16).coerceIn(MIN_PREPARED_BYTES, MAX_PREPARED_BYTES)

    /**
     * Largest image one render may make. A render needs [SCRATCH_BYTES_PER_PIXEL] bytes of
     * scratch on top of the finished image, so this keeps two renders at once (a worker and the
     * screen thread) well inside the heap. Larger areas are drawn at a lower scale.
     */
    val maxImagePixels: Int = (heapLimitBytes / 128).coerceIn(MIN_IMAGE_PIXELS, MAX_IMAGE_PIXELS).toInt()

    /** Fewest bytes of images and dabs to keep when memory is short. */
    fun imageBytesAfter(level: Pressure): Long = when (level) {
        Pressure.None -> imageBytes
        Pressure.Moderate -> imageBytes / 2
        Pressure.Critical -> 0L
    }

    fun preparedBytesAfter(level: Pressure): Long = when (level) {
        Pressure.None -> preparedBytes
        Pressure.Moderate -> preparedBytes / 2
        Pressure.Critical -> 0L
    }

    /** Scratch space all renders running at once may use together: an eighth of the heap. */
    val scratchBudgetBytes: Long = heapLimitBytes / 8

    /**
     * Scratch bytes a render of [bounds] (cut to [clip]) at [scale] needs: what [RenderQueue] admits
     * renders by, so many small strokes render side by side and one huge area runs alone.
     */
    fun scratchBytes(bounds: app.anotelly.core.model.Rect, clip: app.anotelly.core.model.Rect?, scale: Float): Long {
        var w = bounds.width; var h = bounds.height
        if (clip != null) {
            w = (minOf(bounds.right, clip.right) - maxOf(bounds.left, clip.left)).coerceAtLeast(0f)
            h = (minOf(bounds.bottom, clip.bottom) - maxOf(bounds.top, clip.top)).coerceAtLeast(0f)
        }
        val pixels = minOf((w * scale + 3f).toDouble() * (h * scale + 3f), maxImagePixels.toDouble())
        return (pixels * SCRATCH_BYTES_PER_PIXEL).toLong()
    }

    /** How short of memory the device says it is. */
    enum class Pressure { None, Moderate, Critical }

    companion object {
        /** Coverage floats, the finished ints and the copy a platform makes of them. */
        const val SCRATCH_BYTES_PER_PIXEL = 16L
        const val MIN_IMAGE_BYTES = 12L shl 20
        const val MAX_IMAGE_BYTES = 160L shl 20
        const val MIN_PREPARED_BYTES = 4L shl 20
        const val MAX_PREPARED_BYTES = 96L shl 20
        const val MIN_IMAGE_PIXELS = 1_000_000L
        const val MAX_IMAGE_PIXELS = 8_000_000L

        /** Bytes of the arrays [p] holds on the heap, plus a little for the objects around them. */
        fun bytesOf(p: StampStrokes.Prepared): Long = p.dabs.data.size * 4L + 256L

        fun bytesOfPixels(width: Int, height: Int): Long = width.toLong() * height * 4L
    }
}

/**
 * A least-recently-used set of values with a total size in bytes. Reading a value with [get] or
 * putting it makes it the newest. Nothing here is thread-safe: the caches that use it are touched
 * on the screen thread only.
 */
class ByteLru<V : Any>(private val sizeOf: (V) -> Long, private val onEvict: (V) -> Unit = {}) {
    private val map = LinkedHashMap<String, V>(64, 0.75f, true)

    /** Bytes held now. */
    var bytes = 0L
        private set
    val size: Int get() = map.size

    operator fun get(key: String): V? = map[key]

    /**
     * Adds [value] under [key] as the newest, then drops the oldest others until at most [capBytes]
     * are held. [value] itself is kept even when it alone is larger than the cap.
     */
    fun put(key: String, value: V, capBytes: Long) {
        map.put(key, value)?.let { bytes -= sizeOf(it); onEvict(it) }
        bytes += sizeOf(value)
        trimTo(capBytes, keep = key)
    }

    /** Drops the oldest values until at most [limitBytes] are held; never [keep]. */
    fun trimTo(limitBytes: Long, keep: String? = null) {
        if (bytes <= limitBytes) return
        val it = map.entries.iterator()
        while (bytes > limitBytes && it.hasNext()) {
            val e = it.next()
            if (e.key == keep) continue
            bytes -= sizeOf(e.value)
            it.remove()
            onEvict(e.value)
        }
    }

    fun remove(key: String) {
        map.remove(key)?.let { bytes -= sizeOf(it); onEvict(it) }
    }

    fun clear() {
        val all = map.values.toList()
        map.clear()
        bytes = 0
        all.forEach(onEvict)
    }
}

/**
 * The renders waiting for a background thread. A frame asks for an image for every stroke on
 * screen that has none; handing each of those to an executor at once would queue thousands of
 * jobs (each holding its stroke's dabs) when a fast scroll passes many pages, long after those
 * strokes left the screen. Here only the jobs asked for in the latest frame wait, and at most
 * [maxRunning] run at once, so what a queue can hold is bounded by what is on screen.
 *
 * Screen thread only, like the caches that use it.
 */
class RenderQueue(private val maxRunning: Int, private val scratchBudgetBytes: Long = Long.MAX_VALUE) {
    /**
     * [work] runs on a background thread and returns what to run on the screen thread when it is
     * done (null for nothing, for instance when the stroke is not inside the clip). [scratchBytes]
     * is the scratch memory the render needs while it runs.
     */
    class Job(val id: String, val scale: Float, val scratchBytes: Long = 0L, val work: () -> (() -> Unit)?)

    private val pending = LinkedHashMap<String, Job>()
    private val running = HashMap<String, Float>()
    private var active = 0
    private var activeScratch = 0L

    /** Jobs waiting for a thread. */
    val waiting: Int get() = pending.size

    /** Jobs on a thread. */
    val busy: Int get() = active

    /** A new frame starts: jobs asked for in an earlier frame and not asked for again are not wanted any more. */
    fun newFrame() = pending.clear()

    /** Asks for [job]; nothing happens when the same render (same stroke and scale) is already running. */
    fun request(job: Job) {
        if (running[job.id] == job.scale) return
        pending[job.id] = job
    }

    /**
     * The next job to start now, or null when every thread is busy, nothing waits, or what waits
     * would take the running renders' scratch space over the budget. A render is always allowed
     * to run alone.
     */
    fun next(): Job? {
        if (active >= maxRunning) return null
        val it = pending.entries.iterator()
        while (it.hasNext()) {
            val job = it.next().value
            if (active > 0 && activeScratch + job.scratchBytes > scratchBudgetBytes) continue
            it.remove()
            running[job.id] = job.scale
            active++
            activeScratch += job.scratchBytes
            return job
        }
        return null
    }

    fun finished(job: Job) {
        if (running[job.id] == job.scale) running.remove(job.id)
        if (active > 0) { active--; activeScratch -= job.scratchBytes }
        if (active == 0) activeScratch = 0
    }
}
