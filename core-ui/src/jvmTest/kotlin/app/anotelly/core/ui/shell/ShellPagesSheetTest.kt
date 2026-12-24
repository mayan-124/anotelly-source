package app.anotelly.core.ui.shell

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import app.anotelly.core.model.PageInfo
import app.anotelly.core.model.PageSize
import app.anotelly.core.model.PdfRef
import app.anotelly.core.model.Template
import app.anotelly.core.model.oplog.Operation
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The Pages sheet (docs/features/panels-in-shell.md, A). */
class ShellPagesSheetTest {
    @Test
    fun thePagesSheetHasTheGridAndEveryActionByName() = runTest {
        val r = panelRig()
        showPanels(r, 1200) {
            r.editor.pagesOpen = true; settle()
            assertNotNull(pane("Pages"))
            for (n in listOf("Page 1", "Page 2", "Page 3", "Select", "Insert page", "Add at end", "Paper: Blank", "Size", "Insert from…", "Close Pages")) assertTrue(has(n), "has $n")
            assertTrue(disabled("Insert from…"), "no other notebook yet")
            assertTrue(text("3 pages. Tap to go to one, or hold and drag to move it. Insert from… needs another notebook."))
            assertSheetPlaced("Pages", ShellLayout.of(1200f, false, 800f))
            click("Select")
            for (n in listOf("All", "None", "Duplicate", "To start", "To end", "Paper", "Size", "Delete", "Done")) assertTrue(has(n), "select mode has $n")
            assertTrue(disabled("Duplicate"), "nothing picked")
        }
        coroutineContext.cancelChildren()
    }

    @Test
    fun selectModeDuplicatesMovesAndDeletesWithAnInlineQuestion() = runTest {
        val r = panelRig()
        val first = r.page
        showPanels(r, 1200) {
            r.editor.pagesOpen = true; settle()
            click("Select"); click("Page 1"); click("Duplicate")
            assertEquals(4, r.editor.pages.size)
            r.editor.undo(); frames()
            click("To end")
            assertEquals(first, r.editor.pages.last().id)
            r.editor.undo(); frames()
            click("Delete")
            assertNotNull(pane("Delete pages"), "asked inside the sheet")
            click("Delete page 1")
            assertEquals(2, r.editor.pages.size)
            assertNull(pane("Delete pages"))
            r.editor.undo(); frames()
            assertEquals(3, r.editor.pages.size)
            click("All"); click("Delete"); click("Delete 2 pages")
            assertEquals(1, r.editor.pages.size, "a notebook keeps one page")
        }
        coroutineContext.cancelChildren()
    }

    @Test
    fun turningTheWindowKeepsSelectModeTheDeleteQuestionAndInsertPage() = runTest {
        val r = panelRig()
        showPanels(r, 800, 1280) {
            r.editor.pagesOpen = true; settle()
            click("Select"); click("Page 2"); click("Delete")
            for ((w, h) in listOf(1280 to 800, 800 to 1280)) {
                resize(w, h)
                assertSheetPlaced("Pages", ShellLayout.of(w.toFloat(), false, h.toFloat()))
                assertTrue(has("Done") && text("1 selected"), "select mode at ${w}x$h")
                assertNotNull(pane("Delete pages"), "the delete question at ${w}x$h")
            }
            click("Done"); click("Insert page"); click("At the end")
            for ((w, h) in listOf(1280 to 800, 800 to 1280)) {
                resize(w, h)
                assertNotNull(pane("Insert page"), "Insert page at ${w}x$h")
            }
            click("Insert", inPane = "Insert page")
            assertEquals(4, r.editor.pages.size)
        }
        coroutineContext.cancelChildren()
    }

    @Test
    fun insertPaperAndSizeAreSectionsAndEscClosesOneLayerAtATime() = runTest {
        val r = panelRig()
        showPanels(r, 1200) {
            r.editor.pagesOpen = true; settle()
            click("Insert page")
            assertNotNull(pane("Insert page"))
            click("At the end"); click("Grids"); click("Grid"); click("Insert", inPane = "Insert page")
            assertEquals(4, r.editor.pages.size)
            assertEquals(Template.Grid, r.editor.pages.last().template)
            click("Paper: Blank")
            click("Grids"); click("Dotted")
            assertEquals(Template.Dotted, r.editor.pages[r.editor.viewport.currentPage].template)
            click("Size")
            assertTrue(has("Apply size"))
            assertTrue(r.editor.closeTopLayer()); frames()
            assertFalse(has("Apply size"), "Esc closes the section")
            assertTrue(r.editor.pagesOpen, "and keeps the sheet")
            click("Select"); click("Page 1")
            assertTrue(r.editor.closeTopLayer()); frames()
            assertTrue(has("Select") && r.editor.pagesOpen, "Esc leaves select mode")
            assertTrue(r.editor.closeTopLayer()); frames()
            assertFalse(r.editor.pagesOpen)
        }
        coroutineContext.cancelChildren()
    }

    @Test
    fun pagesAreCopiedInFromAnotherNotebookWithoutADialog() = runTest {
        val r = panelRig()
        r.store.createNotebook("Physics", pageCount = 2, template = Template.Lined)
        advanceUntilIdle()
        showPanels(r, 1200) {
            r.editor.pagesOpen = true; settle()
            assertFalse(disabled("Insert from…"))
            click("Insert from…")
            click("Physics (2 pages)"); settle()
            click("Page 1 · 0 strokes")
            click("Insert 1 after page 1")
            assertEquals(4, r.editor.pages.size)
            assertEquals(Template.Lined, r.editor.pages[1].template)
        }
        coroutineContext.cancelChildren()
    }

    @Test
    fun repeatedInsertWhileCopyingPdfAddsThePageOnlyOnce() = runTest {
        val r = panelRig()
        val source = r.store.createNotebook(
            "Physics PDF", pdf = PdfRef("synthetic.pdf", 1), pdfPageSizes = listOf(PageSize(600f, 800f)),
        )
        val copyStarted = CountDownLatch(1)
        val finishCopy = CountDownLatch(1)
        val copyCount = AtomicInteger()
        r.app.capture.copyPdf = { from, to, indexes ->
            check(from == source && to == r.editor.notebookId && indexes == listOf(0))
            val insertion = copyCount.getAndIncrement()
            copyStarted.countDown()
            check(finishCopy.await(5, TimeUnit.SECONDS)) { "The test did not release the fake PDF copier" }
            insertion
        }
        showPanels(r, 1200) {
            r.editor.pagesOpen = true; settle()
            click("Insert from…")
            click("Physics PDF (1 page)"); settle()
            val pdfPage = nodes().map { name(it) }.first { it.endsWith("PDF page, including background") }
            click(pdfPage)
            val insert = "Insert 1 after page 1"
            val appJob = checkNotNull(r.app.appScope.coroutineContext[Job])
            val existingJobs = appJob.children.toSet()
            val copyJobs = try {
                click(insert)
                testScheduler.runCurrent()
                assertTrue(copyStarted.await(3, TimeUnit.SECONDS), "The first copy must still be in flight")
                assertEquals(3, r.editor.pages.size, "The copy cannot insert its page until released")
                if (has(insert) && !disabled(insert)) click(insert)
                testScheduler.runCurrent()
                appJob.children.filter { it !in existingJobs }.toList()
            } finally {
                finishCopy.countDown()
            }
            awaitPdfCopyJobs(copyJobs)
            assertEquals(1, copyCount.get(), "Repeating Insert while it is in flight must not copy the PDF twice")
            assertEquals(listOf(null, 0, null, null), r.editor.pages.map { it.pdfPageIndex })
        }
        coroutineContext.cancelChildren()
    }

    @Test
    fun reopeningPagesDuringPdfCopyDoesNotQueueOrDismissTheNewPicker() = runTest {
        val r = panelRig()
        val source = r.store.createNotebook(
            "Physics PDF", pdf = PdfRef("synthetic.pdf", 1), pdfPageSizes = listOf(PageSize(600f, 800f)),
        )
        val firstCopyStarted = CountDownLatch(1)
        val finishFirstCopy = CountDownLatch(1)
        val copyCount = AtomicInteger()
        r.app.capture.copyPdf = { from, to, indexes ->
            check(from == source && to == r.editor.notebookId && indexes == listOf(0))
            val insertion = copyCount.getAndIncrement()
            if (insertion == 0) {
                firstCopyStarted.countDown()
                check(finishFirstCopy.await(5, TimeUnit.SECONDS)) { "The test did not release the first copy" }
            }
            insertion
        }

        val picker = "Insert pages from another notebook"
        showPanels(r, 1200) {
            fun pickPdf() {
                click("Insert from…")
                click("Physics PDF (1 page)"); pass(1)
                click(nodes().map { name(it) }.first { it.endsWith("PDF page, including background") })
            }
            fun insertLabel() = nodes().map { name(it) }.first { it.startsWith("Insert 1 after page ") }
            val appJob = checkNotNull(r.app.appScope.coroutineContext[Job])
            r.editor.pagesOpen = true; settle()
            pickPdf()
            val existingJobs = appJob.children.toSet()
            val firstJobs = try {
                click(insertLabel())
                testScheduler.runCurrent()
                assertTrue(firstCopyStarted.await(3, TimeUnit.SECONDS), "The first copy must be in flight")
                click("Close Pages")
                assertNull(pane("Pages"), "Close the entire sheet, not just its sub-section")
                r.editor.pagesOpen = true; pass(1)
                pickPdf()
                assertTrue(disabled(insertLabel()), "Reopening the sheet must not allow a second pending copy")
                appJob.children.filter { it !in existingJobs }.toList()
            } finally {
                finishFirstCopy.countDown()
            }
            awaitPdfCopyJobs(firstJobs); frames()
            assertEquals(1, copyCount.get())
            assertEquals(listOf(null, 0, null, null), r.editor.pages.map { it.pdfPageIndex })
            assertNotNull(pane(picker), "Old completion must not dismiss the reopened picker")
            assertFalse(disabled(insertLabel()), "A later intentional insert must be available")

            val beforeSecond = appJob.children.toSet()
            click(insertLabel())
            testScheduler.runCurrent()
            awaitPdfCopyJobs(appJob.children.filter { it !in beforeSecond }.toList()); frames()
            assertEquals(2, copyCount.get())
            assertEquals(listOf(0, 1), r.editor.pages.mapNotNull { it.pdfPageIndex }.sorted())
            assertNull(pane(picker), "Only this currently open picker closes on its own successful insert")
        }
        coroutineContext.cancelChildren()
    }

    @Test
    fun pendingPdfInsertFollowsItsOriginalAnchorAfterPageReorder() = runTest {
        val r = panelRig()
        val original = r.editor.pages.map { it.id }
        val anchor = original.first()
        val source = r.store.createNotebook(
            "Physics PDF", pdf = PdfRef("synthetic.pdf", 1), pdfPageSizes = listOf(PageSize(600f, 800f)),
        )
        val copyStarted = CountDownLatch(1)
        val finishCopy = CountDownLatch(1)
        r.app.capture.copyPdf = { from, to, indexes ->
            check(from == source && to == r.editor.notebookId && indexes == listOf(0))
            copyStarted.countDown()
            check(finishCopy.await(5, TimeUnit.SECONDS)) { "The test did not release the fake PDF copier" }
            0
        }
        showPanels(r, 1200) {
            r.editor.pagesOpen = true; settle()
            click("Insert from…")
            click("Physics PDF (1 page)"); settle()
            click(nodes().map { name(it) }.first { it.endsWith("PDF page, including background") })
            val appJob = checkNotNull(r.app.appScope.coroutineContext[Job])
            val existingJobs = appJob.children.toSet()
            val copyJobs = try {
                click("Insert 1 after page 1")
                testScheduler.runCurrent()
                assertTrue(copyStarted.await(3, TimeUnit.SECONDS), "Copying must be held before reordering")
                click("Close Insert pages from another notebook")
                click("Reorder"); click("Page 1"); click("To end")
                assertEquals(original.drop(1) + anchor, r.editor.pages.map { it.id })
                appJob.children.filter { it !in existingJobs }.toList()
            } finally {
                finishCopy.countDown()
            }
            awaitPdfCopyJobs(copyJobs); frames()
            assertEquals(original.size + 1, r.editor.pages.size)
            assertEquals(original.drop(1) + anchor, r.editor.pages.filter { it.pdfPageIndex == null }.map { it.id })
            val anchorIndex = r.editor.state.pageIndex(anchor)
            assertEquals(0, r.editor.pages.getOrNull(anchorIndex + 1)?.pdfPageIndex,
                "PDF Insert should follow the original page ID, not the numeric position at click time")
        }
        coroutineContext.cancelChildren()
    }

    @Test
    fun changingPaperAndItsDefaultIsOneUndoStep() = runTest {
        val r = panelRig()
        val page = r.page
        val previousDefault = r.editor.state.meta.defaultTemplate
        val previousPaper = r.editor.state.page(page)!!.template
        val steps = r.editor.undoCount
        showPanels(r, 1200) {
            r.editor.pagesOpen = true; settle()
            click("Paper: Blank")
            click("Also use for new pages"); click("Grids"); click("Grid")
            assertEquals(Template.Grid, r.editor.state.page(page)!!.template)
            assertEquals(Template.Grid, r.editor.state.meta.defaultTemplate)
            assertTrue(r.editor.undo())
            assertEquals(previousPaper, r.editor.state.page(page)!!.template, "One Undo should restore the visible paper too")
            assertEquals(previousDefault, r.editor.state.meta.defaultTemplate)
            assertEquals(steps, r.editor.undoCount)
            assertTrue(r.editor.redo()); frames()
            assertEquals(Template.Grid, r.editor.state.page(page)!!.template)
            assertEquals(Template.Grid, r.editor.state.meta.defaultTemplate)
            click("Paper: Grid")
            click("Also use for new pages"); click("Grids"); click("Grid")
            assertEquals(steps + 1, r.editor.undoCount, "Reapplying unchanged paper and default should not add a step")
        }
        coroutineContext.cancelChildren()
    }

    @Test
    fun changingSizeAndItsDefaultIsOneUndoStepAndKeepsPdfSize() = runTest {
        val r = panelRig()
        val page = r.page
        val pdf = PageInfo("synthetic-pdf", Template.Blank, 400f, 600f, pdfPageIndex = 0)
        r.editor.performWithoutUndo(listOf(Operation.AddPage(pdf, 1)))
        fun pageSize() = r.editor.state.page(page)!!.let { PageSize(it.width, it.height) }
        val before = pageSize()
        val previousDefault = r.editor.state.meta.pageSize
        val landscape = PageSize(before.height, before.width)
        val steps = r.editor.undoCount
        showPanels(r, 1200) {
            r.editor.pagesOpen = true; settle()
            click("Select"); click("Page 1"); click("Page 2"); click("Size")
            val label = nodes().first { it.config.getOrNull(SemanticsProperties.Text)?.any { t -> t.text == "Landscape" } == true }
            val chip = generateSequence(label) { it.parent }.first { it.config.contains(SemanticsActions.OnClick) }
            assertTrue(chip.config[SemanticsActions.OnClick].action!!.invoke()); frames()
            click("Also use for new pages"); click("Apply size")
            assertEquals(landscape, pageSize())
            assertEquals(landscape, r.editor.state.meta.pageSize)
            assertEquals(pdf, r.editor.state.page(pdf.id))
            assertTrue(r.editor.undo())
            assertEquals(before, pageSize(), "One Undo should restore the visible page size too")
            assertEquals(previousDefault, r.editor.state.meta.pageSize)
            assertEquals(pdf, r.editor.state.page(pdf.id))
            assertEquals(steps, r.editor.undoCount)
            assertTrue(r.editor.redo())
            assertEquals(landscape, pageSize())
            assertEquals(landscape, r.editor.state.meta.pageSize)
            assertEquals(pdf, r.editor.state.page(pdf.id))
        }
        coroutineContext.cancelChildren()
    }

    private fun TestScope.awaitPdfCopyJobs(jobs: List<Job>) {
        // The copier uses Dispatchers.Default; don't advance virtual time to the progress overlay.
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(15)
        while (jobs.any { !it.isCompleted } && System.nanoTime() < deadline) {
            testScheduler.runCurrent()
            Thread.sleep(2)
        }
        testScheduler.runCurrent()
        assertTrue(jobs.all { it.isCompleted }, "The scheduled copies should finish")
    }

    @Test
    fun theSheetHasFingerTargetsAndSitsOnTheLeftForTheLeftHanded() = runTest {
        for ((w, h) in listOf(1200 to 800, 600 to 900)) {
            val r = panelRig(pointer = "Finger", leftHanded = true)
            showPanels(r, w, h) {
                r.editor.pagesOpen = true; settle()
                assertTargets("Pages", 44)
                assertSheetPlaced("Pages", ShellLayout.of(w.toFloat(), true, h.toFloat()))
            }
            coroutineContext.cancelChildren()
        }
    }

    @Test
    fun openingAPenSheetClosesThePagesSheet() = runTest {
        val r = panelRig()
        showPanels(r, 1200) {
            r.editor.pagesOpen = true; settle()
            r.shell.openSheet(ShellSheetPage.AllPens); frames()
            assertFalse(r.editor.pagesOpen)
            assertNull(pane("Pages")); assertNotNull(pane("All pens"))
            r.editor.pagesOpen = true; frames()
            assertNull(r.shell.sheet)
            assertNotNull(pane("Pages"))
        }
        coroutineContext.cancelChildren()
    }
}
