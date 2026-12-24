package app.anotelly.core.ui.shell

import app.anotelly.core.ink.PenConfig
import app.anotelly.core.ink.WidthRange
import app.anotelly.core.ui.design.WidthClass
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The pure layout rules of the new shell (docs/features/desk-shell.md). */
class ShellLayoutTest {
    @Test
    fun deskSheetBreakpointsPreservePageSpace() {
        assertEquals(WidthClass.Compact, ShellLayout.of(599f).widthClass)
        assertEquals(WidthClass.Medium, ShellLayout.of(600f).widthClass)
        assertEquals(WidthClass.Medium, ShellLayout.of(839f).widthClass)
        assertEquals(WidthClass.Expanded, ShellLayout.of(840f).widthClass)
        assertTrue(ShellLayout.of(839f).sheetOverPage)
        assertTrue(!ShellLayout.of(840f).sheetOverPage)
        assertTrue(ShellLayout.of(840f, heightDp = 900f).sheetOverPage)
        assertTrue(ShellLayout.of(359f).narrowTopBar)
        assertTrue(!ShellLayout.of(360f).narrowTopBar)
    }

    @Test
    fun pdfShelfAddsSelectTextWithoutReorderingOtherTools() {
        val tools = listOf("pen", "highlighter", "eraser", "lasso", "shape", "text")
        assertEquals(tools, deskTools(false))
        assertEquals(tools + "selectText", deskTools(true))
    }

    @Test
    fun widthSliderIsLogarithmicAndStaysInRange() {
        val range = PenConfig.MIN_WIDTH to PenConfig.MAX_WIDTH
        fun position(width: Float) = WidthRange.position(width, range)
        fun widthAt(position: Float) = WidthRange.widthAt(position, range)
        assertEquals(0f, position(0f))
        assertEquals(1f, position(1000f))
        assertEquals(0.3f, widthAt(-1f))
        assertEquals(40f, widthAt(2f))
        var last = 0f
        for (i in 0..20) {
            val w = widthAt(i / 20f)
            assertTrue(w >= last, "monotonic at $i")
            last = w
        }
        // Thin pens get room: 0.8 to 8 spans more than a third of the slider.
        assertTrue(position(8f) - position(0.8f) > 0.3f)
        for (w in listOf(0.8f, 1.6f, 2.4f, 5f, 8f)) assertEquals(w, widthAt(position(w)), 0.11f)
    }
}
