package app.anotelly.core.ui.shell

import app.anotelly.core.ink.recognition.HandwritingRecognizer
import app.anotelly.core.ink.recognition.ModelState
import app.anotelly.core.ink.recognition.RecognitionLanguage
import app.anotelly.core.ink.recognition.RecognitionRequest
import app.anotelly.core.model.ElementKind
import app.anotelly.core.ui.BeautifyRequest
import app.anotelly.core.ui.BeautifyFont
import app.anotelly.core.ui.retypeInkText
import app.anotelly.core.ui.showOriginalInk
import app.anotelly.core.ui.selectAll
import kotlin.test.assertEquals
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

internal class FakeReader : HandwritingRecognizer {
    override val languages = listOf(RecognitionLanguage("en-US", "English"))
    override val downloadable = false
    override suspend fun modelState(tag: String): ModelState = ModelState.Ready
    override suspend fun recognize(tag: String, request: RecognitionRequest) = listOf("hello", "hallo")
}

/** Segmenting runs off the test dispatcher, so wait for the review. */
private fun PanelWindow.awaitReview() {
    repeat(200) { settle(); if (text("Check each word")) return; Thread.sleep(10) }
    error("the review never appeared")
}

/** Beautify's review as a sheet (docs/features/panels-in-shell.md, E). */
class ShellBeautifyTest {
    @Test fun copyAndKeepBothPreserveTheSource() = runTest {
        val r = panelRig(recognizer = FakeReader()); r.app.reader.use = false
        showPanels(r, 1200, 900) {
            r.addInk()
            val e = r.editor
            val source = e.strokes(r.page).single()
            var copied = ""
            e.textClipboard = { copied = it }
            e.beautifyRequest = BeautifyRequest.Ink(r.page, listOf(source))
            awaitReview()
            click("Copy text")
            assertEquals("hello", copied)
            assertTrue(e.elements(r.page).isEmpty())
            click("Keep both")
            val word = e.elements(r.page).single()
            assertTrue(word.y > source.bounds().bottom)
            assertEquals(listOf(source), e.state.visibleStrokes(r.page))
            assertTrue(e.undo())
            assertEquals(listOf(source), e.strokes(r.page))
            assertTrue(e.redo())
            e.retypeInkText(r.page, word.id, "again", BeautifyFont.of(word.font))
            val edited = e.elements(r.page).single()
            assertEquals("again", edited.text)
            assertEquals(word.fontSize, edited.fontSize)
            e.selectAll(r.page)
            assertTrue(e.showOriginalInk())
            assertEquals(2, e.state.visibleStrokes(r.page).size)
        }
        coroutineContext.cancelChildren()
    }
    @Test
    fun theReviewSheetAppliesTheWordsAndThePageStaysVisible() = runTest {
        for ((width, left) in listOf(1200 to false, 600 to true)) {
            val r = panelRig(leftHanded = left, recognizer = FakeReader()); r.app.reader.use = false
            showPanels(r, width, 900) {
                r.addInk()
                r.editor.beautifyRequest = BeautifyRequest.Ink(r.page, r.editor.strokes(r.page).toList())
                awaitReview()
                assertNotNull(pane("Beautify"))
                assertSheetPlaced("Beautify", ShellLayout.of(width.toFloat(), left, 900f))
                for (n in listOf("Word 1", "Keep ink", "hallo", "Kalam Light", "Kalam", "Kalam Bold", "Caveat", "Lora", "Cancel", "Apply", "Close Beautify")) assertTrue(has(n), "has $n")
                click("hallo")
                click("Apply")
                assertNull(pane("Beautify"))
                val words = r.editor.elements(r.page).filter { it.type == ElementKind.InkText }
                assertTrue(words.single().text == "hallo", "$words")
            }
            coroutineContext.cancelChildren()
        }
    }

    @Test
    fun theReviewChipsHave48DpTargetsForAFinger() = runTest {
        val r = panelRig(pointer = "Finger", recognizer = FakeReader()); r.app.reader.use = false
        showPanels(r, 800, 1280) {
            r.addInk()
            r.editor.beautifyRequest = BeautifyRequest.Ink(r.page, r.editor.strokes(r.page).toList())
            awaitReview()
            assertTargets("Beautify", 48)
        }
        coroutineContext.cancelChildren()
    }

    @Test
    fun escCancelsAndTheReviewClosesWhenItsInkIsGone() = runTest {
        val r = panelRig(recognizer = FakeReader()); r.app.reader.use = false
        showPanels(r, 1200) {
            r.addInk()
            r.editor.beautifyRequest = BeautifyRequest.Ink(r.page, r.editor.strokes(r.page).toList())
            awaitReview()
            assertTrue(r.editor.closeTopLayer()); settle()
            assertNull(r.editor.beautifyRequest)
            assertTrue(r.editor.elements(r.page).isEmpty())
            r.editor.beautifyRequest = BeautifyRequest.Ink(r.page, r.editor.strokes(r.page).toList())
            awaitReview()
            r.editor.undo(); settle()
            assertNull(r.editor.beautifyRequest, "nothing left to read")
            r.editor.redo()
            r.editor.beautifyRequest = BeautifyRequest.Ink(r.page, r.editor.strokes(r.page).toList())
            awaitReview()
            r.editor.historyOpen = true; settle()
            assertNull(r.editor.beautifyRequest)
            assertNotNull(pane("History"))
        }
        coroutineContext.cancelChildren()
    }
}
