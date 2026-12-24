package app.anotelly.windows

import app.anotelly.core.model.BrushIds
import app.anotelly.core.model.BrushSpec
import app.anotelly.core.model.InkSpec
import app.anotelly.core.model.PageInfo
import app.anotelly.core.model.StampSpec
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
import kotlin.math.sin
import kotlin.test.Test

/**
 * Before-and-after images for the Android brush work, drawn off screen by the shared engine
 * (set BRUSH_ANDROID_IMAGES to write them). "Before" is what Android's screen drew: Jetpack Ink
 * cannot run on a PC, so it is approximated by the plain pressure pen Android used for it.
 */
class AndroidBrushImagesTest {
    private val ink = 0xFF16306E.toInt()

    private fun wave(): StrokePoints {
        val b = StrokePoints.Builder()
        var t = 0
        for (i in 0..120) {
            val u = i / 120f
            b.add(8f + u * 190f, 24f + 11f * sin(u * 3f * PI.toFloat()), 0.15f + 0.8f * sin(u * PI.toFloat()), 0.3f + 0.7f * u, 1f, t)
            t += if (u < 0.5f) 9 else 4
        }
        return b.build()
    }

    @Test
    fun writesImages() {
        val dir = System.getenv("BRUSH_ANDROID_IMAGES")?.let { File(it) } ?: return
        dir.mkdirs()
        val rows = listOf(
            "Ballpoint" to (BrushIds.INK_BALLPOINT to 1.2f), "Pen" to (BrushIds.INK_PEN to 1.6f), "Fountain pen" to (BrushIds.INK_FOUNTAIN to 2.4f),
            "Round brush" to (BrushIds.STAMP_ROUND to 14f), "Graphite pencil" to (BrushIds.STAMP_PENCIL to 5f), "Chalk" to (BrushIds.STAMP_CHALK to 14f),
            "Flat paint" to (BrushIds.STAMP_PAINT to 18f), "Soft airbrush" to (BrushIds.STAMP_AIRBRUSH to 26f), "Ink wash" to (BrushIds.STAMP_INKWASH to 20f),
        )
        val scale = 4f
        val rowH = 48f
        val img = BufferedImage((490 * scale).toInt(), ((24 + rowH * rows.size) * scale).toInt(), BufferedImage.TYPE_INT_RGB)
        val g = img.createGraphics()
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON)
        g.color = Color.WHITE
        g.fillRect(0, 0, img.width, img.height)
        g.color = Color(0x33, 0x33, 0x33)
        g.font = Font(Font.SANS_SERIF, Font.BOLD, (8 * scale).toInt())
        g.drawString("Before (approximated)", (70 * scale).toInt(), (15 * scale).toInt())
        g.drawString("After (shared engine)", (280 * scale).toInt(), (15 * scale).toInt())
        g.font = Font(Font.SANS_SERIF, Font.PLAIN, (7 * scale).toInt())
        for ((k, row) in rows.withIndex()) {
            val (label, brush) = row
            val (id, width) = brush
            val top = 24 + rowH * k
            val stamp = BrushIds.isStamp(id)
            val after = Stroke("s$k", BrushSpec(id, ink, width, ink = if (stamp) null else InkSpec(), stamp = if (stamp) StampSpec(label, 1, 1000L + k) else null), wave())
            val before = Stroke("s$k", BrushSpec(BrushIds.PEN, ink, width), wave())
            for ((col, s) in listOf(before, after).withIndex()) {
                val tile = PageImages.render(PageInfo("p", Template.Blank, 205f, rowH), listOf(s), (205 * scale).toInt(), null)
                g.drawImage(tile, ((65 + col * 215) * scale).toInt(), (top * scale).toInt(), null)
            }
            g.drawString(label, (4 * scale).toInt(), ((top + 26) * scale).toInt())
        }
        g.dispose()
        ImageIO.write(img, "png", File(dir, "android-before-after.png"))
    }
}
