package app.anotelly.core.ui.shell

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import app.anotelly.core.model.PdfPageText
import app.anotelly.core.model.OutlineItem
import app.anotelly.core.model.PageInfo
import app.anotelly.core.model.Template
import app.anotelly.core.model.oplog.Operation
import app.anotelly.core.ui.*
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Contents and bookmarks, Find and Select text (docs/features/panels-in-shell.md, C). */
class ShellDocumentTest {
    /** One line of synthetic PDF text, each character 6 wide and 10 tall at (10, 10). */
    private class Source(val outlines: List<OutlineItem>, private val text: String, val pages: Int) : PdfTextSource {
        override fun open() = object : PdfTextReader {
            override val pageCount = pages
            override fun pageText(index: Int) = PdfPageText(text, FloatArray(text.length * 4) { val i = it / 4; when (it % 4) { 0 -> 10f + i * 6; 1 -> 10f; 2 -> 16f + i * 6; else -> 20f } })
            override fun outline() = outlines
            override fun close() {}
        }
    }

    private fun PanelRig.pdf(outlines: List<OutlineItem> = emptyList(), text: String = "Hello brave world", sourcePages: Int = 1) {
        editor.performWithoutUndo(listOf(Operation.AddPage(PageInfo("pdf", Template.Blank, 600f, 800f, pdfPageIndex = 0), 0)))
        editor.pdfText = Source(outlines, text, sourcePages)
    }

    /** The outline is read on a background thread. */
    private fun PanelWindow.await(what: String, ready: PanelWindow.() -> Boolean) {
        val end = System.currentTimeMillis() + 10_000
        while (!ready()) { check(System.currentTimeMillis() < end) { "no $what" }; Thread.sleep(10); settle() }
    }

    @Test
    fun aPdfWithAnOutlineHasContentsWithTwoTabs() = runTest {
        val r = panelRig()
        r.pdf(listOf(OutlineItem("Chapter one", 0, 0)))
        showPanels(r, 1200) {
            r.editor.pdfPanel = PdfTab.Outline; frames()
            await("outline") { has("Chapter one") }
            assertNotNull(pane("Contents"))
            assertSheetPlaced("Contents", ShellLayout.of(1200f, false, 800f))
            for (n in listOf("Outline", "Bookmarks", "Close Contents")) assertTrue(has(n), "has $n")
            click("Bookmarks")
            assertEquals(PdfTab.Bookmarks, r.editor.pdfPanel)
            click("Bookmark this page")
            assertEquals(1, r.editor.bookmarkRows().size)
            click("Rename the bookmark on this page")
            assertNotNull(pane("Rename bookmark"), "renamed in place, not in a dialog")
            assertTrue(r.editor.closeTopLayer()); frames()
            assertNull(pane("Rename bookmark"))
            val name = r.editor.bookmarkRows().single().title
            click("Remove $name")
            assertEquals(0, r.editor.bookmarkRows().size)
            r.editor.undo(); frames()
            assertEquals(1, r.editor.bookmarkRows().size)
            assertTrue(r.editor.closeTopLayer()); frames()
            assertNull(r.editor.pdfPanel)
        }
        coroutineContext.cancelChildren()
    }

    @Test
    fun pdfContentsRetainsReadableNestedTitlesAndJumpsToThePage() = runTest {
        val titles = List(7) { n -> "Part $n: evidence, definitions, and calculation examples" }
        for ((window, font, step) in listOf(Triple(320, 1f, 8), Triple(1200, 1f, 16), Triple(1200, 1.3f, 8))) {
            val r = panelRig(pointer = if (window == 320) "Finger" else "Mouse")
            r.pdf(titles.mapIndexed { level, title -> OutlineItem(title, if (level == 6) 1 else 0, level) }, sourcePages = 2)
            val destination = PageInfo("outline-destination", Template.Blank, 600f, 1400f, pdfPageIndex = 1)
            r.editor.performWithoutUndo(listOf(Operation.AddPage(destination, 1)))
            showPanels(r, window, 900, sizesViewport = true, dark = window == 320, fontScale = font) {
                val vp = r.editor.viewport
                vp.scrollToPage(0)
                r.editor.pdfPanel = PdfTab.Outline
                await("synthetic PDF outline") { titles.all { has(it) } }
                val contentsBounds = paneBounds("Contents")
                assertEquals(if (window == 320) 320f else 360f, contentsBounds.width, 1f)
                val labels = titles.map { title ->
                    val row = named(title).last()
                    val hit = row.boundsInRoot
                    assertTrue(hit.height >= 48f && hit.left >= contentsBounds.left && hit.right <= contentsBounds.right, "$title: $hit")
                    val layout = mutableListOf<TextLayoutResult>()
                    assertTrue(row.config[SemanticsActions.GetTextLayoutResult].action!!.invoke(layout), title)
                    layout.first { it.layoutInput.text.text == title }.size.width
                }
                labels.zipWithNext().forEach { (parent, child) ->
                    // Allow a rounding step in different-width page digits; do not flatten nesting.
                    assertTrue(kotlin.math.abs(parent - child - step) <= 1, "outline indentation: $labels")
                }
                assertTrue(labels.last() >= if (window == 320) 210 else 205, "room for the deepest title: $labels")
                click(titles.last())
                vp.tick(1L)
                vp.tick(1_001L)
                frames()
                assertEquals(destination.id, vp.layout.ids.getOrNull(vp.currentPage), "the same PDF page receives the jump")
                if (window == 320) assertNull(pane("Contents"), "the compact drawer closes after the jump")
                else assertNotNull(pane("Contents"), "the wide Contents panel remains available")
            }
            coroutineContext.cancelChildren()
        }
    }

    @Test
    fun withoutAnOutlineTheSheetIsJustBookmarks() = runTest {
        for (pdf in listOf(true, false)) {
            val r = panelRig(pointer = "Finger", leftHanded = true)
            r.app.settings.updateShelfEdge(app.anotelly.core.ui.ShelfEdge.Right)
            if (pdf) r.pdf()
            showPanels(r, 1200) {
                r.editor.pdfPanel = PdfTab.Outline; frames()
                await("sheet") { pane("Bookmarks") != null && has("Bookmark this page") }
                assertNull(pane("Contents"))
                assertFalse(has("Outline"), "no tabs")
                assertTargets("Bookmarks", 44)
                assertSheetPlaced("Bookmarks", ShellLayout.of(1200f, true, 800f))
            }
            coroutineContext.cancelChildren()
        }
    }

    @Test
    fun findTakesTheTopBarAndEscBringsItBack() = runTest {
        for (w in listOf(1200, 600)) {
            val r = panelRig()
            r.pdf()
            showPanels(r, w, 900) {
                assertTrue(has("Back to Library"))
                r.editor.openPdfSearch(); frames()
                assertNotNull(pane("Find"))
                for (n in listOf("Search this PDF", "Previous match", "Next match", "Match case", "Whole words", "Contents", "Close search")) assertTrue(has(n), "$w has $n")
                assertFalse(has("Back to Library"), "the find bar takes the top bar while shelf undo remains available")
                assertTrue(paneBounds("Find").top < 4f)
                assertTrue(r.shell.typing, "letters typed in the field switch no tools")
                click("Match case")
                assertTrue(r.editor.pdfSearch.matchCase)
                assertTrue(r.editor.closeTopLayer()); frames()
                assertNull(pane("Find"))
                assertTrue(has("Back to Library"))
                assertFalse(r.shell.typing)
            }
            coroutineContext.cancelChildren()
        }
    }

    @Test
    fun compactFindKeepsTheQueryAndMatchControlsReadable() = runTest {
        for ((width, pdfText) in listOf(320 to "Hello brave world and brave skies", 320 to "", 1200 to "Hello brave world and brave skies")) {
            val compact = width == 320
            val r = panelRig(pointer = if (compact) "Finger" else "Mouse")
            r.pdf(text = pdfText)
            showPanels(r, width, if (compact) 500 else 800, dark = compact) {
                if (!has("Find")) click("More")
                click("Find")
                val search = r.editor.pdfSearch
                fun field() = named("Search this PDF").first { it.config.contains(SemanticsActions.SetText) }
                fun key(key: Key, shift: Boolean = false) {
                    sendKey(key, KeyEventType.KeyDown, shift)
                    sendKey(key, KeyEventType.KeyUp, shift)
                }
                fun query(value: String, status: String) {
                    assertTrue(field().config[SemanticsActions.SetText].action!!.invoke(AnnotatedString(value)))
                    await(status) { !search.running && text(status) }
                    assertEquals(value, search.query)
                    assertTrue(field().config.getOrNull(SemanticsProperties.Focused) == true)
                    val statusNode = nodes().first { n ->
                        n.config.getOrNull(SemanticsProperties.Text)?.any { it.text == status } == true
                    }
                    val layout = mutableListOf<TextLayoutResult>()
                    assertTrue(statusNode.config[SemanticsActions.GetTextLayoutResult].action!!.invoke(layout))
                    assertFalse(layout.single().hasVisualOverflow, "$width dp: '$status' is clipped")
                    val q = field().boundsInRoot
                    if (compact) {
                        assertTrue(q.width >= 236f && q.height >= 48f, "usable compact query target: $q")
                        assertTrue(statusNode.boundsInRoot.top >= q.bottom - 1f, "match status no longer consumes the query row")
                    }
                }

                val queryBounds = field().boundsInRoot
                for (control in listOf("Close search", "Previous match", "Next match")) {
                    val b = named(control).last().boundsInRoot
                    assertTrue(b.width >= 48f && b.height >= 48f, "$width dp: $control target $b")
                    if (compact && control != "Close search") assertTrue(b.top >= queryBounds.bottom - 1f, "$control is on the result row")
                    else assertTrue(kotlin.math.abs(b.center.y - queryBounds.center.y) <= 3f, "$control remains on the query row")
                }
                for (control in listOf("Match case", "Whole words", "Contents", "Notebook", "Page")) assertTrue(has(control))
                if (pdfText.isEmpty()) {
                    query("missing diagram", "No text in this PDF")
                    assertTrue(text("This PDF looks like scanned pictures"))
                    assertTrue(disabled("Next match"))
                } else {
                    query("brave", "1 of 2")
                    key(Key.Enter)
                    assertEquals(1, search.current)
                    assertTrue(text("2 of 2"))
                    key(Key.Enter, shift = true)
                    assertEquals(0, search.current)
                    query("missing diagram", "No matches")
                    assertTrue(disabled("Next match"))
                }
                if (compact) assertTrue(paneBounds("Find").bottom <= height - 144f, "keep at least 144 dp for the rest of the editor")
                key(Key.Escape)
                assertNull(pane("Find"))
                assertTrue(has("Back to Library"))
            }
            coroutineContext.cancelChildren()
        }
    }

    @Test
    fun selectTextIsAPopoverWithEveryActionAndCoverAndRetype() = runTest {
        val r = panelRig()
        r.pdf()
        showPanels(r, 1200) {
            r.editor.tools.tool = Tool.PdfText; r.shell.popover = ShellItems.CONTEXT_SLOT; frames()
            val names = listOf("Select text", "Cover and retype", "Copy", "Highlight", "Underline", "Strikethrough", "Clear", "Show More options")
            for (n in names) assertTrue(has(n), "has $n")
            assertTrue(disabled("Highlight"), "nothing picked yet")
            click("Cover and retype")
            assertEquals(Tool.Cover, r.editor.tools.tool)
            assertEquals(ShellItems.CONTEXT_SLOT, r.shell.popover, "the popover stays for the cover options")
            for (n in listOf("Type new text after", "None", "Small", "Large")) assertTrue(has(n), "cover has $n")
            click("Small")
            assertEquals(1.5f, r.editor.tools.markup.coverPad)
            assertTrue(r.editor.closeTopLayer()); frames()
            assertNull(r.shell.popover)
        }
        coroutineContext.cancelChildren()
    }

    @Test
    fun pickedTextHasACardThatMarksItInOneUndoStep() = runTest {
        val r = panelRig()
        r.pdf()
        showPanels(r, 1200) {
            r.editor.tools.tool = Tool.PdfText
            r.editor.selectPdfText("pdf", 55f, 15f, 55f, 15f, tap = true)
            await("selection") { pane("Picked text") != null }
            for (n in listOf("Copy", "Highlight", "Underline", "Strikethrough", "Clear", "Colours and more")) assertTrue(has(n), "card has $n")
            click("Highlight")
            assertEquals(1, r.editor.elements("pdf").size)
            assertNull(pane("Picked text"))
            r.editor.undo(); frames()
            assertEquals(0, r.editor.elements("pdf").size)
            r.editor.selectPdfText("pdf", 55f, 15f, 55f, 15f, tap = true); frames()
            assertTrue(r.editor.closeTopLayer()); frames()
            assertNull(r.editor.pdfSelection, "Esc clears the pick")
        }
        coroutineContext.cancelChildren()
    }
}
