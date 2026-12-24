package app.anotelly.core.ui.shell

import app.anotelly.core.ui.PdfTextSource
import app.anotelly.core.ui.ShelfEdge
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DeskCompactActionsTest {
    @Test
    fun prioritisesMoreAndKeepsToolbarOrderAndDesktopLayout() {
        // A phone keeps room for the title beside the buttons: Share, then Find, go to More.
        assertEquals(listOf("find", "share"), compactDeskOverflow(360f, historyInTopBar = true, canFind = true, dockAllowed = false))
        assertEquals(listOf("share"), compactDeskOverflow(360f, historyInTopBar = true, canFind = false, dockAllowed = false))
        assertEquals(emptyList(), compactDeskOverflow(360f, historyInTopBar = false, canFind = false, dockAllowed = false))
        assertEquals(listOf("share"), compactDeskOverflow(320f, historyInTopBar = true, canFind = true, dockAllowed = false))
        assertEquals(listOf("find", "share"), compactDeskOverflow(280f, historyInTopBar = true, canFind = true, dockAllowed = false))
        assertEquals(emptyList(), compactDeskOverflow(320f, historyInTopBar = true, canFind = false, dockAllowed = false))
        assertEquals(emptyList(), compactDeskOverflow(480f, historyInTopBar = true, canFind = true, dockAllowed = false))
    }

    @Test
    fun moreStaysUnderItsButtonInEitherHandAndStillWorksWhenNarrow() = runTest {
        val rig = panelRig(pointer = "Finger", leftHanded = true)
        rig.app.settings.updateShelfEdge(ShelfEdge.Bottom)
        rig.editor.pdfText = PdfTextSource { error("No PDF opened by this test") }
        showPanels(rig, 1000, 620) {
            fun openUnderTrigger() {
                val trigger = whole(named("More").single())
                click("More")
                val card = paneBounds("More")
                assertTrue(trigger.center.x in card.left..card.right, "More card $card must be under its trigger $trigger")
                assertTrue(card.left >= 0 && card.right <= width && card.top >= trigger.bottom && card.bottom <= height,
                    "More must stay below its button and within the window: $card")
            }

            openUnderTrigger()
            assertTrue(rig.app.back())
            frames()
            assertNull(pane("More"))
            assertTrue(rig.app.editor === rig.editor, "Back closes only the open menu")

            rig.app.settings.updateLeftHanded(false)
            frames()
            openUnderTrigger()
            assertTrue(rig.app.back())
            frames()

            rig.app.settings.updateLeftHanded(true)
            resize(320, 620)
            assertFalse(has("Share"))
            openUnderTrigger()
            click("Share", inPane = "More")
            assertNull(pane("More"))
            assertNotNull(pane("Share"))
        }
        coroutineContext.cancelChildren()
    }

    @Test
    fun narrowDeskKeepsMoreReachableAndShareOpensFromOverflowThenReturnsOnResize() = runTest {
        val rig = panelRig(pointer = "Finger", leftHanded = true)
        rig.app.settings.updateShelfEdge(ShelfEdge.Bottom)
        rig.editor.pdfText = PdfTextSource { error("No PDF opened by this test") }
        showPanels(rig, 320, 620) {
            for (name in listOf("Back to Library", "Undo", "Redo", "Beautify while I write", "Pages", "More")) {
                val target = named(name).single()
                val bounds = whole(target)
                assertTrue(target.size.width >= 48 && target.size.height >= 48, "$name preserves the touch target")
                assertTrue(bounds.left >= 0 && bounds.right <= width, "$name must fit at $width dp: $bounds")
            }
            assertFalse(has("Share"))
            click("More")
            assertNotNull(pane("More"))
            click("Share", inPane = "More")
            assertNotNull(pane("Share"))
            assertFalse(rig.shell.moreOpen)
            click("Close Share")
            resize(480, 620)
            assertTrue(has("Share"))
            click("More")
            assertEquals(1, named("Share").size, "The action is back in the toolbar, not duplicated in More")
        }
        coroutineContext.cancelChildren()
    }
}

