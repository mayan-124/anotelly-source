package app.anotelly.core.storage

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * The cross-platform notebook file test, shared by the JVM (desktop/Windows) and Android builds
 * of this module. Each build writes its own fixture files into
 * `core-storage/src/commonTest/resources/crossplatform` (committed), and reads the files the other
 * build wrote. A fixture is rewritten only when missing or with `-Danotelly.writeFixtures=true`
 * (Gradle: `-PwriteFixtures`), so the committed files stay what the other platform produced.
 */
class CrossPlatformChecks(private val platform: String) {
    private val dir: File = File(System.getProperty("anotelly.fixtures") ?: "src/commonTest/resources/crossplatform")
    private val rewrite = System.getProperty("anotelly.writeFixtures") == "true"

    /** A store holding the fixture notebook and its PDF, as the app would have it. */
    private fun storeWithFixture(): Pair<NoteStore, String> {
        val store = NoteStore(testDriver(), CrossPlatformFixture.clockFrom(1_765_000_000_000L))
        return store to CrossPlatformFixture.build(store)
    }

    fun writeOwnFixture(name: String) {
        val (store, id) = storeWithFixture()
        val bytes = ByteArrayOutputStream().also { out ->
            NotebookArchive.write(store, id, { ByteArrayInputStream(CrossPlatformFixture.pdfBytes) }, out)
        }.toByteArray()
        // Whatever is written must read back on this platform too.
        val c = NotebookArchive.read(ByteArrayInputStream(bytes))
        CrossPlatformFixture.verify(c.state, c.log, c.pdf)
        save(name, bytes)
    }

    fun readOtherFixture(name: String) {
        val bytes = load(name)
        val c = NotebookArchive.read(ByteArrayInputStream(bytes))
        assertTrue(c.report.clean, "$platform read $name without repairs: ${c.report}")
        CrossPlatformFixture.verify(c.state, c.log, c.pdf)

        // Import it the way the app does, reopen it from the database, keep writing, export again.
        val store = NoteStore(testDriver(), CrossPlatformFixture.clockFrom(1_766_000_000_000L))
        val pdfs = HashMap<String, ByteArray>()
        val id = NotebookArchive.import(store, ByteArrayInputStream(bytes), asCopyWhenExists = true) { nb, b -> pdfs[nb] = b }
        val loaded = store.load(id)
        assertTrue(loaded.report.clean)
        CrossPlatformFixture.verify(loaded.state, store.opLog(id), pdfs[id])
        val page = loaded.state.pages.last().id
        val extra = loaded.state.strokes(page).first().copy(id = "added-on-$platform")
        store.append(id, listOf(app.anotelly.core.model.oplog.Operation.AddStroke(page, extra)))
        val again = ByteArrayOutputStream().also { NotebookArchive.write(store, id, { ByteArrayInputStream(pdfs[id]) }, it) }.toByteArray()
        val back = NotebookArchive.read(ByteArrayInputStream(again))
        assertEquals(7, back.state.strokes(page).size, "an edit made after import survives the next export")
    }

    fun writeOwnBackup(name: String) {
        val (store, _) = storeWithFixture()
        store.createFolder("Folder from $platform")
        val bytes = ByteArrayOutputStream().also { out ->
            Backup.write(store, { ByteArrayInputStream(CrossPlatformFixture.pdfBytes) }, out)
        }.toByteArray()
        save(name, bytes)
    }

    fun readOtherBackup(name: String) {
        val store = NoteStore(testDriver(), CrossPlatformFixture.clockFrom(1_767_000_000_000L))
        val pdfs = HashMap<String, ByteArray>()
        val r = Backup.restore(store, ByteArrayInputStream(load(name))) { id, b -> pdfs[id] = b }
        assertEquals(1, r.restored)
        assertEquals(emptyList(), r.failed)
        val id = CrossPlatformFixture.NOTEBOOK_ID
        CrossPlatformFixture.verify(store.load(id).state, store.opLog(id), pdfs[id])
        assertEquals(1, store.folders().size, "folders travel with a backup")
    }

    private fun save(name: String, bytes: ByteArray) {
        val f = File(dir, name)
        if (f.exists() && !rewrite) return
        dir.mkdirs()
        f.writeBytes(bytes)
        println("[crossplatform] $platform wrote ${f.absolutePath} (${bytes.size} bytes)")
    }

    private fun load(name: String): ByteArray {
        val f = File(dir, name)
        if (!f.exists()) fail("Missing fixture ${f.absolutePath}: run the other platform's tests first (they write it).")
        return f.readBytes()
    }
}
