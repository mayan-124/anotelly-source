package app.anotelly.windows.spike

import app.anotelly.core.ink.stamp.DabBuffer
import app.anotelly.core.ink.stamp.DabRaster
import app.anotelly.core.ink.stamp.Mask
import app.anotelly.core.ink.stamp.PaperGrain
import app.anotelly.core.ink.stamp.StampStyle
import org.jetbrains.skia.BlendMode
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.Canvas
import org.jetbrains.skia.FilterTileMode
import org.jetbrains.skia.Image
import org.jetbrains.skia.ImageInfo
import org.jetbrains.skia.Matrix33
import org.jetbrains.skia.Paint
import org.jetbrains.skia.Rect
import org.jetbrains.skia.SamplingMode
import org.jetbrains.skia.Surface
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/*
 * SPIKE (docs/brush-engine-spike.md): two ways to draw core-ink stamp dabs with Skia on Windows.
 * Not used by the app.
 */

/** Skia images made from core-ink masks. N32 premultiplied is BGRA in memory on Windows. */
object SkiaTips {
    fun image(mask: Mask, argb: Int): Image {
        val n = mask.size
        val r = (argb shr 16) and 0xFF; val g = (argb shr 8) and 0xFF; val b = argb and 0xFF
        val bytes = ByteArray(n * n * 4)
        for (i in 0 until n * n) {
            val a = mask.alpha[i].coerceIn(0f, 1f)
            bytes[i * 4] = (b * a + 0.5f).toInt().toByte()
            bytes[i * 4 + 1] = (g * a + 0.5f).toInt().toByte()
            bytes[i * 4 + 2] = (r * a + 0.5f).toInt().toByte()
            bytes[i * 4 + 3] = (255 * a + 0.5f).toInt().toByte()
        }
        return Image.makeRaster(ImageInfo.makeN32Premul(n, n), bytes, n * 4)
    }

    /** White image whose alpha is how much of a dab the grain keeps at [strength]. */
    fun grain(grain: PaperGrain, strength: Float): Image {
        val n = grain.size
        val bytes = ByteArray(n * n * 4)
        for (i in 0 until n * n) {
            val k = (grain.keep(grain.at((i % n).toFloat(), (i / n).toFloat(), 1f), strength) * 255f + 0.5f).toInt().toByte()
            bytes[i * 4] = k; bytes[i * 4 + 1] = k; bytes[i * 4 + 2] = k; bytes[i * 4 + 3] = k
        }
        return Image.makeRaster(ImageInfo.makeN32Premul(n, n), bytes, n * 4)
    }
}

/**
 * Route B, "Skia dabs": every dab is a drawImageRect of a coloured tip image, rotated and
 * scaled, inside a layer at the stroke's opacity. Skia's GPU backend batches these. Grain is
 * applied once per stroke (DST_IN with a page-fixed grain shader), at the preset's base grain
 * strength: the per-dab grain (pencil pressure filling the grain) needs a custom shader and is
 * left out of this route.
 */
class SkiaDabRenderer(val prep: StampStyle, argb: Int) {
    private val preset = prep.preset
    private val tip = SkiaTips.image(prep.tips.forDiameter(64f), argb or (0xFF shl 24))
    private val grainImg = if (preset.grain > 0f) SkiaTips.grain(prep.grain, preset.grain * (1f - preset.grainPressureFill * 0.5f)) else null
    private val colorAlpha = ((argb ushr 24) and 0xFF) / 255f
    private val dabPaint = Paint().apply { isAntiAlias = true }
    private val src = Rect.makeWH(tip.width.toFloat(), tip.height.toFloat())
    private val sampling = SamplingMode.LINEAR

    /** Draws dabs [from] until [to]; [scale] and origin map page units to canvas pixels. */
    fun draw(canvas: Canvas, dabs: DabBuffer, from: Int, to: Int, scale: Float, ox: Float, oy: Float) {
        if (to <= from) return
        val bounds = bounds(dabs, from, to, scale, ox, oy)
        val layer = Paint().apply { alpha = (255 * preset.opacity * colorAlpha).toInt().coerceIn(0, 255) }
        canvas.saveLayer(bounds, layer)
        for (i in from until to) {
            var r = dabs.radius(i) * scale
            var a = dabs.alpha(i)
            if (r < DabRaster.MIN_RADIUS_PX) { a *= (r * r) / (DabRaster.MIN_RADIUS_PX * DabRaster.MIN_RADIUS_PX); r = DabRaster.MIN_RADIUS_PX }
            val ry = r * dabs.roundness(i)
            dabPaint.alpha = (a * 255f + 0.5f).toInt().coerceIn(1, 255)
            canvas.save()
            canvas.translate((dabs.x(i) - ox) * scale, (dabs.y(i) - oy) * scale)
            canvas.rotate(Math.toDegrees(dabs.angle(i).toDouble()).toFloat())
            canvas.drawImageRect(tip, src, Rect.makeLTRB(-r, -ry, r, ry), sampling, dabPaint, false)
            canvas.restore()
        }
        grainImg?.let { g ->
            val m = Matrix33.makeTranslate(-ox * scale, -oy * scale).makeConcat(Matrix33.makeScale(scale * preset.grainScale))
            val p = Paint().apply {
                shader = g.makeShader(FilterTileMode.REPEAT, FilterTileMode.REPEAT, SamplingMode.LINEAR, m)
                blendMode = BlendMode.DST_IN
            }
            canvas.drawRect(bounds, p)
        }
        canvas.restore()
    }

    companion object {
        fun bounds(dabs: DabBuffer, from: Int, to: Int, scale: Float, ox: Float, oy: Float): Rect {
            var l = Float.MAX_VALUE; var t = Float.MAX_VALUE; var r = -Float.MAX_VALUE; var b = -Float.MAX_VALUE
            for (i in from until to) {
                val x = (dabs.x(i) - ox) * scale; val y = (dabs.y(i) - oy) * scale
                val rad = max(dabs.radius(i) * scale, DabRaster.MIN_RADIUS_PX) + 1f
                l = min(l, x - rad); t = min(t, y - rad); r = max(r, x + rad); b = max(b, y + rad)
            }
            return Rect.makeLTRB(floor(l), floor(t), ceil(r), ceil(b))
        }
    }
}

/**
 * Route A, "shared CPU raster": core-ink's [DabRaster] (the same pixels on Android) fills a
 * coverage buffer; each frame only the changed rectangle is converted to BGRA and written into
 * a raster surface, whose snapshot the GPU canvas then draws (one texture upload per frame).
 */
class CpuWetLayer(val width: Int, val height: Int) {
    val raster = DabRaster(width, height)
    val surface: Surface = Surface.makeRasterN32Premul(width, height)
    private var scratch = ByteArray(0)
    private var snapshot: Image? = null

    fun stamp(prep: StampStyle, dabs: DabBuffer, from: Int, to: Int, scale: Float, ox: Float, oy: Float): Int =
        raster.stamp(dabs, from, to, prep, scale, ox, oy)

    /** Copies the dirty rectangle into the surface. Returns its area in pixels. */
    fun flush(argb: Int, opacity: Float): Int {
        if (!raster.hasDirty()) return 0
        val l = raster.dirtyL; val t = raster.dirtyT; val w = raster.dirtyR - l; val h = raster.dirtyB - t
        if (scratch.size < w * h * 4) scratch = ByteArray(w * h * 4)
        val ca = ((argb ushr 24) and 0xFF) / 255f * opacity
        val r = (argb shr 16) and 0xFF; val g = (argb shr 8) and 0xFF; val b = argb and 0xFF
        val cov = raster.coverage
        var o = 0
        for (y in t until t + h) {
            var k = y * width + l
            for (x in 0 until w) {
                val a = cov[k++] * ca
                scratch[o] = (b * a + 0.5f).toInt().toByte()
                scratch[o + 1] = (g * a + 0.5f).toInt().toByte()
                scratch[o + 2] = (r * a + 0.5f).toInt().toByte()
                scratch[o + 3] = (255 * a + 0.5f).toInt().toByte()
                o += 4
            }
        }
        val bmp = Bitmap()
        bmp.allocPixels(ImageInfo.makeN32Premul(w, h))
        bmp.installPixels(ImageInfo.makeN32Premul(w, h), scratch, w * 4)
        surface.writePixels(bmp, l, t)
        bmp.close()
        raster.resetDirty()
        snapshot?.close(); snapshot = null
        return w * h
    }

    /** Call after drawing on [surface] directly. */
    fun contentChanged() { snapshot?.close(); snapshot = null }

    fun image(): Image = snapshot ?: surface.makeImageSnapshot().also { snapshot = it }

    fun clear() {
        raster.coverage.fill(0f)
        raster.resetDirty()
        surface.canvas.clear(0)
        snapshot?.close(); snapshot = null
    }
}
