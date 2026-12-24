package app.anotelly.core.ui.shell

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import app.anotelly.core.model.ElementKind
import app.anotelly.core.model.PageElement
import app.anotelly.core.model.ShapeType
import app.anotelly.core.model.oplog.Operation
import app.anotelly.core.ui.*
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

/** UI-D3a: the Desk's More menu, selection bar, Pages drawer, Share card and action search (docs/features/desk-shell.md 13). */
class DeskSheetsTest {
    private suspend fun TestScope.desk(pointer: String = "Mouse"): PanelRig {
        val r = panelRig(pointer)
        r.app.settings.markDeskTipsSeen()
        advanceUntilIdle()
        return r
    }

    @Test
    fun moreHasTheFourGroupsAndTheStudyPlaces() = runTest {
        val r = desk()
        for (width in listOf(1360, 600)) showPanels(r, width, 900) {
            r.shell.moreOpen = true; settle()
            assertNotNull(pane("More"))
            for (n in listOf("Page", "Study", "View", "App")) assertTrue(text(n), "$width: group $n")
            for (n in listOf("Search actions", "Add page", "Go to page", "Page setup", "Bookmark this page", "Bookmarks", "Flashcards", "Recall", "Study timer", "Focus mode", "History", "Settings", "Left", "Right", "Top", "Bottom")) {
                assertTrue(has(n), "$width: More has $n")
            }
            click("Recall")
            assertTrue(r.editor.recallOpen)
            assertFalse(r.shell.moreOpen)
            r.editor.recallOpen = false; settle()
        }
        coroutineContext.cancelChildren()
    }

    private fun PanelRig.pickShape() {
        val box = PageElement("box", ElementKind.Shape.id, 80f, 120f, 160f, 90f, color = -16777216, shape = ShapeType.Rectangle.id, strokeW = 2f)
        editor.perform(listOf(Operation.PutElement(page, box)))
        editor.tools.tool = Tool.Lasso
        editor.selectAll(page)
    }

    @Test
    fun theSelectionBarShowsFiveActionsAndKeepsTheRestUnderMore() = runTest {
        val r = desk()
        showPanels(r, 1360, 900) {
            r.pickShape(); settle()
            assertNotNull(pane("Selection actions"))
            for (n in listOf("Copy", "Recolour selection", "Delete selection", "Transform", "More actions")) assertTrue(has(n), "bar has $n")
            for (n in listOf("Duplicate", "Page")) assertFalse(has(n), "$n is not on the bar")
            click("Transform")
            for (n in listOf("Flip left to right", "Flip top to bottom", "Turn left", "Turn right", "Move to page…")) assertTrue(has(n), "Transform has $n")
            click("Move to page…")
            assertNotNull(pane("Move to page"))
            click("More actions")
            for (n in listOf("Copy to page", "Duplicate", "Cut", "Change shape to", "Line and fill", "Fill", "Select all")) assertTrue(has(n), "More has $n")
        }
        coroutineContext.cancelChildren()
    }

    @Test
    fun thePagesDrawerSpansThePageAndReordersDeletesAndAdds() = runTest {
        val r = desk()
        val first = r.page
        showPanels(r, 1360, 900) {
            r.editor.pagesOpen = true; settle()
            val drawer = paneBounds("Pages")
            assertTrue(drawer.width > 1000f && drawer.bottom > 700f, "$drawer")
            for (n in listOf("Page 1", "Page 2", "Page 3", "Select", "Reorder", "Insert page", "Size", "Bookmarks", "Insert from…", "Add at end", "Close Pages")) assertTrue(has(n), "has $n")
            assertTrue(named("Paper: Blank").isNotEmpty())
            r.editor.addBookmark(r.editor.pages[1].id, "Exam"); frames()
            // The bookmark tabs' column does not narrow the drawer.
            assertEquals(1360f, paneBounds("Pages").right)
            click("Add at end")
            assertEquals(4, r.editor.pages.size)
            r.editor.undo(); frames()

            click("Reorder"); click("Page 1"); click("To end")
            assertEquals(first, r.editor.pages.last().id)
            assertFalse(has("Delete"), "Reorder offers only the moves")
            r.editor.undo(); frames()
            click("Done")

            click("Select"); click("Page 2"); click("Delete"); click("Delete page 2")
            assertEquals(2, r.editor.pages.size)
            r.editor.undo(); frames()
            assertEquals(3, r.editor.pages.size)
            click("Done")

            click("Bookmarks")
            assertFalse(r.editor.pagesOpen)
            assertEquals(PdfTab.Outline, r.editor.pdfPanel)
        }
        coroutineContext.cancelChildren()
    }

    @Test
    fun shareExportsThePickedFormat() = runTest {
        val r = desk()
        showPanels(r, 1360, 900) {
            r.shell.exportOpen = true; settle()
            assertNotNull(pane("Share"))
            for (f in ExportFormat.entries) assertTrue(has(f.label), f.label)
            click(ExportFormat.Png.label)
            assertNull(r.exported, "picking a format does not export yet")
            click("Export PNG")
            assertEquals(ExportFormat.Png, r.exported)
            assertFalse(r.shell.exportOpen)
        }
        coroutineContext.cancelChildren()
    }

    @Test
    fun actionSearchRunsAnAction() = runTest {
        val r = desk()
        showPanels(r, 820, 560) {
            r.shell.searchOpen = true; frames()
            assertNotNull(pane("Search actions"))
            val hint = nodes().first { n -> n.config.getOrNull(SemanticsProperties.Text)?.any { it.text == "Esc to close" } == true }
            assertTrue(hint.boundsInRoot.height > 8f && hint.boundsInRoot.bottom <= 560f, "the key names are in view: ${hint.boundsInRoot}")
            assertTrue(paneBounds("Search actions").bottom <= 560f, "${paneBounds("Search actions")}")
        }
        coroutineContext.cancelChildren()
    }
}
