package app.anotelly.core.perf

import app.anotelly.core.model.oplog.Operation
import app.anotelly.core.storage.NoteStore
import app.anotelly.core.storage.db.AnotellyDb
import app.cash.sqldelight.db.SqlDriver
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import java.util.Properties
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The generator must give the same notebook every time, and the notebook must load clean. */
class PerfGeneratorTest {
    private class FakeHost : PerfHost {
        val pdfs = HashMap<String, ByteArray>()
        override val device = "test"
        override val build = "test"
        override val refreshHz = 60f
        override fun memory(settle: Boolean) = MemorySample(0f, null, null)
        override fun makePicture(width: Int, height: Int, seed: Int) = MadePicture("image/jpeg", ByteArray(2000) { (it * seed).toByte() }, width, height)
        override fun writePdf(notebookId: String, bytes: ByteArray) { pdfs[notebookId] = bytes }
        override fun deletePdf(notebookId: String) { pdfs.remove(notebookId) }
        override fun openBenchStore(file: String, wrap: (SqlDriver) -> SqlDriver): NoteStore = store(wrap)
        override val workDir = "."
        override fun databaseBytes() = -1L
        override fun fileBytes(path: String) = 0L
        override fun deleteFile(path: String) {}
        override fun backupBytes(store: NoteStore) = 0L
        override fun pdfBytes(notebookId: String) = pdfs[notebookId]?.size?.toLong() ?: 0L
        override suspend fun export(notebookId: String, format: String, progress: (Int) -> Unit): ExportOutcome? = null
        override fun saveReport(text: String) {}
        override fun log(line: String) {}
    }

    companion object {
        fun store(wrap: (SqlDriver) -> SqlDriver = { it }): NoteStore =
            NoteStore(wrap(JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY, Properties(), AnotellyDb.Schema)), { 1_800_000_000_000L })
    }

    @Test
    fun smallLoadsCleanWithTheShapesNumbers() {
        val store = store()
        val made = PerfGenerator.generate(store, PerfShape.Small, FakeHost())
        val loaded = store.load(made.id)
        assertTrue(loaded.report.clean, "a generated notebook is not damaged")
        assertEquals(5, loaded.state.pages.size)
        assertEquals(500, loaded.state.strokeCount)
        assertEquals(PerfShape.Small.title, loaded.state.meta.title)
        assertTrue(PerfShape.Small.title.startsWith(PerfGenerator.PREFIX))
    }

    @Test
    fun theSameShapeGivesTheSameStrokesEveryTime() {
        val a = store(); val b = store()
        val ma = PerfGenerator.generate(a, PerfShape.Small, FakeHost())
        val mb = PerfGenerator.generate(b, PerfShape.Small, FakeHost())
        assertEquals(ma.id, mb.id)
        val sa = a.load(ma.id).state; val sb = b.load(mb.id).state
        assertEquals(sa.pages, sb.pages)
        for (p in sa.pages) assertEquals(sa.strokes(p.id), sb.strokes(p.id))
    }

    @Test
    fun picturesNotebookHasOnePicturePerPageAndSurvivesAReload() {
        val store = store()
        val made = PerfGenerator.generate(store, PerfShape.Pictures, FakeHost())
        val state = store.load(made.id).also { assertTrue(it.report.clean) }.state
        assertEquals(100, state.pages.size)
        assertEquals(100, state.assets.size)
        for (p in state.pages) assertEquals(1, state.elements(p.id).size)
    }

    @Test
    fun oldShapeNumbersAddUp() {
        val s = PerfShape.Old
        assertEquals(50_000, s.logEntries)
        assertEquals(16_666, s.erased)
        assertEquals(s.logEntries - 2 * s.erased, s.strokesAlive)
    }

    @Test
    fun theGeneratedPdfHasAnIntactCrossReference() {
        val bytes = PerfPdf.make(5)
        val text = bytes.decodeToString()
        assertTrue(text.startsWith("%PDF-1.4"))
        val xref = text.substringAfterLast("startxref\n").substringBefore("\n").toInt()
        assertEquals("xref", text.substring(xref, xref + 4))
        // Every object offset points at "<n> 0 obj".
        val table = text.substring(xref).lines().drop(2).take(14)
        table.drop(1).forEachIndexed { i, line ->
            val off = line.substring(0, 10).toInt()
            assertTrue(text.startsWith("${i + 1} 0 obj", off), "object ${i + 1} at $off")
        }
        assertEquals(listOf(1), PerfPdf.needlePages(5))
    }

    @Test
    fun theCountingDriverSeesTheBytesOfAWrite() {
        val counter = WriteCounter()
        val store = store { CountingDriver(it, counter) }
        val host = FakeHost()
        val made = PerfGenerator.generate(store, PerfShape.Small, host)
        counter.reset()
        val page = store.load(made.id).state.pages.first()
        store.append(made.id, listOf(Operation.EraseStroke(page.id, "nothing")))
        assertTrue(counter.bytes > 0 && counter.statements > 0)
        val sizes = store.notebookSizes(made.id)
        assertTrue(sizes.logEntries >= 500 && sizes.strokeBytes > 0 && sizes.manifestBytes > 0)
    }
}
