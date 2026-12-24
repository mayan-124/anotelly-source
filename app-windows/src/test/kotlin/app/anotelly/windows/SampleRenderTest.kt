package app.anotelly.windows

import app.anotelly.core.model.PaintOrder
import app.anotelly.core.model.Template
import app.anotelly.core.model.PageInfo
import app.anotelly.core.storage.JvmStore
import app.anotelly.core.ui.SampleNotebook
import app.anotelly.windows.export.PageImages
import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue

/** Draws the sample notebook and every paper; with ANOTELLY_SHOTS set the pictures are written there to look at. */
class SampleRenderTest {
    private val out = System.getenv("ANOTELLY_SHOTS")?.takeIf { it.isNotBlank() }?.let { File(it).apply { mkdirs() } }

    @Test
    fun theSampleAndEveryPaperDraw() {
        val store = JvmStore.open(null)
        val s = store.load(SampleNotebook.create(store)).state
        s.pages.forEachIndexed { i, page ->
            val img = PageImages.render(page, PaintOrder.of(s.visibleStrokes(page.id)), 700, null, elements = s.drawnElements(page.id)) { id -> s.asset(id)?.bytes }
            assertTrue(img.width == 700)
            out?.resolve("sample-${i + 1}.png")?.writeBytes(PageImages.png(img))
        }
        for (t in Template.builtIn) {
            val img = PageImages.render(PageInfo("p", t, 595f, 842f), emptyList(), 420, null)
            if (t != Template.Blank) assertTrue((0 until img.height).any { y -> (0 until img.width).any { x -> img.getRGB(x, y) != img.getRGB(0, 0) } }, "$t")
            out?.resolve("paper-${t.id}.png")?.writeBytes(PageImages.png(img))
        }
    }
}
