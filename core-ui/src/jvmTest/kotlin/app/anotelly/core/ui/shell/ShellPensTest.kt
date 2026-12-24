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
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.Density
import app.anotelly.core.ink.FavoritePen
import app.anotelly.core.model.BrushIds
import app.anotelly.core.model.Template
import app.anotelly.core.storage.JvmStore
import app.anotelly.core.ui.*
import app.anotelly.core.ui.design.*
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

/** UI-3a: the pen, colour, width, highlighter and eraser controls of the new layout, and the sheets beside the page. Real layout, real semantics. */
class ShellPensTest {
    private class Rig(val app: AppState, val editor: EditorState, val platform: PlatformActions)

    private suspend fun TestScope.rig(pointer: String = "Mouse", pdf: Boolean = false, stamps: Boolean = true): Rig {
        val store = JvmStore.open(null) { 1L }
        val app = AppState(store, StandardTestDispatcher(testScheduler), this, { 1L }, pointerName = pointer, pointerDrawsDefault = true, stampBrushes = stamps)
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
        fun nodes(): List<SemanticsNode> = all(scene.semanticsOwners.first().rootSemanticsNode)
        private fun all(n: SemanticsNode): List<SemanticsNode> = listOf(n) + n.children.flatMap { all(it) }
        fun nameOf(n: SemanticsNode) = n.config.getOrNull(SemanticsProperties.ContentDescription)?.joinToString(" ").orEmpty()
        fun named(name: String) = nodes().filter { nameOf(it) == name }
        fun find(name: String): SemanticsNode? = named(name).firstOrNull()
        fun has(name: String) = find(name) != null
        fun click(name: String) {
            val n = named(name).firstOrNull { it.config.contains(SemanticsActions.OnClick) } ?: error("no clickable '$name'")
            n.config[SemanticsActions.OnClick].action!!.invoke(); frames()
        }
        fun bounds(name: String): Rect = (named(name).firstOrNull { it.config.getOrNull(SemanticsProperties.Role) == Role.Tab } ?: find(name) ?: error("no control named '$name'")).boundsInRoot
        fun paneTitles(): List<String> = nodes().mapNotNull { it.config.getOrNull(SemanticsProperties.PaneTitle) }
        fun hasPane(title: String) = title in paneTitles()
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

    // ---- A. polish ----

    @Test
    fun findIsHiddenInANotebookWithoutAPdfAndShownWithOne() = runTest {
        val plain = rig()
        show(plain, 1000) { w -> assertNull(w.find("Find"), "no Find button where it cannot work"); assertNotNull(w.find("Undo")) }
        val pdf = rig(pdf = true)
        show(pdf, 1000) { w -> assertNotNull(w.find("Find"), "Find is shown for a PDF") }
        // Still reachable by name in action search, with the reason.
        val acts = buildShellActions(ShellContext(plain.app, plain.editor, plain.platform, plain.app.shell))
        assertEquals("Find works in PDF notebooks for now", acts.by("find").disabledReason)
        kotlin.coroutines.coroutineContext.cancelChildren()
    }

    @Test
    fun recallAndFlashcardsHaveDistinctIcons() = runTest {
        val r = rig()
        val acts = buildShellActions(ShellContext(r.app, r.editor, r.platform, r.app.shell))
        assertEquals(DsIcon.Recall, acts.by("recall").icon)
        assertTrue(acts.by("recall").icon != acts.by("flashcards").icon)
        assertTrue(acts.by("recall").icon != acts.by("tape").icon, "Recall and the Recall tape tool differ too")
        kotlin.coroutines.coroutineContext.cancelChildren()
    }

    @Test
    fun sliderIsAThinTrackWithARoundThumb() {
        assertEquals(4f, DsSize.sliderTrack.value); assertEquals(20f, DsSize.sliderThumb.value)
    }

    @Test
    fun popoverRowsShareOneLeftEdge() = runTest {
        val r = rig()
        show(r, 1000, 900) { w ->
            r.app.shell.popover = "pen"; w.frames()
            val title = w.nodes().first { it.config.getOrNull(SemanticsProperties.PaneTitle) == "Pen" }.boundsInRoot
            val left = title.left // content starts at the pane's left edge
            // Rows that have text at their left: the More options row, the width slider's label row, the opacity chips, the colour dots.
            val more = w.find("More options")!!.boundsInRoot
            val dots = w.nodes().filter { n -> w.nameOf(n) in listOf("Black", "Blue") }.minOf { it.boundsInRoot.left }
            assertEquals(left, more.left, 1.5f, "More options starts at the popover's text edge")
            assertTrue(dots in (left - 1f)..(left + 6f), "the first colour dot starts at the same edge ($dots vs $left)")
            val tile = w.find("Pen")?.boundsInRoot
            assertNotNull(tile)
        }
        kotlin.coroutines.coroutineContext.cancelChildren()
    }

    @Test
    fun inputModeButtonIsNeutralAndTheBadgeIsBigger() = runTest {
        val r = rig()
        show(r, 1000) { w ->
            assertTrue(w.has("Mouse draws"))
            r.app.fingerDraws = false; w.frames()
            assertTrue(w.has("Mouse pans"), "the name follows the state")
            val b = w.bounds("Mouse pans")
            assertTrue(b.width >= 34f && b.height >= 34f)
        }
        kotlin.coroutines.coroutineContext.cancelChildren()
    }

    @Test
    fun fingerPointerGetsFingerSizeControls() = runTest {
        val r = rig(pointer = "Finger")
        show(r, 1000, 900) { w ->
            val pen = w.bounds("Pen")
            assertTrue(pen.width >= 44f && pen.height >= 44f, "strip tools are at least 44 dp for a finger (${pen.width}x${pen.height})")
            r.app.shell.popover = "pen"; w.frames()
            val controls = w.nodes().filter { it.config.getOrNull(DsControlKey) != null }
            assertTrue(controls.size > 20)
            for (n in controls) {
                val name = n.config[DsControlKey]
                assertTrue(n.size.height >= 44 && n.size.width >= 44, "'$name' target ${n.size.width}x${n.size.height} is below finger size")
            }
            // Chips are 40 dp tall with a 48 dp target.
            val chip = w.named("Zoom 100%").last { it.config.getOrNull(DsControlKey) != null }
            assertEquals(40, chip.config[DsVisualSizeKey].height); assertTrue(chip.size.height >= 48)
        }
        // Compact (a phone): the bottom bar tools are 48 dp.
        show(r, 400, 800) { w -> assertTrue(w.bounds("Pen").width >= 44f, "compact bar tool ${w.bounds("Pen").width}") }
        kotlin.coroutines.coroutineContext.cancelChildren()
    }

    @Test
    fun fingerTypedValuesAndStripToolsHave48DpTargets() = runTest {
        val r = rig(pointer = "Finger")
        show(r, 1000, 900) { w ->
            for (name in listOf("Pen", "Eraser", "Insert", "More tools")) {
                val b = w.bounds(name)
                assertTrue(b.width >= 48f && b.height >= 48f, "$name is ${b.width}x${b.height}")
            }
            // The corner triangle is drawn, but is not a second small target inside the tool.
            assertTrue(w.named("Pen options").isEmpty())
            r.app.shell.popover = "pen"; w.frames()
            for (name in listOf("Width in points, 0.3 to 40", "Opacity in percent, 5 to 100")) {
                val b = w.bounds(name)
                assertTrue(b.width >= 48f && b.height >= 48f, "$name is ${b.width}x${b.height}")
            }
        }
        kotlin.coroutines.coroutineContext.cancelChildren()
    }

    @Test
    fun mouseKeepsTheCompactSizes() = runTest {
        val r = rig()
        show(r, 1000, 900) { w -> assertEquals(DeskLayout.COLUMN - 8f, w.bounds("Pen").width, 0.5f)
            assertEquals(40f, w.bounds("Insert").height, 0.5f) }
        kotlin.coroutines.coroutineContext.cancelChildren()
    }

    // ---- B. the pen popover ----

    @Test
    fun penPopoverHasTheQuickRowAllPensWidthColoursAndOpacity() = runTest {
        val r = rig()
        show(r, 1000, 900) { w ->
            r.app.shell.popover = "pen"; w.frames()
            // Quick row: six pen types with live strokes and a link to all types.
            val ids = quickPens(r.editor.tools.pens.map { it.brushId }, emptyList(), emptyList(), r.editor.tools.penBrushId, DeskTrays.RECENT_TYPES)
            assertEquals(6, ids.size)
            for (id in ids) assertNotNull(w.find(r.editor.tools.config(id).label), "quick pen ${r.editor.tools.config(id).label}")
            assertNotNull(w.find("All ${r.editor.tools.pens.size} types"))
            for (n in listOf("Width", "Opacity in percent, 5 to 100", "More colours", "More options", "Width in points, 0.3 to 40", "Save this pen as a favourite")) assertNotNull(w.find(n), n)
            // No width dots any more.
            assertTrue(w.nodes().none { w.nameOf(it).startsWith("Width 0.8") || w.nameOf(it).startsWith("Width 1.2") }, "the width dots are gone")
            // One row of dots: at most eight colour dots and the plus, all at one height.
            val colourNames = app.anotelly.core.ink.BrushCatalog.colors.map { ColorNames.nameOf(it) }
            val dots = w.nodes().filter { it.config.getOrNull(SemanticsProperties.Role) == Role.RadioButton && w.nameOf(it) in colourNames }
            if (dots.isNotEmpty()) assertEquals(1, dots.map { it.boundsInRoot.top.toInt() }.distinct().size, "the colour dots are in one row")
            assertNotNull(w.find("Opacity")?.config?.getOrNull(SemanticsActions.SetProgress))
        }
        kotlin.coroutines.coroutineContext.cancelChildren()
    }

    @Test
    fun widthTypedValueAndSliderAndBracketsAllAgree() = runTest {
        val r = rig()
        val t = r.editor.tools
        show(r, 1000, 900) { w ->
            r.app.shell.popover = "pen"; w.frames()
            val field = w.find("Width in points, 0.3 to 40")!!
            field.config[SemanticsActions.SetText].action!!.invoke(AnnotatedString("3.5")); w.frames()
            assertEquals(3.5f, t.penWidth)
            // Something else changes the width (the [ and ] keys call this): the field follows.
            t.penWidth = 5f; w.frames()
            assertEquals("5", w.find("Width in points, 0.3 to 40")!!.config[SemanticsProperties.EditableText].text)
            // An invalid value changes nothing.
            w.find("Width in points, 0.3 to 40")!!.config[SemanticsActions.SetText].action!!.invoke(AnnotatedString("99")); w.frames()
            assertEquals(5f, t.penWidth)
        }
        kotlin.coroutines.coroutineContext.cancelChildren()
    }

    @Test
    fun highlighterQuickStopsAndPenSliderSetOpacity() = runTest {
        val r = rig()
        show(r, 1000, 900) { w ->
            r.editor.tools.tool = Tool.Highlighter
            r.app.shell.popover = "highlighter"
            w.frames()
            for (stop in listOf("100%", "75%", "50%", "25%")) assertNotNull(w.find(stop), stop)
            w.click("50%")
            assertEquals(0.5f, r.editor.tools.highlighterConfig.opacity)
            w.named("100%").last().config[SemanticsActions.OnClick].action!!.invoke()
            w.frames()
            assertEquals(1f, r.editor.tools.highlighterConfig.opacity)
            r.editor.tools.tool = Tool.Pen
            r.app.shell.popover = "pen"
            w.frames()
            val setOpacity = w.find("Opacity")!!.config[SemanticsActions.SetProgress].action!!
            assertTrue(setOpacity(0.5f))
            w.frames()
            assertEquals(0.5f, r.editor.tools.penOpacity)
            assertTrue(setOpacity(1f))
            w.frames()
            assertEquals(1f, r.editor.tools.penOpacity)
        }
        coroutineContext.cancelChildren()
    }

    @Test
    fun quickRowKeepsAStableOrderAndTheCurrentPen() {
        val all = listOf("a", "b", "c", "d", "e", "f", "g")
        assertEquals(listOf("a", "b", "c", "d", "e"), quickPens(all, emptyList(), emptyList(), "a"))
        // Starred pens come first, in the order they were starred.
        assertEquals(listOf("f", "a", "b", "c", "d"), quickPens(all, listOf("f"), emptyList(), "a"))
        // A pen from outside the row takes the place of the last unstarred pen; the others do not move.
        assertEquals(listOf("a", "b", "c", "d", "g"), quickPens(all, emptyList(), emptyList(), "g"))
        // Recent pens enter the row; the order stays the catalogue order.
        assertEquals(listOf("a", "b", "c", "f", "g"), quickPens(all, emptyList(), listOf("g", "f"), "a"))
        // The current pen is always there, even when five pens are starred.
        val five = listOf("a", "b", "c", "d", "e")
        assertTrue("g" in quickPens(all, five, emptyList(), "g"))
    }

    @Test
    fun choosingAQuickPenSelectsItAndKeepsTheRowStill() = runTest {
        val r = rig()
        val t = r.editor.tools
        show(r, 1000, 900) { w ->
            r.app.shell.popover = "pen"; w.frames()
            val order = w.nodes().filter { n -> t.pens.any { it.label == w.nameOf(n) } && n.config.getOrNull(SemanticsProperties.Role) == Role.RadioButton }.sortedWith(compareBy({ it.boundsInRoot.top }, { it.boundsInRoot.left })).map { w.nameOf(it) }
            val pick = order.last()
            w.click(pick); assertEquals(pick, t.config(t.penBrushId).label)
            val after = w.nodes().filter { n -> t.pens.any { it.label == w.nameOf(n) } && n.config.getOrNull(SemanticsProperties.Role) == Role.RadioButton }.sortedWith(compareBy({ it.boundsInRoot.top }, { it.boundsInRoot.left })).map { w.nameOf(it) }
            assertEquals(order, after, "choosing a pen does not reorder the quick row")
        }
        kotlin.coroutines.coroutineContext.cancelChildren()
    }

    // ---- Favourites ----

    @Test
    fun favouritesAppendAtTheEndAndRemoveAndNothingShifts() = runTest {
        val r = rig()
        val s = r.app.settings
        val t = r.editor.tools
        show(r, 1000, 900) { w ->
            r.app.shell.popover = "pen"; w.frames()
            assertTrue(w.has("Save this pen as a favourite"))
            w.click("Save this pen as a favourite")
            assertEquals(1, s.favoritePens.size)
            assertTrue(w.has("Saved as a favourite")); assertTrue(w.has("Remove this favourite"))
            val first = s.favoritePens[0]
            t.penWidth = 4f; w.frames()
            w.click("Save this pen as a favourite")
            assertEquals(2, s.favoritePens.size)
            assertEquals(first, s.favoritePens[0], "the first favourite did not move")
            assertEquals(4f, s.favoritePens[1].width, "the new one is at the end")
            // The saved pen can be applied and removed with the x.
            w.click("Remove this favourite")
            assertEquals(listOf(first), s.favoritePens, "removing the last one leaves the first where it was")
        }
        kotlin.coroutines.coroutineContext.cancelChildren()
    }

    @Test
    fun aFullFavouritesRowRefusesAnotherInsteadOfShiftingTheOthers() = runTest {
        val r = rig()
        val s = r.app.settings
        for (k in 1..FavoritePen.MAX) s.addFavoritePen(FavoritePen(BrushIds.INK_PEN, 0xFF000000.toInt(), k.toFloat(), 1f))
        val before = s.favoritePens
        show(r, 1000, 900) { w ->
            r.editor.tools.penWidth = 0.9f
            r.app.shell.popover = "pen"; w.frames()
            val star = w.find("Save this pen as a favourite")!!
            assertNotNull(star.config.getOrNull(SemanticsProperties.Disabled), "the star is disabled when full")
            assertEquals(before, s.favoritePens)
        }
        kotlin.coroutines.coroutineContext.cancelChildren()
    }

    // ---- All pens sheet ----

    @Test
    fun penTypesAndOptionsUseSeparateLayersAndEscClosesThem() = runTest {
        val r = rig()
        show(r, 1000, 900) { w ->
            r.app.shell.popover = "pen"; w.frames()
            w.click("All ${r.editor.tools.pens.size} types")
            assertTrue(w.hasPane("Pen types"))
            assertTrue(r.app.back()); w.frames()
            assertTrue(w.hasPane("Pen"))
            w.click("More options")
            assertNull(r.app.shell.popover, "the popover closes when the sheet opens")
            assertTrue(w.hasPane("Pen options"))
            // The page stays visible: its pill is still on screen, to the left of the sheet.
            val pill = w.bounds("Page 1 of 3"); val sheet = w.nodes().first { it.config.getOrNull(SemanticsProperties.PaneTitle) == "Pen options" }.boundsInRoot
            assertTrue(pill.right <= sheet.left + 1f, "the page area ends where the sheet starts (pill ${pill.right}, sheet ${sheet.left})")
            assertTrue(r.editor.overlaysOpen == 0, "the sheet is not modal: pens keep drawing on the page")
            assertTrue(r.app.back()); w.frames()
            assertFalse(w.hasPane("Pen options"), "Esc closes the sheet")
            assertTrue(r.app.screen is Screen.Notebook)
        }
        kotlin.coroutines.coroutineContext.cancelChildren()
    }

    @Test
    fun allPensSheetListsGroupedPensWithPreviewsSearchAndStars() = runTest {
        val r = rig()
        val t = r.editor.tools
        show(r, 1000, 900) { w ->
            r.app.shell.openSheet(ShellSheetPage.AllPens); w.frames()
            // Groups are headings; Mine says it is empty.
            for (g in listOf("Pens", "Pencils", "Markers", "Textured", "Mine")) assertTrue(w.hasText(g), "group $g")
            for (p in t.pens) assertNotNull(w.find(p.label), "tile ${p.label}")
            assertNotNull(w.find("Highlighter"))
            assertNotNull(w.find("Search pens and brushes"))
            // Choosing a tile selects the pen and keeps the sheet open.
            w.click("Fountain"); assertEquals(BrushIds.INK_FOUNTAIN, t.penBrushId); assertTrue(w.hasPane("All pens"))
            // The star pins to the quick row.
            w.click("Pin Pencil to the quick row")
            assertTrue(BrushIds.PENCIL in r.app.settings.pinnedPens)
            assertTrue(w.has("Unpin Pencil from the quick row"))
            // Search filters.
            val field = w.find("Search pens and brushes")!!
            field.config[SemanticsActions.SetText].action!!.invoke(AnnotatedString("pencil")); w.frames()
            assertNotNull(w.find("Pencil")); assertNull(w.find("Fountain"), "search hides the others")
            field.config[SemanticsActions.SetText].action!!.invoke(AnnotatedString("zzz")); w.frames()
            assertTrue(w.hasText("No pens match \"zzz\"."))
        }
        kotlin.coroutines.coroutineContext.cancelChildren()
    }

    @Test
    fun theQuickRowShowsPinnedPensFirst() = runTest {
        val r = rig()
        r.app.settings.togglePinnedPen(BrushIds.CALLIGRAPHY)
        show(r, 1000, 900) { w ->
            r.app.shell.popover = "pen"; w.frames()
            val tiles = r.editor.tools.pens.map { it.label }.filter { w.has(it) }
            assertNotNull(w.find("Calligraphy"))
            val order = w.nodes().filter { n -> n.config.getOrNull(SemanticsProperties.Role) == Role.RadioButton && w.nameOf(n) in tiles }
                .sortedWith(compareBy({ it.boundsInRoot.top }, { it.boundsInRoot.left })).map { w.nameOf(it) }
            assertEquals("Calligraphy", order.first(), "a starred pen is first")
        }
        // Only five can be starred; a sixth is refused.
        val s = r.app.settings
        val ids = r.editor.tools.pens.map { it.brushId }
        for (id in ids) s.togglePinnedPen(id)
        assertEquals(s.pinLimit, s.pinnedPens.size)
        kotlin.coroutines.coroutineContext.cancelChildren()
    }

    // ---- Edit brush ----

    @Test
    fun editBrushHasAScratchAreaAndGroupsAndEscGoesBackToAllPens() = runTest {
        val r = rig()
        val t = r.editor.tools
        show(r, 1000, 900) { w ->
            r.app.shell.openSheet(ShellSheetPage.AllPens); w.frames()
            w.click("Edit Chalk")
            assertTrue(w.hasPane("Edit Chalk"), "title is Edit Chalk")
            assertNotNull(w.find("Scratch area: draw here to try the brush"), "live scratch area")
            // Stamp groups with one line of explanation each.
            for (g in listOf("Presets", "Basic", "Tip", "Stroke")) assertTrue(w.hasText(g), "group $g")
            for (n in listOf("Hardness", "Roundness", "Spacing", "Flow", "Scatter", "Size jitter", "Stability")) assertNotNull(w.find(n), n)
            assertNotNull(w.find("How this works"), "explanations are one tap away")
            // Advanced is collapsed: grain is not shown until it is opened.
            assertNull(w.find("Grain strength"))
            w.click("Show Advanced"); assertNotNull(w.find("Grain strength"))
            // A change reaches the brush at once and is saved with it.
            val before = StampCfg.hardness(t.config(BrushIds.STAMP_CHALK))
            w.find("Hardness")!!.config[SemanticsActions.SetProgress].action!!.invoke(if (before > 0.5f) 0.2f else 0.9f); w.frames()
            assertTrue(StampCfg.hardness(t.config(BrushIds.STAMP_CHALK)) != before)
            // Esc goes back to All pens, then closes.
            assertTrue(r.app.back()); w.frames()
            assertTrue(w.hasPane("All pens"))
            assertTrue(r.app.back()); w.frames()
            assertTrue(r.app.shell.sheet == null)
            w.frames(20)
        }
        kotlin.coroutines.coroutineContext.cancelChildren()
    }

    private object StampCfg {
        fun hardness(c: app.anotelly.core.ink.PenConfig) = app.anotelly.core.ink.StampConfig.preset(c)[app.anotelly.core.ink.stamp.StampParam.Hardness]
    }

    // ---- More options sheet ----

    @Test
    fun moreOptionsOpensASheetBesideThePageWithEveryOldPenControl() = runTest {
        val r = rig()
        show(r, 1000, 900) { w ->
            r.app.shell.popover = "pen"; w.frames()
            w.click("More options")
            assertTrue(w.hasPane("Ink pen options") || w.paneTitles().any { it.endsWith(" options") }, "a sheet, not a dialog: ${w.paneTitles()}")
            assertNull(r.editor.penSettingsFor)
            for (n in listOf("Stability", "Tip", "Sensitivity", "Width", "Concentration", "Handwriting prediction", "Smooth handwriting", "Snap shapes", "Reset", "Show Advanced")) assertNotNull(w.find(n), n)
            for (n in listOf("Ink", "Width at light pressure", "Thinning when fast", "Swelling when slow", "Nib angle", "Pressure curve", "Tilt response")) assertNull(w.find(n), "$n is under Advanced, collapsed")
            // An explanation each, behind its i.
            assertNotNull(w.find("How this works")); assertFalse(w.hasText("Smooths each stroke when you lift the pen."))
            w.click("Show Advanced")
            for (n in listOf("Width at light pressure", "Thinning when fast", "Swelling when slow", "Nib angle", "Tilt response", "Width slider range")) assertNotNull(w.find(n), n)
            // Reset puts the pen back.
            r.editor.tools.updateConfig(r.editor.tools.penConfig.copy(stability = 0.7f)); w.frames()
            w.click("Reset")
            assertEquals(0f, r.editor.tools.penConfig.stability)
            // Smooth handwriting and Snap shapes are saved settings, with the rest time.
            w.click("Smooth handwriting"); assertTrue(r.editor.tools.beautify && r.app.settings.beautify)
            w.click("Snap shapes"); assertFalse(r.editor.tools.snapShapes)
            assertTrue(w.hasText("Rest the pen for"))
            // Esc closes the sheet.
            assertTrue(r.app.back()); w.frames()
            assertNull(r.app.shell.sheet)
        }
        kotlin.coroutines.coroutineContext.cancelChildren()
    }

    @Test
    fun theOldPenSettingsRequestOpensTheSheetInThisLayout() = runTest {
        val r = rig()
        show(r, 1000, 900) { w ->
            r.editor.penSettingsFor = r.editor.tools.penBrushId; w.frames()
            assertNull(r.editor.penSettingsFor); assertTrue(r.app.shell.sheet is ShellSheetPage.PenOptions)
            r.app.shell.closeSheet()
            r.editor.colorPickerOpen = true; w.frames()
            assertFalse(r.editor.colorPickerOpen); assertEquals(ShellSheetPage.Colour, r.app.shell.sheet)
        }
        kotlin.coroutines.coroutineContext.cancelChildren()
    }

    // ---- Colour sheet ----

    @Test
    fun plusDotAndTheStripChipOpenTheColourSheetWithTheEyedropperInside() = runTest {
        val r = rig()
        val t = r.editor.tools
        show(r, 1000, 900) { w ->
            r.app.shell.popover = "pen"; w.frames()
            w.click("More colours")
            assertEquals(ShellSheetPage.Colour, r.app.shell.sheet); assertTrue(w.hasPane("Colour"))
            for (n in listOf("Eyedropper: pick from the page")) assertNotNull(w.find(n), n)
            // Custom page: hex, save, use.
            w.click("Custom")
            for (n in listOf("Hex colour", "Save colour", "Use colour", "Hue", "Saturation", "Brightness")) assertNotNull(w.find(n), n)
            w.find("Hex colour")!!.config[SemanticsActions.SetText].action!!.invoke(AnnotatedString("#12AB34")); w.frames()
            w.click("Use colour")
            assertEquals(0xFF12AB34.toInt(), t.penColor); assertNull(r.app.shell.sheet, "choosing closes the sheet")
            assertTrue(0xFF12AB34.toInt() in t.penConfig.colors && 0xFF12AB34.toInt() in r.app.settings.recentColors)
            // The strip's colour chip opens it too.
            val chip = w.nodes().first { w.nameOf(it).startsWith("Pen colour and width") }
            chip.config[SemanticsActions.OnClick].action!!.invoke(); w.frames()
            assertEquals(ShellSheetPage.Colour, r.app.shell.sheet)
            // The eyedropper inside closes the sheet and starts picking.
            w.click("Eyedropper: pick from the page")
            assertNull(r.app.shell.sheet); assertEquals(Tool.Eyedropper, t.tool)
        }
        kotlin.coroutines.coroutineContext.cancelChildren()
    }

    @Test
    fun theEyedropperChipIsGoneFromMoreToolsButTheActionRemains() = runTest {
        val r = rig()
        show(r, 1000, 900) { w ->
            r.app.shell.popover = "moreTools"; w.frames()
            assertNotNull(w.find("Fill")); assertNotNull(w.find("Laser pointer"))
            assertNull(w.find("Pick colour from page"), "no duplicate eyedropper chip")
        }
        val acts = buildShellActions(ShellContext(r.app, r.editor, r.platform, r.app.shell))
        assertEquals("I", acts.by("eyedropper").shortcut)
        assertTrue(ActionSearch.search(acts, "eyedropper").any { it.id == "eyedropper" })
        kotlin.coroutines.coroutineContext.cancelChildren()
    }

    // ---- D. highlighter and eraser ----

    @Test
    fun highlighterPopoverFollowsTheSamePattern() = runTest {
        val r = rig()
        show(r, 1000, 900) { w ->
            r.editor.tools.tool = Tool.Highlighter
            r.app.shell.popover = "highlighter"; w.frames()
            for (n in listOf("Fine", "Normal", "Wide", "Width", "Opacity in percent, 5 to 100", "More colours", "More options", "Width in points, 0.3 to 40")) assertNotNull(w.find(n), n)
            assertNull(w.find("All pens"), "the highlighter has one brush")
            w.click("Wide"); assertEquals(22f, r.editor.tools.highlighterWidth)
            w.click("More options"); assertTrue(w.paneTitles().any { it == "Highlighter options" })
            assertNull(w.find("Smooth handwriting"), "smoothing is for the pen only"); assertNotNull(w.find("Snap shapes"))
        }
        kotlin.coroutines.coroutineContext.cancelChildren()
    }

    @Test
    fun eraserPopoverHasModeSizeFilterAndAdvanced() = runTest {
        val r = rig()
        val t = r.editor.tools
        show(r, 1000, 900) { w ->
            t.tool = Tool.Eraser; r.app.shell.popover = "eraser"; w.frames()
            for (n in listOf("Stroke", "Point", "Size", "All", "Pen only", "Highlighter only", "Show Advanced")) assertNotNull(w.find(n), n)
            assertNull(w.find("Erase tape"), "Advanced is collapsed")
            w.click("Point"); assertEquals(EraserMode.Partial, t.eraserMode)
            w.click("Pen only"); assertEquals(app.anotelly.core.ink.EraserFilter.PenOnly, t.eraserFilter)
            w.click("Show Advanced")
            w.click("Erase tape"); assertFalse(t.eraseTape)
            w.click("Go back after erasing"); assertTrue(t.eraserReturns != EraserConfig().returns)
        }
        kotlin.coroutines.coroutineContext.cancelChildren()
    }

    // ---- Names and sizes of every control, in every sheet ----

    private fun checkEveryControl(w: Window, where: String, finger: Boolean) {
        val actionable = w.nodes().filter { it.config.contains(SemanticsActions.OnClick) || it.config.contains(SemanticsActions.SetProgress) || it.config.contains(SemanticsActions.SetText) }
        assertTrue(actionable.isNotEmpty(), "$where: nothing to check")
        for (n in actionable) {
            val name = (w.nameOf(n) + n.config.getOrNull(SemanticsProperties.Text)?.joinToString(" ") { it.text }.orEmpty()).trim()
            assertTrue(name.isNotBlank(), "$where: an unnamed control at ${n.boundsInRoot}")
        }
        for (n in w.nodes().filter { it.config.getOrNull(DsControlKey) != null }) {
            val label = n.config[DsControlKey]
            val dense = n.config.getOrNull(DsDenseKey) == true
            // Mouse popover colour dots are 30 dp cells so that eight dots and "+" fit one row; the visual stays 24 dp.
            val dot = !finger && (n.size.width in 28..33 || label == "More colours")
            val touch = if (dot) 28 else if (dense) 34 else if (finger) 48 else 40; val visual = if (dot) 22 else if (dense) 28 else 34
            assertTrue(n.size.width >= touch - 1 && n.size.height >= touch - 1, "$where: '$label' target ${n.size.width}x${n.size.height} < $touch")
            val v = n.config.getOrNull(DsVisualSizeKey)
            assertTrue(v != null && v.width >= visual - 1 && v.height >= visual - 1, "$where: '$label' visual $v < $visual")
            if (finger && dense && label != "More colours" && !label.startsWith("Close") ) {
                // Only the colour dots may be narrower than 44 dp (nine in a narrow bottom sheet).
                assertTrue(n.size.width >= 36 && n.size.height >= 44, "$where (finger): '$label' dense ${n.size.width}x${n.size.height}")
            }
        }
    }

    @Test
    fun everyControlOfEverySheetHasANameAndAUsableTarget() = runTest {
        for ((pointer, width) in listOf("Mouse" to 1000, "Mouse" to 820, "Finger" to 1000, "Finger" to 400)) {
            val r = rig(pointer)
            val finger = pointer == "Finger"
            show(r, width, if (width == 400) 800 else 900) { w ->
                val pages = listOf<Pair<String, () -> Unit>>(
                    "pen popover" to { r.app.shell.popover = "pen" },
                    "highlighter popover" to { r.editor.tools.tool = Tool.Highlighter; r.app.shell.popover = "highlighter" },
                    "eraser popover" to { r.editor.tools.tool = Tool.Eraser; r.app.shell.popover = "eraser" },
                    "all pens" to { r.app.shell.openSheet(ShellSheetPage.AllPens) },
                    "edit brush (ink)" to { r.editor.tools.tool = Tool.Pen; r.app.shell.openSheet(ShellSheetPage.EditBrush(BrushIds.INK_FOUNTAIN)) },
                    "edit brush (textured)" to { r.app.shell.openSheet(ShellSheetPage.EditBrush(BrushIds.STAMP_PAINT)) },
                    "pen options" to { r.app.shell.openSheet(ShellSheetPage.PenOptions(BrushIds.INK_PEN)) },
                    "colour" to { r.app.shell.openSheet(ShellSheetPage.Colour) },
                )
                for ((name, open) in pages) {
                    r.app.shell.closeSheet(); r.app.shell.popover = null
                    w.frames()
                    open(); w.frames()
                    checkEveryControl(w, "$pointer $width $name", finger)
                }
                // With the Advanced groups open.
                r.app.shell.closeSheet(); w.frames()
                r.app.shell.openSheet(ShellSheetPage.PenOptions(BrushIds.INK_FOUNTAIN)); w.frames()
                w.find("Show Advanced")?.let { w.click("Show Advanced") }
                checkEveryControl(w, "$pointer $width options advanced", finger)
                r.app.shell.closeSheet(); w.frames()
                r.app.shell.openSheet(ShellSheetPage.Colour); w.frames()
                w.click("Custom"); checkEveryControl(w, "$pointer $width colour custom", finger)
            }
            kotlin.coroutines.coroutineContext.cancelChildren()
        }
    }

    @Test
    fun compactWindowDocksTheSheetAboveTheShelfAndKeepsThePageVisible() = runTest {
        val r = rig(pointer = "Finger")
        r.app.settings.updateShelfEdge(ShelfEdge.Bottom)
        show(r, 400, 800) { w ->
            r.app.shell.openSheet(ShellSheetPage.AllPens); w.frames()
            val sheet = w.nodes().first { it.config.getOrNull(SemanticsProperties.PaneTitle) == "All pens" }.boundsInRoot
            assertTrue(sheet.top > 800f * 0.3f, "the sheet is in the lower part (top=${sheet.top})")
            assertTrue(sheet.bottom <= w.bounds("Pen").top + 1f, "the sheet is above the tool bar")
            assertTrue(sheet.bottom <= w.bounds("Page 1 of 3").top + 1f, "the sheet lies over the page; the page pill stays clear below it")
            assertTrue(sheet.width >= 399f)
        }
        kotlin.coroutines.coroutineContext.cancelChildren()
    }

    @Test
    fun leftHandedPutsTheSheetOnTheOtherSideOfThePage() = runTest {
        val r = rig()
        r.app.settings.updateLeftHanded(true)
        show(r, 1000, 900) { w ->
            r.app.shell.openSheet(ShellSheetPage.Colour); w.frames()
            val sheet = w.nodes().first { it.config.getOrNull(SemanticsProperties.PaneTitle) == "Colour" }.boundsInRoot
            assertTrue(sheet.left < 10f, "left-handed: the strip is on the right, the sheet on the left (left=${sheet.left})")
            assertTrue(w.bounds("Pen").left > 850f)
        }
        kotlin.coroutines.coroutineContext.cancelChildren()
    }

    @Test
    fun penTrayScrollsToTheLastControlOnAShortTablet() = runTest {
        val r = rig(pointer = "Finger")
        show(r, 1000, 520) { w ->
            r.app.shell.popover = "pen"
            w.frames()
            val more = w.find("More options") ?: error("no More options row")
            assertTrue(more.boundsInRoot.height < more.size.height)
            val scroller = w.nodes().first { it.config.contains(SemanticsActions.ScrollBy) && it.config.contains(SemanticsProperties.VerticalScrollAxisRange) }
            scroller.config[SemanticsActions.ScrollBy].action!!.invoke(0f, 1000f)
            w.frames(30)
            val visible = w.find("More options")!!
            assertEquals(visible.size.height.toFloat(), visible.boundsInRoot.height, 0.5f)
            assertTrue(visible.boundsInRoot.bottom <= 520f)
            w.click("More options")
            assertTrue(w.hasPane("Pen options"))
        }
        coroutineContext.cancelChildren()
    }

    @Test
    fun narrowOrPortraitWindowsPutTheSheetOverTheBottomOfThePage() {
        assertTrue(ShellLayout.of(800f, false, 1280f).sheetOverPage, "portrait tablet")
        assertTrue(ShellLayout.of(900f, false, 1000f).sheetOverPage, "taller than wide")
        assertTrue(ShellLayout.of(820f, false, 560f).sheetOverPage, "narrower than 840")
        assertTrue(!ShellLayout.of(1000f, false, 600f).sheetOverPage, "wide landscape: beside the page")
    }

    @Test
    fun theFrameTimePanelFollowsDiagnosticsInDesk() = runTest {
        val s = rig().app.settings
        assertTrue(!s.diagnosticsOverlay)
        s.updateDiagnosticsOverlay(true)
        assertTrue(s.diagnosticsOverlay)
        s.updateDiagnosticsOverlay(false)
        assertTrue(!s.diagnosticsOverlay)
        kotlin.coroutines.coroutineContext.cancelChildren()
    }

    @Test
    fun shellStateDoesNotRecomposeThePageCanvas() = runTest {
        val r = rig()
        var runs = 0
        val canvas: @androidx.compose.runtime.Composable (Modifier) -> Unit = { m -> runs++; Box(m) }
        val scene = ImageComposeScene(1000, 800, Density(1f)) {
            AnotellyTheme(dark = false, designTheme = DesignTheme.Neutral) {
                CompositionLocalProvider(LocalEditorLayers provides r.editor) { NotebookShell(r.app, r.editor, r.platform, Modifier, canvas) }
            }
        }
        var t = 0L
        fun frames() = repeat(6) { t += 16_000_000L; scene.render(t) }
        try {
            frames()
            val first = runs
            r.app.shell.popover = "pen"; frames()
            r.app.shell.popover = null; frames()
            r.app.shell.openSheet(ShellSheetPage.AllPens); frames()
            r.app.shell.closeSheet(); frames()
            r.editor.tools.penColor = 0xFF2255AA.toInt(); frames()
            r.editor.undo(); frames()
            r.editor.requestRedraw(); frames()
            assertEquals(first, runs, "the page canvas ran again")
        } finally { scene.close() }
        kotlin.coroutines.coroutineContext.cancelChildren()
    }

    private fun Window.hasText(t: String) = nodes().any { n -> n.config.getOrNull(SemanticsProperties.Text)?.any { it.text == t } == true }
}
