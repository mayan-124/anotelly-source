package app.anotelly.core.ui

import app.anotelly.core.model.Asset
import app.anotelly.core.model.BrushSpec
import app.anotelly.core.model.ElementKind
import app.anotelly.core.model.PageElement
import app.anotelly.core.model.PageSize
import app.anotelly.core.model.PdfRef
import app.anotelly.core.model.Stroke
import app.anotelly.core.model.StrokePoints
import app.anotelly.core.model.Template
import app.anotelly.core.model.oplog.Operation
import app.anotelly.core.storage.JvmStore
import app.anotelly.core.storage.NotebookSession
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNull

class PageToolsTest {
    private var now = 1_700_000_000_000L
    private val clock = { now++ }

    private fun stroke(id: String) = Stroke(id, BrushSpec("pen", -16777216, 2f), StrokePoints.Builder().add(1f, 1f, 0.5f).add(9f, 9f, 0.5f).build())

    @Test
    fun duplicateAndInsertFromAnotherNotebook() = runTest {
        val store = JvmStore.open(null, clock)
        val pdfId = store.createNotebook(
            "Slides", pageSize = PageSize(800f, 600f), template = Template.Blank,
            pdf = PdfRef("background.pdf", 1), pdfPageSizes = listOf(PageSize(800f, 600f)),
        )
        val other = store.load(pdfId).state
        val id = store.createNotebook("Mine", template = Template.Grid)
        val e = EditorState(NotebookSession(store, store.load(id), backgroundScope, StandardTestDispatcher(testScheduler), clock), backgroundScope)
        val p = e.pages[0].id
        val img = Asset("img", "image/png", byteArrayOf(1, 2))
        e.perform(
            listOf(
                Operation.AddStroke(p, stroke("s1")),
                Operation.PutAsset(img),
                Operation.PutElement(p, PageElement("el", ElementKind.Image.id, 0f, 0f, 10f, 10f, assetId = "img")),
            ),
        )

        val i = e.duplicatePage(p)
        assertEquals(1, i)
        val copy = e.pages[1]
        assertNotEquals(p, copy.id)
        assertEquals(Template.Grid, copy.template)
        assertEquals(1, e.strokes(copy.id).size)
        assertNotEquals("s1", e.strokes(copy.id).single().id)
        assertEquals("img", e.elements(copy.id).single().assetId)
        e.undo()
        assertEquals(1, e.pages.size)

        val at = e.insertPages(other, other.pages, 0)
        assertEquals(1, at)
        val inserted = e.pages[1]
        assertNull(inserted.pdfPageIndex, "the PDF stays in its notebook")
        assertEquals(800f, inserted.width)
        assertEquals(Template.Blank, inserted.template)
    }
}
