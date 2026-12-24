package app.anotelly.windows.spike

import org.apache.pdfbox.Loader
import org.apache.pdfbox.pdmodel.PDDocument
import org.apache.pdfbox.pdmodel.PDPage
import org.apache.pdfbox.pdmodel.PDPageContentStream
import org.apache.pdfbox.pdmodel.common.PDRectangle
import org.apache.pdfbox.pdmodel.font.PDType1Font
import org.apache.pdfbox.pdmodel.font.Standard14Fonts
import org.apache.pdfbox.rendering.ImageType
import org.apache.pdfbox.rendering.PDFRenderer
import java.io.File
import kotlin.random.Random
import kotlin.test.Test

/** Throwaway timing for the PDF library spike; run with -Dpdfbench=<dir>. */
class PdfBoxBench {
    @Test
    fun bench() {
        val dir = System.getenv("PDFBENCH") ?: return
        val text = File(dir, "text.pdf")
        val vector = File(dir, "vector.pdf")
        make(text, pages = 60, heavy = false)
        make(vector, pages = 10, heavy = true)
        for (f in listOf(text, vector)) {
            val t0 = System.nanoTime()
            Loader.loadPDF(f).use { doc ->
                val tLoad = (System.nanoTime() - t0) / 1e6
                val r = PDFRenderer(doc)
                r.renderImage(0, 0.5f, ImageType.RGB) // warm-up (fonts, class loading)
                for (w in listOf(600, 1240, 2480)) {
                    val times = (1..5).map { i ->
                        val s = System.nanoTime()
                        r.renderImage(i % doc.numberOfPages, w / doc.getPage(0).cropBox.width, ImageType.RGB)
                        (System.nanoTime() - s) / 1e6
                    }.sorted()
                    println("[pdfbench] ${f.name} ${doc.numberOfPages}p load %.0f ms  width $w px: median %.0f ms, max %.0f ms".format(tLoad, times[2], times[4]))
                }
            }
        }
        val rt = Runtime.getRuntime()
        println("[pdfbench] heap used %.0f MB".format((rt.totalMemory() - rt.freeMemory()) / 1e6))
    }

    private fun make(f: File, pages: Int, heavy: Boolean) {
        val rnd = Random(1)
        PDDocument().use { doc ->
            val font = PDType1Font(Standard14Fonts.FontName.HELVETICA)
            repeat(pages) { p ->
                val page = PDPage(PDRectangle.A4)
                doc.addPage(page)
                PDPageContentStream(doc, page).use { cs ->
                    if (heavy) {
                        // ~20k short vector segments: a dense chart or a scanned-to-vector drawing.
                        cs.setLineWidth(0.3f)
                        repeat(20000) {
                            val x = rnd.nextFloat() * 595; val y = rnd.nextFloat() * 842
                            cs.moveTo(x, y); cs.lineTo(x + rnd.nextFloat() * 20, y + rnd.nextFloat() * 20)
                        }
                        cs.stroke()
                    } else {
                        cs.beginText(); cs.setFont(font, 10f); cs.newLineAtOffset(50f, 800f); cs.setLeading(13f)
                        repeat(55) { cs.showText("Page ${p + 1} line $it: the quick brown fox jumps over the lazy dog 0123456789"); cs.newLine() }
                        cs.endText()
                    }
                }
            }
            doc.save(f)
        }
    }
}
