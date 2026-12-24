package app.anotelly.core.model

import app.anotelly.core.model.format.ManifestCodec
import kotlin.random.Random
import kotlin.test.*

/** Words with a look or a link of their own (docs/features/links-and-outline.md). */
class TextSpansTest {
    private fun box(text: String, spans: List<TextSpan>?, w: Float = 100f, list: String? = null) = PageElement("t", ElementKind.Text.id, 0f, 0f, w, 50f, text = text, fontSize = 10f, color = 7, spans = spans, list = list)
    private fun shape(e: PageElement) = TextSpans.runs(e, 0, 999).joinToString("|") { it.text + (if (it.bold) "*" else "") + (if (it.link != null) "@" else "") }

    @Test fun aLookGoesOnLettersAndComesOffAgain() {
        val t = "one two three"; var s = TextSpans.set(null, t.length, 4, 7) { it.copy(bold = true) }
        assertEquals("one |two*| three", shape(box(t, s)))
        s = TextSpans.set(s, t.length, 0, 5) { it.copy(link = "https://a.b") }; assertEquals("one @|t*@|wo*| three", shape(box(t, s)))
        s = TextSpans.set(s, t.length, 0, 13) { it.copy(link = null) }; assertEquals(listOf(TextSpan(4, 7, bold = true)), s, "equal neighbours are one again")
        assertNull(TextSpans.set(s, t.length, 0, 13) { it.copy(bold = null) })
        // Not bold in a bold box; a link has its own colour and a line.
        assertEquals("a*|b|c*", shape(box("abc", listOf(TextSpan(1, 2, bold = false))).copy(bold = true)))
        assertTrue(TextSpans.runs(box("abc", listOf(TextSpan(0, 3, link = "x"))), 0, 3).single().let { it.underline && it.color == TextSpans.LINK_COLOR })
        // The whole box made bold or plain: single words follow.
        val b = box("abc", listOf(TextSpan(1, 2, bold = true, color = 3))); assertEquals(listOf(TextSpan(1, 2, color = 3)), TextSpans.wholeBox(b, b.copy(bold = true)).spans)
    }

    @Test fun looksStayOnTheirLettersWhileTyping() {
        val s = listOf(TextSpan(4, 7, bold = true)); fun after(new: String, l: List<TextSpan> = s) = TextSpans.edited(l, "one two three", new)
        assertEquals(6 to 9, after("a one two three")!!.single().let { it.from to it.to }); assertEquals(s, after("one two"))
        assertEquals(4 to 8, after("one twox three")!!.single().let { it.from to it.to }, "typing on at the end stays bold"); assertEquals(5 to 8, after("one xtwo three")!!.single().let { it.from to it.to })
        assertEquals(4 to 7, after("one twox three", listOf(TextSpan(4, 7, link = "x")))!!.single().let { it.from to it.to }, "but a link does not grow")
        assertEquals(4 to 5, after("one 2 three")!!.single().let { it.from to it.to }, "a replaced word keeps its look"); assertNull(after("one  three")); assertNull(after(""))
        assertEquals(4 to 5, after("one three")?.single()?.let { it.from to it.to } ?: (4 to 5))
    }

    @Test fun anyEditLeavesAProperList() {
        val r = Random(5)
        repeat(3000) {
            var t = CharArray(r.nextInt(1, 20)) { "ab ".random(r) }.concatToString(); var s: List<TextSpan>? = null
            repeat(6) {
                if (r.nextBoolean()) { val a = r.nextInt(t.length + 1); val b = r.nextInt(t.length + 1); s = TextSpans.set(s, t.length, minOf(a, b), maxOf(a, b)) { x -> if (r.nextBoolean()) x.copy(bold = r.nextBoolean()) else x.copy(link = if (r.nextBoolean()) "l" else null) } }
                else { val a = r.nextInt(t.length + 1); val b = r.nextInt(a, t.length + 1); val n = t.take(a) + "xyz".take(r.nextInt(4)) + t.drop(b); s = TextSpans.edited(s, t, n); t = n }
                var at = 0; for (x in s.orEmpty()) { assertTrue(x.from >= at && x.to > x.from && x.to <= t.length, "$s in '$t'"); at = x.to }
                assertEquals(t, TextSpans.runs(box(t, s), 0, t.length).joinToString("") { it.text })
            }
        }
    }

    @Test fun wideWordsWrapEarlierAndPlainOnesAsBefore() {
        val text = "aaa bbb ccc  ddd\n\neeeeeeeeeeeeeeee f"; val e = box(text, listOf(TextSpan(0, 3, bold = true)))
        fun w(e: PageElement): (Int, Int) -> Float = { a, b -> TextSpans.runs(e, a, b).fold(0f) { s, r -> s + r.text.length * if (r.bold) 30f else 10f } }
        assertEquals(listOf("aaa", "bbb ccc", "ddd", "", "eeeeeeeeee", "eeeeee f"), TextLines.layout(e, w(e)) { it.length * 10f }.map { it.text.trim() })
        // Every row knows where it begins in the words.
        for (x in listOf(e, e.copy(spans = null))) for (row in TextLines.layout(x, w(x)) { it.length * 10f }) assertEquals(row.text, text.substring(row.from, row.from + row.text.length))
        assertEquals(TextLines.layout(e.copy(spans = null)) { it.length * 10f }.map { it.text }, TextLines.layout(e.copy(spans = null), w(e)) { it.length * 10f }.map { it.text })
    }

    @Test fun linkedWordsHaveAPlaceAndToDoMarksDoNotCount() {
        val e = box("[x] do it\nread this now", listOf(TextSpan(11, 15, link = "page:p")), 300f, Checklist.LIST); val w: (Int, Int) -> Float = { a, b -> (b - a) * 10f }
        val (r, link) = TextSpans.links(e, TextLines.layout(e, w) { it.length * 10f }, w).single(); assertEquals("page:p", link); assertEquals("this", TextSpans.words(e).substring(11, 15))
        assertEquals(40f, r.width, .01f); assertEquals(TextLines.lineHeight(e), r.top, .01f)
    }

    @Test fun olderAppsAreToldAndADamagedListIsHarmless() {
        val page = PageInfo("p", Template.Blank, 100f, 100f); val e = box("abc", listOf(TextSpan(1, 2, bold = true)))
        assertEquals(5, ManifestCodec.minorFor(listOf(page), { listOf(e) })); assertNull(ManifestCodec.minorFor(listOf(page), { listOf(e.copy(spans = null)) }))
        assertEquals(e, PageElement.decode(PageElement.encode(e))); assertFalse("spans" in PageElement.encode(e.copy(spans = null)))
        for (bad in listOf(TextSpan(-5, 99, bold = true), TextSpan(3, 1, bold = true), TextSpan(50, 60, link = "x"))) assertEquals("abc", TextSpans.runs(box("abc", listOf(bad, bad)), 0, 3).joinToString("") { it.text })
    }
}
