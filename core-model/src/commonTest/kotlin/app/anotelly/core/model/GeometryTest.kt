package app.anotelly.core.model

import kotlin.math.PI
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class GeometryTest {
    @Test
    fun affineMapsAndComposes() {
        val r = Affine.rotate((PI / 2).toFloat(), 0f, 0f)
        assertEquals(0f, r.mapX(1f, 0f), 1e-5f); assertEquals(1f, r.mapY(1f, 0f), 1e-5f)
        val s = Affine.scale(2f, 10f, 10f)
        assertEquals(10f, s.mapX(10f, 10f)); assertEquals(30f, s.mapX(20f, 0f))
        val t = Affine.translate(5f, -5f).after(s)
        assertEquals(35f, t.mapX(20f, 0f)); assertEquals(2f, t.scaleFactor, 1e-5f)
        assertEquals(1f, r.scaleFactor, 1e-5f)
    }

    @Test
    fun polygonContainment() {
        val square = floatArrayOf(0f, 0f, 10f, 0f, 10f, 10f, 0f, 10f)
        assertTrue(polygonContains(square, 5f, 5f))
        assertFalse(polygonContains(square, 15f, 5f))
        val l = floatArrayOf(0f, 0f, 10f, 0f, 10f, 4f, 4f, 4f, 4f, 10f, 0f, 10f)
        assertTrue(polygonContains(l, 2f, 8f))
        assertFalse(polygonContains(l, 8f, 8f))
    }

    @Test
    fun strokeTransformKeepsPressureAndScalesWidth() {
        val s = Stroke("a", BrushSpec("pen", -1, 2f), StrokePoints.Builder().add(0f, 0f, 0.3f, timeMs = 0).add(10f, 0f, 0.7f, timeMs = 5).build())
        val t = s.transformed(Affine.scale(3f, 0f, 0f), "b")
        assertEquals("b", t.id)
        assertEquals(6f, t.brush.baseWidth, 1e-5f)
        assertEquals(30f, t.points.x(1))
        assertEquals(0.7f, t.points.pressure(1))
        assertEquals(5, t.points.timeMs(1))
        assertEquals(Rect(0f, 0f, 30f, 0f), t.points.bounds())
    }

    @Test
    fun splitCutsAStrokeAtTheLoop() {
        // A line from x 0 to 100 at y 10; the loop covers x 40..60.
        val pts = StrokePoints.Builder().apply { for (i in 0..10) add(i * 10f, 10f, 0.1f * i, timeMs = i * 5) }.build()
        val loop = floatArrayOf(40f, 0f, 60f, 0f, 60f, 20f, 40f, 20f)
        val parts = pts.splitByPolygon(loop)
        kotlin.test.assertEquals(1, parts.inside.size)
        kotlin.test.assertEquals(2, parts.outside.size)
        val inside = parts.inside.single()
        kotlin.test.assertEquals(40f, inside.x(0), 0.01f)
        kotlin.test.assertEquals(60f, inside.x(inside.size - 1), 0.01f)
        kotlin.test.assertEquals(0f, inside.timeMs(0).toFloat())
        kotlin.test.assertEquals(0.4f, inside.pressure(0), 0.01f) // interpolated at the cut
        val left = parts.outside[0]; val right = parts.outside[1]
        kotlin.test.assertEquals(0f, left.x(0)); kotlin.test.assertEquals(40f, left.x(left.size - 1), 0.01f)
        kotlin.test.assertEquals(60f, right.x(0), 0.01f); kotlin.test.assertEquals(100f, right.x(right.size - 1))
        // Wholly inside and wholly outside.
        kotlin.test.assertTrue(pts.splitByPolygon(floatArrayOf(-5f, -5f, 200f, -5f, 200f, 50f, -5f, 50f)).isWhollyInside)
        kotlin.test.assertTrue(pts.splitByPolygon(floatArrayOf(300f, 0f, 400f, 0f, 400f, 50f)).isWhollyOutside)
    }
}
