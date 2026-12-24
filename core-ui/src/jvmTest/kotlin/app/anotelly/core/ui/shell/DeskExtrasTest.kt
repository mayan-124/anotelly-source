package app.anotelly.core.ui.shell

import androidx.compose.ui.geometry.Rect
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

/** UI-D4: the Desk's first-run tips, Focus and laser chrome, page menu and docked side panel (docs/features/desk-shell.md 15). */
class DeskExtrasTest {
    private suspend fun TestScope.desk(pointer: String = "Mouse", tips: Boolean = false): PanelRig {
        val r = panelRig(pointer)
        if (!tips) r.app.settings.markDeskTipsSeen()
        advanceUntilIdle()
        return r
    }

    @Test
    fun tipPlacementStaysInTheWindowAndOffOtherNotesAndTargets() {
        for ((w, h) in listOf(1360f to 900f, 820f to 560f, 800f to 1232f)) for (edge in ShelfEdge.entries) {
            // A shelf on each edge with Undo and Pen near its start, and More at the top's end.
            val (undo, pen) = when (edge) {
                ShelfEdge.Top -> Rect(60f, 8f, 108f, 56f) to Rect(220f, 8f, 278f, 72f)
                ShelfEdge.Bottom -> Rect(12f, h - 60f, 52f, h - 20f) to Rect(180f, h - 72f, 238f, h - 8f)
                ShelfEdge.Left -> Rect(20f, 66f, 60f, 106f) to Rect(10f, 160f, 78f, 216f)
                ShelfEdge.Right -> Rect(w - 60f, 66f, w - 20f, 106f) to Rect(w - 78f, 160f, w - 10f, 216f)
            }
            val more = Rect(w - 54f, 6f, w - 10f, 50f)
            val blocked = arrayListOf(undo, pen, more)
            for ((target, size) in listOf(undo to (210f to 64f), pen to (280f to 80f), more to (280f to 64f))) {
                val side = if (target == more) TipPlacement.Side.Below else TipPlacement.sideFor(edge)
                val r = TipPlacement.place(target, side, size.first, size.second, w, h, 18f, 8f, blocked)
                val where = "${w}x$h $edge $r"
                assertTrue(r.left >= 0 && r.top >= 0 && r.right <= w && r.bottom <= h, "$where leaves the window")
                assertFalse(blocked.any { it.overlaps(r) }, "$where overlaps")
                blocked += r
            }
        }
    }

    @Test
    fun tipsShowOncePointAtTheControlsAndCanBeShownAgain() = runTest {
        val r = desk(tips = true)
        for (edge in ShelfEdge.entries) {
            r.app.settings.updateShelfEdge(edge)
            r.app.settings.showDeskTipsAgain()
            r.shell.tipsOpen = false
            showPanels(r, 820, 560) {
                settle(); settle()
                assertNotNull(pane("Quick tour"), "$edge: tips")
                for (k in listOf("pen", "undo", "more")) assertNotNull(r.shell.anchors.rects[k], "$edge: no $k to point at")
                assertTrue(r.editor.overlaysOpen > 0, "the page takes no ink under the tips")
                // Esc is one layer.
                assertTrue(r.editor.closeTopLayer()); settle()
                assertNull(pane("Quick tour"))
                assertTrue(r.app.settings.deskTipsSeen)
            }
        }
        showPanels(r, 1360, 900) {
            assertNull(pane("Quick tour"), "once per device")
            r.shell.moreOpen = true; settle()
            click("Quick tour"); settle(); settle()
            assertNotNull(pane("Quick tour"))
            click("Skip")
            assertNull(pane("Quick tour"))
        }
        advanceUntilIdle()
        r.app.settings.load(); r.app.settings.updateFloatingBar(false)
        advanceUntilIdle()
        assertTrue(r.app.settings.deskTipsSeen, "saved")
        coroutineContext.cancelChildren()
    }

    @Test
    fun theSidePanelIsForAWideMouseWindowAndTakesTheThreeSheets() = runTest {
        val r = desk()
        showPanels(r, 1360, 900) {
            assertNull(pane("Side panel"))
            click("Side panel"); settle()
            val dockLeft = paneBounds("Side panel").left
            assertNotNull(pane("Pages"))
            r.editor.historyOpen = true; settle()
            assertFalse(r.editor.historyOpen, "shown in the panel, not as a second sheet")
            assertEquals("history", r.app.settings.sidePanelTab)
            assertNotNull(pane("History"))
            r.editor.pdfPanel = PdfTab.Outline; settle()
            assertNull(r.editor.pdfPanel)
            assertEquals("contents", r.app.settings.sidePanelTab)
            assertFalse(r.editor.closeTopLayer(), "the panel is not a layer for Esc")
            // Another sheet takes its place, then the panel comes back.
            r.editor.recallOpen = true; settle()
            assertNull(pane("Side panel"))
            r.editor.recallOpen = false; settle()
            assertNotNull(pane("Side panel"))
            r.app.settings.updateShelfEdge(ShelfEdge.Right); settle()
            assertTrue(paneBounds("Side panel").left < dockLeft, "on the side away from the shelf")
            r.app.focus.quiet = true; settle()
            assertNull(pane("Side panel"))
            r.app.focus.quiet = false; settle()
            click("Close side panel")
            assertNull(pane("Side panel"))
            assertFalse(r.app.settings.sidePanelOpen)
        }
        showPanels(r, 1000, 800) { assertFalse(has("Side panel"), "too narrow") }
        coroutineContext.cancelChildren()
        val touch = desk("Finger")
        touch.app.settings.updateSidePanelOpen(true)
        showPanels(touch, 1360, 900) { assertNull(pane("Side panel")); assertFalse(has("Side panel")) }
        coroutineContext.cancelChildren()
    }

    @Test
    fun focusAndLaserHaveTheDesksChrome() = runTest {
        val r = desk()
        showPanels(r, 1360, 900) {
            r.editor.tools.tool = Tool.Laser; settle()
            assertTrue(text("Laser pointer: the trail fades when you lift"))
            r.app.focus.quiet = true; settle()
            assertTrue(text("Laser pointer: the trail fades when you lift"), "also in Focus mode")
            click("Exit focus mode")
            assertFalse(r.app.focus.quiet)
        }
        coroutineContext.cancelChildren()
    }
}
