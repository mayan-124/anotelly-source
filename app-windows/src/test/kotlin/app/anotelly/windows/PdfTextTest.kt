package app.anotelly.windows

import app.anotelly.core.model.NotebookMeta
import app.anotelly.core.model.NotebookState
import app.anotelly.core.model.PageInfo
import app.anotelly.core.model.PdfSearch
import app.anotelly.core.model.Template
import app.anotelly.core.model.newBookmark
import app.anotelly.core.model.oplog.Operation
import app.anotelly.windows.app.AppFiles
import app.anotelly.windows.export.Exporter
import app.anotelly.windows.pdf.PdfFiles
import app.anotelly.windows.pdf.WindowsPdfReader
import org.apache.pdfbox.pdmodel.PDDocument
import org.apache.pdfbox.pdmodel.PDPage
import org.apache.pdfbox.pdmodel.PDPageContentStream
import org.apache.pdfbox.pdmodel.common.PDRectangle
import org.apache.pdfbox.pdmodel.font.PDType1Font
import org.apache.pdfbox.pdmodel.font.Standard14Fonts
import org.apache.pdfbox.pdmodel.interactive.documentnavigation.destination.PDPageFitDestination
import org.apache.pdfbox.pdmodel.interactive.documentnavigation.outline.PDDocumentOutline
import org.apache.pdfbox.pdmodel.interactive.documentnavigation.outline.PDOutlineItem
import java.io.File
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** PDF text search, outline, bookmarks in exports, mixed sizes and large documents (Windows, PDFBox). */
class PdfTextTest {
    private val dir: File = Files.createTempDirectory("anotelly-pdftext").toFile()
    private val files = AppFiles(File(dir, "home"))

    @AfterTest
    fun cleanup() { dir.deleteRecursively() }

    private fun write(target: File, build: (PDDocument) -> Unit) = PDDocument().use { doc -> build(doc); doc.save(target) }

    @Test
    fun readsTextWithPositionsAndSearchesIt() {
        val f = File(dir, "t.pdf")
        write(f) { doc ->
            val font = PDType1Font(Standard14Fonts.FontName.HELVETICA)
            for (t in listOf("Quarterly revenue grew", "Nothing here", "Revenue and profit")) {
                val p = PDPage(PDRectangle.A4); doc.addPage(p)
                PDPageContentStream(doc, p).use { cs -> cs.beginText(); cs.setFont(font, 12f); cs.newLineAtOffset(72f, 700f); cs.showText(t); cs.endText() }
            }
        }
        WindowsPdfReader(f).use { r ->
            assertEquals(3, r.pageCount)
            val p0 = r.pageText(0)
            assertTrue("Quarterly revenue grew" in p0.text.replace('\n', ' ').trim(), p0.text)
            val hits = (0 until 3).flatMap { PdfSearch.find(r.pageText(it), it, "revenue") }
            assertEquals(listOf(0, 2), hits.map { it.pdfPage })
            // The box sits where the text was drawn: 72 pt from the left, near y = 842 - 700 from the top.
            val box = hits[0].rects.single()
            assertTrue(box.left in 100f..140f, "left ${box.left}")
            assertTrue(box.top in 120f..150f && box.bottom > box.top && box.bottom - box.top < 20f, "top ${box.top}")
            assertTrue(box.width in 30f..60f, "width ${box.width}")
        }
    }

    @Test
    fun textSearchAndPickingFollowDisplayedCropAndAllPageRotations() {
        val f = File(dir, "rotated-crop.pdf")
        val rotations = listOf(0, 90, 180, 270)
        write(f) { doc ->
            val font = PDType1Font(Standard14Fonts.FontName.HELVETICA)
            for (rotation in rotations) {
                val p = PDPage(PDRectangle(330f, 260f)).apply {
                    cropBox = PDRectangle(40f, 31f, 250f, 180f)
                    this.rotation = rotation
                }
                doc.addPage(p)
                PDPageContentStream(doc, p).use { cs ->
                    cs.setNonStrokingColor(1f, 0f, 0f)
                    cs.beginText()
                    cs.setFont(font, 18f)
                    cs.newLineAtOffset(68f, 159f)
                    cs.showText("CROWN")
                    cs.endText()
                    cs.setNonStrokingColor(0f, 0f, 1f)
                    cs.beginText()
                    cs.setFont(font, 18f)
                    cs.setTextMatrix(org.apache.pdfbox.util.Matrix.getRotateInstance(Math.PI / 2, 226f, 65f))
                    cs.showText("MINT")
                    cs.endText()
                }
            }
        }
        WindowsPdfReader(f).use { reader ->
            PdfFiles.open(f).use { doc ->
                val renderer = org.apache.pdfbox.rendering.PDFRenderer(doc)
                for ((index, rotation) in rotations.withIndex()) {
                    val page = reader.pageText(index)
                    val image = PdfFiles.render(doc, renderer, index, if (rotation % 180 == 0) 250 else 180)
                    for ((word, red) in listOf("CROWN" to true, "MINT" to false)) {
                        val hit = PdfSearch.find(page, index, word).single()
                        var ink = 0
                        var highlighted = 0
                        var picked = 0
                        for (y in 0 until image.height) {
                            for (x in 0 until image.width) {
                                val rgb = image.getRGB(x, y)
                                val r = (rgb ushr 16) and 255
                                val g = (rgb ushr 8) and 255
                                val b = rgb and 255
                                if (g >= 120 || (if (red) r <= 190 || b >= 120 else b <= 190 || r >= 120)) continue
                                ink++
                                val px = x + 0.5f
                                val py = y + 0.5f
                                // Allow 2 pt for PDFBox's approximate font ascent and antialiasing.
                                if (hit.rects.any { px >= it.left - 2 && px <= it.right + 2 &&
                                        py >= it.top - 2 && py <= it.bottom + 2 }) highlighted++
                                if (page.nearestChar(px, py) in hit.start until hit.end) picked++
                            }
                        }
                        assertTrue(ink >= 30, "rotation $rotation $word rendered only $ink colored pixels")
                        assertTrue(highlighted * 100 >= ink * 85, "rotation $rotation $word highlight $highlighted/$ink")
                        assertTrue(picked * 100 >= ink * 90, "rotation $rotation $word picking $picked/$ink")
                    }
                }
            }
        }
    }


    @Test
    fun outlineAndBookmarksAreWrittenIntoTheExportedPdf() {
        val src = File(dir, "src.pdf")
        write(src) { doc ->
            val font = PDType1Font(Standard14Fonts.FontName.HELVETICA)
            repeat(3) { i ->
                val p = PDPage(PDRectangle.A4); doc.addPage(p)
                PDPageContentStream(doc, p).use { cs -> cs.beginText(); cs.setFont(font, 12f); cs.newLineAtOffset(72f, 700f); cs.showText("Page ${i + 1}"); cs.endText() }
            }
            val root = PDDocumentOutline(); doc.documentCatalog.documentOutline = root
            fun item(title: String, page: Int) = PDOutlineItem().also { it.title = title; it.destination = PDPageFitDestination().also { d -> d.page = doc.getPage(page) } }
            val ch = item("Chapter one", 0); root.addLast(ch); ch.addLast(item("Section 1.1", 1)); root.addLast(item("Chapter two", 2))
            root.openNode()
        }
        val imported = PdfFiles.import(files, src)
        val state = NotebookState(NotebookMeta(imported.notebookId, "T", 0, 0, pdf = app.anotelly.core.model.PdfRef("pdf", 3)))
        imported.pageSizes.forEachIndexed { i, s -> state.apply(Operation.AddPage(PageInfo("p$i", Template.Blank, s.width, s.height, pdfPageIndex = i), i)) }
        state.apply(Operation.PutElement("p2", newBookmark("Look again", 595f)))
        val target = File(dir, "out.pdf")
        Exporter.exportPdf(files, state, target)
        PdfFiles.open(target).use { doc ->
            val outline = WindowsPdfReader.outlineOf(doc)
            assertEquals(listOf("Chapter one", "Section 1.1", "Chapter two", "Bookmarks", "Look again"), outline.map { it.title })
            assertEquals(listOf(0, 1, 0, 0, 1), outline.map { it.level })
            assertEquals(listOf(0, 1, 2, 2, 2), outline.map { it.pdfPage })
        }
        // The reader of the original gives the same outline.
        WindowsPdfReader(src).use { r -> assertEquals(listOf("Chapter one", "Section 1.1", "Chapter two"), r.outline().map { it.title }) }
    }

    @Test
    fun mixedPageSizesAndRotationsKeepTheirShape() {
        val f = File(dir, "mixed.pdf")
        write(f) { doc ->
            for ((rect, rot) in listOf(PDRectangle.A4 to 0, PDRectangle.A5 to 0, PDRectangle.LETTER to 90, PDRectangle(300f, 200f) to 270, PDRectangle.A3 to 180)) {
                doc.addPage(PDPage(rect).also { it.rotation = rot })
            }
        }
        val s = PdfFiles.pageSizes(f)
        assertEquals(5, s.size)
        assertEquals(PDRectangle.A5.width, s[1].width, 0.1f)
        assertEquals(PDRectangle.LETTER.height, s[2].width, 0.1f) // a quarter turn swaps the sides
        assertEquals(200f, s[3].width, 0.1f); assertEquals(300f, s[3].height, 0.1f)
        assertEquals(PDRectangle.A3.width, s[4].width, 0.1f)
    }

    @Test
    fun aLargePdfImportsSearchesAndRendersQuickly() {
        val f = File(dir, "big.pdf")
        write(f) { doc ->
            val font = PDType1Font(Standard14Fonts.FontName.HELVETICA)
            repeat(600) { i ->
                val p = PDPage(PDRectangle.A4); doc.addPage(p)
                PDPageContentStream(doc, p).use { cs ->
                    cs.beginText(); cs.setFont(font, 10f); cs.setLeading(12f); cs.newLineAtOffset(40f, 780f)
                    for (line in 0 until 40) { cs.showText("Line $line of page $i lorem ipsum dolor sit amet" + if (i == 431 && line == 7) " NEEDLE" else ""); cs.newLine() }
                    cs.endText()
                }
            }
        }
        val t0 = System.nanoTime()
        val imported = PdfFiles.import(files, f)
        val importMs = (System.nanoTime() - t0) / 1e6
        assertEquals(600, imported.pageSizes.size)
        assertTrue(importMs < 5000, "import of 600 pages took $importMs ms")

        val t1 = System.nanoTime()
        val hits = WindowsPdfReader(files.pdfFor(imported.notebookId)).use { r ->
            (0 until r.pageCount).flatMap { PdfSearch.find(r.pageText(it), it, "needle") }
        }
        val searchMs = (System.nanoTime() - t1) / 1e6
        assertEquals(listOf(431), hits.map { it.pdfPage })
        assertTrue(searchMs < 30_000, "searching 600 pages took $searchMs ms")

        // A page far into the document renders on its own, without reading the pages before it.
        val t2 = System.nanoTime()
        val img = PdfFiles.renderPage(files.pdfFor(imported.notebookId), 599, 600)!!
        val renderMs = (System.nanoTime() - t2) / 1e6
        assertEquals(600, img.width)
        assertTrue(renderMs < 4000, "rendering page 600 took $renderMs ms")
    }
}
