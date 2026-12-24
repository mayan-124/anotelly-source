package app.anotelly.core.ink.stamp

import app.anotelly.core.model.BrushSpec
import app.anotelly.core.model.Quantization
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/** A pixel rectangle; [r] and [b] are exclusive. */
data class PixelRect(val l: Int, val t: Int, val r: Int, val b: Int) {
    val width: Int get() = r - l
    val height: Int get() = b - t
    val isEmpty: Boolean get() = r <= l || b <= t

    fun union(o: PixelRect?): PixelRect = if (o == null || o.isEmpty) this else if (isEmpty) o else PixelRect(min(l, o.l), min(t, o.t), max(r, o.r), max(b, o.b))

    fun clipTo(w: Int, h: Int): PixelRect = PixelRect(max(l, 0), max(t, 0), min(r, w), min(b, h))
}

/**
 * A stamp stroke while the pen is down: samples go in one at a time, only the new dabs are
 * stamped, and the caller copies the changed pixels to the screen.
 *
 * The emitter is fed the samples quantised as the note format stores them, so the live dabs are
 * the dabs the saved stroke is drawn with.
 *
 * The buffer is [width] × [height] pixels at [scale] px per page unit; pixel (0, 0) shows page
 * point ([originX], [originY]).
 */
class LiveStampStroke(
    brush: BrushSpec,
    val width: Int,
    val height: Int,
    val scale: Float,
    val originX: Float,
    val originY: Float,
) {
    private val preset = StampStrokes.preset(brush)
    private val emitter = StampStrokes.emitter(brush, brush.stamp?.seed ?: 0L, preset)
    private val style = StampStyle(preset)
    private val raster = DabRaster(width, height)
    val argb: Int = brush.colorArgb
    val opacity: Float = preset.opacity
    private var drawn = 0

    val dabCount: Int get() = emitter.dabs.size

    /** One sample in page units; [timeMs] counts from the stroke's first sample. */
    fun add(x: Float, y: Float, pressure: Float, tilt: Float, azimuth: Float, timeMs: Long) {
        emitter.add(
            q(x, Quantization.POSITION), q(y, Quantization.POSITION), q(pressure.coerceIn(0f, 1f), Quantization.PRESSURE),
            q(tilt, Quantization.ANGLE), q(azimuth, Quantization.ANGLE), timeMs,
        )
    }

    /** Stamps the dabs added since the last call; returns the changed pixels, or null if none. */
    fun stampNew(): PixelRect? {
        val d = emitter.dabs
        if (d.size <= drawn) return null
        raster.resetDirty()
        raster.stamp(d, drawn, d.size, style, scale, originX, originY)
        drawn = d.size
        if (!raster.hasDirty()) return null
        return PixelRect(raster.dirtyL, raster.dirtyT, raster.dirtyR, raster.dirtyB)
    }

    /** Premultiplied ARGB of [rect] (which must lie inside the buffer), row stride [PixelRect.width]. */
    fun pixels(rect: PixelRect, out: IntArray) {
        raster.writeArgb(out, rect.width, 0, 0, rect.l, rect.t, rect.r, rect.b, argb, opacity)
    }

    /**
     * Dabs for a predicted tail ([samples]: x, y, pressure, tilt, azimuth, timeMs per sample),
     * rendered on their own from a throw-away copy of the emitter: they never enter the stroke.
     * Returns the pixels and where they go, or null.
     */
    fun tail(samples: List<FloatArray>): Pair<PixelRect, IntArray>? {
        if (samples.isEmpty()) return null
        val c = emitter.copy()
        for (s in samples) c.add(s[0], s[1], s[2], s[3], s[4], s[5].toLong())
        val d = c.dabs
        if (d.size == 0) return null
        val b = StampStrokes.dabBounds(d)
        val rect = PixelRect(
            floor((b.left - originX) * scale).toInt() - 1, floor((b.top - originY) * scale).toInt() - 1,
            ceil((b.right - originX) * scale).toInt() + 1, ceil((b.bottom - originY) * scale).toInt() + 1,
        ).clipTo(width, height)
        if (rect.isEmpty || rect.width.toLong() * rect.height > MAX_TAIL_PIXELS) return null
        val r = DabRaster(rect.width, rect.height)
        r.stamp(d, 0, d.size, style, scale, originX + rect.l / scale, originY + rect.t / scale)
        val out = IntArray(rect.width * rect.height)
        r.writeArgb(out, rect.width, 0, 0, 0, 0, rect.width, rect.height, argb, opacity)
        return rect to out
    }

    private fun q(v: Float, step: Float) = Quantization.q(v, step) / step

    private companion object {
        const val MAX_TAIL_PIXELS = 1_000_000L
    }
}
