package app.anotelly.windows

import app.anotelly.core.model.ElementKind
import app.anotelly.core.model.PageElement
import app.anotelly.core.model.Template
import app.anotelly.core.model.oplog.Operation
import app.anotelly.core.storage.JvmStore
import app.anotelly.windows.app.AppFiles
import app.anotelly.windows.export.Exporter
import app.anotelly.windows.pdf.PdfFiles
import org.apache.pdfbox.text.PDFTextStripper
import java.io.File
import java.nio.file.Files
import javax.imageio.ImageIO
import kotlin.math.abs
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Shapes and styled text boxes in the Windows exports (PNG and PDF). */
class ShapeTextExportTest {
    private val dir: File = Files.createTempDirectory("anotelly-shapes").toFile()
    private val files = AppFiles(File(dir, "home"))
    private val store = JvmStore.open(null)

    @AfterTest
    fun cleanup() { dir.deleteRecursively() }

    private fun close(a: Int, b: Int) = listOf(16, 8, 0).all { abs(((a shr it) and 0xFF) - ((b shr it) and 0xFF)) < 40 }

    @Test
    fun shapesAndStyledTextAreExported() {
        val id = store.createNotebook("Shapes", template = Template.Blank, pageCount = 1)
        val page = store.load(id).state.pages.single().id
        store.append(
            id,
            listOf(
                // A filled rectangle with a thick blue outline, and a flipped arrow.
                Operation.PutElement(page, PageElement("r", ElementKind.Shape.id, 100f, 100f, 100f, 60f, color = 0xFF1E4FD8.toInt(), shape = "rect", fill = 0xFFFFE082.toInt(), strokeW = 6f)),
                Operation.PutElement(page, PageElement("a", ElementKind.Shape.id, 100f, 300f, 120f, 40f, color = 0xFFD32F2F.toInt(), shape = "arrow", strokeW = 4f, flipX = true, dash = "dashed")),
                Operation.PutElement(page, PageElement("t", ElementKind.Text.id, 50f, 500f, 300f, 80f, color = -16777216, text = "Heading words\nsecond item", fontSize = 14f, bold = true, list = "bullet", family = "serif", align = "center", fill = 0xFFC8E6C9.toInt())),
            ),
        )
        val state = store.load(id).state
        val folder = File(dir, "png")
        Exporter.exportPngs(files, state, "s", folder)
        val img = ImageIO.read(File(folder, "s-p001.png"))
        // 2 px per page unit: inside the rectangle is the fill, its left edge the outline.
        assertTrue(close(img.getRGB(300, 260), 0xFFE082), "fill")
        assertTrue(close(img.getRGB(200, 260), 0x1E4FD8), "outline")
        // The text box background.
        assertTrue(close(img.getRGB(120, 1100), 0xC8E6C9), "text box fill")

        val pdf = File(dir, "s.pdf")
        Exporter.exportPdf(files, state, pdf)
        PdfFiles.open(pdf).use { doc ->
            val text = PDFTextStripper().getText(doc)
            assertTrue("Heading words" in text, "text is real PDF text: $text")
            assertTrue("second item" in text)
            assertEquals(1, doc.numberOfPages)
        }
    }

    @Test
    fun aPaintBucketAreaIsExportedAsAFilledPolygon() {
        val id = store.createNotebook("Region", template = Template.Blank, pageCount = 1)
        val page = store.load(id).state.pages.single().id
        // A triangle-ish area stored the way the bucket stores it: points relative to its box.
        val poly = floatArrayOf(100f, 100f, 300f, 100f, 100f, 300f)
        val e = PageElement(
            "reg", ElementKind.Shape.id, 100f, 100f, 200f, 200f, color = 0xFFD32F2F.toInt(), shape = "region",
            fill = 0xFFD32F2F.toInt(), strokeW = 0.25f, text = app.anotelly.core.model.RegionShape.encode(poly, 100f, 100f, 200f, 200f),
        )
        store.append(id, listOf(Operation.PutElement(page, e)))
        val state = store.load(id).state
        val folder = File(dir, "png")
        Exporter.exportPngs(files, state, "r", folder)
        val img = ImageIO.read(File(folder, "r-p001.png"))
        // 2 px per page unit: inside the triangle is red, the other half of the box is paper.
        assertTrue(close(img.getRGB(2 * 140, 2 * 140), 0xD32F2F), "inside the area")
        assertTrue(close(img.getRGB(2 * 260, 2 * 260), 0xFFFFFF), "outside the area")
        val pdf = File(dir, "r.pdf")
        Exporter.exportPdf(files, state, pdf)
        PdfFiles.open(pdf).use { doc -> assertEquals(1, doc.numberOfPages) }
    }
}
