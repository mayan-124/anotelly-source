@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package app.anotelly.core.storage

import app.anotelly.core.model.*
import app.anotelly.core.model.oplog.Operation
import app.anotelly.core.storage.db.AnotellyDb
import app.cash.sqldelight.db.QueryResult
import app.cash.sqldelight.db.SqlDriver
import app.cash.sqldelight.db.SqlPreparedStatement
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import kotlinx.coroutines.*
import kotlinx.coroutines.test.*
import java.io.File
import java.util.Properties
import kotlin.random.Random
import kotlin.test.*

/** What happens when the disk refuses: a real SQLite file, whose writes fail in the middle of a transaction. */
class SavingTroubleTest {
    private class Refusing(private val d: SqlDriver) : SqlDriver by d {
        @Volatile var full = false; private var n = 0
        override fun execute(identifier: Int?, sql: String, parameters: Int, binders: (SqlPreparedStatement.() -> Unit)?): QueryResult<Long> {
            if (full && (sql.trimStart().startsWith("INSERT", true) || sql.trimStart().startsWith("UPDATE", true)) && ++n % 2 == 0) throw java.sql.SQLException("[SQLITE_FULL] Insertion failed because database is full (database or disk is full)")
            return d.execute(identifier, sql, parameters, binders)
        }
    }
    private val dir = java.nio.file.Files.createTempDirectory("anotelly trouble").toFile(); private val file = File(dir, "notes.db")
    private val driver = Refusing(JdbcSqliteDriver("jdbc:sqlite:$file", Properties(), AnotellyDb.Schema)); private val store = NoteStore(driver) { 1_000L }
    @AfterTest fun end() { driver.close(); dir.deleteRecursively() }

    private fun full() { driver.full = true }
    private fun room() { driver.full = false }
    private fun stroke(i: Int, points: Int = 400): Stroke { val r = Random(i); return Stroke("s$i", BrushSpec("ballpoint", 0, 2f), StrokePoints.Builder().apply { for (k in 0 until points) add(r.nextFloat() * 500, r.nextFloat() * 800, r.nextFloat(), 0f, 0f, k * 8) }.build()) }
    private fun strokes(id: String) = store.load(id).state.let { s -> s.strokes(s.pages[0].id).map { it.id } }

    @Test fun aFullDiskLosesNothingOnceThereIsRoom() = runTest {
        val id = store.createNotebook("Full"); val s = NotebookSession(store, store.load(id), this, StandardTestDispatcher(testScheduler), { testScheduler.currentTime + 1_000 }); val page = s.state.pages[0].id
        s.apply(Operation.AddStroke(page, stroke(0))); advanceTimeBy(5_000); runCurrent(); assertNull(s.trouble.value); assertTrue(s.savedAt.value > 0)
        full(); for (i in 1..30) { s.apply(Operation.AddStroke(page, stroke(i))); advanceTimeBy(300) }; advanceTimeBy(60_000); runCurrent()
        val t = assertNotNull(s.trouble.value); assertTrue(t.isStorageTrouble() && t.isDiskFull(), "$t"); assertTrue(strokes(id).size < 31)
        s.apply(Operation.EraseStroke(page, "s3")); room(); advanceTimeBy(20_000); runCurrent(); assertNull(s.trouble.value, "it kept trying")
        val want = (0..30).filter { it != 3 }.map { "s$it" }; s.close(); assertNull(s.trouble.value); assertEquals(want, strokes(id))
        // The log has every change once: replayed from the start it gives the same page.
        assertEquals(31, store.opLog(id).count { it.op is Operation.AddStroke }); assertEquals(store.opLog(id).size, store.opLog(id).map { it.counter }.toSet().size)
    }

    @Test fun closingDoesNotHangAndSaysThatSomethingIsMissing() = runTest {
        val id = store.createNotebook("Closing"); val s = NotebookSession(store, store.load(id), this, StandardTestDispatcher(testScheduler), { 1_000L }); val page = s.state.pages[0].id; advanceUntilIdle()
        full(); for (i in 1..30) s.apply(Operation.AddStroke(page, stroke(i))); val began = testScheduler.currentTime; s.close(); assertNotNull(s.trouble.value); assertTrue(testScheduler.currentTime - began < 400_000)
        room(); val again = NotebookSession(store, store.load(id), this, StandardTestDispatcher(testScheduler), { 1_000L }); again.apply(Operation.AddStroke(page, stroke(99))); again.close(); assertNull(again.trouble.value); assertTrue("s99" in strokes(id), "the notebook itself is fine")
    }

    @Test fun aMistakeOfTheProgramDoesNotStopTheRestAndIsMadeGood() = runTest {
        var broken = 0; val id = store.createNotebook("Odd"); val s = NotebookSession(store, store.load(id), this, StandardTestDispatcher(testScheduler), { 1_000L }, coverRenderer = { broken++; error("cannot draw") }); val page = s.state.pages[0].id
        s.apply(Operation.AddStroke(page, stroke(1))); advanceTimeBy(5_000); runCurrent(); assertEquals(1, broken); assertNull(s.trouble.value, "a cover that cannot be drawn is no trouble for the notes"); assertEquals(listOf("s1"), strokes(id)); s.close(); assertNull(s.trouble.value)
    }

    @Test fun whichTroublesAreTheDisks() {
        assertTrue(java.io.IOException("x").isStorageTrouble()); assertFalse(IllegalStateException("x").isStorageTrouble()); assertTrue(RuntimeException(java.sql.SQLException("[SQLITE_FULL] database or disk is full")).let { it.isStorageTrouble() && it.isDiskFull() })
        assertFalse(java.sql.SQLException("[SQLITE_CONSTRAINT] UNIQUE constraint failed").isStorageTrouble()); assertFalse(java.sql.SQLException("[SQLITE_BUSY] locked").isDiskFull())
    }

    @Test fun aReallyFullDatabaseFailsCleanlyAndGoesOnLater() {
        val f = File(dir, "small.db"); JvmStore.open(f.path) { 1L }.createNotebook("Small")
        val d = JdbcSqliteDriver("jdbc:sqlite:$f", Properties().apply { put("max_page_count", "60") }); val small = NoteStore(d) { 1L }; val id = small.notebooks().single().id; val page = small.load(id).state.pages[0].id
        try {
            val e = assertFailsWith<Throwable> { for (i in 0..500) small.append(id, listOf(Operation.AddStroke(page, stroke(i)))) }; assertTrue(e.isStorageTrouble(), "$e") // SQLite has undone the change by itself, so the driver may only say "cannot rollback"
            val n = small.load(id).state.strokes(page).size; assertTrue(n > 0, "all that was written before is there"); assertFails { small.append(id, listOf(Operation.AddStroke(page, stroke(999)))) }; assertEquals(n, small.load(id).state.strokes(page).size)
        } finally { d.close() }
        // With room again nothing of the failed tries is left behind.
        val again = JvmStore.open(f.path) { 1L }; val before = again.load(id).state.strokes(page).size; again.append(id, listOf(Operation.AddStroke(page, stroke(999)))); assertEquals(before + 1, again.load(id).state.strokes(page).size); assertEquals("s999", again.load(id).state.strokes(page).last().id)
    }
}
