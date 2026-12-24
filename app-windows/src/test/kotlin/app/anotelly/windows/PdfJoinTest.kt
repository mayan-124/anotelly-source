package app.anotelly.windows

import app.anotelly.core.storage.PdfJoin
import org.apache.pdfbox.Loader
import org.apache.pdfbox.text.PDFTextStripper
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import kotlin.test.*

/** The parts of a long Android PDF export are joined without a PDF library (PdfJoin); here a PDF library reads what comes out. */
class PdfJoinTest {
    private val made = ArrayList<File>()
    @AfterTest fun clean() { made.forEach { it.delete() } }
    private fun file(b: ByteArray) = File.createTempFile("join", ".pdf").also { it.writeBytes(b); made += it }

    /** A PDF in the form Android writes: names and words that look like references, and picture data that does too. */
    private fun part(vararg words: String): File {
        val objs = ArrayList<String>(); fun add(s: String): Int { objs += s; return objs.size }
        val info = add("<</Title (not 1 0 R \\) but (3 0 R) words)\n/Id <31203020 52>>>"); val font = add("<</Type /Font /Subtype /Type1 /BaseFont /Helvetica>>")
        val root = objs.size + 1 + words.size * 2
        val kids = words.map { w -> val s = "% 1 0 R\nBT /F2 20 Tf 40 300 Td ($w) Tj ET\n"; val c = add("<</Length ${s.length}>> stream\n${s}endstream"); add("<</Type /Page\n/Resources <</Font <</F2 $font 0 R>>>>\n/MediaBox [0 0 300 400]\n/Contents $c 0 R\n/Parent $root 0 R>>") }
        assertEquals(root, add("<</Type /Pages\n/Count ${kids.size}\n/Kids [${kids.joinToString(" ") { "$it 0 R" }}]>>")); val cat = add("<</Type /Catalog\n/Pages $root 0 R>>")
        val out = StringBuilder("%PDF-1.4\n%abcd\n"); val at = objs.mapIndexed { i, o -> out.length.also { out.append("${i + 1} 0 obj\n$o\nendobj\n") } }; val table = out.length
        out.append("xref\n0 ${objs.size + 1}\n0000000000 65535 f \n"); for (a in at) out.append(a.toString().padStart(10, '0') + " 00000 n \n")
        out.append("trailer\n<</Size ${objs.size + 1}\n/Root $cat 0 R\n/Info $info 0 R>>\nstartxref\n$table\n%%EOF\n")
        return file(out.toString().toByteArray(Charsets.ISO_8859_1))
    }
    private fun pages(b: ByteArray) = Loader.loadPDF(b).use { d -> (1..d.numberOfPages).map { n -> PDFTextStripper().run { startPage = n; endPage = n; getText(d).trim() } } }

    @Test fun thePagesOfAllPartsFollowOneAnother() {
        val out = ByteArrayOutputStream(); PdfJoin.join(listOf(part("one", "two"), part("three"), part("four", "five", "six")), out)
        assertEquals(listOf("one", "two", "three", "four", "five", "six"), pages(out.toByteArray()))
        // What came out can be joined again.
        val again = ByteArrayOutputStream(); PdfJoin.join(listOf(file(out.toByteArray()), part("seven")), again); assertEquals(7, pages(again.toByteArray()).size)
    }

    @Test fun anotherFormIsRefusedBeforeAnythingIsWritten() {
        val good = part("x"); val text = good.readText(Charsets.ISO_8859_1)
        for (b in listOf("", "hello", text.dropLast(30), text.replace("trailer\n<<", "trailer\n<</Prev 9 "), text.replace("xref\n0 ", "XREF\n0 "))) {
            val out = ByteArrayOutputStream(); assertFailsWith<IOException> { PdfJoin.join(listOf(good, file(b.toByteArray(Charsets.ISO_8859_1))), out) }; assertEquals(0, out.size())
        }
    }
}
