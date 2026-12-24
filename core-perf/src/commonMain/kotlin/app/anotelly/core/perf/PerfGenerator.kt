package app.anotelly.core.perf

import app.anotelly.core.ink.InkPresets
import app.anotelly.core.model.Asset
import app.anotelly.core.model.BrushIds
import app.anotelly.core.model.BrushSpec
import app.anotelly.core.model.InkSpec
import app.anotelly.core.model.NotebookMeta
import app.anotelly.core.model.NotebookState
import app.anotelly.core.model.PageElement
import app.anotelly.core.model.PageInfo
import app.anotelly.core.model.PageSize
import app.anotelly.core.model.PdfRef
import app.anotelly.core.model.StampSpec
import app.anotelly.core.model.Stroke
import app.anotelly.core.model.StrokePoints
import app.anotelly.core.model.Template
import app.anotelly.core.model.format.NoteFormat
import app.anotelly.core.model.newId
import app.anotelly.core.model.oplog.MetaKeys
import app.anotelly.core.model.oplog.OpLogEntry
import app.anotelly.core.model.oplog.Operation
import app.anotelly.core.storage.NoteStore
import app.anotelly.core.storage.NotebookSummary
import app.anotelly.core.storage.SnapshotData
import kotlin.math.PI
import kotlin.math.sin
import kotlin.random.Random
import kotlin.time.TimeSource

/** What the generator wrote. */
class Generated(
    val id: String,
    val shape: PerfShape,
    val millis: Long,
    val strokes: Int,
    val logEntries: Int,
    val pictureBytes: Long,
)

/**
 * Writes the Phase 0 test notebooks (see [PerfShape]) into a [NoteStore] with the same calls the
 * app uses, one page at a time, so even Huge never sits in memory whole. Dummy strokes only; the
 * same shape always gives the same strokes, ids and log (fixed seeds, fixed timestamps).
 */
object PerfGenerator {
    const val PREFIX = "PERF-"

    internal const val T0 = 1_760_000_000_000L
    private const val PERF_DEVICE = "perf-device"
    private const val PAGES_PER_SNAPSHOT = 10

    /** The id of a shape's notebook, the same on every run. */
    fun idFor(shape: PerfShape): String = newId(Random(9_000 + shape.ordinal))

    /** Test notebooks currently in the library. */
    fun existing(store: NoteStore): List<NotebookSummary> = store.notebooks().filter { it.title.startsWith(PREFIX) }

    /** Deletes every `PERF-` notebook (and its PDF); returns how many. Works on the store thread. */
    fun deleteAll(store: NoteStore, host: PerfHost): Int {
        val found = store.notebooks().filter { it.title.startsWith(PREFIX) }
        for (nb in found) {
            store.deleteNotebook(nb.id)
            host.deletePdf(nb.id)
        }
        // Trashed ones are hidden from notebooks(); take them too.
        val trashed = store.trashed().filter { it.title.startsWith(PREFIX) }
        for (nb in trashed) { store.deleteNotebook(nb.id); host.deletePdf(nb.id) }
        return found.size + trashed.size
    }

    /** Writes [shape]; replaces an earlier copy with the same id. Blocks: call on the store thread. */
    fun generate(store: NoteStore, shape: PerfShape, host: PerfHost, progress: (String) -> Unit = {}): Generated {
        val started = TimeSource.Monotonic.markNow()
        val id = idFor(shape)
        val idRandom = Random(shape.ordinal * 31 + 5)
        val size = PageSize.A4
        val pdfPages = shape.pdfPages
        val pages = ArrayList<PageInfo>(shape.pages)
        for (i in 0 until shape.pages) {
            pages += if (pdfPages > 0) PageInfo(newId(idRandom), Template.Blank, PerfPdf.WIDTH, PerfPdf.HEIGHT, pdfPageIndex = i)
            else PageInfo(newId(idRandom), Template.Lined, size.width, size.height)
        }
        val meta = NotebookMeta(
            id, shape.title, T0, T0, size, Template.Lined,
            pdf = if (pdfPages > 0) PdfRef(PDF_FILE, pdfPages) else null,
        )
        var counter = 0L
        fun entry(op: Operation) = OpLogEntry(PERF_DEVICE, ++counter, T0 + counter, op)
        val first = ArrayList<OpLogEntry>()
        first += entry(Operation.EditMeta(MetaKeys.TITLE, shape.title))
        first += entry(Operation.EditMeta(MetaKeys.DEFAULT_TEMPLATE, Template.Lined.id))
        first += entry(Operation.EditMeta(MetaKeys.PAGE_SIZE, MetaKeys.pageSizeValue(size.width, size.height)))
        if (pdfPages > 0) first += entry(Operation.EditMeta(MetaKeys.PDF, MetaKeys.pdfValue(PDF_FILE, pdfPages)))
        pages.forEachIndexed { i, p -> first += entry(Operation.AddPage(p, i)) }
        val empty = NotebookState(meta)
        for (p in pages) empty.restorePage(p, emptyList())
        store.importNotebook(empty, first)
        if (pdfPages > 0) {
            progress("writing the ${pdfPages}-page PDF")
            host.writePdf(id, PerfPdf.make(pdfPages))
        }

        val gen = StrokeMaker(shape)
        val formatVersion = NoteFormat.versionFor(hasStampStrokes = shape.stamp)
        var strokesWritten = 0
        var entries = first.size
        var lastSeq = 0L
        var pictureBytes = 0L
        val elements = HashMap<String, List<PageElement>>()
        val assets = ArrayList<Asset>()
        val pictureCache = HashMap<Int, MadePicture>()

        fun snapshot(dirty: Map<String, List<Stroke>>, newAssets: Set<String>) {
            store.writeSnapshot(
                id, lastSeq,
                SnapshotData(
                    meta = meta, pages = pages, dirtyPages = dirty, removedPages = emptySet(),
                    elements = elements, assets = assets, newAssets = newAssets, formatVersion = formatVersion,
                ),
            )
        }

        when {
            shape.logEntries > 0 -> {
                // Log growth: strokes added and then erased, so the log holds far more than the page does.
                val adds = shape.logEntries - shape.erased
                val perPage = IntArray(pages.size) { adds / pages.size + if (it < adds % pages.size) 1 else 0 }
                var erasedLeft = shape.erased
                val alive = HashMap<String, List<Stroke>>()
                for ((pi, page) in pages.withIndex()) {
                    val ops = ArrayList<Operation>()
                    val mine = ArrayList<Stroke>()
                    val gone = HashSet<String>()
                    val wantErase = minOf(erasedLeft, perPage[pi] / 2)
                    erasedLeft -= wantErase
                    var erasedHere = 0
                    for (k in 0 until perPage[pi]) {
                        val s = gen.stroke(pi, k)
                        ops += Operation.AddStroke(page.id, s)
                        mine += s
                        if (k % 2 == 1 && erasedHere < wantErase) {
                            val victim = mine[k - 1]
                            ops += Operation.EraseStroke(page.id, victim.id)
                            gone += victim.id
                            erasedHere++
                        }
                    }
                    // Whatever the every-other pattern left over (an odd page count) goes at the end.
                    var next = 0
                    while (erasedLeft > 0 && next < mine.size && pi == pages.lastIndex) {
                        val victim = mine[next++]
                        if (victim.id in gone) continue
                        ops += Operation.EraseStroke(page.id, victim.id); gone += victim.id; erasedLeft--
                    }
                    lastSeq = store.append(id, ops, T0 + 1_000_000L + pi)
                    entries += ops.size
                    strokesWritten += perPage[pi]
                    alive[page.id] = mine.filter { it.id !in gone }
                    progress("log page ${pi + 1}/${pages.size}")
                }
                snapshot(alive, emptySet())
            }
            shape.pictures -> {
                val dirty = HashMap<String, List<Stroke>>()
                val fresh = HashSet<String>()
                for ((pi, page) in pages.withIndex()) {
                    val variant = pi % PICTURE_VARIANTS
                    val pic = pictureCache.getOrPut(variant) {
                        host.makePicture(PerfShape.PICTURE_PX, PerfShape.PICTURE_PX * 3 / 4, 100 + variant)
                    }
                    val asset = Asset(newId(idRandom), pic.mime, pic.bytes)
                    val w = page.width * 0.8f
                    val h = w * pic.height / pic.width
                    val element = PageElement(newId(idRandom), "image", (page.width - w) / 2f, 80f, w, h, assetId = asset.id)
                    assets += asset
                    fresh += asset.id
                    elements[page.id] = listOf(element)
                    pictureBytes += asset.bytes.size
                    lastSeq = store.append(id, listOf(Operation.PutAsset(asset), Operation.PutElement(page.id, element)), T0 + 1_000_000L + pi)
                    entries += 2
                    dirty[page.id] = emptyList()
                    if (dirty.size >= PAGES_PER_SNAPSHOT || pi == pages.lastIndex) {
                        snapshot(dirty.toMap(), fresh.toSet())
                        dirty.clear()
                        fresh.clear()
                    }
                    progress("picture page ${pi + 1}/${pages.size}")
                }
            }
            else -> {
                val dirty = HashMap<String, List<Stroke>>()
                var inked = 0
                for ((pi, page) in pages.withIndex()) {
                    // PDF notebooks carry ink on every sixth page only.
                    val carries = if (pdfPages > 0) pi % 6 == 0 && inked < shape.inkPages else true
                    if (carries) {
                        inked++
                        val strokes = ArrayList<Stroke>(shape.strokesPerPage)
                        for (k in 0 until shape.strokesPerPage) strokes += gen.stroke(pi, k)
                        lastSeq = store.append(id, strokes.map { Operation.AddStroke(page.id, it) }, T0 + 1_000_000L + pi)
                        entries += strokes.size
                        strokesWritten += strokes.size
                        dirty[page.id] = strokes
                    }
                    if (dirty.size >= PAGES_PER_SNAPSHOT || (pi == pages.lastIndex && dirty.isNotEmpty())) {
                        snapshot(dirty.toMap(), emptySet())
                        dirty.clear()
                    }
                    if (pi % 10 == 9 || pi == pages.lastIndex) progress("page ${pi + 1}/${pages.size}")
                }
            }
        }
        return Generated(id, shape, started.elapsedNow().inWholeMilliseconds, strokesWritten, entries, pictureBytes)
    }

    private const val PDF_FILE = "background.pdf"
    private const val PICTURE_VARIANTS = 8
}

/**
 * Word-like strokes laid out in lines on an A4 page, from fixed seeds: each (page, number) pair
 * always gives the same stroke. 40 to 100 samples 4 ms apart, which is what a pen reports.
 */
internal class StrokeMaker(private val shape: PerfShape) {
    fun stroke(page: Int, k: Int): Stroke {
        val rnd = Random(page * 100_003 + k * 17 + shape.ordinal)
        val samples = 40 + rnd.nextInt(61)
        val line = k % LINES
        val perLine = 15
        val slot = (k / LINES) % perLine
        val width = 18f + rnd.nextFloat() * 26f
        val x0 = MARGIN + slot * ((PAGE_W - 2 * MARGIN) / perLine) + rnd.nextFloat() * 4f
        val y0 = TOP + line * PITCH + rnd.nextFloat() * 3f
        val amp = 3f + rnd.nextFloat() * 7f
        val waves = 1.5f + rnd.nextFloat() * 3.5f
        val b = StrokePoints.Builder(samples)
        for (i in 0 until samples) {
            val t = i / (samples - 1f)
            val pressure = 0.25f + 0.6f * sin(PI.toFloat() * t)
            b.add(x0 + width * t, y0 + amp * sin(2f * PI.toFloat() * waves * t), pressure, 0.5f, 1.1f, i * 4)
        }
        val color = when (rnd.nextInt(10)) { 0 -> 0xFF1F4FB5.toInt(); 1 -> 0xFFB5321F.toInt(); else -> 0xFF111111.toInt() }
        val id = newId(rnd)
        val brush = when {
            shape.stamp -> {
                val brushId = BrushIds.STAMP_ALL[(page + k) % BrushIds.STAMP_ALL.size]
                BrushSpec(brushId, color, 2.2f, stamp = StampSpec(brushId.substringAfter('.'), 1, rnd.nextLong() and 0xFFFFFFFFL))
            }
            else -> {
                // 60 % ink pen, 25 % fountain, 15 % ballpoint: the fountain pen is the costly one.
                val brushId = when (rnd.nextInt(20)) { in 0..11 -> BrushIds.INK_PEN; in 12..16 -> BrushIds.INK_FOUNTAIN; else -> BrushIds.INK_BALLPOINT }
                BrushSpec(brushId, color, if (brushId == BrushIds.INK_FOUNTAIN) 2.4f else 1.8f, ink = InkSpec(InkPresets.latest(brushId).version))
            }
        }
        return Stroke(id, brush, b.build(), PerfGenerator.T0 + page * 60_000L + k * 900L)
    }

    private companion object {
        const val PAGE_W = 595f
        const val MARGIN = 40f
        const val TOP = 70f
        const val PITCH = 28f
        const val LINES = 26
    }
}
