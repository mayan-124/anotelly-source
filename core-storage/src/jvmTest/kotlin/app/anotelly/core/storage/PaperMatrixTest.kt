package app.anotelly.core.storage

import app.anotelly.core.model.*
import java.io.ByteArrayOutputStream
import kotlin.test.*

class PaperMatrixTest {
    @Test fun allPapersSizesOrientationsSaveReopenAndExport() {
        val db = JvmStore.open(null) { 1L }
        for (preset in PageSizes.presets) for (landscape in listOf(false, true)) for (t in Template.builtIn) {
            val size = preset.size(landscape)
            val id = db.createNotebook("Dummy", pageSize = size, template = t)
            val original = db.load(id).state.pages.single()
            val bytes = ByteArrayOutputStream()
            NotebookArchive.write(db, id, null, bytes)
            val read = NotebookArchive.read(bytes.toByteArray().inputStream())
            db.importNotebook(read.state, read.log)
            val page = db.load(id).state.pages.single()
            assertEquals(original, page)
            assertEquals(t, page.template)
            assertEquals(size.width, page.width)
            assertEquals(size.height, page.height)
            if (t in listOf(Template.Checklist, Template.Isometric, Template.Meeting)) {
                val lines = assertNotNull(TemplateGeometry.shapes(t, page.width, page.height))
                assertTrue(lines.major.isNotEmpty())
                for (zoom in listOf(.25f, 1f, 8f)) for ((i, v) in (lines.major + lines.minor).withIndex())
                    assertTrue(v * zoom in 0f..(if (i % 2 == 0) page.width else page.height) * zoom)
            }
        }
        assertEquals(Template.Blank, Template.fromId("future"))
    }
}
