package app.anotelly.android.ink

import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import app.anotelly.core.ink.BrushMarks
import app.anotelly.core.ink.StrokeOutline
import app.anotelly.core.ink.stamp.StampStrokes
import app.anotelly.core.model.BrushIds
import app.anotelly.core.model.Stroke
import java.nio.IntBuffer

/** Brushes drawn by the shared core-ink engine rather than Jetpack Ink. */
fun isEngineBrush(brushId: String) = BrushIds.isStamp(brushId) || BrushIds.isInk(brushId)

/** core-ink's premultiplied ARGB ints as bitmaps. */
object PremulBitmaps {
    /** ARGB_8888 memory is R, G, B, A bytes: as little-endian ints, red and blue swap. Changes [argb]. */
    fun create(argb: IntArray, width: Int, height: Int): Bitmap {
        for (i in 0 until width * height) {
            val c = argb[i]
            argb[i] = (c and 0xFF00FF00.toInt()) or ((c ushr 16) and 0xFF) or ((c and 0xFF) shl 16)
        }
        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        bmp.copyPixelsFromBuffer(IntBuffer.wrap(argb, 0, width * height))
        return bmp
    }
}

/**
 * A vector stroke as core-ink describes it (outline plus, for ink pens and soft brushes, the
 * shading runs), ready to draw on any android.graphics canvas in page units. The same geometry
 * Windows draws.
 */
class VectorStroke private constructor(
    private val outline: Path,
    private val argb: Int,
    private val marks: BrushMarks.Marks?,
    private val runs: List<Path>,
) {
    /** [pxPerUnit] only sizes the blur of the old soft brushes' edges. */
    fun draw(canvas: Canvas, pxPerUnit: Float = 1f) {
        val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        val m = marks
        if (m == null) {
            fill.color = argb
            canvas.drawPath(outline, fill)
            return
        }
        fill.color = withAlpha(m.baseAlpha)
        if (m.edgeSoftness * pxPerUnit >= 0.5f) fill.maskFilter = BlurMaskFilter(m.edgeSoftness * pxPerUnit / 2f, BlurMaskFilter.Blur.NORMAL)
        canvas.drawPath(outline, fill)
        val strand = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.BUTT; strokeJoin = Paint.Join.ROUND }
        for ((i, r) in m.runs.withIndex()) {
            strand.strokeWidth = r.width
            strand.color = withAlpha(r.alpha)
            canvas.drawPath(runs[i], strand)
        }
    }

    private fun withAlpha(a: Float) = (((argb ushr 24) * a).toInt().coerceIn(0, 255) shl 24) or (argb and 0xFFFFFF)

    companion object {
        /** Null when there is nothing to draw. [live]: the pen is still down. */
        fun of(s: Stroke, live: Boolean = false): VectorStroke? {
            val poly = StrokeOutline.polygon(s, DevicePressure.curve, DevicePressure.strength, live)
            if (poly.size < 6) return null
            val marks = BrushMarks.marks(s, DevicePressure.curve, DevicePressure.strength, live)
            return VectorStroke(
                path(poly).apply { close() },
                InkConversion.colorFor(s.brush),
                marks,
                marks?.runs?.map { path(it.points) } ?: emptyList(),
            )
        }

        private fun path(p: FloatArray) = Path().apply {
            moveTo(p[0], p[1])
            var i = 2
            while (i < p.size) { lineTo(p[i], p[i + 1]); i += 2 }
        }
    }
}

/** A stamp stroke from the shared CPU raster, drawn on [canvas] (page units) at [pxPerUnit]. */
fun drawStampExport(canvas: Canvas, stroke: Stroke, pxPerUnit: Float, page: app.anotelly.core.model.Rect) {
    val pixels = StampStrokes.rasterize(StampStrokes.prepare(stroke), pxPerUnit, page) ?: return
    val bmp = PremulBitmaps.create(pixels.argb, pixels.width, pixels.height)
    val r = pixels.pageRect
    canvas.drawBitmap(bmp, null, RectF(r.left, r.top, r.right, r.bottom), Paint(Paint.FILTER_BITMAP_FLAG))
}
