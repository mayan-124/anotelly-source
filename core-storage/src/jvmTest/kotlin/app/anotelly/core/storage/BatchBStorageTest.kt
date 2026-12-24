package app.anotelly.core.storage

import app.anotelly.core.model.Asset
import app.anotelly.core.model.BrushSpec
import app.anotelly.core.model.CardSide
import app.anotelly.core.model.CoverLook
import app.anotelly.core.model.CoverStyle
import app.anotelly.core.model.ElementKind
import app.anotelly.core.model.Flashcard
import app.anotelly.core.model.PageElement
import app.anotelly.core.model.StampSpec
import app.anotelly.core.model.Stroke
import app.anotelly.core.model.StrokePoints
import app.anotelly.core.model.Template
import app.anotelly.core.model.oplog.Operation
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import java.sql.DriverManager
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class BatchBStorageTest {
    private val dir: File = Files.createTempDirectory("anotelly-b").toFile()
    private val dbPath = File(dir, "lib.db").absolutePath
    private var now = 1_700_000_000_000L
    private val clock = { now++ }

    @AfterTest
    fun cleanup() { dir.deleteRecursively() }

    private fun userVersion(): Int = DriverManager.getConnection("jdbc:sqlite:$dbPath").use { c ->
        c.createStatement().use { st -> st.executeQuery("PRAGMA user_version").use { it.next(); it.getInt(1) } }
    }

    private fun sql(vararg statements: String) = DriverManager.getConnection("jdbc:sqlite:$dbPath").use { c ->
        c.createStatement().use { st -> statements.forEach { st.execute(it) } }
    }

    private val png = byteArrayOf(-119, 80, 78, 71, 1, 2, 3, 4)

    @Test
    fun aVersion1DatabaseIsMigrated() {
        val id = JvmStore.open(dbPath, clock).createNotebook("Old")
        val fresh = userVersion()
        assertTrue(fresh >= 2, "schema version $fresh")
        // Turn it back into a version 1 database: no batch B tables or columns.
        sql("DROP TABLE asset", "PRAGMA user_version = 1")
        dropBatchBColumns()

        val store = JvmStore.open(dbPath, clock)
        assertEquals(fresh, userVersion())
        assertEquals("Old", store.load(id).state.meta.title)
        store.append(id, listOf(Operation.PutAsset(Asset("a", "image/png", png))))
        assertContentEquals(png, store.load(id).state.asset("a")!!.bytes)
        store.setFavorite(id, true)
        assertTrue(store.summary(id)!!.favorite)
    }

    @Test
    fun aVersion3DatabaseGetsTheCoverColumnAndKeepsItsNotebooks() {
        val before = JvmStore.open(dbPath, clock)
        val id = before.createNotebook("Old")
        before.setTags(id, listOf("exam"))
        sql("ALTER TABLE notebook DROP COLUMN look", "PRAGMA user_version = 3")
        val store = JvmStore.open(dbPath, clock)
        assertEquals(5, userVersion())
        assertEquals("Old" to listOf("exam"), store.summary(id)!!.let { it.title to it.tags })
        assertEquals(null, store.summary(id)!!.cover)
        store.setCoverLook(id, CoverLook(CoverStyle.Band, 0x123456))
        assertEquals("band:123456", store.notebooks().single().cover)
        assertEquals("band:123456", JvmStore.open(dbPath, clock).load(id).state.meta.cover)
        store.setCoverLook(id, null)
        assertEquals(null, store.summary(id)!!.cover)
    }

    @Test
    fun aDuplicateHasEverythingUnderItsOwnId() = runTest {
        val store = JvmStore.open(null, clock)
        val folder = store.createFolder("School")
        val id = store.createNotebook("Study", folderId = folder.id)
        store.setFavorite(id, true)
        store.setTags(id, listOf("exam"))
        store.setCoverLook(id, CoverLook(CoverStyle.Dots, 0x336699))
        val session = NotebookSession(store, store.load(id), backgroundScope, StandardTestDispatcher(testScheduler), clock)
        val p = session.state.pages[0].id
        val ink = Stroke("s", BrushSpec("stamp.chalk", -1, 2f, stamp = StampSpec("Chalk")), StrokePoints.Builder().add(1f, 2f, .5f).add(5f, 6f, .5f).build())
        session.apply(listOf(
            Operation.AddStroke(p, ink), Operation.PutAsset(Asset("a", "image/png", png)),
            Operation.PutElement(p, PageElement("i", ElementKind.Image.id, 0f, 0f, 9f, 9f, assetId = "a")),
            Operation.PutCard(Flashcard("c", CardSide(p, 0f, 0f, 9f, 9f), CardSide(p, 0f, 9f, 9f, 9f), createdAt = 1)),
        ))
        session.close()

        val copy = store.duplicateNotebook(id)
        val s = store.load(copy)
        assertTrue(s.report.clean)
        assertTrue(s.hasStampStrokes, "the copy still says it holds textured ink")
        assertEquals("Study (copy)", s.state.meta.title)
        assertEquals(listOf(ink), s.state.strokes(p))
        assertEquals("a", s.state.elements(p).single().assetId)
        assertContentEquals(png, s.state.asset("a")!!.bytes)
        assertEquals(1, s.state.cards.size)
        val row = store.summary(copy)!!
        assertEquals(folder.id, row.folderId)
        assertEquals(listOf("exam"), row.tags)
        assertEquals("dots:336699", row.cover)
        assertEquals(false, row.favorite, "a copy is not a favourite")
        assertTrue(store.summary(id)!!.favorite, "the original is untouched")
        assertEquals("Study (copy 2)", store.summary(store.duplicateNotebook(copy))!!.title)

        // The two are independent, and each rebuilds from its own log.
        store.append(copy, listOf(Operation.EraseStroke(p, "s")))
        assertEquals(1, store.load(id).state.strokes(p).size)
        store.corruptManifestForTest(copy, "broken")
        assertEquals("Study (copy)", store.load(copy).state.meta.title)
    }

    @Test
    fun foldersNestTagsFavouritesAndRecent() {
        val store = JvmStore.open(null, clock)
        val school = store.createFolder("School")
        val physics = store.createFolder("Physics", school.id)
        assertEquals(school.id, store.folders().first { it.id == physics.id }.parentId)
        assertEquals(false, store.moveFolder(school.id, physics.id), "a folder cannot go inside its own child")

        val a = store.createNotebook("Optics", folderId = physics.id)
        val b = store.createNotebook("Diary")
        store.setTags(a, listOf("exam", " physics ", "exam"))
        store.setFavorite(b, true)
        assertEquals(listOf("exam", "physics"), store.summary(a)!!.tags)
        assertEquals(listOf("exam", "physics"), store.load(a).state.meta.tags)
        assertEquals(listOf(a), store.notebooks(LibraryFilter.Tagged("EXAM")).map { it.id })
        assertEquals(listOf(b), store.notebooks(LibraryFilter.Favorites).map { it.id })
        assertEquals(listOf("exam", "physics"), store.allTags())

        assertEquals(emptyList(), store.notebooks(LibraryFilter.Recent))
        store.markOpened(a); store.markOpened(b)
        assertEquals(listOf(b, a), store.notebooks(LibraryFilter.Recent).map { it.id })

        // Deleting the middle folder moves its notebook and keeps the tree.
        store.deleteFolder(physics.id)
        assertEquals(school.id, store.summary(a)!!.folderId)

        // Backup keeps the tree.
        val sub = store.createFolder("Sub", school.id)
        val out = ByteArrayOutputStream()
        Backup.write(store, { null }, out)
        val other = JvmStore.open(null, clock)
        Backup.restore(other, ByteArrayInputStream(out.toByteArray())) { _, _ -> }
        assertEquals(school.id, other.folders().first { it.id == sub.id }.parentId)
        assertEquals(listOf("exam", "physics"), other.summary(a)!!.tags)
    }

    /** Removes the schema 3 columns (SQLite 3.35+ can drop columns). */
    private fun dropBatchBColumns() = sql(
        "ALTER TABLE folder DROP COLUMN parent_id",
        "ALTER TABLE notebook DROP COLUMN tags",
        "ALTER TABLE notebook DROP COLUMN favorite",
        "ALTER TABLE notebook DROP COLUMN opened_at",
        "ALTER TABLE notebook DROP COLUMN look",
    )

    @Test
    fun assetsElementsAndCardsSurviveSnapshotsDamageAndArchives() = runTest {
        val store = JvmStore.open(dbPath, clock)
        val id = store.createNotebook("Study", template = Template.Lined)
        val session = NotebookSession(store, store.load(id), backgroundScope, StandardTestDispatcher(testScheduler), clock)
        val p = session.state.pages[0].id
        val asset = Asset("img1", "image/png", png)
        val tape = PageElement("t", ElementKind.Tape.id, 1f, 2f, 30f, 10f, color = -256)
        val card = Flashcard("c", CardSide(p, 0f, 0f, 10f, 10f), CardSide(p, 0f, 20f, 10f, 10f), createdAt = 5)
        session.apply(
            listOf(
                Operation.PutAsset(asset),
                Operation.SetPageTemplate(p, Template.Custom, asset.id),
                Operation.PutElement(p, tape),
                Operation.PutCard(card),
            ),
        )
        session.close()

        val loaded = store.load(id)
        assertTrue(loaded.report.clean)
        val s = loaded.state
        assertContentEquals(png, s.asset("img1")!!.bytes)
        assertEquals("img1", s.page(p)!!.background)
        assertEquals(listOf(tape), s.elements(p))
        assertEquals(listOf(card), s.cards.toList())

        // A lost asset row is rebuilt from the log, which holds the bytes.
        sql("DELETE FROM asset")
        val recovered = store.load(id)
        assertTrue(recovered.report.recoveredFromLog)
        assertContentEquals(png, recovered.state.asset("img1")!!.bytes)

        // The .anote file carries all of it.
        val out = ByteArrayOutputStream()
        NotebookArchive.write(store, id, null, out)
        val c = NotebookArchive.read(ByteArrayInputStream(out.toByteArray()))
        assertTrue(c.report.clean)
        assertContentEquals(png, c.state.asset("img1")!!.bytes)
        assertEquals(listOf(tape), c.state.elements(p))
        assertEquals(listOf(card), c.state.cards.toList())

        val other = JvmStore.open(null, clock)
        val imported = NotebookArchive.import(other, ByteArrayInputStream(out.toByteArray()), asCopyWhenExists = false) { _, _ -> }
        val again = other.load(imported).state
        assertContentEquals(png, again.asset("img1")!!.bytes)
        assertEquals(Template.Custom, again.page(p)!!.template)
    }
}
