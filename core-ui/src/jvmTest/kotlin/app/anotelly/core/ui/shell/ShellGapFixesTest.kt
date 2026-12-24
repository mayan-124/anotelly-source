package app.anotelly.core.ui.shell

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerButton
import androidx.compose.ui.input.pointer.PointerButtons
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.unit.Density
import app.anotelly.core.model.*
import app.anotelly.core.model.oplog.Operation
import app.anotelly.core.ui.*
import app.anotelly.core.ui.design.DesignTheme
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Desk regressions: Remove last cover, Ctrl+Shift+W, and right-click that only opens the page menu. */
@OptIn(androidx.compose.ui.InternalComposeUiApi::class, androidx.compose.ui.ExperimentalComposeUiApi::class)
class ShellGapFixesTest {
    @Test
    fun rightClickOpensTheDeskMenuWithoutPasting() = runTest {
        val r = panelRig()
        r.app.settings.markDeskTipsSeen()
        val pastedAt = ArrayList<Placement>()
        r.app.capture.readClipboard = { pastedAt += it }
        var t = 0L
        val scene = ImageComposeScene(1200, 800, Density(1f)) {
            AnotellyTheme(dark = false, designTheme = DesignTheme.Neutral) {
                CompositionLocalProvider(LocalEditorLayers provides r.editor) {
                    NotebookScreen(r.app, r.editor, r.platform) { m ->
                        Box(m.fillMaxSize().also { r.editor.viewport.setViewSize(900f, 700f) })
                    }
                }
            }
        }
        try {
            fun frames() { repeat(8) { t += 16_000_000L; scene.render(t) } }
            frames()
            val at = Offset(600f, 450f)
            scene.sendPointerEvent(PointerEventType.Move, at, type = PointerType.Mouse)
            scene.sendPointerEvent(PointerEventType.Press, at, type = PointerType.Mouse, buttons = PointerButtons(isSecondaryPressed = true), button = PointerButton.Secondary)
            frames()
            scene.sendPointerEvent(PointerEventType.Release, at, type = PointerType.Mouse, buttons = PointerButtons(), button = PointerButton.Secondary)
            frames()
                assertEquals(0, pastedAt.size, "the click alone does not paste")
                assertNotNull(r.shell.pageContextAt, "the page menu is open")
                val nodes = generateSequence(listOf(scene.semanticsOwners.first().rootSemanticsNode)) { l -> l.flatMap { it.children }.takeIf { it.isNotEmpty() } }.flatten()
                val paste = nodes.first { n ->
                    n.config.contains(androidx.compose.ui.semantics.SemanticsActions.OnClick) &&
                        n.config.toString().contains("Paste")
                }
                paste.config[androidx.compose.ui.semantics.SemanticsActions.OnClick].action!!.invoke()
                frames()
                assertEquals(1, pastedAt.size, "Paste in the menu pastes once")
                assertNull(r.shell.pageContextAt)
        } finally { scene.close() }
        kotlin.coroutines.coroutineContext.cancelChildren()
    }

    @Test
    fun widthShortcutOpensTheWidthControlOfTheToolInHand() = runTest {
        val r = panelRig()
        r.app.settings.markDeskTipsSeen()
        for ((tool, id) in listOf(Tool.Pen to "pen", Tool.Highlighter to "highlighter")) {
            r.editor.tools.tool = tool
            r.shell.popover = null
            showPanels(r, 1200) {
                r.editor.widthMenuOpen = true // what Ctrl+Shift+W sets
                frames()
                assertEquals(id, r.shell.popover, "$tool")
                assertEquals(false, r.editor.widthMenuOpen)
                assertTrue(text("Width"), "$tool: the width control is on screen")
            }
        }
        kotlin.coroutines.coroutineContext.cancelChildren()
    }

    @Test
    fun removeLastCoverIsInTheCoverPopoverAndUndoes() = runTest {
        val r = panelRig()
        r.editor.performWithoutUndo(listOf(Operation.AddPage(PageInfo("pdf", Template.Blank, 600f, 800f, pdfPageIndex = 0), 0)))
        r.editor.viewport.setViewSize(643f, 900f)
        advanceUntilIdle()
        r.editor.viewport.scrollToPage(0)
        r.editor.tools.tool = Tool.Cover
        r.editor.tools.markup = r.editor.tools.markup.copy(retype = false)
        r.editor.coverPdfText("pdf", app.anotelly.core.model.Rect(8f, 28f, 48f, 42f), tap = false, x = 48f, y = 42f)
        r.editor.pdfText = PdfTextSource { error("not opened in this test") } // brings the Select text slot
        fun patches() = r.editor.elements("pdf").count { it.id.startsWith("pdf-cover-") }
        assertEquals(1, patches())
        showPanels(r, 1200) {
            r.shell.popover = ShellItems.CONTEXT_SLOT
            frames()
            click("Remove last cover and retyped text")
            assertEquals(0, patches())
            r.editor.undo()
            assertEquals(1, patches())
        }
        kotlin.coroutines.coroutineContext.cancelChildren()
    }
}
