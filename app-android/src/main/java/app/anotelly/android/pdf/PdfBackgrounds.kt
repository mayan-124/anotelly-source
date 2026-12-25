package app.anotelly.android.pdf

import app.anotelly.core.ui.FailedRenders
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.pdf.PdfRenderer
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.util.LruCache
import java.io.File
import java.util.concurrent.Executors
import kotlin.math.ceil
import kotlin.math.ln
import kotlin.math.pow

/**
 * Renders PDF pages to bitmaps on one background thread (PdfRenderer is not thread-safe) and
 * caches them. The UI asks for a page at a pixel width; it gets the best cached bitmap now
 * (possibly lower resolution) and [onRendered] is called on the main thread when a sharper
 * one is ready. Widths are rounded up to steps of 1.5x so zooming does not re-render every frame.
 */
class PdfBackgrounds(file: File, private val onRendered: () -> Unit) {
    private val executor = Executors.newSingleThreadExecutor { r -> Thread(r, "anotelly-pdf").apply { priority = Thread.NORM_PRIORITY - 1 } }
    private val main = Handler(Looper.getMainLooper())
    private val fd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
    private val renderer = try {
        PdfRenderer(fd)
    } catch (failure: Throwable) {
        runCatching { fd.close() }.exceptionOrNull()?.let(failure::addSuppressed)
        throw failure
    }
    private val pending = HashSet<Long>()
    private val failed = FailedRenders()
    /** Pages too large to be drawn as wide as asked, with the width they get instead. */
    private val widest = java.util.concurrent.ConcurrentHashMap<Int, Int>()
    @Volatile private var closed = false

    private val cache = object : LruCache<Int, Bitmap>(CACHE_BYTES) {
        override fun sizeOf(key: Int, value: Bitmap) = value.byteCount
    }

    // Small renders for the Pages grid, kept apart: scaling a canvas-sized bitmap down that far breaks up the text.
    private val thumbnails = object : LruCache<Int, Bitmap>(THUMBNAIL_CACHE_BYTES) {
        override fun sizeOf(key: Int, value: Bitmap) = value.byteCount
    }

    val pageCount: Int get() = renderer.pageCount

    /** Best available bitmap for [pageIndex]; requests a sharper one if it is below [widthPx]. */
    fun bitmap(pageIndex: Int, widthPx: Float): Bitmap? {
        if (closed || pageIndex !in 0 until renderer.pageCount) return null
        val wanted = minOf(bucket(widthPx), widest[pageIndex] ?: MAX_WIDTH)
        val have = synchronized(cache) { cache.get(pageIndex) }
        if (have == null || have.width < wanted) request(pageIndex, wanted, cache)
        return have
    }

    /** A small bitmap of [pageIndex] for previews, rendered at about [widthPx] rather than scaled from [bitmap]'s. */
    fun thumbnail(pageIndex: Int, widthPx: Float): Bitmap? {
        if (closed || pageIndex !in 0 until renderer.pageCount) return null
        val wanted = bucket(widthPx)
        val have = synchronized(thumbnails) { thumbnails.get(pageIndex) }
        if (have == null || have.width < wanted) request(pageIndex, wanted, thumbnails)
        return have
    }

    private fun bucket(widthPx: Float): Int {
        val w = widthPx.coerceIn(256f, MAX_WIDTH.toFloat())
        val step = ceil(ln(w / 256f) / ln(1.5f)).toInt()
        return (256f * 1.5f.pow(step)).toInt().coerceAtMost(MAX_WIDTH)
    }

    private fun request(pageIndex: Int, width: Int, into: LruCache<Int, Bitmap>) {
        if (failed.hasFailed(pageIndex, width)) return
        // Negative for thumbnails, so one never stands in for a canvas render of the same width.
        val key = (pageIndex.toLong() shl 32) or width.toLong() or (if (into === thumbnails) Long.MIN_VALUE else 0L)
        synchronized(pending) { if (!pending.add(key)) return }
        executor.execute {
            try {
                if (closed) return@execute
                val bmp = renderer.openPage(pageIndex).use { page ->
                    // Several pages on screen must fit the cache together: one that pushes the next out is drawn again for ever.
                    var w = width
                    if (into === cache) {
                        val most = kotlin.math.sqrt(MAX_PIXELS.toDouble() * page.width / page.height).toInt().coerceAtLeast(1)
                        if (most < w) { w = most; widest[pageIndex] = most }
                    }
                    val height = (w.toFloat() * page.height / page.width).toInt().coerceAtLeast(1)
                    val b = Bitmap.createBitmap(w, height, Bitmap.Config.ARGB_8888)
                    b.eraseColor(Color.WHITE)
                    val m = Matrix().apply { setScale(w.toFloat() / page.width, height.toFloat() / page.height) }
                    page.render(b, null, m, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    b
                }
                synchronized(into) {
                    val old = into.get(pageIndex)
                    if (old == null || old.width < bmp.width) into.put(pageIndex, bmp)
                }
                main.post { if (!closed) onRendered() }
            } catch (_: Throwable) {
                // A page that fails to render stays blank (the ink on it is unaffected) and is not asked for again at this width.
                failed.record(pageIndex, width)
            } finally {
                synchronized(pending) { pending.remove(key) }
            }
        }
    }

    /** Renders one page synchronously (for export). Call off the UI thread. */
    fun renderBlocking(pageIndex: Int, width: Int): Bitmap? = try {
        executor.submit<Bitmap> {
            renderer.openPage(pageIndex).use { page ->
                val height = (width.toFloat() * page.height / page.width).toInt().coerceAtLeast(1)
                val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
                try {
                    bitmap.eraseColor(Color.WHITE)
                    val m = Matrix().apply { setScale(width.toFloat() / page.width, height.toFloat() / page.height) }
                    page.render(bitmap, null, m, PdfRenderer.Page.RENDER_MODE_FOR_PRINT)
                    bitmap
                } catch (failure: Throwable) {
                    bitmap.recycle()
                    throw failure
                }
            }
        }.get()
    } catch (_: Exception) {
        null
    }

    private val unregister = app.anotelly.core.ui.MemoryTrim.register(app.anotelly.core.ui.MemoryTrim.Layer.PdfPages) { synchronized(cache) { cache.evictAll() }; synchronized(thumbnails) { thumbnails.evictAll() } }

    fun close() {
        closed = true; unregister()
        executor.execute {
            runCatching { renderer.close() }
            runCatching { fd.close() }
            synchronized(cache) { cache.evictAll() }
            synchronized(thumbnails) { thumbnails.evictAll() }
        }
        executor.shutdown()
    }

    companion object {
        private const val CACHE_BYTES = 96 * 1024 * 1024
        private const val THUMBNAIL_CACHE_BYTES = 16 * 1024 * 1024
        private const val MAX_WIDTH = 3072
        /** A third of the cache, at 4 bytes a dot. */
        private const val MAX_PIXELS = CACHE_BYTES / 12
    }
}
