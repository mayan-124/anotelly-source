package app.anotelly.windows

import app.anotelly.core.model.BrushIds
import app.anotelly.core.model.BrushSpec
import app.anotelly.core.model.PageInfo
import app.anotelly.core.model.Stroke
import app.anotelly.core.model.StrokePoints
import app.anotelly.core.model.Template
import app.anotelly.windows.export.PageImages
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertTrue

/** Brush and pencil as rendered on Windows: pressure darkens, overlapping strokes build up. */
class SoftBrushRenderTest {
    private val scale = 6f
    private val page = PageInfo("p", Template.Blank, 200f, 120f)

    private fun line(id: String, brush: String, y: Float, pressure: Float, tilt: Float = 0f) = Stroke(
        id, BrushSpec(brush, 0xFF1A237E.toInt(), if (brush == BrushIds.BRUSH) 8f else 3f),
        StrokePoints.Builder().apply { for (i in 0..60) add(20f + i * 2.5f, y + kotlin.math.sin(i / 6f) * 3f, pressure, tilt = tilt, timeMs = i * 8) }.build(),
    )

    private fun darkness(img: BufferedImage, px: Float, py: Float): Int {
        val x = (px * scale).toInt(); val y = (py * scale).toInt()
        var sum = 0; var n = 0
        for (dx in -3..3) for (dy in -3..3) { val c = img.getRGB(x + dx, y + dy); sum += 255 - ((c shr 16) and 0xFF); n++ }
        return sum / n
    }

    @Test
    fun pressureAndOverlapBuildUpForBrushAndPencil() {
        for (b in listOf(BrushIds.BRUSH, BrushIds.PENCIL)) {
            val light = line("a", b, 20f, 0.25f)
            val heavy = line("b", b, 50f, 0.9f)
            val over1 = line("c", b, 85f, 0.5f)
            val over2 = line("d", b, 85f, 0.5f)
            val single = line("e", b, 105f, 0.5f)
            val img = PageImages.render(page, listOf(light, heavy, over1, over2, single), (page.width * scale).toInt(), null)
            File("build/soft-brush").mkdirs()
            ImageIO.write(img, "png", File("build/soft-brush/$b.png"))
            val x = 95f
            fun yAt(base: Float) = base + kotlin.math.sin(((x - 20f) / 2.5f) / 6f) * 3f
            assertTrue(darkness(img, x, yAt(50f)) > darkness(img, x, yAt(20f)) + 15, "$b: heavier pressure is darker")
            assertTrue(darkness(img, x, yAt(85f)) > darkness(img, x, yAt(105f)) + 15, "$b: two strokes over each other are darker than one")
        }
    }
}
