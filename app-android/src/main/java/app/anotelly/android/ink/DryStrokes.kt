package app.anotelly.android.ink

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.os.Handler
import android.os.Looper
import app.anotelly.core.ink.BrushQuality
import app.anotelly.core.ink.stamp.ByteLru
import app.anotelly.core.ink.stamp.RenderQueue
import app.anotelly.core.ink.stamp.StampMemory
import app.anotelly.core.ink.stamp.StampStrokes
import app.anotelly.core.model.BrushIds
import app.anotelly.core.model.Rect
import app.anotelly.core.model.Stroke
import java.util.concurrent.Executors
import kotlin.math.ceil
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/**
 * Finished engine strokes on screen: ink pens as cached vector geometry, stamp strokes as images
 * from the shared CPU raster.
 *
 * Each stamp stroke has one image, for the part of it near the view, at the zoom rounded up to the
 * next √2 step. After a zoom or a long scroll the old image is shown scaled while a new one is made
 * in the background. A stroke with no image yet is rendered at once while this frame's time budget
 * lasts. Main thread only, except the render jobs.
 *
 * Memory is capped in bytes by [memory] (images, placed dabs and the scratch space of one render),
 * oldest use first, as soon as something is added and not only at the end of a frame. [trim] frees
 * more when the system says memory is short.
 */
class DryStrokes(
    private val quality: BrushQuality,
    private val memory: StampMemory = StampMemory(Runtime.getRuntime().maxMemory()),
    private val requestRedraw: () -> Unit,
) {
    private class Vector(val model: Stroke, val geometry: VectorStroke?)
    private class Image(var model: Stroke, val area: Rect, val scale: Float, val full: Boolean, val bitmap: Bitmap) {
        val bytes: Long get() = StampMemory.bytesOfPixels(bitmap.width, bitmap.height)
    }

    private val vectors = HashMap<String, Vector>()
    private val inkAreas = HashMap<String, Pair<Stroke, Rect>>()
    // Bitmaps are left to the collector: a frame already recorded may still point at one.
    private val images = ByteLru<Image>({ it.bytes })
    private val prepared = ByteLru<StampStrokes.Prepared>({ StampMemory.bytesOf(it) })
    private val maxImagePixels = memory.maxImagePixels
    private val fullMaxPixels = minOf(FULL_MAX_PIXELS, maxImagePixels.toFloat())
    private val queue = RenderQueue(maxRunning = 1, scratchBudgetBytes = memory.scratchBudgetBytes)
    private var syncLeftNs = 0L
    private var closed = false
    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor { r -> Thread(r, "anotelly-stamps").apply { isDaemon = true } }
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG)

    fun beginFrame() {
        syncLeftNs = SYNC_BUDGET_NS
        queue.newFrame()
    }

    /** Bytes of stroke images and placed dabs held now (for tests and the diagnostics panel). */
    val heldBytes: Long get() = images.bytes + prepared.bytes

    /** Set to false when a stroke was drawn soft or not at all because its image is still being made. */
    var complete = true

    /**
     * Draws [stroke] on [canvas], whose transform maps page units to screen px at [pxPerUnit].
     * [visible] is the part of the page on screen, in page units.
     */
    fun draw(canvas: Canvas, stroke: Stroke, pxPerUnit: Float, visible: Rect) {
        if (BrushIds.isStamp(stroke.brush.brushId)) drawStamp(canvas, stroke, pxPerUnit, visible)
        else if (PerfStress.inkImages) drawInk(canvas, stroke, pxPerUnit, visible)
        else vector(stroke)?.draw(canvas, pxPerUnit)
    }

    /**
     * Ink pens. Drawing one means a blurred outline plus dozens of shading runs, so redrawing a
     * page with hundreds of them every frame blocks the UI thread (and with it the pen events)
     * for longer and longer as the page fills. Each stroke is drawn once into a small image
     * instead, at the zoom rounded up to the next √2 step, and the image is drawn afterwards.
     * Strokes off screen are skipped without being touched.
     */
    private fun drawInk(canvas: Canvas, stroke: Stroke, pxPerUnit: Float, visible: Rect) {
        val bounds = inkBounds(stroke)
        if (intersect(bounds, visible) == null) return
        val e = images[stroke.id]?.takeIf { same(it.model, stroke) }
        if (e != null && e.scale >= pxPerUnit * 0.999f && e.scale <= pxPerUnit * SQRT2 * 1.001f) {
            blit(canvas, e)
            return
        }
        val target = bucket(pxPerUnit)
        // Too big for one image (a huge stroke at high zoom): draw it directly.
        if (bounds.width * target * bounds.height * target > maxImagePixels.toFloat()) {
            vector(stroke)?.draw(canvas, pxPerUnit)
            return
        }
        if (e == null && syncLeftNs > 0) {
            val t0 = System.nanoTime()
            val made = renderInk(stroke, bounds, target)
            val ns = System.nanoTime() - t0
            syncLeftNs -= ns
            FrameStats.dryRender.add(ns / 1e6f)
            if (made != null) { put(stroke.id, made); blit(canvas, made) }
            return
        }
        if (e != null) blit(canvas, e)
        complete = false
        if (closed) return
        queue.request(RenderQueue.Job(stroke.id, target, memory.scratchBytes(bounds, null, target)) {
            val made = renderInk(stroke, bounds, target) ?: return@Job null
            val done: () -> Unit = {
                val cur = images[stroke.id]
                if (cur == null || same(cur.model, stroke)) { put(stroke.id, made); requestRedraw() }
            }
            done
        })
    }

    /** Where an ink pen stroke can put ink: the centre line grown by twice the width (pooling, swell, blur). */
    private fun inkBounds(stroke: Stroke): Rect {
        inkAreas[stroke.id]?.let { if (it.first === stroke) return it.second }
        val r = stroke.points.bounds().let { b ->
            val pad = stroke.brush.baseWidth * 2f + 1f
            Rect(b.left - pad, b.top - pad, b.right + pad, b.bottom + pad)
        }
        if (inkAreas.size > MAX_VECTORS * 4) inkAreas.clear()
        inkAreas[stroke.id] = stroke to r
        return r
    }

    private fun renderInk(stroke: Stroke, area: Rect, scale: Float): Image? {
        val v = VectorStroke.of(stroke) ?: return null
        val w = ceil(area.width * scale).toInt().coerceAtLeast(1)
        val h = ceil(area.height * scale).toInt().coerceAtLeast(1)
        if (w.toLong() * h > maxImagePixels) return null
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.scale(w / area.width, h / area.height)
        c.translate(-area.left, -area.top)
        v.draw(c, scale)
        return Image(stroke, area, scale, true, bmp)
    }

    private fun vector(stroke: Stroke): VectorStroke? {
        vectors[stroke.id]?.let { if (it.model === stroke) return it.geometry }
        val v = VectorStroke.of(stroke)
        if (vectors.size > MAX_VECTORS) vectors.clear()
        vectors[stroke.id] = Vector(stroke, v)
        return v
    }

    private fun same(a: Stroke, b: Stroke) = a === b || (a.brush == b.brush && a.points == b.points)

    private fun prepare(stroke: Stroke): StampStrokes.Prepared {
        prepared[stroke.id]?.let { if (same(it.stroke, stroke)) return it }
        val p = StampStrokes.prepare(stroke)
        prepared.put(stroke.id, p, memory.preparedBytes)
        return p
    }

    private fun drawStamp(canvas: Canvas, stroke: Stroke, pxPerUnit: Float, visible: Rect) {
        val p = prepare(stroke)
        if (p.dabs.size == 0) return
        val need = intersect(p.bounds, visible) ?: return
        val want = pxPerUnit * quality.dryScale
        val e = images[stroke.id]?.takeIf { same(it.model, stroke) }
        if (e != null && e.scale >= want * 0.999f && e.scale <= want * SQRT2 * 1.001f && (e.full || contains(e.area, need))) {
            blit(canvas, e)
            return
        }
        val target = bucket(want)
        val clip = clipFor(p.bounds, visible, target)
        if (e == null && syncLeftNs > 0) {
            val t0 = System.nanoTime()
            val made = render(p, target, clip)
            val ns = System.nanoTime() - t0
            syncLeftNs -= ns
            FrameStats.dryRender.add(ns / 1e6f)
            if (made != null) {
                put(stroke.id, made)
                blit(canvas, made)
            }
            return
        }
        if (e != null) blit(canvas, e)
        complete = false
        if (closed) return
        queue.request(RenderQueue.Job(stroke.id, target, memory.scratchBytes(p.bounds, clip, target)) {
            val made = render(p, target, clip) ?: return@Job null
            val done: () -> Unit = {
                val cur = images[stroke.id]
                if (cur == null || same(cur.model, p.stroke)) { put(stroke.id, made); requestRedraw() }
            }
            done
        })
    }

    /** Starts the waiting renders on the worker, as many as the queue allows; runs again as each one finishes. */
    private fun pump() {
        if (closed) return
        while (true) {
            val job = queue.next() ?: return
            worker.execute {
                val done = if (closed) null else runCatching { job.work() }.getOrNull()
                main.post {
                    queue.finished(job)
                    if (!closed) { done?.invoke(); pump() }
                }
            }
        }
    }

    private fun render(p: StampStrokes.Prepared, scale: Float, clip: Rect?): Image? {
        val px = StampStrokes.rasterize(p, scale, clip, maxImagePixels) ?: return null
        val full = clip == null || contains(px.pageRect, p.bounds)
        // A capped image has a lower scale than asked for: record the asked one, so it is not
        // rendered again on every frame.
        return Image(p.stroke, px.pageRect, scale, full, PremulBitmaps.create(px.argb, px.width, px.height))
    }

    private fun put(id: String, e: Image) {
        images.put(id, e, memory.imageBytes)
    }

    private fun blit(canvas: Canvas, e: Image) {
        canvas.drawBitmap(e.bitmap, null, RectF(e.area.left, e.area.top, e.area.right, e.area.bottom), paint)
    }

    /** Whole strokes while they are small; larger ones only near the view. */
    private fun clipFor(b: Rect, visible: Rect, scale: Float): Rect? {
        if (b.width * b.height * scale * scale <= fullMaxPixels) return null
        val mx = visible.width * 0.25f
        val my = visible.height * 0.25f
        return Rect(visible.left - mx, visible.top - my, visible.right + mx, visible.bottom + my)
    }

    /** Called at the end of every frame: starts the renders this frame asked for. (The byte caps are enforced when something is added.) */
    fun endFrame() = pump()

    /** Frees images and placed dabs, oldest first, down to what [level] allows. */
    fun trim(level: StampMemory.Pressure) {
        images.trimTo(memory.imageBytesAfter(level))
        prepared.trimTo(memory.preparedBytesAfter(level))
        if (level == StampMemory.Pressure.Critical) { vectors.clear(); inkAreas.clear() }
    }

    fun close() {
        closed = true
        worker.shutdownNow()
        images.clear()
        vectors.clear()
        inkAreas.clear()
        prepared.clear()
        unregister()
    }

    private val unregister = app.anotelly.core.ui.MemoryTrim.register(app.anotelly.core.ui.MemoryTrim.Layer.StampImages) { trim(it) }

    companion object {
        /**
         * The system's memory notice ([android.content.ComponentCallbacks2] levels) as a pressure: 10 low and
         * 20 screen hidden are moderate, 15 critical and 40 or more (cached in the background) critical.
         */
        fun pressureOf(androidLevel: Int): StampMemory.Pressure = when (androidLevel) {
            android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL -> StampMemory.Pressure.Critical
            android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW, android.content.ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN -> StampMemory.Pressure.Moderate
            else -> if (androidLevel >= android.content.ComponentCallbacks2.TRIM_MEMORY_BACKGROUND) StampMemory.Pressure.Critical else StampMemory.Pressure.None
        }

        private const val SQRT2 = 1.4142135f
        const val SYNC_BUDGET_NS = 12_000_000L
        const val FULL_MAX_PIXELS = 2_000_000f
        const val MAX_VECTORS = 4000

        /** [s] rounded up to the next power of √2. */
        fun bucket(s: Float): Float {
            if (s <= 0f) return s
            val k = ceil(2.0 * ln(s.toDouble()) / ln(2.0) - 1e-6)
            return 2.0.pow(k / 2.0).toFloat()
        }

        fun intersect(a: Rect, b: Rect): Rect? {
            val r = Rect(max(a.left, b.left), max(a.top, b.top), min(a.right, b.right), min(a.bottom, b.bottom))
            return r.takeIf { it.right > it.left && it.bottom > it.top }
        }

        fun contains(outer: Rect, inner: Rect) =
            outer.left <= inner.left + 1e-3f && outer.top <= inner.top + 1e-3f && outer.right >= inner.right - 1e-3f && outer.bottom >= inner.bottom - 1e-3f
    }
}
