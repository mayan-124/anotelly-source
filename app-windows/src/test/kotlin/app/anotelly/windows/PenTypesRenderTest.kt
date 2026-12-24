package app.anotelly.windows

import app.anotelly.core.model.BrushIds
import app.anotelly.core.model.BrushSpec
import app.anotelly.core.model.InkSpec
import app.anotelly.core.model.PageInfo
import app.anotelly.core.model.Stroke
import app.anotelly.core.model.StrokePoints
import app.anotelly.core.model.Template
import app.anotelly.windows.export.PageImages
import java.awt.Color
import java.awt.Font
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * Pen types: the same strokes drawn with the old pens (ballpoint, pen, fountain as before) and
 * the new ink pens, by the Windows renderer (the one PNG export, covers and the PDF share with
 * the screen). Checks that the new pens differ from the old ones in the way their spec says,
 * and writes the before-and-after images to the folder in PEN_IMAGES when it is set.
 */
class PenTypesRenderTest {
    private val ink = 0xFF16306E.toInt()

    /** A straight line: slow at first, fast later, pressure rising then falling, resting at the end. */
    private fun line(x0: Float, y0: Float, length: Float = 160f): StrokePoints {
        val b = StrokePoints.Builder()
        var d = 0f; var t = 0
        while (d <= length) {
            val u = d / length
            b.add(x0 + d, y0, 0.15f + 0.8f * sin(u * PI.toFloat()), timeMs = t)
            val speed = when {
                u < 0.4f -> 60f
                u < 0.92f -> 650f
                else -> 25f
            }
            d += speed * 0.008f
            t += 8
        }
        return b.build()
    }

    /** Handwriting-like loops (an "ellelle" chain) with natural pressure and speed, flicked off at the end. */
    private fun loops(x0: Float, y0: Float): StrokePoints {
        val b = StrokePoints.Builder()
        var t = 0
        val n = 260
        for (i in 0 until n) {
            val u = i / (n - 1f)
            val a = u * 6f * 2f * PI.toFloat()
            val x = x0 + u * 150f + 9f * cos(a + PI.toFloat() / 2f)
            val y = y0 - 13f * (0.5f - 0.5f * cos(a))
            b.add(x, y, (0.3f + 0.6f * (0.5f + 0.5f * sin(a))).coerceIn(0f, 1f), timeMs = t)
            // Slow at the top of each loop, fast on the down-strokes; the last 5 % is a quick flick.
            t += if (u > 0.95f) 2 else (5 + 5 * (0.5f + 0.5f * cos(a))).toInt()
        }
        return b.build()
    }

    /** A spiral, to show the fountain nib's direction. */
    private fun spiral(cx: Float, cy: Float): StrokePoints {
        val b = StrokePoints.Builder()
        for (i in 0..240) {
            val u = i / 240f
            val a = u * 4f * PI.toFloat()
            val r = 4f + 18f * u
            b.add(cx + r * cos(a), cy + r * sin(a), 0.6f, timeMs = i * 8)
        }
        return b.build()
    }

    private fun stroke(id: String, p: StrokePoints, width: Float) =
        Stroke("s", BrushSpec(id, ink, width, ink = if (BrushIds.isInk(id)) InkSpec() else null), p)

    private fun render(strokes: List<Stroke>, w: Float, h: Float, scale: Float): BufferedImage =
        PageImages.render(PageInfo("p", Template.Blank, w, h), strokes, (w * scale).toInt(), null)

    /** Rows of thickness (px) along the line at the given page x positions. */
    private fun thickness(img: BufferedImage, scale: Float, pageX: Float): Int {
        val x = (pageX * scale).toInt()
        return (0 until img.height).count { y -> darkness(img.getRGB(x, y)) > 60 }
    }

    private fun darkness(rgb: Int) = 255 - ((rgb shr 16) and 0xFF)

    /** Fraction of clearly inked pixels that are not at full density (the line's tone varies). */
    private fun toneVariation(img: BufferedImage): Float {
        val ds = ArrayList<Int>()
        for (y in 0 until img.height) for (x in 0 until img.width) {
            val d = darkness(img.getRGB(x, y))
            if (d > 60) ds += d
        }
        val max = ds.maxOrNull() ?: return 0f
        return ds.count { it < max - 25 }.toFloat() / ds.size
    }

    private val pairs = listOf(
        Triple("Ballpoint", BrushIds.BALLPOINT, BrushIds.INK_BALLPOINT) to 1.2f,
        Triple("Pen", BrushIds.PEN, BrushIds.INK_PEN) to 1.6f,
        Triple("Fountain pen", BrushIds.FOUNTAIN, BrushIds.INK_FOUNTAIN) to 2.4f,
    )

    @Test
    fun theNewPensBehaveLikeTheirSpecSays() {
        val scale = 10f
        fun profile(id: String, width: Float): List<Int> {
            val img = render(listOf(stroke(id, line(10f, 15f), width)), 180f, 30f, scale)
            return listOf(20f, 40f, 60f, 90f, 120f, 150f, 166f).map { thickness(img, scale, it) }
        }
        fun spread(p: List<Int>) = (p.max() - p.min()).toFloat() / p.average().toFloat()

        val newBall = profile(BrushIds.INK_BALLPOINT, 1.2f)
        val newPen = profile(BrushIds.INK_PEN, 1.6f)
        val oldFountain = profile(BrushIds.FOUNTAIN, 2.4f)
        val newFountain = profile(BrushIds.INK_FOUNTAIN, 2.4f)
        // Ballpoint and pen: nearly constant width; the fountain pen varies far more than before.
        assertTrue(spread(newBall) < 0.35f, "ballpoint $newBall")
        assertTrue(spread(newPen) < 0.3f, "pen $newPen")
        assertTrue(spread(newFountain) > spread(newBall) * 2f && spread(newFountain) > spread(newPen) * 2f, "fountain $newFountain ball $newBall pen $newPen")
        assertTrue(oldFountain.isNotEmpty())
        // The fountain pen is wider in the slow part than in the fast part at similar pressure.
        assertTrue(newFountain[1] > newFountain[4], "slow vs fast $newFountain")

        // Tone: the ballpoint and fountain lines vary in density; the pen and the old pens are solid.
        fun tone(id: String, width: Float) = toneVariation(render(listOf(stroke(id, loops(10f, 25f), width)), 180f, 36f, 8f))
        val ballTone = tone(BrushIds.INK_BALLPOINT, 1.2f)
        val oldBallTone = tone(BrushIds.BALLPOINT, 1.2f)
        val penTone = tone(BrushIds.INK_PEN, 1.6f)
        assertTrue(ballTone > oldBallTone + 0.1f, "ballpoint tone $ballTone vs old $oldBallTone")
        val fTone = tone(BrushIds.INK_FOUNTAIN, 2.4f); val oldFTone = tone(BrushIds.FOUNTAIN, 2.4f)
        assertTrue(fTone > oldFTone + 0.03f, "fountain tone $fTone vs old $oldFTone")
        assertTrue(penTone < 0.35f, "pen tone $penTone")
    }

    @Test
    fun writesBeforeAndAfterImages() {
        val dir = System.getenv("PEN_IMAGES")?.let { File(it) } ?: return
        dir.mkdirs()
        val scale = 5f
        val rowH = 48f
        val w = 560f
        val h = 26f + rowH * pairs.size
        val img = BufferedImage((w * scale).toInt(), (h * scale).toInt(), BufferedImage.TYPE_INT_RGB)
        val g = img.createGraphics()
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON)
        g.color = Color.WHITE
        g.fillRect(0, 0, img.width, img.height)
        g.color = Color(0x55, 0x55, 0x55)
        g.font = Font(Font.SANS_SERIF, Font.BOLD, (8 * scale).toInt())
        g.drawString("Before (old pen)", (70 * scale).toInt(), (16 * scale).toInt())
        g.drawString("After (new ink pen)", (320 * scale).toInt(), (16 * scale).toInt())
        for ((k, pair) in pairs.withIndex()) {
            val (names, width) = pair
            val (label, old, new) = names
            val top = 26f + rowH * k
            for ((col, id) in listOf(old, new).withIndex()) {
                val x0 = 10f
                val strokes = listOf(
                    stroke(id, loops(x0, 28f), width),
                    stroke(id, spiral(x0 + 200f, 22f), width),
                    stroke(id, line(x0, 42f, 175f), width),
                )
                val tile = render(strokes, 250f, rowH, scale)
                g.drawImage(tile, ((60f + col * 250f) * scale).toInt(), (top * scale).toInt(), null)
            }
            g.color = Color(0x33, 0x33, 0x33)
            g.font = Font(Font.SANS_SERIF, Font.PLAIN, (7 * scale).toInt())
            g.drawString(label, (4 * scale).toInt(), ((top + 26f) * scale).toInt())
        }
        g.dispose()
        ImageIO.write(img, "png", File(dir, "pens-before-after.png"))
        // Close-ups at 4× the scale of each new pen on the loops, for the details (blob, pools, skips).
        for ((names, width) in pairs) {
            val (label, old, new) = names
            for (id in listOf(old, new)) {
                val close = render(listOf(stroke(id, loops(5f, 22f), width)), 165f, 30f, 16f)
                ImageIO.write(close, "png", File(dir, "closeup-${label.lowercase().replace(' ', '-')}-${if (id == new) "after" else "before"}.png"))
            }
        }
    }
}
