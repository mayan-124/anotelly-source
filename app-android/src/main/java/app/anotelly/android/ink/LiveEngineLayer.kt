package app.anotelly.android.ink

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BlendMode
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.PorterDuff
import android.graphics.Rect
import android.graphics.RectF
import android.os.Build
import android.view.SurfaceView
import androidx.annotation.RequiresApi
import androidx.graphics.lowlatency.CanvasFrontBufferedRenderer
import app.anotelly.core.ink.BrushQuality
import app.anotelly.core.ink.stamp.LiveStampStroke
import app.anotelly.core.ink.stamp.PixelRect
import app.anotelly.core.model.BrushIds
import app.anotelly.core.model.BrushSpec
import app.anotelly.core.model.Stroke
import app.anotelly.core.model.StrokePoints
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/** One pen sample in view pixels. [timeMs] counts from the stroke's first sample. */
class LiveSample(val x: Float, val y: Float, val pressure: Float, val tilt: Float, val azimuth: Float, val timeMs: Long)

/** Where the stroke being drawn sits on screen. */
class LivePage(val originX: Float, val originY: Float, val scale: Float, val width: Float, val height: Float)

/**
 * The live (wet) layer for engine brushes, on [CanvasFrontBufferedRenderer] (Android 10+).
 *
 * The UI thread keeps a bitmap of what should be on screen (`wet`): finished strokes the page has
 * not drawn yet (`done`) plus the stroke under the pen. Each event changes only a small rectangle
 * of it, which the render thread copies to the front buffer, replacing what was there.
 */
@RequiresApi(Build.VERSION_CODES.Q)
class LiveEngineLayer(context: Context) {
    val view: SurfaceView = SurfaceView(context).apply {
        setZOrderOnTop(true)
        holder.setFormat(PixelFormat.TRANSLUCENT)
    }

    /** Guards [wet] and [changed], which the render thread reads. */
    private val lock = Any()
    private var wet: Bitmap? = null
    private var done: Bitmap? = null
    private var changed: PixelRect? = null
    /** Buffer pixels per view pixel. */
    private var factor = 1f

    private class Active(val brush: BrushSpec, val page: LivePage, val pageClip: Rect) {
        var stamp: LiveStampStroke? = null
        /** Ink pens: x, y (page units), pressure, tilt, azimuth, time per sample. */
        val points = ArrayList<FloatArray>()
        var drawnPoints = 0
        /** Pixels the stroke has touched. */
        var used: PixelRect? = null
        /** Pixels showing a predicted tail, to be restored. */
        var tail: PixelRect? = null
    }

    private var active: Active? = null
    /** Strokes lifted but not yet drawn by the page. */
    var uncommitted = 0
        private set
    private var lastFrontNs = 0L

    private val replace = Paint().apply { blendMode = BlendMode.SRC }
    private val over = Paint(Paint.FILTER_BITMAP_FLAG)
    private val screenReplace = Paint(Paint.FILTER_BITMAP_FLAG).apply { blendMode = BlendMode.SRC }

    private val renderer: CanvasFrontBufferedRenderer<Unit>? = runCatching {
        CanvasFrontBufferedRenderer(view, object : CanvasFrontBufferedRenderer.Callback<Unit> {
            override fun onDrawFrontBufferedLayer(canvas: Canvas, bufferWidth: Int, bufferHeight: Int, param: Unit) = drawFront(canvas)

            override fun onDrawMultiBufferedLayer(canvas: Canvas, bufferWidth: Int, bufferHeight: Int, params: Collection<Unit>) {
                canvas.drawColor(Color.TRANSPARENT, PorterDuff.Mode.CLEAR)
                val copy = synchronized(lock) { wet?.copy(Bitmap.Config.ARGB_8888, false) } ?: return
                canvas.drawBitmap(copy, null, RectF(0f, 0f, copy.width / factor, copy.height / factor), over)
            }
        })
    }.onFailure { android.util.Log.w("AnotellyInk", "front-buffered drawing unavailable, using Jetpack Ink", it) }.getOrNull()

    /** A new stroke can be drawn here now (otherwise Jetpack Ink draws it). */
    val isReady: Boolean get() = renderer?.isValid() == true && view.width > 0 && view.height > 0 && active == null

    val isDrawing: Boolean get() = active != null

    fun begin(brush: BrushSpec, page: LivePage, quality: BrushQuality): Boolean {
        if (!isReady) return false
        val isStamp = BrushIds.isStamp(brush.brushId)
        val f = if (isStamp) quality.liveStampScale else quality.liveInkScale
        val w = ceil(view.width * f).toInt()
        val h = ceil(view.height * f).toInt()
        val cur = wet
        if (cur == null || cur.width != w || cur.height != h || f != factor) {
            synchronized(lock) {
                wet = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                done = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                factor = f
                changed = null
            }
            renderer?.clear()
        }
        val clip = Rect(
            floor(page.originX * f).toInt(), floor(page.originY * f).toInt(),
            ceil((page.originX + page.width * page.scale) * f).toInt(), ceil((page.originY + page.height * page.scale) * f).toInt(),
        )
        val a = Active(brush, page, clip)
        if (isStamp) a.stamp = LiveStampStroke(brush, w, h, page.scale * f, -page.originX / page.scale, -page.originY / page.scale)
        active = a
        lastFrontNs = 0L
        return true
    }

    /** Adds the samples of one input event and shows them, with [predicted] ones as a throw-away tail. */
    fun add(samples: List<LiveSample>, predicted: List<LiveSample> = emptyList()) {
        val a = active ?: return
        val t0 = System.nanoTime()
        val page = a.page
        for (s in samples) {
            val x = (s.x - page.originX) / page.scale
            val y = (s.y - page.originY) / page.scale
            val stamp = a.stamp
            if (stamp != null) stamp.add(x, y, s.pressure, s.tilt, s.azimuth, s.timeMs)
            else a.points += floatArrayOf(x, y, s.pressure, s.tilt, s.azimuth, s.timeMs.toFloat())
        }
        val tail = predicted.map {
            floatArrayOf((it.x - page.originX) / page.scale, (it.y - page.originY) / page.scale, it.pressure, it.tilt, it.azimuth, it.timeMs.toFloat())
        }
        update(a, tail, live = true)
        FrameStats.liveRaster.add((System.nanoTime() - t0) / 1e6f)
    }

    /** Repaints what changed in `wet` and asks the render thread to show it. */
    private fun update(a: Active, tail: List<FloatArray>, live: Boolean) {
        val bmp = wet ?: return
        val stamp = a.stamp
        var dirty: PixelRect? = null
        var tailPixels: Pair<PixelRect, IntArray>? = null
        var vector: VectorStroke? = null
        var tailRect: PixelRect? = null
        if (stamp != null) {
            dirty = stamp.stampNew()
            a.used = dirty?.union(a.used) ?: a.used
            tailPixels = stamp.tail(tail)
            tailRect = tailPixels?.first
        } else {
            val all = if (tail.isEmpty()) a.points else a.points + tail
            if (all.isEmpty()) return
            vector = VectorStroke.of(stroke(a.brush, all), live)
            val from = redrawFrom(a)
            dirty = bounds(a, all, if (live) from else 0)
            a.used = bounds(a, a.points, from)?.union(a.used) ?: a.used
            if (tail.isNotEmpty()) tailRect = bounds(a, all, max(0, a.points.size - 1))
            a.drawnPoints = a.points.size
        }
        var area = dirty
        for (r in listOf(a.tail, tailRect, if (!live) a.used else null)) if (r != null) area = r.union(area)
        a.tail = tailRect
        val rect = area?.clipTo(bmp.width, bmp.height)?.takeUnless { it.isEmpty } ?: return

        synchronized(lock) {
            val c = Canvas(bmp)
            val r = Rect(rect.l, rect.t, rect.r, rect.b)
            c.clipRect(r)
            done?.let { c.drawBitmap(it, r, r, replace) }
            c.clipRect(a.pageClip)
            if (stamp != null) {
                val px = IntArray(rect.width * rect.height)
                stamp.pixels(rect, px)
                c.drawBitmap(PremulBitmaps.create(px, rect.width, rect.height), rect.l.toFloat(), rect.t.toFloat(), over)
                tailPixels?.let { (t, p) -> c.drawBitmap(PremulBitmaps.create(p, t.width, t.height), t.l.toFloat(), t.t.toFloat(), over) }
            } else if (vector != null) {
                c.translate(a.page.originX * factor, a.page.originY * factor)
                c.scale(a.page.scale * factor, a.page.scale * factor)
                vector.draw(c, a.page.scale * factor)
            }
            changed = rect.union(changed)
        }
        renderer?.renderFrontBufferedLayer(Unit)
    }

    private fun stroke(brush: BrushSpec, points: List<FloatArray>): Stroke {
        val b = StrokePoints.Builder(points.size)
        for (p in points) b.add(p[0], p[1], p[2], p[3], p[4], p[5].toInt())
        return Stroke("live", brush, b.build())
    }

    /**
     * The first point whose look new samples can still change: an ink pen's speed, taper and
     * pooling reach back a little way. A short stroke changes all along.
     */
    private fun redrawFrom(a: Active): Int {
        val reach = a.brush.baseWidth * 8f
        var i = a.drawnPoints - 1
        var back = 0f
        var n = 0
        while (i > 0 && (back < reach || n < 40)) {
            val dx = a.points[i][0] - a.points[i - 1][0]
            val dy = a.points[i][1] - a.points[i - 1][1]
            back += sqrt(dx * dx + dy * dy)
            i--
            n++
        }
        return max(i, 0)
    }

    private fun bounds(a: Active, points: List<FloatArray>, from: Int): PixelRect? {
        if (points.isEmpty()) return null
        var l = Float.MAX_VALUE; var t = Float.MAX_VALUE; var r = -Float.MAX_VALUE; var b = -Float.MAX_VALUE
        for (i in min(from, points.size - 1) until points.size) {
            l = min(l, points[i][0]); r = max(r, points[i][0]); t = min(t, points[i][1]); b = max(b, points[i][1])
        }
        // Widest the outline can be: pooling, slow swell and tilt widen beyond the base width.
        val pad = a.brush.baseWidth * 2f
        val s = a.page.scale
        return PixelRect(
            floor((a.page.originX + (l - pad) * s) * factor).toInt() - 2, floor((a.page.originY + (t - pad) * s) * factor).toInt() - 2,
            ceil((a.page.originX + (r + pad) * s) * factor).toInt() + 2, ceil((a.page.originY + (b + pad) * s) * factor).toInt() + 2,
        )
    }

    /** The pen lifted: shows the finished stroke and keeps it until [committed]. */
    fun end() {
        val a = active ?: return
        update(a, emptyList(), live = false)
        keep(a)
        active = null
        uncommitted++
    }

    private fun keep(a: Active) {
        val w = wet ?: return
        val d = done ?: return
        val rect = a.used?.clipTo(w.width, w.height)?.takeUnless { it.isEmpty } ?: return
        val r = Rect(rect.l, rect.t, rect.r, rect.b)
        Canvas(d).drawBitmap(w, r, r, replace)
    }

    /** The stroke under the pen was cancelled (palm, gesture): take it off the screen. */
    fun cancel() {
        val a = active ?: return
        active = null
        val bmp = wet ?: return
        var area = a.used
        a.tail?.let { area = it.union(area) }
        val rect = area?.clipTo(bmp.width, bmp.height)?.takeUnless { it.isEmpty } ?: return
        synchronized(lock) {
            val r = Rect(rect.l, rect.t, rect.r, rect.b)
            done?.let { Canvas(bmp).drawBitmap(it, r, r, replace) }
            changed = rect.union(changed)
        }
        renderer?.renderFrontBufferedLayer(Unit)
    }

    /** The page has [count] of the lifted strokes: once it has them all, empty this layer. */
    fun committed(count: Int) {
        uncommitted = max(0, uncommitted - count)
        if (uncommitted > 0) return
        // Two frames later, so the page's own drawing of the stroke is on screen first.
        view.postOnAnimation { view.postOnAnimation { clearIfIdle() } }
    }

    private fun clearIfIdle() {
        if (active != null || uncommitted > 0) return
        synchronized(lock) {
            wet?.eraseColor(Color.TRANSPARENT)
            done?.eraseColor(Color.TRANSPARENT)
            changed = null
        }
        renderer?.takeIf { it.isValid() }?.clear()
    }

    /** Render thread. */
    private fun drawFront(canvas: Canvas) {
        val t0 = System.nanoTime()
        var rect: PixelRect? = null
        var f = 1f
        val patch = synchronized(lock) {
            val r = changed
            val bmp = wet
            changed = null
            if (r == null || bmp == null) null else {
                rect = r
                f = factor
                Bitmap.createBitmap(bmp, r.l, r.t, r.width, r.height)
            }
        } ?: return
        val r = rect ?: return
        canvas.drawBitmap(patch, null, RectF(r.l / f, r.t / f, r.r / f, r.b / f), screenReplace)
        val now = System.nanoTime()
        FrameStats.frontDraw.add((now - t0) / 1e6f)
        if (lastFrontNs != 0L && now - lastFrontNs < 100_000_000L) FrameStats.interval.add((now - lastFrontNs) / 1e6f)
        lastFrontNs = now
    }

    @SuppressLint("NewApi")
    fun release() {
        active = null
        renderer?.release(true)
    }
}
