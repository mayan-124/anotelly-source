package app.anotelly.windows

import app.anotelly.core.model.Asset
import app.anotelly.core.model.ElementKind
import app.anotelly.core.model.PageElement
import app.anotelly.core.model.Stickers
import app.anotelly.core.model.Template
import app.anotelly.core.model.oplog.Operation
import app.anotelly.core.storage.JvmStore
import app.anotelly.windows.app.AppFiles
import app.anotelly.windows.export.Exporter
import app.anotelly.windows.pdf.PdfFiles
import org.apache.pdfbox.text.PDFTextStripper
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import javax.imageio.ImageIO
import kotlin.math.abs
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Batch B content in the Windows exports: text, images, stickers, the new papers and custom paper. */
class ElementExportTest {
    private val dir: File = Files.createTempDirectory("anotelly-elements").toFile()
    private val files = AppFiles(File(dir, "home"))
    private val store = JvmStore.open(null)

    @AfterTest
    fun cleanup() { dir.deleteRecursively() }

    private fun png(color: Int): ByteArray {
        val img = BufferedImage(20, 10, BufferedImage.TYPE_INT_RGB)
        for (x in 0 until 20) for (y in 0 until 10) img.setRGB(x, y, color)
        return ByteArrayOutputStream().also { ImageIO.write(img, "png", it) }.toByteArray()
    }

    private fun close(a: Int, b: Int) = listOf(16, 8, 0).all { abs(((a shr it) and 0xFF) - ((b shr it) and 0xFF)) < 40 }

    @Test
    fun textImagesStickersAndPapersAreExported() {
        val id = store.createNotebook("Elements", template = Template.Cornell, pageCount = 2)
        val state0 = store.load(id).state
        val (p1, p2) = state0.pages.map { it.id }
        val red = 0xD32F2F
        store.append(
            id,
            listOf(
                Operation.PutAsset(Asset("img", "image/png", png(0x1E4FD8))),
                Operation.PutElement(p1, PageElement("i", ElementKind.Image.id, 100f, 100f, 100f, 50f, assetId = "img")),
                Operation.PutElement(p1, PageElement("s", ElementKind.Sticker.id, 300f, 300f, 60f, 60f, color = 0xFF000000.toInt() or red, name = Stickers.all[0].name)),
                Operation.PutElement(p1, PageElement("t", ElementKind.Text.id, 50f, 600f, 300f, 20f, color = -16777216, text = "Exported text ✓", fontSize = 14f)),
                Operation.PutAsset(Asset("paper", "image/png", png(0x43A047))),
                Operation.SetPageTemplate(p2, Template.Custom, "paper"),
            ),
        )
        val state = store.load(id).state

        val folder = File(dir, "png")
        Exporter.exportPngs(files, state, "e", folder)
        val page1 = ImageIO.read(File(folder, "e-p001.png"))
        assertTrue(close(page1.getRGB(300, 250), 0x1E4FD8), "image drawn (2 px per unit)")
        assertTrue(close(page1.getRGB(660, 670), red), "sticker drawn")
        val page2 = ImageIO.read(File(folder, "e-p002.png"))
        assertTrue(close(page2.getRGB(500, 800), 0x43A047), "custom paper drawn")

        val pdf = File(dir, "e.pdf")
        Exporter.exportPdf(files, state, pdf)
        PdfFiles.open(pdf).use { doc ->
            assertEquals(2, doc.numberOfPages)
            assertTrue("Exported text ?" in PDFTextStripper().getText(doc), "text is real PDF text")
        }
    }
}
