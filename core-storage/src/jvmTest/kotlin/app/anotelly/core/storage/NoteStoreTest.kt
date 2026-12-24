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
import app.anotelly.core.model.newId
import app.anotelly.core.model.oplog.Operation
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import java.io.File
import java.nio.file.Files
import kotlin.random.Random
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class NoteStoreTest {
    private val dir: File = Files.createTempDirectory("anotelly-test").toFile()
    private val dbPath = File(dir, "test.db").absolutePath
    private var now = 1_700_000_000_000L
    private val clock = { now++ }
    private val random = Random(3)

    @AfterTest
    fun cleanup() { dir.deleteRecursively() }

    private fun stroke(points: Int = 100): Stroke {
        val b = StrokePoints.Builder(points)
        var x = random.nextFloat() * 500; var y = random.nextFloat() * 800
        for (i in 0 until points) {
            x += random.nextFloat() * 4 - 2; y += random.nextFloat() * 4 - 2
            b.add(x, y, random.nextFloat(), 0.3f, 1.1f, i * 5)
        }
        return Stroke(newId(random), BrushSpec(BrushIds.PEN, 0xFF000000.toInt(), 1.6f), b.build())
    }

    private fun TestScope.session(store: NoteStore, id: String, delayMs: Long = 2_000) =
        NotebookSession(store, store.load(id), backgroundScope, StandardTestDispatcher(testScheduler), clock, delayMs)

    private fun assertSameContent(a: NotebookState, b: NotebookState) {
        assertEquals(a.meta, b.meta)
        assertEquals(a.pages, b.pages)
        a.pages.forEach { assertEquals(a.strokes(it.id), b.strokes(it.id), "page ${it.id}") }
    }

    @Test
    fun thousandStrokesSaveReloadIdenticallyUnderOneSecond() = runTest {
        val store = JvmStore.open(dbPath, clock)
        val id = store.createNotebook("Big", pageCount = 10)
        val s = session(store, id)
        val pages = s.state.pages.map { it.id }
        repeat(1000) { i -> s.apply(Operation.AddStroke(pages[i % 10], stroke())) }
        s.close()

        val fresh = JvmStore.open(dbPath, clock)
        val start = System.nanoTime()
        val loaded = fresh.load(id)
        val ms = (System.nanoTime() - start) / 1_000_000
        assertTrue(loaded.report.clean, loaded.report.toString())
        assertEquals(1000, loaded.state.strokeCount)
        assertSameContent(s.state, loaded.state)
        assertTrue(ms < 1000, "load took $ms ms")
    }

    @Test
    fun forceCloseBeforeSnapshotLosesNothingLogged() = runTest {
        val store = JvmStore.open(dbPath, clock)
        val id = store.createNotebook("Crash test")
        val s = session(store, id, delayMs = 60_000)
        val page = s.state.pages.single().id
        repeat(25) { s.apply(Operation.AddStroke(page, stroke())) }
        s.apply(Operation.EditMeta("title", "Renamed before crash"))
        s.flush() // the log is written; no snapshot yet. Now the process "dies".

        val reopened = JvmStore.open(dbPath, clock).load(id)
        assertTrue(reopened.report.clean)
        assertEquals(25, reopened.state.strokes(page).size)
        assertEquals("Renamed before crash", reopened.state.meta.title)
        assertSameContent(s.state, reopened.state)
    }

    @Test
    fun damagedPageBlobIsRebuiltFromTheLog() = runTest {
        val store = JvmStore.open(dbPath, clock)
        val id = store.createNotebook("Damaged", pageCount = 2)
        val s = session(store, id)
        val (p1, p2) = s.state.pages.map { it.id }
        repeat(10) { s.apply(Operation.AddStroke(if (it % 2 == 0) p1 else p2, stroke())) }
        s.close()

        store.corruptPageBlobForTest(id, p2, byteArrayOf(9, 9, 9, 9))
        val loaded = store.load(id)
        assertTrue(loaded.report.recoveredFromLog)
        assertEquals(listOf(p2), loaded.report.damagedPages)
        assertSameContent(s.state, loaded.state)

        // The session writes the recovered state back, so the next load is clean.
        session(store, id).close()
        assertTrue(store.load(id).report.clean)
    }

    @Test
    fun damagedManifestIsRebuiltFromTheLog() = runTest {
        val store = JvmStore.open(dbPath, clock)
        val folder = store.createFolder("School")
        val id = store.createNotebook("Manifest", folderId = folder.id, template = Template.Grid, pageCount = 3)
        val s = session(store, id)
        s.apply(Operation.AddStroke(s.state.pages[1].id, stroke()))
        s.apply(Operation.MovePage(s.state.pages[0].id, 2))
        s.close()

        store.corruptManifestForTest(id, "{ this is not json")
        val loaded = store.load(id)
        assertTrue(loaded.report.manifestDamaged)
        assertTrue(loaded.report.recoveredFromLog)
        assertSameContent(s.state, loaded.state)
        assertEquals(folder.id, loaded.state.meta.folderId)
        assertEquals(Template.Grid, loaded.state.meta.defaultTemplate)
    }

    @Test
    fun damagedLogEntryIsSkippedAndReported() = runTest {
        val store = JvmStore.open(dbPath, clock)
        val id = store.createNotebook("Log")
        val s = session(store, id, delayMs = 60_000)
        val page = s.state.pages.single().id
        repeat(3) { s.apply(Operation.AddStroke(page, stroke())) }
        s.flush()
        // Flip a byte in the last op row directly.
        java.sql.DriverManager.getConnection("jdbc:sqlite:$dbPath").use { c ->
            c.createStatement().execute(
                "UPDATE op_log SET frame = substr(frame, 1, 20) || x'FF' || substr(frame, 22) WHERE seq = (SELECT MAX(seq) FROM op_log)",
            )
        }
        val loaded = JvmStore.open(dbPath, clock).load(id)
        assertEquals(1, loaded.report.skippedOps)
        assertEquals(2, loaded.state.strokes(page).size)
    }

    @Test
    fun libraryFoldersSearchAndRename() {
        val store = JvmStore.open(null, clock)
        val school = store.createFolder("School")
        val a = store.createNotebook("Physics 101", folderId = school.id)
        val b = store.createNotebook("Shopping list")
        store.createNotebook("100% notes_draft")

        assertEquals(listOf("Physics 101"), store.notebooks(LibraryFilter.InFolder(school.id)).map { it.title })
        assertEquals(2, store.notebooks(LibraryFilter.Unfiled).size)
        assertEquals(listOf(a), store.searchTitles("physics").map { it.id })
        assertEquals(listOf("100% notes_draft"), store.searchTitles("0%").map { it.title })
        assertEquals(listOf("100% notes_draft"), store.searchTitles("s_d").map { it.title })
        assertTrue(store.searchTitles("zzz").isEmpty())

        store.renameNotebook(b, "Groceries")
        store.moveNotebook(b, school.id)
        assertEquals("Groceries", store.load(b).state.meta.title)
        assertEquals(school.id, store.load(b).state.meta.folderId)
        assertEquals(setOf(a, b), store.notebooks(LibraryFilter.InFolder(school.id)).map { it.id }.toSet())

        store.deleteFolder(school.id)
        assertTrue(store.folders().isEmpty())
        assertEquals(3, store.notebooks(LibraryFilter.Unfiled).size)
        assertNull(store.load(a).state.meta.folderId)

        store.deleteNotebook(a)
        assertEquals(2, store.notebooks().size)
        assertTrue(store.opLog(a).isEmpty())
    }

    @Test
    fun pdfNotebookHasOnePagePerPdfPage() {
        val store = JvmStore.open(null, clock)
        val sizes = listOf(PageSize(612f, 792f), PageSize(842f, 595f))
        val id = store.createNotebook("Paper", pdf = PdfRef("background.pdf", 2), pdfPageSizes = sizes)
        val state = store.load(id).state
        assertEquals(PdfRef("background.pdf", 2), state.meta.pdf)
        assertEquals(listOf(0, 1), state.pages.map { it.pdfPageIndex })
        assertEquals(sizes, state.pages.map { PageSize(it.width, it.height) })
    }

    @Test
    fun settingsAndDeviceIdPersist() {
        val s1 = JvmStore.open(dbPath, clock)
        s1.putSetting("theme", "dark")
        val s2 = JvmStore.open(dbPath, clock)
        assertEquals("dark", s2.getSetting("theme"))
        assertEquals(s1.deviceId, s2.deviceId)
        assertNull(s2.getSetting("missing"))
    }

    @Test
    fun countersKeepIncreasingAcrossRestarts() {
        val s1 = JvmStore.open(dbPath, clock)
        val id = s1.createNotebook("Counters")
        val before = s1.opLog(id).maxOf { it.counter }
        val s2 = JvmStore.open(dbPath, clock)
        s2.append(id, listOf(Operation.EditMeta("title", "x")))
        val after = s2.opLog(id).last().counter
        assertEquals(before + 1, after)
        assertFalse(s2.opLog(id).map { it.counter }.zipWithNext().any { (a, b) -> b <= a })
    }

    @Test
    fun importReplacesNotebookWithSameContent() {
        val store = JvmStore.open(null, clock)
        val id = store.createNotebook("Source", pageCount = 2)
        val page = store.load(id).state.pages[0].id
        store.append(id, listOf(Operation.AddStroke(page, stroke())))
        val original = store.load(id)
        val log = store.opLog(id)

        val other = JvmStore.open(dbPath, clock)
        other.importNotebook(original.state, log)
        val imported = other.load(id)
        assertTrue(imported.report.clean)
        assertSameContent(original.state, imported.state)
        assertEquals(log, other.opLog(id))
        // Full replay of the imported log gives the same notebook.
        other.corruptManifestForTest(id, "")
        assertSameContent(original.state, other.load(id).state)
    }
}
