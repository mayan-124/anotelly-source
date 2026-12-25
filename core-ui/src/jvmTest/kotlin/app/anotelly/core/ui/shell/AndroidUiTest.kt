package app.anotelly.core.ui.shell

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.Density
import app.anotelly.core.ui.*
import app.anotelly.core.ui.design.Words
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlin.test.*

/** The Android screens (docs/features/android-clean-ui.md): what fits, what is where, and that nothing is lost. */
class AndroidUiTest {
    private val bar = listOf("Back to Library", "Undo", "Redo", "Pages", "More", "Add")

    @Test
    fun theToolInHandAlwaysHasAPlaceAndTheRestGoUnderAdd() {
        val tools = listOf("pen", "highlighter", "eraser", "lasso", "shape", "text")
        assertEquals(tools to emptyList(), AndroidBar.fit(tools, 6, "pen"))
        assertEquals(listOf("pen", "highlighter", "eraser", "lasso") to listOf("shape", "text"), AndroidBar.fit(tools, 4, "pen"))
        assertEquals(listOf("pen", "highlighter", "eraser", "text") to listOf("lasso", "shape"), AndroidBar.fit(tools, 4, "text"))
        // Every slot is at least 48 dp wide, beside Add, the colour and Beautify.
        for (width in listOf(320f, 360f, 390f, 412f, 599f)) for (live in listOf(false, true))
            assertTrue((AndroidBar.slots(width, 760f, live) + 2 + if (live) 1 else 0) * AndroidBar.CELL <= width, "$width $live")
        assertEquals(0, AndroidBar.colours(390f, 844f, 5, true, 8, 40f), "a phone has no room for quick colours")
        assertEquals(6, AndroidBar.colours(1600f, 900f, 7, true, 6, 40f), "a wide tablet shows the quick colours")
    }

    @Test
    fun aPhoneHasItsToolsAtTheFootAndATabletAtTheTop() {
        assertEquals(AndroidBar.Bars.Foot, AndroidBar.bars(390f, 844f))
        assertEquals(AndroidBar.Bars.One, AndroidBar.bars(844f, 390f), "a phone on its side keeps the page's height")
        assertEquals(AndroidBar.Bars.TwoRows, AndroidBar.bars(600f, 960f))
        assertEquals(AndroidBar.Bars.One, AndroidBar.bars(800f, 1232f))
        assertEquals(AndroidBar.Bars.One, AndroidBar.bars(1280f, 752f))
        assertTrue(AndroidBar.slots(800f, 1232f, true) >= 7, "one bar only where every everyday tool stands in it")
        assertTrue(AndroidBar.slots(600f, 960f, true) >= 7)
        assertFalse(AndroidBar.rail(412f), "a bar down the side would squeeze a phone's page")
        assertTrue(AndroidBar.rail(800f))
        assertEquals(1, AndroidBar.extras(360f), "the finger switch is in sight on the smallest phone")
        assertEquals(2, AndroidBar.extras(412f))
    }

    @Test
    fun aTabletHasItsOtherButtonsDownTheSideAwayFromTheWritingHand() = runTest {
        for (leftHanded in listOf(false, true)) {
            val rig = panelRig("Finger", leftHanded = leftHanded)
            showPanels(rig, 800, 1232, android = true) {
                settle()
                for (name in listOf("Undo", "Redo", "Finger draws", "Add page", "Pages", "Share")) {
                    val b = named(name).lastOrNull()?.boundsInRoot ?: fail("no $name down the side")
                    assertTrue(b.top > 56f, "$name is below the bar, not $b")
                    assertTrue(if (leftHanded) b.right <= 70f else b.left >= 730f, "$name is on the side, not $b (left-handed $leftHanded)")
                }
            }
        }
        coroutineContext.cancelChildren()
    }

    @Test
    fun aPhoneHasTwoSlimBarsAndAWideWindowOne() = runTest {
        val rig = panelRig("Finger")
        for ((width, height) in listOf(360 to 760, 390 to 844, 844 to 390, 600 to 960, 800 to 1232, 1280 to 752)) {
            showPanels(rig, width, height, android = true) {
                val where = "${width}x$height"
                settle()
                for (name in bar) {
                    val b = named(name).lastOrNull()?.boundsInRoot ?: fail("$where: no $name")
                    assertTrue(b.width >= 40f && b.height >= 40f, "$where: $name is only $b")
                    assertTrue(b.left >= -1f && b.right <= width + 1f && b.bottom <= height + 1f, "$where: $name is outside at $b")
                }
                for (name in listOf("Pen", "Eraser", "Highlighter")) assertTrue(named(name).isNotEmpty(), "$where: no $name")
                val pen = named("Pen").last().boundsInRoot; val back = named("Back to Library").last().boundsInRoot
                when (AndroidBar.bars(width.toFloat(), height.toFloat())) {
                    AndroidBar.Bars.Foot -> assertTrue(pen.top > height - 70, "$where: the tools are at the foot, not $pen")
                    AndroidBar.Bars.One -> assertTrue(pen.top < 56f, "$where: the tools are in the top bar, not $pen")
                    AndroidBar.Bars.TwoRows -> assertTrue(pen.top in 56f..112f, "$where: the tools are in the second row, not $pen")
                }
                assertTrue(has("Finger draws"), "$where: the finger switch is outside")
                assertTrue(back.top < 56f, "$where: Back is at the top")
                assertEquals(0f, rig.editor.viewport.topCover, "$where: nothing lies over the page")
                // The pen's options open from the pen in hand.
                click("Pen")
                assertEquals("pen", rig.shell.popover, where); rig.shell.popover = null; frames()
            }
        }
        coroutineContext.cancelChildren()
    }

    @Test
    fun everyButtonOfTheBarsSaysItsName() = runTest {
        val rig = panelRig("Finger")
        showPanels(rig, 800, 1232, android = true) {
            settle()
            fun written(word: String) = nodes().any { n -> n.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == word } }
            for (name in listOf("Back", "Undo", "Redo", "Add page", "Write", "Pages", "More", "Pen", "Highlight", "Eraser", "Select", "Shapes", "Text", "Picture", "Add"))
                assertTrue(written(name), "no $name under a button")
            click("Finger draws"); assertFalse(rig.app.fingerDraws)
            assertTrue(written("Scroll"), "the switch says what a finger does now")
        }
        coroutineContext.cancelChildren()
    }

    @Test
    fun aToolWithoutRoomIsUnderAddAndComesIntoTheBarWhenTaken() = runTest {
        val rig = panelRig("Finger")
        showPanels(rig, 360, 760, android = true) {
            settle()
            assertFalse(has("Text"), "no room for Text at 360")
            click("Add")
            for (name in listOf("Text", "Shape", "Stickers", "Paste")) assertTrue(has(name), "Add offers no $name: ${nodes().map(::name).filter { it.isNotEmpty() }}")
            assertFalse(has("Star"), "stickers stay folded")
            click("Text")
            assertEquals(Tool.Text, rig.editor.tools.tool)
            val b = named("Text").last().boundsInRoot
            assertTrue(b.top > 690f, "the tool in hand is in the bar: $b")
        }
        coroutineContext.cancelChildren()
    }

    @Test
    fun moreIsAShortListAndAllToolsUnfoldsTheRest() = runTest {
        val rig = panelRig("Finger")
        showPanels(rig, 390, 844, android = true) {
            settle()
            click("More")
            for (name in listOf("Share", "Add page", "Settings", "Finger draws", "All tools")) assertTrue(has(name), "no $name in More")
            assertFalse(has("Flashcards"))
            click("Finger draws"); assertFalse(rig.app.fingerDraws, "More turns finger drawing off")
            click("More"); click("All tools")
            assertTrue(has("Search actions") && has("Arrange the tools"), "every action is still there: ${nodes().map(::name).filter { it.isNotEmpty() }}")
        }
        coroutineContext.cancelChildren()
    }

    @Test
    fun aLeftHandedWriterReachesThePensFromTheOtherSide() = runTest {
        val rig = panelRig("Finger", leftHanded = true)
        showPanels(rig, 390, 844, android = true) {
            settle()
            assertTrue(named("Add").last().boundsInRoot.left < named("Pen").last().boundsInRoot.left)
        }
        coroutineContext.cancelChildren()
    }

    @Test
    fun theOtherToolbarsCanStillBeChosenAndTheChoiceIsKept() = runTest {
        val rig = panelRig("Finger")
        assertTrue(rig.app.settings.simpleBar, "Simple is the default")
        rig.app.settings.updateSimpleBar(false); advanceUntilIdle()
        showPanels(rig, 1280, 800, android = true) { settle(); assertFalse(has("Add"), "the shelf is back"); assertTrue(has("Insert")) }
        rig.app.settings.updateSimpleBar(true); rig.app.settings.updateSimpleBar(false); advanceUntilIdle()
        rig.app.settings.load(); advanceUntilIdle()
        assertFalse(rig.app.settings.simpleBar, "the choice is saved")
        coroutineContext.cancelChildren()
    }

    @Test
    fun windowsIsDrawnAsBefore() = runTest {
        val rig = panelRig()
        showPanels(rig, 1280, 800) { settle(); assertFalse(has("Add"), "Windows has no Android bar"); assertTrue(has("Insert")) }
        coroutineContext.cancelChildren()
    }

    @Test
    fun theButtonsSayEverydayWordsAndTheToolSearchFindsThem() = runTest {
        val rig = panelRig("Finger")
        Words.plain = true
        try {
            val acts = buildShellActions(ShellContext(rig.app, rig.editor, rig.platform, rig.shell))
            assertEquals(acts.map { it.name }.toSet().size, acts.map { Words.say(it.name) }.toSet().size, "no two actions end up with one name")
            assertEquals("flashcards", ActionSearch.search(acts, "study cards").first().id)
            assertEquals("flashcards", ActionSearch.search(acts, "flashcards").first().id, "the old name still works")
            showPanels(rig, 390, 844, android = true) {
                settle()
                click("Add")
                for (name in listOf("Select", "Cover tape", "Study card", "Picture", "Mind map")) assertTrue(has(name), "no $name: ${nodes().map(::name).filter { it.isNotEmpty() }}")
            }
        } finally { Words.plain = false }
        assertEquals("Lasso", Words.say("Lasso"), "Windows keeps its words")
        coroutineContext.cancelChildren()
    }

    private class Screen(private val scene: ImageComposeScene) {
        private var t = 0L
        fun frames() = repeat(6) { t += 16_000_000L; scene.render(t) }
        private fun all(n: SemanticsNode): List<SemanticsNode> = listOf(n) + n.children.flatMap { all(it) }
        private fun nodes() = scene.semanticsOwners.flatMap { all(it.rootSemanticsNode) }
        private fun names(n: SemanticsNode) = n.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty() +
            n.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text }
        fun has(name: String) = nodes().any { name in names(it) }
        fun click(name: String) {
            val n = nodes().lastOrNull { name in names(it) && it.config.contains(SemanticsActions.OnClick) } ?: fail("no clickable '$name'")
            n.config[SemanticsActions.OnClick].action!!.invoke(); frames()
        }
    }

    private fun screen(app: AppState, settings: Boolean, width: Int, body: Screen.() -> Unit) {
        val actions = PlatformActions(importPdf = {})
        val scene = ImageComposeScene(width, 844, Density(1f), Dispatchers.Unconfined) {
            AnotellyTheme(dark = false) {
                CompositionLocalProvider(LocalAndroidUi provides true) {
                    if (settings) SettingsScreen(app, actions, "1.0", onPenTest = null) else LibraryScreen(app, actions)
                }
            }
        }
        try { Screen(scene).apply { frames(); body() } } finally { scene.close() }
    }

    @Test
    fun theLibraryKeepsEverythingInSightOrInItsMenu() = runTest {
        val rig = panelRig("Finger"); rig.app.library.refresh(); advanceUntilIdle()
        screen(rig.app, settings = false, width = 390) {
            advanceUntilIdle(); frames()
            for (name in listOf("Search titles and notes", "More", "All", "Recent", "Favourites", "Import PDF", "Quick note", "New notebook")) assertTrue(has(name), "no $name")
            assertFalse(has("Continue where you left off") || has("Your week"), "the cards are gone")
            click("More")
            for (name in listOf("Select", "Sort and view", "Study plan", "Study timer", "Import PDF", "Trash", "Settings")) assertTrue(has(name), "no $name in the menu")
        }
        coroutineContext.cancelChildren()
    }

    @Test
    fun settingsOnAPhoneAreAListThatOpensOneGroup() = runTest {
        val rig = panelRig("Finger")
        screen(rig.app, settings = true, width = 390) {
            assertTrue(has("Pen and writing") && has("Appearance") && !has("Text size"))
            click("Appearance")
            assertTrue(has("Text size and contrast") && !has("Text size"), "the group is open, its headings closed")
            click("Text size and contrast")
            assertTrue(has("Text size"), "the heading is open")
            click("Back to Settings")
            assertTrue(has("Pen and writing") && !has("Text size"), "back to the list")
        }
        coroutineContext.cancelChildren()
    }
}
