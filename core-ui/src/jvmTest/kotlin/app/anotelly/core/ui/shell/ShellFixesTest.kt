package app.anotelly.core.ui.shell

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.pointer.PointerButton
import androidx.compose.ui.input.pointer.PointerButtons
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.Density
import androidx.compose.ui.graphics.toArgb
import app.anotelly.core.model.BrushSpec
import app.anotelly.core.model.Stroke
import app.anotelly.core.model.StrokePoints
import app.anotelly.core.model.Template
import app.anotelly.core.model.oplog.Operation
import app.anotelly.core.storage.JvmStore
import app.anotelly.core.ui.*
import app.anotelly.core.ui.design.DesignTheme
import app.anotelly.core.ui.design.DsIcon
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** UI-2b: the shell fixes. Real layout in an off-screen window, real key events. */
@OptIn(androidx.compose.ui.InternalComposeUiApi::class)
class ShellFixesTest {
    private class Rig(val app: AppState, val editor: EditorState, val platform: PlatformActions)

    private suspend fun TestScope.rig(pdf: Boolean = false, pointer: String = "Mouse"): Rig {
        val store = JvmStore.open(null) { 1L }
        val app = AppState(store, StandardTestDispatcher(testScheduler), this, { 1L }, pointerName = pointer, pointerDrawsDefault = true)
        app.settings.load(); app.settings.updateFloatingBar(false)
        app.settings.markDeskTipsSeen()
        advanceUntilIdle()
        app.openNotebook(store.createNotebook("Maths", pageCount = 3, template = Template.Blank))
        advanceUntilIdle()
        val editor = app.editor!!
        if (pdf) editor.pdfText = PdfTextSource { error("not opened in this test") }
        return Rig(app, editor, PlatformActions(export = { _, _, _ -> }))
    }

    private class Window(val scene: ImageComposeScene) {
        private var t = 0L
        fun frames(n: Int = 6) { repeat(n) { t += 16_000_000L; scene.render(t) } }
        fun snapshot(): org.jetbrains.skia.Image { t += 16_000_000L; return scene.render(t) }
        fun nodes(): List<SemanticsNode> = all(scene.semanticsOwners.first().rootSemanticsNode)
        private fun all(n: SemanticsNode): List<SemanticsNode> = listOf(n) + n.children.flatMap { all(it) }
        fun named(name: String) = nodes().filter { nameOf(it) == name }
        fun find(name: String): SemanticsNode? = named(name).firstOrNull()
        fun bounds(name: String): Rect = (named(name).firstOrNull { it.config.getOrNull(SemanticsProperties.Role) == Role.Tab } ?: find(name) ?: error("no control named '$name'")).boundsInRoot
        fun hasText(t: String) = nodes().any { n -> n.config.getOrNull(SemanticsProperties.Text)?.any { it.text == t } == true }
        fun focusedLeft(): Float? = nodes().firstOrNull { it.config.getOrNull(SemanticsProperties.Focused) == true }?.boundsInRoot?.left
        fun focusedName(): String? = nodes().firstOrNull { it.config.getOrNull(SemanticsProperties.Focused) == true }?.let { nameOf(it) }
        fun key(k: Key) {
            scene.sendKeyEvent(KeyEvent(key = k, type = KeyEventType.KeyDown)); frames(2)
            scene.sendKeyEvent(KeyEvent(key = k, type = KeyEventType.KeyUp)); frames(2)
        }
        private fun nameOf(n: SemanticsNode) = n.config.getOrNull(SemanticsProperties.ContentDescription)?.joinToString(" ").orEmpty()
    }

    private fun show(rig: Rig, widthDp: Int, heightDp: Int = 800, dark: Boolean = false, body: (Window) -> Unit) {
        val scene = ImageComposeScene(widthDp, heightDp, Density(1f)) {
            AnotellyTheme(dark = dark, designTheme = DesignTheme.Neutral) {
                CompositionLocalProvider(LocalEditorLayers provides rig.editor) {
                    NotebookShell(rig.app, rig.editor, rig.platform, Modifier) { m -> Box(m) }
                }
            }
        }
        try { val w = Window(scene); w.frames(); body(w) } finally { scene.close() }
    }

    private fun EditorState.ink(id: String = "s1", x: Float = 10f, y: Float = 20f) {
        val b = StrokePoints.Builder().apply { for (i in 0..40) add(x + i, y, 0.5f, timeMs = i) }.build()
        addStroke(pages.first().id, Stroke(id, BrushSpec("pen", -16777216, 2f), b))
    }

    // ---- 1. Select text: its own icon, right after Text ----

    @Test
    fun selectTextHasItsOwnIconAndSitsRightAfterText() = runTest {
        val r = rig(pdf = true)
        val acts = buildShellActions(ShellContext(r.app, r.editor, r.platform, r.app.shell))
        assertEquals(DsIcon.TextSelect, acts.by("selectText").icon)
        assertNotEquals(acts.by("text").icon, acts.by("selectText").icon)
        assertEquals(listOf("pen", "highlighter", "eraser", "lasso", "shape", "text", "selectText"), deskTools(true))
        assertEquals(deskTools(false), deskTools(true).dropLast(1))
        val want = listOf("Pen", "Highlighter", "Eraser", "Lasso", "Shape", "Text", "Select text", "Insert", "More tools")
        for (width in listOf(1000, 800)) show(r, width, 1100) { w -> assertEquals(want, want.sortedBy { w.bounds(it).top }, "$width dp: vertical order") }
        show(r, 500, 800) { w -> assertEquals(want, want.sortedBy { w.bounds(it).left }, "compact order") }
        kotlin.coroutines.coroutineContext.cancelChildren()
    }

    // ---- 2. Every tool, selected or not, has its options button ----

    @Test
    fun eachShelfToolOpensItsTrayWhetherSelectedOrNot() = runTest {
        val r = rig(pdf = true)
        val tools = deskTools(true)
        val acts = buildShellActions(ShellContext(r.app, r.editor, r.platform, r.app.shell))
        for (width in listOf(400, 1000)) show(r, width, 1100) { w ->
            for (id in tools) {
                val name = acts.by(id).name
                val node = w.find(name) ?: error("$width dp: no $name tool")
                r.editor.tools.tool = Tool.Image
                w.frames()
                assertTrue(node.config[SemanticsActions.OnLongClick].action!!.invoke())
                w.frames()
                assertEquals(id, r.app.shell.popover, "$width dp: long-press opens $name")
                assertTrue(r.editor.tools.tool in toolsOf(id))
                r.app.shell.popover = null
                w.frames()
                assertTrue(w.find(name)!!.config[SemanticsActions.OnClick].action!!.invoke())
                w.frames()
                assertEquals(id, r.app.shell.popover, "$width dp: selected $name opens on click")
                r.app.shell.popover = null
                w.frames()
            }
            for (id in listOf("insert", "moreTools")) {
                val name = acts.by(id).name
                assertTrue(w.find(name)!!.config[SemanticsActions.OnClick].action!!.invoke())
                w.frames()
                assertEquals(id, r.app.shell.popover)
                r.app.shell.popover = null
                w.frames()
            }
        }
        coroutineContext.cancelChildren()
    }

    @Test
    fun mouseShelfToolsHaveNamedCornerButtonsAndTouchUsesLongPress() = runTest {
        val mouse = rig(pointer = "Mouse", pdf = true)
        val names = listOf("Pen", "Eraser", "Select text")
        show(mouse, 1000, 900) { w ->
            for ((name, id) in names.zip(listOf("pen", "eraser", "selectText"))) {
                val tool = w.find(name) ?: error("no shelf tool: $name")
                val corner = w.find("$name options") ?: error("no options button: $name")
                assertTrue(tool.id != corner.id, "the corner is a separate button")
                assertTrue(corner.config[SemanticsActions.OnClick].action!!.invoke())
                w.frames()
                assertEquals(id, mouse.app.shell.popover)
                mouse.app.shell.popover = null
                w.frames()
            }
            assertTrue(w.find("Insert options") == null, "Insert uses its main button")
        }
        val touch = rig(pointer = "Finger", pdf = true)
        show(touch, 1000, 900) { w ->
            for (name in names) {
                assertTrue(w.find("$name options") == null, "touch has one target for $name")
                assertNotNull(w.find(name)?.config?.getOrNull(SemanticsActions.OnLongClick))
            }
        }
        coroutineContext.cancelChildren()
    }

    // ---- 3. The input chip: icon and name, no word, no check ----

    @Test
    fun inputChipIsByIconAndName() = runTest {
        for ((pointer, device) in listOf("Mouse" to DsIcon.Mouse, "Finger" to DsIcon.Finger)) {
            val r = rig(pointer = pointer)
            val acts = buildShellActions(ShellContext(r.app, r.editor, r.platform, r.app.shell))
            assertEquals(device, inputDeviceIcon(r.app))
            assertEquals("$pointer draws", inputModeName(r.app))
            show(r, 1000, 800) { w ->
                assertNotNull(w.find("$pointer draws"), "$pointer draws")
                assertNull(w.find("$pointer pans"))
                assertTrue(w.nodes().none { n -> n.config.getOrNull(SemanticsProperties.Text)?.any { it.text == "Draws" || it.text == "Pans" } == true }, "no Draws/Pans word")
                assertNull(w.find("Selected"), "no check mark")
                w.find("$pointer draws")!!.config[SemanticsActions.OnClick].action!!.invoke(); w.frames()
                assertNotNull(w.find("$pointer pans"), "after the tap: $pointer pans")
                assertNull(w.find("$pointer draws"))
            }
            assertEquals("$pointer pans", inputModeName(r.app))
            assertNotNull(acts.by("inputMode"))
            kotlin.coroutines.coroutineContext.cancelChildren()
        }
    }

    // ---- 5. The selection bar sits at the selection ----

    @Test
    fun selectionBarPlacementIsAboveThenBelowThenBesideAndNeverOverTheSelection() {
        val area = 1000f to 800f
        fun place(box: app.anotelly.core.model.Rect, w: Float = 300f, h: Float = 48f) = SelectionBarPlacement.place(box, w, h, area.first, area.second, 8f)
        fun overlaps(s: SelectionBarPlacement.Spot, box: app.anotelly.core.model.Rect, w: Float = 300f, h: Float = 48f) =
            box.intersects(app.anotelly.core.model.Rect(s.x, s.y, s.x + w, s.y + h))
        val mid = app.anotelly.core.model.Rect(400f, 400f, 600f, 500f)
        place(mid).let { assertTrue(it.y + 48f + 8f <= mid.top, "above"); assertEquals(500f - 150f, it.x); assertFalse(overlaps(it, mid)) }
        val high = app.anotelly.core.model.Rect(400f, 30f, 600f, 120f)
        place(high).let { assertTrue(it.y >= high.bottom + 8f, "no room above: below"); assertFalse(overlaps(it, high)) }
        val tall = app.anotelly.core.model.Rect(100f, 20f, 300f, 790f)
        place(tall).let { assertTrue(it.x >= tall.right + 8f, "no room above or below: beside (right)"); assertFalse(overlaps(it, tall)) }
        val tallRight = app.anotelly.core.model.Rect(700f, 20f, 960f, 790f)
        place(tallRight).let { assertTrue(it.x + 300f <= tallRight.left - 8f, "beside (left)"); assertFalse(overlaps(it, tallRight)) }
        // Near the left edge: the bar stays inside the area.
        val edge = app.anotelly.core.model.Rect(0f, 400f, 40f, 440f)
        place(edge).let { assertTrue(it.x >= 0f && it.x + 300f <= 1000f) }
        // The whole area selected: bottom edge, inside the area.
        val all = app.anotelly.core.model.Rect(0f, 0f, 1000f, 800f)
        place(all).let { assertEquals(800f - 48f, it.y) }
    }

    @Test
    fun selectionBarIsAnchoredAtTheSelectionNotTopCentre() = runTest {
        val r = rig()
        show(r, 1000, 900) { w ->
            r.editor.ink(y = 300f)
            r.editor.selectAll(r.editor.pages.first().id)
            w.frames()
            val bar = r.editor.blockedBy("selectionBar")
            assertNotNull(bar, "the selection bar is on screen")
            val box = SelectionBarPlacement.obstacle(r.editor, 1f)!!
            val spot = app.anotelly.core.model.Rect(bar.left, bar.top, bar.right, bar.bottom)
            assertFalse(spot.intersects(app.anotelly.core.model.Rect(box.left, box.top, box.right, box.bottom)), "the bar $spot does not cover the selection and its handles $box")
            assertTrue(bar.top > 12f || bar.bottom < box.top, "not stuck at the top edge unless the selection is there")
        }
        kotlin.coroutines.coroutineContext.cancelChildren()
    }

    // ---- 6. When the popover closes; separate blocked rectangles ----

    @Test
    fun popoverClosesOnlyOnEscBackPageTapToolChangeOrAStroke() = runTest {
        val r = rig()
        val shell = r.app.shell
        show(r, 1000, 800) { w ->
            r.editor.tools.tool = Tool.Pen
            shell.popover = "pen"; w.frames()
            assertNotNull(w.find("More options"))
            // A redraw request, a content change from elsewhere and a viewport change do not close it.
            r.editor.requestRedraw(); w.frames()
            assertEquals("pen", shell.popover, "requestRedraw")
            r.editor.perform(listOf(Operation.AddStroke(r.editor.pages.first().id, Stroke("x", BrushSpec("pen", -16777216, 2f), StrokePoints.Builder().apply { for (i in 0..5) add(1f + i, 1f, 0.5f, timeMs = i) }.build()))))
            w.frames()
            assertEquals("pen", shell.popover, "an operation that is not a stroke from the page")
            r.editor.viewport.pan(5f, 5f); w.frames()
            assertEquals("pen", shell.popover, "panning")
            // A new stroke on the page (a pen-down) closes it.
            r.editor.ink("s2"); w.frames()
            assertNull(shell.popover, "a stroke on the page")

            // Another tool, from the keyboard or elsewhere: closes. The same tool: stays.
            shell.popover = "pen"; w.frames()
            r.editor.tools.tool = Tool.Pen; w.frames()
            assertEquals("pen", shell.popover)
            r.editor.tools.tool = Tool.Eraser; w.frames()
            assertNull(shell.popover, "tool changed")

            // Choosing another tool in the strip.
            r.editor.tools.tool = Tool.Pen; shell.popover = "pen"; w.frames()
            w.named("Eraser").first { it.config.getOrNull(SemanticsProperties.Role) == Role.Tab }.config[SemanticsActions.OnClick].action!!.invoke(); w.frames()
            assertNull(shell.popover, "chose another tool"); assertEquals(Tool.Eraser, r.editor.tools.tool)

            // Back closes it (Esc is the same layer).
            r.editor.tools.tool = Tool.Pen; shell.popover = "pen"; w.frames()
            assertTrue(r.app.back()); w.frames()
            assertNull(shell.popover)
        }
        kotlin.coroutines.coroutineContext.cancelChildren()
    }

    @Test
    fun popoverAndTapeBarHaveSeparateBlockedRectangles() = runTest {
        val r = rig()
        val e = r.editor
        show(r, 1000, 800) { w ->
            r.app.shell.popover = "pen"; w.frames()
            val pop = e.blockedBy("popover")
            assertNotNull(pop, "the popover blocks pen-downs under it")
            // The tape bar writes and clears its own slot (it does `blockedRect = rect`, later `= null`).
            val tape = app.anotelly.core.model.Rect(100f, 100f, 200f, 150f)
            e.blockedRect = tape
            assertEquals(tape, e.blockedBy("tape")); assertEquals(pop, e.blockedBy("popover"))
            assertTrue(e.isBlocked(150f, 120f)); assertTrue(e.isBlocked((pop.left + pop.right) / 2, (pop.top + pop.bottom) / 2))
            assertFalse(e.isBlocked(900f, 700f))
            e.blockedRect = null
            assertNull(e.blockedBy("tape")); assertEquals(pop, e.blockedBy("popover"), "the tape bar's null write does not clear the popover")
            assertEquals(pop, e.blockedRect, "the input thread still sees the popover")
            // Closing the popover does not clear a tape bar that is on screen.
            e.blockedRect = tape
            r.app.shell.popover = null; w.frames()
            assertNull(e.blockedBy("popover")); assertEquals(tape, e.blockedRect)
            e.blockedRect = null
            assertNull(e.blockedRect)
        }
        kotlin.coroutines.coroutineContext.cancelChildren()
    }

    // ---- 7. Compact width keeps the title ----

    @Test
    fun narrowPhoneWidthsKeepTheTitleAndEveryButtonOnScreen() = runTest {
        // A PDF notebook, so Find is one of the buttons and the row is at its fullest.
        val r = rig(pdf = true, pointer = "Finger")
        r.app.settings.updateShelfEdge(ShelfEdge.Bottom)
        val acts = buildShellActions(ShellContext(r.app, r.editor, r.platform, r.app.shell))
        val titleName = acts.by("rename").name
        for (width in listOf(320, 360, 400, 411)) show(r, width, 780) { w ->
            val title = w.find(titleName)!!.boundsInRoot
            val moved = compactDeskOverflow(width.toFloat(), historyInTopBar = true, canFind = true, dockAllowed = false, live = true)
            assertTrue(title.width >= if (width < 360) width - 40f else 96f, "$width dp: the title can be read (width=${title.width})")
            assertEquals(width >= 360, title.center.y < 60f, "$width dp: one row on a phone, two only when there is no room at all")
            for (id in listOf("back", "undo", "redo", "find", "pages", "share", "more") - moved.toSet()) {
                val b = w.find(acts.by(id).name)!!.boundsInRoot
                assertTrue(b.left >= 0f && b.right <= width, "$width dp: ${acts.by(id).name} is on screen ($b)")
                assertTrue(b.width >= 48f && b.height >= 48f, "$width dp: ${acts.by(id).name} is at least 48 dp")
            }
            val buttons = (listOf("back", "undo", "redo", "find", "pages", "share", "more") - moved.toSet()).map { w.find(acts.by(it).name)!!.boundsInRoot }
            for ((a, b) in buttons.zipWithNext()) assertTrue(a.right <= b.left + 0.5f, "$width dp: buttons do not overlap")
            // The bottom strip: the first tools are on screen and the page still has room.
            assertTrue(w.bounds("Pen").left >= 0f && w.bounds("Pen").right <= width)
            val pill = w.bounds("Page 1 of 3")
            assertTrue(pill.top > title.bottom + 150f, "$width dp: the page area is at least 150 dp tall (pill top=${pill.top}, title bottom=${title.bottom})")
            // What left the bar is in More.
            r.app.shell.openMore(); w.frames()
            for (id in moved) assertNotNull(w.find(acts.by(id).name), "$width dp: $id is in More")
            r.app.shell.closeMenus(); w.frames()
        }
        // A wide window keeps one row.
        show(r, 700, 800) { w -> assertTrue(w.find(titleName)!!.boundsInRoot.center.y < 60f, "wide: the title is in the top bar row") }
        kotlin.coroutines.coroutineContext.cancelChildren()
    }

    // ---- 8. Real key presses: Tab, Enter, Space, focus outline, arrows ----

    @Test
    fun tabWalksTheTopBarThenTheShelfInOrderAndEnterAndSpaceActivate() = runTest {
        val r = rig()
        val acts = buildShellActions(ShellContext(r.app, r.editor, r.platform, r.app.shell))
        show(r, 1000, 900) { w ->
            val seen = ArrayList<String>()
            repeat(40) { w.key(Key.Tab); w.focusedName()?.let { n -> if (seen.lastOrNull() != n) seen += n } }
            val bar = listOf("back", "title", "undo", "redo", "find", "pages", "share", "more").map { if (it == "title") acts.by("rename").name else acts.by(it).name }
            val strip = (deskTools(false) + listOf("insert", "moreTools")).map { acts.by(it).name }
            // Disabled controls are skipped, so check the order of what was reached, not that every one was.
            fun order(names: List<String>) = names.mapNotNull { n -> seen.indexOf(n).takeIf { it >= 0 } }
            val barIdx = order(bar); val stripIdx = order(strip)
            assertTrue(barIdx.size >= 5, "Tab reaches the top bar: $seen")
            assertEquals(barIdx.sorted(), barIdx, "top bar in order: $seen")
            assertTrue(stripIdx.size >= 6, "Tab reaches the strip: $seen")
            assertEquals(stripIdx.sorted(), stripIdx, "strip in order: $seen")
            assertTrue(barIdx.last() < stripIdx.first(), "the top bar comes before the strip: $seen")
        }
        show(r, 1000, 900) { w ->
            // Enter and Space activate the focused control.
            fun focus(name: String) { var n = 0; while (w.focusedName() != name && n++ < 60) w.key(Key.Tab); assertEquals(name, w.focusedName(), "Tab reaches $name") }
            focus("Eraser"); w.key(Key.Enter)
            assertEquals(Tool.Eraser, r.editor.tools.tool, "Enter on Eraser")
            focus("Lasso"); w.key(Key.Spacebar)
            assertEquals(Tool.Lasso, r.editor.tools.tool, "Space on Lasso")
            focus("More"); w.key(Key.Enter)
            assertTrue(r.app.shell.moreOpen, "Enter on More opens the menu")
        }
        kotlin.coroutines.coroutineContext.cancelChildren()
    }

    @Test
    fun pagesKeyboardButtonMovesFocusIntoNarrowDrawerAndWideDock() = runTest {
        for (width in listOf(320, 1200)) {
            val r = rig()
            if (width > 1000) {
                r.app.settings.updateSidePanelTab("history")
                r.app.settings.updateSidePanelOpen(true)
                advanceUntilIdle()
            }
            show(r, width) { w ->
                fun toolbarPagesFocused() = w.named("Pages").any {
                    it.config.getOrNull(SemanticsProperties.Focused) == true &&
                        it.config.getOrNull(SemanticsProperties.Role) == Role.Button
                }
                var tabs = 0
                while (!toolbarPagesFocused() && tabs++ < 60) w.key(Key.Tab)
                assertTrue(toolbarPagesFocused(), "$width dp: Tab reaches the Pages button")
                w.key(Key.Enter); w.frames()
                assertTrue(w.nodes().any { it.config.getOrNull(SemanticsProperties.PaneTitle) == "Pages" })
                assertEquals("Select", w.focusedName(), "$width dp: keyboard focus should enter Pages")
                val select = w.bounds("Select")
                assertTrue(select.left >= 0f && select.right <= width, "$width dp: focused Select stays visible")
                w.key(Key.Enter)
                assertNotNull(w.find("All"), "$width dp: pressing Enter can use Pages without tabbing through the app")
            }
            coroutineContext.cancelChildren()
        }
    }

    @Test
    fun pagesShortcutEntersTheDrawerButPointerOpeningDoesNotStealFocus() = runTest {
        val r = rig()
        show(r, 320) { w ->
            val at = w.bounds("Pages").center
            w.scene.sendPointerEvent(PointerEventType.Press, at, type = PointerType.Mouse,
                buttons = PointerButtons(isPrimaryPressed = true), button = PointerButton.Primary)
            w.scene.sendPointerEvent(PointerEventType.Release, at, type = PointerType.Mouse,
                buttons = PointerButtons(), button = PointerButton.Primary)
            w.frames()
            assertNotNull(w.find("Select"), "pointer opens Pages")
            assertNotEquals("Select", w.focusedName(), "pointer opening does not force keyboard focus")
            assertTrue(r.app.back())
            w.frames()
            assertNull(w.find("Select"), "Back closed the pointer-opened drawer")
            // Ctrl+Shift+G dispatches this shared command in the Windows host.
            r.editor.runCommand(ViewCommand.PagesGrid); w.frames()
            assertEquals("Select", w.focusedName(), "the existing keyboard shortcut's command also enters Pages")
        }
        coroutineContext.cancelChildren()
    }

    @Test
    fun moreKeyboardFocusStaysWithTheMenuAndReturnsOnBack() = runTest {
        val r = rig()
        show(r, 1000, 900) { w ->
            fun openAndReachFirstAction() {
                assertEquals("More", w.focusedName())
                w.key(Key.Enter)
                assertTrue(r.app.shell.moreOpen, "Enter opens More")
                if (w.focusedName() == "More") w.key(Key.Tab)
                assertEquals("Search actions", w.focusedName(),
                    "Keyboard focus should enter More rather than move to the notebook behind it")
            }

            var tabs = 0
            while (w.focusedName() != "More" && tabs++ < 30) w.key(Key.Tab)
            openAndReachFirstAction()

            // Exercise the shared Back route; this offscreen host does not map Windows Escape.
            assertTrue(r.app.back())
            w.frames()
            assertFalse(r.app.shell.moreOpen)
            assertTrue(r.app.editor === r.editor, "Back leaves the original notebook open")
            assertEquals("More", w.focusedName(), "Closing the menu returns focus to its trigger")

            openAndReachFirstAction()
            w.key(Key.Enter)
            assertFalse(r.app.shell.moreOpen)
            assertTrue(r.app.shell.searchOpen, "Enter runs the focused Search actions row")
        }
        coroutineContext.cancelChildren()
    }

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    @Test
    fun illustratedShelfMarksExactlyTheActiveToolInLightAndNight() = runTest {
        for (night in listOf(false, true)) for ((width, edge) in listOf(320 to ShelfEdge.Bottom, 1200 to ShelfEdge.Left)) {
            val r = rig()
            r.app.settings.updateShelfEdge(edge)
            advanceUntilIdle()
            val acts = buildShellActions(ShellContext(r.app, r.editor, r.platform, r.app.shell))
            val names = deskTools(false).map { acts.by(it).name }
            val fill = deskTokens(night).shelf.colors.accentSoft.toArgb()
            show(r, width, dark = night) { w ->
                fun bounds() = names.mapNotNull { name ->
                    w.named(name).firstOrNull { it.config.getOrNull(SemanticsProperties.Role) == Role.Tab }
                        ?.boundsInRoot?.takeIf { it.width > 0f && it.height > 0f }?.let { name to it }
                }.toMap()
                fun assertHighlight(expected: String) {
                    val boxes = bounds()
                    assertTrue(boxes.keys.containsAll(listOf("Pen", "Eraser")), "$width dp $edge: both tools stay on screen")
                    w.snapshot().use { image ->
                        org.jetbrains.skia.Bitmap.makeFromImage(image).use { bmp ->
                            val highlighted = boxes.filterValues { b ->
                                var count = 0
                                for (x in b.left.toInt().coerceAtLeast(0) until b.right.toInt().coerceAtMost(bmp.width)) {
                                    for (y in b.top.toInt().coerceAtLeast(0) until b.bottom.toInt().coerceAtMost(bmp.height)) {
                                        if (bmp.getColor(x, y) == fill) count++
                                    }
                                }
                                count > 100
                            }.keys.toList()
                            assertEquals(listOf(expected), highlighted, "$width dp $edge, night=$night")
                        }
                    }
                }
                val before = bounds()
                assertHighlight("Pen")
                val eraser = w.named("Eraser").first { it.config.getOrNull(SemanticsProperties.Role) == Role.Tab }
                assertTrue(eraser.config[SemanticsActions.OnClick].action!!.invoke())
                w.frames()
                assertEquals(Tool.Eraser, r.editor.tools.tool)
                assertEquals(before, bounds(), "selection does not shift or resize any hit target")
                assertHighlight("Eraser")
            }
            coroutineContext.cancelChildren()
        }
    }

    @Test
    fun focusedControlShowsAVisibleOutline() = runTest {
        val r = rig()
        show(r, 1000, 900) { w ->
            fun ringPixels(name: String): Int {
                val b = w.bounds(name)
                val bmp = org.jetbrains.skia.Bitmap.makeFromImage(w.snapshot())
                val argb = deskTokens(false).shelf.colors.focusRing.toArgb()
                var n = 0
                for (x in (b.left - 4).toInt()..(b.right + 4).toInt()) for (y in (b.top - 4).toInt()..(b.bottom + 4).toInt()) {
                    if (x < 0 || y < 0 || x >= bmp.width || y >= bmp.height) continue
                    val p = bmp.getColor(x, y)
                    if (kotlin.math.abs(((p shr 16) and 0xFF) - ((argb shr 16) and 0xFF)) < 6 && kotlin.math.abs(((p shr 8) and 0xFF) - ((argb shr 8) and 0xFF)) < 6 && kotlin.math.abs((p and 0xFF) - (argb and 0xFF)) < 6) n++
                }
                return n
            }
            var n = 0
            while (w.focusedName() != "Eraser" && n++ < 60) w.key(Key.Tab)
            assertEquals("Eraser", w.focusedName())
            val focused = ringPixels("Eraser")
            // Not the next tool: the outline reaches a little way into it.
            val other = ringPixels("Text")
            assertTrue(focused > 40 && focused > other * 3, "the focused Eraser shows a 2 dp outline ($focused ring pixels vs $other on Text)")
        }
        kotlin.coroutines.coroutineContext.cancelChildren()
    }

    @Test
    fun arrowKeysMoveBetweenTheChipsOfThePenPopover() = runTest {
        val r = rig()
        show(r, 1000, 900) { w ->
            r.app.shell.popover = "pen"; w.frames()
            val types = r.editor.tools.pens.map { it.label }
            // The popover is to the right of the strip; the chips share the strip's names ("Pen"), so tell them apart by position.
            val stripRight = w.bounds("Pen").right
            fun inPopover() = (w.focusedLeft() ?: 0f) > stripRight
            var n = 0
            while (!(w.focusedName() == types[0] && inPopover()) && n++ < 80) w.key(Key.Tab)
            assertTrue(inPopover() && w.focusedName() == types[0], "Tab reaches the first pen type (focused=${w.focusedName()} at ${w.focusedLeft()}); types=$types")
            val walked = ArrayList<String>()
            w.key(Key.DirectionRight); walked += w.focusedName().orEmpty()
            assertEquals(types.subList(1, 2), walked, "Right moves to the next chip (the chips wrap two to a row in the 218 dp popover)")
            w.key(Key.DirectionLeft)
            assertEquals(types[0], w.focusedName(), "Left moves back")
            w.key(Key.Enter)
            assertEquals(r.editor.tools.pens[0].brushId, r.editor.tools.penBrushId, "Enter picks the focused type")
            assertEquals("pen", r.app.shell.popover, "choosing a type keeps the popover open")
        }
        kotlin.coroutines.coroutineContext.cancelChildren()
    }

    // ---- Renders for docs/images/ui-shell/2b (off-screen Compose, not a real window) ----

    @Test
    fun rendersForTheDocs() = runTest {
        val out = java.io.File("build/ui-2b").apply { mkdirs() }
        fun save(w: Window, name: String) {
            val data = w.snapshot().encodeToData(org.jetbrains.skia.EncodedImageFormat.PNG)!!
            java.io.File(out, "$name.png").writeBytes(data.bytes)
        }
        val r = rig(pdf = true)
        r.editor.tools.tool = Tool.PdfText
        for ((wd, ht) in listOf(360 to 740, 400 to 800)) show(r, wd, ht) { w -> save(w, "compact-$wd") }
        show(r, 1100, 800) { w ->
            save(w, "strip-pdf-select-text")
            r.app.shell.popover = "selectText"; w.frames(); save(w, "popover-select-text")
            r.app.shell.popover = null; r.editor.tools.tool = Tool.Pen; w.frames()
            r.editor.ink(y = 300f); r.editor.selectAll(r.editor.pages.first().id); w.frames(); save(w, "selection-bar")
            r.editor.selection = null; r.app.shell.popover = "pen"; w.frames(); save(w, "popover-pen-focus")
            repeat(14) { w.key(Key.Tab) }; save(w, "tab-focus")
        }
        kotlin.coroutines.coroutineContext.cancelChildren()
    }
}
