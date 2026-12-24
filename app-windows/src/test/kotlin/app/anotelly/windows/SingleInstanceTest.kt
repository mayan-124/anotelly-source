package app.anotelly.windows

import app.anotelly.windows.app.NotebookLocks
import app.anotelly.windows.app.SingleInstance
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import java.nio.file.Files
import java.util.concurrent.TimeUnit
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Two real JVM processes on one data folder: the second must not be able to run alongside the first. */
class SingleInstanceTest {
    private val home: File = Files.createTempDirectory("anotelly-inst").toFile()
    private val children = ArrayList<Process>()

    @AfterTest
    fun cleanup() {
        children.forEach { it.destroyForcibly().waitFor(5, TimeUnit.SECONDS) }
        home.deleteRecursively()
    }

    private class Child(val process: Process) {
        private val reader = BufferedReader(InputStreamReader(process.inputStream))
        fun line(): String? { while (true) { val l = reader.readLine() ?: return null; if (!l.startsWith("Picked up ")) return l } }
        fun stop() { process.outputStream.close(); process.waitFor(10, TimeUnit.SECONDS) }
    }

    private fun start(vararg args: String): Child {
        val java = File(System.getProperty("java.home"), "bin/java").path
        val p = ProcessBuilder(java, "-cp", System.getProperty("java.class.path"), "app.anotelly.windows.InstanceProbe", args[0], home.path, *args.drop(1).toTypedArray())
            .redirectErrorStream(true).start()
        children += p
        return Child(p)
    }

    @Test
    fun secondProcessIsNotTheOwnerAndItsRequestReachesTheFirst() {
        val owner = start("owner")
        assertEquals("OWNER", owner.line())

        val me = SingleInstance(home)
        assertEquals(SingleInstance.Outcome.Other, me.acquire(), "a second process must not become an instance")
        val file = File(home, "My Notes.anote").apply { writeText("x") }
        me.forward(listOf(file))
        assertEquals("REQUEST ${file.path}", owner.line())
        me.forward(emptyList())
        assertEquals("REQUEST (focus)", owner.line())

        // The lock goes away with the process, even when it is killed.
        owner.process.destroyForcibly().waitFor()
        assertEquals(SingleInstance.Outcome.Owner, SingleInstance(home).acquire())
    }

    @Test
    fun requestsAreOnlyAnoteFilesThatExistAndStaleOnesAreDroppedOnStart() {
        val i = SingleInstance(home)
        File(home, "inbox").mkdirs()
        File(home, "inbox/old.req").writeText("C:\\old.anote")
        assertEquals(SingleInstance.Outcome.Owner, i.acquire())
        assertEquals(emptyList(), i.takeRequests(), "requests from before this start are not replayed")

        val good = File(home, "a.anote").apply { writeText("x") }
        val notAnote = File(home, "b.txt").apply { writeText("x") }
        SingleInstance(home).forward(listOf(good, notAnote, File(home, "missing.anote")), waitMs = 0)
        val got = i.takeRequests()
        assertEquals(listOf(listOf(good)), got.map { it.paths })
        assertEquals(emptyList(), i.takeRequests(), "a request is taken once")
    }

    @Test
    fun aNotebookOpenInAnotherProcessIsRefused() {
        val other = start("notebook", "nb1")
        assertEquals("HELD", other.line())

        val locks = NotebookLocks(home)
        assertNull(locks.acquire("nb1"), "the notebook is open in the other process")
        val b = locks.acquire("nb2")
        assertNotNull(b, "another notebook is fine")

        other.stop()
        val again = locks.acquire("nb1")
        assertNotNull(again, "free again once the other process closed it")
        again.close(); b.close()
    }

    @Test
    fun theSameProcessMayOpenANotebookTwiceAndTheLockStaysUntilTheLastClose() {
        val locks = NotebookLocks(home)
        val first = locks.acquire("nb")!!
        val second = locks.acquire("nb")!!
        first.close()
        val other = start("notebook", "nb")
        assertEquals("REFUSED", other.line(), "still held through the second lease")
        other.stop()
        second.close()
        val third = start("notebook", "nb")
        assertEquals("HELD", third.line())
        third.stop()
        assertTrue(true)
    }
}
