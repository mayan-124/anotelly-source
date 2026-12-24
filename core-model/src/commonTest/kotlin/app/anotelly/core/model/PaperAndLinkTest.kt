package app.anotelly.core.model

import app.anotelly.core.model.format.ManifestCodec
import app.anotelly.core.model.oplog.Inverses
import app.anotelly.core.model.oplog.MetaKeys
import app.anotelly.core.model.oplog.OpLogCodec
import app.anotelly.core.model.oplog.OpLogEntry
import app.anotelly.core.model.oplog.Operation
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PaperAndLinkTest {
    @Test
    fun aPictureCanLeadBackToA3dView() {
        val view = "{\"id\":\"heart\",\"v\":[0.1,2]}"; val link = PageLink.Model(view)
        assertEquals(link, PageLink.decode(link.encode())); assertNull(PageLink.decode("model:")); assertNull(PageLink.decode("model:javascript"))
        // Versions without the atlas look at it as an address: it must not become one.
        assertNull(PageLink.web(link.encode()))
    }

    private fun roundTrip(op: Operation) = OpLogCodec.decodeFrame(OpLogCodec.encodeFrame(OpLogEntry("d", 1, 2, op)))!!.op

    @Test
    fun paperColourTravelsInTheLogAndTheManifestAndCanBeUndone() {
        for (op in listOf(Operation.SetPagePaper("p", 0x2E3640), Operation.SetPagePaper("p", null), Operation.AddPage(PageInfo("p", Template.Lined, 5f, 6f, paper = 0), 3),
            Operation.AddPage(PageInfo("p", Template.Custom, 5f, 6f, background = "a", paper = 0xFFFFFF), 0), Operation.AddPage(PageInfo("p", Template.Lined, 5f, 6f), 3))) assertEquals(op, roundTrip(op))
        val s = NotebookState(NotebookMeta("b", "t", 1, 1))
        s.apply(Operation.AddPage(PageInfo("p", Template.Lined, 50f, 60f), 0))
        val change = Operation.SetPagePaper("p", 0xFBF3DF)
        val back = Inverses.of(s, change)
        assertTrue(s.apply(change)); assertFalse(s.apply(change))
        assertEquals(0xFBF3DF, s.pages[0].paper)
        s.apply(Operation.EditMeta(MetaKeys.DEFAULT_PAPER, MetaKeys.paperValue(0x0A0B0C)))
        val json = ManifestCodec.encode(s.meta, s.pages)
        assertTrue("\"minorVersion\": 3" in json)
        val read = ManifestCodec.decode(json)
        assertEquals(0xFBF3DF to 0x0A0B0C, read.pages[0].paper to read.meta.defaultPaper)
        assertEquals(Template.Lined, app.anotelly.core.model.legacy.ManifestCodec.decode(json).pages[0].template, "an older app opens it")
        back.forEach { s.apply(it) }
        assertNull(s.pages[0].paper)
        assertFalse("paper" in ManifestCodec.encode(NotebookMeta("b", "t", 1, 1), s.pages), "nothing new is written without a colour")
        assertNull(MetaKeys.paperOf("nonsense")); assertNull(MetaKeys.paperOf("12"))
    }

    @Test
    fun linesShowOnEveryPaperAndDarkPaperIsKnown() {
        fun lum(c: Int) = 0.299 * ((c shr 16) and 255) + 0.587 * ((c shr 8) and 255) + 0.114 * (c and 255)
        for (p in PaperTint.entries) {
            assertTrue(kotlin.math.abs(lum(p.rgb) - lum(PaperTint.rule(p.rgb))) > 18, "${p.label} rule")
            assertTrue(kotlin.math.abs(lum(p.rgb) - lum(PaperTint.dot(p.rgb))) > 30, "${p.label} dot")
            assertEquals(p == PaperTint.Slate || p == PaperTint.Black, PaperTint.isDark(p.rgb), p.label)
        }
    }

    @Test
    fun onlyWebAndMailAddressesAreLinks() {
        assertEquals("https://example.org", PageLink.web("example.org")!!.url)
        assertEquals("https://example.org:8080/a?b=c", PageLink.web("example.org:8080/a?b=c")!!.url)
        assertEquals("http://a.b/c", PageLink.web(" http://a.b/c ")!!.url)
        assertEquals("mailto:me@example.org", PageLink.web("me@example.org")!!.url)
        for (bad in listOf("", "hello", "two words.org", "javascript:alert(1)", "file:///c:/x.exe", "intent://x#Intent;end", "https:example.org", "https://user@evil.org", "https://nodots", "data:text/html,x", "HTTPS://" + "a".repeat(3000) + ".org")) assertNull(PageLink.web(bad), bad)
        for (l in listOf(PageLink.Page("p1"), PageLink.Notebook("n1"), PageLink.Web("https://a.b/"))) assertEquals(l, PageLink.decode(l.encode()))
        assertNull(PageLink.decode("file:///etc")); assertNull(PageLink.decode(null)); assertNull(PageLink.decode("page:"))
        assertEquals("https://example.org/a_(b)?x=1", PageLink.firstIn("see (https://example.org/a_(b)?x=1), then")!!.url)
        assertEquals("https://www.example.org", PageLink.firstIn("go to www.example.org.")!!.url)
        assertNull(PageLink.firstIn("no address, not even a.b here"))
    }

    @Test
    fun headingsAreInReadingOrder() {
        val s = NotebookState(NotebookMeta("b", "t", 1, 1))
        fun text(id: String, y: Float, h: Int?, words: String = id) = PageElement(id, ElementKind.Text.id, 0f, y, 9f, 9f, text = words, heading = h)
        s.restorePage(PageInfo("p", Template.Blank, 50f, 60f), emptyList(), listOf(text("late", 40f, 2), text("body", 10f, null), text("early", 5f, 1), text("blank", 1f, 1, "  ")))
        s.restorePage(PageInfo("q", Template.Blank, 50f, 60f), emptyList(), listOf(text("next", 1f, 9, "two\nlines")))
        assertEquals(listOf("early" to 0, "late" to 1, "two lines" to 2), s.headings().map { it.title to it.level })
        assertEquals(listOf(0, 0, 1), s.headings().map { it.pageIndex })
    }

    @Test
    fun stickersAndTapeMarksStayInTheirBox() {
        assertTrue(Stickers.all.size >= 40, "${Stickers.all.size}")
        assertEquals(Stickers.all.size, Stickers.all.map { it.name }.distinct().size)
        assertEquals(Stickers.all.size, Stickers.all.map { it.label }.distinct().size)
        for (st in Stickers.all) for (l in st.layers) {
            assertTrue(l.points.size >= 6 && l.points.size % 2 == 0, st.name)
            assertTrue(l.points.all { it in -0.01f..1.01f }, "${st.name}: ${l.points.min()}..${l.points.max()}")
        }
        for (set in Stickers.StickerSet.entries) assertTrue(Stickers.all.count { it.set == set } >= 6, set.label)
        for (p in TapePattern.entries) for ((w, h) in listOf(200f to 20f, 12f to 300f, 5f to 5f, 2000f to 90f, 1f to 1f)) {
            val marks = TapeMarks.of(p, w, h)
            assertTrue(marks.size <= 600)
            for (m in marks) { assertNotNull(m); for (i in m.indices) assertTrue(m[i] in -1f..(if (i % 2 == 0) w else h) + 1f, "$p $w x $h") }
        }
    }
}
