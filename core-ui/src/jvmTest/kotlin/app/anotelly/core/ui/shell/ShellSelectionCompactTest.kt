package app.anotelly.core.ui.shell

import app.anotelly.core.ui.ShelfEdge
import app.anotelly.core.ui.selectAll
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class ShellSelectionCompactTest {
    @Test
    fun moreRetainsItsFullTargetWithASideShelfAndOverflowActionsStillWork() = runTest {
        val rig = panelRig(pointer = "Finger", leftHanded = true)
        rig.app.settings.updateShelfEdge(ShelfEdge.Right)
        rig.addInk()
        rig.editor.selectAll(rig.page)
        showPanels(rig, 320, 620, sizesViewport = true) {
            val more = named("More actions").single()
            val actual = more.boundsInRoot
            assertTrue(more.size.width >= 48 && more.size.height >= 48 &&
                actual.width >= 48f && actual.left >= 0 && actual.right <= width,
                "Selection More is not a full reachable 48 dp target at 320 dp with a side shelf: " + more.size + ", " + actual)
            assertTrue(has("Copy") && has("Transform"))
            assertFalse(has("Delete selection"), "The non-fitting action belongs in More")
            click("More actions")
            assertNotNull(pane("More actions"))
            assertEquals(1, named("Delete selection").size)
            click("Delete selection", inPane = "More actions")
            assertTrue(rig.editor.strokes(rig.page).isEmpty())
            assertTrue(rig.editor.undo())
            assertEquals(1, rig.editor.strokes(rig.page).size)
            resize(540, 620)
            rig.editor.selectAll(rig.page)
            frames()
            assertTrue(has("Delete selection"))
            click("More actions")
            assertEquals(1, named("Delete selection").size, "A restored inline action must not be duplicated in More")
        }
        coroutineContext.cancelChildren()
    }
}

