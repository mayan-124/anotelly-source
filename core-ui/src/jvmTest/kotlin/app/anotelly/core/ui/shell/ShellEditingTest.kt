package app.anotelly.core.ui.shell

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.Density
import app.anotelly.core.model.*
import app.anotelly.core.model.Rect as PageRect
import app.anotelly.core.model.oplog.Operation
import app.anotelly.core.storage.JvmStore
import app.anotelly.core.ui.*
import app.anotelly.core.ui.design.DesignTheme
import app.anotelly.core.ui.design.DsControlKey
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The editing tools of the new layout: selection bar, shape, text, insert and fill (docs/features/editing-in-shell.md). */
class ShellEditingTest {
    private class Rig(val app: AppState, val editor: EditorState) {
        val platform = PlatformActions(export = { _, _, _ -> })
        val page get() = editor.pages.first().id
    }

    private suspend fun TestScope.rig(pointer: String = "Mouse", leftHanded: Boolean = false): Rig {
        InkClipboard.strokes = emptyList(); InkClipboard.elements = emptyList()
        val store = JvmStore.open(null) { 1L }
        val app = AppState(store, StandardTestDispatcher(testScheduler), this, { 1L }, pointerName = pointer, pointerDrawsDefault = true)
        app.settings.load(); app.settings.updateFloatingBar(false)
        app.settings.markDeskTipsSeen()
        advanceUntilIdle()
        if (leftHanded) app.settings.updateLeftHanded(true)
        app.openNotebook(store.createNotebook("Maths", pageCount = 3, template = Template.Blank))
        advanceUntilIdle()
        return Rig(app, app.editor!!)
    }

    private class Window(val scene: ImageComposeScene) {
        private var t = 0L
        fun frames(n: Int = 6) { repeat(n) { t += 16_000_000L; scene.render(t) } }
        fun nodes(): List<SemanticsNode> = all(scene.semanticsOwners.first().rootSemanticsNode)
        private fun all(n: SemanticsNode): List<SemanticsNode> = listOf(n) + n.children.flatMap { all(it) }
        fun name(n: SemanticsNode) = n.config.getOrNull(SemanticsProperties.ContentDescription)?.joinToString(" ").orEmpty()
        fun named(name: String) = nodes().filter { name(it) == name }
        fun find(name: String): SemanticsNode? = named(name).firstOrNull()
        fun has(name: String) = find(name) != null
        /** The last clickable control of that name: panels and popovers are drawn after the strip and the page. */
        fun click(name: String) {
            val n = named(name).lastOrNull { it.config.contains(SemanticsActions.OnClick) } ?: error("no clickable '$name'")
            n.config[SemanticsActions.OnClick].action!!.invoke(); frames()
        }
        fun pane(title: String): SemanticsNode? = nodes().firstOrNull { it.config.getOrNull(SemanticsProperties.PaneTitle) == title }
        fun paneBounds(title: String): Rect = (pane(title) ?: error("no pane '$title'")).boundsInRoot
    }

    private fun show(rig: Rig, widthDp: Int, heightDp: Int = 800, body: (Window) -> Unit) {
        val scene = ImageComposeScene(widthDp, heightDp, Density(1f)) {
            AnotellyTheme(dark = false, designTheme = DesignTheme.Neutral) {
                CompositionLocalProvider(LocalEditorLayers provides rig.editor) {
                    NotebookShell(rig.app, rig.editor, rig.platform, Modifier) { m -> Box(m) }
                }
            }
        }
        try { val w = Window(scene); w.frames(); body(w) } finally { scene.close() }
    }

    private fun Rig.addInk(id: String = "s1") {
        val points = StrokePoints.Builder().apply { for (i in 0..40) add(100f + i * 3, 200f, 0.5f, timeMs = i) }.build()
        editor.perform(listOf(Operation.AddStroke(page, Stroke(id, BrushSpec("ballpoint", -16777216, 2f), points))))
    }

    private fun Rig.add(element: PageElement) = editor.perform(listOf(Operation.PutElement(page, element)))
    private fun box(id: String, type: ShapeType) = PageElement(id, ElementKind.Shape.id, 80f, 260f, 160f, 90f, color = -16777216, shape = type.id, strokeW = 2f)
    private fun text(id: String) = PageElement(id, ElementKind.Text.id, 80f, 400f, 200f, 30f, color = -16777216, text = "Hello", fontSize = 14f)
    private fun Rig.selectAll(w: Window) { editor.selectAll(page); w.frames() }

    private val barNames = listOf("Copy", "Delete selection", "Recolour selection", "Transform", "More actions")

    // ---- B. lasso and selection ----

    @Test
    fun lassoPopoverHasNewAddRemoveAndALineOfHelp() = runTest {
        val r = rig()
        show(r, 1000) { w ->
            r.editor.tools.tool = Tool.Lasso; r.app.shell.popover = "lasso"; w.frames()
            for (n in listOf("New", "Add", "Remove")) assertTrue(w.has(n), n)
            w.click("Remove")
            assertEquals(LassoMode.Subtract, r.editor.tools.lassoMode)
            fun help() = w.nodes().any { n -> n.config.getOrNull(SemanticsProperties.Text)?.any { it.text.startsWith("New replaces the selection") } == true }
            assertTrue(!help(), "the explanation waits behind its i"); w.named("How this works").first().config[androidx.compose.ui.semantics.SemanticsActions.OnClick].action!!.invoke(); w.frames(); assertTrue(help())
        }
        kotlin.coroutines.coroutineContext.cancelChildren()
    }

    @Test
    fun selectionBarHasEveryActionByName() = runTest {
        val r = rig()
        show(r, 1200) { w ->
            r.addInk(); r.selectAll(w)
            for (n in barNames) assertTrue(w.has(n), "bar has $n")
            for (n in listOf("Cut", "Flip left to right", "Turn left", "Copy to page")) assertTrue(!w.has(n), "$n is not on the bar")
            w.click("More actions")
            for (n in listOf("Cut", "Duplicate", "Copy to page", "Select all")) assertTrue(w.has(n), "More has $n")
            assertTrue(!w.has("Change shape to") && !w.has("Text style"), "nothing for shapes or text with ink alone")
        }
        kotlin.coroutines.coroutineContext.cancelChildren()
    }

    @Test
    fun selectionButtonsActAndRedoUndo() = runTest {
        val r = rig()
        show(r, 1200) { w ->
            r.addInk(); r.selectAll(w)
            w.click("More actions"); w.click("Duplicate")
            assertEquals(2, r.editor.strokes(r.page).size)
            r.editor.undo(); w.frames()
            assertEquals(1, r.editor.strokes(r.page).size)
            r.selectAll(w)
            w.click("Copy")
            assertTrue(!InkClipboard.isEmpty)
            w.click("Delete selection")
            assertEquals(0, r.editor.strokes(r.page).size)
        }
        kotlin.coroutines.coroutineContext.cancelChildren()
    }

    @Test
    fun recolourAndMoveToPageOpenPanelsAndEscClosesThePanelFirst() = runTest {
        val r = rig()
        show(r, 1200) { w ->
            r.addInk(); r.selectAll(w)
            w.click("Recolour selection")
            assertNotNull(w.pane("Recolour"))
            assertTrue(r.editor.closeTopLayer()); w.frames()
            assertNull(w.pane("Recolour"), "Esc closes the panel")
            assertNotNull(r.editor.selection, "and keeps the selection")
            w.click("Transform")
            w.click("Move to page…")
            w.click("Page 2")
            assertEquals(0, r.editor.strokes(r.page).size)
            assertEquals(1, r.editor.strokes(r.editor.pages[1].id).size)
        }
        kotlin.coroutines.coroutineContext.cancelChildren()
    }

    @Test
    fun transformStaysOpenForSeveralTurnsAndEachIsAnUndoStep() = runTest {
        val r = rig()
        show(r, 1200) { w ->
            r.addInk(); r.selectAll(w)
            val before = r.editor.strokes(r.page).single().points.y(0)
            w.click("Transform")
            w.click("Turn right"); w.click("Turn right")
            assertNotNull(w.pane("Transform"), "the panel stays open")
            r.editor.undo(); r.editor.undo(); w.frames()
            assertEquals(before, r.editor.strokes(r.page).single().points.y(0), 0.01f)
        }
        kotlin.coroutines.coroutineContext.cancelChildren()
    }

    @Test
    fun theTextBarGoesBelowTheBoxWhenThereIsNoRoomAbove() {
        // Above when it fits, else below, else against the edge of the roomier side.
        // The bar covers nothing written when there is a free place, and stays where it is while that works.
        fun spot(now: Float = Float.NaN, full: (Float) -> Boolean) = textBarSpot(300f, 340f, 50f, 900f, 8f, 60f, now, full)
        assertEquals(242f, spot { false }); assertEquals(348f, spot { it < 290f }); assertEquals(68f, spot { it in 200f..400f }); assertEquals(842f, spot { it < 500f }); assertEquals(242f, spot { true }); assertEquals(348f, spot(348f) { false }); assertEquals(68f, spot(68f) { false })
        assertEquals(40f, textBarY(top = 100f, bottom = 130f, barH = 52f, areaH = 600f, margin = 8f))
        assertEquals(58f, textBarY(top = 20f, bottom = 50f, barH = 52f, areaH = 600f, margin = 8f))
        assertEquals(148f, textBarY(top = 20f, bottom = 180f, barH = 52f, areaH = 200f, margin = 8f))
        assertEquals(0f, textBarY(top = 50f, bottom = 190f, barH = 52f, areaH = 200f, margin = 8f))
    }

    @Test
    fun aTurnedWindowMovesTheBoxBackIntoViewWithRoomForItsBar() {
        // Fits: the box only moves far enough to be in view with the bar above it.
        assertEquals(0f, textBoxPan(top = 200f, bottom = 240f, barH = 52f, visibleH = 600f, margin = 8f))
        assertEquals(58f, textBoxPan(top = 10f, bottom = 50f, barH = 52f, visibleH = 600f, margin = 8f))
        assertEquals(-308f, textBoxPan(top = 600f, bottom = 640f, barH = 52f, visibleH = 340f, margin = 8f))
        // Too tall to fit under the bar: the end of the box stays in view.
        assertEquals(-168f, textBoxPan(top = 100f, bottom = 500f, barH = 52f, visibleH = 340f, margin = 8f))
    }

    @Test
    fun turningTheWindowMidEditKeepsTheTextAndPutsTheBarBesideTheBox() = runTest {
        val r = panelRig(pointer = "Finger")
        showPanels(r, 800, 1280, sizesViewport = true, virtualTime = true) {
            for (y in listOf(100f, 420f, 700f)) {
                r.editor.tools.tool = Tool.Text; pass(500)
                r.editor.onPageTool(Tool.Text, r.page, PageRect(100f, y, 300f, y + 30f), tap = false, x = 100f, y = y); pass(500)
                named("Text box").last().config[SemanticsActions.SetText].action!!.invoke(AnnotatedString("turn me")); frames()
                for ((w, h) in listOf(1280 to 800, 800 to 1280)) {
                    turn(w, h)
                    // The re-anchoring waits a moment for the page to take its new scale; this lets that wait run out.
                    pass(1000)
                    // Unclipped: a box scrolled out of view must not look like a box of no size.
                    val field = whole(named("Text box").last())
                    val bar = whole(pane("Text format")!!)
                    assertTrue(bar.bottom <= field.top + 1f || bar.top >= field.bottom - 1f, "y=$y ${w}x$h: the bar $bar covers the box $field")
                    assertTrue(field.top >= TOP_BAR_HEIGHT.value && field.bottom <= h && bar.top >= 0f && bar.bottom <= h, "y=$y ${w}x$h: both in view, box $field bar $bar")
                }
                click("Cancel")
            }
        }
        kotlin.coroutines.coroutineContext.cancelChildren()
    }

    @Test
    fun theTextBarIsOneRowWhenTheWindowIsWideEnough() = runTest {
        val r = rig()
        show(r, 1360, 800) { w ->
            r.add(text("t")); w.frames()
            r.startText(w, 90f, 405f)
            val tops = listOf("14 pt", "Bold", "Text colour", "Cancel", "Done").map { w.named(it).last().boundsInRoot.center.y }
            assertTrue(tops.max() - tops.min() < 8f, "one row: $tops")
        }
        kotlin.coroutines.coroutineContext.cancelChildren()
    }

    @Test
    fun shapesAndTextsBringTheirOwnActions() = runTest {
        val r = rig()
        show(r, 1200) { w ->
            r.add(box("a", ShapeType.entries.first { !it.line && it != ShapeType.Region })); r.selectAll(w)
            w.click("More actions")
            assertTrue(w.has("Change shape to") && w.has("Line and fill"))
            w.click("Change shape to")
            val other = ShapeType.entries.last { !it.line && it != ShapeType.Region }
            w.click(other.label)
            assertEquals(other.id, r.editor.state.element(r.page, "a")!!.shape)
            w.click("More actions")
            w.click("Line and fill")
            w.click("Dashed")
            assertEquals("dashed", r.editor.state.element(r.page, "a")!!.dash)

            r.editor.perform(listOf(Operation.RemoveElement(r.page, "a")))
            r.add(text("t")); r.selectAll(w)
            w.click("More actions")
            w.click("Text style")
            w.click("Bold")
            assertEquals(true, r.editor.state.element(r.page, "t")!!.bold)
        }
        kotlin.coroutines.coroutineContext.cancelChildren()
    }

    @Test
    fun aNarrowWindowMovesTheRestUnderMoreActions() = runTest {
        val r = rig(pointer = "Finger")
        show(r, 420, 800) { w ->
            r.addInk(); r.selectAll(w)
            val bar = w.paneBounds("Selection actions")
            assertTrue(bar.left >= 0f && bar.right <= 420f, "the bar fits ($bar)")
            assertTrue(w.has("Copy") && !w.has("Turn left"), "turns are not on the bar")
            w.click("Transform")
            for (n in listOf("Flip left to right", "Flip top to bottom", "Turn left", "Turn right")) assertTrue(w.has(n), "Transform has $n")
            assertTrue(w.has("Move to page…"), "Transform has Move to page")
            w.click("More actions")
            for (n in listOf("Copy to page", "Cut", "Select all")) assertTrue(w.has(n), "More has $n")
        }
        kotlin.coroutines.coroutineContext.cancelChildren()
    }

    @Test
    fun selectionBarAndPanelsHaveFingerSizeTargets() = runTest {
        val r = rig(pointer = "Finger")
        show(r, 1000, 700) { w ->
            r.addInk(); r.add(text("t")); r.selectAll(w)
            for (panel in listOf("Recolour selection", "Transform", "Move to page…", "More actions", "Text style")) {
                w.click(panel)
                for (n in w.nodes().filter { it.config.getOrNull(DsControlKey) != null }) {
                    assertTrue(n.size.height >= 44 && n.size.width >= 44, "'${n.config[DsControlKey]}' is ${n.size.width}x${n.size.height}")
                }
            }
        }
        kotlin.coroutines.coroutineContext.cancelChildren()
    }

    @Test
    fun leftHandedKeepsTheBarInsideThePageArea() = runTest {
        val r = rig(leftHanded = true)
        show(r, 1000) { w ->
            r.addInk(); r.selectAll(w)
            val bar = w.paneBounds("Selection actions")
            val strip = w.named("Pen").last().boundsInRoot
            assertTrue(bar.right <= strip.left, "the bar stays beside the strip on the right ($bar, strip $strip)")
        }
        kotlin.coroutines.coroutineContext.cancelChildren()
    }

    @Test
    fun pasteWithAnEmptyClipboardIsADisabledRowThatSaysWhy() = runTest {
        val r = rig()
        show(r, 1000) { w ->
            r.app.shell.pageContextAt = androidx.compose.ui.geometry.Offset(200f, 200f); w.frames()
            val paste = w.find("Paste") ?: error("no Paste")
            assertTrue(paste.config.contains(SemanticsProperties.Disabled))
            assertTrue(w.nodes().any { n -> n.config.getOrNull(SemanticsProperties.Text)?.any { it.text == "Nothing copied yet" } == true })
        }
        val acts = buildShellActions(ShellContext(r.app, r.editor, r.platform, r.app.shell))
        assertEquals("Nothing copied yet", acts.by("paste").disabledReason)
        for (id in listOf("copyToPage", "moveToPage", "showOriginalInk", "editInkText")) assertNotNull(acts.by(id).disabledReason, "$id needs a selection")
        kotlin.coroutines.coroutineContext.cancelChildren()
    }

    // ---- C. shapes ----

    @Test
    fun shapePopoverHasEveryShapeAndTheLineFillAndSnapGroups() = runTest {
        val r = rig()
        show(r, 1000) { w ->
            r.editor.tools.tool = Tool.Shape; r.app.shell.popover = "shape"; w.frames()
            for (type in ShapeType.entries.filter { it != ShapeType.Region }) assertTrue(w.has(type.label), type.label)
            assertEquals(11, ShapeType.entries.count { it != ShapeType.Region })
            assertTrue(!w.has(ShapeType.Region.label), "a filled area is made by Fill, not drawn")
            // A real grid: every tile is inside the popover and about as wide as the others.
            val pop = w.paneBounds("Shape")
            val tiles = ShapeType.entries.filter { it != ShapeType.Region }.map { w.named(it.label).last().boundsInRoot }
            for (t in tiles) assertTrue(t.left >= pop.left && t.right <= pop.right && t.width > 40f && kotlin.math.abs(t.width - tiles[0].width) < 2f, "tile $t in $pop")
            for (n in listOf("Line Black", "Line width in points, 0.5 to 40", "Solid", "Dashed", "Dotted", "No fill", "Light", "Soft", "Strong", "Solid", "More options")) {
                assertTrue(w.has(n) || w.nodes().any { w.name(it).startsWith(n) }, "has $n")
            }
            w.click("Ellipse"); assertEquals(ShapeType.Ellipse, r.editor.tools.shape.type)
            w.click("Dotted"); assertEquals("dotted", r.editor.tools.shape.dash)
            w.click("More options")
            for (n in listOf("Snap to angles", "Snap to other items", "Snap to grid", "Equal sides", "15°", "20")) assertTrue(w.has(n), "has $n")
            w.click("Snap to grid"); assertTrue(r.editor.tools.shape.snapGrid)
            assertTrue(r.editor.closeTopLayer()); w.frames()
            assertNull(r.app.shell.popover, "Esc closes the popover")
        }
        kotlin.coroutines.coroutineContext.cancelChildren()
    }

    @Test
    fun choosingATypeNeverChangesAPickedShape() = runTest {
        val r = rig()
        show(r, 1000) { w ->
            r.add(box("a", ShapeType.Rectangle)); r.selectAll(w)
            r.editor.tools.tool = Tool.Shape; w.frames()
            r.editor.selectAll(r.page); r.app.shell.popover = "shape"; w.frames()
            w.click("Star")
            assertEquals(ShapeType.Rectangle.id, r.editor.state.element(r.page, "a")!!.shape)
            assertEquals(ShapeType.Star, r.editor.tools.shape.type)
        }
        kotlin.coroutines.coroutineContext.cancelChildren()
    }

    @Test
    fun shapePopoverTargetsAreFingerSizeAndItStaysInTheWindowLeftHanded() = runTest {
        val r = rig(pointer = "Finger", leftHanded = true)
        r.app.settings.updateShelfEdge(ShelfEdge.Right)
        show(r, 1000, 700) { w ->
            r.editor.tools.tool = Tool.Shape; r.app.shell.popover = "shape"; w.frames()
            for (n in w.nodes().filter { it.config.getOrNull(DsControlKey) != null }) {
                assertTrue(n.size.height >= 44 && n.size.width >= 44, "'${n.config[DsControlKey]}' is ${n.size.width}x${n.size.height}")
            }
            val pop = w.paneBounds("Shape")
            assertTrue(pop.right <= w.named("Pen").last().boundsInRoot.left + 1f && pop.left >= 0f, "beside the strip on the right: $pop")
        }
        kotlin.coroutines.coroutineContext.cancelChildren()
    }

    // ---- D. text on the page ----

    private fun Rig.startText(w: Window, x: Float = 100f, y: Float = 100f) {
        editor.tools.tool = Tool.Text
        w.frames()
        editor.onPageTool(Tool.Text, page, PageRect(x, y, x + 200f, y + 30f), tap = false, x = x, y = y)
        w.frames()
    }

    private fun Window.pick(from: Int, to: Int) { find("Text box")!!.config[SemanticsActions.SetSelection].action!!.invoke(from, to, false); frames() }

    @Test
    fun wordsInATextBoxGetTheirOwnLookAndLinks() = runTest {
        val r = rig(); r.add(text("t").copy(text = "Read the green book today"))
        show(r, 1200) { w ->
            fun now() = r.editor.state.element(r.page, "t")!!
            r.editor.textDraft = TextDraft(r.page, now(), isNew = false); w.frames()
            w.pick(9, 14); w.click("Bold"); w.pick(15, 19); w.click("Link words"); w.click("Page 2"); w.type("Please read the green book today"); w.click("Done")
            assertEquals(listOf("Please read the " to false, "green" to true, " book today" to false), TextSpans.runs(now(), 0, 99).groupBy { it.bold to (it.from >= 21) }.values.map { l -> l.joinToString("") { it.text } to l[0].bold })
            assertEquals("book", TextSpans.runs(now(), 0, 99).single { it.link != null }.text); assertNull(now().bold)
            // One undo step for the whole edit; the words are tapped with any tool.
            r.editor.undo(); assertNull(now().spans); r.editor.redo()
            r.editor.tools.tool = Tool.Pen; w.frames(); w.click("Open link: page 2"); w.frames()
            // The whole box: a word that was bold on its own follows.
            r.editor.textDraft = TextDraft(r.page, now(), isNew = false); w.frames(); w.pick(3, 3); w.click("Bold"); w.click("Bold"); w.click("Done"); assertTrue(TextSpans.runs(now(), 0, 99).none { it.bold })
            // Without a selection there is nothing to link.
            r.editor.textDraft = TextDraft(r.page, now(), isNew = false); w.frames(); w.pick(2, 2); w.click("Link words"); assertTrue(w.nodes().any { n -> n.config.getOrNull(SemanticsProperties.Text)?.any { it.text.startsWith("Select the words") } == true }); w.click("Cancel")
        }
        kotlin.coroutines.coroutineContext.cancelChildren()
    }

    private fun Window.type(text: String) {
        val field = find("Text box") ?: error("no text box on the page")
        field.config[SemanticsActions.SetText].action!!.invoke(androidx.compose.ui.text.AnnotatedString(text)); frames()
    }

    private fun Rig.boxes() = editor.elements(page).filter { it.kind == ElementKind.Text.id }

    @Test
    fun aTextBoxIsTypedOnThePageWithABarAndIsOneUndoStep() = runTest {
        val r = rig()
        show(r, 1000) { w ->
            r.startText(w)
            for (n in listOf("Text box", "14 pt", "Bold", "Italic", "Underline", "Left", "No list", "Sans", "Text colour", "More text options", "Cancel", "Done")) assertTrue(w.has(n), "has $n")
            assertTrue(!w.has("Delete text box"), "nothing to delete in a new box")
            assertNull(w.pane("New text"), "no dialog in the new layout")
            w.type("Hello page")
            w.click("Bold")
            w.click("14 pt"); w.click("24 pt")
            w.click("Done")
            val box = r.boxes().single()
            assertEquals("Hello page", box.text); assertEquals(true, box.bold); assertEquals(24f, box.fontSize)
            assertNull(r.editor.textDraft); assertNull(r.editor.textEditing)
            assertEquals(24f, r.app.settings.insert.textSize, "the next box starts the same")
            assertTrue(r.app.settings.textStyle.bold)
            r.editor.undo(); w.frames()
            assertTrue(r.boxes().isEmpty(), "one undo step")
            r.editor.redo(); w.frames()
            assertEquals("Hello page", r.boxes().single().text)
        }
        kotlin.coroutines.coroutineContext.cancelChildren()
    }

    @Test
    fun aToDoListIsTypedTickedAndChangedBackWithoutShowingItsMarks() = runTest {
        val r = rig()
        show(r, 1000) { w ->
            fun shown() = w.find("Text box")!!.config[SemanticsProperties.EditableText].text
            r.startText(w)
            w.click("No list"); w.click("To-do")
            w.type("milk\nbread")
            assertTrue(w.has("Tick item 1") && w.has("Tick item 2"))
            w.click("Tick item 2")
            assertTrue(w.has("Clear item 2"))
            w.click("Done")
            val box = r.boxes().single()
            assertEquals("milk\n[x] bread", box.text)
            assertEquals(Checklist.LIST, box.list)
            assertEquals(Checklist.LIST, TextStyleConfig.decode(r.app.settings.textStyle.encode()).list, "the next box starts as a to-do list, also after a restart")
            // Opened again the marks do not show, and another kind of list keeps only the words.
            r.startText(w, box.x + 60f, box.y + 6f)
            assertEquals("milk\nbread", shown())
            w.click("To-do"); w.click("• List"); w.click("Done")
            assertEquals("milk\nbread" to "bullet", r.boxes().single().let { it.text to it.list })
        }
        kotlin.coroutines.coroutineContext.cancelChildren()
    }

    @Test
    fun aToDoBoxIsTickedWithAnyToolInHand() = runTest {
        val r = rig()
        show(r, 1000) { w ->
            r.editor.textRowsOf = { e -> app.anotelly.core.model.TextLines.layout(e) { it.length * 7f } }
            r.editor.perform(listOf(app.anotelly.core.model.oplog.Operation.PutElement(r.page, text("t").copy(text = "milk\n[x] bread", list = Checklist.LIST, w = 160f, h = 60f)))); w.frames()
            for (tool in listOf(Tool.Pen, Tool.Eraser, Tool.Lasso, Tool.Laser)) {
                r.editor.tools.tool = tool; w.frames(); val before = r.boxes().single().text; assertTrue(w.has("milk"))
                w.click("milk"); assertEquals(!Checklist.done(before!!)[0], Checklist.done(r.boxes().single().text!!)[0], "$tool"); assertTrue(Checklist.done(r.boxes().single().text!!)[1]); r.editor.undo(); w.frames(); assertEquals(before, r.boxes().single().text)
            }
            r.editor.perform(listOf(app.anotelly.core.model.oplog.Operation.PutElement(r.page, r.boxes().single().copy(locked = true)))); w.frames(); assertTrue(!w.has("milk"), "a locked list is not ticked by accident")
        }
        kotlin.coroutines.coroutineContext.cancelChildren()
    }

    @Test
    fun aTapOnTheBoxTicksOneItemAtEveryZoomAndTurnAndATapOnTheWordsEdits() = runTest {
        val r = rig()
        show(r, 1000) { w ->
            // The page canvas measures text in the app; this stand-in canvas does not.
            r.editor.textRowsOf = { e -> app.anotelly.core.model.TextLines.layout(e) { it.length * 7f } }
            val base = text("t").copy(text = "one\ntwo words that wrap on to a second line of the box\nthree", list = Checklist.LIST, w = 120f, h = 150f)
            for ((zoom, turn) in listOf(1f to 0f, 3f to 0.6f, 0.4f to 1.5707964f)) {
                r.editor.viewport.zoomTo(zoom); w.frames()
                val e = base.copy(rotation = turn)
                r.editor.perform(listOf(app.anotelly.core.model.oplog.Operation.PutElement(r.page, e))); w.frames()
                val rows = r.editor.textRowsOf!!(e)
                val row = rows.indexOfFirst { it.paragraph == 2 }
                assertTrue(row > 2, "the second item wraps")
                val b = app.anotelly.core.model.TextLines.checkBox(e, row)
                // The middle of the third box, turned with the text box.
                val dx = (b.left + b.right) / 2 - e.w / 2; val dy = (b.top + b.bottom) / 2 - e.h / 2
                val x = e.centerX + dx * kotlin.math.cos(turn) - dy * kotlin.math.sin(turn)
                val y = e.centerY + dx * kotlin.math.sin(turn) + dy * kotlin.math.cos(turn)
                fun tap(px: Float, py: Float) { r.editor.onPageTool(Tool.Text, r.page, app.anotelly.core.model.Rect(px, py, px, py), true, px, py, 1f / zoom); w.frames() }
                val steps = r.editor.undoCount
                tap(x, y)
                assertEquals(listOf(false, false, true), Checklist.done(r.boxes().single().text!!).toList(), "zoom $zoom turn $turn")
                assertNull(r.editor.textDraft, "ticking does not start typing")
                assertEquals(steps + 1, r.editor.undoCount)
                tap(x, y)
                assertEquals(e.text, r.boxes().single().text)
                r.editor.undo(); r.editor.undo(); w.frames()
                assertEquals(e.text, r.boxes().single().text)
            }
            r.editor.viewport.zoomTo(1f); w.frames()
            r.editor.perform(listOf(app.anotelly.core.model.oplog.Operation.PutElement(r.page, base.copy(locked = true)))); w.frames()
            val locked = r.boxes().single()
            val b = app.anotelly.core.model.TextLines.checkBox(locked, 0)
            assertTrue(!r.editor.tickAt(r.page, locked, locked.x + b.left + 2f, locked.y + b.top + 2f), "a locked box does not tick")
        }
        kotlin.coroutines.coroutineContext.cancelChildren()
    }

    @Test
    fun everyWayOfLeavingKeepsTheTextExceptCancel() = runTest {
        val r = rig()
        show(r, 1000) { w ->
            r.startText(w); w.type("by escape"); assertTrue(r.editor.closeTopLayer()); w.frames()
            assertNull(r.editor.textDraft)
            r.startText(w, y = 200f); w.type("by another box")
            r.startText(w, y = 300f)
            assertEquals(2, r.boxes().size, "the first two are kept")
            w.type("by another tool"); r.editor.tools.tool = Tool.Pen; w.frames()
            assertNull(r.editor.textDraft)
            r.startText(w, y = 400f); w.type("dropped"); w.click("Cancel")
            assertEquals(listOf("by escape", "by another box", "by another tool"), r.boxes().map { it.text })
            r.startText(w, y = 500f); w.click("Done")
            assertEquals(3, r.boxes().size, "an empty box is not stored")
            r.startText(w, y = 600f); w.type("by leaving")
            r.app.closeNotebook(); w.frames()
            assertEquals("by leaving", r.boxes().last().text)
        }
        kotlin.coroutines.coroutineContext.cancelChildren()
    }

    @Test
    fun anExistingBoxCanBeChangedEmptiedOrDeletedAndAnUntouchedOneAddsNoUndoStep() = runTest {
        val r = rig()
        show(r, 1000) { w ->
            r.add(text("t")); w.frames()
            r.startText(w, 90f, 405f)
            assertTrue(w.has("Delete text box"))
            assertEquals("t", r.editor.textEditing, "the page does not draw the box being typed")
            w.click("Done")
            r.editor.undo(); w.frames()
            assertTrue(r.boxes().isEmpty(), "the untouched edit added no step: this undo removed the box itself")
            r.editor.redo(); w.frames()
            r.startText(w, 90f, 405f); w.click("Delete text box")
            assertTrue(r.boxes().isEmpty())
            r.editor.undo(); w.frames()
            r.startText(w, 90f, 405f); w.type(""); w.click("Done")
            assertTrue(r.boxes().isEmpty(), "an emptied box is removed")
        }
        kotlin.coroutines.coroutineContext.cancelChildren()
    }

    @Test
    fun theFieldSitsOnTheBoxAtEveryZoomAndTheBarHasFingerTargets() = runTest {
        val r = rig(pointer = "Finger")
        show(r, 1000, 700) { w ->
            for (zoom in listOf(1f, 2.5f, 0.6f)) {
                r.editor.viewport.zoomTo(zoom); w.frames()
                r.startText(w)
                val vp = r.editor.viewport
                val i = vp.layout.indexOf(r.page)
                val field = w.find("Text box")!!
                assertEquals(200f * vp.scale, field.size.width.toFloat(), 2f, "the field is as wide as the box at zoom $zoom")
                for (n in w.nodes().filter { it.config.getOrNull(DsControlKey) != null }) {
                    assertTrue(n.size.height >= 44 && n.size.width >= 44, "'${n.config[DsControlKey]}' is ${n.size.width}x${n.size.height}")
                }
                assertTrue(i >= 0)
                w.click("Cancel")
            }
        }
        kotlin.coroutines.coroutineContext.cancelChildren()
    }

    @Test
    fun everyButtonOfTheTextBarStaysInsideTheBarAndTheWindow() = runTest {
        for ((pointer, width) in listOf("Mouse" to 820, "Mouse" to 1360, "Finger" to 1000, "Finger" to 420)) {
            val r = rig(pointer = pointer)
            show(r, width, 700) { w ->
                r.add(text("t")); w.frames()
                r.startText(w, 90f, 405f)
                val card = w.paneBounds("Text format")
                assertTrue(card.left >= 0f && card.right <= width, "$pointer $width: the bar is inside the window ($card)")
                for (n in listOf("14 pt", "Bold", "Italic", "Underline", "Left", "No list", "Sans", "Text colour", "More text options", "Delete text box", "Cancel", "Done")) {
                    val node = w.named(n).last()
                    val b = node.boundsInRoot
                    assertTrue(b.left >= card.left - 1f && b.right <= card.right + 1f && b.width >= node.size.width - 1f, "$pointer $width: '$n' is whole ($b in $card)")
                }
            }
        }
        kotlin.coroutines.coroutineContext.cancelChildren()
    }

    @Test
    fun textPopoverHoldsTheDefaultsForTheNextBox() = runTest {
        val r = rig()
        show(r, 1000) { w ->
            r.editor.tools.tool = Tool.Text; r.app.shell.popover = "text"; w.frames()
            for (n in listOf("10 pt", "32 pt", "Text Black", "Bold", "Italic", "Underline", "Centre", "• List", "Serif", "Hand", "More options")) assertTrue(w.has(n), "has $n")
            w.click("18 pt"); w.click("Italic"); w.click("Mono")
            w.click("More options"); w.click("1.5×"); w.click("Background ${app.anotelly.core.ui.design.ColorNames.nameOf(TEXT_BACKGROUNDS[0])}")
            assertEquals(18f, r.editor.tools.textSize)
            val st = r.app.settings.textStyle
            assertEquals(Triple(true, "mono", 1.5f), Triple(st.italic, st.family, st.lineGap))
            assertEquals(TEXT_BACKGROUNDS[0], st.fill)
            assertEquals(18f, r.app.settings.insert.textSize)
            r.app.shell.popover = null; w.frames()
            r.startText(w)
            for (n in listOf("18 pt", "Mono")) assertTrue(w.has(n), "a new box starts with $n")
        }
        kotlin.coroutines.coroutineContext.cancelChildren()
    }

    // ---- E. insert and fill ----

    @Test
    fun insertPopoverHasPictureTheStickerGridWithNamesAndTheRest() = runTest {
        val r = rig()
        show(r, 1000) { w ->
            r.app.shell.popover = "insert"; w.frames()
            for (set in Stickers.StickerSet.entries) {
                w.click(set.label)
                for (st in Stickers.all.filter { it.set == set }) assertTrue(w.has(st.label), st.label)
            }
            w.click(Stickers.StickerSet.Marks.label)
            for (n in listOf("Insert picture", "Recall tape", "Flashcard card", "Add page")) assertTrue(w.has(n), "has $n")
            val colour = Stickers.colors[1]
            w.click("Sticker ${app.anotelly.core.ui.design.ColorNames.nameOf(colour)}")
            assertEquals("insert", r.app.shell.popover, "a colour keeps the popover open")
            w.click("Feelings"); w.click("Heart")
            assertNull(r.app.shell.popover)
            assertEquals(Tool.Sticker, r.editor.tools.tool)
            assertEquals("heart" to colour, r.app.settings.insert.sticker to r.app.settings.insert.stickerColor, "saved")
        }
        kotlin.coroutines.coroutineContext.cancelChildren()
    }

    @Test
    fun fillOpensFromMoreToolsAndHoldsEveryBucketSetting() = runTest {
        val r = rig()
        show(r, 1000) { w ->
            r.app.shell.popover = "moreTools"; w.frames()
            w.click("Fill")
            assertEquals("fill", r.app.shell.popover)
            assertEquals(Tool.Bucket, r.editor.tools.tool)
            for (n in listOf("Fill Black", "Light", "Soft", "Strong", "Solid", "Off", "Small", "Medium", "Large", "More options")) assertTrue(w.has(n), "has $n")
            w.click("Large"); assertEquals(BucketConfig.GAPS.last().first, r.editor.tools.bucket.gap)
            w.click("More options")
            w.click("Page edge closes an area"); assertTrue(r.editor.tools.bucket.pageEdge)
            for (n in listOf("Closed shapes", "Loops of ink")) assertTrue(w.has(n), "has $n")
            assertTrue(r.editor.closeTopLayer()); w.frames()
            assertNull(r.app.shell.popover)
        }
        kotlin.coroutines.coroutineContext.cancelChildren()
    }

    @Test
    fun aClosedShapeCanBeFilledFromItsSelectionBarAndALineCannot() = runTest {
        val r = rig()
        show(r, 1200) { w ->
            r.add(box("a", ShapeType.Rectangle)); r.selectAll(w)
            w.click("More actions")
            w.click("Fill")
            w.click("Fill Black")
            assertTrue((r.editor.state.element(r.page, "a")!!.fill ?: 0) != 0)
            r.editor.undo(); w.frames()
            assertNull(r.editor.state.element(r.page, "a")!!.fill)
            r.editor.perform(listOf(Operation.RemoveElement(r.page, "a")))
            r.add(box("l", ShapeType.Line)); r.selectAll(w)
            w.click("More actions")
            assertTrue(!w.has("Fill"), "a line has nothing to fill")
        }
        kotlin.coroutines.coroutineContext.cancelChildren()
    }

    @Test
    fun insertAndFillPopoversHaveFingerSizeTargetsAndWorkLeftHanded() = runTest {
        val r = rig(pointer = "Finger", leftHanded = true)
        r.app.settings.updateShelfEdge(ShelfEdge.Right)
        show(r, 1000, 700) { w ->
            for ((id, tool, title) in listOf(Triple("insert", Tool.Sticker, "Insert"), Triple("fill", Tool.Bucket, "More tools"))) {
                r.editor.tools.tool = tool; r.app.shell.popover = id; w.frames()
                for (n in w.nodes().filter { it.config.getOrNull(DsControlKey) != null }) {
                    assertTrue(n.size.height >= 44 && n.size.width >= 44, "$id: '${n.config[DsControlKey]}' is ${n.size.width}x${n.size.height}")
                }
                val pop = w.paneBounds(title)
                assertTrue(pop.right <= w.named("Pen").last().boundsInRoot.left + 1f && pop.left >= 0f, "$id beside the strip on the right: $pop")
            }
        }
        kotlin.coroutines.coroutineContext.cancelChildren()
    }
}
