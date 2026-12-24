package app.anotelly.core.ink

import app.anotelly.core.model.BrushIds
import app.anotelly.core.model.BrushSpec
import app.anotelly.core.model.Stroke
import app.anotelly.core.model.StrokePoints
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class BrushMarksTest {
    private fun line(brush: String, pressure: Float, tilt: Float = 0f, id: String = "s") = Stroke(
        id, BrushSpec(brush, 0xFF000000.toInt(), 6f),
        StrokePoints.Builder().apply { for (i in 0..40) add(10f + i * 2f, 50f, pressure, tilt = tilt, timeMs = i * 8) }.build(),
    )

    private fun avgAlpha(m: BrushMarks.Marks) = m.runs.map { it.alpha }.average().toFloat()
    private fun maxOffset(m: BrushMarks.Marks) = m.runs.maxOf { r -> (1 until r.points.size step 2).maxOf { abs(r.points[it] - 50f) } }

    @Test
    fun solidBrushesHaveNoMarks() {
        assertNull(BrushMarks.marks(line(BrushIds.PEN, 0.5f)))
        assertNull(BrushMarks.marks(line(BrushIds.HIGHLIGHTER, 0.5f)))
    }

    @Test
    fun pressingHarderDarkensBrushAndPencil() {
        for (b in listOf(BrushIds.BRUSH, BrushIds.PENCIL)) {
            val light = BrushMarks.marks(line(b, 0.2f))!!
            val heavy = BrushMarks.marks(line(b, 0.9f))!!
            assertTrue(avgAlpha(heavy) > avgAlpha(light) * 1.5f, b)
            assertTrue(heavy.baseAlpha > light.baseAlpha, b)
            // Everything is translucent, so overlapping strokes build up.
            assertTrue(heavy.baseAlpha < 1f && heavy.runs.all { it.alpha < 1f }, b)
        }
    }

    @Test
    fun strandsStayInsideTheUsualWidthWithoutTilt() {
        for (b in listOf(BrushIds.BRUSH, BrushIds.PENCIL)) {
            for (p in listOf(0.1f, 0.5f, 1f)) {
                val s = line(b, p)
                val half = BrushCatalog.get(b).widthAt(6f, p) / 2f
                val m = BrushMarks.marks(s)!!
                assertTrue(maxOffset(m) + m.runs.maxOf { it.width } / 2f <= half + 1e-3f, "$b at $p")
            }
        }
        // The widths themselves are unchanged: brush 8–100 %, pencil 35–100 %.
        assertEquals(0.08f, BrushCatalog.brush.minWidthFactor)
        assertEquals(0.35f, BrushCatalog.pencil.minWidthFactor)
    }

    @Test
    fun tiltSpreadsAndLightensTheMark() {
        for (b in listOf(BrushIds.BRUSH, BrushIds.PENCIL)) {
            val upright = BrushMarks.marks(line(b, 0.6f, tilt = 0f))!!
            val tilted = BrushMarks.marks(line(b, 0.6f, tilt = 1.2f))!!
            assertTrue(maxOffset(tilted) > maxOffset(upright) * 1.3f, b)
            assertTrue(avgAlpha(tilted) < avgAlpha(upright), b)
        }
    }

    @Test
    fun aStrokeLooksTheSameEveryTime() {
        val a = BrushMarks.marks(line(BrushIds.BRUSH, 0.5f, id = "x"))!!
        val b = BrushMarks.marks(line(BrushIds.BRUSH, 0.5f, id = "x"))!!
        assertEquals(a.runs.size, b.runs.size)
        for (i in a.runs.indices) assertTrue(a.runs[i].points.contentEquals(b.runs[i].points) && a.runs[i].alpha == b.runs[i].alpha)
    }
}
