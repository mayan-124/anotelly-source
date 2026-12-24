package app.anotelly.core.ui.shell

import app.anotelly.core.ui.ExportFormat
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The History sheet and the Share sheet (docs/features/panels-in-shell.md, B). */
class ShellHistoryShareTest {
    @Test
    fun theHistorySheetStaysOpenBesideThePageAndJumpsBetweenSteps() = runTest {
        val r = panelRig()
        showPanels(r, 1200) {
            r.addInk("a"); r.addInk("b")
            r.editor.historyOpen = true; frames()
            assertNotNull(pane("History"))
            assertSheetPlaced("History", ShellLayout.of(1200f, false, 800f))
            assertEquals(0, r.editor.overlaysOpen, "the pen is not held off the page")
            assertEquals(0, r.editor.dialogsOpen, "undo and page keys keep working")
            for (n in listOf("Undo", "Redo", "Clear history", "Start of the history", "Show About history", "Close History")) assertTrue(has(n), "has $n")
            click("Undo")
            assertEquals(1, r.editor.strokes(r.page).size)
            assertTrue(r.editor.historyOpen, "it stays open")
            click("Redo")
            assertEquals(2, r.editor.strokes(r.page).size)
            click("Start of the history")
            assertEquals(0, r.editor.strokes(r.page).size)
            click("Redo")
            click("Clear history")
            assertNotNull(pane("Confirm"))
            assertTrue(r.editor.closeTopLayer()); frames()
            assertNull(pane("Confirm"), "Esc answers no")
            assertTrue(r.editor.historyOpen)
            click("Clear history"); click("Clear")
            assertFalse(r.editor.canUndo || r.editor.canRedo)
            assertTrue(r.editor.closeTopLayer()); frames()
            assertFalse(r.editor.historyOpen)
        }
        coroutineContext.cancelChildren()
    }

    @Test
    fun theHistorySheetRisesFromTheBottomWhenNarrowAndHasFingerTargets() = runTest {
        for ((w, left) in listOf(600 to false, 1200 to true)) {
            val r = panelRig(pointer = "Finger", leftHanded = left)
            if (left) r.app.settings.updateShelfEdge(app.anotelly.core.ui.ShelfEdge.Right)
            showPanels(r, w, 900) {
                r.addInk(); r.editor.historyOpen = true; frames()
                assertTargets("History", 44)
                assertSheetPlaced("History", ShellLayout.of(w.toFloat(), left, 900f))
            }
            coroutineContext.cancelChildren()
        }
    }

    @Test
    fun shareHasTheThreeKindsAndEscCloses() = runTest {
        for (left in listOf(false, true)) {
            val r = panelRig(leftHanded = left)
            showPanels(r, 1200) {
                r.shell.exportOpen = true; frames()
                val card = paneBounds("Share")
                assertEquals(width / 2f, card.center.x, 1f, "the Desk share card is centred")
                assertTrue(card.top > 0f && card.bottom < height)
                for (f in ExportFormat.entries) assertTrue(has(f.label), "has ${f.label}")
                assertTrue(r.editor.closeTopLayer()); frames()
                assertNull(pane("Share"))
                r.shell.exportOpen = true; frames()
                click("PNG images")
                assertNull(r.exported)
                click("Export PNG")
                assertEquals(ExportFormat.Png, r.exported)
                assertFalse(r.shell.exportOpen)
            }
            coroutineContext.cancelChildren()
        }
    }
}
