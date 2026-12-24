package app.anotelly.core.storage

import app.anotelly.core.model.BrushSpec
import app.anotelly.core.model.PageSize
import app.anotelly.core.model.PdfRef
import app.anotelly.core.model.Stroke
import app.anotelly.core.model.StrokePoints
import app.anotelly.core.model.format.FormatException
import app.anotelly.core.model.oplog.Operation
import java.io.*
import java.util.zip.*
import kotlin.test.*

private const val DAY = 86_400_000L

/** One test per choice of the restore preview, plus what must not happen without one. */
class RestoreChoiceTest {
    private var now = 1L
    private fun database() = JvmStore.open(null) { now }
    private fun save(store: NoteStore) = ByteArrayOutputStream().also { buffer ->
        Backup.write(store, { "%PDF-Backup".byteInputStream() }, buffer)
    }.toByteArray()
    private fun NoteStore.plan(bytes: ByteArray) = RestorePlan.inspect(this, bytes.inputStream())
    private fun NoteStore.restore(bytes: ByteArray, choices: Map<String, RestoreChoice> = emptyMap()) =
        plan(bytes).use { it.apply(this, choices, false) { _, _ -> } }
    private fun NoteStore.trashIds() = trashed().map { it.id }.toSet()
    private fun NoteStore.title(id: String) = load(id).state.meta.title
    private fun NoteStore.pdfBook(title: String, folder: String? = null) = createNotebook(title, folderId = folder,
        pdf = PdfRef("background.pdf", 1), pdfPageSizes = listOf(PageSize(600f, 800f)))

    /** A backup of "Kept" and "Binned", both renamed on this device afterwards; "Binned" is in Trash. */
    private inner class Renamed {
        val store = database()
        val kept = store.createNotebook("Kept backup")
        val binned = store.createNotebook("Binned backup")
        val bytes = save(store)
        init {
            store.renameNotebook(kept, "Kept local")
            store.renameNotebook(binned, "Binned local")
            store.trash(binned)
        }
    }

    @Test fun previewGroupsByIdWithBothTitles() {
        val src = database()
        val new = src.createNotebook("Gone")
        val trashedThen = src.createNotebook("Was binned")
        val kept = src.createNotebook("Kept")
        val binned = src.createNotebook("Binned")
        src.trash(trashedThen)
        val bytes = save(src)
        src.deleteNotebook(new)
        src.deleteNotebook(trashedThen)
        src.renameNotebook(kept, "Kept today")
        src.trash(binned)
        val items = src.plan(bytes).use { it.items }.map { it.copy(backupEditedAt = 0, localEditedAt = null) }
            .associateBy { it.id }
        assertEquals(RestoreItem(new, "Gone", RestoreState.New), items[new])
        assertEquals(RestoreItem(trashedThen, "Was binned", RestoreState.New, trashedInBackup = true), items[trashedThen])
        assertEquals(RestoreItem(kept, "Kept", RestoreState.InLibrary, localTitle = "Kept today"), items[kept])
        assertEquals(RestoreItem(binned, "Binned", RestoreState.InTrash, localTitle = "Binned"), items[binned])
    }

    @Test fun previewDatesBothCopiesByWhenTheyWereEdited() {
        val store = database()
        val same = store.createNotebook("Same")
        val starred = store.createNotebook("Starred")
        val renamed = store.createNotebook("Renamed")
        now = 2
        store.setFavorite(starred, true)
        now = 3
        val bytes = save(store)
        fun items() = store.plan(bytes).use { it.items }.associateBy { it.id }
        // Unchanged copies compare equal, also when the library list shows an older date.
        for (item in items().values) assertEquals(item.backupEditedAt, item.localEditedAt, item.title)
        assertEquals(2, items().getValue(starred).backupEditedAt)
        now = 9
        store.renameNotebook(renamed, "Later")
        val after = items()
        assertEquals(1L to 9L, after.getValue(renamed).let { it.backupEditedAt to it.localEditedAt })
        assertEquals(1, after.getValue(same).localEditedAt)
        store.deleteNotebook(same)
        assertNull(items().getValue(same).localEditedAt)
    }

    @Test fun previewRejectsAnInkEditWithUnchangedListing() {
        val store = database()
        val id = store.createNotebook("Same title and date")
        val page = store.load(id).state.pages.single().id
        val before = store.summary(id)
        val bytes = save(store)
        val points = StrokePoints.Builder().apply {
            add(1f, 2f, .5f, timeMs = 0)
            add(3f, 4f, .5f, timeMs = 10)
        }.build()
        val freshStroke = Stroke("new-local-ink", BrushSpec("pen", -1, 2f), points, now)

        store.plan(bytes).use { plan ->
            assertEquals(RestoreState.InLibrary, plan.items.single().state)
            store.append(id, listOf(Operation.AddStroke(page, freshStroke)))
            val current = store.load(id).state
            store.updateListing(current.meta, current.pages.size)
            assertEquals(before, store.summary(id))
            assertEquals(listOf(freshStroke.id), current.strokes(page).map { it.id })

            val failure = assertFailsWith<FormatException> {
                plan.applyFiles(store, mapOf(id to RestoreChoice.Replace), false) { fail("Unexpected PDF") }
            }
            assertTrue(failure.message.orEmpty().contains("library changed since this preview"))
        }
        store.plan(bytes).use { plan ->
            assertEquals(0, plan.applyFiles(store, emptyMap(), false) { fail("Unexpected PDF") }.restored)
        }
        assertEquals(listOf(freshStroke.id), store.load(id).state.strokes(page).map { it.id })
    }

    @Test fun noChoiceAndSkipChangeNothing() {
        val r = Renamed()
        val before = r.store.summary(r.kept) to r.store.summary(r.binned)
        for (choices in listOf(emptyMap(), mapOf(r.kept to RestoreChoice.Skip, r.binned to RestoreChoice.Skip))) {
            val result = r.store.restore(r.bytes, choices)
            assertEquals(0 to 0, result.restored to result.moved)
            assertEquals(before, r.store.summary(r.kept) to r.store.summary(r.binned))
            assertEquals(setOf(r.binned), r.store.trashIds())
        }
    }

    @Test fun restoreFromTrashMovesThisDevicesCopyBack() {
        val r = Renamed()
        val result = r.store.plan(r.bytes).use {
            it.apply(r.store, mapOf(r.binned to RestoreChoice.MoveFromTrash), false) { _, _ -> fail() }
        }
        assertEquals(0 to 1, result.restored to result.moved)
        assertTrue(r.store.trashed().isEmpty())
        assertEquals("Binned local", r.store.title(r.binned))
        assertEquals("Kept local", r.store.title(r.kept))
        assertEquals(setOf(r.kept, r.binned), r.store.notebooks().map { it.id }.toSet())
    }

    @Test fun replacingTheTrashCopyKeepsItInTrashAndRestartsRetention() {
        val r = Renamed()
        // Long past retention: without a new date the next library refresh would delete the restored copy.
        now += 400 * DAY
        val result = r.store.restore(r.bytes, mapOf(r.binned to RestoreChoice.Replace))
        assertEquals(1 to 0, result.restored to result.moved)
        assertEquals("Binned backup", r.store.title(r.binned))
        assertEquals("Kept local", r.store.title(r.kept))
        assertEquals(setOf(r.binned), r.store.trashIds())
        assertTrue(r.store.purgeTrash().isEmpty())
        now += 30 * DAY
        assertEquals(listOf(r.binned), r.store.purgeTrash())
    }

    @Test fun replacingALibraryNotebookNeverMovesItToTrash() {
        val store = database()
        val id = store.createNotebook("Backup")
        store.trash(id)
        val bytes = save(store)
        store.untrash(id)
        store.renameNotebook(id, "Local")
        store.restore(bytes, mapOf(id to RestoreChoice.Replace))
        assertEquals("Backup", store.title(id))
        assertTrue(store.trashed().isEmpty())
    }

    @Test fun absentNotebooksComeBackWithTheirIdsWhereTheyWere() {
        val store = database()
        val active = store.createNotebook("Active")
        val binned = store.createNotebook("Binned")
        store.trash(binned)
        val bytes = save(store)
        store.deleteNotebook(active)
        store.deleteNotebook(binned)
        assertEquals(2, store.restore(bytes).restored)
        assertEquals(listOf(active), store.notebooks().map { it.id })
        assertEquals(setOf(binned), store.trashIds())
    }

    @Test fun choicesThatDoNotFitThePreviewAreRefused() {
        val r = Renamed()
        for (bad in listOf(
            mapOf(r.kept to RestoreChoice.MoveFromTrash),
            mapOf("unknown" to RestoreChoice.Replace),
        )) assertFailsWith<FormatException> { r.store.restore(r.bytes, bad) }
        assertEquals("Kept local", r.store.title(r.kept))
        assertEquals(setOf(r.binned), r.store.trashIds())
    }

    @Test fun aPreviewIsStaleOnceTrashStateChanges() {
        for (change in listOf<Renamed.() -> Unit>(
            { store.untrash(binned) },
            { store.trash(kept) },
            { store.deleteNotebook(binned) },
        )) {
            val r = Renamed()
            r.store.plan(r.bytes).use { plan ->
                r.change()
                val trash = r.store.trashIds()
                assertFailsWith<FormatException> {
                    plan.apply(r.store, mapOf(r.kept to RestoreChoice.Replace), false) { _, _ -> fail() }
                }
                assertFailsWith<FormatException> { plan.applyFiles(r.store, emptyMap(), false) { fail() } }
                assertEquals(trash, r.store.trashIds())
            }
            assertEquals("Kept local", r.store.title(r.kept))
        }
    }

    @Test fun aFailureJustBeforeCommitUndoesEveryChoice() {
        val r = Renamed()
        val other = r.store.createNotebook("Also binned")
        val bytes = save(r.store)
        r.store.trash(other)
        r.store.renameNotebook(other, "Also binned local")
        val gone = r.store.createNotebook("Gone")
        val withGone = save(r.store)
        r.store.deleteNotebook(gone)
        for (backup in listOf(bytes, withGone)) {
            val trash = r.store.trashIds()
            r.store.plan(backup).use { plan ->
                assertFailsWith<IOException> {
                    plan.apply(r.store, mapOf(r.binned to RestoreChoice.Replace, other to RestoreChoice.MoveFromTrash,
                        r.kept to RestoreChoice.Replace), false, { throw IOException("No space left") }) { _, _ -> }
                }
            }
            assertEquals(trash, r.store.trashIds())
            assertEquals("Binned local", r.store.title(r.binned))
            assertEquals("Kept local", r.store.title(r.kept))
            assertNull(r.store.summary(gone))
        }
    }

    @Test fun pdfChoicesSurviveAFailedOrInterruptedWrite() {
        val dir = kotlin.io.path.createTempDirectory().toFile()
        try {
            val store = database()
            val replaced = store.pdfBook("Replaced")
            val moved = store.pdfBook("Moved")
            val added = store.pdfBook("Added")
            val bytes = save(store)
            store.deleteNotebook(added)
            store.trash(replaced)
            store.trash(moved)
            fun file(id: String) = File(dir, "$id.pdf")
            file(replaced).writeText("local replaced")
            file(moved).writeText("local moved")
            val choices = mapOf(replaced to RestoreChoice.Replace, moved to RestoreChoice.MoveFromTrash)
            fun assertUntouched() {
                assertEquals("local replaced", file(replaced).readText())
                assertEquals("local moved", file(moved).readText())
                assertFalse(file(added).exists())
                assertNull(store.summary(added))
                assertEquals(setOf(replaced, moved), store.trashIds())
                assertEquals(setOf("$replaced.pdf", "$moved.pdf"), dir.list()!!.toSet())
            }

            // Failed: the destination of the new notebook is taken by something else.
            val occupied = File(dir, "occupied").apply { mkdirs() }
            store.plan(bytes).use { plan ->
                assertFailsWith<IOException> {
                    plan.applyFiles(store, choices, false) { if (it == added) occupied else file(it) }
                }
            }
            occupied.delete()
            assertUntouched()

            // Interrupted: the process dies after the new files are in place but before the commit.
            val swaps = listOf(replaced to true, added to false).associate { (id, existed) ->
                id to PdfSwap.prepare(id, file(id), existed, "%PDF-Backup".toByteArray())
            }
            journal(store, swaps.values.toList(), false)
            store.plan(bytes).use { plan ->
                assertFailsWith<IOException> {
                    plan.apply(store, choices, false, { throw IOException("killed") }) { id, b -> swaps.getValue(id).install(b) }
                }
            }
            recoverRestore(store) { file(it) }
            assertUntouched()

            // And the same choices then succeed.
            store.plan(bytes).use { it.applyFiles(store, choices, false) { id -> file(id) } }
            assertEquals("%PDF-Backup", file(replaced).readText())
            assertEquals("%PDF-Backup", file(added).readText())
            assertEquals("local moved", file(moved).readText())
            assertEquals(setOf(replaced), store.trashIds())
            assertEquals(setOf(moved, added), store.notebooks().map { it.id }.toSet())
            assertEquals(3, dir.list()!!.size)
        } finally { dir.deleteRecursively() }
    }

    @Test fun movingFromTrashAloneAddsNoFolders() {
        val store = database()
        val folder = store.createFolder("School")
        val id = store.createNotebook("In folder", folderId = folder.id)
        val bytes = save(store)
        store.deleteFolder(folder.id)
        store.trash(id)
        store.restore(bytes, mapOf(id to RestoreChoice.MoveFromTrash))
        assertTrue(store.folders().isEmpty())
        assertNull(store.summary(id)?.folderId)
    }

    @Test fun backupsFromBeforeTrashOfferTheSameChoices() {
        for (name in listOf("android-made-backup.zip", "desktop-made-backup.zip")) {
            val bytes = javaClass.classLoader.getResourceAsStream("crossplatform/$name")!!.use { it.readBytes() }
            val store = database()
            assertTrue(store.restore(bytes).restored > 0)
            val id = store.notebooks().first().id
            val title = store.title(id)
            store.renameNotebook(id, "Local")
            store.trash(id)
            val item = store.plan(bytes).use { plan -> plan.items.single { it.id == id } }
            assertEquals(RestoreState.InTrash, item.state, name)
            assertFalse(item.trashedInBackup)
            assertEquals(0, store.restore(bytes).restored)
            assertEquals("Local", store.title(id))
            store.restore(bytes, mapOf(id to RestoreChoice.Replace))
            assertEquals(title, store.title(id))
            assertEquals(setOf(id), store.trashIds())
            store.restore(bytes, mapOf(id to RestoreChoice.MoveFromTrash))
            assertTrue(store.trashed().isEmpty())
        }
    }
}
