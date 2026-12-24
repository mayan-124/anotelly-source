package app.anotelly.core.storage

import app.anotelly.core.model.BrushIds
import app.anotelly.core.model.BrushSpec
import app.anotelly.core.model.NotebookState
import app.anotelly.core.model.PageInfo
import app.anotelly.core.model.PageSize
import app.anotelly.core.model.PdfRef
import app.anotelly.core.model.Stroke
import app.anotelly.core.model.StrokePoints
import app.anotelly.core.model.Template
import app.anotelly.core.model.format.NoteFormat
import app.anotelly.core.model.newId
import app.anotelly.core.model.oplog.MetaKeys
import app.anotelly.core.model.oplog.OpLogEntry
import app.anotelly.core.model.oplog.Operation
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * The notebook used by the cross-platform file tests. The Android build of this module writes
 * it to `android-made.anote`, the JVM (Windows) build to `desktop-made.anote`; each side reads
 * the other's file (committed under `src/commonTest/resources/crossplatform`) and [verify]s it.
 *
 * It covers what a real notebook contains: a PDF page, plain pages of two sizes, every
 * template, every brush, pressure and tilt, erasing (whole and partial), a moved and a deleted
 * page, a renamed title with non-ASCII text, and a PDF background.
 */
object CrossPlatformFixture {
    const val NOTEBOOK_ID = "c0ffee00c0ffee00c0ffee00c0ffee01"
    const val TITLE = "Cross-platform notebook — Grüße ✓"
    const val ANDROID_FILE = "android-made.anote"
    const val DESKTOP_FILE = "desktop-made.anote"
    val LETTER_SIZE = PageSize.Letter
    val PDF_PAGE = PageSize(400f, 600f)

    /** Creates the notebook in [store] (operations only, as the apps do) and returns its id. */
    fun build(store: NoteStore): String {
        val random = Random(20261207)
        val id = store.createNotebook(
            "Draft", pageSize = PageSize.A4, template = Template.Lined,
            pdf = PdfRef("background.pdf", 1), pdfPageSizes = listOf(PDF_PAGE), id = NOTEBOOK_ID,
        )
        val pdfPage = store.load(id).state.pages.single().id
        val lined = PageInfo(newId(random), Template.Lined, 595f, 842f)
        val grid = PageInfo(newId(random), Template.Grid, LETTER_SIZE.width, LETTER_SIZE.height)
        val doomed = PageInfo(newId(random), Template.Blank, 595f, 842f)
        val ops = ArrayList<Operation>()
        ops += Operation.AddPage(lined, 1)
        ops += Operation.AddPage(grid, 2)
        ops += Operation.AddPage(doomed, 3)
        ops += Operation.SetPageTemplate(grid.id, Template.Dotted)
        ops += Operation.EditMeta(MetaKeys.TITLE, TITLE)
        for ((pageId, n) in listOf(pdfPage to 4, lined.id to 6, grid.id to 5, doomed.id to 2)) {
            repeat(n) { i -> ops += Operation.AddStroke(pageId, stroke(random, brushes[(i + n) % brushes.size])) }
        }
        store.append(id, ops)
        // Erase one whole stroke, and split another (partial eraser: erase + two pieces).
        val s = store.load(id).state
        val onLined = s.strokes(lined.id)
        val split = onLined[2]
        store.append(
            id,
            listOf(
                Operation.EraseStroke(lined.id, onLined[0].id),
                Operation.EraseStroke(lined.id, split.id),
                Operation.AddStroke(lined.id, piece(split, 0, 20, random)),
                Operation.AddStroke(lined.id, piece(split, 40, split.points.size, random)),
                Operation.MovePage(grid.id, 1),
                Operation.DeletePage(doomed.id),
            ),
        )
        return id
    }

    private val brushes = listOf(
        BrushSpec(BrushIds.PEN, 0xFF1A1A1A.toInt(), 1.6f),
        BrushSpec(BrushIds.FOUNTAIN, 0xFF1E4FD8.toInt(), 2.4f),
        BrushSpec(BrushIds.PENCIL, 0xFFD32F2F.toInt(), 1.2f),
        BrushSpec(BrushIds.MARKER, 0xFF2E7D32.toInt(), 3f),
        BrushSpec(BrushIds.HIGHLIGHTER, 0xFFFFEB3B.toInt(), 14f),
    )

    private fun stroke(random: Random, brush: BrushSpec): Stroke {
        val b = StrokePoints.Builder(60)
        var x = 60f + random.nextFloat() * 300f
        var y = 80f + random.nextFloat() * 400f
        var t = 0
        for (i in 0 until 60) {
            val a = random.nextFloat() * 6.28f
            x += cos(a) * 3f
            y += sin(a) * 3f
            t += 4
            b.add(x, y, random.nextFloat(), random.nextFloat() * 1.2f, random.nextFloat() * 6.2f - 3.1f, t)
        }
        return Stroke(newId(random), brush, b.build())
    }

    private fun piece(s: Stroke, from: Int, to: Int, random: Random): Stroke {
        val p = s.points
        val b = StrokePoints.Builder(to - from)
        for (i in from until to) b.add(p.x(i), p.y(i), p.pressure(i), p.tilt(i), p.azimuth(i), p.timeMs(i))
        return Stroke(newId(random), s.brush, b.build())
    }

    /** A minimal valid one-page PDF ([PDF_PAGE] points) with a line of text, built with correct offsets. */
    val pdfBytes: ByteArray by lazy {
        val content = "BT /F1 24 Tf 40 520 Td (Anotelly cross-platform) Tj ET"
        val objects = listOf(
            "<< /Type /Catalog /Pages 2 0 R >>",
            "<< /Type /Pages /Kids [3 0 R] /Count 1 >>",
            "<< /Type /Page /Parent 2 0 R /MediaBox [0 0 ${PDF_PAGE.width.toInt()} ${PDF_PAGE.height.toInt()}] " +
                "/Contents 4 0 R /Resources << /Font << /F1 5 0 R >> >> >>",
            "<< /Length ${content.length} >>\nstream\n$content\nendstream",
            "<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica >>",
        )
        val sb = StringBuilder("%PDF-1.4\n")
        val offsets = ArrayList<Int>()
        objects.forEachIndexed { i, o ->
            offsets += sb.length
            sb.append("${i + 1} 0 obj\n$o\nendobj\n")
        }
        val xref = sb.length
        sb.append("xref\n0 ${objects.size + 1}\n0000000000 65535 f \n")
        for (o in offsets) sb.append(o.toString().padStart(10, '0')).append(" 00000 n \n")
        sb.append("trailer\n<< /Size ${objects.size + 1} /Root 1 0 R >>\nstartxref\n$xref\n%%EOF\n")
        sb.toString().encodeToByteArray()
    }

    /** What a freshly built fixture looks like, for comparison. */
    fun expected(): NotebookState {
        val store = NoteStore(testDriver(), clockFrom(1_765_000_000_000L))
        return store.load(build(store)).state
    }

    /** Checks a notebook read from another platform's file against the fixture. */
    fun verify(state: NotebookState, log: List<OpLogEntry>, pdf: ByteArray?) {
        val want = expected()
        assertEquals(NOTEBOOK_ID, state.meta.id)
        assertEquals(TITLE, state.meta.title)
        assertEquals(PdfRef("background.pdf", 1), state.meta.pdf)
        assertEquals(3, state.pages.size)
        assertEquals(listOf(Template.Blank, Template.Dotted, Template.Lined), state.pages.map { it.template })
        assertEquals(listOf(0, null, null), state.pages.map { it.pdfPageIndex })
        assertEquals(PDF_PAGE, PageSize(state.pages[0].width, state.pages[0].height))
        assertEquals(LETTER_SIZE, PageSize(state.pages[1].width, state.pages[1].height))
        // Same pages (ids are random per build, so compare by position) and identical strokes.
        state.pages.zip(want.pages).forEach { (got, exp) ->
            assertEquals(exp.copy(id = got.id), got)
            assertEquals(want.strokes(exp.id), state.strokes(got.id), "strokes on page ${state.pages.indexOf(got)}")
        }
        assertEquals(listOf(4, 5, 6), state.pages.map { state.strokes(it.id).size })
        // The log alone rebuilds the same notebook (what a damaged file falls back to).
        val replayed = NotebookState.replay(state.meta, log)
        assertEquals(state.pages, replayed.pages)
        state.pages.forEach { assertEquals(state.strokes(it.id), replayed.strokes(it.id)) }
        assertNotNull(pdf, "PDF background travels with the notebook")
        assertContentEquals(pdfBytes, pdf)
        assertTrue(NoteFormat.CURRENT_VERSION >= 1)
    }

    fun clockFrom(start: Long): () -> Long {
        var now = start
        return { now++ }
    }
}

/** An in-memory SQLite driver for this platform's tests. */
expect fun testDriver(): app.cash.sqldelight.db.SqlDriver
