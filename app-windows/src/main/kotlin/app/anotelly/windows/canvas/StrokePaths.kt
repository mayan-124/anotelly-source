package app.anotelly.windows.canvas

import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.skiaPaint
import androidx.compose.ui.graphics.toComposeImageBitmap
import app.anotelly.core.ink.BrushCatalog
import app.anotelly.core.ink.BrushMarks
import app.anotelly.core.ink.PressureCurve
import app.anotelly.core.ink.StrokeOutline
import app.anotelly.core.model.BrushSpec
import app.anotelly.core.model.Stroke

/**
 * Compose paths for strokes, in page units, built from the shared [StrokeOutline] with the
 * current pressure [curve] and [strength]. Stored pressure is raw, so a new curve or strength
 * restyles every stroke: the cache is cleared when either changes. Swing thread only.
 */
class StrokePaths {
    private class Entry(val stroke: Stroke, val path: Path) {
        var soft: Soft? = null
    }

    /** Brush and pencil: the shared [BrushMarks] as paths, the strands scaled by GRAIN_SCALE. */
    class Soft(val marks: BrushMarks.Marks, val runs: List<Pair<Path, BrushMarks.Run>>)

    private val cache = HashMap<String, Entry>()

    var curve: PressureCurve = PressureCurve.Linear
        set(v) {
            if (v != field) cache.clear()
            field = v
        }

    var strength: Float = app.anotelly.core.ink.PressureStrength.DEFAULT
        set(v) {
            if (v != field) cache.clear()
            field = v
        }

    /** Cached path for [stroke] (strokes are immutable; ids are unique). */
    fun path(stroke: Stroke): Path {
        cache[stroke.id]?.let { if (it.stroke === stroke) return it.path }
        val p = build(stroke)
        cache[stroke.id] = Entry(stroke, p)
        return p
    }

    /** Soft marks for brush and pencil strokes (null for solid brushes); cached with the path. */
    fun soft(stroke: Stroke, cache: Boolean = true, live: Boolean = false): Soft? {
        if (!BrushMarks.isSoft(BrushCatalog.get(stroke.brush.brushId))) return null
        val e = if (cache) cache@{ path(stroke); this.cache[stroke.id] } else null
        e?.soft?.let { return it }
        val m = BrushMarks.marks(stroke, curve, strength, live) ?: return null
        val runs = m.runs.map { r ->
            val p = Path()
            p.moveTo(r.points[0] * GRAIN_SCALE, r.points[1] * GRAIN_SCALE)
            var i = 2
            while (i < r.points.size) { p.lineTo(r.points[i] * GRAIN_SCALE, r.points[i + 1] * GRAIN_SCALE); i += 2 }
            p to r
        }
        return Soft(m, runs).also { e?.soft = it }
    }

    /** The outline of [stroke]; a [live] stroke (pen still down) leaves its unfinished end plain. */
    fun build(stroke: Stroke, live: Boolean = false): Path {
        val poly = StrokeOutline.polygon(stroke, curve, strength, live)
        val path = Path()
        if (poly.size < 6) return path
        path.moveTo(poly[0], poly[1])
        var i = 2
        while (i < poly.size) {
            path.lineTo(poly[i], poly[i + 1])
            i += 2
        }
        path.close()
        return path
    }

    private var trimAt = 2048

    /** Drops cached paths of strokes that are gone (erased, undone) once the cache has grown a lot. */
    fun trimIfLarge(liveIds: () -> Set<String>) {
        if (cache.size <= trimAt) return
        val live = liveIds()
        cache.keys.retainAll(live)
        trimAt = cache.size * 2 + 2048
    }

    fun clear() = cache.clear()

    companion object {
        /** Paper grain for textured brushes (pencil): white with varying alpha, tiled in page units. */
        private val grain: androidx.compose.ui.graphics.ShaderBrush by lazy {
            val n = 64
            val img = org.jetbrains.skia.Bitmap()
            img.allocN32Pixels(n, n, false)
            val rnd = java.util.Random(7)
            val bytes = ByteArray(n * n * 4)
            for (i in 0 until n * n) {
                val a = 110 + rnd.nextInt(146)
                // Premultiplied BGRA: white at alpha a.
                bytes[i * 4] = a.toByte(); bytes[i * 4 + 1] = a.toByte(); bytes[i * 4 + 2] = a.toByte(); bytes[i * 4 + 3] = a.toByte()
            }
            img.installPixels(bytes)
            img.setImmutable()
            androidx.compose.ui.graphics.ShaderBrush(
                androidx.compose.ui.graphics.ImageShader(
                    org.jetbrains.skia.Image.makeFromBitmap(img).toComposeImageBitmap(),
                    androidx.compose.ui.graphics.TileMode.Repeated, androidx.compose.ui.graphics.TileMode.Repeated,
                ),
            )
        }

        /** Grain texels per page unit: the pencil path is drawn scaled up by this, under a matching scale-down. */
        private const val GRAIN_SCALE = 16f
        private val grainPaths = java.util.WeakHashMap<Path, Path>()

        /**
         * Draws a stroke's [path] (page units, under the page transform) in its colour: grain for
         * textured brushes; for brush and pencil ([soft]) a soft-edged translucent base plus the
         * pressure-shaded strands, so pressing harder and overlapping strokes build up.
         */
        fun drawStroke(scope: androidx.compose.ui.graphics.drawscope.DrawScope, path: Path, spec: BrushSpec, soft: Soft? = null) {
            val color = androidx.compose.ui.graphics.Color(colorFor(spec))
            val textured = BrushCatalog.get(spec.brushId).textured
            if (soft != null) {
                drawSoft(scope, path, color, textured, soft)
                return
            }
            if (textured) {
                scope.withTransform({ scale(1f / GRAIN_SCALE, 1f / GRAIN_SCALE, androidx.compose.ui.geometry.Offset.Zero) }) {
                    drawPath(big(path), grain, colorFilter = androidx.compose.ui.graphics.ColorFilter.tint(color, androidx.compose.ui.graphics.BlendMode.SrcIn))
                }
            } else {
                scope.drawPath(path, color)
            }
        }

        private fun big(path: Path) = grainPaths.getOrPut(path) {
            Path().apply { addPath(path); transform(androidx.compose.ui.graphics.Matrix().apply { scale(GRAIN_SCALE, GRAIN_SCALE) }) }
        }

        private fun drawSoft(scope: androidx.compose.ui.graphics.drawscope.DrawScope, path: Path, color: androidx.compose.ui.graphics.Color, textured: Boolean, soft: Soft) {
            val m = soft.marks
            val tint = androidx.compose.ui.graphics.ColorFilter.tint(color, androidx.compose.ui.graphics.BlendMode.SrcIn)
            // Base: the outline, translucent. Pencil: through the paper grain. Brush: its edge
            // blurred (the blur follows the zoom).
            if (textured) {
                scope.withTransform({ scale(1f / GRAIN_SCALE, 1f / GRAIN_SCALE, androidx.compose.ui.geometry.Offset.Zero) }) {
                    drawPath(big(path), grain, alpha = m.baseAlpha, colorFilter = tint)
                }
            } else {
                scope.drawIntoCanvas { c ->
                    val paint = androidx.compose.ui.graphics.Paint()
                    paint.color = color.copy(alpha = color.alpha * m.baseAlpha)
                    if (m.edgeSoftness > 0f) {
                        paint.skiaPaint.maskFilter = org.jetbrains.skia.MaskFilter.makeBlur(org.jetbrains.skia.FilterBlurMode.NORMAL, m.edgeSoftness / 2f, false)
                    }
                    c.drawPath(path, paint)
                }
            }
            // Strands, in GRAIN_SCALE units so the pencil's grain stays fine at any zoom.
            scope.withTransform({ scale(1f / GRAIN_SCALE, 1f / GRAIN_SCALE, androidx.compose.ui.geometry.Offset.Zero) }) {
                for ((p, r) in soft.runs) {
                    val st = androidx.compose.ui.graphics.drawscope.Stroke(
                        width = r.width * GRAIN_SCALE,
                        cap = androidx.compose.ui.graphics.StrokeCap.Butt, // runs meet end to end: no dark overlaps
                        join = androidx.compose.ui.graphics.StrokeJoin.Round,
                    )
                    if (textured) drawPath(p, grain, alpha = r.alpha, style = st, colorFilter = tint)
                    else drawPath(p, color, alpha = r.alpha * color.alpha, style = st)
                }
            }
        }

        /** ARGB colour with the brush's opacity applied (highlighter, pencil); same as Android. */
        fun colorFor(spec: BrushSpec): Int {
            val opacity = BrushCatalog.get(spec.brushId).opacity
            if (opacity >= 1f) return spec.colorArgb
            val a = ((spec.colorArgb ushr 24) * opacity).toInt().coerceIn(0, 255)
            return (a shl 24) or (spec.colorArgb and 0xFFFFFF)
        }
    }
}
