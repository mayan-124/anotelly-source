package app.anotelly.windows

import app.anotelly.windows.recognition.WindowsPictureReader
import kotlinx.coroutines.runBlocking
import java.awt.Color
import java.awt.Font
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import javax.imageio.ImageIO
import kotlin.test.*

class WindowsPictureReaderTest {
    @Test fun readsPrintedWordsAndSaysWhereTheyAre() = runBlocking {
        val img = BufferedImage(1000, 600, BufferedImage.TYPE_INT_RGB)
        img.createGraphics().run { color = Color.WHITE; fillRect(0, 0, 1000, 600); setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON); color = Color.BLACK; font = Font("SansSerif", Font.PLAIN, 40); drawString("Chapter seven", 60, 100); drawString("Photosynthesis in green plants", 60, 400); dispose() }
        val png = ByteArrayOutputStream().also { ImageIO.write(img, "png", it) }.toByteArray()
        val reader = WindowsPictureReader()
        val words = try { reader.read(png) } catch (e: IllegalStateException) { if ("no text reader" in e.message.orEmpty()) { println("No Windows text reader on this PC: skipped"); return@runBlocking }; throw e }
        assertEquals("Chapter seven Photosynthesis in green plants", words.joinToString(" ") { it.text })
        val w = words.first { it.text == "Photosynthesis" }.bounds
        assertTrue(w.left in 0.04f..0.08f && w.bottom in 0.62f..0.72f, "$w")
        // Again, and with nothing to read.
        assertEquals(words, reader.read(png))
        val blank = ByteArrayOutputStream().also { ImageIO.write(BufferedImage(50, 40, BufferedImage.TYPE_INT_RGB), "png", it) }.toByteArray(); assertTrue(reader.read(blank).isEmpty())
    }
}
