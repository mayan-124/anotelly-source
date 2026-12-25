package app.anotelly.windows.pdf

import app.anotelly.core.ui.FailedRenders
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import app.anotelly.windows.canvas.PageBackgrounds
import org.apache.pdfbox.pdmodel.PDDocument
import org.apache.pdfbox.rendering.PDFRenderer
import java.io.File
import java.util.concurrent.Executors
import javax.swing.SwingUtilities
import kotlin.math.ceil
import kotlin.math.ln
import kotlin.math.pow

/**
 * Renders PDF pages on one background thread (PDFBox documents are not thread-safe) and caches
 * them, like Android's PdfBackgrounds. The canvas asks for a page at a pixel width; it gets the
 * best cached image now (maybe lower resolution) and [onRendered] runs on the Swing thread when a
 * sharper one is ready. Widths are rounded up to steps of 1.5x, so zooming does not re-render
 * every frame. The cache holds up to [CACHE_BYTES] of images.
 */
class PdfBackgrounds(file: File, private val onRendered: () -> Unit) : PageBackgrounds {
    private val executor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "anotelly-pdf").apply { isDaemon = true; priority = Thread.NORM_PRIORITY - 1 }
    }
    private val doc: PDDocument = PdfFiles.open(file)
    private val renderer = PDFRenderer(doc).apply { isSubsamplingAllowed = false }
    val pageCount: Int = doc.numberOfPages
    private val pending = HashSet<Long>()
    private val failed = FailedRenders()
    /** Pages too long to be drawn as wide as asked, with the width they get instead. */
    private val widest = java.util.concurrent.ConcurrentHashMap<Int, Int>()
    @Volatile private var closed = false

    private class Entry(val image: ImageBitmap, val bytes: Long)
    private val cache = object : LinkedHashMap<Int, Entry>(16, 0.75f, true) {}
    private var cacheBytes = 0L
    private val unregister = app.anotelly.core.ui.MemoryTrim.register(app.anotelly.core.ui.MemoryTrim.Layer.PdfPages) { synchronized(cache) { cache.clear(); cacheBytes = 0 } }

    override fun image(pdfPageIndex: Int, widthPx: Float): ImageBitmap? {
        if (closed || pdfPageIndex !in 0 until pageCount) return null
        val wanted = minOf(bucket(widthPx), widest[pdfPageIndex] ?: MAX_WIDTH)
        val have = synchronized(cache) { cache[pdfPageIndex] }
        if (have == null || have.image.width < wanted) request(pdfPageIndex, wanted)
        return have?.image
    }

    private fun bucket(widthPx: Float): Int {
        val w = widthPx.coerceIn(256f, MAX_WIDTH.toFloat())
        val step = ceil(ln(w / 256f) / ln(1.5f)).toInt()
        return (256f * 1.5f.pow(step)).toInt().coerceAtMost(MAX_WIDTH)
    }

    private fun request(index: Int, width: Int) {
        if (failed.hasFailed(index, width)) return
        val key = (index.toLong() shl 32) or width.toLong()
        synchronized(pending) { if (!pending.add(key)) return }
        executor.execute {
            try {
                if (closed) return@execute
                // Several pages on screen must fit the cache together: one that pushes the next out is drawn again for ever.
                val size = PdfFiles.size(doc.getPage(index))
                val most = kotlin.math.sqrt(MAX_PIXELS * size.width.toDouble() / size.height).toInt().coerceAtLeast(1)
                if (most < width) widest[index] = most
                val img = PdfFiles.render(doc, renderer, index, minOf(width, most))
                val bitmap = img.toComposeImageBitmap()
                val bytes = img.width.toLong() * img.height * 4
                synchronized(cache) {
                    val old = cache[index]
                    if (old == null || old.image.width < bitmap.width) {
                        old?.let { cacheBytes -= it.bytes }
                        cache[index] = Entry(bitmap, bytes)
                        cacheBytes += bytes
                        val it = cache.entries.iterator()
                        while (cacheBytes > CACHE_BYTES && it.hasNext()) {
                            val e = it.next()
                            if (e.key == index) continue
                            cacheBytes -= e.value.bytes
                            it.remove()
                        }
                    }
                }
                SwingUtilities.invokeLater { if (!closed) onRendered() }
            } catch (_: Throwable) {
                // A page that fails to render stays blank (the ink on it is unaffected) and is not asked for again at this width.
                failed.record(index, width)
            } finally {
                synchronized(pending) { pending.remove(key) }
            }
        }
    }

    override fun close() {
        closed = true; unregister()
        executor.execute {
            runCatching { doc.close() }
            synchronized(cache) { cache.clear(); cacheBytes = 0 }
        }
        executor.shutdown()
    }

    companion object {
        private const val CACHE_BYTES = 160L * 1024 * 1024
        private const val MAX_WIDTH = 3600
        /** A third of the cache, at 4 bytes a dot. */
        private const val MAX_PIXELS = CACHE_BYTES / 12
    }
}
