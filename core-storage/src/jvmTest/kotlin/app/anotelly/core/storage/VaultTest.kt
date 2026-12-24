package app.anotelly.core.storage

import app.anotelly.core.model.*
import app.anotelly.core.model.audio.*
import app.anotelly.core.model.oplog.Operation
import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.test.*

class VaultTest {
    private val dir = File.createTempFile("vault", "").let { it.delete(); it.mkdirs(); it }
    @AfterTest fun clean() { dir.deleteRecursively() }
    private fun pdf(id: String) = File(dir, "$id.pdf")

    private fun NoteStore.secretBook(): String {
        val id = createNotebook("Diary", pageCount = 2)
        val p = load(id).state.pages[0].id
        append(id, listOf(Operation.PutElement(p, PageElement("e", ElementKind.Text.id, 0f, 0f, 9f, 9f, text = "SECRETWORDS")),
            Operation.AddStroke(p, Stroke("s", BrushSpec("pen", 0, 1f), StrokePoints.Builder().add(1f, 2f, 1f).build()))))
        setTags(id, listOf("private"))
        return id
    }

    @Test fun aLockedNotebookLeavesNothingReadableInTheFileAndComesBackWhole() {
        val file = File(dir, "a.db")
        val store = JvmStore.open(file.path); val vault = JvmVault(store, ::pdf, rounds = 10_000)
        val id = store.secretBook(); val before = store.load(id).state
        assertFalse(vault.exists()); val key = vault.create("1234 fünf")
        vault.seal(id)
        assertTrue(store.load(id).state.pages.isEmpty()); assertEquals(setOf(id), store.sealedIds())
        assertEquals("Diary", store.summary(id)!!.title); assertTrue(store.summary(id)!!.tags.isEmpty())
        assertFalse("SECRETWORDS" in String(file.readBytes(), Charsets.ISO_8859_1), "the text is gone from the database file")
        assertNull(vault.unlock("1234")); assertContentEquals(key, vault.unlock("1234 fünf"))
        // The shelf entry can be changed while locked.
        store.renameNotebook(id, "My diary"); store.setFavorite(id, true)
        assertFalse(vault.open(id, JvmVault(JvmStore.open(null), ::pdf, 10_000).create("x")), "another key does not fit")
        assertTrue(vault.open(id, key))
        val after = store.load(id).state
        assertEquals(before.pages, after.pages); assertEquals(before.elements(before.pages[0].id), after.elements(before.pages[0].id)); assertEquals(1, after.strokes(before.pages[0].id).size)
        assertEquals("My diary", after.meta.title); assertTrue(after.meta.favorite); assertEquals(listOf("private"), after.meta.tags)
        vault.change(key, "new"); assertNull(vault.unlock("1234 fünf")); assertContentEquals(key, vault.unlock("new"))
        vault.seal(id); assertTrue(vault.open(id, key)); vault.release(id); assertTrue(store.sealedIds().isEmpty())
    }

    @Test fun backupsKeepLockedNotebooksLockedAndTheyOpenElsewhereWithTheirPasscode() {
        val a = JvmStore.open(null); val va = JvmVault(a, ::pdf, 10_000)
        val id = a.secretBook(); a.createNotebook("Open one"); va.create("pass"); va.seal(id)
        val zip = ByteArrayOutputStream().also { assertEquals(2, Backup.write(a, { null }, it)) }.toByteArray()
        assertFalse("SECRETWORDS" in String(zip, Charsets.ISO_8859_1))
        val b = JvmStore.open(null); val vb = JvmVault(b, ::pdf, 10_000)
        assertEquals(2, Backup.restore(b, zip.inputStream()) { _, _ -> }.restored)
        assertEquals("Diary", b.summary(id)!!.title); assertNull(vb.keyFor(id, "nope"))
        assertTrue(vb.open(id, vb.keyFor(id, "pass")!!)); assertEquals(2, b.load(id).state.pages.size)
    }

    @Test fun soundIsStoredOnceAndTravelsWithTheNotebook() {
        val store = JvmStore.open(null); val id = store.createNotebook("Class")
        val pcm = ShortArray(Sound.PIECE) { (it % 200 * 30).toShort() }; val bytes = Adpcm.encode(pcm)
        store.append(id, listOf(Operation.PutAsset(Asset("snd", Sound.MIME, bytes)), Operation.EditMeta(Recording.META + "r", Recording("r", "One", 5, listOf(SoundPiece("snd", 5, pcm.size))).encode())))
        val loaded = store.load(id).state
        assertFalse(loaded.asset("snd")!!.inMemory, "read only when played"); assertContentEquals(bytes, loaded.asset("snd")!!.bytes)
        store.writeSnapshot(id, store.latestEditSequence(id), SnapshotData(loaded.meta, loaded.pages, emptyMap(), emptySet(), assets = loaded.assets.values.toList(), newAssets = setOf("snd")))
        assertTrue(store.load(id).report.clean); assertEquals(0, store.notebookSizes(id).assetBytes)
        val copy = store.duplicateNotebook(id); assertContentEquals(bytes, store.load(copy).state.asset("snd")!!.bytes)
        val file = ByteArrayOutputStream().also { NotebookArchive.write(store, id, null, it) }.toByteArray()
        assertTrue(file.size < bytes.size * 1.3)
        val other = JvmStore.open(null); NotebookArchive.import(other, file.inputStream(), false) { _, _ -> }
        assertContentEquals(bytes, other.load(id).state.asset("snd")!!.bytes); assertTrue(other.load(id).report.clean); assertEquals(1, other.load(id).state.meta.audio.size)
        assertEquals(1, Backup.restore(JvmStore.open(null), ByteArrayOutputStream().also { Backup.write(store, { null }, it) }.toByteArray().inputStream()) { _, _ -> }.restored - 1)
    }
}
