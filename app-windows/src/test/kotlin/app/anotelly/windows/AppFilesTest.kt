package app.anotelly.windows

import app.anotelly.core.storage.JvmStore
import app.anotelly.windows.app.AppFiles
import java.io.File
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AppFilesTest {
    private val dir: File = Files.createTempDirectory("anotelly-files").toFile()

    @AfterTest
    fun cleanup() { dir.deleteRecursively() }

    @Test
    fun dataFromTheInstallFolderIsCopiedOutOnceAndTheOldDatabaseKept() {
        val old = File(dir, "Local/Anotelly").apply { mkdirs() }
        File(old, "runtime").mkdirs() // the installed program lives here too
        val id = JvmStore.open(File(old, "anotelly.db").path).createNotebook("Written with the XP-Pen")
        File(old, "pdf").mkdirs()
        File(old, "pdf/$id.pdf").writeText("%PDF")

        val files = AppFiles(File(dir, "Roaming/Anotelly"))
        assertTrue(files.migrateFrom(old)!!.startsWith("moved notebooks"))
        assertEquals("Written with the XP-Pen", JvmStore.open(files.database.path).summary(id)!!.title)
        assertTrue(files.pdfFor(id).exists())
        assertTrue(File(old, "anotelly.db.moved").exists(), "old database kept, renamed")
        assertTrue(File(old, "pdf/$id.pdf").exists(), "old PDFs left in place")

        assertNull(files.migrateFrom(old), "only once")
    }

    @Test
    fun nothingHappensWithoutAnOldDatabaseOrWhenTheNewOneExists() {
        val old = File(dir, "old").apply { mkdirs() }
        val files = AppFiles(File(dir, "new"))
        assertNull(files.migrateFrom(old))
        File(old, "anotelly.db").writeText("x")
        files.home.mkdirs()
        files.database.writeText("newer")
        assertNull(files.migrateFrom(old))
        assertEquals("newer", files.database.readText())
        assertTrue(File(old, "anotelly.db").exists())
    }
}
