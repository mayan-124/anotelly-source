package app.anotelly.core.model.legacy

import app.anotelly.core.model.*
import app.anotelly.core.model.format.ManifestCodec as Current
import app.anotelly.core.model.format.StrokeCodec
import kotlin.test.*

class OldReaderTest {
    @Test fun renderedImageAndInkSurvive() {
        val edited = app.anotelly.core.model.PageElement("a","image",0f,0f,5f,5f,
            assetId = "render", sourceAssetId = "original", locked = true, edit = PictureEdit(), alt = "lake")
        val p = PageInfo("p", Template.Blank, 50f, 50f)
        val meta = NotebookMeta("book","Example",1,1)
        assertFalse("minorVersion" in Current.encode(meta, listOf(p)))
        val json = Current.encode(meta, listOf(p), { listOf(edited) })
        assertTrue("minorVersion" in json)
        assertEquals(edited, Current.decode(json).elements.getValue("p").single())
        val old = ManifestCodec.decode(json)
        assertEquals("render", old.elements.getValue("p").single().assetId)
        val strokes = listOf(Stroke("s", BrushSpec("pen", -1, 1f), StrokePoints.Builder().add(1f,2f,.5f).build()))
        val blobs = mapOf("p" to StrokeCodec.encode(strokes))
        assertEquals(strokes, old.pages.flatMap { StrokeCodec.decode(blobs.getValue(it.id)).strokes })
    }
}
