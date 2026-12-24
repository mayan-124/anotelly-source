package app.anotelly.core.storage

import app.anotelly.core.model.BrushIds
import app.anotelly.core.model.BrushSpec
import app.anotelly.core.model.NotebookState
import app.anotelly.core.model.PageSize
import app.anotelly.core.model.PdfRef
import app.anotelly.core.model.Stroke
import app.anotelly.core.model.StrokePoints
import app.anotelly.core.model.format.FormatException
import app.anotelly.core.model.newId
import app.anotelly.core.model.oplog.Operation
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ArchiveTest {
    private var now = 1_700_000_000_000L
    private val clock = { now++ }
    private val random = Random(5)

    private fun stroke(): Stroke {
        val b = StrokePoints.Builder()
        repeat(30) { b.add(random.nextFloat() * 500, random.nextFloat() * 800, random.nextFloat(), timeMs = it * 4) }
        return Stroke(newId(random), BrushSpec(BrushIds.PEN, -16777216, 1.6f), b.build())
    }

    private fun filled(store: NoteStore, title: String = "Notes", folder: String? = null): String {
        val id = store.createNotebook(title, folderId = folder, pageCount = 3)
        val pages = store.load(id).state.pages.map { it.id }
        store.append(id, List(12) { Operation.AddStroke(pages[it % 3], stroke()) })
        return id
    }

    private fun assertSame(a: NotebookState, b: NotebookState) {
        assertEquals(a.pages, b.pages)
        a.pages.forEach { assertEquals(a.strokes(it.id), b.strokes(it.id)) }
        assertEquals(a.meta.title, b.meta.title)
    }

    private fun export(store: NoteStore, id: String, pdf: ByteArray? = null): ByteArray =
        ByteArrayOutputStream().also { out ->
            NotebookArchive.write(store, id, pdf?.let { bytes -> { ByteArrayInputStream(bytes) } }, out)
        }.toByteArray()

    private fun manifestOf(bytes: ByteArray): String {
        ZipInputStream(ByteArrayInputStream(bytes)).use { z ->
            while (true) {
                val e = z.nextEntry ?: break
                if (e.name == "manifest.json") return z.readBytes().decodeToString()
            }
        }
        error("no manifest")
    }

    @Test
    fun oldRoundMarkersAndNewTipsSurviveSaveAndReopen() {
        val src = JvmStore.open(null, clock)
        val id = filled(src)
        val page = src.load(id).state.pages.first().id
        val old = stroke().copy(brush = BrushSpec(BrushIds.HIGHLIGHTER, -256, 10f))
        src.append(id, listOf(Operation.AddStroke(page, old)))
        // Round markers are written in the legacy encoding, without tag 5.
        val dst = JvmStore.open(null, clock)
        NotebookArchive.import(dst, export(src, id).inputStream(), false) { _, _ -> }
        assertSame(src.load(id).state, dst.load(id).state)
        for (tip in app.anotelly.core.model.HighlighterTip.entries.drop(1)) {
            val mark = old.copy(id = newId(), brush = old.brush.copy(highlighterTip = tip))
            dst.append(id, listOf(Operation.AddStroke(page, mark)))
        }
        val reopened = JvmStore.open(null, clock)
        NotebookArchive.import(reopened, export(dst, id).inputStream(), false) { _, _ -> }
        assertSame(dst.load(id).state, reopened.load(id).state)
        assertEquals(old, reopened.load(id).state.strokes(page).first { it.id == old.id })
    }

    @Test
    fun stampStrokesMakeTheArchiveVersion3AndKeepTheirPreset() {
        val src = JvmStore.open(null, clock)
        val id = filled(src)
        assertTrue(manifestOf(export(src, id)).contains("\"formatVersion\": 2"), "no stamps: still version 2")
        val page = src.load(id).state.pages[0].id
        val st = stroke().let {
            it.copy(brush = BrushSpec(BrushIds.STAMP_CHALK, -16777216, 12f, stamp = app.anotelly.core.model.StampSpec("My chalk", 1, 77L, mapOf(3 to 0.2f))))
        }
        src.append(id, listOf(Operation.AddStroke(page, st)))
        val bytes = export(src, id)
        assertTrue(manifestOf(bytes).contains("\"formatVersion\": 3"))
        val dst = JvmStore.open(null, clock)
        val newId = NotebookArchive.import(dst, ByteArrayInputStream(bytes), asCopyWhenExists = false) { _, _ -> }
        val back = dst.load(newId).state.strokes(page).first { it.id == st.id }
        assertEquals(st, back)
        assertEquals(77L, back.brush.stamp!!.seed)
    }

    @Test
    fun exportImportRoundTripKeepsContentAndLog() {
        val src = JvmStore.open(null, clock)
        val id = filled(src)
        val bytes = export(src, id)

        val dst = JvmStore.open(null, clock)
        val imported = NotebookArchive.import(dst, ByteArrayInputStream(bytes), asCopyWhenExists = true) { _, _ -> }
        assertEquals(id, imported)
        assertSame(src.load(id).state, dst.load(id).state)
        assertEquals(src.opLog(id), dst.opLog(id))
        assertTrue(dst.load(id).report.clean)
    }

    @Test
    fun importingAnExistingNotebookMakesACopy() {
        val store = JvmStore.open(null, clock)
        val id = filled(store, "Physics")
        val copy = NotebookArchive.import(store, ByteArrayInputStream(export(store, id)), asCopyWhenExists = true) { _, _ -> }
        assertNotEquals(id, copy)
        assertEquals("Physics (copy)", store.load(copy).state.meta.title)
        assertEquals(2, store.notebooks().size)
        // The copy still rebuilds from its own log.
        store.corruptManifestForTest(copy, "")
        assertEquals("Physics (copy)", store.load(copy).state.meta.title)
    }

    @Test
    fun pdfBytesTravelWithTheNotebook() {
        val store = JvmStore.open(null, clock)
        val id = store.createNotebook("Paper", pdf = PdfRef("background.pdf", 1), pdfPageSizes = listOf(PageSize(612f, 792f)))
        val pdf = "%PDF-1.4 fake".encodeToByteArray()
        val dst = JvmStore.open(null, clock)
        var saved: Pair<String, ByteArray>? = null
        NotebookArchive.import(dst, ByteArrayInputStream(export(store, id, pdf)), true) { nb, b -> saved = nb to b }
        assertEquals(id, saved!!.first)
        assertContentEquals(pdf, saved!!.second)
    }

    @Test
    fun damagedPageInArchiveIsRebuiltFromLog() {
        val store = JvmStore.open(null, clock)
        val id = filled(store)
        val original = store.load(id).state
        val bytes = rewriteEntry(export(store, id), "pages/${original.pages[1].id}.strokes", byteArrayOf(1, 2, 3))
        val c = NotebookArchive.read(ByteArrayInputStream(bytes))
        assertTrue(c.report.recoveredFromLog)
        assertSame(original, c.state)
    }

    @Test
    fun garbageIsRejected() {
        assertFailsWith<FormatException> { NotebookArchive.read(ByteArrayInputStream(zipOf("hello.txt" to "hi".encodeToByteArray()))) }
        assertFailsWith<FormatException> { Backup.restore(JvmStore.open(null, clock), ByteArrayInputStream(zipOf())) { _, _ -> } }
    }

    @Test
    fun backupRestoresEveryNotebookAndFolder() {
        val src = JvmStore.open(null, clock)
        val school = src.createFolder("School \"2026\"")
        val a = filled(src, "A", folder = school.id)
        val b = filled(src, "B")
        val out = ByteArrayOutputStream()
        assertEquals(2, Backup.write(src, { null }, out))

        val dst = JvmStore.open(null, clock)
        val r = Backup.restore(dst, ByteArrayInputStream(out.toByteArray())) { _, _ -> }
        assertEquals(2, r.restored)
        assertTrue(r.failed.isEmpty())
        assertEquals(listOf(school), dst.folders().map { it.copy(createdAt = school.createdAt) })
        assertEquals(school.id, dst.load(a).state.meta.folderId)
        assertSame(src.load(a).state, dst.load(a).state)
        assertSame(src.load(b).state, dst.load(b).state)

        // Restoring again replaces instead of duplicating.
        Backup.restore(dst, ByteArrayInputStream(out.toByteArray())) { _, _ -> }
        assertEquals(2, dst.notebooks().size)
    }

    @Test
    fun notebookIdFromAFileIsNeverUsedAsAPath() {
        // A crafted file can carry any id; the apps use the id as the saved PDF's file name.
        for (evil in listOf("../../evil", "..\\..\\evil", "C:\\evil", "a/b", "")) {
            val src = JvmStore.open(null, clock)
            val id = src.createNotebook("Paper", pdf = PdfRef("background.pdf", 1), pdfPageSizes = listOf(PageSize(612f, 792f)), id = evil)
            val dst = JvmStore.open(null, clock)
            var saved: String? = null
            val newId = NotebookArchive.import(dst, ByteArrayInputStream(export(src, id, "%PDF".encodeToByteArray())), false) { nb, _ -> saved = nb }
            assertTrue(Regex("[A-Za-z0-9_-]{1,100}").matches(saved!!), "PDF saved under unsafe id '$saved' for '$evil'")
            assertEquals(newId, saved)
            assertEquals("Paper", dst.load(newId).state.meta.title)
        }
    }

    @Test
    fun notebookFromUnknownFolderLandsAtTopLevel() {
        val src = JvmStore.open(null, clock)
        val f = src.createFolder("Elsewhere")
        val id = filled(src, folder = f.id)
        val dst = JvmStore.open(null, clock)
        NotebookArchive.import(dst, ByteArrayInputStream(export(src, id)), true) { _, _ -> }
        assertNull(dst.load(id).state.meta.folderId)
        assertNull(dst.summary(id)!!.folderId)
    }

    private fun zipOf(vararg entries: Pair<String, ByteArray>): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { z -> for ((n, b) in entries) { z.putNextEntry(ZipEntry(n)); z.write(b); z.closeEntry() } }
        return out.toByteArray()
    }

    private fun rewriteEntry(zip: ByteArray, name: String, bytes: ByteArray): ByteArray {
        val entries = ArrayList<Pair<String, ByteArray>>()
        ZipInputStream(ByteArrayInputStream(zip)).use { z ->
            while (true) {
                val e = z.nextEntry ?: break
                entries += e.name to (if (e.name == name) bytes else z.readBytes())
            }
        }
        return zipOf(*entries.toTypedArray())
    }
}
