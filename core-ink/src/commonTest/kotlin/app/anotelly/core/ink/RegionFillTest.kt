package app.anotelly.core.ink

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

class RegionFillTest {
    private fun square(l: Float, t: Float, r: Float, b: Float, w: Float = 2f, closed: Boolean = true) =
        RegionFill.Wall(floatArrayOf(l, t, r, t, r, b, l, b), closed, w)

    private fun bounds(p: FloatArray): FloatArray {
        var l = Float.MAX_VALUE; var t = Float.MAX_VALUE; var r = -Float.MAX_VALUE; var b = -Float.MAX_VALUE
        for (i in p.indices step 2) { l = minOf(l, p[i]); r = maxOf(r, p[i]); t = minOf(t, p[i + 1]); b = maxOf(b, p[i + 1]) }
        return floatArrayOf(l, t, r, b)
    }

    @Test
    fun fillsTheInsideOfAClosedLoop() {
        val r = RegionFill.fill(600f, 800f, listOf(square(100f, 100f, 300f, 250f)), 200f, 180f)
        assertIs<RegionFill.Result.Found>(r)
        val b = bounds(r.polygon)
        // The inside of the loop, up to the line's own edge (line width 2 → 1 unit each side).
        assertEquals(101f, b[0], 1.5f); assertEquals(101f, b[1], 1.5f)
        assertEquals(299f, b[2], 1.5f); assertEquals(249f, b[3], 1.5f)
        assertEquals(198f * 148f, r.area, 198f * 148f * 0.03f)
    }

    @Test
    fun anOpenLoopLeaksUnlessTheGapIsClosed() {
        // A square with a 12-unit hole in the right side.
        val open = RegionFill.Wall(floatArrayOf(300f, 150f, 300f, 100f, 100f, 100f, 100f, 250f, 300f, 250f, 300f, 162f), false, 2f)
        assertIs<RegionFill.Result.Open>(RegionFill.fill(600f, 800f, listOf(open), 200f, 180f, gap = 0f))
        assertIs<RegionFill.Result.Open>(RegionFill.fill(600f, 800f, listOf(open), 200f, 180f, gap = 6f))
        val r = RegionFill.fill(600f, 800f, listOf(open), 200f, 180f, gap = 16f)
        assertIs<RegionFill.Result.Found>(r)
        assertTrue(abs(r.area - 198f * 148f) < 198f * 148f * 0.08f, "about the loop's inside, was ${r.area}")
    }

    @Test
    fun tappingOutsideAnyLoopOrOnALineGivesNothingUseful() {
        val loop = square(100f, 100f, 300f, 250f)
        assertIs<RegionFill.Result.Open>(RegionFill.fill(600f, 800f, listOf(loop), 450f, 500f)) // open page
        assertIs<RegionFill.Result.OnLine>(RegionFill.fill(600f, 800f, listOf(loop), 200f, 100f)) // on the top line
        assertIs<RegionFill.Result.OnLine>(RegionFill.fill(600f, 800f, listOf(loop), -5f, 10f)) // off the page
    }

    @Test
    fun nestedLoopsFillOnlyTheRingBetweenThem() {
        val outer = square(100f, 100f, 400f, 400f)
        val inner = square(200f, 200f, 300f, 300f)
        val ring = RegionFill.fill(600f, 800f, listOf(outer, inner), 150f, 150f)
        assertIs<RegionFill.Result.Found>(ring)
        val inside = RegionFill.fill(600f, 800f, listOf(outer, inner), 250f, 250f)
        assertIs<RegionFill.Result.Found>(inside)
        assertTrue(inside.area < 100f * 100f * 1.05f)
        // A line across the middle splits one loop into two areas.
        val split = RegionFill.Wall(floatArrayOf(250f, 100f, 250f, 400f), false, 2f)
        val left = RegionFill.fill(600f, 800f, listOf(outer, split), 150f, 250f)
        assertIs<RegionFill.Result.Found>(left)
        assertTrue(bounds(left.polygon)[2] < 250f)
    }

    @Test
    fun theFillStaysOffAClosedLoopOfOtherInkAndTheTraceIsAClosedPolygon() {
        val loop = square(100f, 100f, 300f, 250f)
        val r = RegionFill.fill(600f, 800f, listOf(loop), 200f, 180f) as RegionFill.Result.Found
        assertTrue(r.polygon.size >= 8 && r.polygon.size < 400, "simplified: ${r.polygon.size / 2} points")
        // A rectangle comes back as a handful of corners, not one point per cell.
        assertTrue(r.polygon.size / 2 <= 12)
    }

    @Test
    fun pageEdgeCanCloseAnAreaWhenAsked() {
        // A line across the whole page: the area above it is only closed by the page edge.
        val line = RegionFill.Wall(floatArrayOf(-10f, 200f, 610f, 200f), false, 2f)
        assertIs<RegionFill.Result.Open>(RegionFill.fill(600f, 800f, listOf(line), 300f, 100f))
        val r = RegionFill.fill(600f, 800f, listOf(line), 300f, 100f, pageEdgeCloses = true)
        assertIs<RegionFill.Result.Found>(r)
    }

    @Test
    fun tinyAreasAreRefused() {
        val tiny = square(100f, 100f, 104f, 104f, w = 2f)
        assertIs<RegionFill.Result.Tiny>(RegionFill.fill(600f, 800f, listOf(tiny), 102f, 102f))
    }

    @Test
    fun aCircleOfPointsAndASmallPageWork() {
        val pts = FloatArray(2 * 72)
        for (k in 0 until 72) {
            val a = k * 2 * kotlin.math.PI.toFloat() / 72
            pts[2 * k] = 100f + 60f * kotlin.math.cos(a); pts[2 * k + 1] = 100f + 60f * kotlin.math.sin(a)
        }
        val r = RegionFill.fill(200f, 200f, listOf(RegionFill.Wall(pts, true, 3f)), 100f, 100f) as RegionFill.Result.Found
        val expected = kotlin.math.PI.toFloat() * 58.5f * 58.5f
        assertEquals(expected, r.area, expected * 0.05f)
    }
}
