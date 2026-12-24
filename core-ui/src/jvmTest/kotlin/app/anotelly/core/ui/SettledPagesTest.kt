package app.anotelly.core.ui

import app.anotelly.core.model.BrushSpec
import app.anotelly.core.model.Rect
import app.anotelly.core.model.Stroke
import app.anotelly.core.model.StrokePoints
import kotlin.random.Random
import kotlin.test.*

class SettledPagesTest {
    private val released = ArrayList<String>()
    private var clock = 0L
    private fun cache(max: Int = 3) = SettledPages<String>(max, now = { clock }) { released += it }
    private fun SettledPages<String>.settle(scale: Float) { repeat(SettledPages.SETTLE_FRAMES + 1) { beginFrame(scale) } }
    private fun stroke(id: String, x: Float, y: Float, w: Float = 6f, h: Float = 6f) = Stroke(id, BrushSpec("pen", 0, 1f), StrokePoints.Builder().apply { add(x, y, .5f, 0f, 0f, 0); add(x + w, y + h, .5f, 0f, 0f, 9) }.build())
    private val ink = List(100) { stroke("s$it", it % 10 * 20f, it / 10 * 20f) }

    /** One frame as the canvases do it; returns how many strokes went into a picture. */
    private fun SettledPages<String>.frame(page: String, ink: List<Stroke>, scale: Float = 1f, busy: Boolean = false, budget: Float = 0f, ready: Boolean = true): Int {
        beginFrame(scale); var n = 0
        build(page, ink, scale, plan(page, ink, scale), worth = ink.size >= SettledPages.MIN_STROKES, busy = busy, budgetMs = budget, make = { "$page@$scale#${ink.size}" }, paint = { _, l -> n += l.size; ready })
        return n
    }

    @Test fun aPictureIsMadeOnlyAfterTheZoomHeldStillAndALittlePerFrame() {
        val c = cache(); val each = ArrayList<Int>(); var frames = 0
        while (c.count == 0) { each += c.frame("p", ink); assertNotNull(c.nextFrameIn()); assertTrue(frames++ < 200) }
        assertEquals(List(SettledPages.SETTLE_FRAMES) { 0 }, each.take(SettledPages.SETTLE_FRAMES)); assertEquals(100, each.sum()); assertTrue(each.max() <= 6, "$each")
        assertEquals(0, c.frame("p", ink)); assertNull(c.nextFrameIn(), "nothing left to do"); assertTrue(c.plan("p", ink, 1f)!!.exact)
    }

    @Test fun anEditNeverMakesAPictureInItsFrame() {
        val c = cache(); c.settle(1f); while (c.count == 0) c.frame("p", ink)
        var now = ink; repeat(40) { i -> now = now + stroke("new$i", 5f, 5f + i); assertEquals(0, c.frame("p", now)); clock += 100 }; assertEquals(40, c.plan("p", now, 1f)!!.over.size)
        now = now.filter { it.id != "s50" }; assertEquals(0, c.frame("p", now)); assertEquals(SettledPages.REST_MS, c.nextFrameIn())
        clock += SettledPages.REST_MS + 1; assertEquals(0, c.frame("p", now, busy = true), "not while the pen is down"); assertTrue(c.frame("p", now) > 0, "after a rest")
        // Writing goes on while it is made: it is finished as begun, and what is new lies on top.
        val more = now + stroke("late", 9f, 9f); var n = 0; while (c.working) { c.frame("p", more); assertTrue(n++ < 100) }
        assertEquals(listOf("late"), c.plan("p", more, 1f)!!.over.map { it.id }); assertEquals(1, released.size, "the old picture is released once")
    }

    @Test fun writingWithoutARestRenewsThePictureBeforeTooMuchPilesUp() {
        val c = cache(); c.settle(1f); while (c.count == 0) c.frame("p", ink); var now = ink; var worst = 0
        repeat(600) { i -> now = now + stroke("n$i", 3f, 3f); c.frame("p", now); clock += 20; worst = maxOf(worst, c.plan("p", now, 1f)!!.over.size) }
        assertTrue(worst < SettledPages.PILE * 2.2, "$worst strokes over the picture")
    }

    @Test fun theOldestPictureGoesFirstAndEveryDroppedPictureIsReleased() {
        val c = cache(2); c.settle(1f); c.put("a", 1f, ink, "A"); c.beginFrame(1f); c.put("b", 1f, ink, "B"); c.beginFrame(1f); c.plan("a", ink, 1f); c.beginFrame(1f); c.put("c", 1f, ink, "C")
        assertEquals(listOf("B"), released); assertEquals(2, c.count); c.put("a", 1f, ink, "A2"); assertEquals(listOf("B", "A"), released); c.drop(); assertEquals(0, c.count); assertEquals(4, released.size)
    }

    @Test fun halfAPictureIsNeverShown() {
        val c = cache(); c.settle(1f); c.frame("p", ink); assertTrue(c.working); assertNull(c.plan("p", ink, 1f)); c.frame("p", ink, 2f); assertFalse(c.working, "zoomed: begun in vain"); assertEquals(1, released.size)
        c.settle(1f); c.frame("p", ink, ready = false); assertFalse(c.working); assertEquals(2, released.size); assertNotNull(c.nextFrameIn(), "tried again later")
        assertFailsWith<IllegalStateException> { c.beginFrame(1f); c.build("p", ink, 1f, null, true, false, make = { "x" }, paint = { _, _ -> error("cannot draw") }) }; assertFalse(c.working); assertEquals("x", released.last())
    }

    @Test fun pagesTakeTurns() {
        val c = cache(); c.settle(1f); var n = 0
        while (c.count < 2) { c.beginFrame(1f); for (p in listOf("a", "b")) c.build(p, ink, 1f, c.plan(p, ink, 1f), true, false, 0f, make = { p }, paint = { _, _ -> true }); assertTrue(n++ < 100) }
        assertTrue(released.isEmpty(), "none was begun in vain")
        // A page that left the screen does not hold up the next one.
        c.frame("gone", ink); assertTrue(c.working); repeat(3) { c.frame("a", ink) }; repeat(60) { c.frame("next", ink) }; assertNotNull(c.plan("next", ink, 1f))
    }

    @Test fun anEarlierPictureIsDrawnScaledUntilTheNewOneIsReadyButNotTooFarOff() {
        val c = cache(); c.settle(1f); c.put("p", 1f, ink, "pic"); assertEquals(1f, c.plan("p", ink, 1.002f)?.ratio); assertEquals(1.5f, c.plan("p", ink, 1.5f)?.ratio); assertNull(c.plan("p", ink, 3f), "too soft"); assertNull(c.plan("p", ink, .4f)); assertNull(c.plan("q", ink, 1f))
        assertEquals(1, c.plan("p", ink + stroke("n", 1f, 1f), 1.5f)!!.over.size, "with the newest ink"); repeat(8) { c.frame("p", ink, 1.5f) }; assertTrue(c.working); assertEquals(1.5f, c.plan("p", ink, 1.5f)?.ratio); repeat(40) { c.frame("p", ink, 1.5f) }; assertEquals(1f, c.plan("p", ink, 1.5f)?.ratio)
    }

    @Test fun smallPagesAndHugePagesAreDrawnLive() {
        val screen = 1200f * 1900f; assertFalse(SettledPages.worthIt(20, 1000f * 1400f, screen)); assertTrue(SettledPages.worthIt(400, 1200f * 1700f, screen)); assertFalse(SettledPages.worthIt(400, 4800f * 6800f, screen), "zoomed far in the culling does the work")
    }

    /** Whatever happened to the ink: at every point the strokes shown, in order, are those of the page. */
    @Test fun pictureAndPlanAlwaysMakeThePage() {
        val rnd = Random(7)
        repeat(1500) { round ->
            val old = List(rnd.nextInt(0, 14)) { stroke("s$it", rnd.nextInt(60).toFloat(), rnd.nextInt(60).toFloat(), rnd.nextInt(1, 30).toFloat(), rnd.nextInt(1, 30).toFloat()) }; val new = old.toMutableList()
            repeat(rnd.nextInt(0, 6)) { k ->
                when (rnd.nextInt(6)) {
                    0, 1 -> new += stroke("n$round-$k", rnd.nextInt(60).toFloat(), rnd.nextInt(60).toFloat(), 12f, 9f)
                    2 -> if (new.isNotEmpty()) new.removeAt(rnd.nextInt(new.size))
                    3 -> new.add(rnd.nextInt(new.size + 1), stroke("m$round-$k", rnd.nextInt(60).toFloat(), rnd.nextInt(60).toFloat(), 8f, 20f))
                    4 -> if (new.size > 1) { val s = new.removeAt(rnd.nextInt(new.size)); new.add(rnd.nextInt(new.size + 1), s) }
                    else -> if (new.isNotEmpty()) { val i = rnd.nextInt(new.size); new[i] = stroke(new[i].id, rnd.nextInt(60).toFloat(), rnd.nextInt(60).toFloat(), 10f, 10f) }
                }
            }
            val p = SettledPages.compare("pic", 1f, old, new); for (a in p.spots.indices) for (b in 0 until a) assertFalse(p.spots[a].intersects(p.spots[b]), "a spot is drawn twice")
            fun at(l: List<Stroke>, x: Float, y: Float) = l.filter { it.bounds().contains(x, y) }.map { System.identityHashCode(it) }
            for (gx in 0..30) for (gy in 0..30) { val x = gx * 3f + .5f; val y = gy * 3f + .5f; val shown = (if (p.spots.any { it.contains(x, y) }) at(p.below, x, y) else at(old, x, y)) + at(p.over, x, y); assertEquals(at(new, x, y), shown, "round $round at $x,$y") }
        }
    }
}
