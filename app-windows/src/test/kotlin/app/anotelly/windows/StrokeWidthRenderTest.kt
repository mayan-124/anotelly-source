package app.anotelly.windows

import app.anotelly.core.ink.BrushCatalog
import app.anotelly.core.ink.PressureCurve
import app.anotelly.core.ink.widthAt
import app.anotelly.core.model.BrushIds
import app.anotelly.core.model.BrushSpec
import app.anotelly.core.model.PageInfo
import app.anotelly.core.model.Stroke
import app.anotelly.core.model.StrokePoints
import app.anotelly.core.model.Template
import app.anotelly.windows.export.PageImages
import java.awt.image.BufferedImage
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * Golden check of drawn width: a horizontal stroke whose pressure rises from 0 to 1, rendered
 * by the Windows renderer (the same outline the screen and the PDF use), measured in pixels at
 * pressure 0, 0.25, 0.5, 0.75 and 1 against the shared width mapping.
 */
class StrokeWidthRenderTest {
    private val scale = 10f // px per page unit: a 2.4 pt pen is 24 px wide at full pressure
    private val page = PageInfo("p", Template.Blank, 120f, 20f)

    private fun rampStroke(brushId: String, base: Float): Stroke {
        val b = StrokePoints.Builder()
        for (i in 0..100) b.add(10f + i, 10f, i / 100f, timeMs = i * 4)
        return Stroke("s", BrushSpec(brushId, 0xFF000000.toInt(), base), b.build())
    }

    /**
     * Ink thickness (px) in the column at page x. Soft brushes (pencil, brush) are pale at light
     * pressure by design, so any drawn pixel counts for them; their outline width is unchanged.
     */
    private fun thickness(img: BufferedImage, pageX: Float, soft: Boolean = false): Int {
        val x = (pageX * scale).toInt()
        val limit = if (soft) 250 else 128
        return (0 until img.height).count { y -> (img.getRGB(x, y) and 0xFF) < limit }
    }

    private fun check(brushId: String, base: Float, strength: Float = 1f, curve: PressureCurve = PressureCurve.Linear) {
        val img = PageImages.render(page, listOf(rampStroke(brushId, base)), (page.width * scale).toInt(), null, curve, strength)
        val def = BrushCatalog.get(brushId)
        for (p in listOf(0f, 0.25f, 0.5f, 0.75f, 1f)) {
            // Measure just inside the ends, away from the round caps.
            val x = 10f + p * 100f + if (p == 0f) 1f else if (p == 1f) -1f else 0f
            val pressure = (x - 10f) / 100f
            val expected = def.widthAt(base, pressure, curve, strength) * scale
            val got = thickness(img, x, soft = app.anotelly.core.ink.BrushMarks.isSoft(def))
            assertTrue(abs(got - expected) <= 2f, "$brushId at pressure $p: drew $got px, expected %.1f px".format(expected))
        }
    }

    @Test fun pen() = check(BrushIds.PEN, 2.4f)
    @Test fun pencil() = check(BrushIds.PENCIL, 1.2f * 2)
    @Test fun fountain() = check(BrushIds.FOUNTAIN, 2.4f)
    @Test fun marker() = check(BrushIds.MARKER, 3f)
    @Test fun penAtHalfStrength() = check(BrushIds.PEN, 2.4f, strength = 0.5f)
    @Test fun penWithASoftCurve() = check(BrushIds.PEN, 2.4f, curve = PressureCurve(0.5f))

    @Test
    fun lightAndFullPressureDifferClearly() {
        val img = PageImages.render(page, listOf(rampStroke(BrushIds.PEN, 2.4f)), (page.width * scale).toInt(), null)
        val light = thickness(img, 11f)
        val full = thickness(img, 109f)
        assertTrue(full >= light * 4, "full pressure ($full px) is at least 4x the lightest ($light px)")
    }
}
