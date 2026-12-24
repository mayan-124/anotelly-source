package app.anotelly.core.ink.stamp

import app.anotelly.core.model.BrushIds
import app.anotelly.core.model.BrushSpec
import app.anotelly.core.model.Rect
import app.anotelly.core.model.StampSpec
import app.anotelly.core.model.StampStart
import app.anotelly.core.model.Stroke
import app.anotelly.core.model.StrokePoints
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/**
 * Stamp-brush strokes as the model stores them: everything a renderer needs, the same on every
 * platform and in every export.
 */
object StampStrokes {
    fun isStamp(stroke: Stroke): Boolean = BrushIds.isStamp(stroke.brush.brushId)

    /**
     * The preset [brush] draws with: the built-in version it names, the user's changes, the
     * stroke's width as size. A stamp stroke without preset data (written by an app that dropped
     * it) uses the first version, so it never changes again either.
     */
    fun preset(brush: BrushSpec, registry: StampPresetRegistry = StampPresets.registry): StampPreset {
        val st = brush.stamp
        val base = registry.version(brush.brushId, st?.version ?: 1)
        val p = if (st == null || st.params.isEmpty()) base else base.withParams(st.params)
        return p.copy(size = brush.baseWidth)
    }

    /** The seed of [stroke]: stored with it, or (no preset data) taken from its id. */
    fun seed(stroke: Stroke): Long = stroke.brush.stamp?.seed ?: StampSeed.fromId(stroke.id)

    /**
     * A new stroke's preset data: [preset] (what the user has picked, its size ignored) as
     * changes to the built-in preset it is based on, named [name], seeded from [strokeId].
     */
    fun spec(preset: StampPreset, name: String, strokeId: String): StampSpec {
        val base = StampPresets.latest(preset.id)
        return StampSpec(name, base.version, StampSeed.fromId(strokeId), preset.copy(size = base.size, label = base.label, version = base.version).diff(base))
    }

    /** An emitter that places [brush]'s dabs, ready for the stroke's first sample. */
    fun emitter(brush: BrushSpec, seed: Long, preset: StampPreset = preset(brush)): DabEmitter {
        val st = brush.stamp
        val frame = st?.frame
        val unit = frame?.scaleFactor?.let { if (it > 1e-6f) 1f / it else 1f } ?: 1f
        // The frame maps back to where the stroke was drawn; tips turn by its opposite.
        val turn = if (frame == null || frame.isIdentity) 0f else -atan2(frame.b, frame.a)
        return DabEmitter(preset, seed, unit, turn, st?.start?.let { EmitterState(it.rng, it.toNext, it.speed, it.dirX, it.dirY, it.travel) })
    }

    /** One stroke ready to draw: its style and every dab, and the page area they cover. */
    class Prepared(val stroke: Stroke, val style: StampStyle, val dabs: DabBuffer, val bounds: Rect) {
        /** The stroke's colour (with the pen's concentration in its alpha). */
        val argb: Int get() = stroke.brush.colorArgb
        val opacity: Float get() = style.preset.opacity
    }

    fun prepare(stroke: Stroke, registry: StampPresetRegistry = StampPresets.registry): Prepared {
        val preset = preset(stroke.brush, registry)
        val e = emitter(stroke.brush, seed(stroke), preset)
        val p = stroke.points
        for (i in 0 until p.size) e.add(p.x(i), p.y(i), p.pressure(i), p.tilt(i), p.azimuth(i), p.timeMs(i).toLong())
        e.dabs.trimToSize()
        return Prepared(stroke, StampStyle(preset, stroke.brush.stamp?.frame ?: app.anotelly.core.model.Affine.Identity), e.dabs, dabBounds(e.dabs))
    }

    /** The page area [dabs] can touch (empty rect for none). */
    fun dabBounds(dabs: DabBuffer, from: Int = 0, to: Int = dabs.size): Rect {
        if (to <= from) return Rect(0f, 0f, 0f, 0f)
        var l = Float.MAX_VALUE; var t = Float.MAX_VALUE; var r = -Float.MAX_VALUE; var b = -Float.MAX_VALUE
        for (i in from until to) {
            val rad = dabs.radius(i)
            l = min(l, dabs.x(i) - rad); r = max(r, dabs.x(i) + rad)
            t = min(t, dabs.y(i) - rad); b = max(b, dabs.y(i) + rad)
        }
        return Rect(l, t, r, b)
    }

    /**
     * A stamp stroke's pixels: premultiplied ARGB, [width] × [height], whose top-left pixel is at
     * page point ([left] + [offsetX], [top] + [offsetY]) / scale, at [scale] pixels per page unit.
     * The offsets (0..1 px) are for pixels taken from a live layer whose page origin is not on a
     * whole pixel.
     */
    class Pixels(
        val left: Int, val top: Int, val width: Int, val height: Int, val scale: Float, val argb: IntArray,
        val offsetX: Float = 0f, val offsetY: Float = 0f,
    ) {
        /** The page area these pixels cover. */
        val pageRect: Rect
            get() = Rect((left + offsetX) / scale, (top + offsetY) / scale, (left + offsetX + width) / scale, (top + offsetY + height) / scale)
    }

    /**
     * Draws [p] at [scale] pixels per page unit, only inside [clip] (page units; null = all of
     * it). [maxPixels] caps the image: a larger area is drawn at a lower scale (check
     * [Pixels.scale]). Returns null when nothing of the stroke is inside [clip].
     */
    fun rasterize(p: Prepared, scale: Float, clip: Rect? = null, maxPixels: Int = 24_000_000): Pixels? {
        var area = p.bounds
        if (clip != null) {
            area = Rect(max(area.left, clip.left), max(area.top, clip.top), min(area.right, clip.right), min(area.bottom, clip.bottom))
        }
        if (area.right <= area.left || area.bottom <= area.top || p.dabs.size == 0) return null
        var s = scale
        val want = area.width * area.height * s * s
        if (want > maxPixels) s *= kotlin.math.sqrt(maxPixels / want)
        val l = floor(area.left * s).toInt() - 1; val t = floor(area.top * s).toInt() - 1
        val r = ceil(area.right * s).toInt() + 1; val b = ceil(area.bottom * s).toInt() + 1
        val w = r - l; val h = b - t
        if (w <= 0 || h <= 0) return null
        val raster = DabRaster(w, h)
        raster.stamp(p.dabs, 0, p.dabs.size, p.style, s, l / s, t / s)
        val out = IntArray(w * h)
        raster.writeArgb(out, w, 0, 0, 0, 0, w, h, p.argb, p.opacity)
        return Pixels(l, t, w, h, s, out)
    }

    /**
     * A piece of [original] made of [points], which start at [at] in the original (point index
     * plus the fraction along the next segment). A stamp stroke's piece carries on with exactly
     * the dabs the whole stroke had there; other strokes just get the points.
     */
    fun piece(original: Stroke, id: String, points: StrokePoints, at: Float): Stroke {
        val st = original.brush.stamp
        if (!isStamp(original) || at <= 0f) return Stroke(id, original.brush.withSeed(original), points, original.startMs, original.group)
        val o = original.points
        val e = emitter(original.brush, seed(original))
        val last = min(floor(at).toInt(), o.size - 1)
        for (i in 0..last) e.add(o.x(i), o.y(i), o.pressure(i), o.tilt(i), o.azimuth(i), o.timeMs(i).toLong())
        val f = at - last
        if (f > 0f && last + 1 < o.size) {
            fun lerp(a: Float, b: Float) = a + (b - a) * f
            val n = last + 1
            e.add(
                lerp(o.x(last), o.x(n)), lerp(o.y(last), o.y(n)), lerp(o.pressure(last), o.pressure(n)),
                lerp(o.tilt(last), o.tilt(n)), lerp(o.azimuth(last), o.azimuth(n)),
                (o.timeMs(last) + (o.timeMs(n) - o.timeMs(last)) * f).toLong(),
            )
        }
        val s = e.state()
        val spec = (st ?: StampSpec(StampPresets.version(original.brush.brushId, 1).label, 1, seed(original)))
            .copy(start = StampStart(s.rng, s.toNext, s.speed, s.dirX, s.dirY, s.travel))
        return Stroke(id, original.brush.copy(stamp = spec), points, original.startMs, original.group)
    }

    /**
     * A piece of [original] made of [all]'s points [from] until [to] ([all] being the original's
     * points, possibly with extra points inserted on its segments, as the eraser does).
     */
    fun piece(original: Stroke, id: String, all: StrokePoints, from: Int, to: Int): Stroke {
        if (!isStamp(original)) return Stroke(id, original.brush, all.slice(from, to), original.startMs, original.group)
        if (from == 0) return Stroke(id, original.brush.withSeed(original), all.slice(from, to), original.startMs, original.group)
        val e = emitter(original.brush, seed(original))
        for (i in 0..from) e.add(all.x(i), all.y(i), all.pressure(i), all.tilt(i), all.azimuth(i), all.timeMs(i).toLong())
        val s = e.state()
        val st = original.brush.stamp ?: StampSpec(StampPresets.version(original.brush.brushId, 1).label, 1, seed(original))
        return Stroke(id, original.brush.copy(stamp = st.copy(seed = seed(original), start = StampStart(s.rng, s.toNext, s.speed, s.dirX, s.dirY, s.travel))), all.slice(from, to), original.startMs, original.group)
    }

    /** [this] brush with the stroke's seed written down (a stamp stroke given a new id keeps its marks). */
    private fun BrushSpec.withSeed(s: Stroke): BrushSpec {
        if (!BrushIds.isStamp(brushId)) return this
        val st = stamp ?: return copy(stamp = StampSpec(StampPresets.version(brushId, 1).label, 1, StampSeed.fromId(s.id)))
        return this.copy(stamp = st)
    }
}
