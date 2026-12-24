package app.anotelly.core.ui

import app.anotelly.core.model.ElementKind
import app.anotelly.core.model.OutlineItem
import app.anotelly.core.model.PageInfo
import app.anotelly.core.model.PdfPageText
import app.anotelly.core.model.Rect
import app.anotelly.core.model.ShapeType
import app.anotelly.core.model.Template
import app.anotelly.core.model.oplog.Operation
import app.anotelly.core.storage.JvmStore
import app.anotelly.core.storage.NotebookSession
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Bug batch 1, item 6: select and copy PDF text, mark it up, and cover and retype. */
class PdfTextToolsTest {
    private var now = 1_700_000_000_000L
    private val clock = { now++ }

    private val lines = listOf("Hello brave world", "Second line here")

    /** Every character is 6 wide and 10 tall; line l sits at y = 10 + 20 l. A line break has no place. */
    private fun fakePage(): PdfPageText {
        val text = lines.joinToString("\n")
        val boxes = FloatArray(text.length * 4)
        var line = 0
        var col = 0
        for (i in text.indices) {
            if (text[i] == '\n') { for (k in 0 until 4) boxes[4 * i + k] = Float.NaN; line++; col = 0; continue }
            boxes[4 * i] = 10f + col * 6f
            boxes[4 * i + 1] = 10f + line * 20f
            boxes[4 * i + 2] = 10f + col * 6f + 6f
            boxes[4 * i + 3] = 20f + line * 20f
            col++
        }
        return PdfPageText(text, boxes)
    }

    private class Source(val page: PdfPageText) : PdfTextSource {
        override fun open() = object : PdfTextReader {
            override val pageCount = 1
            override fun pageText(index: Int) = page
            override fun outline() = emptyList<OutlineItem>()
            override fun close() {}
        }
    }

    private suspend fun TestScope.editor(): EditorState {
        val store = JvmStore.open(null, clock)
        val id = store.createNotebook("T", pageCount = 1, template = Template.Blank)
        val session = NotebookSession(store, store.load(id), backgroundScope, StandardTestDispatcher(testScheduler), clock)
        val e = EditorState(session, backgroundScope).also { it.viewport.setViewSize(643f, 900f) }
        e.performWithoutUndo(listOf(Operation.AddPage(PageInfo("pdf", Template.Blank, 600f, 800f, pdfPageIndex = 0), 1)))
        e.pdfText = Source(fakePage())
        e.pdfTexts.load(0)
        return e
    }

    private val EditorState.pdfPageId get() = "pdf"
    private fun EditorState.marks() = elements("pdf").filter { it.type == ElementKind.Shape }

    @Test
    fun tappingAWordSelectsIt() = runTest {
        val e = editor()
        // "brave" starts at char 6: x = 10 + 6 * 6 = 46 .. 76.
        e.selectPdfText("pdf", 55f, 15f, 55f, 15f, tap = true)
        assertEquals("brave", e.pdfSelection?.text)
        assertEquals(1, e.pdfSelection?.rects?.size)
    }

    @Test
    fun aTapAwayFromTextClearsTheSelection() = runTest {
        val e = editor()
        e.selectPdfText("pdf", 55f, 15f, 55f, 15f, tap = true)
        assertNotNull(e.pdfSelection)
        e.selectPdfText("pdf", 400f, 600f, 400f, 600f, tap = true)
        assertNull(e.pdfSelection)
    }

    @Test
    fun draggingSelectsAcrossLinesInReadingOrder() = runTest {
        val e = editor()
        // From the "b" of brave to the "S" of Second, and the same drag backwards.
        e.selectPdfText("pdf", 48f, 15f, 12f, 35f, tap = false)
        val forward = e.pdfSelection!!
        assertEquals("brave world S", forward.text)
        assertEquals(2, forward.rects.size)
        e.selectPdfText("pdf", 12f, 35f, 48f, 15f, tap = false)
        assertEquals(forward.text, e.pdfSelection!!.text)
    }

    @Test
    fun copyPutsTheTextOnTheClipboard() = runTest {
        val e = editor()
        var copied: String? = null
        e.textClipboard = { copied = it }
        assertFalse(e.copyPdfSelection(), "nothing picked, nothing to copy")
        e.selectPdfText("pdf", 55f, 15f, 55f, 15f, tap = true)
        assertTrue(e.copyPdfSelection())
        assertEquals("brave", copied)
    }

    @Test
    fun highlightMarksEveryLineInOneUndoStep() = runTest {
        val e = editor()
        e.selectPdfText("pdf", 12f, 15f, 40f, 35f, tap = false)
        val lines = e.pdfSelection!!.rects.size
        assertEquals(2, lines)
        assertTrue(e.markPdfSelection(PdfMark.Highlight))
        val marks = e.marks()
        assertEquals(2, marks.size)
        assertTrue(marks.all { it.shape == ShapeType.Rectangle.id && it.color == 0 && (it.fill ?: 0) ushr 24 == e.tools.markup.highlightAlpha })
        assertNull(e.pdfSelection, "the selection is cleared so the mark shows")
        e.undo()
        assertEquals(0, e.marks().size, "one undo removes the whole highlight")
        e.redo()
        assertEquals(2, e.marks().size)
    }

    @Test
    fun underlineAndStrikethroughAreLinesAlongTheText() = runTest {
        val e = editor()
        e.selectPdfText("pdf", 55f, 15f, 55f, 15f, tap = true)
        e.markPdfSelection(PdfMark.Underline)
        val u = e.marks().single()
        assertEquals(ShapeType.Line.id, u.shape)
        assertEquals(46f, u.x, 0.01f)
        assertEquals(30f, u.w, 0.01f)
        assertTrue(u.y in 17f..20f, "near the bottom of the line, was ${u.y}")
        e.selectPdfText("pdf", 55f, 15f, 55f, 15f, tap = true)
        e.markPdfSelection(PdfMark.Strikethrough)
        val s = e.marks().first { it.id != u.id }
        assertTrue(s.y in 14f..17f, "through the middle of the line, was ${s.y}")
    }

    @Test
    fun theMarksUseTheSavedColours() = runTest {
        val e = editor()
        e.tools.markup = e.tools.markup.copy(highlight = 0xFF00FF00.toInt(), highlightAlpha = 0xB3)
        e.selectPdfText("pdf", 55f, 15f, 55f, 15f, tap = true)
        e.markPdfSelection(PdfMark.Highlight)
        assertEquals(0xB300FF00.toInt(), e.marks().single().fill)
    }

    @Test
    fun linkedCoverRemovalRestoresOriginalAndIsUndoable() = runTest {
        val e = editor()
        e.coverPdfText("pdf", Rect(0f, 0f, 0f, 0f), true, 55f, 15f)
        e.saveText(assertNotNull(e.textDraft), "Replacement", 10f, 0xFF000000.toInt(), 14f)
        assertTrue(e.removeLastPdfCover("pdf"))
        assertTrue(e.elements("pdf").isEmpty())
        assertTrue(!e.removeLastPdfCover("pdf"))
        e.undo()
        assertEquals(2, e.elements("pdf").size)
        e.redo()
        assertTrue(e.elements("pdf").isEmpty())
        e.selectPdfText("pdf", 55f, 15f, 55f, 15f, true)
        assertNotNull(e.pdfSelection)
    }

    @Test
    fun coverATappedLinePutsAPatchAndOpensATextBoxWithTheWords() = runTest {
        val e = editor()
        e.coverPdfText("pdf", Rect(0f, 0f, 0f, 0f), tap = true, x = 55f, y = 15f)
        val patch = e.marks().single()
        assertEquals(ShapeType.Rectangle.id, patch.shape)
        assertEquals(0xFFFFFFFF.toInt(), patch.fill)
        // The patch reaches over the whole first line, with the margin.
        assertTrue(patch.x <= 10f && patch.x + patch.w >= 10f + 17 * 6f)
        val draft = assertNotNull(e.textDraft)
        assertTrue(draft.isNew)
        assertEquals("Hello brave world", draft.element.text)
        // Saving the new text is a second step; undo takes it away first, then the patch.
        e.saveText(draft, "Hello kind world", 10f, 0xFF000000.toInt(), 14f)
        assertEquals(1, e.elements("pdf").count { it.type == ElementKind.Text })
        e.undo()
        assertEquals(0, e.elements("pdf").count { it.type == ElementKind.Text })
        assertEquals(1, e.marks().size)
        e.undo()
        assertEquals(0, e.marks().size)
    }

    @Test
    fun coverADraggedBoxCoversThatBoxAndFillsInTheTextInsideIt() = runTest {
        val e = editor()
        // Over "Second" (first six chars of line two).
        e.coverPdfText("pdf", Rect(8f, 28f, 48f, 42f), tap = false, x = 48f, y = 42f)
        val draft = assertNotNull(e.textDraft)
        assertEquals("Second", draft.element.text)
        val patch = e.marks().single()
        assertTrue(patch.x <= 8f && patch.y <= 28f && patch.x + patch.w >= 48f && patch.y + patch.h >= 42f)
    }

    @Test
    fun coverWithRetypeOffOnlyPutsThePatch() = runTest {
        val e = editor()
        e.tools.markup = e.tools.markup.copy(retype = false, cover = 0xFFFFF8E1.toInt())
        e.coverPdfText("pdf", Rect(8f, 28f, 48f, 42f), tap = false, x = 48f, y = 42f)
        assertNull(e.textDraft)
        assertEquals(0xFFFFF8E1.toInt(), e.marks().single().fill)
    }

    @Test
    fun coverATapAwayFromTextExplainsInsteadOfDoingNothing() = runTest {
        val e = editor()
        e.coverPdfText("pdf", Rect(0f, 0f, 0f, 0f), tap = true, x = 400f, y = 600f)
        assertEquals(0, e.marks().size)
        assertNull(e.textDraft)
        assertTrue(e.hint.orEmpty().contains("No text here"))
    }

    @Test
    fun coverTooSmallAnAreaIsRefused() = runTest {
        val e = editor()
        e.coverPdfText("pdf", Rect(100f, 100f, 101f, 101f), tap = false, x = 101f, y = 101f)
        assertEquals(0, e.marks().size)
    }

    @Test
    fun aPageThatIsNotFromThePdfSaysSo() = runTest {
        val e = editor()
        val plain = e.pages[0].id
        e.selectPdfText(plain, 20f, 20f, 20f, 20f, tap = true)
        assertTrue(e.hint.orEmpty().contains("not from the PDF"))
        e.coverPdfText(plain, Rect(0f, 0f, 50f, 50f), tap = false, x = 50f, y = 50f)
        assertEquals(0, e.elements(plain).size)
    }

    @Test
    fun aPageWithoutTextExplainsThatItMayBeAScan() = runTest {
        val e = editor()
        e.pdfText = Source(PdfPageText.Empty)
        e.pdfTexts.invalidate()
        e.pdfTexts.load(0)
        e.selectPdfText("pdf", 20f, 20f, 20f, 20f, tap = true)
        assertTrue(e.hint.orEmpty().contains("no text"))
        // Cover still works on a scan: patch and an empty text box.
        e.coverPdfText("pdf", Rect(20f, 20f, 120f, 60f), tap = false, x = 120f, y = 60f)
        assertEquals(1, e.marks().size)
        assertEquals("", e.textDraft?.element?.text)
    }

    @Test
    fun settingsSurviveEncodingAndAreSavedWithTheApp() = runTest {
        val c = PdfMarkupConfig(highlight = 0xFF123456.toInt(), highlightAlpha = 0x80, underline = 0xFF654321.toInt(), strike = 0xFF111111.toInt(), lineWidth = 2.5f, cover = 0xFFE0E0E0.toInt(), coverPad = 4f, retype = false)
        assertEquals(c, PdfMarkupConfig.decode(c.encode()))
        assertEquals(PdfMarkupConfig(), PdfMarkupConfig.decode(null))
        assertEquals(PdfMarkupConfig(), PdfMarkupConfig.decode("garbage;hl=zz;lw=NaN"))
        // A cover patch is never see-through, whatever was stored.
        assertEquals(0xFF, PdfMarkupConfig.decode("cv=00ffffff").cover ushr 24)
    }

    @Test
    fun markingAndCoveringDoNothingWithoutASelection() = runTest {
        val e = editor()
        assertFalse(e.markPdfSelection(PdfMark.Highlight))
        assertEquals(0, e.marks().size)
    }
}
