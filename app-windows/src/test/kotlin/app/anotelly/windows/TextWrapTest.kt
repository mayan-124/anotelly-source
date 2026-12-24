package app.anotelly.windows

import app.anotelly.windows.export.TextWrap
import kotlin.test.Test
import kotlin.test.assertEquals

class TextWrapTest {
    @Test
    fun wrapsAtWordsAndKeepsLineBreaks() {
        val measure = { s: String -> s.length.toFloat() }
        assertEquals(listOf("one two", "three", "", "four"), TextWrap.lines("one two three\n\nfour", 8f, measure))
        assertEquals(listOf("supercalifragilistic"), TextWrap.lines("supercalifragilistic", 5f, measure))
    }
}
