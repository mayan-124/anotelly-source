package app.anotelly.core.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TextLinesTest {
    private val m: (String) -> Float = { it.length * 10f }
    private fun box(text: String, w: Float = 100f, vararg f: Pair<String, String>) =
        PageElement("t", ElementKind.Text.id, 0f, 0f, w, 50f, text = text, fontSize = 10f)

    @Test fun wrapsAtWidth() {
        val rows = TextLines.layout(box("aaa bbb ccc ddd"), m)
        assertEquals(listOf("aaa bbb", "ccc ddd"), rows.map { it.text })
    }

    @Test fun keepsParagraphsAndBlankLines() {
        val rows = TextLines.layout(box("one\n\ntwo"), m)
        assertEquals(listOf("one", "", "two"), rows.map { it.text })
    }

    @Test fun breaksAWordWiderThanTheBox() {
        val rows = TextLines.layout(box("abcdefghijklmnop"), m)
        assertTrue(rows.size >= 2)
        assertTrue(rows.all { it.width <= 100f })
        assertEquals("abcdefghijklmnop", rows.joinToString("") { it.text })
    }

    @Test fun listMarkersAndHangingIndent() {
        val e = box("first item that wraps around\nsecond", 120f).copy(list = "number")
        val rows = TextLines.layout(e, m)
        assertEquals("1.", rows[0].marker)
        assertNull(rows[1].marker)
        assertTrue(rows[0].indent > 0f && rows[1].indent == rows[0].indent)
        assertEquals("2.", rows.first { it.text == "second" }.marker)
        assertEquals("\u2022", TextLines.marker("bullet", 4))
        assertNull(TextLines.marker(null, 0))
    }

    @Test fun alignment() {
        val e = box("ab", 100f)
        val row = TextLines.layout(e, m).first()
        assertEquals(0f, TextLines.alignOffset(e, row))
        assertEquals(40f, TextLines.alignOffset(e.copy(align = "center"), row))
        assertEquals(80f, TextLines.alignOffset(e.copy(align = "end"), row))
    }

    @Test fun heightAndPadding() {
        val e = box("a\nb\nc")
        val rows = TextLines.layout(e, m)
        assertEquals(3 * 12.5f, TextLines.height(e, rows))
        val filled = e.copy(fill = 0x22FFFF00, lineGap = 2f)
        assertEquals(3 * 25f + 12f, TextLines.height(filled, TextLines.layout(filled, m)))
    }
}
