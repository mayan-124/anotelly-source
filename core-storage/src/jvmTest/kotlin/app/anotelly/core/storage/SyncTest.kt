package app.anotelly.core.storage

import app.anotelly.core.model.*
import app.anotelly.core.model.oplog.MetaKeys
import app.anotelly.core.model.oplog.Operation
import kotlinx.coroutines.runBlocking
import kotlin.random.Random
import kotlin.test.*

class SyncTest {
    /** A shared folder in memory. */
    private class Place : SyncPlace {
        val files = sortedMapOf<String, ByteArray>()
        var writes = 0
        override fun list(dir: String) = files.keys.filter { it.startsWith("$dir/") }.map { it.removePrefix("$dir/").substringBefore('/') }.distinct()
        override fun read(path: String) = files[path]
        override fun write(path: String, data: ByteArray) { files[path] = data; writes++ }
        override fun delete(path: String) { files.remove(path) }
    }
    private inner class Device(val name: String, val skew: Long = 0) {
        val store = JvmStore.open(null) { now + skew }
        var open: String? = null
        val pdfs = HashMap<String, ByteArray>()
        fun sync(place: SyncPlace, keep: Set<String> = emptySet()) = runBlocking {
            SyncEngine(object : StoreAccess { override suspend fun <T> use(block: NoteStore.() -> T) = store.block() }, place, name, { now + skew }, { it == open }, keep, pdfs::get, pdfs::set, pdfs::containsKey).run()
        }
        fun state(id: String) = store.load(id).state
        fun write(id: String, page: String, stroke: String) = store.append(id, listOf(Operation.AddStroke(page, ink(stroke)))).also { now += 10 }
    }
    private var now = 1_000_000L
    private fun ink(id: String) = Stroke(id, BrushSpec("pen", 0, 1f), StrokePoints.Builder().add(1f, 2f, 1f).add(3f, 4f, 1f).build())
    private fun shape(s: NotebookState) = listOf(s.meta.title, s.meta.tags, s.pages, s.pages.map { p -> s.strokes(p.id).map { it.id } to s.elements(p.id) }, s.meta.audio)

    @Test fun aNotebookTravelsAndInkFromBothSidesStays() {
        val place = Place(); val a = Device("PC"); val b = Device("Tablet", skew = -5000)
        val id = a.store.createNotebook("Biology", pageCount = 2); val p = a.state(id).pages[0].id
        a.write(id, p, "a1"); a.sync(place)
        val r = b.sync(place); assertTrue(r.received > 0); assertEquals(shape(a.state(id)), shape(b.state(id)))
        // Both write before they meet again.
        a.write(id, p, "a2"); b.write(id, p, "b1"); b.write(id, p, "b2")
        a.sync(place); b.sync(place); a.sync(place)
        assertEquals(setOf("a1", "a2", "b1", "b2"), a.state(id).strokes(p).map { it.id }.toSet()); assertEquals(shape(a.state(id)), shape(b.state(id)))
        assertTrue(a.store.load(id).report.clean)
        // Nothing new: nothing is sent or read again.
        val files = place.files.size; assertEquals(0, a.sync(place).let { it.sent + it.received }); assertEquals(0, b.sync(place).let { it.sent + it.received }); assertEquals(files, place.files.size)
    }

    @Test fun aSlowClockCannotUndoWhatItSaw() {
        val place = Place(); val a = Device("PC"); val b = Device("Tablet", skew = -3_600_000)
        val id = a.store.createNotebook("N"); val p = a.state(id).pages[0].id; a.write(id, p, "x"); a.sync(place); b.sync(place)
        b.store.append(id, listOf(Operation.EraseStroke(p, "x"))); b.sync(place); a.sync(place)
        assertTrue(a.state(id).strokes(p).isEmpty(), "the erase comes after the ink it erased")
    }

    @Test fun aPageDeletedHereButWrittenOnThereStaysAndLaterTitlesWin() {
        val place = Place(); val a = Device("PC"); val b = Device("Tablet")
        val id = a.store.createNotebook("N", pageCount = 3); val pages = a.state(id).pages.map { it.id }; a.sync(place); b.sync(place)
        a.store.append(id, listOf(Operation.DeletePage(pages[1]), Operation.DeletePage(pages[2]), Operation.EditMeta(MetaKeys.TITLE, "From PC"))); now += 100
        b.write(id, pages[1], "kept"); b.store.append(id, listOf(Operation.EditMeta(MetaKeys.TITLE, "From tablet")))
        a.sync(place); b.sync(place); a.sync(place); b.sync(place)
        for (d in listOf(a, b)) { assertEquals(listOf(pages[0], pages[1]), d.state(id).pages.map { it.id }, d.name); assertEquals(listOf("kept"), d.state(id).strokes(pages[1]).map { it.id }); assertEquals("From tablet", d.store.summary(id)!!.title) }
    }

    @Test fun anOpenNotebookWaitsAndIsMergedLater() {
        val place = Place(); val a = Device("PC"); val b = Device("Tablet")
        val id = a.store.createNotebook("N"); val p = a.state(id).pages[0].id; a.sync(place); b.sync(place)
        a.write(id, p, "a"); a.sync(place); b.open = id
        assertEquals(listOf("N"), b.sync(place).waiting); assertTrue(b.state(id).strokes(p).isEmpty())
        b.open = null; assertEquals(1, b.sync(place).received); assertEquals(1, b.state(id).strokes(p).size)
    }

    @Test fun foldersTrashAndPdfsTravelAndSomeNotebooksStayHere() {
        val place = Place(); val a = Device("PC"); val b = Device("Tablet")
        val school = a.store.createFolder("School"); val year = a.store.createFolder("Year 1", school.id)
        val id = a.store.createNotebook("N", folderId = year.id); val mine = a.store.createNotebook("Only here")
        val pdf = a.store.createNotebook("P", pdf = PdfRef("background.pdf", 1), pdfPageSizes = listOf(PageSize.A4)); a.pdfs[pdf] = byteArrayOf(1, 2, 3)
        a.sync(place, setOf(mine)); b.sync(place)
        assertEquals(listOf("School", "Year 1"), b.store.folders().map { it.name }); assertEquals(school.id, b.store.folders().first { it.id == year.id }.parentId)
        assertEquals(year.id, b.store.summary(id)!!.folderId); assertNull(b.store.summary(mine)); assertContentEquals(byteArrayOf(1, 2, 3), b.pdfs[pdf])
        now += 50; b.store.trash(id); b.store.renameFolder(school.id, "Uni"); b.sync(place); a.sync(place)
        assertEquals(listOf(id), a.store.trashed().map { it.id }); assertTrue(a.store.folders().any { it.name == "Uni" })
        now += 50; a.store.untrash(id); a.sync(place); b.sync(place); assertTrue(b.store.trashed().isEmpty())
        now += 50; b.store.trash(id); b.sync(place); now += 50; b.store.deleteNotebook(id); b.sync(place); a.sync(place)
        assertNull(a.store.summary(id), "deleted for good on both"); a.sync(place); b.sync(place); assertNull(b.store.summary(id), "and does not come back")
    }

    @Test fun halfCopiedFilesAreLeftForNextTime() {
        val place = Place(); val a = Device("PC"); val b = Device("Tablet")
        val id = a.store.createNotebook("N"); a.sync(place)
        val f = place.files.keys.first { it.endsWith(".ops") }; val whole = place.files.getValue(f)
        place.files[f] = whole.copyOf(whole.size - 7); b.sync(place); assertNull(b.store.summary(id))
        place.files[f] = whole; b.sync(place); assertEquals("N", b.store.summary(id)!!.title)
    }

    @Test fun threeDevicesAgreeWhateverTheOrder() {
        for (seed in 1..12) {
            val r = Random(seed); val place = Place(); val all = listOf(Device("A"), Device("B", 4000), Device("C", -4000))
            val id = all[0].store.createNotebook("N", pageCount = 3); all[0].sync(place); all[1].sync(place); all[2].sync(place)
            repeat(60) { n ->
                val d = all.random(r); val s = d.state(id); val p = s.pages.randomOrNull(r) ?: return@repeat
                now += r.nextLong(0, 500)
                when (r.nextInt(9)) {
                    0, 1, 2 -> d.write(id, p.id, "s$n")
                    3 -> s.strokes(p.id).randomOrNull(r)?.let { d.store.append(id, listOf(Operation.EraseStroke(p.id, it.id))) }
                    4 -> d.store.append(id, listOf(Operation.PutElement(p.id, PageElement("e${r.nextInt(5)}", ElementKind.Text.id, n.toFloat(), 0f, 5f, 5f, text = "$n"))))
                    5 -> if (s.pages.size > 1) d.store.append(id, listOf(Operation.DeletePage(p.id)))
                    6 -> d.store.append(id, listOf(Operation.AddPage(PageInfo("p$n", Template.Blank, 100f, 100f), r.nextInt(3))))
                    7 -> d.store.append(id, listOf(Operation.EditMeta(MetaKeys.TITLE, "t$n")))
                    else -> d.sync(place)
                }
            }
            repeat(2) { all.forEach { it.sync(place) } }
            assertEquals(shape(all[0].state(id)), shape(all[1].state(id)), "seed $seed"); assertEquals(shape(all[0].state(id)), shape(all[2].state(id)), "seed $seed")
            for (d in all) assertTrue(d.store.load(id).report.clean)
        }
    }

    @Test fun aCopiedDatabaseGetsAnIdOfItsOwnAndCountersNeverRepeat() {
        val place = Place(); val a = Device("PC"); a.store.createNotebook("N"); a.sync(place); val old = a.store.deviceId
        place.write("devices/$old.json", "{\"name\":\"copy\",\"token\":\"other\"}".encodeToByteArray()); a.sync(place)
        assertNotEquals(old, a.store.deviceId)
        val id = a.store.createNotebook("Last"); val high = a.store.opLog(id).maxOf { it.counter }; a.store.deleteNotebook(id)
        assertTrue(a.store.opLog(a.store.createNotebook("Next")).minOf { it.counter } > high)
    }
}
