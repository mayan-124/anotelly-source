package app.anotelly.core.ui.shell

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.Density
import app.anotelly.core.model.Template
import app.anotelly.core.storage.JvmStore
import app.anotelly.core.ui.*
import app.anotelly.core.ui.design.DesignTheme
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Lays the new shell out in an off-screen window and reads the real semantics tree. */
class ShellScreenTest {
    private val TEST_BAR_IDS = listOf("back", "title", "undo", "redo", "find", "pages", "share", "more")

    private class Rig(val app: AppState, val editor: EditorState, val platform: PlatformActions)

    private suspend fun TestScope.rig(pdf: Boolean = false, export: Boolean = true, leftHanded: Boolean = false): Rig {
        val store = JvmStore.open(null) { 1L }
        val app = AppState(store, StandardTestDispatcher(testScheduler), this, { 1L }, pointerName = "Mouse", pointerDrawsDefault = true)
        app.settings.load(); app.settings.updateFloatingBar(false)
        app.settings.markDeskTipsSeen()
        advanceUntilIdle()
        if (leftHanded) { app.settings.updateLeftHanded(true); advanceUntilIdle() }
        val id = store.createNotebook("Maths", pageCount = 3, template = Template.Blank)
        app.openNotebook(id)
        advanceUntilIdle()
        val editor = app.editor!!
        if (pdf) editor.pdfText = PdfTextSource { error("not opened in this test") }
        val platform = PlatformActions(export = if (export) ({ _, _, _ -> }) else null)
        return Rig(app, editor, platform)
    }

    private class Window(val scene: ImageComposeScene) {
        private var t = 0L
        fun click(name: String) { find(name)!!.config[SemanticsActions.OnClick].action!!.invoke(); frames() }
        fun frames(n: Int = 6) { repeat(n) { t += 16_000_000L; scene.render(t) } }
        fun nodes(): List<SemanticsNode> = all(scene.semanticsOwners.first().rootSemanticsNode)
        private fun all(n: SemanticsNode): List<SemanticsNode> = listOf(n) + n.children.flatMap { all(it) }
        fun named(name: String) = nodes().filter { name(it) == name }
        fun find(name: String): SemanticsNode? = named(name).firstOrNull()
        /** The strip's own button when a popover chip has the same name. */
        fun bounds(name: String): Rect = (named(name).firstOrNull { it.config.getOrNull(SemanticsProperties.Role) == Role.Tab } ?: find(name) ?: error("no control named '$name'")).boundsInRoot
        /** The title of the open popover or sheet (its pane title), as the popover has no close button any more. */
        fun popoverTitle(title: String): SemanticsNode = nodes().first { it.config.contains(SemanticsProperties.PaneTitle) && it.config[SemanticsProperties.PaneTitle] == title }
        /** Text nodes, also those merged into a button. */
        fun textNodes(text: String): List<SemanticsNode> {
            fun walk(n: SemanticsNode): List<SemanticsNode> = listOf(n) + n.children.flatMap { walk(it) }
            return walk(scene.semanticsOwners.first().unmergedRootSemanticsNode)
                .filter { n -> n.config.getOrNull(SemanticsProperties.Text)?.any { it.text == text } == true }
        }
        private fun name(n: SemanticsNode) = n.config.getOrNull(SemanticsProperties.ContentDescription)?.joinToString(" ").orEmpty()
    }

    private fun show(rig: Rig, widthDp: Int, heightDp: Int = 800, fontScale: Float = 1f, body: (Window) -> Unit) {
        val scene = ImageComposeScene(widthDp, heightDp, Density(1f, fontScale)) {
            AnotellyTheme(dark = false, designTheme = DesignTheme.Neutral) {
                CompositionLocalProvider(LocalEditorLayers provides rig.editor) {
                    NotebookShell(rig.app, rig.editor, rig.platform, Modifier) { m -> Box(m) }
                }
            }
        }
        try {
            val w = Window(scene)
            w.frames()
            body(w)
        } finally { scene.close() }
    }

    @Test
    fun theShelfUsesTheDeviceDefaultAcrossWindowSizes() = runTest {
        val r = rig()
        for (width in listOf(400, 700, 1000)) show(r, width, 800) { w ->
            val pen = w.bounds("Pen")
            val eraser = w.bounds("Eraser")
            val pill = w.bounds("Page 1 of 3")
            assertTrue(pen.right < 92f, "$width dp: the Windows shelf is on the left ($pen)")
            assertTrue(eraser.top > pen.bottom, "$width dp: tools are in a vertical column")
            assertTrue(pill.left > pen.right, "$width dp: the status row is beside the shelf")
        }
        r.app.settings.updateShelfEdge(ShelfEdge.Bottom)
        show(r, 700, 800) { w ->
            assertTrue(w.bounds("Pen").bottom > 760f, "the bottom shelf stays at its chosen edge")
            assertTrue(w.bounds("Pen").left < w.bounds("Eraser").left)
        }
        coroutineContext.cancelChildren()
    }

    @Test
    fun leftHandedMovesTheDefaultShelfAndItsTray() = runTest {
        val r = rig(leftHanded = true)
        show(r, 1000, 800) { w ->
            val pen = w.bounds("Pen")
            assertTrue(pen.left > 850, "the shelf is on the right edge")
            assertTrue(w.bounds("Back to Library").right < w.bounds("More").left)
            r.app.shell.popover = "pen"
            w.frames()
            assertTrue(w.popoverTitle("Pen").boundsInRoot.right < pen.left, "the tray opens toward the page")
            r.app.shell.popover = null
            r.app.settings.updateLeftHanded(false)
            w.frames()
            assertTrue(w.bounds("Pen").right < 92, "right-handed puts the shelf back at the left")
        }
        coroutineContext.cancelChildren()
    }

    /** UI-2c: the measurements of the brief, at 1 density (px = dp). */
    @Test
    fun deskShelfAndTrayMatchTheirGeometry() = runTest {
        val r = rig()
        show(r, 1000, 800) { w ->
            val pen = w.bounds("Pen")
            val hl = w.bounds("Highlighter")
            val layout = DeskLayout.of(1000f, 800f, ShelfEdge.Left, false, deskTools(false).size, topExtra = 48f)
            assertEquals(DeskLayout.COLUMN - 8f, pen.width, 0.5f)
            assertEquals(layout.toolExtent, pen.height, 0.5f)
            assertTrue(hl.top >= pen.bottom)
            for (n in listOf("Page 1 of 3", "Zoom 100%", "Focus mode")) {
                val visual = w.find(n)!!.config[app.anotelly.core.ui.design.DsVisualSizeKey]
                assertEquals(DeskLayout.DISC.toInt(), visual.height, n)
            }
            assertTrue(w.textNodes("100%").isNotEmpty(), "the status chip still displays only the percentage")
            w.click("Zoom 100%")
            assertTrue(r.app.shell.zoomMenuOpen)
            assertNotNull(w.find("Type a value"))
            w.click("100%")
            assertFalse(r.app.shell.zoomMenuOpen)
            assertTrue(w.bounds("Undo").width >= layout.cell && w.bounds("Undo").height >= layout.cell)
            r.app.shell.popover = "pen"
            w.frames()
            val more = w.bounds("More options")
            assertEquals(DeskTrays.MOUSE_WIDTH.value - 2 * DeskTrays.SIDE.value, more.width, 2f)
            assertTrue(w.popoverTitle("Pen").boundsInRoot.left > pen.right)
        }
        coroutineContext.cancelChildren()
    }

    @Test
    fun shelfToolsKeepTheirOrderOnEveryEdge() = runTest {
        val r = rig()
        val want = listOf("Pen", "Highlighter", "Eraser", "Lasso", "Shape", "Text", "Insert", "More tools")
        for (edge in ShelfEdge.entries) for (leftHanded in listOf(false, true)) {
            r.app.settings.updateShelfEdge(edge)
            r.app.settings.updateLeftHanded(leftHanded)
            show(r, 1000, 1000) { w ->
                val order = want.sortedBy { if (edge.horizontal) w.bounds(it).left else w.bounds(it).top }
                assertEquals(want, order, "$edge shelf, left-handed=$leftHanded")
            }
        }
        coroutineContext.cancelChildren()
    }

    @Test
    fun pdfNotebookAddsOneContextSlotAtTheEnd() = runTest {
        val r = rig()
        show(r, 1000, 1000) { w -> assertNull(w.find("Select text"), "a plain notebook has no Select text slot") }
        assertEquals("selectText", ShellItems.CONTEXT_SLOT)
        assertFalse(ShellItems.CONTEXT_SLOT in deskTools(false))
        assertEquals(ShellItems.CONTEXT_SLOT, deskTools(true).last())
        kotlin.coroutines.coroutineContext.cancelChildren()
    }

    @Test
    fun everyBarAndShelfControlIsReachableByTabAndByName() = runTest {
        // A PDF notebook: Find is only shown where it can work (see findIsHiddenInANotebookWithoutAPdf).
        val r = rig(pdf = true)
        val ctx = ShellContext(r.app, r.editor, r.platform, r.app.shell)
        val acts = buildShellActions(ctx)
        for (width in listOf(400, 700, 1000)) show(r, width, 900) { w ->
            for (id in TEST_BAR_IDS + deskTools(true) + listOf("insert", "moreTools")) {
                val a = acts.by(if (id == "title") "rename" else id)
                // By name: action search finds it first.
                assertEquals(a.id, ActionSearch.search(acts, a.name).first().id, "'${a.name}' ($id) is the first hit for its own name")
                // On screen, with that name, as a button.
                val node = w.find(a.name) ?: error("$width dp: no control named '${a.name}' for $id")
                assertNotNull(node.config.getOrNull(SemanticsActions.OnClick), "$width dp: '${a.name}' can be clicked")
                // Tab: a control that can be clicked takes keyboard focus (disabled ones are skipped by Tab by design).
                val disabled = node.config.getOrNull(SemanticsProperties.Disabled) != null
                if (!disabled) assertNotNull(node.config.getOrNull(SemanticsProperties.Focused), "$width dp: '${a.name}' is focusable")
            }
            // At most 8 items in the top bar.
            val inBar = TEST_BAR_IDS.count { id -> w.find(acts.by(if (id == "title") "rename" else id).name) != null }
            assertEquals(TEST_BAR_IDS.size, inBar)
        }
        kotlin.coroutines.coroutineContext.cancelChildren()
    }

    /** Android sends Back to the focused search field first, which would only drop the cursor. */
    @OptIn(androidx.compose.ui.InternalComposeUiApi::class)
    @Test
    fun backInTheSearchFieldClosesTheSearch() = runTest {
        val r = rig()
        show(r, 1000, 800) { w ->
            r.app.shell.searchOpen = true; w.frames()
            w.scene.sendKeyEvent(androidx.compose.ui.input.key.KeyEvent(androidx.compose.ui.input.key.Key.Back, androidx.compose.ui.input.key.KeyEventType.KeyDown))
            w.frames()
            assertFalse(r.app.shell.searchOpen)
            assertTrue(r.app.screen is Screen.Notebook)
        }
        kotlin.coroutines.coroutineContext.cancelChildren()
    }

    @OptIn(androidx.compose.ui.InternalComposeUiApi::class)
    @Test
    fun backInTheDeskFindFieldClosesFind() = runTest {
        val r = rig(pdf = true)
        r.app.settings.markDeskTipsSeen()
        show(r, 1000, 800) { w ->
            r.editor.openPdfSearch(); w.frames()
            assertNotNull(w.find("Search this PDF"))
            w.scene.sendKeyEvent(androidx.compose.ui.input.key.KeyEvent(androidx.compose.ui.input.key.Key.Back, androidx.compose.ui.input.key.KeyEventType.KeyDown))
            w.frames()
            assertNull(r.editor.pdfPanel)
            assertTrue(r.app.screen is Screen.Notebook)
        }
        kotlin.coroutines.coroutineContext.cancelChildren()
    }

    /** A large system font: tool names stay inside their slots and the shelf positions are whole words. */
    @Test
    fun largeFontKeepsTheDeskNamesWhole() = runTest {
        val r = rig()
        r.app.settings.updateShelfEdge(app.anotelly.core.ui.ShelfEdge.Bottom)
        r.app.settings.markDeskTipsSeen()
        show(r, 690, 1100, fontScale = 1.3f) { w ->
            fun layout(text: String): androidx.compose.ui.text.TextLayoutResult {
                val node = w.textNodes(text).firstOrNull() ?: error("no text '$text'")
                val out = mutableListOf<androidx.compose.ui.text.TextLayoutResult>()
                node.config[SemanticsActions.GetTextLayoutResult].action!!.invoke(out)
                return out.single()
            }
            val slot = w.bounds("Highlighter").width
            val name = layout("Highlighter").multiParagraph.intrinsics.maxIntrinsicWidth
            assertTrue(name <= slot, "'Highlighter' is $name wide in a slot of $slot")
            r.app.shell.moreOpen = true; w.frames()
            for (edge in app.anotelly.core.ui.ShelfEdge.entries) {
                val l = layout(edge.label)
                assertTrue(l.size.width >= l.multiParagraph.intrinsics.maxIntrinsicWidth.toInt(), "'${edge.label}' is cut short")
            }
        }
        kotlin.coroutines.coroutineContext.cancelChildren()
    }

    @Test
    fun escClosesOneLayerAtATimeInnermostFirst() = runTest {
        val r = rig()
        val app = r.app; val e = r.editor; val shell = app.shell
        show(r, 1000, 800) { w ->
            // Popover, then action search on top of it: search closes first, then the popover, then Focus mode, then the notebook.
            shell.popover = "pen"; w.frames()
            shell.searchOpen = true; w.frames()
            assertNotNull(w.find("More options")); assertNotNull(w.find("Search actions"))
            assertTrue(app.back()); w.frames()
            assertFalse(shell.searchOpen); assertEquals("pen", shell.popover)
            assertTrue(app.back()); w.frames()
            assertNull(shell.popover)
            assertTrue(app.screen is Screen.Notebook)

            // Menus are layers too: More closes before anything under it.
            shell.moreOpen = true; w.frames()
            assertNotNull(w.find("Add page"))
            assertTrue(app.back()); w.frames()
            assertFalse(shell.moreOpen)

            // Selection, then Focus mode, then leaving.
            e.addStroke()
            e.selectAll(e.pages.first().id)
            assertNotNull(e.liveSelection())
            app.focus.quiet = true; w.frames()
            assertNotNull(w.find("Exit focus mode"), "Focus mode shows the handle")
            assertNull(w.find("Pen"), "Focus mode hides the strip")
            assertTrue(app.back()); w.frames()
            assertNull(e.selection, "the selection closes before Focus mode")
            assertTrue(app.focus.quiet)
            assertTrue(app.back()); w.frames()
            assertFalse(app.focus.quiet)
            assertNotNull(w.find("Pen"))
            assertTrue(app.screen is Screen.Notebook)
            assertTrue(app.back())
            assertEquals(Screen.Library, app.screen)
        }
        kotlin.coroutines.coroutineContext.cancelChildren()
    }

    @Test
    fun contextBarShowsOnlyWithASelection() = runTest {
        val r = rig()
        show(r, 1000, 800) { w ->
            assertNull(w.find("Copy"))
            r.editor.addStroke()
            r.editor.selectAll(r.editor.pages.first().id)
            w.frames()
            for (n in listOf("Copy", "Delete selection", "Recolour selection", "Transform")) assertNotNull(w.find(n), "context bar has $n")
            w.click("More actions")
            assertNotNull(w.find("Duplicate"), "the action is in the overflow")
        }
        kotlin.coroutines.coroutineContext.cancelChildren()
    }

    @Test
    fun popoverShowsTheBasicRowAndFollowsTheSelectedPen() = runTest {
        val r = rig()
        show(r, 1000, 800) { w ->
            r.app.shell.popover = "pen"; w.frames()
            for (n in listOf("Width", "Opacity in percent, 5 to 100", "More colours", "More options")) assertNotNull(w.find(n), "pen popover has $n")
            r.editor.tools.tool = Tool.Eraser
            r.app.shell.popover = "eraser"; w.frames()
            assertNotNull(w.find("Point")); assertNotNull(w.find("Stroke"))
            r.editor.tools.tool = Tool.Highlighter
            r.app.shell.popover = "highlighter"; w.frames()
            assertNull(w.find("Point"))
            assertNotNull(w.find("Width"))
        }
        kotlin.coroutines.coroutineContext.cancelChildren()
    }

    @Test
    fun popoverScrollsInAShortWindowInsteadOfOverflowing() = runTest {
        val r = rig()
        // 820 x 560 is the smallest size the brief asks for: the pen popover is taller than the page area.
        val titles = mapOf("pen" to "Pen", "highlighter" to "Highlighter", "eraser" to "Eraser", "moreTools" to "More tools")
        for ((id, title) in titles) show(r, 820, 560) { w ->
            if (id != "moreTools") r.editor.tools.tool = toolsOf(id).first()
            r.app.shell.popover = id; w.frames()
            val head = w.popoverTitle(title).boundsInRoot
            assertTrue(head.top >= 0f && head.bottom <= 560f, "$id: the popover header is inside the window (bottom=${head.bottom})")
        }
        kotlin.coroutines.coroutineContext.cancelChildren()
    }

    @Test
    fun aNarrowDeskTrayStaysInsideThePageArea() = runTest {
        val r = rig()
        r.app.settings.updateShelfEdge(ShelfEdge.Bottom)
        show(r, 420, 800) { w ->
            r.app.shell.popover = "pen"
            w.frames()
            val tray = w.popoverTitle("Pen").boundsInRoot
            assertTrue(tray.top >= 0f && tray.left >= 0f && tray.right <= 420f)
            assertTrue(tray.bottom <= w.bounds("Pen").top)
            assertEquals(0, r.editor.overlaysOpen, "a tray is nonmodal")
            assertTrue(r.app.back())
            w.frames()
            assertNull(r.app.shell.popover)
        }
        coroutineContext.cancelChildren()
    }

    @Test
    fun moreMenuKeepsEveryOldTopBarItem() = runTest {
        val r = rig()
        show(r, 1000, 800) { w ->
            r.app.shell.moreOpen = true; w.frames()
            // Flashcards, Recall, Study timer, Bookmarks, Add page, History, Search actions, Settings, Focus mode.
            for (n in listOf("Flashcards", "Recall", "Study timer", "Bookmark this page", "Add page", "Go to page", "Page setup", "History", "Search actions", "Settings", "Focus mode")) {
                assertNotNull(w.find(n), "More menu has $n")
            }
        }
        kotlin.coroutines.coroutineContext.cancelChildren()
    }

    /** A store holding [saved], loaded as a device would load it. */
    private suspend fun kotlinx.coroutines.test.TestScope.loaded(vararg saved: Pair<String, String>): AppState {
        val store = JvmStore.open(null) { 1L }
        for ((k, v) in saved) store.putSetting(k, v)
        return AppState(store, StandardTestDispatcher(testScheduler), this, { 1L }).also { it.settings.load(); it.settings.updateFloatingBar(false) }
    }

    @Test
    fun legacyLayoutPreferencesOpenDeskAndKeepOtherSettings() = runTest {
        for ((variant, layout) in listOf(
            "Fresh" to emptyArray(),
            "Classic" to arrayOf("ui.newLayout" to "false"),
            "Strip" to arrayOf("ui.newLayout" to "true", "ui.shellStyle" to "strip"),
            "Desk" to arrayOf("ui.newLayout" to "true", "ui.shellStyle" to "desk"),
        )) {
            val app = loaded(*layout, "ui.leftHanded" to "true", "ui.theme" to "dark", "brush.frameTime" to "true", "diag.frameTimePanel" to "false")
            assertTrue(app.settings.leftHanded, variant)
            assertEquals(ThemeMode.Dark, app.settings.theme, variant)
            assertEquals(variant == "Classic", app.settings.diagnosticsOverlay, variant)
            assertFalse(app.settings.deskTipsSeen, variant)
            for (key in listOf("ui.newLayout", "ui.shellStyle", "brush.frameTime")) assertEquals(null, app.store.getSetting(key), "$variant: $key")
            app.openNotebook(app.store.createNotebook("Desk", pageCount = 1, template = Template.Blank))
            advanceUntilIdle()
            show(Rig(app, app.editor!!, PlatformActions()), 1100, 800) { w ->
                assertNotNull(w.find("Pen"), variant)
                assertNotNull(w.popoverTitle("Quick tour"), variant)
            }
            app.settings.load(); app.settings.updateFloatingBar(false)
            assertTrue(app.settings.leftHanded, variant)
            assertEquals(variant == "Classic", app.settings.diagnosticsOverlay, variant)
        }
        kotlin.coroutines.coroutineContext.cancelChildren()
    }

    /** One stroke on the first page so there is something to select. */
    private fun EditorState.addStroke() {
        val b = app.anotelly.core.model.StrokePoints.Builder().apply { for (i in 0..40) add(10f + i, 20f, 0.5f, timeMs = i) }.build()
        perform(listOf(app.anotelly.core.model.oplog.Operation.AddStroke(pages.first().id, app.anotelly.core.model.Stroke("s1", app.anotelly.core.model.BrushSpec("pen", -16777216, 2f), b))))
    }
}
