package app.anotelly.core.model

import kotlin.math.max
import kotlin.math.min
import kotlin.random.Random

/** Random 128-bit id as 32 lowercase hex chars. Ids are opaque strings in the file format. */
fun newId(random: Random = Random.Default): String {
    val bytes = random.nextBytes(16)
    val sb = StringBuilder(32)
    for (b in bytes) {
        val v = b.toInt() and 0xFF
        sb.append(HEX[v ushr 4]).append(HEX[v and 0xF])
    }
    return sb.toString()
}

private val HEX = "0123456789abcdef".toCharArray()

/** Page size in page units. One page unit = one PDF point (1/72 inch). */
data class PageSize(val width: Float, val height: Float) {
    companion object {
        val A4 = PageSize(595f, 842f)
        val Letter = PageSize(612f, 792f)
    }
}

/** Page background template. Unknown ids read as [Blank] (readers ignore what they do not know). */
enum class Template(val id: String, val label: String) {
    Blank("blank", "Blank"), Lined("lined", "Lined"), Grid("grid", "Grid"), Dotted("dotted", "Dotted"),
    // Batch B (format 2). A version 1 reader shows these as blank.
    Cornell("cornell", "Cornell"), Planner("planner", "Planner"), Music("music", "Music"), Graph("graph", "Graph"),
    /** An imported image or PDF page: the page's [PageInfo.background] asset. */
    Custom("custom", "Custom"),
    Checklist("checklist", "Checklist / to-do"),
    Isometric("isometric", "Isometric dot grid"),
    Meeting("meeting", "Meeting notes"),
    // December 2026: more paper. Readers that do not know these ids show blank paper.
    Narrow("narrow", "Narrow lines"),
    Practice("practice", "Writing practice"),
    Hexagon("hexagon", "Hexagons"),
    Daily("daily", "Daily planner"),
    Habit("habit", "Habit tracker"),
    Storyboard("storyboard", "Storyboard");

    companion object {
        fun fromId(id: String?): Template = entries.firstOrNull { it.id == id } ?: Blank

        /** The built-in templates by what they are for, for pickers. Every built-in one is in exactly one group. */
        val groups: List<Pair<String, List<Template>>> = listOf(
            "Writing" to listOf(Blank, Lined, Narrow, Cornell, Practice), "Grids" to listOf(Grid, Dotted, Graph, Isometric, Hexagon),
            "Planning" to listOf(Checklist, Daily, Planner, Habit, Meeting), "Creative" to listOf(Music, Storyboard),
        )

        /** The built-in templates, in picker order. */
        val builtIn: List<Template> get() = entries.filter { it != Custom }
    }
}

/**
 * Stable brush ids stored in files. Brush behaviour is defined in code (core-ink and the
 * platform renderers); a file stores only the id and parameters.
 */
object BrushIds {
    const val PEN = "pen"
    const val FOUNTAIN = "fountain"
    const val PENCIL = "pencil"
    const val MARKER = "marker"
    const val HIGHLIGHTER = "highlighter"
    const val BALLPOINT = "ballpoint"
    const val BRUSH = "brush"
    const val CALLIGRAPHY = "calligraphy"

    // Stamp brushes (brush engine, part 1). Drawn from dabs by core-ink's stamp engine; each
    // stroke also stores its preset ([StampSpec]). Older readers draw them as `pen`.
    const val STAMP_ROUND = "stamp.round"
    const val STAMP_PENCIL = "stamp.pencil"
    const val STAMP_CHALK = "stamp.chalk"
    const val STAMP_PAINT = "stamp.paint"
    const val STAMP_AIRBRUSH = "stamp.airbrush"
    const val STAMP_INKWASH = "stamp.inkwash"

    /** The stamp brushes, in picker order. */
    val STAMP_ALL = listOf(STAMP_PENCIL, STAMP_ROUND, STAMP_INKWASH, STAMP_PAINT, STAMP_CHALK, STAMP_AIRBRUSH)

    /** True for every `stamp.*` id, including ones from newer apps. */
    fun isStamp(id: String): Boolean = id.startsWith("stamp.")

    // Ink pens (pen types, 2026-12): vector pens that behave like their real counterparts. New
    // strokes use these ids; strokes with the old `ballpoint`, `fountain` and `pen` ids keep
    // their old look. Each stroke also stores its preset version ([InkSpec]). Older readers
    // draw them as `pen`.
    const val INK_BALLPOINT = "ink.ballpoint"
    const val INK_FOUNTAIN = "ink.fountain"
    const val INK_PEN = "ink.pen"

    /** The ink pens, in toolbar order. */
    val INK_ALL = listOf(INK_BALLPOINT, INK_PEN, INK_FOUNTAIN)

    /** True for every `ink.*` id, including ones from newer apps. */
    fun isInk(id: String): Boolean = id.startsWith("ink.")

    /** The pen that replaced an old pen id in the toolbar (old strokes keep the old id). */
    fun current(id: String): String = when (id) {
        BALLPOINT -> INK_BALLPOINT
        FOUNTAIN -> INK_FOUNTAIN
        PEN -> INK_PEN
        else -> id
    }
}

/**
 * What a stroke was drawn with. [baseWidth] is in page units. [feel] holds the pen settings
 * that change the stroke's shape and are kept with it, so later changes to the pen do not
 * restyle what was written.
 */
data class BrushSpec(
    val brushId: String,
    val colorArgb: Int,
    val baseWidth: Float,
    val feel: StrokeFeel = StrokeFeel.Default,
    /** Stamp brushes only ([BrushIds.isStamp]): the preset the stroke was drawn with. */
    val stamp: StampSpec? = null,
    /** Ink pens only ([BrushIds.isInk]): the preset version and the user's Advanced values. */
    val ink: InkSpec? = null,
    val highlighterTip: HighlighterTip = HighlighterTip.Round,
)

/**
 * The preset of an ink-pen stroke (pen types), stored as stroke extension 3, so tuning the
 * preset or the pen's Advanced values later never restyles the stroke. The look is the
 * built-in preset [version] of the stroke's brush id with [params] (by parameter key) applied.
 */
data class InkSpec(val version: Int = 1, val params: Map<Int, Float> = emptyMap())

/** No extension in old files means round caps. Codes are independent of enum order. */
enum class HighlighterTip(val code: Int) { Round(0), Chisel(1), Square(2) }

/**
 * The preset of a stamp-brush stroke (brush engine), stored as stroke extension 2, so changing
 * the preset later never restyles the stroke. The look is the built-in preset [version] of the
 * stroke's brush id with [params] (the user's changes, by parameter key) applied; the size is
 * the stroke's width.
 *
 * - [name]: what the user called the preset (shown in the app; does not change the look).
 * - [seed]: the stroke's random seed, taken from its id when it was made and kept when the
 *   stroke is moved (which gives it a new id).
 * - [frame]: maps today's page position of the stroke back to where it was drawn (moves,
 *   scales and turns with the lasso), so its grain and tip angle move with it.
 * - [start]: for a piece of a partly erased or cut stroke, where the dab placement carries on
 *   from, so the piece keeps exactly the dabs it had.
 */
data class StampSpec(
    val name: String,
    val version: Int = 1,
    val seed: Long = 0L,
    val params: Map<Int, Float> = emptyMap(),
    val frame: Affine = Affine.Identity,
    val start: StampStart? = null,
) {
    /** The same preset after the stroke itself was moved by [t]. */
    fun transformed(t: Affine): StampSpec = copy(frame = frame.after(t.inverse()))
}

/** Dab placement state at the first point of a stroke piece (see [StampSpec.start]). */
data class StampStart(val rng: Long, val toNext: Float, val speed: Float, val dirX: Float, val dirY: Float, val travel: Float)

/**
 * Per-stroke pen feel (batch C pen settings), stored as stroke extension 1.
 * - [sensitivity]: how much pressure changes the width; 0 = constant, 1 = the brush's own range,
 *   up to 1.5.
 * - [curve]: pressure-curve exponent; 1 = linear, below 1 softer, above 1 firmer (0.4..2.5).
 * - [tilt]: how much stylus tilt widens the line, 0..1.
 * - [tip]: width at the stroke's ends as a fraction of its body; 1 = blunt, lower tapers (0.1..1).
 */
data class StrokeFeel(val sensitivity: Float = 1f, val curve: Float = 1f, val tilt: Float = 0f, val tip: Float = 1f) {
    val isDefault: Boolean get() = this == Default

    /** The same feel with every value inside its allowed range (files may hold anything). */
    fun clamped() = StrokeFeel(
        sensitivity.finiteOr(1f).coerceIn(0f, 1.5f),
        curve.finiteOr(1f).coerceIn(0.4f, 2.5f),
        tilt.finiteOr(0f).coerceIn(0f, 1f),
        tip.finiteOr(1f).coerceIn(0.1f, 1f),
    )

    companion object {
        val Default = StrokeFeel()
        private fun Float.finiteOr(d: Float) = if (isFinite()) this else d
    }
}

data class Rect(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    val width get() = right - left
    val height get() = bottom - top
    fun intersects(o: Rect) = left <= o.right && o.left <= right && top <= o.bottom && o.top <= bottom
    fun inflate(d: Float) = Rect(left - d, top - d, right + d, bottom + d)
    fun contains(x: Float, y: Float) = x in left..right && y in top..bottom
}

/** Quantisation steps used by the file format. Points are snapped to these on creation, so a
 *  stroke in memory is always exactly what a save and reload will give back. */
object Quantization {
    /** Positions: 1/100 page unit. */
    const val POSITION = 100f
    /** Pressure 0..1: 1/10000. */
    const val PRESSURE = 10000f
    /** Tilt and azimuth in radians: 1/10000 rad. */
    const val ANGLE = 10000f

    fun q(v: Float, step: Float): Int = kotlin.math.round(v * step).toInt()
}

/**
 * Points of one stroke, stored column-wise in primitive arrays (no per-point objects).
 * x, y in page units; pressure 0..1 (raw, before the pressure curve); tilt and azimuth in
 * radians; time in ms from the stroke start. Immutable; build with [Builder].
 */
class StrokePoints private constructor(
    private val qx: IntArray,
    private val qy: IntArray,
    private val qp: IntArray,
    private val qTilt: IntArray,
    private val qAz: IntArray,
    private val t: IntArray,
) {
    val size: Int get() = qx.size
    fun x(i: Int): Float = qx[i] / Quantization.POSITION
    fun y(i: Int): Float = qy[i] / Quantization.POSITION
    fun pressure(i: Int): Float = qp[i] / Quantization.PRESSURE
    fun tilt(i: Int): Float = qTilt[i] / Quantization.ANGLE
    fun azimuth(i: Int): Float = qAz[i] / Quantization.ANGLE
    fun timeMs(i: Int): Int = t[i]

    internal fun rawX(i: Int) = qx[i]
    internal fun rawY(i: Int) = qy[i]
    internal fun rawP(i: Int) = qp[i]
    internal fun rawTilt(i: Int) = qTilt[i]
    internal fun rawAz(i: Int) = qAz[i]

    /** Points [from] until [to]; times are re-based so the first kept point is at 0 ms. */
    fun slice(from: Int, to: Int): StrokePoints {
        val base = if (from < to) t[from] else 0
        return StrokePoints(
            qx.copyOfRange(from, to), qy.copyOfRange(from, to), qp.copyOfRange(from, to),
            qTilt.copyOfRange(from, to), qAz.copyOfRange(from, to),
            IntArray(to - from) { t[from + it] - base },
        )
    }

    /** Returns a copy moved by (dx, dy) page units. */
    fun translated(dx: Float, dy: Float): StrokePoints {
        val b = Builder(size)
        for (i in 0 until size) b.add(x(i) + dx, y(i) + dy, pressure(i), tilt(i), azimuth(i), t[i])
        return b.build()
    }

    // Drawing asks for the bounds of every stroke on screen every frame; the points never change, so they are worked out once.
    private var cachedBounds: Rect? = null

    fun bounds(): Rect = cachedBounds ?: computeBounds().also { cachedBounds = it }

    private fun computeBounds(): Rect {
        if (size == 0) return Rect(0f, 0f, 0f, 0f)
        var l = Int.MAX_VALUE; var tp = Int.MAX_VALUE; var r = Int.MIN_VALUE; var b = Int.MIN_VALUE
        for (i in 0 until size) {
            l = min(l, qx[i]); r = max(r, qx[i]); tp = min(tp, qy[i]); b = max(b, qy[i])
        }
        val s = Quantization.POSITION
        return Rect(l / s, tp / s, r / s, b / s)
    }

    override fun equals(other: Any?): Boolean =
        other is StrokePoints && qx.contentEquals(other.qx) && qy.contentEquals(other.qy) &&
            qp.contentEquals(other.qp) && qTilt.contentEquals(other.qTilt) &&
            qAz.contentEquals(other.qAz) && t.contentEquals(other.t)

    override fun hashCode(): Int {
        var h = qx.contentHashCode()
        h = 31 * h + qy.contentHashCode()
        h = 31 * h + qp.contentHashCode()
        h = 31 * h + t.contentHashCode()
        return h
    }

    override fun toString() = "StrokePoints(size=$size)"

    class Builder(capacity: Int = 64) {
        private var qx = IntArray(capacity)
        private var qy = IntArray(capacity)
        private var qp = IntArray(capacity)
        private var qTilt = IntArray(capacity)
        private var qAz = IntArray(capacity)
        private var t = IntArray(capacity)
        var size = 0
            private set

        fun add(x: Float, y: Float, pressure: Float, tilt: Float = 0f, azimuth: Float = 0f, timeMs: Int = 0): Builder {
            ensure(size + 1)
            qx[size] = Quantization.q(x, Quantization.POSITION)
            qy[size] = Quantization.q(y, Quantization.POSITION)
            qp[size] = Quantization.q(pressure.coerceIn(0f, 1f), Quantization.PRESSURE)
            qTilt[size] = Quantization.q(tilt, Quantization.ANGLE)
            qAz[size] = Quantization.q(azimuth, Quantization.ANGLE)
            t[size] = timeMs
            size++
            return this
        }

        internal fun addRaw(x: Int, y: Int, p: Int, tilt: Int, az: Int, timeMs: Int) {
            ensure(size + 1)
            qx[size] = x; qy[size] = y; qp[size] = p; qTilt[size] = tilt; qAz[size] = az; t[size] = timeMs
            size++
        }

        private fun ensure(n: Int) {
            if (n <= qx.size) return
            val c = max(n, qx.size * 2)
            qx = qx.copyOf(c); qy = qy.copyOf(c); qp = qp.copyOf(c)
            qTilt = qTilt.copyOf(c); qAz = qAz.copyOf(c); t = t.copyOf(c)
        }

        fun build() = StrokePoints(
            qx.copyOf(size), qy.copyOf(size), qp.copyOf(size),
            qTilt.copyOf(size), qAz.copyOf(size), t.copyOf(size),
        )
    }
}

data class Stroke(
    val id: String,
    val brush: BrushSpec,
    val points: StrokePoints,
    /** When the pen touched down, epoch ms; 0 = not recorded (strokes from older apps). */
    val startMs: Long = 0L,
    /** Group id (selection batch): strokes and elements sharing one id select and move together. */
    val group: String? = null,
) {
    /**
     * Bounds of the centre line, grown by the brush width (stamp brushes: by twice the width,
     * as tilt and scatter spread their dabs; core-ink's stamp renderer knows the exact extent).
     */
    fun bounds(): Rect = points.bounds().inflate(if (BrushIds.isStamp(brush.brushId)) brush.baseWidth * 2f else brush.baseWidth)
}

data class PageInfo(
    val id: String,
    val template: Template,
    val width: Float,
    val height: Float,
    /** Index into the notebook's PDF background, or null for a plain page. */
    val pdfPageIndex: Int? = null,
    /** Asset id of the image drawn as the paper when [template] is [Template.Custom] (format 2). */
    val background: String? = null,
    /** Paper colour (0xRRGGBB), or null for the app's normal paper (format minor 3). */
    val paper: Int? = null,
)

/** Reference to the notebook's PDF background file (stored next to the notebook). */
data class PdfRef(val file: String, val pageCount: Int)

data class NotebookMeta(
    val id: String,
    val title: String,
    val createdAt: Long,
    val modifiedAt: Long,
    val pageSize: PageSize = PageSize.A4,
    val defaultTemplate: Template = Template.Lined,
    val folderId: String? = null,
    val pdf: PdfRef? = null,
    /** Background asset for new pages when [defaultTemplate] is [Template.Custom] (format 2). */
    val defaultBackground: String? = null,
    /** Library tags (format 2). */
    val tags: List<String> = emptyList(),
    /** Marked as a favourite in the library (format 2). */
    val favorite: Boolean = false,
    /** The cover chosen for the shelf, "style:RRGGBB" ([CoverLook]), or null for the one picked from the id. Older apps ignore it. */
    val cover: String? = null,
    /** Paper colour of new pages (0xRRGGBB), or null for the normal paper. */
    val defaultPaper: Int? = null,
    /** Sound recordings by id, each as [app.anotelly.core.model.audio.Recording] JSON. */
    val audio: Map<String, String> = emptyMap(),
)

/** A file stored inside a notebook (format 2): an image for an image element or a custom page. */
class Asset private constructor(val id: String, val mime: String, private val held: ByteArray?, private val load: (() -> ByteArray)?) {
    constructor(id: String, mime: String, bytes: ByteArray) : this(id, mime, bytes, null)

    /** Sound is read from storage each time it is asked for (on the storage thread); everything else is in memory. */
    val bytes: ByteArray get() = held ?: load!!()
    val inMemory: Boolean get() = held != null

    companion object {
        fun lazy(id: String, mime: String, load: () -> ByteArray) = Asset(id, mime, null, load)
    }

    override fun equals(other: Any?) = other is Asset && id == other.id && mime == other.mime && (this === other || bytes.contentEquals(other.bytes))
    override fun hashCode() = id.hashCode()
    override fun toString() = "Asset($id, $mime, ${held?.size ?: "stored"} bytes)"
}
