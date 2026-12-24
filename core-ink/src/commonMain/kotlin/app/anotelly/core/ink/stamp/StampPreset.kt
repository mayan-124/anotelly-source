package app.anotelly.core.ink.stamp

import app.anotelly.core.model.BrushIds
import kotlin.math.pow

/*
 * Stamp-based brushes (docs/features/brush-engine.md).
 *
 * A stroke is drawn as a row of overlapping "dabs" (stamps of a small tip image) placed along
 * the path. Every dab gets its own size, opacity, position offset, angle and grain strength,
 * computed from the pen's pressure, speed and tilt at that point, so the mark changes along the
 * stroke the way a real brush, pencil or chalk does. Presets are plain parameter sets: no code
 * per brush. All presets are original parameter sets.
 */

/**
 * How an input changes a value: the value is multiplied by
 * `(1 - pressure + pressure * p) * (1 + speed * s) * (1 + tilt * t)`, with `p`, `s` and `t` each
 * 0..1 (p after the preset's pressure curve, s = speed / [StampPreset.speedRef], t = tilt / 90°).
 *
 * - [pressure] 0..1: 0 = ignores pressure, 1 = proportional to pressure.
 * - [speed] -1..1 (more for scatter): negative = smaller when fast, positive = larger.
 * - [tilt] -1..3: negative = smaller when the pen lies over, positive = larger.
 */
data class Dynamics(val pressure: Float = 0f, val speed: Float = 0f, val tilt: Float = 0f) {
    fun factor(p: Float, s: Float, t: Float): Float {
        val fp = 1f - pressure + pressure * p
        val fs = 1f + speed * s
        val ft = 1f + tilt * t
        return (fp * fs * ft).coerceAtLeast(0f)
    }

    companion object {
        val None = Dynamics()
    }
}

/** The tip image each dab stamps. Generated procedurally (see [TipMasks]), no image assets. [code] is stored in files. */
enum class TipShape(val code: Int, val label: String) {
    /** A disc with a soft edge; [StampPreset.hardness] sets how soft. */
    Round(0, "Round"),
    /** A small disc broken up by fine speckle, like a graphite point. */
    Graphite(1, "Graphite"),
    /** An irregular, broken blob: the side of a chalk stick. */
    Chalk(2, "Chalk"),
    /** A flat brush seen from above: parallel bristle streaks with ragged ends. */
    Bristles(3, "Bristles"),
    /** A soft cone of fine droplets (airbrush). */
    Spray(4, "Spray"),
    /** A wet blot with a darker rim where pigment pools. */
    Wash(5, "Wash");

    companion object {
        fun fromCode(c: Int): TipShape = entries.firstOrNull { it.code == c } ?: Round
    }
}

/**
 * A brush preset: everything that decides the look, as numbers. All sizes are in page units
 * (points), so a stroke looks the same at every zoom level; the renderer only scales.
 */
data class StampPreset(
    /** The brush id this preset draws ([BrushIds] `stamp.*`). */
    val id: String,
    val label: String,
    val tip: TipShape,
    /** Dab diameter at full pressure, in page units (a stroke's width overrides it). */
    val size: Float,
    /** Version of the built-in preset (stored with every stroke; see [StampPresets]). */
    val version: Int = 1,
    /** Edge softness of the round tip: 1 = hard edge, 0 = fully soft. */
    val hardness: Float = 0.8f,
    /** Distance between dabs, as a fraction of the dab diameter (0.05 = dense, 1 = touching). */
    val spacing: Float = 0.1f,
    /** Opacity of one dab (flow). Dabs build up within a stroke. */
    val flow: Float = 1f,
    /** Opacity cap of the whole stroke over the page. */
    val opacity: Float = 1f,
    /** Random offset of each dab, as a fraction of its diameter (0 = on the path). */
    val scatter: Float = 0f,
    /** Random size change of each dab, 0..1. */
    val sizeJitter: Float = 0f,
    /** Random opacity change of each dab, 0..1. */
    val flowJitter: Float = 0f,
    /** Tip angle in degrees (for non-round tips). */
    val angleDeg: Float = 0f,
    /** Random angle change of each dab, in degrees. */
    val angleJitterDeg: Float = 0f,
    /** The tip turns with the stroke direction (flat brushes), instead of a fixed angle. */
    val followDirection: Boolean = false,
    /** Width / height of the tip, 0..1 (1 = round). */
    val roundness: Float = 1f,
    /** How much tilt flattens the tip (it then points along the pen's azimuth), 0..1. */
    val tiltFlatten: Float = 0f,
    /** Paper grain: 0 = none, 1 = only the grain's peaks take colour. */
    val grain: Float = 0f,
    /** Grain cell size in page units (fixed to the page, so the grain does not slide). */
    val grainScale: Float = 1.5f,
    /** How much pressing harder fills the grain in (pencil): 0..1. */
    val grainPressureFill: Float = 0f,
    /** Pressure response curve exponent: 1 linear, < 1 softer, > 1 firmer. */
    val pressureCurve: Float = 1f,
    /** Speed (page units per second) that counts as "fast" (s = 1). */
    val speedRef: Float = 900f,
    /** Smoothing of the measured speed, in ms (higher = calmer). */
    val speedSmoothingMs: Float = 40f,
    val sizeDyn: Dynamics = Dynamics(pressure = 0.8f),
    val flowDyn: Dynamics = Dynamics.None,
    val scatterDyn: Dynamics = Dynamics.None,
    /**
     * Streaks, 0..1: the load across the tip (bristles, or striation in a pencil) varies along the
     * stroke, so parts of the tip run dry and fill again at different places.
     */
    val streaks: Float = 0f,
    /** How far along the stroke a streak's load changes, in page units. */
    val streakLength: Float = 18f,
) {
    fun curve(p: Float): Float {
        val c = p.coerceIn(0f, 1f)
        return if (pressureCurve == 1f) c else c.pow(pressureCurve)
    }

    operator fun get(p: StampParam): Float = when (p) {
        StampParam.Hardness -> hardness
        StampParam.Spacing -> spacing
        StampParam.Flow -> flow
        StampParam.Opacity -> opacity
        StampParam.Scatter -> scatter
        StampParam.SizeJitter -> sizeJitter
        StampParam.FlowJitter -> flowJitter
        StampParam.Angle -> angleDeg
        StampParam.AngleJitter -> angleJitterDeg
        StampParam.FollowDirection -> if (followDirection) 1f else 0f
        StampParam.Roundness -> roundness
        StampParam.TiltFlatten -> tiltFlatten
        StampParam.Grain -> grain
        StampParam.GrainScale -> grainScale
        StampParam.GrainPressureFill -> grainPressureFill
        StampParam.PressureCurve -> pressureCurve
        StampParam.SpeedRef -> speedRef
        StampParam.SpeedSmoothing -> speedSmoothingMs
        StampParam.SizePressure -> sizeDyn.pressure
        StampParam.SizeSpeed -> sizeDyn.speed
        StampParam.SizeTilt -> sizeDyn.tilt
        StampParam.FlowPressure -> flowDyn.pressure
        StampParam.FlowSpeed -> flowDyn.speed
        StampParam.FlowTilt -> flowDyn.tilt
        StampParam.ScatterPressure -> scatterDyn.pressure
        StampParam.ScatterSpeed -> scatterDyn.speed
        StampParam.ScatterTilt -> scatterDyn.tilt
        StampParam.Tip -> tip.code.toFloat()
        StampParam.Streaks -> streaks
        StampParam.StreakLength -> streakLength
    }

    /** A copy with [p] set to [value] (clamped to the parameter's range; NaN is ignored). */
    fun with(p: StampParam, value: Float): StampPreset {
        if (!value.isFinite()) return this
        val v = value.coerceIn(p.min, p.max)
        return when (p) {
            StampParam.Hardness -> copy(hardness = v)
            StampParam.Spacing -> copy(spacing = v)
            StampParam.Flow -> copy(flow = v)
            StampParam.Opacity -> copy(opacity = v)
            StampParam.Scatter -> copy(scatter = v)
            StampParam.SizeJitter -> copy(sizeJitter = v)
            StampParam.FlowJitter -> copy(flowJitter = v)
            StampParam.Angle -> copy(angleDeg = v)
            StampParam.AngleJitter -> copy(angleJitterDeg = v)
            StampParam.FollowDirection -> copy(followDirection = v >= 0.5f)
            StampParam.Roundness -> copy(roundness = v)
            StampParam.TiltFlatten -> copy(tiltFlatten = v)
            StampParam.Grain -> copy(grain = v)
            StampParam.GrainScale -> copy(grainScale = v)
            StampParam.GrainPressureFill -> copy(grainPressureFill = v)
            StampParam.PressureCurve -> copy(pressureCurve = v)
            StampParam.SpeedRef -> copy(speedRef = v)
            StampParam.SpeedSmoothing -> copy(speedSmoothingMs = v)
            StampParam.SizePressure -> copy(sizeDyn = sizeDyn.copy(pressure = v))
            StampParam.SizeSpeed -> copy(sizeDyn = sizeDyn.copy(speed = v))
            StampParam.SizeTilt -> copy(sizeDyn = sizeDyn.copy(tilt = v))
            StampParam.FlowPressure -> copy(flowDyn = flowDyn.copy(pressure = v))
            StampParam.FlowSpeed -> copy(flowDyn = flowDyn.copy(speed = v))
            StampParam.FlowTilt -> copy(flowDyn = flowDyn.copy(tilt = v))
            StampParam.ScatterPressure -> copy(scatterDyn = scatterDyn.copy(pressure = v))
            StampParam.ScatterSpeed -> copy(scatterDyn = scatterDyn.copy(speed = v))
            StampParam.ScatterTilt -> copy(scatterDyn = scatterDyn.copy(tilt = v))
            StampParam.Tip -> copy(tip = TipShape.fromCode(kotlin.math.round(v).toInt()))
            StampParam.Streaks -> copy(streaks = v)
            StampParam.StreakLength -> copy(streakLength = v)
        }
    }

    /** This preset with [params] (by [StampParam.key]) applied; unknown keys are skipped. */
    fun withParams(params: Map<Int, Float>): StampPreset {
        var p = this
        for ((k, v) in params) StampParam.byKey(k)?.let { p = p.with(it, v) }
        return p
    }

    /** The parameters of this preset that differ from [base], by key (what a stroke stores). */
    fun diff(base: StampPreset): Map<Int, Float> {
        val out = LinkedHashMap<Int, Float>()
        for (p in StampParam.entries) if (this[p] != base[p]) out[p.key] = this[p]
        return out
    }
}

/**
 * Every preset value a stroke or a saved preset can change, with its stable [key] (stored in
 * files: never renumber) and its allowed range. Size is the stroke's width, not a parameter.
 */
enum class StampParam(val key: Int, val label: String, val min: Float, val max: Float) {
    Hardness(1, "Hardness", 0f, 1f),
    Spacing(2, "Spacing", 0.02f, 1.5f),
    Flow(3, "Flow", 0.01f, 1f),
    Opacity(4, "Opacity cap", 0.05f, 1f),
    Scatter(5, "Scatter", 0f, 2f),
    SizeJitter(6, "Size jitter", 0f, 1f),
    FlowJitter(7, "Flow jitter", 0f, 1f),
    Angle(8, "Tip angle", -180f, 180f),
    AngleJitter(9, "Angle jitter", 0f, 180f),
    FollowDirection(10, "Tip follows the stroke", 0f, 1f),
    Roundness(11, "Roundness", 0.05f, 1f),
    TiltFlatten(12, "Tilt flattens the tip", 0f, 1f),
    Grain(13, "Grain strength", 0f, 1f),
    GrainScale(14, "Grain cell size", 0.2f, 8f),
    GrainPressureFill(15, "Pressure fills the grain", 0f, 1f),
    PressureCurve(16, "Pressure curve", 0.3f, 3f),
    SpeedRef(17, "Fast speed", 100f, 4000f),
    SpeedSmoothing(18, "Speed smoothing", 5f, 200f),
    SizePressure(19, "Size: pressure", 0f, 1f),
    SizeSpeed(20, "Size: speed", -1f, 1f),
    SizeTilt(21, "Size: tilt", -1f, 3f),
    FlowPressure(22, "Flow: pressure", 0f, 1f),
    FlowSpeed(23, "Flow: speed", -1f, 1f),
    FlowTilt(24, "Flow: tilt", -1f, 1f),
    ScatterPressure(25, "Scatter: pressure", 0f, 1f),
    ScatterSpeed(26, "Scatter: speed", -1f, 3f),
    ScatterTilt(27, "Scatter: tilt", -1f, 3f),
    Tip(28, "Tip shape", 0f, 5f),
    Streaks(29, "Streaks", 0f, 1f),
    StreakLength(30, "Streak length", 1f, 200f);

    companion object {
        fun byKey(k: Int): StampParam? = entries.firstOrNull { it.key == k }
    }
}

/**
 * The built-in presets, by brush id, with every version that ever shipped. A stroke stores
 * the version it was drawn with, so tuning a preset (a new version) never restyles old notes.
 *
 * Rule: never edit a version that has shipped. To change a preset, append a new version to its
 * list; [latest] picks it for new strokes.
 */
object StampPresets {
    /** Soft round brush: size and opacity follow pressure; fast strokes thin out a little. */
    val round = StampPreset(
        id = BrushIds.STAMP_ROUND, label = "Round brush", tip = TipShape.Round, size = 9f,
        hardness = 0.55f, spacing = 0.08f, flow = 0.35f, opacity = 1f,
        sizeDyn = Dynamics(pressure = 0.85f, speed = -0.25f),
        flowDyn = Dynamics(pressure = 0.7f),
        pressureCurve = 0.8f,
    )

    /**
     * Graphite pencil: fine speckled point over multi-octave paper tooth. Pressure darkens it
     * and fills the tooth; tilt shades wide and light; a faint striation runs along the stroke.
     */
    val pencil = StampPreset(
        id = BrushIds.STAMP_PENCIL, label = "Graphite pencil", tip = TipShape.Graphite, size = 2.2f,
        hardness = 0.75f, spacing = 0.1f, flow = 0.8f, opacity = 0.95f,
        sizeJitter = 0.12f, flowJitter = 0.35f, angleJitterDeg = 180f,
        roundness = 1f, tiltFlatten = 0.85f,
        grain = 0.7f, grainScale = 0.7f, grainPressureFill = 0.55f,
        sizeDyn = Dynamics(pressure = 0.3f, tilt = 3f),
        flowDyn = Dynamics(pressure = 0.75f, speed = -0.2f, tilt = -0.2f),
        pressureCurve = 1.15f,
        streaks = 0.3f, streakLength = 7f,
    )

    /** Chalk: big broken tip that skips over the paper grain; scatter grows with speed. */
    val chalk = StampPreset(
        id = BrushIds.STAMP_CHALK, label = "Chalk", tip = TipShape.Chalk, size = 12f,
        hardness = 0.9f, spacing = 0.12f, flow = 0.45f, opacity = 0.95f,
        scatter = 0.08f, sizeJitter = 0.15f, flowJitter = 0.3f, angleJitterDeg = 180f,
        grain = 0.85f, grainScale = 1.6f, grainPressureFill = 0.35f,
        sizeDyn = Dynamics(pressure = 0.5f, tilt = 0.8f),
        flowDyn = Dynamics(pressure = 0.8f),
        scatterDyn = Dynamics(speed = 1.5f),
    )

    /**
     * Flat paint: a bristle brush that turns with the stroke; pressure spreads it, speed dries
     * it out, and bristles run dry and refill at different places along the stroke.
     */
    val paint = StampPreset(
        id = BrushIds.STAMP_PAINT, label = "Flat paint", tip = TipShape.Bristles, size = 14f,
        hardness = 0.9f, spacing = 0.05f, flow = 0.34f, opacity = 1f,
        scatter = 0.03f, sizeJitter = 0.06f, flowJitter = 0.25f, angleJitterDeg = 7f,
        followDirection = true, angleDeg = 90f, roundness = 0.45f,
        grain = 0.25f, grainScale = 2.5f,
        sizeDyn = Dynamics(pressure = 0.6f),
        flowDyn = Dynamics(pressure = 0.5f, speed = -0.6f),
        pressureCurve = 0.9f,
        streaks = 0.85f, streakLength = 16f,
    )

    /** Soft airbrush: a wide cone with very low flow that builds up where you linger. */
    val airbrush = StampPreset(
        id = BrushIds.STAMP_AIRBRUSH, label = "Soft airbrush", tip = TipShape.Spray, size = 26f,
        hardness = 0.2f, spacing = 0.06f, flow = 0.1f, opacity = 0.9f,
        scatter = 0.04f, sizeJitter = 0.05f, flowJitter = 0.15f, angleJitterDeg = 180f,
        sizeDyn = Dynamics(pressure = 0.35f, tilt = 0.6f),
        flowDyn = Dynamics(pressure = 0.95f, speed = -0.5f),
        pressureCurve = 1.1f, speedRef = 700f,
    )

    /**
     * Ink wash: wet, irregular blots with a darker rim where pigment pools, granulating into the
     * paper; pressing harder spreads more water, moving fast leaves a drier, broken trail.
     */
    val inkWash = StampPreset(
        id = BrushIds.STAMP_INKWASH, label = "Ink wash", tip = TipShape.Wash, size = 16f,
        hardness = 0.75f, spacing = 0.08f, flow = 0.2f, opacity = 0.8f,
        scatter = 0.03f, sizeJitter = 0.1f, flowJitter = 0.15f, angleJitterDeg = 180f,
        grain = 0.4f, grainScale = 1.3f, grainPressureFill = 0.2f,
        sizeDyn = Dynamics(pressure = 0.7f, speed = -0.2f, tilt = 0.5f),
        flowDyn = Dynamics(pressure = 0.5f, speed = -0.45f),
        pressureCurve = 0.85f,
        streaks = 0.15f, streakLength = 30f,
    )

    /** Every version of every built-in preset. Never edit a shipped version: add one. */
    val registry = StampPresetRegistry(listOf(round, pencil, chalk, paint, airbrush, inkWash))

    /** The newest version of each built-in preset, in picker order. */
    val all: List<StampPreset> get() = BrushIds.STAMP_ALL.map { latest(it) }

    /** Newest version of [brushId]'s preset (unknown ids: the round brush). */
    fun latest(brushId: String): StampPreset = registry.latest(brushId)

    /**
     * Version [version] of [brushId]'s preset. A version newer than this app knows (a file from a
     * newer app) falls back to the newest one known; unknown ids to the round brush.
     */
    fun version(brushId: String, version: Int): StampPreset = registry.version(brushId, version)
}

/** Built-in presets by brush id, every version kept (see [StampPresets]). */
class StampPresetRegistry(presets: List<StampPreset>) {
    private val versions: Map<String, List<StampPreset>> = presets.groupBy { it.id }.mapValues { e -> e.value.sortedBy { it.version } }
    private val fallback = versions[BrushIds.STAMP_ROUND]?.last() ?: presets.first()

    fun latest(brushId: String): StampPreset = versions[brushId]?.last() ?: fallback

    fun version(brushId: String, version: Int): StampPreset {
        val list = versions[brushId] ?: return fallback
        return list.lastOrNull { it.version <= version } ?: list.first()
    }
}
