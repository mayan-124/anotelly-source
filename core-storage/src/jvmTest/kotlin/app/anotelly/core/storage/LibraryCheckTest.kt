package app.anotelly.core.storage

import app.anotelly.core.model.*
import app.anotelly.core.model.oplog.Operation
import kotlinx.coroutines.*
import java.io.File
import kotlin.test.*

class LibraryCheckTest {
    private val dir = java.nio.file.Files.createTempDirectory("anotelly check").toFile(); private val db = File(dir, "notes.db"); private var now = 1_000L
    private val store = JvmStore.open(db.path) { now }
    @AfterTest fun end() { dir.deleteRecursively() }
    private fun stroke(id: String) = Stroke(id, BrushSpec("ballpoint", 0, 2f), StrokePoints.Builder().apply { for (k in 0 until 20) add(k * 3f, 50f, .5f, 0f, 0f, k * 8) }.build())
    private fun book(title: String, n: Int = 3): String = runBlocking { val id = store.createNotebook(title); val s = NotebookSession(store, store.load(id), this, Dispatchers.Unconfined, { now }); repeat(n) { s.apply(Operation.AddStroke(s.state.pages[0].id, stroke("$title$it"))) }; s.close(); id }

    @Test fun aSoundLibraryIsReadWholeWithTheTrash() {
        book("A"); val b = book("B", 5); store.trash(b); val seen = ArrayList<Pair<Int, Int>>(); val c = store.checkLibrary({ d, a -> seen += d to a })!!
        assertTrue(c.sound); assertEquals(2, c.books); assertEquals(8L, c.strokes); assertEquals(listOf(0 to 2, 1 to 2), seen); assertNull(store.checkLibrary(stop = { true }))
    }

    @Test fun aDamagedPageIsFoundAndCanBeRebuilt() {
        val a = book("A"); book("B"); store.corruptPageBlobForTest(a, store.load(a).state.pages[0].id, byteArrayOf(9, 9, 9, 9))
        val c = store.checkLibrary()!!; assertFalse(c.sound); assertEquals(listOf("A"), c.damaged.map { it.title }); assertEquals(1, c.damaged[0].pages); assertEquals("ok", c.database)
        // Opening it and closing it writes it whole again, from its history.
        runBlocking { NotebookSession(store, store.load(a), this, Dispatchers.Unconfined, { now }).close() }; assertTrue(store.checkLibrary()!!.sound); assertEquals(3, store.load(a).state.strokeCount)
    }

    @Test fun theNewestBackupIsOpenedAsForARestore() {
        val a = book("A"); book("B"); val out = File(dir, "backups").apply { mkdirs() }; val folder = LocalArchiveFolder(out); assertNull(store.testNewestArchive(folder, dir))
        store.writeScheduledArchive(folder, 3, { null }, dir); val t = store.testNewestArchive(folder, dir)!!; assertEquals(2, t.books); assertTrue(t.missing.isEmpty() && t.older.isEmpty()); assertEquals(out.listFiles()!!.single().length(), t.bytes)
        now += 10_000; book("C"); runBlocking { val s = NotebookSession(store, store.load(a), this, Dispatchers.Unconfined, { now }); s.apply(Operation.AddStroke(s.state.pages[0].id, stroke("new"))); s.close() }
        val u = store.testNewestArchive(folder, dir)!!; assertEquals(listOf("C"), u.missing); assertEquals(listOf("A"), u.older)
        val f = out.listFiles()!!.single(); val bytes = f.readBytes(); bytes[bytes.size / 2] = (bytes[bytes.size / 2] + 1).toByte(); f.writeBytes(bytes); assertFails { store.testNewestArchive(folder, dir) }; f.delete(); assertFails { store.testNewestArchive(folder, dir) }
        assertTrue(dir.listFiles()!!.none { it.name.startsWith("anotelly-restore-") }, "nothing is left behind")
    }
}
