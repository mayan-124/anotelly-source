package app.anotelly.core.ui

import app.anotelly.core.ink.recognition.InkSegmenter
import app.anotelly.core.ink.recognition.LineReading
import app.anotelly.core.ink.recognition.WordReading
import app.anotelly.core.model.Affine
import app.anotelly.core.model.BrushIds
import app.anotelly.core.model.BrushSpec
import app.anotelly.core.model.Stroke
import app.anotelly.core.model.StrokePoints
import app.anotelly.core.model.Template
import app.anotelly.core.model.format.OutlineCodec
import app.anotelly.core.storage.JvmStore
import app.anotelly.core.storage.NoteStore
import app.anotelly.core.storage.NotebookSession
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class InkTextTest {
    private var now = 1_700_000_000_000L
    private val clock = { now++ }

    private fun TestScope.editor(): Pair<EditorState, NoteStore> {
        val store = JvmStore.open(null, clock)
        val id = store.createNotebook("T", template = Template.Blank)
        val session = NotebookSession(store, store.load(id), backgroundScope, StandardTestDispatcher(testScheduler), clock)
        return EditorState(session, backgroundScope) to store
    }

    private fun stroke(id: String, x: Float, y: Float, brush: String = "pen") = Stroke(
        id, BrushSpec(brush, 0xFF102030.toInt(), 1.5f),
        StrokePoints.Builder().apply { for (i in 0..20) add(x + i, y + if (i % 4 < 2) 0f else 10f, 0.5f, timeMs = i * 5) }.build(),
        startMs = 5000,
    )

    private fun everything() = floatArrayOf(-50f, -50f, 560f, -50f, 560f, 800f, -50f, 800f)

    /** Writes one word and converts it. */
    private fun EditorState.converted(text: String = "hello"): String {
        val p = pages[0].id
        addStroke(p, stroke("a", 100f, 100f))
        addStroke(p, stroke("b", 122f, 100f))
        val lines = InkSegmenter.segment(strokes(p)).map { l -> LineReading(l, l.words.map { WordReading(it, text, listOf(text), false) }) }
        applyInkText(p, typesetWords(lines, listOf(ReviewedWord(text, listOf(text, "hallo"))), BeautifyFont.Regular, app.anotelly.core.ink.recognition.TypesetOptions(), "en-US"))
        return p
    }

    @Test
    fun kalamGivesOutlinesAndCoverage() {
        for (f in BeautifyFont.entries) {
            assertTrue(f.metrics.xHeight in 0.15f..0.8f, "${f.label} x-height ${f.metrics.xHeight}")
            assertTrue(f.metrics.capHeight > f.metrics.xHeight)
            assertTrue(f.canDisplay("Crème 42, ñ ü"), f.label)
            assertEquals(f.family == "Kalam", f.canDisplay("हिन्दी"), "only Kalam has Hindi letters")
            assertFalse(f.canDisplay("বাংলা"))
            assertFalse(f.canDisplay("漢"))
        }
        assertTrue(BeautifyFont.Bold.metrics.shape("hello").width > 1f)
    }

    @Test
    fun applyHidesTheInkAndOneUndoBringsItBack() = runTest {
        val (e, _) = editor()
        val p = e.converted()
        val element = e.elements(p).single()
        assertEquals("hello", element.text)
        assertEquals(listOf("a", "b"), element.strokeIds)
        assertEquals(0xFF102030.toInt(), element.color)
        assertEquals(2, e.strokes(p).size) // kept
        assertEquals(0, e.state.visibleStrokes(p).size)
        val outline = OutlineCodec.decode(e.state.asset(element.outlineAsset!!)!!.bytes)!!
        assertTrue(outline.verbs.size > 20)
        assertEquals(element.w, outline.width)
        // Roughly over the ink it replaces.
        assertTrue(element.x in 90f..110f && element.y in 80f..105f, "at ${element.x},${element.y}")

        e.undo()
        assertEquals(0, e.elements(p).size)
        assertEquals(2, e.state.visibleStrokes(p).size)
        e.redo()
        assertEquals(0, e.state.visibleStrokes(p).size)
    }

    @Test
    fun showOriginalInkSelectsIt() = runTest {
        val (e, _) = editor()
        val p = e.converted()
        assertTrue(e.showOriginalInk())
        assertEquals(setOf("a", "b"), e.selection!!.strokeIds)
        assertEquals(0, e.elements(p).size)
        e.undo()
        assertEquals(1, e.elements(p).size)
    }

    @Test
    fun customTextOnlyErasesThePairTogether() = runTest {
        for (mode in EraserMode.entries) {
            val (e, _) = editor()
            val page = e.converted()
            val word = e.elements(page).single()
            fun erase(target: EraseTarget) {
                e.tools.eraserConfig = EraserConfig(mode = mode, targets = setOf(target))
                e.beginErase()
                e.eraseAlong(page, word.centerX, word.centerY, word.centerX + 1, word.centerY, 3f, mode)
                e.endErase()
            }
            erase(EraseTarget.Pen)
            assertEquals(2, e.strokes(page).size)
            erase(EraseTarget.Text)
            assertEquals(0, e.strokes(page).size)
            e.undo()
            assertEquals(word, e.elements(page).single())
            assertEquals(2, e.strokes(page).size)
            e.redo()
            assertEquals(0, e.elements(page).size)
            assertEquals(0, e.strokes(page).size)
        }
    }

    @Test
    fun theEraserRemovesThePairInEitherMode() = runTest {
        for (mode in EraserMode.entries) {
            val (e, _) = editor()
            val p = e.converted()
            val el = e.elements(p).single()
            e.beginErase()
            e.eraseAlong(p, el.centerX, el.centerY, el.centerX + 1, el.centerY, 3f, mode)
            e.endErase()
            assertEquals(0, e.elements(p).size, "$mode")
            assertEquals(0, e.strokes(p).size, "$mode")
            e.undo()
            assertEquals(1, e.elements(p).size, "$mode")
            assertEquals(2, e.strokes(p).size, "$mode")
        }
    }

    @Test
    fun lassoMovesScalesRecoloursAndDeletesThePair() = runTest {
        val (e, _) = editor()
        val p = e.converted()
        e.selectInLasso(p, everything())
        assertEquals(emptySet(), e.selection!!.strokeIds) // hidden ink is not picked on its own
        assertFalse(e.hasConvertibleInk())
        val before = e.elements(p).single()
        val inkLeft = e.strokes(p).minOf { it.points.bounds().left }

        e.transformSelection(Affine.translate(50f, 20f))
        val moved = e.elements(p).single()
        assertEquals(before.x + 50f, moved.x, 0.01f)
        assertEquals(inkLeft + 50f, e.strokes(p).minOf { it.points.bounds().left }, 0.02f)
        assertEquals(e.strokes(p).map { it.id }.toSet(), moved.strokeIds!!.toSet())
        assertEquals(5000L, e.strokes(p)[0].startMs)
        assertEquals(0, e.state.visibleStrokes(p).size)

        e.transformSelection(Affine(2f, 0f, 0f, 2f, 0f, 0f))
        assertEquals(moved.w * 2, e.elements(p).single().w, 0.1f)
        assertEquals(0, e.state.visibleStrokes(p).size)

        e.recolorSelection(0xFFFF0000.toInt())
        assertEquals(0xFFFF0000.toInt(), e.elements(p).single().color)
        assertTrue(e.strokes(p).all { it.brush.colorArgb == 0xFFFF0000.toInt() })
        assertEquals(0, e.state.visibleStrokes(p).size)

        e.deleteSelection()
        assertEquals(0, e.elements(p).size + e.strokes(p).size)
        e.undo()
        assertEquals(1, e.elements(p).size)
        assertEquals(2, e.strokes(p).size)
    }

    @Test
    fun copiesAndPageDuplicatesKeepTheirOwnInk() = runTest {
        val (e, _) = editor()
        val p = e.converted()
        e.selectInLasso(p, everything())
        e.duplicateSelection()
        assertEquals(2, e.elements(p).size)
        assertEquals(4, e.strokes(p).size)
        assertEquals(0, e.state.visibleStrokes(p).size)
        assertEquals(4, e.elements(p).flatMap { it.strokeIds!! }.toSet().size)

        val copy = e.pages[e.duplicatePage(p)].id
        assertEquals(2, e.elements(copy).size)
        assertEquals(0, e.state.visibleStrokes(copy).size)
    }

    @Test
    fun retypeKeepsBaselineAndLeftEdge() = runTest {
        val (e, _) = editor()
        val p = e.converted()
        val old = e.elements(p).single()
        e.retypeInkText(p, old.id, "hallo there", BeautifyFont.Regular)
        val new = e.elements(p).single()
        assertEquals("hallo there", new.text)
        assertEquals(old.strokeIds, new.strokeIds)
        assertEquals(old.x, new.x, 0.5f)
        assertEquals(old.y + old.layout!!.baseline, new.y + new.layout!!.baseline, 0.5f)
        assertTrue(new.w > old.w)
        e.undo()
        assertEquals(old, e.elements(p).single())
    }

    @Test
    fun highlighterIsNeverConverted() = runTest {
        val (e, _) = editor()
        val p = e.pages[0].id
        e.addStroke(p, stroke("h", 100f, 100f, BrushIds.HIGHLIGHTER))
        e.selectInLasso(p, everything())
        assertFalse(e.hasConvertibleInk())
    }

    @Test
    fun completedWordFitsAndKeepsAdjacentInkAcrossHistoryAndReload() = runTest {
        val (editor, store) = editor()
        val page = editor.pages.first().id
        val first = listOf(stroke("first", 100f, 100f), stroke("end", 122f, 100f))
        val next = stroke("next", 155f, 100f)
        (first + next).forEach { editor.addStroke(page, it) }
        val word = InkSegmenter.segment(first).single().words.single()
        val read = WordReading(word, "cat", listOf("cat", "cut"), false)
        val box = word.metrics
        for (font in BeautifyFont.entries) {
            val e = assertNotNull(fitCompletedWord(read, font, "en")).element
            assertTrue(e.x >= box.left && e.x + e.w <= box.right)
            assertTrue(e.y >= box.top && e.y + e.h <= box.bottom)
            assertEquals(box.bottom - box.top, e.h, 0.1f)
            assertEquals(read.alternates, e.alternates)
            assertEquals(first.map { it.id }, e.strokeIds)
            assertEquals(null, fitCompletedWord(read.copy(text = "extremelylongunfittableword"), font, "en"))
            assertEquals(null, fitCompletedWord(read.copy(keepInk = true), font, "en"))
            assertEquals(null, fitCompletedWord(read.copy(text = "x+2"), font, "en"))
        }
        val fitted = assertNotNull(fitCompletedWord(read, BeautifyFont.Regular, "en"))
        editor.applyInkText(page, listOf(fitted))
        val selected = editor.selection
        fun visible() = editor.state.visibleStrokes(page).map { it.id }
        assertEquals(listOf("next"), visible())
        editor.undo()
        assertEquals(listOf("first", "end", "next"), visible())
        editor.redo()
        assertEquals(listOf("next"), visible())
        editor.selection = selected
        assertTrue(editor.showOriginalInk())
        assertEquals(listOf("first", "end", "next"), visible())
        editor.undo()
        editor.session.close()
        advanceUntilIdle()
        val reopened = store.load(editor.notebookId).state
        assertEquals(listOf("next"), reopened.visibleStrokes(page).map { it.id })
        assertEquals(read.alternates, reopened.elements(page).single().alternates)
        assertEquals(3, reopened.strokes(page).size)
    }

    @Test
    fun theConvertedNotebookReopensAsVersion4() = runTest {
        val (e, store) = editor()
        val p = e.converted()
        e.session.close()
        advanceUntilIdle()
        val state = store.load(e.notebookId).state
        assertNotNull(state.elements(p).single().outlineAsset)
        assertEquals(0, state.visibleStrokes(p).size)
        assertEquals(4, app.anotelly.core.model.format.NoteFormat.versionFor(state))
    }

    @Test
    fun settingsEncodeAndClamp() {
        val c = HandwritingConfig("hi", BeautifyFont.Bold, false, 0.8f, false, 0.7f, 500, listOf("Zoomli", "a=b"))
        assertEquals(c, HandwritingConfig.decode(c.encode()))
        val wild = HandwritingConfig.decode("snapping=NaN\ngapShare=9\npauseMs=1\nfont=Comic")
        assertEquals(0.5f, wild.snapping)
        assertEquals(1.2f, wild.gapShare)
        assertEquals(150, wild.pauseMs)
        assertEquals(BeautifyFont.Regular, wild.font)
    }
}
