package app.anotelly.core.ui.shell

import androidx.compose.ui.input.key.Key
import app.anotelly.core.ui.*
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlin.test.*

/** The tab strip and the keyboard: shortcuts still arrive, and the tab in use can be seen. */
class TabKeysTest {
    @Test fun aShortcutArrivesAfterAPanelCloses() = runTest {
        for (tabs in listOf(0, 9)) {
            val r = panelRig(); repeat(tabs) { r.app.books.opened("t$it", "Notebook number $it") }; r.app.books.move(0, r.app.books.tabs.lastIndex); advanceUntilIdle()
            showPanels(r, 1360, 860, sizesViewport = true) {
                settle(); r.editor.runCommand(ViewCommand.GoToPage); settle(); r.editor.goToPageOpen = false; settle(); r.editor.runCommand(ViewCommand.PagesGrid); settle()
                r.editor.pagesOpen = false; settle()
                // The page has the keyboard again, or Windows would pass no key on at all.
                assertEquals(1, focused().size, "with $tabs other tabs")
                assertFalse(takes(Key.Enter, ctrl = true), "with $tabs other tabs Ctrl+Enter is taken by ${focused()}")
                assertEquals(r.app.books.tabs.map { it.id }.last(), r.app.editor?.notebookId)
            }
            coroutineContext.cancelChildren()
        }
    }
    @Test fun tabsStandAtThePagesLeftEdgeAndDrawBackWhenThePageNeedsTheRoom() = runTest {
        for ((w, pointer) in listOf(1360 to "Mouse", 800 to "Finger", 400 to "Finger")) {
            val r = panelRig(pointer = pointer); repeat(3) { r.app.books.opened("t$it", "Notebook number $it") }; advanceUntilIdle(); val vp = r.editor.viewport
            showPanels(r, w, 860, sizesViewport = true) {
                settle(); fun edge(): Float = pageLeft(r)
                val b = whole(named("Notebook Notebook number 1").last()); val at = whole(named("Notebook Maths").last())
                val near = (edge() - 6f)..(edge() + 5f); assertTrue(b.right in near && at.right in near && b.left >= 0f, "$w: $b beside ${edge()}"); assertTrue(b.height > b.width, "it stands upright"); assertTrue(b.top > 0 && whole(named("Open another notebook").last()).bottom <= 860f)
                assertEquals(1f, vp.relativeZoom, .001f)
                // Zoomed in the page goes under them: only a strip stays, and one tap brings them out before another opens one.
                vp.zoomTo(2f, animated = false); settle(); val strip = whole(named("Notebook Maths").last()); assertTrue(visibleWidth(r, strip) < 18f, "$w: $strip"); click("Notebook Notebook number 1"); settle(); assertTrue(visibleWidth(r, whole(named("Notebook Maths").last())) > 28f); assertEquals("Maths", r.app.editor?.title)
                vp.fitWidth(animated = false); settle(); click("Close tab Maths"); settle(); assertTrue(r.app.books.tabs.none { it.title == "Maths" })
            }
        }
        coroutineContext.cancelChildren()
    }

    private fun pageLeft(r: PanelRig) = r.shell.pageOrigin().x + r.editor.viewport.pageOriginX(0)
    private fun visibleWidth(r: PanelRig, b: androidx.compose.ui.geometry.Rect) = b.right - maxOf(b.left, r.shell.pageOrigin().x)

    @Test fun aPageGivesRoomForItsTabsAndTakesItBack() {
        val vp = Viewport(); vp.setLayout(List(5) { app.anotelly.core.model.PageInfo("p$it", app.anotelly.core.model.Template.Blank, 595f, 842f) }); vp.setViewSize(400f, 800f); val fit = vp.scale; vp.scrollToPage(3); vp.zoomTo(1f, animated = false)
        val page = vp.currentPage; vp.leftCover = 30f; assertEquals(1f, vp.relativeZoom, .001f); assertTrue(vp.scale < fit); assertEquals(30f + PageLayout.GAP * vp.scale, vp.pageOriginX(0), .6f); assertEquals(page, vp.currentPage)
        vp.zoomTo(3f, animated = false); vp.panBy(5000f); assertTrue(vp.pageOriginX(0) >= 0f, "the left edge can be reached"); vp.zoomTo(1f, animated = false); vp.leftCover = 0f; assertEquals(fit, vp.scale, .001f); assertEquals(PageLayout.GAP * fit, vp.pageOriginX(0), .6f)
    }
    private fun Viewport.panBy(x: Float) = pan(x, 0f)

    @Test fun theTabInUseIsInView() = runTest {
        val r = panelRig(); repeat(9) { r.app.books.opened("t$it", "Notebook number $it") }; r.app.books.move(0, r.app.books.tabs.lastIndex); advanceUntilIdle()
        showPanels(r, 700, 860, sizesViewport = true, virtualTime = true) { pass(1000); val b = whole(named("Notebook Maths").last()); assertTrue(b.top >= 0f && b.bottom <= 860f, "$b") }
        coroutineContext.cancelChildren()
    }
}
