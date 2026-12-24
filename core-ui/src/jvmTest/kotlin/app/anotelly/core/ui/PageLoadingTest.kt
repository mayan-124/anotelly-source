package app.anotelly.core.ui

import app.anotelly.core.model.*
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Which pages are read in, and in what order, while scrolling a big notebook. */
class PageLoadingTest {
    @Test fun visiblePagesComeFirstMiddleOutThenTheOnesJustAfterAndBefore() {
        assertEquals(listOf(11, 10, 12, 13, 9, 14, 8, 15, 7), pageLoadOrder(10, 12, 100, ahead = 4).let { listOf(it[0], it[1], it[2], it[3], it[4], it[5], it[6], it[7], it[8]) })
        assertEquals(listOf(5), pageLoadOrder(5, 5, 1000, ahead = 0))
    }

    @Test fun neverAsksForAPageThatIsNotThere() {
        assertEquals(listOf(0, 1, 2, 3), pageLoadOrder(0, 0, 4))
        assertEquals(emptyList(), pageLoadOrder(0, -1, 10))
        assertEquals(emptyList(), pageLoadOrder(0, 0, 0))
        val order = pageLoadOrder(97, 140, 100)
        assertTrue(order.all { it in 0..99 } && order.toSet().size == order.size)
    }

    @Test fun pageAtYFindsTheBandForAnyPageCount() {
        val pages = List(1000) { PageInfo("p$it", Template.Blank, 595f, 842f) }
        val layout = PageLayout(pages)
        assertEquals(0, layout.pageAtY(-50f))
        assertEquals(999, layout.pageAtY(1e9f))
        for (i in listOf(0, 1, 17, 500, 998, 999)) {
            assertEquals(i, layout.pageAtY(layout.tops[i] + 10f), "page $i")
            assertEquals(i, layout.pageAtY(layout.tops[i] + layout.heights[i] - 1f), "bottom of page $i")
        }
    }

    @Test fun indexedPageIdsKeepTheFirstOccurrenceAndFollowAReorder() {
        val duplicate = "duplicate"
        val pages = List(1_000) { i ->
            PageInfo(if (i == 980 || i == 990) duplicate else "p$i", Template.Blank, 595f, 842f)
        }
        val vp = Viewport()
        vp.setLayout(pages)
        vp.setViewSize(643f, 900f)
        val old = vp.layout
        val queries = listOf("p0", "p500", "p999", duplicate, "p980", "missing")
        repeat(4) { for (id in queries) assertEquals(old.ids.indexOf(id), old.indexOf(id), id) }
        assertEquals(980, old.indexOf(duplicate))
        assertEquals(-1, PageLayout(emptyList()).indexOf("p0"))

        vp.setLayout(pages.reversed())
        val reordered = vp.layout
        for (id in queries) assertEquals(reordered.ids.indexOf(id), reordered.indexOf(id), id)
        assertEquals(9, reordered.indexOf(duplicate))
        assertEquals(980, old.indexOf(duplicate), "a newer layout cannot mutate the previous mapping")

        vp.restore(ViewMemory(1f, duplicate, 19, 10f, 0f))
        assertEquals(9, vp.memory()?.pageIndex, "saved view uses the first live match rather than the old position")
        vp.restore(ViewMemory(1f, "not present", 200, 10f, 0f))
        assertEquals(200, vp.memory()?.pageIndex, "missing saved ID falls back to its page position")
    }

    @Test fun visiblePagesFollowTheScroll() {
        val vp = Viewport()
        vp.setLayout(List(300) { PageInfo("p$it", Template.Blank, 600f, 800f) })
        vp.setViewSize(600f + 48f, 900f)
        val first = vp.visiblePages()
        assertEquals(0, first.first)
        vp.scrollToPage(200)
        val later = vp.visiblePages()
        assertTrue(200 in later, "page 200 should be on screen: $later")
        assertTrue(later.last - later.first <= 2)
    }

    @Test fun actualDrawWindowMatchesExhaustiveRowsWithoutCheckingEveryPage() {
        val layout = PageLayout(List(1_000) { i ->
            PageInfo("p$i", Template.Blank, 300f + i % 271, 120f + (i * 79 % 713) * 1.1f)
        })
        var maxLookups = 0
        var cases = 0
        val rows = listOf(0, 1, 17, 197, 500, 900, 998, 999)
        val scales = listOf(.075f, .2f, .5f, 1f, 1.35f, 2.75f, 8f)
        for (i in rows) for (scale in scales) for (height in listOf(0f, 24f * scale, 568f, 1928f)) {
            val top = layout.tops[i] * scale
            val bottom = top + layout.heights[i] * scale
            for (offset in listOf(-top, -bottom, -bottom - PageLayout.GAP * scale * .5f, height - top, -top + 0.03125f)) {
                val old = (0 until layout.size).filter { n ->
                    val y = layout.tops[n] * scale + offset
                    y <= height && y + layout.heights[n] * scale >= 0f
                }
                var lookups = 0
                assertEquals(old, layout.rowsToDraw(scale, offset, height) { lookups++ }.toList(),
                    "page $i zoom $scale height $height offset $offset")
                maxLookups = maxOf(maxLookups, lookups)
                cases++
            }
        }
        assertEquals(emptyList(), PageLayout(emptyList()).rowsToDraw(1f, 0f, 800f).toList())
        val invalid = PageLayout(listOf(PageInfo("bad", Template.Blank, 300f, -300f)))
        assertEquals(0..0, invalid.rowsToDraw(1f, 0f, 500f), "unsafe layout must defer to the canvas's exact clipping")
        assertTrue(maxLookups <= 20, "1,000 page stack used $maxLookups edge checks")
        println("$cases mixed-size draw windows matched exhaustive clipping: max $maxLookups edge checks over 1000 pages")
    }

    @Test fun hugeFiniteLayoutDoesNotSkipAnEarlierVisibleRowWhenFloatBottomsReverse() {
        val layout = PageLayout(listOf(536_870_400f, 2500f, 1f, 400f).mapIndexed { i, h ->
            PageInfo("p$i", Template.Blank, 600f, h)
        })
        val scale = .41f
        val offset = -220_117_920f
        val screenHeight = 600f
        fun visible(i: Int): Boolean {
            val y = layout.tops[i] * scale + offset
            return y <= screenHeight && y + layout.heights[i] * scale >= 0f
        }
        val old = (0 until layout.size).filter(::visible)
        assertEquals(listOf(1, 3), old)
        val fallback = layout.rowsToDraw(scale, offset, screenHeight) { error("unsafe bounds must not binary search") }
        assertEquals(0 until layout.size, fallback)
        assertEquals(old, fallback.filter(::visible))
    }
}
