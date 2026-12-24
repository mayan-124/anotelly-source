package app.anotelly.core.ui.shell

import androidx.compose.ui.semantics.SemanticsActions
import app.anotelly.core.model.BrushIds
import app.anotelly.core.model.Template
import app.anotelly.core.ui.*
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Quick ink, the arranged shelf and the colour themes (docs/features/look-and-toolbar.md). */
class ToolbarTest {
    @Test fun aToolIsDraggedToAnotherPlaceOrOutOfTheBar() = runTest {
        for (floating in listOf(false, true)) {
            val r = panelRig(); r.app.settings.updateFloatingBar(floating); r.app.settings.updateShelfTools(ShelfTools.default + "pen:marker"); val start = r.app.settings.shelfTools
            showPanels(r, 1360, 860, sizesViewport = true) {
                settle(); fun at(id: String) = r.shell.anchors.rects.getValue(id).center
                dragMouse(at("eraser"), at("pen")); settle(); val next = r.app.settings.shelfTools; assertTrue(next.indexOf("eraser") < next.indexOf("pen"), "$floating $next"); assertEquals(start.toSet(), next.toSet()); assertEquals(Tool.Pen, r.editor.tools.tool, "dragging is not choosing")
                dragMouse(at("highlighter"), androidx.compose.ui.geometry.Offset(700f, 500f)); settle(); assertFalse("highlighter" in r.app.settings.shelfTools); r.app.note!!.run!!.invoke(); assertEquals(next, r.app.settings.shelfTools)
                dragMouse(at("pen"), androidx.compose.ui.geometry.Offset(700f, 500f)); settle(); assertTrue("pen" in r.app.settings.shelfTools, "the pen stays")
                // The marker stands there on its own, with its own colour.
                r.editor.tools.selectPen("ink.pen"); settle(); click("Marker"); settle(); assertEquals("marker", r.editor.tools.penBrushId); assertTrue(inHand(r.editor.tools, "pen:marker", next) && !inHand(r.editor.tools, "pen", next))
                click("Marker"); settle(); assertEquals("pen", r.shell.popover); r.shell.popover = null
            }
        }
        coroutineContext.cancelChildren()
    }

    @Test fun droppingKeepsTheOtherGroupsInPlace() {
        val all = listOf("pen", "lasso", "highlighter", "shape", "eraser"); assertEquals(listOf("eraser", "lasso", "pen", "shape", "highlighter"), ShelfDrag.reorder(all, listOf("pen", "highlighter", "eraser"), "eraser", 0))
        assertEquals(all, ShelfDrag.reorder(all, listOf("lasso", "shape"), "lasso", 0)); assertEquals(listOf("pen", "pen:marker"), ShelfTools.clean(listOf("pen", "pen:marker", "pen:nothing", "pen:marker")))
    }

    @AfterTest fun back() { DeskTheme.current = DeskTheme.Desk }

    @Test
    fun quickInkNeverMakesTheShelfOverflowAndGivesWayInOrder() {
        for (finger in listOf(false, true)) for (edge in ShelfEdge.entries) for (w in 320..2000 step 40) for (h in listOf(480, 640, 800, 1000, 1300)) for (tools in listOf(6, 7, 10)) {
            val d = DeskLayout.of(w.toFloat(), h.toFloat(), edge, finger, tools, quick = 6)
            val plain = DeskLayout.of(w.toFloat(), h.toFloat(), edge, finger, tools)
            if (d.quickColours == 0) { assertEquals(plain, d, "without room the shelf is as before"); continue }
            assertTrue(d.quickColours in 3..6)
            assertTrue(!d.quickWidths || d.quickColours == 6, "widths only with every colour")
            val used = DeskLayout.length(edge.horizontal, d.cell, tools, d.toolExtent, d.undoRedoInShelf, d.chipsInShelf) + DeskLayout.quickLength(edge.horizontal, finger, d.quickColours, d.quickWidths)
            assertTrue(used <= (if (edge.horizontal) w else h) + 0.5f, "$edge ${w}x$h finger=$finger: $used")
        }
        // The common windows have them.
        assertTrue(DeskLayout.of(1280f, 800f, ShelfEdge.Top, true, 6, quick = 6).let { it.quickColours >= 4 && it.mergedTopBar })
        assertTrue(DeskLayout.of(1360f, 860f, ShelfEdge.Left, false, 6, quick = 6).let { it.quickColours == 6 && it.quickWidths })
    }

    @Test
    fun aTapOnAQuickColourOrWidthChangesThePenAndHoldingChangesTheSlot() = runTest {
        val r = panelRig()
        showPanels(r, 1360, 900) {
            val t = r.editor.tools
            t.tool = Tool.Eraser; frames()
            click("Quick colour Red")
            assertEquals(Tool.Pen, t.tool, "a colour picks the pen up again")
            assertEquals(QuickInk.Pen.colours[2], t.penConfig.color)
            click("Quick width 3"); assertEquals(3f, t.penConfig.width)
            t.updateConfig(t.penConfig.copy(color = 0xFF123456.toInt())); frames()
            assertTrue(named("Quick colour Blue").last().config[SemanticsActions.OnLongClick].action!!.invoke()); frames()
            val change = nodes().last { n -> n.config.contains(SemanticsActions.OnClick) && n.children.any { c -> c.config.toString().contains("the colour in use") } || n.config.toString().contains("the colour in use") && n.config.contains(SemanticsActions.OnClick) }
            change.config[SemanticsActions.OnClick].action!!.invoke(); settle()
            assertEquals(0xFF123456.toInt(), r.app.settings.quickPen.colours[1])
            assertEquals(r.app.settings.quickPen, QuickInk.decode(r.store.getSetting("ink.quick.pen"), QuickInk.Pen))
            // The highlighter has its own.
            t.tool = Tool.Highlighter; frames()
            click("Quick width 22"); assertEquals(22f, t.highlighterConfig.width); assertEquals(3f, t.penConfig.width)
            r.app.settings.updateQuickInkShown(false); frames()
            assertFalse(nodes().any { name(it).startsWith("Quick colour") })
        }
        coroutineContext.cancelChildren()
    }

    @Test
    fun savedQuickInkAndToolsSurviveNonsense() {
        assertEquals(QuickInk.Pen, QuickInk.decode("zz,1|a", QuickInk.Pen))
        assertEquals(QuickInk.Pen, QuickInk.decode(null, QuickInk.Pen))
        val q = QuickInk.Highlighter.withColour(1, -1).withWidth(9, 3f).without(0).plus(0xFF010203.toInt())
        assertEquals(q, QuickInk.decode(q.encode(), QuickInk.Pen))
        assertEquals(3, (0..9).fold(q) { a, _ -> a.without(0) }.colours.size, "never fewer than three")
        assertEquals(listOf("pen", "laser", "tape"), ShelfTools.decode("laser,rocket,tape,laser"))
        assertEquals(ShelfTools.default, ShelfTools.decode(""))
        assertEquals(ShelfTools.MAX, ShelfTools.clean(ShelfTools.all).size)
    }

    @Test
    fun toolsAreAddedMovedAndTakenOutAndStillWork() = runTest {
        val r = panelRig()
        showPanels(r, 1360, 900) {
            r.shell.arrangeOpen = true; settle()
            click("Add Laser"); click("Take Lasso out"); click("Move Highlighter earlier"); settle()
            assertEquals(listOf("highlighter", "pen", "eraser", "shape", "text", "laser"), r.app.settings.shelfTools)
            assertTrue(disabled("Take Pen out"))
            r.shell.arrangeOpen = false; settle()
            click("Laser pointer"); assertEquals(Tool.Laser, r.editor.tools.tool)
            assertFalse(has("Lasso"))
        }
        r.app.settings.load(); r.app.settings.updateFloatingBar(false); advanceUntilIdle()
        assertEquals("laser", r.app.settings.shelfTools.last())
        coroutineContext.cancelChildren()
    }

    @Test
    fun aThemeIsRememberedAndEveryTemplateIsInOneGroup() = runTest {
        val r = panelRig()
        r.app.settings.updateDeskTheme(DeskTheme.Rose); advanceUntilIdle()
        assertEquals(DeskTheme.Rose.night, deskTokens(true))
        DeskTheme.current = DeskTheme.Desk
        r.app.settings.load(); r.app.settings.updateFloatingBar(false)
        assertEquals(DeskTheme.Rose, DeskTheme.current)
        assertEquals(Template.builtIn.toSet(), Template.groups.flatMap { it.second }.toSet())
        assertEquals(Template.builtIn.size, Template.groups.sumOf { it.second.size })
        assertEquals(BrushIds.INK_PEN, r.editor.tools.penBrushId)
        coroutineContext.cancelChildren()
    }
}
