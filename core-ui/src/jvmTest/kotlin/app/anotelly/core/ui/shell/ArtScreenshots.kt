package app.anotelly.core.ui.shell

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import kotlinx.coroutines.Dispatchers
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import app.anotelly.core.model.CoverLook
import app.anotelly.core.model.CoverStyle
import app.anotelly.core.ui.COVER_COLOURS
import app.anotelly.core.ui.ShelfTools
import app.anotelly.core.ui.drawAppMark
import app.anotelly.core.ui.drawCoverBack
import app.anotelly.core.ui.drawCoverFront
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue

/** Draws the tools, covers and logo by themselves. With ANOTELLY_SHOTS they are written as pictures; ANOTELLY_ICONS (a folder) writes the app icons. */
class ArtScreenshots {
    private fun picture(w: Int, h: Int, draw: DrawScope.() -> Unit): Image {
        val scene = ImageComposeScene(w, h, Density(1f), Dispatchers.Unconfined) { Canvas(Modifier.fillMaxSize()) { draw() } }
        return try { scene.render() } finally { scene.close() }
    }

    private fun Image.png(to: File) { to.parentFile.mkdirs(); to.writeBytes(encodeToData(EncodedImageFormat.PNG)!!.bytes) }

    private fun Image.colours(): Int {
        val b = org.jetbrains.skia.Bitmap.makeFromImage(this)
        return buildSet { for (x in 0 until b.width step 2) for (y in 0 until b.height step 2) add(b.getColor(x, y)) }.size
    }

    @Test
    fun theFirstPageShowsOnEveryCoverButTheTwoWithATitle() {
        val page = Color(0xFF00FF00)
        for (s in CoverStyle.entries) {
            val nb = app.anotelly.core.storage.NotebookSummary("n", "Notes", null, 0, 0, 1)
            val scene = ImageComposeScene(160, 216, Density(1f), Dispatchers.Unconfined) {
                app.anotelly.core.ui.AnotellyTheme(dark = false) {
                    androidx.compose.runtime.CompositionLocalProvider(app.anotelly.core.ui.LocalCoverLoader provides { _, _, m -> Canvas(m) { drawRect(page) } }) {
                        app.anotelly.core.ui.NotebookCover(nb, CoverLook(s, 0x2C4596), names = false, modifier = Modifier.fillMaxSize())
                    }
                }
            }
            val b = try { org.jetbrains.skia.Bitmap.makeFromImage(scene.render()) } finally { scene.close() }
            var seen = 0
            for (x in 0 until 160) for (y in 0 until 216) if (b.getColor(x, y) == 0xFF00FF00.toInt()) seen++
            val part = seen / (160f * 216f)
            if (s == CoverStyle.Label || s == CoverStyle.Plain) assertTrue(part == 0f, "${s.label} shows the title")
            else assertTrue(part > 0.38f, "${s.label} shows the page on ${(part * 100).toInt()} percent of the cover")
        }
    }

    @Test
    fun everyToolCoverAndTheLogoDraw() {
        val tools = ShelfTools.all + ShellItems.CONTEXT_SLOT
        val ink = Color(0xFF1E4FD8)
        for (id in tools) assertTrue(picture(48, 48) { drawToolArt(id, ink, Color.Transparent) }.colours() > 20, "$id is drawn with light and shade")
        for (s in CoverStyle.entries - setOf(CoverStyle.Cloth, CoverStyle.Band, CoverStyle.Label)) for (small in listOf(true, false)) {
            val w = if (small) 36 else 160
            assertTrue(picture(w, w * 4 / 3) { val look = CoverLook(s, 0x2C4596); drawCoverBack(look, size.width, size.height); drawCoverFront(look, size.width, size.height) }.colours() > 1, "${s.label} draws at $w px")
        }
        assertTrue(picture(16, 16) { drawAppMark(16f) }.colours() > 5)
        System.getenv("ANOTELLY_SHOTS")?.takeIf { it.isNotBlank() }?.let { out ->
            picture(1180, 470) {
                drawRect(Color.White); drawRect(Color(0xFF222634), Offset(0f, 150f), Size(1180f, 150f))
                for ((n, id) in tools.withIndex()) for (night in listOf(false, true)) translate(8f + n * 82f, if (night) 188f else 38f) {
                    CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, drawContext.canvas, Size(74f, 74f)) {
                        drawToolArt(id, if (night) Color(0xFF1A1A1A) else ink, if (night) Color(0x66FFFFFF) else Color.Transparent)
                    }
                }
                var x = 12f
                for (px in listOf(150f, 96f, 48f, 32f, 24f, 16f)) { translate(x, 310f) { drawAppMark(px) }; x += px + 16f }
            }.png(File(out, "art.png"))
            // Close up, to judge the materials.
            picture(1400, 600) {
                drawRect(Color.White); drawRect(Color(0xFF222634), Offset(700f, 0f), Size(700f, 600f))
                for ((n, id) in tools.withIndex()) translate(10f + n % 7 * 198f, 8f + n / 7 * 196f) {
                    CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, drawContext.canvas, Size(186f, 186f)) {
                        drawToolArt(id, if (id == "highlighter") Color(0xFFFFEB3B) else ink, if (n % 7 > 3) Color(0x66FFFFFF) else Color.Transparent)
                    }
                }
                for (n in 0..6) translate(20f + n * 60f, 460f) {
                    CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, drawContext.canvas, Size(38f, 38f)) { drawToolArt(tools[n], if (n == 1) Color(0xFFFFEB3B) else Color(0xFF1A1A1A), Color.Transparent) }
                }
            }.png(File(out, "art-big.png"))
        }
        System.getenv("ANOTELLY_ICONS")?.takeIf { it.isNotBlank() }?.let { out ->
            for (px in listOf(16, 24, 32, 48, 64, 128, 256)) picture(px, px) { drawAppMark(px.toFloat()) }.png(File(out, "windows/icon-$px.png"))
            // Android crops the launcher picture to a shape: the mark stays inside its middle 60 percent.
            picture(432, 432) { translate(98f, 92f) { drawAppMark(248f) } }.png(File(out, "android/ic_launcher_mark.png"))
            picture(512, 512) { drawRect(Color(0xFFE6EAFB)); translate(86f, 80f) { drawAppMark(352f) } }.png(File(out, "store/icon-512.png"))
        }
    }
}
