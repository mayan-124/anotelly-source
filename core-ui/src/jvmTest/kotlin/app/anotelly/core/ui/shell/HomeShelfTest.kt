package app.anotelly.core.ui.shell

import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import app.anotelly.core.model.*
import app.anotelly.core.model.oplog.Operation
import app.anotelly.core.storage.JvmStore
import app.anotelly.core.storage.LibraryFilter
import app.anotelly.core.storage.NoteStore
import app.anotelly.core.ui.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The library as a home screen (docs/features/home-shelf.md). */
class HomeShelfTest {
    private var now = 1_790_000_000_000L

    private suspend fun TestScope.home(store: NoteStore = JvmStore.open(null) { now }): AppState {
        val app = AppState(store, StandardTestDispatcher(testScheduler), this, { now }, pointerName = "Mouse", pointerDrawsDefault = true)
        app.settings.load(); app.settings.updateFloatingBar(false)
        app.settings.markDeskTipsSeen()
        app.library.refresh()
        advanceUntilIdle()
        return app
    }

    private fun TestScope.show(app: AppState, w: Int = 1000, h: Int = 800, body: PanelWindow.() -> Unit) {
        val size = androidx.compose.runtime.mutableStateOf(IntSize(w, h))
        val scene = ImageComposeScene(w, h, Density(1f), Dispatchers.Unconfined) { AnotellyTheme(dark = false) { LibraryScreen(app, PlatformActions()) } }
        try { val p = PanelWindow(scene, w, h, this, size); p.settle(); p.body() } finally { scene.close() }
    }

    private fun PanelWindow.press(label: String) {
        val n = nodes().last { it.config.contains(SemanticsActions.OnClick) && (name(it) == label || (listOf(it) + it.children).any { k -> k.config.getOrNull(SemanticsProperties.Text)?.any { t -> t.text == label } == true }) }
        assertTrue(n.config[SemanticsActions.OnClick].action!!.invoke()); settle()
    }

    private fun PanelWindow.hold(label: String) { assertTrue(named(label).last { it.config.contains(SemanticsActions.OnLongClick) }.config[SemanticsActions.OnLongClick].action!!.invoke()); settle() }

    @Test
    fun booksAreDraggedToFoldersAndEveryChangeCanBeTakenBack() = runTest {
        val app = home(); val school = app.store.createFolder("School"); val a = app.store.createNotebook("Maths"); val b = app.store.createNotebook("Physics"); app.library.refresh(); advanceUntilIdle()
        fun folder(id: String) = app.store.summary(id)!!.folderId
        show(app) {
            val book = whole(named("Open Maths").first()); val target = whole(nodes().first { n -> name(n) == "School" }); assertTrue(target.left < book.left)
            dragMouse(book.center, target.center); settle(); assertEquals(school.id, folder(a)); assertNull(folder(b)); assertNull(app.shelf.drag); assertNull(app.editor, "a drag opens nothing"); assertTrue("Maths" in app.message!! && "School" in app.message!!)
            app.note!!.run!!(); settle(); assertNull(folder(a), "Undo puts it back")
            dragMouse(book.center, book.center + androidx.compose.ui.geometry.Offset(60f, 120f)); settle(); assertNull(folder(a), "dropped beside every folder nothing happens")
            // All selected ones go along.
            app.shelf.select(listOf(a, b)); settle(); dragMouse(whole(named("Select Maths").first()).center, whole(nodes().first { n -> name(n) == "School" }).center); settle(); assertEquals(listOf(school.id, school.id), listOf(folder(a), folder(b))); assertFalse(app.shelf.selecting); assertTrue("2 notebooks" in app.message!!)
        }
        val lib = app.library
        lib.rename(a, "Algebra"); advanceUntilIdle(); assertEquals("Algebra", app.store.summary(a)!!.title); app.note!!.run!!(); advanceUntilIdle(); assertEquals("Maths", app.store.summary(a)!!.title)
        lib.setTags(a, listOf("exam")); advanceUntilIdle(); lib.tagAll(listOf(a, b), listOf("exam", "june")); advanceUntilIdle(); assertEquals(listOf("exam", "june"), app.store.summary(b)!!.tags); app.note!!.run!!(); advanceUntilIdle(); assertEquals(listOf("exam"), app.store.summary(a)!!.tags); assertEquals(emptyList(), app.store.summary(b)!!.tags)
        lib.favouriteAll(listOf(a, b), true); advanceUntilIdle(); app.note!!.run!!(); advanceUntilIdle(); assertFalse(app.store.summary(a)!!.favorite || app.store.summary(b)!!.favorite)
        app.message = null; lib.moveAll(listOf(a, b), school.id); advanceUntilIdle(); assertNull(app.message, "nothing changed, nothing is said")
        coroutineContext.cancelChildren()
    }

    @Test
    fun aQuickNoteOpensAtOnceInTheOpenFolderOnTheDefaultPaper() = runTest {
        val app = home()
        val folder = app.store.createFolder("School")
        app.settings.updateDefaultTemplate(Template.Dotted)
        app.library.selectFilter(LibraryFilter.InFolder(folder.id)); advanceUntilIdle()
        show(app) { press("Quick note") }
        val e = assertNotNull(app.editor)
        assertTrue(e.title.startsWith("Quick note, "), e.title)
        assertEquals(Template.Dotted, e.pages.single().template)
        assertEquals(folder.id, app.store.summary(e.notebookId)!!.folderId)
        // Again from inside a notebook (Ctrl+Shift+N, the launcher shortcut): that one is saved and closed first.
        app.quickNote(); advanceUntilIdle()
        assertFalse(app.editor!!.notebookId == e.notebookId)
        assertEquals(2, app.store.notebooks().size)
        coroutineContext.cancelChildren()
    }

    @Test
    fun deletingAsksNothingAndUndoBringsItBack() = runTest {
        val app = home()
        val a = app.store.createNotebook("Alpha"); app.store.createNotebook("Beta")
        app.library.refresh(); advanceUntilIdle()
        app.library.trashAll(listOf(a)); advanceUntilIdle()
        assertEquals(listOf("Beta"), app.library.notebooks.map { it.title })
        val note = assertNotNull(app.note)
        assertEquals("\"Alpha\" moved to Trash." to "Undo", note.text to note.action)
        note.run!!(); advanceUntilIdle()
        assertEquals(setOf("Alpha", "Beta"), app.library.notebooks.map { it.title }.toSet())
        assertTrue(app.store.trashed().isEmpty())
        app.message = "Something else"
        assertNull(app.note!!.action, "a plain message has no left-over Undo")
        coroutineContext.cancelChildren()
    }

    @Test
    fun severalNotebooksAreSelectedMovedTaggedAndStarred() = runTest {
        val app = home()
        val ids = listOf("A", "B", "C").map { app.store.createNotebook(it) }
        val folder = app.store.createFolder("School")
        app.store.setTags(ids[0], listOf("old"))
        app.library.refresh(); advanceUntilIdle()
        show(app) {
            hold("Open B")
            assertTrue(app.shelf.selecting)
            assertEquals(setOf(ids[1]), app.shelf.selected)
            press("Select A")
            assertNull(app.editor, "a tap selects while selecting")
            assertTrue(text("2 selected"))
            press("Favourite")
            assertFalse(app.shelf.selecting)
            assertEquals(setOf("A", "B"), app.store.notebooks(LibraryFilter.Favorites).map { it.title }.toSet())
            press("Select")
            press("All"); assertEquals(3, app.shelf.selected.size)
            press("Move"); assertTrue(text("Move 3 notebooks")); press("School")
            assertEquals(3, app.store.notebooks(LibraryFilter.InFolder(folder.id)).size)
        }
        app.library.tagAll(ids, listOf("OLD", "new")); advanceUntilIdle()
        assertEquals(listOf("old", "new"), app.store.summary(ids[0])!!.tags, "a tag it already has is not added twice")
        assertEquals(listOf("OLD", "new"), app.store.summary(ids[1])!!.tags)
        coroutineContext.cancelChildren()
    }

    @Test
    fun aSelectedNotebookThatGoesAwayLeavesTheSelection() = runTest {
        val app = home()
        val ids = listOf("A", "B").map { app.store.createNotebook(it) }
        app.library.refresh(); advanceUntilIdle()
        show(app) {
            app.shelf.select(ids); settle()
            app.library.trashAll(listOf(ids[0])); settle()
            assertEquals(setOf(ids[1]), app.shelf.selected)
        }
        assertFalse(app.shelf.selecting, "leaving the library ends selecting")
        coroutineContext.cancelChildren()
    }

    @Test
    fun duplicatingCopiesTheFilesFirstAndAFailureLeavesNothing() = runTest {
        val app = home()
        val id = app.store.createNotebook("Maths")
        app.library.refresh(); advanceUntilIdle()
        val files = hashSetOf(id)
        app.copyNotebookFiles = { from, to -> check(from in files); files += to }
        app.onNotebookDeleted = { files -= it }
        app.library.duplicateAll(listOf(id)); advanceUntilIdle()
        assertEquals(setOf("Maths", "Maths (copy)"), app.library.notebooks.map { it.title }.toSet())
        assertEquals(app.library.notebooks.map { it.id }.toSet(), files.toSet())
        app.copyNotebookFiles = { _, to -> files += to; error("disk full") }
        app.library.duplicateAll(listOf(id)); advanceUntilIdle()
        assertEquals(2, app.library.notebooks.size)
        assertEquals(2, files.size, "the half-made copy's file is removed")
        assertEquals("1 of 1 notebook could not be changed.", app.message)
        coroutineContext.cancelChildren()
    }

    @Test
    fun theShelfStaysOnScreenAndInPlaceWhileItReloads() = runTest {
        val app = home()
        val ids = (1..40).map { app.store.createNotebook("Book $it") }
        app.library.refresh(); advanceUntilIdle()
        show(app, 700, 600) {
            fun scroller() = nodes().first { it.config.contains(SemanticsActions.ScrollBy) && it.config.getOrNull(SemanticsProperties.VerticalScrollAxisRange) != null }
            scroller().config[SemanticsActions.ScrollBy].action!!.invoke(0f, 1500f); settle()
            val seen = nodes().map { name(it) }.filter { it.startsWith("Open Book") }.toSet()
            assertTrue(seen.isNotEmpty())
            app.library.setFavorite(ids[0], true)
            frames(3) // the reload has started and not finished
            assertFalse(text("Loading notebooks"), "no flash of the loading message")
            settle()
            assertEquals(seen, nodes().map { name(it) }.filter { it.startsWith("Open Book") }.toSet(), "the same books are in view")
        }
        coroutineContext.cancelChildren()
    }

    @Test
    fun coversAndTheLookOfTheShelfAreRemembered() = runTest {
        val store = JvmStore.open(null) { now }
        val app = home(store)
        val id = store.createNotebook("Maths")
        app.library.refresh(); advanceUntilIdle()
        show(app) {
            press("More actions"); press("Cover…"); press("Label"); press("Rose"); press("Save")
            assertEquals(CoverLook(CoverStyle.Label, 0xBE5273), CoverLook.decode(store.summary(id)!!.cover))
            press("View"); press("List")
            press("Sort · Default"); press("Title")
            assertTrue(has("Sort · Title") && has("Open Maths"))
        }
        val again = home(store)
        show(again) {
            assertEquals(ShelfView.List, again.shelf.view)
            assertTrue(has("Sort · Title"))
            press("More actions"); press("Cover…"); press("Use the default cover"); press("Save")
            assertNull(store.summary(id)!!.cover)
        }
        coroutineContext.cancelChildren()
    }

    @Test
    fun keysWorkInTheLibraryButNotUnderADialog() = runTest {
        val app = home()
        app.store.createNotebook("A"); app.store.createNotebook("B")
        app.library.refresh(); advanceUntilIdle()
        assertFalse(app.shelf.key(ShelfKey.New), "nothing is on screen yet")
        show(app) {
            assertFalse(app.shelf.key(ShelfKey.Escape), "nothing to close: the key goes on")
            app.shelf.startSelecting(); settle()
            assertTrue(app.shelf.key(ShelfKey.SelectAll)); settle()
            assertEquals(2, app.shelf.selected.size)
            assertTrue(app.shelf.key(ShelfKey.Escape)); settle()
            assertFalse(app.shelf.selecting)
            app.shelf.startSelecting(); assertTrue(app.back(), "Back ends selecting"); assertFalse(app.shelf.selecting)
            assertFalse(app.back(), "then it leaves the app")
            assertTrue(app.shelf.key(ShelfKey.New)); settle()
            assertTrue(text("New notebook"))
            assertFalse(app.shelf.key(ShelfKey.SelectAll), "the dialog has the keys")
        }
        coroutineContext.cancelChildren()
    }

    @Test
    fun todayCountsDueCardsAndStartsTheFirstNotebook() = runTest {
        val app = home()
        val quiet = app.store.createNotebook("Quiet")
        val busy = app.store.createNotebook("Busy")
        val p = app.store.load(busy).state.pages[0].id
        app.store.append(busy, listOf("x", "y").map { Operation.PutCard(Flashcard(it, CardSide(p, 0f, 0f, 9f, 9f), CardSide(p, 0f, 9f, 9f, 9f), createdAt = 1)) })
        app.store.markOpened(quiet)
        app.library.refresh(); advanceUntilIdle()
        show(app) {
            assertTrue(text("2 cards due"))
            assertTrue(text("Quiet"), "Continue offers the last opened notebook")
            press("Ready to review"); press("Start")
        }
        val e = assertNotNull(app.editor)
        assertEquals(busy, e.notebookId)
        assertTrue(e.cardsOpen)
        assertEquals(setOf("x", "y"), e.pageReview!!.toSet(), "the review starts without another tap")
        coroutineContext.cancelChildren()
    }
}

class ActivityLogTest {
    @Test
    fun theStreakSurvivesAnEmptyTodayButNotAnEmptyYesterday() {
        var log = ActivityLog()
        for (d in listOf(10L, 11, 12)) log = log.add(d, edits = 1)
        assertEquals(3, log.streak(12)); assertEquals(3, log.streak(13)); assertEquals(0, log.streak(14))
        log = log.add(14, reviews = 2).add(15, focusMin = 25)
        assertEquals(2, log.streak(15)); assertEquals(3, log.best())
        assertEquals(listOf(false, true, true), log.window(15, 3).map { it.active })
        assertEquals(log, log.add(15), "nothing happened, nothing is written")
    }

    @Test
    fun theLogReadsBackSkipsDamageAndIsBounded() {
        var log = ActivityLog()
        for (d in 0L until 500L) log = log.add(d, edits = 3)
        assertEquals(ActivityLog.MAX_DAYS, log.days.size)
        assertEquals(499L, log.days.last().day)
        assertEquals(log, ActivityLog.decode(log.encode()))
        assertEquals(listOf(5L, 7L), ActivityLog.decode("7,1,0,0;rubbish;5,1,2,3;6,-1,0,0;8,x,0,0;9,1").days.map { it.day })
        assertEquals(0, ActivityLog.decode(null).days.size)
    }

    @Test
    fun daysAreConsecutiveAcrossAClockChange() {
        val noon = 1_774_785_600_000L // 29 March 2026, 12:00 UTC
        for (i in -200..200) assertEquals(localDay(noon) + i, localDay(noon + i * 86_400_000L), "day $i")
    }
}
