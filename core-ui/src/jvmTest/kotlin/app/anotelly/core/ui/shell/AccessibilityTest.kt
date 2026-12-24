package app.anotelly.core.ui.shell

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import app.anotelly.core.model.*
import app.anotelly.core.model.oplog.Operation
import app.anotelly.core.ui.*
import app.anotelly.core.ui.design.*
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.test.runTest
import kotlin.test.*

/** Screen readers, contrast (docs/features/accessibility.md). */
class AccessibilityTest {
    @Test fun strongContrastReachesSevenToOneInEveryTheme() {
        fun check(n: String, c: DsColors) { for (p in c.contrastPairs()) { val min = when { p.name.startsWith("outline") -> 5.0; p.min < 4.5 -> 3.0; else -> 7.0 }; assertTrue(p.ratio >= min - .01, "$n: ${p.name} is ${p.ratio}") } }
        try {
            DeskTheme.strong = true
            for (t in DeskTheme.entries) for (night in listOf(false, true)) { DeskTheme.current = t; val k = deskTokens(night); check("$t $night", k.colors); check("$t $night shelf", k.shelf.colors); for (p in k.band.contrastPairs().filter { it.name.startsWith("onSurface") || it.name.startsWith("muted") }) assertTrue(p.ratio >= 7, "$t band ${p.name} ${p.ratio}") }
            for (d in listOf(false, true)) check("dialogs $d", dsColors(DesignTheme.Neutral, d).strengthened())
        } finally { DeskTheme.strong = false; DeskTheme.current = DeskTheme.Desk }
    }

    @Test fun aScreenReaderHearsThePageAndCanTurnIt() = runTest {
        val r = panelRig(); val e = r.editor; val p = r.page
        fun text(id: String, y: Float, t: String, list: String? = null) = Operation.PutElement(p, PageElement(id, ElementKind.Text.id, 50f, y, 300f, 30f, text = t, list = list))
        e.perform(listOf(text("b", 200f, "Second"), text("a", 60f, "Photosynthesis"), text("c", 300f, "[x] Light\nWater", Checklist.LIST), Operation.PutElement(p, PageElement("i", ElementKind.Image.id, 50f, 400f, 90f, 90f, alt = "A leaf"))))
        assertEquals("Page 1 of 3. Photosynthesis. Second. Light (Done), Water. Picture: A leaf", pageInWords(e, 0)); assertEquals("Page 2 of 3. Empty", pageInWords(e, 1)); r.addInk(); assertTrue(pageInWords(e, 0).endsWith("There is handwriting on this page."))
        showPanels(r, 1200, 860, sizesViewport = true) {
            val n = nodes().single { name(it).startsWith("Page 1 of 3. ") }; val acts = n.config.getOrNull(androidx.compose.ui.semantics.SemanticsActions.CustomActions)!!; assertEquals(listOf("Next page", "Read the handwriting"), acts.map { it.label })
            assertTrue(acts[0].action()); settle(); assertTrue(nodes().any { name(it) == "Page 2 of 3. Empty" })
            r.shell.openSheet(ShellSheetPage.Colour); settle(); assertTrue(nodes().any { it.config.contains(SemanticsProperties.Heading) }, "sheets have headings to jump to")
        }
        coroutineContext.cancelChildren()
    }
}
