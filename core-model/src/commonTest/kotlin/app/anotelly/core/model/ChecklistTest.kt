package app.anotelly.core.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ChecklistTest {
    private val stored = "milk\n[x] bread\n\n[x] "

    @Test fun marksAreSeparateFromTheWords() {
        assertEquals("milk\nbread\n\n", Checklist.words(stored))
        assertEquals(listOf(false, true, false, true), Checklist.done(stored).toList())
        assertEquals("[ ] milk\n[x] bread\n[ ] \n[x] ", Checklist.plain(stored))
        assertEquals("plain", Checklist.words("plain"))
    }

    @Test fun tickingTwiceGivesTheTextBack() {
        for (line in 0..3) assertEquals(stored, Checklist.toggle(Checklist.toggle(stored, line), line))
        assertEquals("[x] milk", Checklist.toggle("milk", 0))
        assertEquals("milk", Checklist.toggle("milk", 7), "a line that is not there")
    }

    @Test fun everyShownOffsetMapsBackToItself() {
        val shown = Checklist.words(stored)
        for (i in 0..shown.length) assertEquals(i, Checklist.toWords(stored, Checklist.toStored(stored, i)), "offset $i")
        for (i in 0..stored.length) assertTrue(Checklist.toWords(stored, i) in 0..shown.length)
        assertEquals(9, Checklist.toStored(stored, 5), "the start of a finished line is after its mark")
    }

    @Test fun backspaceAtTheStartOfAFinishedLineClearsItsTick() {
        // The caret is before "bread" (offset 9); backspace removes the mark's space.
        assertEquals("milk\nbread" to 5, Checklist.typed("milk\n[x] bread", "milk\n[x]bread", 8))
        assertEquals("[x] " to 4, Checklist.typed("[x", "[x]", 3), "typing the mark ticks the line")
        assertEquals("a\nb" to 1, Checklist.typed("a", "a\nb", 1), "other typing is left alone")
    }

    @Test fun wrappedItemsAreOneTickAndTheBoxIsOnTheFirstRow() {
        val e = PageElement("t", ElementKind.Text.id, 0f, 0f, 90f, 50f, text = "[x] aaa bbb ccc ddd\nshort", fontSize = 10f, list = Checklist.LIST)
        val rows = TextLines.layout(e) { it.length * 10f }
        assertTrue(rows.size > 2)
        assertEquals(1, rows.count { it.first && it.paragraph == 0 })
        assertTrue(rows.filter { it.paragraph == 0 }.all { it.done })
        assertFalse(rows.last().done)
        assertEquals("short", rows.last().text)
        assertTrue(rows.all { it.marker == null && it.indent > 0f })
        val box = TextLines.checkBox(e, 1)
        assertTrue(box.right <= rows[0].indent, "the box is clear of the words")
        assertTrue(box.top >= TextLines.lineHeight(e) && box.bottom <= 2 * TextLines.lineHeight(e), "the box is on its row")
    }

    @Test fun aFinishedColourIsFainterAndOpaqueInkStaysTheSameHue() {
        assertEquals(0x8C123456.toInt(), TextLines.doneColor(0xFF123456.toInt()))
    }

    @Test fun olderReadersIgnoreTheMarkerType() = assertNull(TextLines.marker(Checklist.LIST, 0))
}

class PaintOrderTest {
    private fun s(id: String, brush: String) = Stroke(id, BrushSpec(brush, -1, 2f), StrokePoints.Builder().add(0f, 0f, 1f).build())

    @Test fun highlighterGoesFirstAndEachKindKeepsItsOrder() {
        val list = listOf(s("a", "ink.pen"), s("h1", BrushIds.HIGHLIGHTER), s("b", "stamp.chalk"), s("h2", BrushIds.HIGHLIGHTER))
        assertEquals(listOf("h1", "h2", "a", "b"), PaintOrder.of(list, true).map { it.id })
        assertTrue(PaintOrder.of(list, false) === list)
        assertEquals(listOf("a", "h1", "b", "h2"), list.map { it.id }, "the stored order is not touched")
    }

    @Test fun nothingIsCopiedWhenTheOrderIsAlreadyRight() {
        for (list in listOf(emptyList(), listOf(s("a", "ink.pen")), listOf(s("h", BrushIds.HIGHLIGHTER)), listOf(s("h", BrushIds.HIGHLIGHTER), s("a", "ink.pen")))) {
            assertTrue(PaintOrder.of(list, true) === list)
        }
    }
}

class CoverLookTest {
    @Test fun survivesTheFormatAndUnknownValuesAreTheDefault() {
        val look = CoverLook(CoverStyle.Dots, 0x0A2B3C)
        assertEquals("dots:0A2B3C", look.encode())
        assertEquals(look, CoverLook.decode(look.encode()))
        for (bad in listOf(null, "", "dots", "dots:12", "dots:GGGGGG", "neon:112233", "a:b:c")) assertNull(CoverLook.decode(bad), "$bad")
    }

    @Test fun aNewerManifestOpensInAnOlderReaderAndAnOldOneHere() {
        val meta = NotebookMeta("book", "Example", 1, 1, cover = "dots:0A2B3C")
        val json = app.anotelly.core.model.format.ManifestCodec.encode(meta, listOf(PageInfo("p", Template.Blank, 50f, 50f)))
        assertEquals("dots:0A2B3C", app.anotelly.core.model.format.ManifestCodec.decode(json).meta.cover)
        assertEquals("Example", app.anotelly.core.model.legacy.ManifestCodec.decode(json).meta.title)
        val plain = app.anotelly.core.model.format.ManifestCodec.encode(meta.copy(cover = null), emptyList())
        assertFalse("cover" in plain, "a notebook without a chosen cover is written as before")
    }

    @Test fun theLogRebuildsTheCover() {
        val s = NotebookState(NotebookMeta("b", "t", 1, 1))
        assertTrue(s.apply(app.anotelly.core.model.oplog.Operation.EditMeta(app.anotelly.core.model.oplog.MetaKeys.COVER, "plain:FFFFFF")))
        assertEquals("plain:FFFFFF", s.meta.cover)
        s.apply(app.anotelly.core.model.oplog.Operation.EditMeta(app.anotelly.core.model.oplog.MetaKeys.COVER, null))
        assertNull(s.meta.cover)
    }
}
