package app.anotelly.windows.canvas

import app.anotelly.core.ink.stamp.DabBuffer
import app.anotelly.core.ink.stamp.ByteLru
import app.anotelly.core.ink.stamp.DabRaster
import app.anotelly.core.ink.stamp.RenderQueue
import app.anotelly.core.ink.stamp.StampMemory
import app.anotelly.core.ink.stamp.StampStrokes
import app.anotelly.core.ink.stamp.StampStyle
import app.anotelly.core.model.Rect
import app.anotelly.core.model.Stroke
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.FilterMipmap
import org.jetbrains.skia.FilterMode
import org.jetbrains.skia.Image
import org.jetbrains.skia.ImageInfo
import org.jetbrains.skia.MipmapMode
import org.jetbrains.skia.Paint
import org.jetbrains.skia.SamplingMode
import org.jetbrains.skia.Surface
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import javax.swing.SwingUtilities
import kotlin.math.ceil
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sqrt
import androidx.compose.ui.graphics.nativeCanvas
import org.jetbrains.skia.Canvas as SkCanvas
import org.jetbrains.skia.Rect as SkRect

/** Premultiplied ARGB ints (core-ink's stamp output) as Skia images. */
object SkiaPixels {
    private val info = { w: Int, h: Int -> ImageInfo(w, h, ColorType.BGRA_8888, ColorAlphaType.PREMUL) }

    /** Little-endian ARGB ints are B, G, R, A bytes in memory: BGRA_8888. */
    fun bytes(argb: IntArray, n: Int = argb.size): ByteArray {
        val b = ByteBuffer.allocate(n * 4).order(ByteOrder.LITTLE_ENDIAN)
        b.asIntBuffer().put(argb, 0, n)
        return b.array()
    }

    fun image(p: StampStrokes.Pixels): Image = image(p.argb, p.width, p.height)

    fun image(argb: IntArray, w: Int, h: Int): Image = Image.makeRaster(info(w, h), bytes(argb, w * h), w * 4)

    /** Smooth when scaled down (stale images while zooming) or up a little. */
    val sampling: SamplingMode = FilterMipmap(FilterMode.LINEAR, MipmapMode.NONE)
    val paint = Paint()
}

/** Stamp-cache budgets for this process's heap limit (the same figures the tablet gets from the same limit). */
val runtimeStampMemory = StampMemory(Runtime.getRuntime().maxMemory())

/** Per-frame cost of the stamp layers, for the debug overlay and docs/latency.md. */
internal object StampStats {
    /** ms spent placing, rasterising and uploading new live dabs, per frame with any. */
    val liveFrameMs = app.anotelly.windows.debug.DebugStats.Ring(2000)
    /** New live dabs per frame. */
    val liveDabs = app.anotelly.windows.debug.DebugStats.Ring(2000)
    /** ms spent rendering dry stamp strokes on the UI thread in a frame (cache misses). */
    val drySyncMs = app.anotelly.windows.debug.DebugStats.Ring(2000)
    /** ms between frames drawn while a stroke is in progress (5.55 = 180 Hz). */
    val frameIntervalMs = app.anotelly.windows.debug.DebugStats.Ring(2000)
    @Volatile var asyncRenders = 0
    fun reset() { liveFrameMs.clear(); liveDabs.clear(); drySyncMs.clear(); frameIntervalMs.clear(); asyncRenders = 0 }
}

/**
 * Images of finished (dry) stamp strokes, made by core-ink's shared rasteriser.
 *
 * Each stroke has at most one image, for the part of it near the view, at the zoom rounded up
 * to the next √2 step ([bucket]), so it is drawn scaled down by at most √2. When the zoom or the
 * view moves on, the old image is drawn scaled while a new one is made on background threads.
 * A stroke with no image yet is drawn at once while this frame's budget lasts, otherwise
 * shortly after. Swing thread only, except the render jobs.
 *
 * Memory is capped in bytes by [memory] (images, placed dabs, scratch space of one render), oldest
 * use first, as soon as something is added. [trim] frees more when the heap runs short.
 */
class StampCache(
    /** Render every stroke without an up-to-date image at once (small previews), never in the background. */
    private val syncOnly: Boolean = false,
    private val memory: StampMemory = runtimeStampMemory,
    private val requestRedraw: () -> Unit,
) {
    private class Entry(
        var stroke: Stroke,
        /** Page area the image covers. */
        val pageRect: Rect,
        val scale: Float,
        /** The image holds the whole stroke. */
        val full: Boolean,
        val image: Image,
    ) {
        val bytes: Long get() = StampMemory.bytesOfPixels(image.width, image.height)
    }

    private val entries = ByteLru<Entry>({ it.bytes }, { it.image.close() })
    private val prepared = ByteLru<StampStrokes.Prepared>({ StampMemory.bytesOf(it) })
    private val maxImagePixels = memory.maxImagePixels
    private val queue = RenderQueue(maxRunning = RENDER_THREADS, scratchBudgetBytes = memory.scratchBudgetBytes)
    private val fullMaxPx = minOf(FULL_MAX_PX, maxImagePixels.toFloat())
    private var syncLeftNs = 0L
    @Volatile private var closed = false
    private val unregister = app.anotelly.core.ui.MemoryTrim.register(app.anotelly.core.ui.MemoryTrim.Layer.StampImages) { trim(it) }

    /** Call once per frame before drawing. */
    fun beginFrame() {
        syncLeftNs = SYNC_BUDGET_NS
        queue.newFrame()
    }

    /** Bytes of stroke images and placed dabs held now (for tests and the diagnostics panel). */
    val heldBytes: Long get() = entries.bytes + prepared.bytes

    /** The placed dabs of [stroke] (cached; they do not depend on the zoom). */
    fun prepared(stroke: Stroke): StampStrokes.Prepared {
        prepared[stroke.id]?.let { if (it.stroke === stroke || (it.stroke.brush == stroke.brush && it.stroke.points == stroke.points)) return it }
        val p = StampStrokes.prepare(stroke)
        prepared.put(stroke.id, p, memory.preparedBytes)
        return p
    }

    private fun same(e: Entry, s: Stroke): Boolean {
        if (e.stroke === s) return true
        if (e.stroke.brush == s.brush && e.stroke.points == s.points) { e.stroke = s; return true }
        return false
    }

    /**
     * The live layer's finished pixels for [stroke] ([scale] px per page unit), so pen-up needs no
     * new render and nothing flickers. Used only while the stored stroke is the same.
     */
    fun handOff(stroke: Stroke, px: StampStrokes.Pixels) {
        if (closed) return
        val p = prepared(stroke)
        val r = px.pageRect
        val full = r.left <= p.bounds.left && r.top <= p.bounds.top && r.right >= p.bounds.right && r.bottom >= p.bounds.bottom
        put(stroke.id, Entry(stroke, r, px.scale, full, SkiaPixels.image(px)))
    }

    private fun put(id: String, e: Entry) {
        entries.put(id, e, memory.imageBytes)
    }

    /**
     * Draws [stroke] on [canvas], whose current transform maps page units to pixels at [scale]
     * px per page unit. [visible] is the part of the page on screen, in page units.
     */
    internal fun draw(canvas: SkCanvas, stroke: Stroke, scale: Float, visible: Rect): Boolean =
        drawOrPrepare(canvas, stroke, scale, visible)

    /** Resolve/request the same pixels without allocating a page bitmap for unfinished stamp ink. */
    internal fun prepareForPicture(stroke: Stroke, scale: Float, whole: Rect): Boolean =
        drawOrPrepare(null, stroke, scale, whole)

    private fun drawOrPrepare(canvas: SkCanvas?, stroke: Stroke, scale: Float, visible: Rect): Boolean {
        val p = prepared(stroke)
        if (p.dabs.size == 0) return true
        val b = p.bounds
        val need = intersect(b, visible) ?: return true
        val e = entries[stroke.id]?.takeIf { same(it, stroke) }
        val target = bucket(scale)
        fun current(entry: Entry): Boolean = entry.scale >= scale * 0.999f && entry.scale <= scale * SQRT2 * 1.001f &&
            (entry.full || contains(entry.pageRect, need))
        if (e != null && current(e)) {
            if (canvas != null) blit(canvas, e)
            return true
        }
        val clip = clipFor(b, visible, target)
        if ((e == null && syncLeftNs > 0) || syncOnly) {
            val t0 = System.nanoTime()
            val px = StampStrokes.rasterize(p, target, clip, maxImagePixels)
            val ms = (System.nanoTime() - t0)
            syncLeftNs -= ms
            StampStats.drySyncMs.add(ms / 1e6f)
            if (px != null) {
                val ne = Entry(stroke, px.pageRect, px.scale, clip == null || contains(px.pageRect, b), SkiaPixels.image(px))
                put(stroke.id, ne)
                if (canvas != null) blit(canvas, ne)
                return current(ne)
            }
            return false
        }
        if (canvas != null && e != null) blit(canvas, e)
        schedule(p, target, clip)
        return false
    }

    private fun blit(canvas: SkCanvas, e: Entry) {
        val r = e.pageRect
        canvas.drawImageRect(e.image, SkRect.makeWH(e.image.width.toFloat(), e.image.height.toFloat()), SkRect.makeLTRB(r.left, r.top, r.right, r.bottom), SkiaPixels.sampling, SkiaPixels.paint, true)
    }

    private fun schedule(p: StampStrokes.Prepared, scale: Float, clip: Rect?) {
        val id = p.stroke.id
        queue.request(RenderQueue.Job(id, scale, memory.scratchBytes(p.bounds, clip, scale)) {
            val px = StampStrokes.rasterize(p, scale, clip, maxImagePixels) ?: return@Job null
            val done: () -> Unit = {
                // Only if the stroke is still the one rendered.
                val cur = entries[id]
                if (cur == null || same(cur, p.stroke)) {
                    put(id, Entry(p.stroke, px.pageRect, px.scale, clip == null || contains(px.pageRect, p.bounds), SkiaPixels.image(px)))
                    requestRedraw()
                }
            }
            done
        })
    }

    /** Starts the waiting renders on the pool, as many as the queue allows; runs again as each one finishes. */
    private fun pump() {
        if (closed || syncOnly) return
        while (true) {
            val job = queue.next() ?: return
            StampStats.asyncRenders++
            pool.execute {
                val done = if (closed) null else runCatching { job.work() }.getOrNull()
                SwingUtilities.invokeLater {
                    queue.finished(job)
                    if (!closed) { done?.invoke(); pump() }
                }
            }
        }
    }

    /** Whole strokes up to [FULL_MAX_PX] pixels; larger ones only near the view. */
    private fun clipFor(b: Rect, visible: Rect, scale: Float): Rect? {
        if (b.width * b.height * scale * scale <= fullMaxPx) return null
        val mx = visible.width * 0.5f; val my = visible.height * 0.5f
        return Rect(visible.left - mx, visible.top - my, visible.right + mx, visible.bottom + my)
    }

    /** Called at the end of every frame: starts the renders this frame asked for. (The byte caps are enforced when something is added.) */
    fun endFrame() = pump()

    /** Frees images and placed dabs, oldest first, down to what [level] allows. */
    fun trim(level: StampMemory.Pressure) {
        entries.trimTo(memory.imageBytesAfter(level))
        prepared.trimTo(memory.preparedBytesAfter(level))
    }

    fun close() {
        closed = true
        unregister()
        entries.clear()
        prepared.clear()
    }

    companion object {
        private const val SQRT2 = 1.4142135f
        /** UI-thread time per frame for strokes that have no image yet. */
        const val SYNC_BUDGET_NS = 10_000_000L
        const val FULL_MAX_PX = 4_000_000f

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

        private val RENDER_THREADS = max(1, Runtime.getRuntime().availableProcessors() - 2)
        private val threads = AtomicInteger()
        private val pool: ExecutorService = Executors.newFixedThreadPool(RENDER_THREADS) { r ->
            Thread(r, "stamp-render-${threads.incrementAndGet()}").apply { isDaemon = true; priority = Thread.NORM_PRIORITY - 1 }
        }
    }
}

/**
 * The live (wet) stamp layer, as the spike's route A: a coverage buffer the size of the canvas
 * (core-ink [DabRaster]); each frame only the new dabs are stamped and only the changed
 * rectangle is copied into a raster surface, whose snapshot the GPU canvas draws.
 */
class StampLiveLayer {
    var raster: DabRaster? = null
        private set
    private var surface: Surface? = null
    private var snapshot: Image? = null
    private var scratch = ByteArray(0)

    /** Makes sure the layer is [w] × [h] px (cleared). */
    fun ensure(w: Int, h: Int) {
        val r = raster
        if (r != null && r.width == w && r.height == h) { clear(); return }
        release()
        if (w <= 0 || h <= 0) return
        raster = DabRaster(w, h)
        surface = Surface.makeRasterN32Premul(w, h)
    }

    fun stamp(dabs: DabBuffer, from: Int, to: Int, style: StampStyle, scale: Float, ox: Float, oy: Float) {
        raster?.stamp(dabs, from, to, style, scale, ox, oy)
    }

    /** Copies the changed rectangle into the surface in [argb] at [opacity]. */
    fun flush(argb: Int, opacity: Float) {
        val r = raster ?: return
        val s = surface ?: return
        if (!r.hasDirty()) return
        val l = r.dirtyL; val t = r.dirtyT; val w = r.dirtyR - l; val h = r.dirtyB - t
        val tmp = IntArray(w * h)
        r.writeArgb(tmp, w, 0, 0, l, t, l + w, t + h, argb, opacity)
        if (scratch.size < w * h * 4) scratch = ByteArray(w * h * 4)
        ByteBuffer.wrap(scratch).order(ByteOrder.LITTLE_ENDIAN).asIntBuffer().put(tmp)
        val bmp = Bitmap()
        val info = ImageInfo(w, h, ColorType.BGRA_8888, ColorAlphaType.PREMUL)
        bmp.allocPixels(info)
        bmp.installPixels(info, scratch, w * 4)
        s.writePixels(bmp, l, t)
        bmp.close()
        r.resetDirty()
        snapshot?.close(); snapshot = null
    }

    fun image(): Image? {
        val s = surface ?: return null
        return snapshot ?: s.makeImageSnapshot().also { snapshot = it }
    }

    /** The stroke's pixels (everything stamped since [clear]) at [scale], for the dry layer. */
    fun crop(argb: Int, opacity: Float, scale: Float, originX: Float, originY: Float): StampStrokes.Pixels? {
        val r = raster ?: return null
        if (!r.hasUsed()) return null
        val w = r.usedR - r.usedL; val h = r.usedB - r.usedT
        val out = IntArray(w * h)
        r.writeArgb(out, w, 0, 0, r.usedL, r.usedT, r.usedR, r.usedB, argb, opacity)
        // Pixel (px, py) of the layer shows page point (px / scale − originX / scale, …):
        // the page origin sits at layer pixel (originX, originY).
        val fx = r.usedL - originX; val fy = r.usedT - originY
        val left = kotlin.math.floor(fx).toInt(); val top = kotlin.math.floor(fy).toInt()
        return StampStrokes.Pixels(left, top, w, h, scale, out, fx - left, fy - top)
    }

    fun clear() {
        val r = raster ?: return
        r.clear()
        val s = surface ?: return
        if (r.hasDirty()) {
            s.canvas.save()
            s.canvas.clipRect(SkRect.makeLTRB(r.dirtyL.toFloat(), r.dirtyT.toFloat(), r.dirtyR.toFloat(), r.dirtyB.toFloat()))
            s.canvas.clear(0)
            s.canvas.restore()
            r.resetDirty()
        }
        snapshot?.close(); snapshot = null
    }

    fun release() {
        snapshot?.close(); snapshot = null
        surface?.close(); surface = null
        raster = null
    }
}

/**
 * Stamp strokes for the shared UI (lasso drag, card faces, pen preview), drawn with a
 * [StampCache] at the scale the canvas is drawn at.
 */
class WindowsStampPainter(private val cache: StampCache) : app.anotelly.core.ui.StampPainter {
    override fun draw(scope: androidx.compose.ui.graphics.drawscope.DrawScope, stroke: Stroke) {
        scope.drawContext.canvas.nativeCanvas.let { n -> cache.draw(n, stroke, deviceScale(n), EVERYWHERE) }
    }

    override fun drawTransformed(scope: androidx.compose.ui.graphics.drawscope.DrawScope, stroke: Stroke, t: app.anotelly.core.model.Affine) {
        val n = scope.drawContext.canvas.nativeCanvas
        n.save()
        n.concat(org.jetbrains.skia.Matrix33(t.a, t.c, t.tx, t.b, t.d, t.ty, 0f, 0f, 1f))
        cache.draw(n, stroke, deviceScale(n), EVERYWHERE)
        n.restore()
    }

    companion object {
        private val EVERYWHERE = Rect(-1e6f, -1e6f, 1e6f, 1e6f)

        /** Pixels per unit of the canvas's current transform. */
        fun deviceScale(c: SkCanvas): Float {
            val m = c.localToDeviceAsMatrix33.mat
            return sqrt(kotlin.math.abs(m[0] * m[4] - m[1] * m[3])).coerceAtLeast(0.01f)
        }
    }
}
