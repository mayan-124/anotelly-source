package app.anotelly.windows

import app.anotelly.core.model.*
import app.anotelly.core.storage.*
import app.anotelly.core.ui.*
import app.anotelly.windows.app.SelfTestSteps
import app.anotelly.windows.export.ImageImport
import app.anotelly.windows.pdf.PdfAppend
import java.awt.image.BufferedImage
import java.io.*
import javax.imageio.ImageIO
import kotlin.test.*

class CaptureTest {
    private val dir = kotlin.io.path.createTempDirectory().toFile()
    @AfterTest fun clean() { dir.deleteRecursively() }

    @Test fun importValidatesBeforeDecode() {
        val image = BufferedImage(50,25,BufferedImage.TYPE_INT_RGB)
        image.setRGB(0,0,-1)
        for (type in listOf("png","jpg","gif","bmp")) {
            val f = File(dir,"test.$type")
            assertTrue(ImageIO.write(image,type,f))
            val stored = ImageImport.load(f)
            assertEquals(5000L,pictureBytes(stored.bytes))
            val bytes = f.readBytes()
            f.writeBytes(bytes.copyOf(bytes.size-5))
            assertFails { ImageImport.load(f) }
            assertFails { IncomingFile.copy("wrong.pdf",bytes.inputStream(),dir) }
        }
        assertFails { sampleFactor(10001,10000,2400) }
        assertFails { IncomingFile.copy("bad.png",ByteArray(0).inputStream(),dir) }
        assertFails { IncomingFile.copy("bad.png",object : InputStream() {
            override fun read() = 1
            override fun read(b: ByteArray,off: Int,len: Int) = len
        },dir) }
        val turned = ImageImport.orient(image,6)
        assertEquals(25,turned.width)
        assertEquals(-1,turned.getRGB(24,0))
    }

    @Test fun appendAndRestoreMixedPagesWithoutRenumbering() {
        val src = File(dir,"input.pdf").also { SelfTestSteps.samplePdf(it) }
        val file = File(dir,"output.pdf")
        assertEquals(listOf(0,2,3,4),pageRange("1,3-5",5))
        assertNull(pageRange("2-6",5))
        assertEquals(0,PdfAppend.append(file,src,listOf(0)))
        val original = file.readBytes()
        assertFails { PdfAppend.append(file,src,listOf(999)) }
        assertContentEquals(original,file.readBytes())
        assertEquals(1,PdfAppend.append(file,src,listOf(1,0)))
        val sizes = PdfAppend.inspect(file)
        assertEquals(sizes.first(),sizes.last())
        assertTrue(sizes[1].width > sizes[1].height)
        val db = JvmStore.open(null) { 1L }
        val id = db.createNotebook("Dummy",pdf=PdfRef("background.pdf",3),pdfPageSizes=sizes)
        val archive = ByteArrayOutputStream()
        NotebookArchive.write(db,id,{ file.inputStream() },archive)
        assertContentEquals(file.readBytes(),NotebookArchive.read(archive.toByteArray().inputStream()).pdf)
        val backup = ByteArrayOutputStream()
        Backup.write(db,{ file.inputStream() },backup)
        val dest = JvmStore.open(null) { 2L }
        val out = File(dir,"restored.pdf")
        RestorePlan.inspect(dest,backup.toByteArray().inputStream()).use { plan ->
            plan.applyFiles(dest, emptyMap(),false) { out }
        }
        assertContentEquals(file.readBytes(),out.readBytes())
        assertEquals(listOf(0,1,2),dest.load(id).state.pages.map { it.pdfPageIndex })
    }
}
