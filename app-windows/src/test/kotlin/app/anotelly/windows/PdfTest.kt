package app.anotelly.windows

import app.anotelly.windows.app.AppFiles
import app.anotelly.windows.app.SelfTestSteps
import app.anotelly.windows.pdf.PdfFiles
import org.apache.pdfbox.pdmodel.PDDocument
import org.apache.pdfbox.pdmodel.PDPage
import org.apache.pdfbox.pdmodel.common.PDRectangle
import org.apache.pdfbox.pdmodel.encryption.AccessPermission
import org.apache.pdfbox.pdmodel.encryption.StandardProtectionPolicy
import java.io.File
import java.io.IOException
import java.nio.file.Files
import kotlin.math.abs
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class PdfTest {
    private val dir: File = Files.createTempDirectory("anotelly-pdf").toFile()
    private val files = AppFiles(File(dir, "home"))

    @AfterTest
    fun cleanup() { dir.deleteRecursively() }

    @Test
    fun importCopiesThePdfAndReadsSizesWithRotation() {
        val src = File(dir, "My lecture.pdf").also { SelfTestSteps.samplePdf(it) }
        val imported = PdfFiles.import(files, src)
        assertEquals("My lecture", imported.title)
        assertTrue(files.pdfFor(imported.notebookId).exists())
        val (a, b) = imported.pageSizes
        assertTrue(abs(a.width - 595.28f) < 0.1f && abs(a.height - 841.89f) < 0.1f, "$a")
        assertTrue(abs(b.width - 841.89f) < 0.1f && abs(b.height - 595.28f) < 0.1f, "rotated page is landscape: $b")
    }

    @Test
    fun renderedPageHasTheRequestedWidth() {
        val src = File(dir, "a.pdf").also { SelfTestSteps.samplePdf(it) }
        val img = PdfFiles.renderPage(src, 1, 800)!!
        assertEquals(800, img.width)
        assertTrue(abs(img.height - 800 * 595.28f / 841.89f) <= 1f, "landscape page keeps its aspect ratio: ${img.height}")
    }

    @Test
    fun passwordProtectedAndBrokenFilesGiveReadableErrors() {
        val locked = File(dir, "locked.pdf")
        PDDocument().use { doc ->
            doc.addPage(PDPage(PDRectangle.A4))
            doc.protect(StandardProtectionPolicy("owner", "user", AccessPermission()).apply { encryptionKeyLength = 128 })
            doc.save(locked)
        }
        val e = assertFailsWith<IOException> { PdfFiles.import(files, locked) }
        assertTrue("password" in e.message!!, e.message)

        val junk = File(dir, "junk.pdf").apply { writeText("not a pdf") }
        val e2 = assertFailsWith<IOException> { PdfFiles.import(files, junk) }
        assertTrue("could not be read" in e2.message!!, e2.message)
        assertEquals(0, File(files.home, "pdf").listFiles()!!.size, "failed imports leave nothing behind")
    }
}
