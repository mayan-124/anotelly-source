package app.anotelly.core.storage

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** A hand-edited backup or an old database must never leave the folder tree with a loop. */
class FolderCycleTest {
    private var now = 1_700_000_000_000L
    private val clock = { now++ }

    private fun backupWith(foldersJson: String): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { z ->
            z.putNextEntry(ZipEntry("backup.json"))
            z.write("""{"backupVersion":1,"folders":$foldersJson}""".encodeToByteArray())
            z.closeEntry()
        }
        return out.toByteArray()
    }

    /** Runs [block] on another thread so a loop that never ends fails the test instead of hanging it. */
    private fun withinFiveSeconds(block: () -> Unit) {
        var error: Throwable? = null
        val t = Thread { try { block() } catch (e: Throwable) { error = e } }.apply { isDaemon = true; start() }
        t.join(5_000)
        assertTrue(!t.isAlive, "the operation did not finish (endless loop)")
        error?.let { throw it }
    }

    @Test
    fun restoreDropsParentLinksThatCloseACycleOrPointNowhere() {
        val store = JvmStore.open(null, clock)
        val json = """[
            {"id":"a","name":"A","parentId":"b"},
            {"id":"b","name":"B","parentId":"a"},
            {"id":"self","name":"Self","parentId":"self"},
            {"id":"lost","name":"Lost","parentId":"missing"},
            {"id":"ok","name":"Ok","parentId":"top"},
            {"id":"top","name":"Top"}
        ]"""
        Backup.restore(store, ByteArrayInputStream(backupWith(json))) { _, _ -> }

        val byId = store.folders().associateBy { it.id }
        assertEquals(6, byId.size, "no folder is lost")
        // Every folder reaches the top level in a bounded number of steps.
        for (f in byId.values) {
            var p = f.parentId; var steps = 0
            while (p != null) { assertTrue(steps++ < 10, "${f.id} is in a loop"); p = byId[p]?.parentId ?: if (p in byId) null else error("${f.id} has a missing parent") }
        }
        // Exactly one link of the A/B pair is cut, and the good links stay.
        assertEquals(1, listOf(byId["a"], byId["b"]).count { it!!.parentId == null })
        assertNull(byId["self"]!!.parentId)
        assertNull(byId["lost"]!!.parentId)
        assertEquals("top", byId["ok"]!!.parentId)
    }

    @Test
    fun restoreAlsoRepairsALoopMadeWithFoldersAlreadyInTheLibrary() {
        val store = JvmStore.open(null, clock)
        store.ensureFolder("x", "X", "y")           // y is not there yet
        Backup.restore(store, ByteArrayInputStream(backupWith("""[{"id":"y","name":"Y","parentId":"x"}]"""))) { _, _ -> }
        val byId = store.folders().associateBy { it.id }
        assertEquals(1, listOf(byId["x"], byId["y"]).count { it!!.parentId == null })
    }

    @Test
    fun moveFolderStopsOnAnAlreadyBrokenTree() {
        val store = JvmStore.open(null, clock)
        store.ensureFolder("a", "A", "b")
        store.ensureFolder("b", "B", "a")            // a loop, as an old or edited database could hold
        val c = store.createFolder("C")
        withinFiveSeconds { store.moveFolder(c.id, "a") }
        withinFiveSeconds { assertEquals(false, store.moveFolder("a", "b")) }
    }
}
