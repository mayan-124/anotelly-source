package app.anotelly.core.ui.shell

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import app.anotelly.core.storage.JvmStore
import app.anotelly.core.storage.NoteStore
import app.anotelly.core.ui.AnotellyTheme
import app.anotelly.core.ui.AppState
import app.anotelly.core.ui.LibraryScreen
import app.anotelly.core.ui.PlatformActions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LibraryMoveDestinationTest {
    @Test
    fun notebookMoveCanReachLateFolderInAShortWindow() = runTest {
        val store = JvmStore.open(null) { 1L }
        val notebook = store.createNotebook("Synthetic notes")
        val destination = seedDestinations(store)
        showShortLibrary(store) {
            openNotebookMenu()
            clickLabel("Move to folder")
            assertTrue(text("Move \"Synthetic notes\""))
            clickLabel("Cancel")
            assertFalse(text("Move \"Synthetic notes\""))
            assertNull(store.summary(notebook)?.folderId)

            openNotebookMenu()
            clickLabel("Move to folder")
            val scroll = destinationList("No folder (current)")
            val viewport = scroll.boundsInRoot
            assertTrue(scroll.all().any { it.hasLabel("No folder (current)") && it.config.contains(SemanticsProperties.Disabled) })
            revealLast(scroll, viewport)
            clickLabel(LAST_PATH, viewport)
            assertFalse(text("Move \"Synthetic notes\""))
            assertEquals(destination, store.summary(notebook)?.folderId)
        }
    }

    @Test
    fun folderMoveCanReachLateParentWithoutOfferingItsOwnBranch() = runTest {
        val store = JvmStore.open(null) { 1L }
        val movingName = "A project branch"
        val moving = store.createFolder(movingName)
        val child = store.createFolder("Kept child", moving.id)
        val destination = seedDestinations(store)
        showShortLibrary(store) {
            click(movingName)
            settle()

            fun openMove() {
                val crumb = nodes().last { name(it).startsWith("$movingName  ") && it.config.contains(SemanticsActions.OnClick) }
                assertTrue(crumb.config[SemanticsActions.OnClick].action!!.invoke())
                settle()
                clickLabel("Move")
                assertTrue(text("Move folder \"$movingName\""))
            }

            openMove()
            clickLabel("Cancel")
            assertFalse(text("Move folder \"$movingName\""))
            assertNull(store.folders().first { it.id == moving.id }.parentId)

            openMove()
            val scroll = destinationList("Top level")
            val viewport = scroll.boundsInRoot
            assertTrue(scroll.all().any { it.hasLabel("Top level") && it.config.contains(SemanticsProperties.Disabled) })
            assertFalse(scroll.all().any { it.hasLabel(movingName) || it.hasLabel("$movingName › Kept child") })
            revealLast(scroll, viewport)
            clickLabel(LAST_PATH, viewport)
            assertFalse(text("Move folder \"$movingName\""))
            assertEquals(destination, store.folders().first { it.id == moving.id }.parentId)
            assertEquals(moving.id, store.folders().first { it.id == child.id }.parentId)
        }
    }

    private fun seedDestinations(store: NoteStore): String {
        for (n in 1..16) store.createFolder("Folder $n")
        val parent = store.createFolder("ZZ reference")
        return store.createFolder("Final destination", parent.id).id
    }

    private fun TestScope.showShortLibrary(store: NoteStore, body: PanelWindow.() -> Unit) {
        val width = 440
        val height = 480
        val app = AppState(store, StandardTestDispatcher(testScheduler), this, { 1L }, pointerName = "Mouse")
        val size = mutableStateOf(IntSize(width, height))
        val scene = ImageComposeScene(width, height, Density(1f), Dispatchers.Unconfined) {
            AnotellyTheme(dark = false) { LibraryScreen(app, PlatformActions()) }
        }
        try {
            val window = PanelWindow(scene, width, height, this, size)
            window.settle()
            assertTrue(app.library.loaded, "The synthetic shelf must be loaded before dialog navigation")
            window.body()
        } finally {
            scene.close()
        }
    }

    private fun PanelWindow.openNotebookMenu() {
        // Library shelves can put the cover's menu below the fold in this short window.
        if (named("More actions").none { it.boundsInRoot.height >= 40f }) {
            val shelf = assertNotNull(nodes().firstOrNull {
                it.config.contains(SemanticsActions.ScrollBy) &&
                    it.config.getOrNull(SemanticsProperties.VerticalScrollAxisRange)?.maxValue?.invoke()?.let { max -> max > 0f } == true
            }, "The synthetic shelf has an off-screen notebook menu to scroll to")
            assertTrue(shelf.config[SemanticsActions.ScrollBy].action!!.invoke(0f, 600f))
            frames(30)
            settle()
        }
        assertTrue(named("More actions").any { it.boundsInRoot.height >= 40f }, "The notebook menu must be reachable before opening it")
        click("More actions")
    }

    private fun SemanticsNode.all(): List<SemanticsNode> = listOf(this) + children.flatMap { it.all() }

    private fun SemanticsNode.hasLabel(label: String): Boolean =
        config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == label } ||
            config.getOrNull(SemanticsProperties.ContentDescription).orEmpty().any { it == label }

    private fun PanelWindow.destinationList(firstOption: String): SemanticsNode = assertNotNull(
        nodes().lastOrNull { node ->
            node.config.contains(SemanticsActions.ScrollBy) &&
                node.config.getOrNull(SemanticsProperties.VerticalScrollAxisRange)?.maxValue?.invoke()?.let { it > 0f } == true &&
                node.all().any { it.hasLabel(firstOption) }
        },
        "The destination list must have its own vertical scroll viewport",
    )

    private fun PanelWindow.labelAction(label: String): SemanticsNode? =
        nodes().lastOrNull { it.hasLabel(label) && it.config.contains(SemanticsActions.OnClick) }

    private fun SemanticsNode.isReachableIn(viewport: Rect): Boolean {
        val visible = boundsInRoot
        return visible.height >= 40f && visible.top >= viewport.top - 1f && visible.bottom <= viewport.bottom + 1f
    }

    private fun PanelWindow.clickLabel(label: String, viewport: Rect? = null) {
        val action = assertNotNull(labelAction(label), "No clickable '$label'")
        if (viewport != null) assertTrue(action.isReachableIn(viewport), "'$label' not fully in the destination viewport: ${action.boundsInRoot}; viewport $viewport")
        assertTrue(action.config[SemanticsActions.OnClick].action!!.invoke())
        settle()
    }

    private fun PanelWindow.revealLast(scroll: SemanticsNode, viewport: Rect) {
        assertFalse(labelAction(LAST_PATH)?.isReachableIn(viewport) == true, "The test must start with the last destination out of reach")
        assertTrue(scroll.config[SemanticsActions.ScrollBy].action!!.invoke(0f, 2_000f))
        frames(30)
        settle()
    }

    companion object {
        private const val LAST_PATH = "ZZ reference › Final destination"
    }
}
