package app.anotelly.windows

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import app.anotelly.core.model.CardSide
import app.anotelly.core.model.PageSize
import app.anotelly.core.model.PdfRef
import app.anotelly.core.model.Template
import app.anotelly.core.storage.JvmStore
import app.anotelly.core.storage.NotebookSession
import app.anotelly.core.ui.EditorState
import app.anotelly.core.ui.PageRegion
import app.anotelly.core.ui.addCard
import app.anotelly.windows.pdf.PdfFiles
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import org.apache.pdfbox.pdmodel.PDDocument
import org.apache.pdfbox.pdmodel.PDPage
import org.apache.pdfbox.pdmodel.PDPageContentStream
import org.apache.pdfbox.pdmodel.common.PDRectangle
import org.apache.pdfbox.rendering.PDFRenderer
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class PdfCardRegionTest {
    @Test
    fun pdfOnlyCardShowsBothSourceCropsWhenThumbnailArrives() = runTest {
        val clock = { 1_700_000_000_000L }
        val store = JvmStore.open(null, clock)
        val paper = PageSize(160f, 200f)
        val id = store.createNotebook("Dummy", template = Template.Blank,
            pdf = PdfRef("background.pdf", 2), pdfPageSizes = listOf(paper, paper))
        val editor = EditorState(NotebookSession(store, store.load(id), backgroundScope,
            StandardTestDispatcher(testScheduler), clock), backgroundScope)
        val pageId = editor.pages[1].id
        val card = editor.addCard(CardSide(pageId, 25f, 25f, 85f, 35f), CardSide(pageId, 25f, 115f, 85f, 35f))
        // Native renderer output from a dummy PDF with no notebook ink. Two separated marks
        // exercise page selection, crop position and y orientation, not just image presence.
        val bitmap = PDDocument().use { doc ->
            doc.addPage(PDPage(PDRectangle(160f, 200f)))
            val page = PDPage(PDRectangle(160f, 200f)).also(doc::addPage)
            PDPageContentStream(doc, page).use { cs ->
                cs.setNonStrokingColor(1f, 0f, 0f)
                cs.addRect(30f, 150f, 75f, 18f)
                cs.fill()
                cs.setNonStrokingColor(0f, 0f, 1f)
                cs.addRect(30f, 56f, 75f, 19f)
                cs.fill()
            }
            PdfFiles.render(doc, PDFRenderer(doc), 1, 320).toComposeImageBitmap()
        }
        var ready = false
        val requests = mutableListOf<Pair<Int, Float>>()
        editor.pdfThumbnail = { index, requestedWidth ->
            requests += index to requestedWidth
            bitmap.takeIf { ready && index == 1 }
        }
        val surround = Color(0xFFE8D1AA)
        val scene = ImageComposeScene(160, 160, Density(1f)) {
            Column(Modifier.background(surround)) {
                val region = Modifier.width(160.dp).height(80.dp)
                PageRegion(editor, card.front, region)
                PageRegion(editor, card.back, region)
            }
        }
        try {
            val loading = scene.render()
            try {
                val pixels = checkNotNull(loading.peekPixels())
                assertTrue(pixels.getColor(80, 40) != Color.Red.toArgb(), "no bitmap is ready yet")
            } finally {
                loading.close()
            }
            ready = true
            editor.requestRedraw() // The same notification the platform thumbnail provider sends.
            val result = scene.render()
            try {
                val pixels = checkNotNull(result.peekPixels())
                assertEquals(Color.Red.toArgb(), pixels.getColor(80, 40), "front PDF content")
                assertEquals(Color.Blue.toArgb(), pixels.getColor(80, 120), "back PDF content")
                assertEquals(surround.toArgb(), pixels.getColor(80, 3), "crop must not overpaint its letterbox")
                assertEquals(surround.toArgb(), pixels.getColor(80, 83), "both cards are clipped")
            } finally {
                result.close()
            }
            assertTrue(requests.isNotEmpty() && requests.all { (index, width) -> index == 1 && width in 1f..1440f })
        } finally {
            scene.close()
        }
    }
}
