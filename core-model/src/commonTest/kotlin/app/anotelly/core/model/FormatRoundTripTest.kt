package app.anotelly.core.model

import app.anotelly.core.model.format.ManifestCodec
import app.anotelly.core.model.format.StrokeCodec
import app.anotelly.core.model.oplog.MetaKeys
import app.anotelly.core.model.oplog.OpLogCodec
import app.anotelly.core.model.oplog.OpLogEntry
import app.anotelly.core.model.oplog.Operation
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.TimeSource

class FormatRoundTripTest {
    private val random = Random(42)

    @Test
    fun unknownMarkerTipFallsBackWithoutDroppingInk() {
        val base = TestData.stroke(kotlin.random.Random(42), points = 20)
            .copy(brush = BrushSpec(BrushIds.HIGHLIGHTER, 0x66ffcc00, 12f))
        for (tip in listOf(HighlighterTip.Square, HighlighterTip.Chisel)) {
            val marked = base.copy(brush = base.brush.copy(highlighterTip = tip))
            val bytes = StrokeCodec.encodeStroke(marked)
            assertEquals(5, bytes[bytes.size - 3].toInt())
            bytes[bytes.size - 3] = 99 // simulate a reader unaware of the optional extension
            val fallback = StrokeCodec.decodeStroke(app.anotelly.core.model.format.ByteReader(bytes))
            assertEquals(base, fallback)
            assertEquals(base, StrokeCodec.decode(StrokeCodec.encode(listOf(fallback))).strokes.single())
        }
    }

    @Test
    fun quantisedPointsKeepTheirValues() {
        val p = StrokePoints.Builder().add(10.123f, 20.456f, 0.33333f, 0.5f, -1.25f, 17).build()
        assertEquals(10.12f, p.x(0))
        assertEquals(20.46f, p.y(0))
        assertEquals(0.3333f, p.pressure(0))
        assertEquals(-1.25f, p.azimuth(0))
        assertEquals(17, p.timeMs(0))
    }

    @Test
    fun strokeBlobRoundTrips() {
        val strokes = List(50) { TestData.stroke(random, points = 1 + random.nextInt(300)) }
        val bytes = StrokeCodec.encode(strokes)
        val result = StrokeCodec.decode(bytes)
        assertFalse(result.damaged)
        assertEquals(strokes, result.strokes)
        // Saving what was loaded gives identical bytes.
        assertContentEquals(bytes, StrokeCodec.encode(result.strokes))
    }

    @Test
    fun emptyAndExtremeStrokesRoundTrip() {
        val empty = Stroke("e", BrushSpec(BrushIds.PENCIL, 0, 0f), StrokePoints.Builder().build())
        val far = Stroke(
            "f", BrushSpec(BrushIds.HIGHLIGHTER, -1, 12f),
            StrokePoints.Builder().add(-5000f, 99999f, 0f).add(5000f, -99999f, 1f, timeMs = 100000).build(),
        )
        assertEquals(listOf(empty, far), StrokeCodec.decode(StrokeCodec.encode(listOf(empty, far))).strokes)
    }

    @Test
    fun thousandStrokeNotebookSavesAndReloadsIdenticallyAndFast() {
        val pages = List(10) { PageInfo("p$it", Template.Lined, 595f, 842f) }
        val strokesByPage = pages.associate { p -> p.id to List(100) { TestData.stroke(random) } }
        val meta = TestData.meta()

        val manifest = ManifestCodec.encode(meta, pages)
        val blobs = strokesByPage.mapValues { StrokeCodec.encode(it.value) }

        val mark = TimeSource.Monotonic.markNow()
        val m = ManifestCodec.decode(manifest)
        val loaded = m.pages.associate { it.id to StrokeCodec.decode(blobs.getValue(it.id)).strokes }
        val elapsed = mark.elapsedNow()

        assertEquals(meta, m.meta)
        assertEquals(pages, m.pages)
        assertEquals(strokesByPage, loaded)
        assertEquals(1000, loaded.values.sumOf { it.size })
        assertTrue(elapsed.inWholeMilliseconds < 1000, "load took $elapsed")
    }

    @Test
    fun manifestRoundTripsWithPdfAndFolder() {
        val meta = TestData.meta().copy(folderId = "f1", pdf = PdfRef("background.pdf", 3), defaultTemplate = Template.Dotted)
        val pages = listOf(
            PageInfo("a", Template.Blank, 612f, 792f, pdfPageIndex = 0),
            PageInfo("b", Template.Grid, 595f, 842f),
        )
        val m = ManifestCodec.decode(ManifestCodec.encode(meta, pages))
        assertEquals(meta, m.meta)
        assertEquals(pages, m.pages)
    }

    @Test
    fun opLogRoundTripsEveryOperationType() {
        val s = TestData.stroke(random)
        val ops = listOf(
            Operation.AddPage(PageInfo("p1", Template.Grid, 595f, 842f, 2), 0),
            Operation.AddStroke("p1", s),
            Operation.EraseStroke("p1", s.id),
            Operation.MovePage("p1", 3),
            Operation.SetPageTemplate("p1", Template.Dotted),
            Operation.EditMeta(MetaKeys.TITLE, "New title"),
            Operation.EditMeta(MetaKeys.FOLDER, null),
            Operation.DeletePage("p1"),
            Operation.Unknown(200, byteArrayOf(1, 2, 3)),
        )
        val entries = ops.mapIndexed { i, op -> OpLogEntry("device-a", i + 1L, 1_700_000_000_000 + i, op) }
        val bytes = OpLogCodec.encodeLog(entries)
        val decoded = OpLogCodec.decodeLog(bytes)
        assertFalse(decoded.damaged)
        assertEquals(entries, decoded.entries)
        assertContentEquals(bytes, OpLogCodec.encodeLog(decoded.entries))
    }

    @Test
    fun replayingTheLogRebuildsTheSnapshot() {
        val meta = TestData.meta()
        val entries = ArrayList<OpLogEntry>()
        var counter = 0L
        fun log(op: Operation) { entries += OpLogEntry("d", ++counter, 1_700_000_000_000 + counter, op) }

        log(Operation.AddPage(PageInfo("p1", Template.Lined, 595f, 842f), 0))
        log(Operation.AddPage(PageInfo("p2", Template.Blank, 595f, 842f), 1))
        val strokes = List(20) { TestData.stroke(random) }
        strokes.forEachIndexed { i, s -> log(Operation.AddStroke(if (i % 2 == 0) "p1" else "p2", s)) }
        log(Operation.EraseStroke("p1", strokes[0].id))
        log(Operation.MovePage("p2", 0))
        log(Operation.EditMeta(MetaKeys.TITLE, "Renamed"))

        val state = NotebookState.replay(meta, entries)
        assertEquals(listOf("p2", "p1"), state.pages.map { it.id })
        assertEquals(9, state.strokes("p1").size)
        assertEquals(10, state.strokes("p2").size)
        assertEquals("Renamed", state.meta.title)

        // Replaying the same log twice (snapshot + overlapping log) is harmless.
        entries.forEach { state.apply(it) }
        assertEquals(9, state.strokes("p1").size)
        assertEquals(listOf("p2", "p1"), state.pages.map { it.id })

        // Snapshot (manifest + blobs) restores the same state.
        val manifest = ManifestCodec.decode(ManifestCodec.encode(state.meta, state.pages))
        val restored = NotebookState(manifest.meta)
        manifest.pages.forEach { p ->
            restored.restorePage(p, StrokeCodec.decode(StrokeCodec.encode(state.strokes(p.id))).strokes)
        }
        assertEquals(state.pages, restored.pages)
        state.pages.forEach { assertEquals(state.strokes(it.id), restored.strokes(it.id)) }
        assertEquals(state.meta, restored.meta)
    }

    @Test
    fun penFeelIsStoredWithTheStrokeAndOldStrokesAreUnchanged() {
        val plain = TestData.stroke(random, points = 20)
        val withFeel = plain.copy(id = "f", brush = plain.brush.copy(feel = StrokeFeel(sensitivity = 0.4f, curve = 1.8f, tilt = 0.5f, tip = 0.3f)))
        val bytes = StrokeCodec.encode(listOf(plain, withFeel))
        val back = StrokeCodec.decode(bytes)
        assertFalse(back.damaged)
        assertEquals(listOf(plain, withFeel), back.strokes)
        // A default feel writes no extension: the body is what version 1 always wrote.
        assertEquals(StrokeCodec.encodeStroke(plain).size + 18, StrokeCodec.encodeStroke(withFeel).size - ("f".length - plain.id.length))
        // Out-of-range values in a file are clamped on reading.
        val wild = plain.copy(brush = plain.brush.copy(feel = StrokeFeel(sensitivity = 9f, curve = 0f, tilt = -1f, tip = 5f)))
        val read = StrokeCodec.decode(StrokeCodec.encode(listOf(wild))).strokes.single().brush.feel
        assertEquals(StrokeFeel(1.5f, 0.4f, 0f, 1f), read)
    }
}
