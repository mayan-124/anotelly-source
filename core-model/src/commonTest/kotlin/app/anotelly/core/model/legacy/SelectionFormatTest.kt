package app.anotelly.core.model.legacy

import app.anotelly.core.model.*
import app.anotelly.core.model.format.ManifestCodec as Current
import app.anotelly.core.model.format.StrokeCodec
import kotlin.test.*

/** Selection batch: group, "in front of ink" and arrangement survive in both directions. */
class SelectionFormatTest {
    private fun stroke(id: String, group: String? = null) =
        Stroke(id, BrushSpec("pen", -1, 1f), StrokePoints.Builder().add(1f, 2f, .5f).add(3f, 4f, .5f).build(), 5L, group)

    @Test fun groupTagRoundTripsAndKeepsOrder() {
        val list = listOf(stroke("c", "g1"), stroke("a"), stroke("b", "g1"))
        val back = StrokeCodec.decode(StrokeCodec.encode(list)).strokes
        assertEquals(list.map { it.id }, back.map { it.id })
        assertEquals(listOf("g1", null, "g1"), back.map { it.group })
        assertEquals(5L, back[0].startMs)
    }

    @Test fun transformedAndCopyKeepTheGroup() {
        val s = stroke("a", "g")
        assertEquals("g", s.transformed(Affine.translate(5f, 5f), "new").group)
        assertEquals("g", s.copy(id = "x").group)
    }

    @Test fun ungroupedStrokeWritesNoTag() {
        assertEquals(StrokeCodec.encodeStroke(stroke("a")).size + 0, StrokeCodec.encodeStroke(stroke("a", null)).size)
        assertTrue(StrokeCodec.encodeStroke(stroke("a", "g")).size > StrokeCodec.encodeStroke(stroke("a")).size)
    }

    @Test fun minorVersionMarker() {
        val p = PageInfo("p", Template.Blank, 50f, 50f)
        val meta = NotebookMeta("book", "Example", 1, 1)
        val grouped = PageElement("e", "shape", 0f, 0f, 5f, 5f, group = "g", over = true, locked = true)
        val json = Current.encode(meta, listOf(p), { listOf(grouped) })
        assertTrue("\"minorVersion\": 2" in json)
        assertEquals(grouped, Current.decode(json).elements.getValue("p").single())
        assertTrue("\"minorVersion\": 2" in Current.encode(meta, listOf(p), strokeGroups = true))
        assertFalse("minorVersion" in Current.encode(meta, listOf(p)))
    }

    /** The frozen copy of the old readers finds every stroke and element of a notebook that uses the new data. */
    @Test fun oldReadersLoseOnlyTheNewFields() {
        val p = PageInfo("p", Template.Blank, 50f, 50f)
        val meta = NotebookMeta("book", "Example", 1, 1)
        val els = listOf(
            PageElement("e1", "shape", 0f, 0f, 5f, 5f, group = "g", over = true),
            PageElement("e2", "text", 1f, 1f, 5f, 5f, text = "hi", locked = true),
        )
        val strokes = listOf(stroke("s2", "g"), stroke("s1"))
        val old = ManifestCodec.decode(Current.encode(meta, listOf(p), { els }, strokeGroups = true))
        assertEquals(listOf("e1", "e2"), old.elements.getValue("p").map { it.id })
        assertEquals("hi", old.elements.getValue("p")[1].text)
        val oldStrokes = OldStrokeCodec.decode(StrokeCodec.encode(strokes)).strokes
        assertEquals(listOf("s2", "s1"), oldStrokes.map { it.id })
    }
}
