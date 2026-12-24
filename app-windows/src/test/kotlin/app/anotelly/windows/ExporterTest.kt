package app.anotelly.windows

import app.anotelly.core.model.*
import app.anotelly.core.model.oplog.Operation
import app.anotelly.core.storage.JvmStore
import app.anotelly.core.storage.NotebookArchive
import app.anotelly.core.storage.loadForExport
import app.anotelly.core.ui.exportPages
import app.anotelly.windows.app.AppFiles
import app.anotelly.windows.export.Exporter
import app.anotelly.windows.pdf.PdfFiles
import org.apache.pdfbox.text.PDFTextStripper
import java.io.File
import java.io.IOException
import java.nio.file.Files
import javax.imageio.ImageIO
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/**
 * The Windows file paths: an Android-made notebook (committed fixture, written by the Android
 * build of core-storage) imported through the Windows importer, then exported as PDF, PNG,
 * notebook file and backup.
 */
class ExporterTest {
    private val dir: File = Files.createTempDirectory("anotelly-export").toFile()
    private val files = AppFiles(File(dir, "home"))
    private val store = JvmStore.open(null)
    private val androidMade = File(System.getProperty("anotelly.fixtures"), "android-made.anote")

    @AfterTest
    fun cleanup() { dir.deleteRecursively() }

    private fun importAndroidMade(): String = Exporter.importArchive(files, store, androidMade)

    @Test
    fun newPapersExportBothWays() {
        for (template in Template.builtIn - Template.Blank) {
            val id = store.createNotebook("Dummy", template = template)
            val state = store.load(id).state
            val pdf = File(dir, template.id + ".pdf")
            val pngs = File(dir, template.id)
            Exporter.exportPdf(files, state, pdf)
            Exporter.exportPngs(files, state, "Dummy", pngs)
            val image = ImageIO.read(pngs.listFiles()!!.single())
            kotlin.test.assertTrue((0 until image.height).any { y ->
                (0 until image.width).any { x -> image.getRGB(x,y) != image.getRGB(0,0) }
            })
            org.apache.pdfbox.Loader.loadPDF(pdf).use { kotlin.test.assertEquals(1, it.numberOfPages) }
        }
    }

    /** To-do boxes and highlighter order come out the same in PNG and PDF. */
    @Test
    fun toDoListsAndTheHighlighterOrderReachBothExports() {
        val id = store.createNotebook("Todo", pageSize = PageSize(300f, 300f), template = Template.Blank)
        val page = store.load(id).state.pages.single().id
        val red = 0xFFC00000.toInt()
        val box = PageElement("t", ElementKind.Text.id, 20f, 20f, 200f, 100f, color = red, text = "[x] done\nopen", fontSize = 40f, list = app.anotelly.core.model.Checklist.LIST)
        fun line(sid: String, brush: String, color: Int, width: Float) = Stroke(sid, BrushSpec(brush, color, width),
            StrokePoints.Builder().apply { for (i in 0..20) add(40f + i * 10f, 220f, 0.5f, timeMs = i * 8) }.build())
        store.append(id, listOf(Operation.PutElement(page, box),
            Operation.AddStroke(page, line("ink", "ballpoint", 0xFF000000.toInt(), 10f)), Operation.AddStroke(page, line("mark", BrushIds.HIGHLIGHTER, 0xFFFFE000.toInt(), 40f))))
        val state = store.load(id).state
        val pdf = File(dir, "todo.pdf"); val folder = File(dir, "todo")
        Exporter.exportPdf(files, state, pdf)
        Exporter.exportPngs(files, state, "Todo", folder)
        val png = ImageIO.read(folder.listFiles()!!.single())
        for ((name, image) in listOf("png" to png, "pdf" to requireNotNull(PdfFiles.renderPage(pdf, 0, png.width)))) {
            val k = image.width / 300f
            fun at(x: Float, y: Float) = java.awt.Color(image.getRGB((x * k).toInt(), (y * k).toInt()))
            val ticked = app.anotelly.core.model.TextLines.checkBox(box, 0)
            val open = app.anotelly.core.model.TextLines.checkBox(box, 1)
            // The corner region of the ticked box is filled (faint red); the open box is paper inside with a red edge.
            at(20f + ticked.left + 6f, 20f + ticked.top + 6f).let { assertTrue(it.red > 200 && it.green in 60..190, "$name: ticked box is filled: $it") }
            at(20f + (open.left + open.right) / 2, 20f + (open.top + open.bottom) / 2).let { assertTrue(it.green > 245, "$name: open box is empty: $it") }
            at(20f + open.left + 1.2f, 20f + (open.top + open.bottom) / 2).let { assertTrue(it.red > 150 && it.green < 60, "$name: open box has an edge: $it") }
            at(140f, 220f).let { assertTrue(it.red < 30 && it.green < 30, "$name: ink over the highlighter stays black: $it") }
            at(140f, 233f).let { assertTrue(it.red > 200 && it.blue < 200, "$name: the highlighter shows beside the ink: $it") }
        }
    }

    @Test
    fun markerTipsHaveDistinctEndsInPngAndPdf() {
        val id = store.createNotebook("Tips", pageSize = PageSize(300f, 300f), template = Template.Blank)
        val page = store.load(id).state.pages.single().id
        val tips = listOf(HighlighterTip.Round, HighlighterTip.Chisel, HighlighterTip.Square)
        store.append(id, tips.mapIndexed { i, tip ->
            val y = 60f + i * 80f
            val points = StrokePoints.Builder().apply {
                add(60f, y, 0.5f, timeMs = 0)
                add(180f, y, 0.5f, timeMs = 50)
            }.build()
            Operation.AddStroke(page, Stroke("line$i",
                BrushSpec(BrushIds.HIGHLIGHTER, 0xFFFFFF00.toInt(), 20f, highlighterTip = tip), points))
        })
        val state = store.load(id).state
        val pdf = File(dir, "tips.pdf")
        val folder = File(dir, "png")
        Exporter.exportPdf(files, state, pdf)
        Exporter.exportPngs(files, state, "Tips", folder)
        val png = ImageIO.read(folder.listFiles()!!.single())
        for (image in listOf(png, requireNotNull(PdfFiles.renderPage(pdf, 0, png.width)))) {
            fun marked(y: Int, offset: Int) = (image.getRGB(104, 2 * y + offset) and 255) < 245
            assertTrue(marked(60, 0) && !marked(60, 16), "round")
            assertTrue(!marked(140, 0) && !marked(140, 16), "chisel")
            assertTrue(marked(220, 0) && marked(220, 16), "square")
        }
    }

    @Test
    fun androidMadeNotebookImportsWithItsPdf() {
        val id = importAndroidMade()
        val state = store.load(id).state
        assertEquals("Cross-platform notebook — Grüße ✓", state.meta.title)
        assertEquals(listOf(4, 5, 6), state.pages.map { state.strokes(it.id).size })
        val pdf = files.pdfFor(id)
        assertTrue(pdf.exists(), "PDF stored where the canvas looks for it")
        assertEquals(1, PdfFiles.pageSizes(pdf).size)
        assertTrue(PdfFiles.renderPage(pdf, 0, 400) != null, "PDFBox renders the Android notebook's PDF")
    }

    @Test
    fun pdfExportKeepsTheOriginalPdfAsVectorAndAddsInk() {
        val id = importAndroidMade()
        val out = File(dir, "out/notes.pdf")
        Exporter.exportPdf(files, store.load(id).state, out)
        PdfFiles.open(out).use { doc ->
            assertEquals(3, doc.numberOfPages)
            assertEquals(listOf(400f, 612f, 595f), doc.pages.map { PdfFiles.size(it).width })
            assertTrue("Anotelly cross-platform" in PDFTextStripper().getText(doc), "background text stays text")
        }
        assertEquals(listOf("notes.pdf"), out.parentFile.list()!!.toList(), "no temporary files left")
    }

    @Test
    fun pngExportWritesOneImagePerPageWithoutOverwriting() {
        val id = importAndroidMade()
        val state = store.load(id).state
        val folder = File(dir, "png")
        assertEquals(3, Exporter.exportPngs(files, state, "A/B: notes", folder))
        assertEquals(3, Exporter.exportPngs(files, state, "A/B: notes", folder))
        val names = folder.list()!!.sorted()
        assertEquals(6, names.size)
        assertTrue("A_B_ notes-p001.png" in names && "A_B_ notes-p001 (2).png" in names, names.toString())
        val img = ImageIO.read(File(folder, "A_B_ notes-p001.png"))
        assertEquals(800, img.width, "2 px per point")
    }

    @Test
    fun notebookFileAndBackupRoundTrip() {
        val id = importAndroidMade()
        val anote = File(dir, "n.anote")
        Exporter.exportArchive(files, store, id, anote)
        val c = anote.inputStream().use { NotebookArchive.read(it) }
        assertEquals(store.load(id).state.pages, c.state.pages)
        assertTrue(c.pdf != null)

        val zip = File(dir, "backup.zip")
        assertEquals(1, Exporter.backup(files, store, zip))
        val other = JvmStore.open(null)
        val otherFiles = AppFiles(File(dir, "other"))
        val r = Exporter.restore(otherFiles, other, zip)
        assertEquals(1, r.restored)
        assertTrue(otherFiles.pdfFor(id).exists())
        val copy = Exporter.importArchive(otherFiles, other, anote)
        assertTrue(copy != id, "importing a notebook that exists makes a copy")
        assertEquals("Cross-platform notebook — Grüße ✓ (copy)", other.summary(copy)!!.title)
    }

    private fun inkedNotebook(pages: Int): String {
        val id = store.createNotebook("Stream", pageSize = PageSize(300f, 300f), template = Template.Blank, pageCount = pages)
        val ids = store.load(id).state.pages.map { it.id }
        store.append(id, ids.mapIndexed { i, page ->
            val points = StrokePoints.Builder().apply { add(20f, 20f + i, 0.5f, timeMs = 0); add(200f, 100f, 0.5f, timeMs = 40) }.build()
            Operation.AddStroke(page, Stroke("s$i", BrushSpec(BrushIds.PEN, 0xFF000000.toInt(), 3f), points))
        })
        // Saved as a snapshot, as an open notebook would have been, so a lazy load finds the strokes in the page blobs.
        val loaded = store.load(id)
        store.writeSnapshot(id, loaded.lastSeq, app.anotelly.core.storage.SnapshotData(
            loaded.state.meta, loaded.state.pages, loaded.state.pages.associate { it.id to loaded.state.strokes(it.id) }, emptySet()))
        return id
    }

    @Test
    fun aPageByPageExportMatchesTheWholeNotebookExportAndHoldsOnePageAtATime() {
        val id = inkedNotebook(12)
        val io = kotlinx.coroutines.Dispatchers.Unconfined
        val whole = File(dir, "whole.pdf")
        Exporter.exportPdf(files, store.load(id).state, whole)
        val streamed = store.loadForExport(id, io)
        assertEquals(12, streamed.unloadedPages.size)
        val steps = ArrayList<Pair<Int, Int>>()
        var mostInMemory = 0
        val part = File(dir, "part.pdf")
        Exporter.exportPdf(files, streamed, part, progress = { d, n -> steps += d to n; mostInMemory = maxOf(mostInMemory, 12 - streamed.unloadedPages.size) })
        assertEquals(12 to 12, steps.last())
        assertEquals(12, steps.size)
        assertTrue(mostInMemory <= 1, "the export held $mostInMemory pages")
        org.apache.pdfbox.Loader.loadPDF(part).use { a -> org.apache.pdfbox.Loader.loadPDF(whole).use { b ->
            assertEquals(b.numberOfPages, a.numberOfPages)
            assertEquals(PDFTextStripper().getText(b), PDFTextStripper().getText(a))
        } }
    }

    private fun dummyPdfNotebook() = NotebookState(NotebookMeta(
        id = "dummy-pdf", title = "Dummy PDF", createdAt = 0L, modifiedAt = 0L,
        pdf = PdfRef("background.pdf", 2),
    )).apply {
        restorePage(PageInfo("first", Template.Blank, 300f, 300f, pdfPageIndex = 0), emptyList())
        restorePage(PageInfo("second", Template.Blank, 300f, 300f, pdfPageIndex = 1), emptyList())
        restorePage(PageInfo("plain", Template.Blank, 300f, 300f), emptyList())
    }

    @Test
    fun unavailablePdfNeverPublishesIncompleteWindowsExports() {
        val state = dummyPdfNotebook()
        val source = files.pdfFor(state.meta.id)
        val target = File(dir, "existing.pdf").apply { writeText("earlier PDF export") }
        val folder = File(dir, "png").apply { mkdir() }
        val priorPng = File(folder, "existing.png").apply { writeText("earlier PNG export") }
        fun rejectedWith(message: String) {
            val pdfError = assertFailsWith<IOException> { Exporter.exportPdf(files, state, target) }
            assertTrue(pdfError.message.orEmpty().contains(message), pdfError.message)
            val pngError = assertFailsWith<IOException> { Exporter.exportPngs(files, state, "Dummy", folder) }
            assertTrue(pngError.message.orEmpty().contains(message), pngError.message)
            assertEquals("earlier PDF export", target.readText())
            assertEquals("earlier PNG export", priorPng.readText())
            assertEquals(listOf("existing.png"), folder.list()?.sorted())
            assertTrue(dir.listFiles().orEmpty().none { it.name.endsWith(".part") })
        }

        rejectedWith("missing or inaccessible")
        source.writeText("synthetic invalid PDF")
        rejectedWith("could not be read")
        org.apache.pdfbox.pdmodel.PDDocument().use {
            it.addPage(org.apache.pdfbox.pdmodel.PDPage(org.apache.pdfbox.pdmodel.common.PDRectangle(300f, 300f)))
            it.save(source)
        }
        // The first page exists; the second does not. Validate the whole selection before writing PNGs.
        rejectedWith("missing a source page")
    }

    @Test
    fun plainNoteRangeStillExportsWithoutOpeningUnavailablePdf() {
        val selection = dummyPdfNotebook().exportPages(setOf(3))
        val target = File(dir, "plain.pdf")
        val folder = File(dir, "png")
        Exporter.exportPdf(files, selection, target)
        assertEquals(1, Exporter.exportPngs(files, selection, "Dummy", folder))
        PdfFiles.open(target).use { assertEquals(1, it.numberOfPages) }
        assertEquals(listOf("Dummy-p001.png"), folder.list()?.sorted())
    }

    @Test
    fun aCancelledPdfOrPngExportLeavesNothingBehind() {
        val id = inkedNotebook(8)
        val io = kotlinx.coroutines.Dispatchers.Unconfined
        val pdf = File(dir, "cancelled.pdf")
        var asked = 0
        val failed = runCatching { Exporter.exportPdf(files, store.loadForExport(id, io), pdf, cancelled = { ++asked > 3 }) }.exceptionOrNull()
        assertTrue(failed is kotlinx.coroutines.CancellationException, failed.toString())
        assertTrue(!pdf.exists() && dir.listFiles()!!.none { it.name.endsWith(".part") }, "a file was left: ${dir.list()!!.toList()}")
        val folder = File(dir, "cancelled-png")
        asked = 0
        val failedPng = runCatching { Exporter.exportPngs(files, store.loadForExport(id, io), "Stream", folder, cancelled = { ++asked > 3 }) }.exceptionOrNull()
        assertTrue(failedPng is kotlinx.coroutines.CancellationException, failedPng.toString())
        assertEquals(0, folder.listFiles()?.size ?: 0)
    }
}
