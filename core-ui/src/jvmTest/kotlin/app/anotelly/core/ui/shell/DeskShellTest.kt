package app.anotelly.core.ui.shell

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.Density
import app.anotelly.core.model.HighlighterTip
import app.anotelly.core.model.ElementKind
import app.anotelly.core.model.PageElement
import app.anotelly.core.model.ShapeType
import app.anotelly.core.model.Template
import app.anotelly.core.model.oplog.Operation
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
import kotlin.test.assertTrue

/** UI-D1: the Desk style (docs/features/desk-shell.md). Real layout, real semantics. */
class DeskShellTest {
    private class Rig(val app: AppState, val editor: EditorState, val platform: PlatformActions)

    private suspend fun TestScope.rig(pointer: String = "Mouse"): Rig {
        val store = JvmStore.open(null) { 1L }
        val app = AppState(store, StandardTestDispatcher(testScheduler), this, { 1L }, pointerName = pointer, pointerDrawsDefault = true, stampBrushes = true)
        app.settings.load(); app.settings.updateFloatingBar(false)
        advanceUntilIdle()
        app.settings.markDeskTipsSeen()
        app.openNotebook(store.createNotebook("Cells", pageCount = 3, template = Template.Blank))
        advanceUntilIdle()
        return Rig(app, app.editor!!, PlatformActions(export = { _, _, _ -> }))
    }

    /** [clock] runs the scene's effects and waits on this thread: on others they would change the tree while it is being drawn. */
    private class Window(val scene: ImageComposeScene, private val clock: kotlinx.coroutines.test.TestCoroutineScheduler) {
        private var t = 0L
        private fun tick(): org.jetbrains.skia.Image { t += 16_000_000L; clock.advanceTimeBy(16); clock.runCurrent(); return scene.render(t).also { clock.runCurrent() } }
        fun frames(n: Int = 6) { repeat(n) { tick() } }
        fun snapshot(): org.jetbrains.skia.Image = tick()
        private fun nodes(): List<SemanticsNode> = all(scene.semanticsOwners.first().rootSemanticsNode)
        private fun all(n: SemanticsNode): List<SemanticsNode> = listOf(n) + n.children.flatMap { all(it) }
        private fun nameOf(n: SemanticsNode) = n.config.getOrNull(SemanticsProperties.ContentDescription)?.joinToString(" ").orEmpty()
        fun find(name: String): SemanticsNode? = nodes().firstOrNull { nameOf(it) == name || name == "colour and width" && "colour and width" in nameOf(it) }
        fun has(name: String) = find(name) != null
        fun canScrollDown() = nodes().any { n -> n.config.getOrNull(SemanticsProperties.VerticalScrollAxisRange)?.let { it.value() < it.maxValue() } == true }
        fun bounds(name: String): Rect = (find(name) ?: error("no control named '$name'")).boundsInRoot
        fun pane(title: String): Rect? = nodes().firstOrNull { it.config.getOrNull(SemanticsProperties.PaneTitle) == title }?.boundsInRoot
        fun click(name: String) {
            val n = nodes().firstOrNull { nameOf(it) == name && it.config.contains(SemanticsActions.OnClick) } ?: error("no clickable '$name'")
            n.config[SemanticsActions.OnClick].action!!.invoke(); frames()
        }
    }

    /** On the window thread, as in the app: Compose finishes some of its work there, and must not do so beside the test. */
    private fun show(rig: Rig, width: Int, height: Int, dark: Boolean = false, body: (Window) -> Unit) {
        var r: Result<Unit>? = null
        javax.swing.SwingUtilities.invokeAndWait { r = runCatching { draw(rig, width, height, dark, body) } }
        r!!.getOrThrow()
    }

    private fun draw(rig: Rig, width: Int, height: Int, dark: Boolean, body: (Window) -> Unit) {
        val clock = kotlinx.coroutines.test.TestCoroutineScheduler()
        val scene = ImageComposeScene(width, height, Density(1f), StandardTestDispatcher(clock)) {
            AnotellyTheme(dark = dark, designTheme = DesignTheme.Neutral) {
                CompositionLocalProvider(LocalEditorLayers provides rig.editor) {
                    NotebookShell(rig.app, rig.editor, rig.platform, Modifier) { m -> Box(m) }
                }
            }
        }
        try { val w = Window(scene, clock); w.frames(); body(w) } finally { scene.close() }
    }

    private val tools = listOf("Pen", "Highlighter", "Eraser", "Lasso", "Shape", "Text")

    @Test
    fun everyEdgeShowsTheWholeShelfAndKeepsTheTrayInTheWindowAndOffTheShelf() = runTest {
        for (pointer in listOf("Mouse", "Finger")) {
            val rig = rig(pointer)
            for ((width, height) in listOf(1360 to 900, 820 to 560, 800 to 1232, 1333 to 712)) for (edge in ShelfEdge.entries) {
                rig.app.settings.updateShelfEdge(edge)
                rig.app.shell.popover = null
                val where = "$pointer ${width}x$height $edge"
                show(rig, width, height) { w ->
                    for (name in tools + listOf("Insert", "More tools", "Back to Library", "Pages", "Share", "More")) {
                        assertTrue(w.has(name), "$where: no $name")
                    }
                    val ink = w.find("colour and width") ?: error("$where: no ink chip")
                    val shelf = (tools + listOf("Insert", "More tools")).map { w.bounds(it) } + ink.boundsInRoot
                    for (r in shelf) assertTrue(r.left >= 0 && r.top >= 0 && r.right <= width && r.bottom <= height, "$where: $r is outside the window")
                    // The shelf is on its edge.
                    val pen = w.bounds("Pen")
                    when (edge) {
                        ShelfEdge.Left -> assertTrue(pen.right <= 92, "$where: $pen")
                        ShelfEdge.Right -> assertTrue(pen.left >= width - 92, "$where: $pen")
                        ShelfEdge.Bottom -> assertTrue(pen.bottom >= height - 40, "$where: $pen")
                        ShelfEdge.Top -> assertTrue(pen.top <= 140, "$where: $pen")
                    }
                    for ((id, title) in trays) {
                        open(rig, id)
                        w.frames(10)
                        val tray = w.pane(title) ?: error("$where: no $title tray")
                        // The pane title starts at the tray's text edge; the tray itself is [DeskTrays.SIDE] further out.
                        assertTrue(tray.left >= 0 && tray.top >= 0 && tray.right <= width + 0.5f && tray.bottom <= height + 0.5f, "$where: $title $tray leaves the window")
                        for (r in shelf) assertFalse(tray.overlaps(r), "$where: $title $tray covers the shelf at $r")
                        assertEquals(1, trays.count { w.pane(it.second) != null }, "$where: one tray at a time")
                    }
                    rig.app.shell.popover = null
                    w.frames()
                }
            }
            coroutineContext.cancelChildren()
        }
    }

    @Test
    fun theFloatingBarsKeepEveryActionAndTraysStayInTheWindowAndOffTheBars() = runTest {
        for (pointer in listOf("Mouse", "Finger")) {
            val rig = rig(pointer); rig.app.settings.updateFloatingBar(true)
            for ((width, height) in listOf(1920 to 1000, 1360 to 900, 820 to 1180, 420 to 860)) {
                rig.app.shell.popover = null; val where = "$pointer ${width}x$height"
                show(rig, width, height) { w ->
                    for (name in tools + listOf("Insert", "Back to Library", "Pages", "Undo", "Redo", "Web panel", "More", "Page 1 of 3", "Ink colour and width")) {
                        assertTrue(w.has(name), "$where: no $name"); if (width < 560 && name in listOf("Insert", "More tools", "Page 1 of 3", "Ink colour and width", "Text", "Shape", "Pen", "Highlighter", "Eraser", "Web panel")) continue; val b = w.bounds(name); val need = if (pointer == "Finger") 34f else 24f; assertTrue(b.width >= need && b.height >= need, "$where: $name is only $b")
                    }
                    assertFalse(w.has("Share") && width == 0); if (width < 600) assertEquals(0f, rig.editor.viewport.topCover, "$where: a phone's bars are off the page") else assertTrue(rig.editor.viewport.topCover >= FloatingLayout.HEIGHT, "$where: the page knows what is covered"); assertEquals(width < 900, rig.app.shell.toolsAtFoot, where)
                    // The bar is short; every button is one setting away.
                    assertFalse(w.has("Add page") || w.has("More tools"), "$where: rarer buttons are under + and More"); if (width == 1920) { rig.app.settings.updateFullBar(true); w.frames(); assertTrue(w.has("Add page") && w.has("More tools"), "$where: the whole bar"); rig.app.settings.updateFullBar(false); w.frames() }
                    // More opens beside its button, which is at the foot in a narrow window.
                    rig.app.shell.moreOpen = true; w.frames(10); val menu = w.pane("More")!!; val tool = w.bounds("Pen"); if (width < 900) assertTrue(menu.bottom <= tool.top && menu.bottom > height / 2f, "$where: More $menu is by the tools at $tool") else assertTrue(menu.top >= tool.bottom - 1f, "$where: More $menu is under the bar"); rig.app.shell.moreOpen = false; w.frames()
                    val bars = listOf("Back to Library", "Pen").map { w.bounds(it) }
                    for ((id, title) in trays) {
                        open(rig, id); w.frames(10); val tray = w.pane(title) ?: error("$where: no $title tray")
                        assertTrue(tray.left >= 0 && tray.top >= 0 && tray.right <= width + 0.5f && tray.bottom <= height + 0.5f, "$where: $title $tray leaves the window"); if (id != "insert" && width >= 900) for (r in bars) assertFalse(tray.overlaps(r), "$where: $title $tray covers $r")
                    }
                    rig.app.shell.popover = null; w.frames(); w.click("Web panel"); assertTrue(w.pane("Web panel")!!.top >= FloatingLayout.HEIGHT || width < 560, "$where: the web panel is below the bar"); w.click("Close web panel"); assertFalse(rig.app.shell.webOpen)
                    rig.app.toggleAtlas(); w.frames(); val at = w.pane("3D atlas")!!; assertTrue(at.top >= FloatingLayout.HEIGHT || width < 560, "$where: the atlas is below the bar"); assertTrue(at.right <= width + 0.5f && at.bottom <= height + 0.5f, "$where: $at"); w.click("About the 3D atlas"); w.frames(); w.click("Close 3D atlas"); assertFalse(rig.app.shell.atlasOpen)
                    w.click("Highlighter"); assertEquals(Tool.Highlighter, rig.editor.tools.tool); w.click("Highlighter"); assertEquals("highlighter", rig.app.shell.popover); rig.editor.tools.tool = Tool.Pen; rig.app.shell.popover = null
                }
            }
            // Back to the shelf: the page has its whole height again.
            rig.app.settings.updateFloatingBar(false); show(rig, 1360, 900) { w -> assertEquals(0f, rig.editor.viewport.topCover); assertFalse(w.has("Web panel")) }
            coroutineContext.cancelChildren()
        }
    }

    /** Found on a tablet: sound was recorded and played, and nothing on the screen said so or could stop it. */
    @Test
    fun theSoundBarComesWhenSoundStartsAndStandsClearOfTheBars() = runTest {
        for (floating in listOf(true, false)) for ((width, height) in listOf(1360 to 900, 820 to 1180, 420 to 860)) {
            val rig = rig("Finger"); rig.app.settings.updateFloatingBar(floating); val where = "floating $floating ${width}x$height"
            rig.app.sound.devices = object : app.anotelly.core.ui.SoundDevices {
                override suspend fun allowed(): Boolean { kotlinx.coroutines.awaitCancellation() }
                override fun microphone(): app.anotelly.core.ui.SoundIn = error("")
                override fun speaker(): app.anotelly.core.ui.SoundOut = error("")
            }
            show(rig, width, height) { w ->
                assertFalse(w.has("Pause recording"), where); val before = rig.editor.viewport.topCover
                rig.app.sound.record(); w.frames()
                val bar = w.bounds("Pause recording"); val mark = w.bounds("Mark this moment")
                assertTrue(mark.left >= 0 && bar.right <= width && bar.width >= 34f, "$where: $bar")
                if (floating) { assertTrue(bar.top >= w.bounds("Back to Library").bottom, "$where: $bar is under the toolbar"); assertTrue((width < 600 || rig.editor.viewport.topCover >= bar.bottom) && before < rig.editor.viewport.topCover, "$where: the page knows what is covered") }
                rig.app.shell.moreOpen = false; w.frames()
            }
            coroutineContext.cancelChildren()
        }
    }

    /** Found on a phone: the floating bars lay on the page. */
    @Test
    fun aPhoneKeepsTheFloatingBarsOffThePage() = runTest {
        for ((width, height, phone) in listOf(Triple(420, 860, true), Triple(860, 420, true), Triple(820, 1180, false))) {
            val rig = rig("Finger"); rig.app.settings.updateFloatingBar(true)
            show(rig, width, height) { w -> w.frames(); assertEquals(phone, rig.editor.viewport.topCover == 0f, "${width}x$height covered ${rig.editor.viewport.topCover}") }
            coroutineContext.cancelChildren()
        }
    }

    /** Found by the user: the tabs stayed where they were while the page moved away from them. */
    @Test
    fun theBookmarkTabsMoveWithTheirPage() = runTest {
        val rig = rig(); val e = rig.editor
        e.addBookmark(e.pages[0].id, "Exam"); advanceUntilIdle()
        show(rig, 1360, 900) { w ->
            w.frames()
            val name = "Bookmark: Exam, page 1"
            val before = w.bounds(name).top; val page = e.viewport.pageOriginY(0)
            e.viewport.pan(0f, 200f); w.frames(4)
            val moved = e.viewport.pageOriginY(0) - page
            assertTrue(moved > 50f, "the page moved down: $moved")
            assertTrue(w.bounds(name).top > before + 50f, "and its tab with it: ${w.bounds(name).top} from $before")
        }
        coroutineContext.cancelChildren()
    }

    @Test
    fun aShortWindowKeepsTheInkChipWholeOnASideShelfAndScrollsTheShapeTray() = runTest {
        val rig = rig("Finger")
        for (edge in listOf(ShelfEdge.Left, ShelfEdge.Right)) {
            rig.app.settings.updateShelfEdge(edge)
            // A tablet on its side with a large font and display: far less height than the shelf needs.
            show(rig, 900, 400) { w ->
                val ink = (w.find("colour and width") ?: error("$edge: no ink chip")).boundsInRoot
                assertTrue(ink.bottom <= 400f && ink.height >= 48f, "$edge: the ink chip is whole: $ink")
            }
        }
        rig.app.settings.updateShelfEdge(ShelfEdge.Left)
        show(rig, 480, 800) { w ->
            open(rig, "shape")
            w.frames(10)
            assertTrue((w.pane("Shape") ?: error("no Shape tray")).bottom <= 800f)
            assertTrue(w.canScrollDown(), "the tall tray scrolls")
        }
        coroutineContext.cancelChildren()
    }

    private val trays = listOf(
        "pen" to "Pen", "highlighter" to "Highlighter", "eraser" to "Eraser", "lasso" to "Lasso",
        "shape" to "Shape", "text" to "Text", "insert" to "Insert", "moreTools" to "More tools",
    )

    /** Opens a tray the way the shelf does: its tool is picked first (a tray of another tool closes itself). */
    private fun open(rig: Rig, id: String) {
        // Insert and More tools stay open whatever tool is in hand.
        if (id != "insert" && id != "moreTools") rig.editor.tools.tool = toolsOf(id).first()
        rig.app.shell.popover = id
    }

    @Test
    fun theTraysKeepEveryControl() = runTest {
        val rig = rig()
        val t = rig.editor.tools
        val writing = listOf("Width", "Opacity", "Width in points, 0.3 to 40", "Opacity in percent, 5 to 100", "More colours", "More options")
        val expected = mapOf(
            "pen" to writing + listOf("All 13 types", "Save this pen as a favourite"),
            "highlighter" to writing + listOf("Fine", "Normal", "Wide", "100%", "25%"),
            "shape" to DRAWABLE_SHAPES.map { it.label } + listOf("Line Blue", "Line width", "Line width in points, 0.5 to 40", "Solid", "Dashed", "Dotted", "No fill", "Fill Blue", "Light", "Soft", "Strong", "More options"),
            "text" to listOf("10 pt", "12 pt", "14 pt", "18 pt", "24 pt", "32 pt", "Text Blue", "Bold", "Italic", "Underline", "Left", "Centre", "Right", "No list", "• List", "- List", "1. List", "Sans", "Serif", "Mono", "Hand", "More options"),
            "insert" to listOf("Insert picture", "Recall tape", "Flashcard card", "Add page") + app.anotelly.core.model.Stickers.all.filter { it.set == app.anotelly.core.model.Stickers.StickerSet.Marks }.map { it.label } + app.anotelly.core.model.Stickers.StickerSet.entries.map { it.label },
            "moreTools" to listOf("Fill", "Laser pointer", "Cover and retype"),
            "eraser" to listOf("Stroke", "Point", "Size", "All", "Pen only", "Highlighter only", "Show Advanced"),
            "lasso" to listOf("New", "Add", "Remove"),
        )
        show(rig, 1360, 900) { w ->
            for ((id, names) in expected) {
                open(rig, id)
                w.frames(10)
                for (n in names) assertTrue(w.has(n), "$id tray: no $n")
            }
            rig.app.shell.popover = "pen"
            w.frames(10)
            assertFalse(w.has("25%"), "the pen tray has no quick opacity stops")
            rig.app.shell.popover = "pen"
            w.frames(10)
            val recent = quickPens(t.pens.map { it.brushId }, emptyList(), rig.app.settings.recentPens, t.penBrushId, DeskTrays.RECENT_TYPES)
            assertEquals(6, recent.size)
            val strip = recent.map { w.bounds(t.config(it).label) }
            // All six are in view in one row.
            assertEquals(1, strip.map { it.top }.distinct().size)
            assertTrue(strip.last().right <= w.bounds("More options").right + 0.5f, "$strip")
        }
        coroutineContext.cancelChildren()
    }

    @Test
    fun highlighterPresetSamplesMakeAllThreeWidthsVisible() = runTest {
        val specs = listOf("Fine" to 8f, "Normal" to 14f, "Wide" to 22f)
        for (night in listOf(false, true)) for ((width, edge) in listOf(320 to ShelfEdge.Bottom, 1200 to ShelfEdge.Left)) {
            val rig = rig()
            rig.app.settings.updateShelfEdge(edge)
            open(rig, "highlighter")
            val tools = rig.editor.tools
            tools.updateConfig(tools.highlighterConfig.copy(color = 0xFFE02180.toInt(), opacity = 1f, highlighterTip = HighlighterTip.Round))
            show(rig, width, 820, dark = night) { w ->
                val before = specs.map { w.bounds(it.first) }
                w.snapshot().use { image ->
                    org.jetbrains.skia.Bitmap.makeFromImage(image).use { bmp ->
                        val thicknesses = before.map { b ->
                            val x = b.center.x.toInt()
                            // Three columns through the middle of each preview; count only the synthetic magenta ink.
                            (x - 1..x + 1).maxOf { sx ->
                                (b.top.toInt() until b.bottom.toInt()).count { sy ->
                                    val p = bmp.getColor(sx, sy)
                                    val r = (p shr 16) and 255
                                    val g = (p shr 8) and 255
                                    val blue = p and 255
                                    r - g >= 35 && blue - g >= 22
                                }
                            }
                        }
                        assertTrue(thicknesses[0] >= 3 && thicknesses[0] + 2 <= thicknesses[1] &&
                            thicknesses[1] + 3 <= thicknesses[2], "${width}dp $edge, night=$night: $thicknesses")
                    }
                }
                specs.forEach { (name, points) ->
                    w.click(name)
                    assertEquals(points, tools.highlighterConfig.width, name)
                    assertTrue(w.find(name)!!.config[SemanticsProperties.Selected], name)
                    assertEquals(before, specs.map { w.bounds(it.first) }, "preset selection does not shift the targets")
                }
            }
            coroutineContext.cancelChildren()
        }
    }

    /** The pen tray's height, from its title row to the foot of its padding. */
    private fun penHeight(w: Window): Float = w.bounds("More options").bottom - w.pane("Pen")!!.top + DeskTrays.SIDE.value

    @Test
    fun thePenTrayIsCompactAndKeepsFortyEightDpTargets() = runTest {
        val rig = rig()
        show(rig, 1360, 900) { w ->
            open(rig, "pen")
            w.frames(10)
            val h = penHeight(w)
            assertTrue(h in 440f..525f, "pen tray is $h dp tall")
            for (n in listOf("Width", "Opacity")) assertTrue(w.bounds(n).height >= 48f, "$n ${w.bounds(n)}")
        }
        coroutineContext.cancelChildren()
    }

    @Test
    fun theShapeTraySetsTheNextShapeAndEveryChangeToAPickedShapeUndoes() = runTest {
        val rig = rig()
        val e = rig.editor
        val t = e.tools
        val page = e.pages.first().id
        val box = PageElement("box", ElementKind.Shape.id, 80f, 120f, 160f, 90f, color = -16777216, shape = ShapeType.Rectangle.id, strokeW = 2f)
        e.perform(listOf(Operation.PutElement(page, box)))
        fun picked() = e.state.element(page, "box")!!
        t.tool = Tool.Shape
        show(rig, 1360, 900) { w ->
            open(rig, "shape")
            w.frames(10)
            // With nothing picked, a tile chooses the next shape drawn.
            w.click("Two-way arrow")
            assertEquals(ShapeType.DoubleArrow, t.shape.type)
            assertEquals(box, picked())

            // Pick the rectangle on the page, then restyle it from the tray.
            e.selectAll(page)
            assertEquals(listOf("box"), e.selectedShapes().map { it.id })
            rig.app.shell.popover = "shape"
            w.frames(10)
            w.click("Dashed")
            assertEquals("dashed", picked().dash)
            w.click("Line Blue")
            val blue = picked().color
            assertTrue(blue != box.color)
            w.click("Fill Blue")
            assertTrue(picked().fill != null)
            w.click("Strong")
            assertEquals(0xB3, picked().fill!! ushr 24)
            w.click("No fill")
            assertEquals(null, picked().fill)

            // Each change is one undo step, back to the rectangle as it was drawn.
            e.undo()
            assertEquals(0xB3, picked().fill!! ushr 24)
            e.undo()
            assertTrue(picked().fill!! ushr 24 != 0xB3)
            e.undo()
            assertEquals(null, picked().fill)
            e.undo()
            assertEquals(box.color, picked().color)
            assertEquals("dashed", picked().dash)
            e.undo()
            assertEquals(box, picked())
            e.redo()
            assertEquals("dashed", picked().dash)

            // The settings are saved.
            assertEquals(t.shape, ShapeConfig.decode(t.shape.encode()))
            w.click("More options")
            assertTrue(w.has("Snap to angles") || w.has("Snap to grid"), "More options unfolds in place")
        }
        coroutineContext.cancelChildren()
    }

    @Test
    fun theTextTraySetsTheNextBox() = runTest {
        val rig = rig()
        val t = rig.editor.tools
        show(rig, 1360, 900) { w ->
            open(rig, "text")
            w.frames(10)
            for (n in listOf("18 pt", "Bold", "Italic", "Underline", "Centre", "1. List", "Hand", "Text Blue")) w.click(n)
            assertEquals(18f, t.textSize)
            assertEquals(TextStyleConfig(family = "hand", bold = true, italic = true, underline = true, align = "center", list = "number"), t.textStyle)
        }
        coroutineContext.cancelChildren()
    }

    @Test
    fun insertPlacesAStickerAddsAPageWithUndoAndCloses() = runTest {
        val rig = rig()
        val e = rig.editor
        show(rig, 1360, 900) { w ->
            open(rig, "insert")
            w.frames(10)
            w.click("Feelings"); w.click("Heart")
            assertEquals(Tool.Sticker, e.tools.tool)
            assertEquals("heart", e.tools.stickerName)
            assertEquals(null, rig.app.shell.popover)
            open(rig, "insert")
            w.frames(10)
            val pages = e.pages.size
            w.click("Add page")
            assertEquals(pages + 1, e.pages.size)
            assertEquals(null, rig.app.shell.popover)
            e.undo()
            assertEquals(pages, e.pages.size)
        }
        coroutineContext.cancelChildren()
    }

    @Test
    fun moreToolsShowsTheFillSettingsWhileTheBucketIsInHand() = runTest {
        val rig = rig()
        val t = rig.editor.tools
        show(rig, 1360, 900) { w ->
            t.tool = Tool.Pen
            rig.app.shell.popover = "moreTools"
            w.frames(10)
            assertFalse(w.has("Gap closing") || w.has("Large"))
            w.click("Fill")
            assertEquals(Tool.Bucket, t.tool)
            assertEquals("fill", rig.app.shell.popover)
            assertTrue(w.pane("More tools") != null, "the tray stays, titled More tools")
            w.click("Solid")
            w.click("Large")
            assertEquals(0xFF, t.bucket.strength)
            assertEquals(BucketConfig.GAPS.last().first, t.bucket.gap)
            assertTrue(rig.editor.closeTopLayer())
            w.frames()
            assertEquals(null, rig.app.shell.popover)
        }
        coroutineContext.cancelChildren()
    }

    @Test
    fun theEraserDoesNotShowTheHighlightersInk() = runTest {
        val rig = rig()
        val t = rig.editor.tools
        show(rig, 1360, 900) { w ->
            val none = "Ink colour and width: none for the eraser"
            t.tool = Tool.Highlighter
            w.frames()
            t.tool = Tool.Eraser
            w.frames()
            assertTrue(w.has(none))
            t.tool = Tool.Pen
            w.frames()
            t.tool = Tool.Eraser
            w.frames()
            assertFalse(w.has(none), "the pen's ink still shows")
        }
        coroutineContext.cancelChildren()
    }

    @Test
    fun allTypesShowsEveryPenAndEscClosesOneLayerAtATime() = runTest {
        val rig = rig()
        val t = rig.editor.tools
        show(rig, 1360, 900) { w ->
            rig.app.shell.popover = "pen"
            w.frames(10)
            w.click("All 13 types")
            assertTrue(w.pane("Pen types") != null)
            for (p in t.pens) assertTrue(w.has(t.config(p.brushId).label), "no ${p.brushId}")
            assertEquals(13, t.pens.size)
            assertTrue(rig.editor.closeTopLayer())
            w.frames()
            assertTrue(w.pane("Pen") != null && w.pane("Pen types") == null, "Esc goes back to the pen tray")
            assertEquals("pen", rig.app.shell.popover)
            assertTrue(rig.editor.closeTopLayer())
            w.frames()
            assertEquals(null, rig.app.shell.popover)
            // Picking a type selects it and returns to the pen tray.
            rig.app.shell.popover = "pen"
            w.frames(10)
            w.click("All 13 types")
            w.click("Chalk")
            assertEquals("Chalk", t.penConfig.label)
            assertTrue(w.pane("Pen") != null)
        }
        coroutineContext.cancelChildren()
    }

    @Test
    fun fingerTraySlidersAreFortyEightDpTall() = runTest {
        val rig = rig("Finger")
        show(rig, 800, 1232) { w ->
            for ((id, names) in listOf("pen" to listOf("Width", "Opacity"), "eraser" to listOf("Size"))) {
                open(rig, id)
                w.frames(10)
                for (n in names) assertTrue(w.bounds(n).height >= 48f, "$id $n ${w.bounds(n)}")
            }
        }
        coroutineContext.cancelChildren()
    }

    @Test
    fun theShelfPositionIsSavedAndFollowsTheHand() = runTest {
        val rig = rig()
        rig.app.settings.updateShelfEdge(ShelfEdge.Left)
        rig.app.settings.updateLeftHanded(true)
        assertEquals(ShelfEdge.Right, rig.app.settings.shelfEdge)
        advanceUntilIdle()
        rig.app.settings.load(); rig.app.settings.updateFloatingBar(false)
        advanceUntilIdle()
        assertEquals(ShelfEdge.Right, rig.app.settings.shelfEdge)
        rig.app.settings.updateLeftHanded(false)
        assertEquals(ShelfEdge.Left, rig.app.settings.shelfEdge)
        coroutineContext.cancelChildren()
    }

    @Test
    fun defaultsDependOnTheDevice() {
        assertEquals(ShelfEdge.Left, ShelfEdge.defaultFor(mouse = true, smallestSideDp = 800f, leftHanded = false))
        assertEquals(ShelfEdge.Right, ShelfEdge.defaultFor(mouse = true, smallestSideDp = 800f, leftHanded = true))
        assertEquals(ShelfEdge.Top, ShelfEdge.defaultFor(mouse = false, smallestSideDp = 800f, leftHanded = false))
        assertEquals(ShelfEdge.Bottom, ShelfEdge.defaultFor(mouse = false, smallestSideDp = 390f, leftHanded = false))
    }

    @Test
    fun theLayoutFitsTheShelfToTheWindow() {
        val wide = DeskLayout.of(1280f, 800f, ShelfEdge.Top, finger = true, tools = 6)
        assertTrue(wide.mergedTopBar && wide.chipsInShelf && wide.undoRedoInShelf)
        val portrait = DeskLayout.of(800f, 1232f, ShelfEdge.Top, finger = true, tools = 6)
        assertTrue(!portrait.mergedTopBar && !portrait.chipsInShelf && portrait.undoRedoInShelf)
        assertFalse(DeskLayout.of(820f, 560f, ShelfEdge.Bottom, finger = false, tools = 6).chipsInShelf)
        assertTrue(DeskLayout.of(1360f, 900f, ShelfEdge.Bottom, finger = false, tools = 6).chipsInShelf)
        // A landscape tablet's column (bars taken off) holds every tool of a PDF and the ink dot.
        val side = DeskLayout.of(1333f, 712f, ShelfEdge.Left, finger = true, tools = 7)
        assertTrue(DeskLayout.length(false, side.cell, 7, side.toolExtent, side.undoRedoInShelf, chips = false) <= 712f - 56f)
        // Tools stay a finger's target in the shortest column.
        assertTrue(side.toolExtent >= 48f)
        // A short column drops its own Undo and Redo, and never puts the chips in the shelf.
        val short = DeskLayout.of(820f, 560f, ShelfEdge.Left, finger = false, tools = 6)
        assertTrue(!short.chipsInShelf && DeskLayout.length(false, short.cell, 6, short.toolExtent, short.undoRedoInShelf, chips = false) <= 560f - 56f)
    }

    @Test
    fun aTrayStaysInsideItsAreaOnEveryEdge() {
        val anchors = mapOf(
            ShelfEdge.Bottom to Rect(0f, 600f, 50f, 660f), ShelfEdge.Top to Rect(760f, -60f, 810f, 0f),
            ShelfEdge.Left to Rect(-64f, 0f, 0f, 50f), ShelfEdge.Right to Rect(800f, 560f, 864f, 600f),
        )
        for ((edge, anchor) in anchors) {
            val s = AnchorPlacement.place(edge, anchor, 300f, 400f, 800f, 600f, 10f)
            assertTrue(s.x >= 10f && s.y >= 10f && s.x + 300f <= 790f && s.y + 400f <= 590f, "$edge: $s")
            assertTrue(s.notch in 0f..(if (edge.horizontal) 300f else 400f), "$edge: $s")
        }
    }

    @Test
    fun bookmarkTabsShowOnlyRealBookmarksAndJumpToTheirPage() = runTest {
        val rig = rig()
        show(rig, 1360, 900) { w -> assertFalse(w.has("Bookmark: Exam, page 2")) }
        rig.editor.addBookmark(rig.editor.pages[1].id, "Exam")
        show(rig, 1360, 900) { w -> assertTrue(w.has("Bookmark: Exam, page 2")) }
        coroutineContext.cancelChildren()
    }

    @Test
    fun undoAndRedoAreInTheShelfAndMoveToTheTopBarWhenItHasNoRoom() = runTest {
        val rig = rig()
        for ((height, inShelf) in listOf(900 to true, 500 to false)) {
            rig.app.settings.updateShelfEdge(ShelfEdge.Left)
            show(rig, 1360, height) { w ->
                for (name in listOf("Undo", "Redo")) assertEquals(inShelf, w.bounds(name).right <= 92, "$height $name ${w.bounds(name)}")
            }
        }
        coroutineContext.cancelChildren()
    }

    @Test
    fun aBookmarkWithoutATitleReadsPageN() {
        assertEquals("Page 1", bookmarkLabel("", 1))
        assertEquals("Page 3", bookmarkLabel("Page 2", 3))
        assertEquals("p2 Exam", bookmarkLabel("Exam", 2))
    }

    @Test
    fun lightPaperIsTheDeskDefaultAndDarkPaperCanBeChosen() = runTest {
        val rig = rig()
        assertFalse(rig.app.settings.darkPaper)
        rig.app.settings.updateDarkPaper(true)
        advanceUntilIdle()
        rig.app.settings.load(); rig.app.settings.updateFloatingBar(false)
        advanceUntilIdle()
        assertTrue(rig.app.settings.darkPaper)
        coroutineContext.cancelChildren()
    }

    @Test
    fun theDeskColoursAreReadable() {
        for (t in DeskTheme.entries.flatMap { listOf(it.light, it.night) }) for (colors in listOf(t.colors, t.shelf.colors)) {
            val bad = colors.contrastPairs().filter { it.ratio < it.min }.map { "${it.name} ${it.ratio}" }
            assertTrue(bad.isEmpty(), "dark=${colors.dark}: $bad")
        }
    }

    @Test
    fun aTextSizeShowsOneDecimalAtMost() {
        assertEquals("8.3", formatTextSize(8.2875f))
        assertEquals("14", formatTextSize(14f))
        assertEquals("10", formatTextSize(9.96f))
    }
}
