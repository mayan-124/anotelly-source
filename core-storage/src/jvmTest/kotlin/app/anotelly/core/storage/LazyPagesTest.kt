package app.anotelly.core.storage

import app.anotelly.core.model.BrushIds
import app.anotelly.core.model.BrushSpec
import app.anotelly.core.model.Stroke
import app.anotelly.core.model.StrokePoints
import app.anotelly.core.model.newId
import app.anotelly.core.model.oplog.Operation
import app.anotelly.core.storage.db.AnotellyDb
import app.cash.sqldelight.db.QueryResult
import app.cash.sqldelight.db.SqlCursor
import app.cash.sqldelight.db.SqlDriver
import app.cash.sqldelight.db.SqlPreparedStatement
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.runBlocking
import java.io.File
import java.nio.file.Files
import java.util.Properties
import java.util.concurrent.Executors
import kotlin.random.Random
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Pages opened on demand: only asked-for pages are in memory, the memory cap holds, and nothing is lost. */
class LazyPagesTest {
    private val dir: File = Files.createTempDirectory("anotelly-lazy").toFile()
    private val dbPath = File(dir, "test.db").absolutePath
    private var now = 1_700_000_000_000L
    private val clock = { now++ }
    private val random = Random(11)
    private val io = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)

    @AfterTest
    fun cleanup() { io.close(); dir.deleteRecursively() }

    private fun stroke(points: Int = 60): Stroke {
        val b = StrokePoints.Builder(points)
        var x = random.nextFloat() * 500; var y = random.nextFloat() * 800
        for (i in 0 until points) { x += random.nextFloat() * 4 - 2; y += random.nextFloat() * 4 - 2; b.add(x, y, 0.5f, 0.3f, 1.1f, i * 5) }
        return Stroke(newId(random), BrushSpec(BrushIds.PEN, 0xFF000000.toInt(), 1.6f), b.build())
    }

    /** A saved notebook of [pages] pages with [perPage] strokes on each. */
    private fun saved(pages: Int, perPage: Int): Pair<String, List<String>> = runBlocking {
        val store = JvmStore.open(dbPath, clock)
        val id = store.createNotebook("Lazy", pageCount = pages)
        val s = NotebookSession(store, store.load(id), scope, io, clock)
        val ids = s.state.pages.map { it.id }
        for (p in ids) repeat(perPage) { s.apply(Operation.AddStroke(p, stroke())) }
        s.close()
        id to ids
    }

    @Test
    fun lazyLoadReadsNoPageUntilAsked() = runBlocking {
        val (id, ids) = saved(20, 5)
        val store = JvmStore.open(dbPath, clock)
        val loaded = store.load(id, lazy = true)
        assertEquals(20, loaded.state.pages.size)
        assertEquals(0, loaded.state.strokeCount)
        assertFalse(loaded.state.isLoaded(ids[3]))
        val s = NotebookSession(store, loaded, scope, io, clock)
        s.ensurePages(listOf(ids[7], ids[8]))
        assertEquals(10, s.state.strokeCount)
        assertTrue(s.state.isLoaded(ids[7]) && !s.state.isLoaded(ids[0]))
        assertEquals(0, s.state.onTheSpotLoads)
        s.close()
    }

    @Test
    fun lazyAndEagerLoadHoldTheSameStrokes() = runBlocking {
        val (id, ids) = saved(8, 6)
        val store = JvmStore.open(dbPath, clock)
        val eager = store.load(id).state
        val lazy = store.load(id, lazy = true)
        val s = NotebookSession(store, lazy, scope, io, clock)
        for (p in ids) assertEquals(eager.strokes(p), s.state.strokes(p), "page $p") // read on the spot
        assertEquals(8, s.state.onTheSpotLoads)
        s.close()
    }

    @Test
    fun memoryCapDropsOldPagesButKeepsRequestedAndChangedOnes() = runBlocking {
        val (id, ids) = saved(30, 20)
        val store = JvmStore.open(dbPath, clock)
        val probe = store.load(id).state
        val onePage = probe.strokeBytes(ids[0])
        val s = NotebookSession(store, store.load(id, lazy = true), scope, io, clock, pageBudgetBytes = onePage * 5)
        for (start in 0 until 30 step 3) s.ensurePages(ids.subList(start, start + 3))
        val mem = s.pageMemory()
        assertTrue(mem.loadedStrokeBytes <= onePage * 5, "over the cap: $mem")
        assertTrue(s.state.isLoaded(ids[29]) && s.state.isLoaded(ids[28]), "the pages just asked for stay")
        assertFalse(s.state.isLoaded(ids[0]))
        // A page with an unsaved change is never dropped.
        s.apply(Operation.AddStroke(ids[29], stroke()))
        for (start in 0 until 24 step 3) s.ensurePages(ids.subList(start, start + 3))
        assertTrue(s.state.isLoaded(ids[29]), "changed page was dropped")
        s.close()
    }

    @Test
    fun editingAPageThatIsNotInMemoryReadsItFirstAndLosesNothing() = runBlocking {
        val (id, ids) = saved(6, 4)
        val store = JvmStore.open(dbPath, clock)
        val s = NotebookSession(store, store.load(id, lazy = true), scope, io, clock)
        val extra = stroke()
        assertTrue(s.apply(Operation.AddStroke(ids[4], extra)))
        s.close()
        val again = JvmStore.open(dbPath, clock).load(id).state
        assertEquals(5, again.strokes(ids[4]).size)
        assertEquals(extra.id, again.strokes(ids[4]).last().id)
        assertEquals(4, again.strokes(ids[0]).size)
    }

    @Test
    fun aDamagedPageIsRebuiltFromTheLogAndSavedAgain() = runBlocking {
        val (id, ids) = saved(5, 7)
        val store = JvmStore.open(dbPath, clock)
        store.corruptPageBlobForTest(id, ids[2], byteArrayOf(1, 2, 3))
        val s = NotebookSession(store, store.load(id, lazy = true), scope, io, clock)
        s.ensurePages(listOf(ids[2]))
        assertEquals(7, s.state.strokes(ids[2]).size)
        s.close()
        val read = store.readPage(id, ids[2])
        assertFalse(read.damaged)
        assertEquals(7, read.strokes.size)
    }

    @Test
    fun anUnsavedEditAfterTheSnapshotComesBackOnALazyLoad() = runBlocking {
        val (id, ids) = saved(4, 3)
        val store = JvmStore.open(dbPath, clock)
        val extra = stroke()
        store.append(id, listOf(Operation.AddStroke(ids[1], extra))) // in the log, not in the snapshot
        val lazy = store.load(id, lazy = true)
        assertEquals(4, lazy.state.strokes(ids[1]).size)
        assertEquals(extra.id, lazy.state.strokes(ids[1]).last().id)
    }
}

/** Cheaper saves: a stroke changes its page's blob only; the manifest and the cover are written when something they hold changed. */
class CheapSaveTest {
    private val dir: File = Files.createTempDirectory("anotelly-save").toFile()
    private val dbPath = File(dir, "test.db").absolutePath
    private var now = 1_700_000_000_000L
    private val clock = { now++ }
    private val random = Random(5)
    private val io = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)

    @AfterTest
    fun cleanup() { io.close(); dir.deleteRecursively() }

    private fun stroke(brush: String = BrushIds.PEN): Stroke {
        val b = StrokePoints.Builder(30)
        var x = 10f
        for (i in 0 until 30) { x += random.nextFloat(); b.add(x, x, 0.5f, 0.3f, 1.1f, i * 5) }
        return Stroke(newId(random), BrushSpec(brush, 0xFF000000.toInt(), 1.6f), b.build())
    }

    @Test
    fun aStrokeSavesItsPageOnlyAndTheManifestStaysAsItWas() = runBlocking {
        val store = JvmStore.open(dbPath, clock)
        val id = store.createNotebook("Cheap", pageCount = 40)
        val covers = intArrayOf(0)
        val s = NotebookSession(store, store.load(id, lazy = true), scope, io, clock, coverRenderer = { covers[0]++; byteArrayOf(1) })
        val pages = s.state.pages.map { it.id }
        s.apply(Operation.AddStroke(pages[0], stroke())) // makes the first cover and a first save
        s.snapshotNow(); s.flush()
        val manifest = store.manifestTextForTest(id)
        val coversAfterFirst = covers[0]
        s.apply(Operation.AddStroke(pages[17], stroke()))
        s.apply(Operation.AddStroke(pages[17], stroke()))
        s.snapshotNow(); s.flush()
        assertEquals(manifest, store.manifestTextForTest(id), "a stroke must not rewrite the manifest")
        assertEquals(coversAfterFirst, covers[0], "a stroke on page 18 must not redraw the cover")
        s.apply(Operation.AddStroke(pages[0], stroke()))
        s.snapshotNow(); s.flush()
        assertEquals(coversAfterFirst + 1, covers[0], "a stroke on page 1 redraws the cover")
        s.close()
        val again = JvmStore.open(dbPath, clock).load(id)
        assertEquals(2, again.state.strokes(pages[17]).size)
        assertEquals(2, again.state.strokes(pages[0]).size)
        assertTrue(again.report.clean)
        // The modified time of the notebook is the time of the last edit, though the manifest was not rewritten.
        assertEquals(s.state.meta.modifiedAt, again.state.meta.modifiedAt)
    }

    @Test
    fun aChangeToPagesRewritesTheManifest() = runBlocking {
        val store = JvmStore.open(dbPath, clock)
        val id = store.createNotebook("Cheap", pageCount = 3)
        val s = NotebookSession(store, store.load(id, lazy = true), scope, io, clock)
        val before = store.manifestTextForTest(id)
        s.apply(Operation.AddPage(app.anotelly.core.model.PageInfo(newId(random), app.anotelly.core.model.Template.Blank, 600f, 800f), 3))
        s.close()
        assertTrue(store.manifestTextForTest(id) != before)
        assertEquals(4, JvmStore.open(dbPath, clock).load(id).state.pages.size)
    }

    @Test
    fun aStampStrokeBumpsTheFormatVersionWithoutReadingEveryPage() = runBlocking {
        val store = JvmStore.open(dbPath, clock)
        val id = store.createNotebook("Cheap", pageCount = 12)
        val s = NotebookSession(store, store.load(id, lazy = true), scope, io, clock)
        val pages = s.state.pages.map { it.id }
        s.apply(Operation.AddStroke(pages[4], stroke(BrushIds.PEN)))
        s.snapshotNow(); s.flush()
        assertTrue("\"formatVersion\": 2" in store.manifestTextForTest(id))
        s.apply(Operation.AddStroke(pages[4], stroke(BrushIds.STAMP_CHALK)))
        s.close()
        assertTrue("\"formatVersion\": 3" in store.manifestTextForTest(id), store.manifestTextForTest(id).take(80))
        assertEquals(1, s.pageMemory().loadedPages, "saving must not read the other pages")
        assertEquals(1, s.state.onTheSpotLoads, "only the page that was edited is read")
    }
}

/** The library counts due cards without opening notebooks. */
class DueCountTest {
    private val dir: File = Files.createTempDirectory("anotelly-due").toFile()
    private val dbPath = File(dir, "test.db").absolutePath
    private var now = 1_700_000_000_000L
    private val clock = { now++ }
    private val io = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)

    @AfterTest
    fun cleanup() { io.close(); dir.deleteRecursively() }

    private fun card(id: String, page: String, due: Long): app.anotelly.core.model.Flashcard {
        val side = app.anotelly.core.model.CardSide(page, 1f, 1f, 20f, 20f)
        return app.anotelly.core.model.Flashcard(id, side, side, 1, due = due)
    }

    @Test
    fun dueCountsFollowEditsSnapshotsAndRestarts() = runBlocking {
        val store = JvmStore.open(dbPath, clock)
        val id = store.createNotebook("Cards", pageCount = 30)
        val s = NotebookSession(store, store.load(id, lazy = true), scope, io, clock)
        val page = s.state.pages[3].id
        s.apply(Operation.PutCard(card("a", page, 5)))
        s.apply(Operation.PutCard(card("b", page, 50)))
        s.flush()
        assertEquals(1, store.dueCount(id, 10)) // a card in the log, not in the snapshot yet
        assertEquals(2, store.dueCount(id, 60))
        s.snapshotNow(); s.flush()
        assertEquals(2, store.dueCount(id, 60))
        s.apply(Operation.RemoveCard("a"))
        s.apply(Operation.PutCard(card("b", page, 8))) // reviewed: due date moves
        s.close()
        assertEquals(1, store.dueCount(id, 10))
        assertEquals(0, store.dueCount(id, 7))
        // A new process: the count comes from what was kept next to the listing, and is still right.
        val again = JvmStore.open(dbPath, clock)
        assertEquals(1, again.dueCount(id, 10))
        assertEquals(mapOf(id to 1), again.dueCounts(listOf(id, "gone"), 10)) // a notebook that is gone is left out
        assertTrue(again.getSetting("local.due.v1.$id") != null)
        again.deleteNotebook(id)
        assertEquals(null, again.getSetting("local.due.v1.$id"))
    }

    @Test fun newSnapshotsPrewarmColdShelfWithoutReadingNotebookPayloads() {
        val fixedClock = { 100L }
        val url = "jdbc:sqlite:$dbPath"
        val warm = LinkedHashMap<String, Int>()
        val pending = JdbcSqliteDriver(url, Properties(), AnotellyDb.Schema).use { driver ->
            val writer = NoteStore(driver, fixedClock)
            repeat(16) { i ->
                val id = writer.createNotebook("Dummy $i", pageCount = 32)
                if (i % 4 == 0) {
                    warm[id] = 0
                } else {
                    val state = writer.load(id, lazy = true).state
                    val p = state.pages[3].id
                    val first = card("early", p, 100L)
                    val late = card("late", p, 101L)
                    val duplicate = first.copy(due = 0L)
                    val seq = writer.append(id, listOf(Operation.PutCard(first), Operation.PutCard(late)))
                    writer.writeSnapshot(id, seq, SnapshotData(state.meta, state.pages, emptyMap(), emptySet(),
                        cards = listOf(first, duplicate, late)))
                    warm[id] = 1
                }
            }
            val id = writer.createNotebook("Dummy pending", pageCount = 16)
            val before = writer.latestEditSequence(id)
            val state = writer.load(id, lazy = true).state
            writer.append(id, listOf(Operation.PutCard(card("pending", state.pages[0].id, 100L))))
            writer.writeSnapshot(id, before, SnapshotData(state.meta, state.pages, emptyMap(), emptySet()))
            assertEquals(null, writer.getSetting("local.due.v1.$id"), "a newer log edit must prevent eager cache seeding")
            id
        }
        var manifests = 0
        var pageOrAssetQueries = 0
        var replays = 0
        JdbcSqliteDriver(url, Properties(), AnotellyDb.Schema).use { raw ->
            val readCounter = object : SqlDriver by raw {
                override fun <R> executeQuery(
                    identifier: Int?, sql: String, mapper: (SqlCursor) -> QueryResult<R>,
                    parameters: Int, binders: (SqlPreparedStatement.() -> Unit)?,
                ): QueryResult<R> {
                    val query = sql.lowercase()
                    if ("select manifest" in query || "select * from notebook" in query) manifests++
                    if ("from page_blob" in query || "from asset" in query) pageOrAssetQueries++
                    if ("from op_log" in query && "as frame" in query) replays++
                    return raw.executeQuery(identifier, sql, mapper, parameters, binders)
                }
            }
            val cold = NoteStore(readCounter, fixedClock)
            assertEquals(warm.mapValues { 0 }, cold.dueCounts(warm.keys.toList(), 99))
            assertEquals(warm, cold.dueCounts(warm.keys.toList(), 100))
            assertEquals(warm.mapValues { it.value * 2 }, cold.dueCounts(warm.keys.toList(), 101))
            assertEquals(0, manifests, "a first shelf check after restart must use the seeded schedule")
            assertEquals(0, replays)
            assertEquals(mapOf(pending to 1), cold.dueCounts(listOf(pending, "gone"), 100))
            assertEquals(1, manifests)
            assertEquals(1, replays)
            assertEquals(0, pageOrAssetQueries, "even the valid pending-log fallback does not open pages")
        }
    }
}

class CapUnderFastScrollTest {
    private val dir: File = Files.createTempDirectory("anotelly-cap").toFile()
    private val dbPath = File(dir, "test.db").absolutePath
    private var now = 1_700_000_000_000L
    private val clock = { now++ }
    private val random = Random(2)
    private val io = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)

    @AfterTest
    fun cleanup() { io.close(); dir.deleteRecursively() }

    @Test
    fun theCapHoldsEvenWhenEveryBatchIsCancelledAfterOnePage() = runBlocking {
        val store = JvmStore.open(dbPath, clock)
        val id = store.createNotebook("Cap", pageCount = 60)
        val s0 = NotebookSession(store, store.load(id), scope, io, clock)
        val ids = s0.state.pages.map { it.id }
        for (p in ids) repeat(30) {
            val b = StrokePoints.Builder(40)
            for (i in 0 until 40) b.add(random.nextFloat() * 500, random.nextFloat() * 700, 0.5f, 0.3f, 1.1f, i * 5)
            s0.apply(Operation.AddStroke(p, Stroke(newId(random), BrushSpec(BrushIds.PEN, 0xFF000000.toInt(), 1.6f), b.build())))
        }
        s0.close()
        val reader = JvmStore.open(dbPath, clock)
        val onePage = reader.load(id).state.strokeBytes(ids[0])
        val s = NotebookSession(reader, reader.load(id, lazy = true), scope, io, clock, pageBudgetBytes = onePage * 4)
        var worst = 0L
        for (i in ids.indices) {
            // Ask for three pages and give up after the first one arrives, as a fast fling does.
            kotlinx.coroutines.withTimeoutOrNull(1) { s.ensurePages(listOf(ids[i], ids[(i + 1) % 60], ids[(i + 2) % 60])) }
            s.ensurePages(listOf(ids[i]))
            worst = maxOf(worst, s.state.loadedStrokeBytes())
        }
        assertTrue(worst <= onePage * 5, "memory went to ${worst / onePage} pages with a cap of 4")
        s.close()
    }
}
