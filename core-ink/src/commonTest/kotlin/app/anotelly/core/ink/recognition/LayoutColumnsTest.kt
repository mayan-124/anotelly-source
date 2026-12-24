package app.anotelly.core.ink.recognition

import kotlin.test.*

class LayoutColumnsTest {
    private val font = object : FontMetrics {
        override val xHeight = 0.5f
        override val capHeight = 0.7f
        override fun shape(text: String) = TextShape(0f, -0.5f, text.length * 0.5f, 0f)
    }
    private fun metrics(left: Float) = InkMetrics(left, 10f, left + 20, 20f, 20f, 10f)
    private fun word(left: Float, text: String?) = Typesetter.Item(metrics(left), text)

    @Test fun longHeadingAndNumbersKeepColumnStarts() {
        for (indent in listOf(0f, 25f)) for (snap in listOf(0f, 0.5f, 1f)) {
            val words = listOf(word(indent, "longheading"), word(100f, "42"), word(200f, "description"))
            val placements = Typesetter.place(metrics(indent), words, font, TypesetOptions(snapping = snap), 260f)
            for ((i, p) in placements.withIndex()) {
                assertNotNull(p)
                assertEquals(words[i].ink.left, p.originX, 0.01f)
                val right = p.originX + p.size * p.stretch * font.shape(words[i].text!!).width
                assertTrue(right <= (words.getOrNull(i+1)?.ink?.left ?: 260.01f))
            }
        }
    }

    @Test fun skippedInkSeparatesRuns() {
        val words = listOf(word(5f, "a"), word(30f, null), word(58f, "name"))
        val placed = Typesetter.place(metrics(5f), words, font, TypesetOptions(snapping = 1f))
        assertNull(placed[1])
        assertEquals(58f, placed[2]!!.originX)
    }
}
