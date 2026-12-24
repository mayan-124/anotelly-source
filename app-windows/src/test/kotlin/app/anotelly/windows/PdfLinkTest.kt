package app.anotelly.windows

import app.anotelly.core.model.*
import app.anotelly.windows.app.AppFiles
import app.anotelly.windows.export.Exporter
import app.anotelly.windows.pdf.WindowsPdfReader
import org.apache.pdfbox.pdmodel.PDDocument
import org.apache.pdfbox.pdmodel.PDPage
import org.apache.pdfbox.pdmodel.common.PDRectangle
import org.apache.pdfbox.pdmodel.interactive.action.*
import org.apache.pdfbox.pdmodel.interactive.annotation.PDAnnotationLink
import org.apache.pdfbox.pdmodel.interactive.documentnavigation.destination.PDPageFitDestination
import java.io.File
import java.nio.file.Files
import kotlin.math.abs
import kotlin.test.*

/** Links of an imported PDF are found and kept, and the user's own go into the exported one (docs/features/links-and-outline.md). */
class PdfLinkTest {
    private val dir: File = Files.createTempDirectory("anotelly-links").toFile(); private val files = AppFiles(File(dir, "home"))
    @AfterTest fun cleanup() { dir.deleteRecursively() }
    private fun near(a: Rect, l: Float, t: Float, r: Float, b: Float) = assertTrue(listOf(a.left - l, a.top - t, a.right - r, a.bottom - b).all { abs(it) < .6f }, "$a is not $l $t $r $b")

    /** Page 0 links to page 2 and to a website and to a program; page 1 lies turned. */
    private fun source(f: File) = PDDocument().use { d ->
        repeat(3) { d.addPage(PDPage(PDRectangle(400f, 600f))) }; f.parentFile.mkdirs()
        fun link(p: Int, x: Float, y: Float, act: PDAction?, to: Int?) = d.getPage(p).annotations.add(PDAnnotationLink().apply { rectangle = PDRectangle(x, y, 100f, 20f); if (act != null) action = act else destination = PDPageFitDestination().also { it.page = d.getPage(to!!) } })
        link(0, 50f, 500f, null, 2); link(0, 50f, 400f, PDActionURI().apply { uri = "https://example.org/a" }, null); link(0, 50f, 300f, PDActionURI().apply { uri = "file:///C:/Windows/system32/calc.exe" }, null); link(0, 50f, 200f, PDActionLaunch(), null); link(0, 50f, 100f, PDActionGoTo().apply { destination = PDPageFitDestination().also { it.page = d.getPage(1) } }, null)
        d.getPage(1).rotation = 90; link(1, 50f, 500f, null, 0); d.save(f)
    }

    @Test fun linksOfAPdfAreReadWhereTheyAreShown() {
        val f = File(dir, "a.pdf"); source(f)
        WindowsPdfReader(f).use { r ->
            val l = r.pageText(0).links; assertEquals(listOf(2, null, 1), l.map { it.page }); assertEquals("https://example.org/a", l[1].url); near(l[0].rect, 50f, 80f, 150f, 100f)
            // Turned a quarter clockwise: what was at the left near the top is at the top near the right.
            near(r.pageText(1).links.single().rect, 500f, 50f, 520f, 150f); assertTrue(r.pageText(2).links.isEmpty())
        }
    }

    @Test fun wordsKeepTheirLookAndLinksInPdfsAndPictures() {
        val s = NotebookState(NotebookMeta("nb2", "t", 1, 1))
        val e = PageElement("w", ElementKind.Text.id, 20f, 100f, 300f, 30f, text = "Read chapter two here", color = -16777216, fontSize = 20f, spans = listOf(TextSpan(5, 12, bold = true, color = 0xFFD32F2F.toInt()), TextSpan(17, 21, link = "https://example.org/x"), TextSpan(0, 4, link = PageLink.Page("b").encode()).copy()).sortedBy { it.from })
        s.restorePage(PageInfo("a", Template.Blank, 400f, 600f), emptyList(), listOf(e)); s.restorePage(PageInfo("b", Template.Blank, 400f, 600f), emptyList())
        val out = File(dir, "w.pdf"); Exporter.exportPdf(files, s, out)
        WindowsPdfReader(out).use { r -> val l = r.pageText(0).links; assertEquals(listOf(1 to null, null to "https://example.org/x"), l.map { it.page to it.url }); assertEquals(20f, l[0].rect.left, .6f); assertTrue(l[1].rect.left > l[0].rect.right + 80 && l[1].rect.right < 320f, "${l[1].rect}") }
        org.apache.pdfbox.Loader.loadPDF(out).use { d -> val fonts = d.getPage(0).resources.let { res -> res.fontNames.map { res.getFont(it).name } }; assertTrue(fonts.any { "Bold" in it } && fonts.any { "Bold" !in it }, "$fonts"); assertEquals("Read chapter two here", org.apache.pdfbox.text.PDFTextStripper().getText(d).trim()) }
        val folder = File(dir, "png"); Exporter.exportPngs(files, s, "w", folder); val img = javax.imageio.ImageIO.read(File(folder, "w-p001.png")); var red = 0; var blue = 0
        for (y in 200 until 260) for (x in 0 until img.width) { val c = img.getRGB(x, y); val (r, g, b) = Triple((c shr 16) and 255, (c shr 8) and 255, c and 255); if (r > 180 && g < 90 && b < 90) red++; if (b > 180 && r < 90) blue++ }
        assertTrue(red > 100 && blue > 100, "red $red, blue $blue")
    }

    @Test fun theExportedPdfHasTheOldLinksAndTheUsersOwn() {
        source(files.pdfFor("nb"))
        // The pages are in another order, one is missing, and one is the user's own.
        val s = NotebookState(NotebookMeta("nb", "t", 1, 1, pdf = PdfRef("source.pdf", 3)))
        val own = listOf(
            PageElement("to", ElementKind.Shape.id, 20f, 30f, 60f, 40f, shape = "rectangle", color = -16777216, link = PageLink.Page("p2").encode()), PageElement("web", ElementKind.Text.id, 20f, 100f, 200f, 30f, text = "see www.example.com/x now", color = -16777216, fontSize = 12f),
            PageElement("book", ElementKind.Shape.id, 20f, 300f, 60f, 40f, shape = "rectangle", color = -16777216, link = PageLink.Notebook("other").encode()), PageElement("turned", ElementKind.Shape.id, 100f, 400f, 80f, 20f, rotation = 1.5707964f, shape = "rectangle", color = -16777216, link = "https://example.net/"),
        )
        s.restorePage(PageInfo("p2", Template.Blank, 400f, 600f, pdfPageIndex = 2), emptyList()); s.restorePage(PageInfo("p0", Template.Blank, 400f, 600f, pdfPageIndex = 0), emptyList()); s.restorePage(PageInfo("own", Template.Blank, 400f, 600f), emptyList(), own)
        val out = File(dir, "out.pdf"); Exporter.exportPdf(files, s, out)
        WindowsPdfReader(out).use { r ->
            assertEquals(listOf(0 to null, null to "https://example.org/a"), r.pageText(1).links.map { it.page to it.url }, "the link to the missing page is gone"); near(r.pageText(1).links[0].rect, 50f, 80f, 150f, 100f)
            val l = r.pageText(2).links; assertEquals(listOf(0 to null, null to "https://www.example.com/x", null to "https://example.net/"), l.map { it.page to it.url }); near(l[0].rect, 20f, 30f, 80f, 70f); near(l[2].rect, 130f, 370f, 150f, 450f)
        }
    }
}
