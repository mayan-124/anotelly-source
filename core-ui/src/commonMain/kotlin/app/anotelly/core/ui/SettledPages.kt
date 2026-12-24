package app.anotelly.core.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import app.anotelly.core.ink.stamp.StampMemory
import app.anotelly.core.model.Rect
import app.anotelly.core.model.Stroke
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.time.TimeSource

/**
 * Pictures of pages with a lot of ink, so a frame costs one picture instead of one draw call per stroke (docs/features/post-stroke-frame.md).
 *
 * A picture is made once and then never touched. What changed since is told by comparing the ink it was made of with the ink of now
 * ([plan]): strokes added on top are drawn over the picture, and where something was taken away or put between, only that spot is drawn from
 * the strokes. So no edit ever makes a page picture inside a frame. A new picture follows when the page has rested for [REST_MS] (or when too
 * much has piled up), a few milliseconds of it per frame ([build]).
 *
 * While the zoom moves, and until the picture of the new zoom is ready, the earlier one is drawn scaled, as the best note apps do: soft for a
 * moment, then sharp. At most [maxPictures] are kept; the one not used for longest is released first. [P] is the platform's picture type.
 */
class SettledPages<P : Any>(private val maxPictures: Int = 6, private val now: () -> Long = clock(), private val release: (P) -> Unit) {
    private class Entry<P>(val picture: P, val scale: Float, val ink: List<Stroke>, var used: Long)
    private class Work<P>(val page: String, val scale: Float, val ink: List<Stroke>, val picture: P, var next: Int = 0)

    /** How to show a page: [picture] drawn [ratio] times its size, but not inside [spots] (page units, never overlapping), where [below] is drawn; [over] goes on top of all. */
    class Plan<P>(val picture: P, val ratio: Float, val spots: List<Rect>, val below: List<Stroke>, val over: List<Stroke>) { val exact get() = spots.isEmpty() && over.isEmpty() }

    private val entries = HashMap<String, Entry<P>>()
    private var work: Work<P>? = null
    private var frame = 0L
    private var lastScale = 0f
    private var stable = 0
    /** When each page's difference to its picture last changed, and what it was. */
    private val rest = HashMap<String, Pair<Long, Long>>()
    private var wait: Long? = null

    /** The zoom has not changed for [SETTLE_FRAMES] frames: pictures may be made now. */
    val settled: Boolean get() = stable >= SETTLE_FRAMES
    val count: Int get() = entries.size
    /** A picture is half done. */
    val working: Boolean get() = work != null

    /** Call once per drawn frame with the current zoom. */
    fun beginFrame(scale: Float) {
        frame++; wait = null
        if (lastScale > 0f && abs(scale - lastScale) <= lastScale * SCALE_TOLERANCE) stable++ else { stable = 0; lastScale = scale }
    }

    /** After the frame: in how many milliseconds another one is needed to finish a picture, or null when all is done. */
    fun nextFrameIn(): Long? = wait
    private fun again(ms: Long) { wait = minOf(wait ?: Long.MAX_VALUE, ms) }

    /** How to show [ink] on [pageId] at [scale] with the picture there is; null: draw the strokes in view. */
    fun plan(pageId: String, ink: List<Stroke>, scale: Float): Plan<P>? {
        val e = entries[pageId] ?: return null
        val ratio = scale / e.scale; val same = abs(ratio - 1f) <= SCALE_TOLERANCE
        if (!same && (ratio < MIN_STALE_RATIO || ratio > MAX_STALE_RATIO)) return null
        e.used = frame
        return compare(e.picture, if (same) 1f else ratio, e.ink, ink)
    }

    /**
     * Makes or renews the picture of [pageId] when it is time, for at most [budgetMs] in this frame. [plan]: what was shown now. [make] gives an empty
     * picture (null: not possible now), [paint] draws the next [chunk] strokes into it (false: some are not ready yet, so it is tried again later), [finish] is called once it is complete. [worth]: see [worthIt]. [busy]: the pen is down.
     */
    fun build(pageId: String, ink: List<Stroke>, scale: Float, plan: Plan<P>?, worth: Boolean, busy: Boolean, budgetMs: Float = SLICE_MS, chunk: Int = CHUNK, make: () -> P?, paint: (P, List<Stroke>) -> Boolean, finish: (P) -> Unit = {}) {
        val w = work
        if (w != null && (w.page != pageId || abs(w.scale - scale) > scale * SCALE_TOLERANCE)) {
            // One at a time: the page that began first goes on, unless it left the screen or was zoomed.
            if (w.page != pageId && frame - seen <= 1 && abs(w.scale - scale) <= scale * SCALE_TOLERANCE) { if (needs(pageId, plan, worth, ink)) again(0); return }
            dropWork()
        }
        if (work == null) {
            if (!needs(pageId, plan, worth, ink)) return
            if (!settled) { again(0); return }
            if (plan != null && plan.ratio == 1f) {
                val left = REST_MS - (now() - (rest[pageId]?.second ?: 0L))
                if (left > 0 && plan.over.size + plan.spots.size * SPOT_COST < PILE) { again(left); return }
            }
            if (busy) { again(REST_MS); return }
            work = Work(pageId, scale, ink.toList(), make() ?: run { again(REST_MS); return })
        }
        val job = work!!; seen = frame
        if (busy) { again(REST_MS / 4); return }
        try {
            val t = TimeSource.Monotonic.markNow()
            while (job.next < job.ink.size) {
                val n = minOf(chunk, job.ink.size - job.next); if (!paint(job.picture, job.ink.subList(job.next, job.next + n))) { dropWork(); again(RETRY_MS); return }; job.next += n
                if (t.elapsedNow().inWholeMicroseconds >= budgetMs * 1000f) break
            }
        } catch (e: Throwable) { dropWork(); throw e } // never keep half a picture
        again(0)
        if (job.next >= job.ink.size) { work = null; finish(job.picture); put(pageId, job.scale, job.ink, job.picture) }
    }
    private var seen = 0L

    private fun needs(pageId: String, plan: Plan<P>?, worth: Boolean, ink: List<Stroke>): Boolean {
        if (!worth) { rest.remove(pageId); return false }
        if (plan == null || plan.ratio != 1f) return true
        if (plan.exact) { rest.remove(pageId); return false }
        // Something differs: the clock starts again whenever the difference changes.
        var key = ink.size.toLong(); for (s in plan.over) key = key * 31 + s.id.hashCode(); for (r in plan.spots) key = key * 31 + r.hashCode()
        if (rest[pageId]?.first != key) rest[pageId] = key to now()
        return true
    }

    /** Keeps [picture], which shows [ink] at [scale]. */
    fun put(pageId: String, scale: Float, ink: List<Stroke>, picture: P) {
        entries.put(pageId, Entry(picture, scale, ink, frame))?.let { release(it.picture) }; rest.remove(pageId)
        while (entries.size > maxPictures) { val oldest = entries.minByOrNull { it.value.used }?.key ?: break; entries.remove(oldest)?.let { release(it.picture) } }
    }

    private fun dropWork() { work?.let { release(it.picture) }; work = null }

    /** Forgets and releases the picture of one page or of all pages. */
    fun drop(pageId: String? = null) {
        if (pageId == null || work?.page == pageId) dropWork()
        if (pageId == null) { entries.values.forEach { release(it.picture) }; entries.clear(); rest.clear() } else entries.remove(pageId)?.let { release(it.picture) }
    }

    /** Memory is short: moderate keeps the newer half of the pictures, critical none. They are made again once the zoom holds still. */
    fun trim(level: StampMemory.Pressure) {
        when (level) {
            StampMemory.Pressure.None -> Unit
            StampMemory.Pressure.Critical -> drop()
            StampMemory.Pressure.Moderate -> { dropWork(); val keep = entries.size / 2; for (id in entries.entries.sortedBy { it.value.used }.take(entries.size - keep).map { it.key }) entries.remove(id)?.let { release(it.picture) } }
        }
    }

    companion object {
        const val SETTLE_FRAMES = 6
        /** A picture is reused while the zoom differs from the one it was made at by less than this (a fraction). */
        const val SCALE_TOLERANCE = 0.005f
        /** Smallest and largest zoom change over a picture's own zoom at which it is still drawn scaled. */
        const val MIN_STALE_RATIO = 0.6f
        const val MAX_STALE_RATIO = 2.5f
        /** Pages with fewer strokes than this are just drawn. */
        const val MIN_STROKES = 60
        /** A picture is made only when the page, at this zoom, covers at most this many times the screen's pixels. */
        const val MAX_SCREENS = 2.5f
        /** How long a page rests after a change before its picture is renewed. */
        const val REST_MS = 400L
        /** Strokes over a picture after which it is renewed even while writing goes on. */
        const val PILE = 90
        /** Time a frame gives to a picture in the making. */
        const val SLICE_MS = 4f
        private const val CHUNK = 6
        private const val MOST_SPOTS = 8
        private const val SPOT_COST = 6
        private const val RETRY_MS = 60L

        private fun clock(): () -> Long { val t = TimeSource.Monotonic.markNow(); return { t.elapsedNow().inWholeMilliseconds } }

        /** Whether a page of [pagePixels] pixels with [strokes] strokes is worth a picture on a screen of [screenPixels]. */
        fun worthIt(strokes: Int, pagePixels: Float, screenPixels: Float): Boolean = strokes >= MIN_STROKES && pagePixels <= screenPixels * MAX_SCREENS && pagePixels >= 1f

        /** What must be drawn so that a picture of [old] shows [new]. */
        internal fun <P> compare(picture: P, ratio: Float, old: List<Stroke>, new: List<Stroke>): Plan<P> {
            var p = 0; val n = minOf(old.size, new.size); while (p < n && old[p] === new[p]) p++
            if (p == old.size) return Plan(picture, ratio, emptyList(), emptyList(), if (p == new.size) emptyList() else new.subList(p, new.size).toList())
            val byId = HashMap<String, Stroke>(); for (i in p until new.size) byId[new[i].id] = new[i]
            // Strokes that stayed, in their old order; anything else is a changed spot.
            val stayed = ArrayList<Stroke>(); val stayedIds = HashSet<String>(); val spots = ArrayList<Rect>(); fun spot(s: Stroke) { spots += s.bounds().inflate(s.brush.baseWidth + 4f) }
            for (i in p until old.size) { val s = old[i]; if (byId[s.id] === s) { stayed += s; stayedIds += s.id } else spot(s) }
            var last = p - 1; for (i in p until new.size) if (new[i].id in stayedIds) last = i
            var k = 0
            for (i in p..last) { val s = new[i]; if (k < stayed.size && s === stayed[k]) k++ else spot(s) }
            // Not in the old order any more: what was passed over changed its place.
            while (k < stayed.size) spot(stayed[k++])
            val below = if (last + 1 == new.size) new else new.subList(0, last + 1).toList()
            return Plan(picture, ratio, apart(spots), below, new.subList(last + 1, new.size).toList())
        }

        /** Rectangles that touch become one, so no spot is drawn twice. */
        internal fun apart(l: MutableList<Rect>): List<Rect> {
            fun join(a: Rect, b: Rect) = Rect(minOf(a.left, b.left), minOf(a.top, b.top), maxOf(a.right, b.right), maxOf(a.bottom, b.bottom))
            var i = 0
            while (i < l.size) { val j = (i + 1 until l.size).firstOrNull { l[i].inflate(2f).intersects(l[it]) }; if (j == null) i++ else { l[i] = join(l[i], l[j]); l.removeAt(j); i = 0 } }
            return if (l.size <= MOST_SPOTS) l else listOf(l.reduce(::join))
        }
    }
}

/**
 * Draws a page as [plan] says, its corner at ([x], [y]) (whole pixels), [s] pixels a page unit. [picture] draws the picture there; [ink] draws strokes, only those near
 * the given part of the page when there is one.
 */
inline fun DrawScope.drawSettled(plan: SettledPages.Plan<*>, x: Float, y: Float, s: Float, crossinline picture: DrawScope.() -> Unit, crossinline ink: DrawScope.(List<Stroke>, Rect?) -> Unit) {
    if (plan.spots.isEmpty()) picture() else {
        val px = plan.spots.map { r -> Rect(floor(x + r.left * s), floor(y + r.top * s), ceil(x + r.right * s), ceil(y + r.bottom * s)) }
        val c = drawContext.canvas
        c.save(); for (r in px) c.clipRect(r.left, r.top, r.right, r.bottom, ClipOp.Difference); picture(); c.restore()
        for (r in px) if (r.right > 0f && r.bottom > 0f && r.left < size.width && r.top < size.height)
            clipRect(r.left, r.top, r.right, r.bottom) { ink(plan.below, Rect((r.left - x) / s, (r.top - y) / s, (r.right - x) / s, (r.bottom - y) / s)) }
    }
    if (plan.over.isNotEmpty()) ink(plan.over, null)
}

/** Asks for another frame in so many milliseconds, unless one is coming sooner. May be called while drawing. */
@Composable
fun rememberWake(redraw: () -> Unit): (Long) -> Unit {
    val scope = rememberCoroutineScope(); val latest = rememberUpdatedState(redraw)
    return remember(scope) {
        val start = TimeSource.Monotonic.markNow(); var job: Job? = null; var due = 0L
        { ms ->
            val at = start.elapsedNow().inWholeMilliseconds + ms
            if (job?.isActive != true || at < due) { job?.cancel(); due = at; job = scope.launch { if (ms > 0) delay(ms); withFrameNanos { job = null; latest.value() } } }
        }
    }
}
