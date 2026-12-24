package app.anotelly.android.ink

import android.annotation.SuppressLint
import androidx.ink.brush.Brush
import androidx.ink.brush.BrushBehavior
import androidx.ink.brush.BrushCoat
import androidx.ink.brush.BrushFamily
import androidx.ink.brush.BrushPaint
import androidx.ink.brush.BrushTip
import androidx.ink.brush.EasingFunction
import androidx.ink.brush.ExperimentalInkCustomBrushApi
import androidx.ink.brush.InputToolType
import androidx.ink.brush.StockBrushes
import androidx.ink.strokes.MutableStrokeInputBatch
import androidx.ink.strokes.StrokeInput
import app.anotelly.core.ink.BrushCatalog
import app.anotelly.core.ink.BrushDef
import app.anotelly.core.ink.CurveFit
import app.anotelly.core.ink.InkPens
import app.anotelly.core.ink.InkPreset
import app.anotelly.core.ink.InkPresets
import app.anotelly.core.ink.StrokeWidths
import app.anotelly.core.ink.minWidthFactor
import app.anotelly.core.ink.onDevice
import app.anotelly.core.model.BrushIds
import app.anotelly.core.model.BrushSpec
import app.anotelly.core.model.Stroke
import app.anotelly.core.model.StrokeFeel
import app.anotelly.core.model.StrokePoints
import app.anotelly.core.model.newId
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.PI
import androidx.ink.strokes.Stroke as InkStroke

/**
 * Maps the shared brush ids to Jetpack Ink brush families, and converts strokes between the
 * file model (page units) and Ink (any coordinate space).
 *
 * Pen, fountain and pencil use [pressureFamily]: a round tip whose size follows pressure
 * linearly from the shared [BrushDef.minWidthFactor] to 1 — the same width formula Windows and
 * the PDF/PNG exports use (core-ink `widthAt`). Stock pressurePen thins with speed as well and
 * has its own range, so live and saved strokes looked different across platforms. Marker and
 * highlighter keep Jetpack Ink's stock families (constant width). Brush and pencil use
 * [softFamily] (soft edge, pressure and tilt opacity, grain), falling back to [pressureFamily].
 */
object InkConversion {
    /** Mesh tolerance for strokes built in page units (≈ 0.1 px at 3 px/unit). */
    private const val PAGE_EPSILON = 0.03f
    private const val MAX_TILT = (PI / 2).toFloat()
    private const val MAX_ORIENTATION = (2 * PI).toFloat() - 0.0001f

    private val families: Map<String, BrushFamily> by lazy {
        mapOf(
            BrushIds.PEN to pressureFamilyOrStock(BrushCatalog.pen),
            BrushIds.FOUNTAIN to pressureFamilyOrStock(BrushCatalog.fountain),
            BrushIds.PENCIL to softFamilyOrFallback(BrushCatalog.pencil),
            BrushIds.BALLPOINT to pressureFamilyOrStock(BrushCatalog.ballpoint),
            BrushIds.BRUSH to softFamilyOrFallback(BrushCatalog.brush),
            BrushIds.CALLIGRAPHY to pressureFamilyOrStock(BrushCatalog.calligraphy),
            // Ink pens drawn without their stroke's preset (normally [inkFamily] is used).
            BrushIds.INK_BALLPOINT to pressureFamilyOrStock(BrushCatalog.inkBallpoint),
            BrushIds.INK_PEN to pressureFamilyOrStock(BrushCatalog.inkPen),
            BrushIds.INK_FOUNTAIN to pressureFamilyOrStock(BrushCatalog.inkFountain),
            BrushIds.MARKER to StockBrushes.marker(),
            BrushIds.HIGHLIGHTER to StockBrushes.highlighter(),
        )
    }

    fun family(brushId: String): BrushFamily = families[brushId] ?: families.getValue(BrushIds.PEN)

    private val feelFamilies = ConcurrentHashMap<Pair<String, StrokeFeel>, BrushFamily>()

    /**
     * The family for [brushId] drawn with a pen [feel] (batch C pen settings). The default feel
     * gives the plain family. Marker and highlighter (stock families) ignore the feel.
     */
    fun family(brushId: String, feel: StrokeFeel): BrushFamily {
        if (feel.isDefault || brushId == BrushIds.MARKER || brushId == BrushIds.HIGHLIGHTER) return family(brushId)
        val def = BrushCatalog.get(brushId)
        return feelFamilies.getOrPut(def.id to feel) {
            try {
                if (def.style == app.anotelly.core.ink.MarkStyle.Solid) pressureFamily(def, feel) else softFamily(def, feel)
            } catch (e: RuntimeException) {
                android.util.Log.w("AnotellyInk", "brush with pen settings for ${def.id} failed, using the plain one", e)
                family(def.id)
            }
        }
    }

    /**
     * Size behaviours for a pen feel, matching core-ink's [app.anotelly.core.ink.StrokeWidths]:
     * pressure range scaled by sensitivity along the fitted pressure curve; tilt widening; and
     * tapered ends over [app.anotelly.core.ink.StrokeWidths.TAPER_WIDTHS] brush sizes.
     */
    @SuppressLint("RestrictedApi")
    @OptIn(ExperimentalInkCustomBrushApi::class)
    private fun sizeBehaviors(def: BrushDef, feel: StrokeFeel): List<BrushBehavior> {
        val curve = if (feel.curve == 1f) EasingFunction.Predefined.LINEAR else CurveFit.bezier(feel.curve).let { EasingFunction.CubicBezier(it[0], it[1], it[2], it[3]) }
        fun size(source: BrushBehavior.Source, s0: Float, s1: Float, t0: Float, t1: Float, easing: EasingFunction) = BrushBehavior(
            source = source,
            target = BrushBehavior.Target.SIZE_MULTIPLIER,
            sourceValueRangeStart = s0,
            sourceValueRangeEnd = s1,
            targetModifierRangeStart = t0,
            targetModifierRangeEnd = t1,
            sourceOutOfRangeBehavior = BrushBehavior.OutOfRange.CLAMP,
            responseCurve = easing,
        )
        val out = ArrayList<BrushBehavior>()
        out += size(BrushBehavior.Source.NORMALIZED_PRESSURE, 0f, 1f, def.minWidthFactor(feel.sensitivity), 1f, curve)
        if (feel.tilt > 0f) {
            out += size(BrushBehavior.Source.TILT_IN_RADIANS, 0f, MAX_TILT, 1f, 1f + feel.tilt * StrokeWidths.TILT_GAIN, EasingFunction.Predefined.EASE_OUT)
        }
        if (feel.tip < 1f) {
            val t = StrokeWidths.TAPER_WIDTHS
            out += size(BrushBehavior.Source.DISTANCE_TRAVELED_IN_MULTIPLES_OF_BRUSH_SIZE, 0f, t, feel.tip, 1f, EasingFunction.Predefined.EASE_IN_OUT)
            out += size(BrushBehavior.Source.DISTANCE_REMAINING_IN_MULTIPLES_OF_BRUSH_SIZE, 0f, t, feel.tip, 1f, EasingFunction.Predefined.EASE_IN_OUT)
        }
        return out
    }

    /** [pressureFamily], or Jetpack Ink's stock pressure pen if Ink rejects the custom family. */
    private fun pressureFamilyOrStock(def: BrushDef): BrushFamily = try {
        pressureFamily(def)
    } catch (e: RuntimeException) {
        android.util.Log.w("AnotellyInk", "custom brush for ${def.id} failed, using the stock pressure pen", e)
        StockBrushes.pressurePen()
    }

    /**
     * A round brush whose size is [def]'s width range over normalized pressure 0..1, linearly
     * (clamped outside). Inputs without pressure (fingers) get the full size, as Ink applies a
     * behavior only when its source is present.
     *
     * Ink 1.0.0 marks the [BrushBehavior] constructor and its constants `@RestrictTo(LIBRARY_GROUP)`:
     * callable, but not promised to apps. It is used anyway because it is the only way to give
     * the live stroke the same width range as the saved stroke; Ink is pinned to exactly 1.0.0,
     * so an upgrade that changes it fails at compile time, and a runtime rejection falls back
     * to the stock pen ([pressureFamilyOrStock]). Recorded in docs/progress.md.
     */
    @SuppressLint("RestrictedApi")
    @OptIn(ExperimentalInkCustomBrushApi::class)
    fun pressureFamily(def: BrushDef, feel: StrokeFeel = StrokeFeel.Default): BrushFamily {
        if (!feel.isDefault) return pressureTip(def, sizeBehaviors(def, feel), "anotelly:${def.id}:${feel.hashCode()}")
        val sizeByPressure = BrushBehavior(
            source = BrushBehavior.Source.NORMALIZED_PRESSURE,
            target = BrushBehavior.Target.SIZE_MULTIPLIER,
            sourceValueRangeStart = 0f,
            sourceValueRangeEnd = 1f,
            targetModifierRangeStart = def.minWidthFactor,
            targetModifierRangeEnd = 1f,
            sourceOutOfRangeBehavior = BrushBehavior.OutOfRange.CLAMP,
            responseCurve = EasingFunction.Predefined.LINEAR,
        )
        return pressureTip(def, listOf(sizeByPressure), "anotelly:${def.id}")
    }

    @SuppressLint("RestrictedApi")
    @OptIn(ExperimentalInkCustomBrushApi::class)
    private fun pressureTip(def: BrushDef, behaviors: List<BrushBehavior>, id: String): BrushFamily {
        val nib = def.nibAngleDeg
        // Calligraphy: a flat elliptical tip turned to the nib angle, so width follows direction
        // as in core-ink's nibFactor. Other brushes: the round tip.
        val tip = if (nib != null) {
            BrushTip(scaleX = 1f, scaleY = def.nibThinFactor, rotationDegrees = nib, behaviors = behaviors)
        } else {
            BrushTip(behaviors = behaviors)
        }
        val paint = if (def.textured) grainPaint() else BrushPaint()
        return BrushFamily(coats = listOf(BrushCoat(tip, paint)), clientBrushFamilyId = id)
    }

    /** [softFamily], else the plain pressure family, else Ink's stock pressure pen. */
    private fun softFamilyOrFallback(def: BrushDef): BrushFamily = try {
        softFamily(def)
    } catch (e: Exception) {
        android.util.Log.w("AnotellyInk", "soft brush for ${def.id} failed, using the plain pressure brush", e)
        pressureFamilyOrStock(def)
    }

    /**
     * Brush and pencil: the closest Ink 1.0 allows to core-ink's BrushMarks (Ink has no blur and
     * no per-strand drawing). Two coats over the same width range as [pressureFamily]:
     * - an outer coat at the full width, faint, so the edge is lighter than the middle (a soft edge);
     * - an inner coat at 70 % of the width whose opacity follows pressure, so pressing harder darkens it.
     * Both are translucent, so overlapping strokes build up. Tilt (when the pen reports it) lightens
     * both, as with a brush or pencil on its side. Pencil coats go through the paper grain; the
     * brush gets a faint, larger grain for a bristly surface.
     * Uses the same restricted [BrushBehavior] API as [pressureFamily].
     */
    @SuppressLint("RestrictedApi")
    @OptIn(ExperimentalInkCustomBrushApi::class)
    fun softFamily(def: BrushDef, feel: StrokeFeel = StrokeFeel.Default): BrushFamily {
        fun behavior(source: BrushBehavior.Source, target: BrushBehavior.Target, s0: Float, s1: Float, t0: Float, t1: Float) = BrushBehavior(
            source = source,
            target = target,
            sourceValueRangeStart = s0,
            sourceValueRangeEnd = s1,
            targetModifierRangeStart = t0,
            targetModifierRangeEnd = t1,
            sourceOutOfRangeBehavior = BrushBehavior.OutOfRange.CLAMP,
            responseCurve = EasingFunction.Predefined.LINEAR,
        )
        val pencil = def.style == app.anotelly.core.ink.MarkStyle.Graphite
        val P = BrushBehavior.Source.NORMALIZED_PRESSURE
        val TILT = BrushBehavior.Source.TILT_IN_RADIANS
        val size = if (feel.isDefault) listOf(behavior(P, BrushBehavior.Target.SIZE_MULTIPLIER, 0f, 1f, def.minWidthFactor, 1f)) else sizeBehaviors(def, feel)
        val tiltLight = behavior(TILT, BrushBehavior.Target.OPACITY_MULTIPLIER, 0f, 1.5707964f, 1f, if (pencil) 0.5f else 0.65f)
        val outer = BrushTip(behaviors = size + listOf(behavior(P, BrushBehavior.Target.OPACITY_MULTIPLIER, 0f, 1f, 0.3f, 0.5f), tiltLight))
        val inner = BrushTip(
            scaleX = 0.7f,
            scaleY = 0.7f,
            behaviors = size + listOf(behavior(P, BrushBehavior.Target.OPACITY_MULTIPLIER, 0f, 1f, 0.15f, 0.75f), tiltLight),
        )
        val paint = if (pencil) grainPaint() else grainPaint(size = 8f)
        val id = if (feel.isDefault) "anotelly:${def.id}:soft" else "anotelly:${def.id}:soft:${feel.hashCode()}"
        return BrushFamily(coats = listOf(BrushCoat(outer, paint), BrushCoat(inner, paint)), clientBrushFamilyId = id)
    }

    /** Texture id of the pencil grain; [PencilGrain] supplies the bitmap. */
    const val GRAIN_TEXTURE_ID = "anotelly:pencil-grain"

    /**
     * Paper-grain texture tiled at the brush size, modulating the colour's alpha. Like
     * [BrushBehavior] in [pressureFamily], Ink 1.0.0 marks the texture-layer API
     * `@RestrictTo(LIBRARY_GROUP)`; it is used for the same reason (no other way to texture a
     * stroke), Ink stays pinned to 1.0.0, and a runtime rejection falls back to the stock pen.
     */
    @SuppressLint("RestrictedApi")
    @OptIn(ExperimentalInkCustomBrushApi::class)
    private fun grainPaint(size: Float = 3f) = BrushPaint(
        listOf(
            BrushPaint.TextureLayer(
                clientTextureId = GRAIN_TEXTURE_ID,
                sizeX = size,
                sizeY = size,
                sizeUnit = BrushPaint.TextureSizeUnit.BRUSH_SIZE,
                mapping = BrushPaint.TextureMapping.TILING,
                blendMode = BrushPaint.BlendMode.MODULATE,
            ),
        ),
    )

    /** Colour with the brush's opacity applied (highlighter and pencil are translucent). */
    fun colorFor(spec: BrushSpec): Int {
        // Pen opacity is already in the colour's alpha; the brush's own opacity multiplies it.
        val opacity = BrushCatalog.get(spec.brushId).opacity
        if (opacity >= 1f) return spec.colorArgb
        val a = ((spec.colorArgb ushr 24) * opacity).toInt().coerceIn(0, 255)
        return (a shl 24) or (spec.colorArgb and 0xFFFFFF)
    }

    private val inkFamilies = ConcurrentHashMap<Triple<String, InkPreset, StrokeFeel>, BrushFamily>()

    /**
     * Ink pens (pen types): the closest Jetpack Ink 1.0 comes to core-ink's [InkPens]. Built per
     * preset (version plus the stroke's Advanced values) and feel; falls back to the plain
     * pressure family if Ink rejects it. What differs from the shared look is listed in
     * docs/features/pen-types.md ("Platform differences").
     */
    fun inkFamily(spec: BrushSpec): BrushFamily {
        val pr = InkPresets.get(spec.brushId, spec.ink?.version ?: 1).with(spec.ink?.params ?: emptyMap())
        val key = Triple(spec.brushId, pr, spec.feel)
        return inkFamilies.getOrPut(key) {
            try {
                buildInkFamily(BrushCatalog.get(spec.brushId), pr, spec.feel)
            } catch (e: RuntimeException) {
                android.util.Log.w("AnotellyInk", "ink pen ${spec.brushId} failed, using the plain pressure brush", e)
                pressureFamilyOrStock(BrushCatalog.get(spec.brushId).copy(minWidthFactor = pr.widthMin))
            }
        }
    }

    @SuppressLint("RestrictedApi")
    @OptIn(ExperimentalInkCustomBrushApi::class)
    private fun buildInkFamily(def0: BrushDef, pr: InkPreset, feel: StrokeFeel): BrushFamily {
        val def = def0.copy(minWidthFactor = pr.widthMin)
        fun b(source: BrushBehavior.Source, target: BrushBehavior.Target, s0: Float, s1: Float, t0: Float, t1: Float, easing: EasingFunction = EasingFunction.Predefined.LINEAR) = BrushBehavior(
            source = source,
            target = target,
            sourceValueRangeStart = s0,
            sourceValueRangeEnd = s1,
            targetModifierRangeStart = t0,
            targetModifierRangeEnd = t1,
            sourceOutOfRangeBehavior = BrushBehavior.OutOfRange.CLAMP,
            responseCurve = easing,
        )
        val SIZE = BrushBehavior.Target.SIZE_MULTIPLIER
        val OPACITY = BrushBehavior.Target.OPACITY_MULTIPLIER
        val out = ArrayList<BrushBehavior>()
        // Pressure range, the stroke's curve and sensitivity, tilt and its own tapered tips.
        out += sizeBehaviors(def, feel)
        // Speed: Ink measures it in brush sizes per second; the shared model in page units per
        // second. Converted at the pen's default width.
        val perSize = def.defaultWidth.coerceAtLeast(0.1f)
        if (pr.slowSwell > 0f || pr.speedThin > 0f) {
            out += b(BrushBehavior.Source.SPEED_IN_MULTIPLES_OF_BRUSH_SIZE_PER_SECOND, SIZE, InkPens.SLOW_SPEED / perSize, InkPens.FAST_SPEED / perSize, 1f + pr.slowSwell, 1f - pr.speedThin, EasingFunction.Predefined.EASE_IN_OUT)
        }
        // Start: blob and pooling (Ink cannot tell a slow start from a fast one: it always pools).
        if (pr.startBlob > 0f) out += b(BrushBehavior.Source.DISTANCE_TRAVELED_IN_MULTIPLES_OF_BRUSH_SIZE, SIZE, 0f, 1.1f, 1f + pr.startBlob, 1f, EasingFunction.Predefined.EASE_OUT)
        if (pr.pooling > 0f) out += b(BrushBehavior.Source.DISTANCE_TRAVELED_IN_MULTIPLES_OF_BRUSH_SIZE, SIZE, 0f, 1.4f, 1f + pr.pooling, 1f, EasingFunction.Predefined.EASE_OUT)
        // End: taper (Ink cannot tell a flicked end from a resting one: it always tapers).
        if (pr.taper < 1f) out += b(BrushBehavior.Source.DISTANCE_REMAINING_IN_MULTIPLES_OF_BRUSH_SIZE, SIZE, 0f, 4f, pr.taper, 1f, EasingFunction.Predefined.EASE_IN_OUT)
        // Density: the shared base plus the pressure-darkened core, as one opacity.
        if (pr.baseAlpha < 1f) {
            val core0 = 1f - pr.darkening
            out += b(BrushBehavior.Source.NORMALIZED_PRESSURE, OPACITY, 0f, 1f, pr.baseAlpha + (1f - pr.baseAlpha) * core0, 1f)
            if (pr.startBlob > 0f || pr.pooling > 0f) {
                // Darker where the start blob or pool is (opacity cannot exceed 1, so this lifts the
                // pressure-lowered density back up near the start).
                out += b(BrushBehavior.Source.DISTANCE_TRAVELED_IN_MULTIPLES_OF_BRUSH_SIZE, OPACITY, 0f, 1.2f, 1f / (pr.baseAlpha + (1f - pr.baseAlpha) * core0), 1f)
            }
            if (pr.skip > 0f) {
                // Skips: Ink has no per-section randomness; very fast movement fades the line evenly.
                out += b(BrushBehavior.Source.SPEED_IN_MULTIPLES_OF_BRUSH_SIZE_PER_SECOND, OPACITY, InkPens.SKIP_SPEED / perSize, InkPens.SKIP_FULL_SPEED / perSize, 1f, 1f - 0.35f * pr.skip * (1f - pr.baseAlpha))
            }
            if (pr.flow > 0f) {
                // Flow variation: Ink's noise over distance (seeded per pen, not per stroke).
                out += BrushBehavior(
                    listOf(
                        BrushBehavior.TargetNode(
                            OPACITY, 1f, 1f - pr.flow * (1f - pr.baseAlpha),
                            BrushBehavior.NoiseNode(def.id.hashCode(), BrushBehavior.DampingSource.DISTANCE_IN_MULTIPLES_OF_BRUSH_SIZE, 6f),
                        ),
                    ),
                )
            }
        }
        val tip = if (pr.nibThin < 1f) {
            BrushTip(scaleX = 1f, scaleY = pr.nibThin, rotationDegrees = pr.nibAngle, behaviors = out)
        } else {
            BrushTip(behaviors = out)
        }
        return BrushFamily(coats = listOf(BrushCoat(tip, BrushPaint())), clientBrushFamilyId = "anotelly:${def.id}:v${pr.version}:${pr.hashCode()}:${feel.hashCode()}")
    }

    /** Ink brush for [spec], sized for a coordinate space with [unitsPerPageUnit]. */
    fun brush(spec: BrushSpec, unitsPerPageUnit: Float, epsilon: Float): Brush {
        // The device's pressure settings are folded into the feel the family is built from.
        val feel = spec.feel.onDevice(DevicePressure.curve, DevicePressure.strength)
        return Brush.createWithColorIntArgb(
            family = if (BrushIds.isInk(spec.brushId)) inkFamily(spec.copy(feel = feel)) else family(spec.brushId, feel),
            colorIntArgb = colorFor(spec),
            size = (spec.baseWidth * unitsPerPageUnit).coerceAtLeast(0.01f),
            epsilon = epsilon,
        )
    }

    /** Tool type stored in Ink batches rebuilt from the model. */
    private fun toolFor(brushId: String) =
        if (brushId == BrushIds.MARKER) InputToolType.TOUCH else InputToolType.STYLUS

    /** Builds an Ink stroke in page units from a model stroke (for the dry layer). */
    fun toInk(stroke: Stroke): InkStroke {
        val p = stroke.points
        val batch = MutableStrokeInputBatch()
        val tool = toolFor(stroke.brush.brushId)
        var lastT = 0L
        // Ink without times (made by another program or device) would be drawn as a single dot.
        val timeless = p.size > 1 && p.timeMs(p.size - 1) <= 0
        for (i in 0 until p.size) {
            val t = if (timeless) i * 4L else maxOf(lastT, p.timeMs(i).toLong())
            lastT = t
            batch.add(
                tool, p.x(i), p.y(i), t, StrokeInput.NO_STROKE_UNIT_LENGTH,
                p.pressure(i).coerceIn(0f, 1f),
                p.tilt(i).coerceIn(0f, MAX_TILT),
                p.azimuth(i).coerceIn(0f, MAX_ORIENTATION),
            )
        }
        return InkStroke(brush(stroke.brush, 1f, PAGE_EPSILON), batch)
    }

    /**
     * Converts a finished live stroke (screen px) into a model stroke in page units.
     * [toPageX]/[toPageY] map screen px to page units; [scale] is px per page unit.
     */
    fun fromInk(ink: InkStroke, spec: BrushSpec, toPageX: (Float) -> Float, toPageY: (Float) -> Float): Stroke {
        val inputs = ink.inputs
        val b = StrokePoints.Builder(inputs.size)
        val input = StrokeInput()
        val t0 = if (inputs.size > 0) inputs.populate(0, input).elapsedTimeMillis else 0L
        for (i in 0 until inputs.size) {
            inputs.populate(i, input)
            b.add(
                toPageX(input.x), toPageY(input.y),
                if (input.hasPressure) input.pressure else 1f,
                if (input.hasTilt) input.tiltRadians else 0f,
                if (input.hasOrientation) input.orientationRadians else 0f,
                (input.elapsedTimeMillis - t0).toInt(),
            )
        }
        return Stroke(newId(), spec, b.build())
    }
}

/** Ink strokes for model strokes, built once and reused (meshes are expensive). Thread-safe. */
class InkStrokeCache {
    private class Entry(val model: Stroke, val ink: InkStroke)
    private val map = ConcurrentHashMap<String, Entry>()

    private val failed = ConcurrentHashMap.newKeySet<Stroke>()

    /**
     * Returns the Ink stroke, or null if Ink rejects the data (e.g. a file from a newer or
     * buggy writer). Such a stroke is not drawn but stays in the notebook untouched.
     */
    fun get(stroke: Stroke): InkStroke? {
        val e = map[stroke.id]
        if (e != null && e.model === stroke) return e.ink
        if (stroke in failed) return null
        return try {
            InkConversion.toInk(stroke).also { map[stroke.id] = Entry(stroke, it) }
        } catch (ex: RuntimeException) {
            failed += stroke
            null
        }
    }

    fun put(stroke: Stroke, ink: InkStroke) { map[stroke.id] = Entry(stroke, ink) }

    /** Builds missing entries (call off the UI thread). */
    fun warm(strokes: Iterable<Stroke>) { for (s in strokes) get(s) }

    fun retainOnly(ids: Set<String>) { map.keys.retainAll(ids) }
}

/**
 * The pencil's paper grain: a white tile whose alpha varies, generated once (no image assets).
 * Ink asks for it by [InkConversion.GRAIN_TEXTURE_ID] from the renderer and the live view.
 */
object PencilGrain : androidx.ink.brush.TextureBitmapStore {
    private val bitmap: android.graphics.Bitmap by lazy {
        val n = 64
        val pixels = IntArray(n * n)
        val rnd = java.util.Random(7)
        for (i in pixels.indices) {
            val a = 110 + rnd.nextInt(146) // 43–100 % coverage
            pixels[i] = (a shl 24) or 0xFFFFFF
        }
        android.graphics.Bitmap.createBitmap(pixels, n, n, android.graphics.Bitmap.Config.ARGB_8888)
    }

    override fun get(clientTextureId: String): android.graphics.Bitmap? =
        if (clientTextureId == InkConversion.GRAIN_TEXTURE_ID) bitmap else null
}
