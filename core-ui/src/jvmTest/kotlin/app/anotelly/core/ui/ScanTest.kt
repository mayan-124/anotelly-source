package app.anotelly.core.ui

import app.anotelly.core.model.PictureEdit
import app.anotelly.core.model.Rect
import app.anotelly.core.storage.CachedWord
import java.awt.Color
import java.awt.GradientPaint
import java.awt.Polygon
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import kotlin.math.abs
import kotlin.random.Random
import kotlin.test.*
import kotlinx.coroutines.runBlocking

class ScanTest {
    /** A photo of a sheet with lines of writing, on [desk], lit from one side. */
    private fun photo(q: List<Float>, desk: Color, w: Int = 1200, h: Int = 1600, shade: Int = 90): Pixels {
        val img = BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB); val g = img.createGraphics()
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
        g.color = desk; g.fillRect(0, 0, w, h)
        val x = IntArray(4) { (q[it * 2] * w).toInt() }; val y = IntArray(4) { (q[it * 2 + 1] * h).toInt() }
        g.color = Color(238, 236, 228); g.fill(Polygon(x, y, 4)); g.color = Color(40, 44, 80)
        for (i in 2..17) { val t = i / 20f; fun at(a: Int, b: Int, k: Float) = Pair(x[a] + (x[b] - x[a]) * k, y[a] + (y[b] - y[a]) * k)
            val l = at(0, 3, t); val r = at(1, 2, t)
            for (j in 2..14 step 2) { val m = j / 17f; g.fillRect((l.first + (r.first - l.first) * m).toInt(), (l.second + (r.second - l.second) * m).toInt(), w / 22, 7) } }
        g.paint = GradientPaint(0f, 0f, Color(0, 0, 0, 0), w.toFloat(), h.toFloat(), Color(0, 0, 0, shade)); g.fillRect(0, 0, w, h); g.dispose()
        val r = Random(3); val d = IntArray(w * h).also { img.getRGB(0, 0, w, h, it, 0, w) }
        return Pixels(w, h, IntArray(d.size) { i -> val n = r.nextInt(-7, 8); (255 shl 24) or listOf(16, 8, 0).fold(0) { a, s -> a or (((d[i] shr s and 255) + n).coerceIn(0, 255) shl s) } })
    }

    @Test fun findsTheSheetOnDifferentTables() {
        val straight = listOf(.12f, .1f, .88f, .1f, .88f, .9f, .12f, .9f); val slanted = listOf(.2f, .14f, .86f, .08f, .93f, .88f, .08f, .8f); val turned = listOf(.35f, .06f, .92f, .3f, .64f, .93f, .08f, .66f)
        for ((name, desk) in listOf("dark" to Color(52, 44, 40), "wood" to Color(176, 128, 82), "blue cloth" to Color(90, 110, 170), "grey" to Color(140, 140, 142))) for ((i, q) in listOf(straight, slanted, turned).withIndex()) {
            val got = assertNotNull(Paper.find(photo(q, desk)), "$name $i")
            // Any of the four may come first; the order around the sheet stays.
            val off = (0 until 4).minOf { s -> (0 until 8).maxOf { abs(got[(it + s * 2) % 8] - q[it]) } }
            assertTrue(off < .02f, "$name $i is off by $off: $got"); assertTrue(PictureEdit(corners = got).validQuad())
        }
    }
    @Test fun noSheetGivesNoAnswer() {
        assertNull(Paper.find(Pixels(400, 300, IntArray(120_000) { -0x5f6f7f80 or (255 shl 24) })))
        val r = Random(1); assertNull(Paper.find(Pixels(400, 300, IntArray(120_000) { (255 shl 24) or r.nextInt(0xffffff) })))
        assertNull(Paper.find(Pixels(3, 2, IntArray(6))))
    }
    @Test fun cleaningTakesTheShadowAwayAndKeepsTheInk() = runBlocking {
        val q = listOf(.12f, .1f, .88f, .1f, .88f, .9f, .12f, .9f)
        val flat = photo(q, Color.DARK_GRAY, shade = 150).render(PictureEdit(corners = Paper.find(photo(q, Color.DARK_GRAY, shade = 150))!!), 1200)
        fun lum(p: Pixels, x: Float, y: Float): Int { var s = 0; for (dy in -3..3) for (dx in -3..3) s += p.data[((y * p.height).toInt() + dy) * p.width + (x * p.width).toInt() + dx].let { ((it shr 16 and 255) + (it shr 8 and 255) + (it and 255)) / 3 }; return s / 49 }
        assertTrue(lum(flat, .05f, .05f) - lum(flat, .95f, .95f) > 60, "the photo has a shadow")
        for (look in listOf(ScanLook.Document, ScanLook.Grey, ScanLook.Ink)) { val c = Paper.clean(flat, look, .5f); for ((x, y) in listOf(.05f to .05f, .95f to .95f, .95f to .05f)) assertTrue(lum(c, x, y) > 244, "$look at $x,$y is ${lum(c, x, y)}"); assertTrue(c.data.count { (it and 255) < 120 } > c.data.size / 100, "$look keeps the ink") }
        assertSame(flat, Paper.clean(flat, ScanLook.Photo, 1f))
    }
    @Test fun wordsLieOnTheTurnedPicture() {
        val p = SearchPicture("a", Rect(100f, 100f, 300f, 200f))
        assertEquals(Rect(100f, 100f, 200f, 150f), p.place(Rect(0f, 0f, .5f, .5f)))
        val t = p.copy(turned = 180f).place(Rect(0f, 0f, .5f, .5f)); assertEquals(200f, t.left, .01f); assertEquals(200f, t.bottom, .01f)
        assertEquals("one two\nthree", linesOf(listOf("one" to Rect(0f, 0f, .1f, .1f), "two" to Rect(.2f, .01f, .3f, .1f), "three" to Rect(0f, .2f, .1f, .3f)).map { CachedWord(it.first, emptyList(), it.second) }))
    }
    @Test fun findReadsEachPictureOnceAndKeepsLockedWordsOffTheDisk() = runBlocking {
        val written = HashMap<String, List<CachedWord>>(); var reads = 0
        val disk = object : app.anotelly.core.storage.SearchCache {
            override fun revision(strokes: List<app.anotelly.core.model.Stroke>, options: List<String>) = "r"
            override fun read(book: String, page: String, revision: String) = written["$book/$page"]
            override fun write(book: String, page: String, revision: String, words: List<CachedWord>) { written["$book/$page"] = words }
            override fun clear() = written.clear()
        }
        val reader = object : PictureReader { override suspend fun read(picture: ByteArray): List<CachedWord> { reads++; return listOf(CachedWord("photosynthesis", emptyList(), Rect(0f, 0f, 1f, .1f))) } }
        val index = HandwritingIndex(null, disk, null, pictures = { reader }, secret = { it == "locked" })
        val page = SearchPage("p", emptyList(), emptyList(), listOf(SearchPicture("a", Rect(0f, 0f, 200f, 100f))))
        val o = app.anotelly.core.ink.recognition.ReadingOptions("en-US")
        for (book in listOf("open", "locked")) repeat(2) { val (hits, skipped) = index.find(book, page, o, "synthesis") { ByteArray(1) }; assertEquals(listOf(Rect(0f, 0f, 200f, 10f)), hits.single().rects); assertFalse(skipped) }
        assertEquals(2, reads); assertEquals(setOf("open/picture:a"), written.keys)
        index.forget("locked"); index.find("locked", page, o, "x") { ByteArray(1) }; assertEquals(3, reads)
    }
}
