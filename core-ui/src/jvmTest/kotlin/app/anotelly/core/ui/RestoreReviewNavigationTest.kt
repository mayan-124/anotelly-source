package app.anotelly.core.ui

import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.Density
import app.anotelly.core.storage.JvmStore
import app.anotelly.core.storage.RestoreItem
import app.anotelly.core.storage.RestoreState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class RestoreReviewNavigationTest {
    @Test
    fun replacementConfirmationBackKeepsChoicesUntilCancel() = runTest {
        val clock = { 1L }
        val store = JvmStore.open(null, clock)
        val app = AppState(store, StandardTestDispatcher(testScheduler), backgroundScope, clock, pointerName = "Mouse")
        var discards = 0
        var applies = 0
        val preview = RestorePreview(
            listOf(RestoreItem("synthetic-notebook", "Test notes", RestoreState.InLibrary, localTitle = "Test notes")),
            listOf(AppSettings.THEME),
            discard = { discards++ },
            restore = { _, _, _ -> applies++; error("This test must never apply a restore") },
        )
        val actions = PlatformActions(restoreBackup = { app.previewBackup(preview) })
        app.openSettings()
        val scene = ImageComposeScene(760, 720, Density(1f), Dispatchers.Unconfined) {
            AnotellyTheme(dark = false) { SettingsScreen(app, actions, "test", onPenTest = null) }
        }
        try {
            var nanos = 0L
            fun settle() {
                repeat(4) { nanos += 16_000_000L; scene.render(nanos) }
                testScheduler.runCurrent()
                repeat(4) { nanos += 16_000_000L; scene.render(nanos) }
            }
            fun all(node: SemanticsNode): List<SemanticsNode> = listOf(node) + node.children.flatMap(::all)
            fun nodes() = scene.semanticsOwners.flatMap { all(it.rootSemanticsNode) }
            fun SemanticsNode.matches(label: String) =
                config.getOrNull(SemanticsProperties.ContentDescription).orEmpty().any { it == label } ||
                    config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == label }
            fun action(label: String): SemanticsNode = assertNotNull(
                nodes().lastOrNull { it.matches(label) && it.config.contains(SemanticsActions.OnClick) }, label,
            )
            fun click(label: String) {
                assertTrue(action(label).config[SemanticsActions.OnClick].action!!.invoke(), label)
                settle()
            }

            settle()
            click("Backup and sync")
            click("Backup and restore")
            click("Restore backup")
            assertSame(preview, app.restorePreview)
            assertTrue(nodes().any { it.matches("Review backup") })
            click("Replace with backup: Test notes")
            val prefs = "Restore settings, pens and colours"
            click(prefs)
            click("Restore 1")
            assertTrue(nodes().any { it.matches("Replace 1 notebook?") })
            assertEquals(0, applies)

            click("Back to review")
            assertSame(preview, app.restorePreview)
            assertTrue(nodes().any { it.matches("Review backup") })
            assertFalse(nodes().any { it.matches("Replace and restore") })
            assertTrue(action("Replace with backup: Test notes").config[SemanticsProperties.Selected])
            assertTrue(action(prefs).config[SemanticsProperties.Selected])
            assertEquals(0, discards)
            assertEquals(0, applies)

            click("Cancel")
            assertNull(app.restorePreview)
            assertEquals(1, discards)
            assertEquals(0, applies)
        } finally {
            scene.close()
        }
    }
}
