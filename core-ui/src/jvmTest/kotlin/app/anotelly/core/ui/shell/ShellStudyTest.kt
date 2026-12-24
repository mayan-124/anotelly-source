package app.anotelly.core.ui.shell

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import app.anotelly.core.model.BrushSpec
import app.anotelly.core.model.CardSide
import app.anotelly.core.model.ElementKind
import app.anotelly.core.model.PageElement
import app.anotelly.core.model.PageInfo
import app.anotelly.core.model.ShapeType
import app.anotelly.core.model.Stroke
import app.anotelly.core.model.StrokePoints
import app.anotelly.core.model.Template
import app.anotelly.core.model.oplog.Operation
import app.anotelly.core.ui.deleteCard
import app.anotelly.core.ui.PdfSelection
import app.anotelly.core.ui.Tool
import app.anotelly.core.ui.addCard
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

private fun PanelRig.addTape(id: String) {
    editor.perform(listOf(Operation.PutElement(page, PageElement(id, ElementKind.Tape.id, 100f, 100f, 200f, 30f, color = -256))))
}

/** The Study sheet (docs/features/panels-in-shell.md, D). */
class ShellStudyTest {
    @Test fun studyNavigationClearsRevealsWithoutEditing() = runTest {
        val r = panelRig()
        val e = r.editor
        val pages = e.pages.toList()
        assertFalse(e.changeStudyPage(1))
        e.pageStudy = true
        assertFalse(e.changeStudyPage(-1))
        assertFalse(e.changeStudyPage(pages.size))
        e.revealed = setOf("temporary")
        assertTrue(e.changeStudyPage(1))
        assertTrue(e.revealed.isEmpty())
        assertEquals(pages, e.pages.toList())
        coroutineContext.cancelChildren()
    }

    @Test fun deskStudyReusesThePageAndDueQueue() = runTest {
        val r = panelRig()
        showPanels(r, 1200, sizesViewport = true) {
            r.addTape("hidden")
            val e = r.editor
            for (page in e.pages.take(2)) e.addCard(CardSide(page.id, 0f, 0f, 100f, 50f), CardSide(page.id, 0f, 60f, 100f, 50f))
            e.cardsOpen = true
            frames()
            click("Study this page")
            click("Reveal all")
            assertEquals(setOf("hidden"), e.revealed)
            click("Hide all")
            assertTrue(e.revealed.isEmpty())
            click("Review cards")
            assertTrue(text("Card 1 of 1"))
            click("End study")
            assertFalse(e.pageStudy)
            assertEquals(2, e.state.cards.size)
            assertEquals(1, e.elements(r.page).size)
        }
        coroutineContext.cancelChildren()
    }
    @Test
    fun recallListsTapeAndShowsHidesDeletesAndRemovesAll() = runTest {
        val r = panelRig()
        showPanels(r, 1200) {
            r.addTape("a"); r.addTape("b")
            r.editor.recallOpen = true; frames()
            assertNotNull(pane("Study"))
            assertSheetPlaced("Study", ShellLayout.of(1200f, false, 800f))
            assertEquals(0, r.editor.overlaysOpen)
            for (n in listOf("Recall", "Cards", "Timer", "Recall mode", "Cover all on page", "Reveal all on page", "Show tape 1", "Delete tape 2", "Close Study")) assertTrue(has(n), "has $n")
            click("Recall mode")
            assertTrue(r.editor.recallMode)
            click("Show tape 1")
            assertEquals(setOf("a"), r.editor.revealed)
            click("Hide tape 1")
            assertTrue(r.editor.revealed.isEmpty())
            click("Delete tape 2")
            assertEquals(1, r.editor.elements(r.page).size)
            click("Remove all on this page")
            assertNotNull(pane("Confirm"))
            assertTrue(r.editor.closeTopLayer()); frames()
            assertNull(pane("Confirm"), "Esc answers no")
            click("Remove all on this page"); click("Remove")
            assertTrue(r.editor.elements(r.page).isEmpty())
            r.editor.undo(); frames()
            assertEquals(1, r.editor.elements(r.page).size)
            assertTrue(r.editor.closeTopLayer()); frames()
            assertFalse(r.editor.recallOpen)
        }
        coroutineContext.cancelChildren()
    }

    @Test
    fun theTabsSwitchAndOpeningAnotherSheetClosesStudy() = runTest {
        val r = panelRig()
        showPanels(r, 1200) {
            r.editor.recallOpen = true; frames()
            click("Cards")
            assertTrue(r.editor.cardsOpen && !r.editor.recallOpen)
            click("Timer")
            assertTrue(r.shell.timerOpen && !r.editor.cardsOpen)
            assertTrue(has("Start Focus mode"))
            r.editor.cardsOpen = true; settle()
            assertFalse(r.shell.timerOpen, "a shortcut or search switches the tab")
            r.editor.historyOpen = true; settle()
            assertNull(pane("Study"))
            assertFalse(r.editor.cardsOpen)
            r.shell.timerOpen = true; settle()
            assertNotNull(pane("Study"))
            assertFalse(r.editor.historyOpen)
            click("Start Focus mode")
            assertTrue(r.app.focus.quiet)
            assertNull(pane("Study"))
        }
        coroutineContext.cancelChildren()
    }

    @Test
    fun cardsAreReviewedInTheSheetAndEscEndsTheReviewFirst() = runTest {
        val r = panelRig()
        showPanels(r, 1200) {
            r.editor.addCard(CardSide(r.page, 0f, 0f, 100f, 50f), CardSide(r.page, 0f, 60f, 100f, 50f))
            r.editor.cardsOpen = true; frames()
            assertTrue(has("Show card 1 on the page"))
            click("Review 1 due")
            click("Show answer")
            assertTrue(text("Card 1 of 1"))
            assertTrue(r.editor.closeTopLayer()); frames()
            assertTrue(r.editor.cardsOpen, "Esc ends the review only")
            assertTrue(has("Practise all"))
            click("Delete card 1")
            assertTrue(r.editor.state.cards.isEmpty())
        }
        coroutineContext.cancelChildren()
    }

    @Test
    fun narrowStudyRevealKeepsRatingsVisibleButRequiresDeliberateKeyboardSelection() = runTest {
        val r = panelRig()
        val e = r.editor
        showPanels(r, 320, 480) {
            e.addCard(CardSide(r.page, 0f, 0f, 100f, 50f), CardSide(r.page, 0f, 60f, 100f, 50f))
            e.addCard(CardSide(r.page, 0f, 120f, 100f, 50f), CardSide(r.page, 0f, 180f, 100f, 50f))
            e.cardsOpen = true
            settle()
            click("Review 2 due")
            settle()
            fun requestRevealFocus() {
                val reveal = named("Show answer").last()
                assertTrue(reveal.config[SemanticsActions.RequestFocus].action!!.invoke())
                settle()
                assertTrue(named("Show answer").last().config.getOrNull(SemanticsProperties.Focused) == true)
            }
            fun key(key: Key) {
                sendKey(key, KeyEventType.KeyDown)
                sendKey(key, KeyEventType.KeyUp)
                settle()
            }
            requestRevealFocus()
            sendKey(Key.Enter, KeyEventType.KeyDown)
            sendKey(Key.Enter, KeyEventType.KeyDown) // repeat before release
            sendKey(Key.Enter, KeyEventType.KeyUp)
            settle()

            fun firstRating() = nodes().firstOrNull {
                name(it).startsWith("Again ") && it.config.contains(SemanticsActions.OnClick)
            }
            // Give the measured bring-into-view operation bounded, deterministic 60 Hz frames.
            var framesLeft = 48
            while (framesLeft-- > 0 && (pane("Rating controls")?.config?.getOrNull(SemanticsProperties.Focused) != true ||
                       (firstRating()?.boundsInRoot?.height ?: 0f) < 46f)) {
                testScheduler.runCurrent()
                frames(1)
            }
            val anchor = assertNotNull(pane("Rating controls"))
            assertTrue(anchor.config.getOrNull(SemanticsProperties.Focused) == true, "Reveal focuses the inert rating group")
            val firstGrade = assertNotNull(firstRating())
            assertTrue(firstGrade.boundsInRoot.height >= 46f && firstGrade.boundsInRoot.bottom <= paneBounds("Study").bottom,
                "A rating is visible at compact height: ${firstGrade.boundsInRoot}")
            sendKey(Key.Enter, KeyEventType.KeyDown)
            sendKey(Key.Enter, KeyEventType.KeyDown)
            sendKey(Key.Enter, KeyEventType.KeyUp)
            settle()
            assertEquals(0, e.state.cards.sumOf { it.reviews }, "Held Enter at the anchor must not rate")

            key(Key.Tab)
            assertTrue(nodes().any { name(it).startsWith("Again ") && it.config.getOrNull(SemanticsProperties.Focused) == true },
                "A deliberate Tab reaches the first rating")
            sendKey(Key.Enter, KeyEventType.KeyDown)
            sendKey(Key.Enter, KeyEventType.KeyDown)
            sendKey(Key.Enter, KeyEventType.KeyUp)
            settle()
            assertEquals(1, e.state.cards.sumOf { it.reviews })
            assertTrue(text("Card 2 of 3"), "the card answered Again comes back at the end")
            assertTrue(has("Show answer"), "Held Enter must not reveal the next card")
            requestRevealFocus()
            // The offscreen shell does not mount the native Windows Escape adapter. Windows
            // delegates to this exact shared Back route after the focused control declines Esc.
            assertTrue(r.app.back())
            settle()
            assertTrue(r.app.editor === e && e.cardsOpen && has("Practise all"),
                "Back returns to the deck without closing the Study sheet or original editor")
        }
        coroutineContext.cancelChildren()
    }

    /** Three cards; keys drive the whole review, as on Windows. */
    @Test
    fun againReturnsAnswersCanBeTakenBackAndTheEndOffersTheNextNotebook() = runTest {
        val r = panelRig()
        val e = r.editor
        val other = r.store.createNotebook("Biology")
        val p = r.store.load(other).state.pages[0].id
        r.store.append(other, listOf(Operation.PutCard(app.anotelly.core.model.Flashcard("b1", CardSide(p, 0f, 0f, 9f, 9f), CardSide(p, 0f, 9f, 9f, 9f), createdAt = 1))))
        showPanels(r, 1200, virtualTime = true) {
            repeat(3) { k -> e.addCard(CardSide(r.page, 0f, k * 120f, 100f, 50f), CardSide(r.page, 0f, k * 120f + 60f, 100f, 50f)) }
            val order = app.anotelly.core.model.Srs.dueQueue(e.state.cards, 1L).map { it.id }
            assertFalse(r.shell.reviewKey(ReviewKey.Show), "no review yet: the key goes on")
            e.cardsOpen = true; settle()
            click("Review 3 due"); settle()
            fun key(k: ReviewKey): Boolean = r.shell.reviewKey(k).also { settle() }
            assertFalse(key(ReviewKey.Good), "no grade before the answer shows")
            assertTrue(key(ReviewKey.Show)); assertTrue(key(ReviewKey.Again))
            assertTrue(text("Card 2 of 4"))
            assertEquals(1, e.state.card(order[0])!!.reviews)
            assertTrue(key(ReviewKey.TakeBack))
            assertTrue(text("Card 1 of 3"), "the answer and the return are both taken back")
            assertEquals(0, e.state.card(order[0])!!.reviews)
            assertTrue(e.state.card(order[0])!!.isNew)
            assertFalse(key(ReviewKey.TakeBack), "nothing more to take back")
            assertTrue(key(ReviewKey.Again)) // its answer is still showing
            repeat(2) { assertTrue(key(ReviewKey.Show)); assertTrue(key(ReviewKey.Good)) }
            assertTrue(text("Card 4 of 4"))
            e.deleteCard(order[0]); settle()
            assertTrue(text("Done"), "a card deleted meanwhile is passed over")
            assertTrue(text("You reviewed 3 cards with 3 answers: 66% right."))
            // Four answers were given; one was taken back. The day still counts.
            assertEquals(4, r.app.activity.log.on(r.app.activity.today).reviews)
            assertEquals(4, e.undoCount, "answers are not undo steps: only the three new cards and the deleted one are")
            click("Next: Biology · 1 due"); settle()
            assertEquals(other, r.app.editor!!.notebookId)
        }
        coroutineContext.cancelChildren()
    }

    @Test
    fun revealedCardKeepsFrontLayerAndPdfWithoutEditorOverlays() = revealedCard(full = false)

    @Test
    fun revealedCardLooksTheSameInTheFullWindow() = revealedCard(full = true)

    private fun revealedCard(full: Boolean) = runTest {
        val r = panelRig()
        r.app.settings.updateReviewFull(full)
        val e = r.editor
        val pdfId = "synthetic-card-pdf"
        val backdrop = 0xFF6F7D93.toInt()
        val diagram = 0xFFD02A72.toInt()
        val image = org.jetbrains.skia.Surface.makeRasterN32Premul(8, 8).use { surface ->
            surface.canvas.clear(backdrop)
            surface.makeImageSnapshot().toComposeImageBitmap()
        }
        val line = StrokePoints.Builder().apply { for (i in 0..105) add(110f + i, 202f, 0.7f, timeMs = i) }.build()
        showPanels(r, 1200) {
            e.perform(listOf(
                Operation.AddPage(PageInfo(pdfId, Template.Blank, 300f, 300f, pdfPageIndex = 0), e.pages.size),
                Operation.AddStroke(pdfId, Stroke("card-ink", BrushSpec("ballpoint", 0xFF07D9EE.toInt(), 6f), line)),
                Operation.PutElement(pdfId, PageElement("card-diagram", ElementKind.Shape.id, 170f, 190f, 80f, 24f,
                    color = diagram, shape = ShapeType.Rectangle.id, fill = diagram, strokeW = 2f, over = true)),
                Operation.PutElement(pdfId, PageElement("card-tape", ElementKind.Tape.id, 130f, 219f, 28f, 12f, color = 0xFFFFB022.toInt())),
                Operation.PutElement(pdfId, PageElement("card-mask", ElementKind.Mask.id, 160f, 218f, 20f, 13f)),
            ))
            e.addCard(CardSide(r.page, 0f, 0f, 100f, 55f), CardSide(pdfId, 100f, 160f, 120f, 80f))
            e.pdfThumbnail = { index, _ -> image.takeIf { index == 0 } }
            e.cardsOpen = true
            frames()
            click("Review 1 due")
            assertTrue(text("Card 1 of 1"))
            val pane = paneBounds(if (full) "Review" else "Study")
            fun bounds(bmp: org.jetbrains.skia.Bitmap, color: Int): Rect? {
                var left = bmp.width
                var right = -1
                var top = bmp.height
                var bottom = -1
                for (y in pane.top.toInt() until pane.bottom.toInt()) for (x in pane.left.toInt() until pane.right.toInt()) {
                    if (bmp.getColor(x, y) != color) continue
                    left = minOf(left, x); top = minOf(top, y)
                    right = maxOf(right, x); bottom = maxOf(bottom, y)
                }
                return if (right < 0) null else Rect(left.toFloat(), top.toFloat(), right + 1f, bottom + 1f)
            }
            snapshot().use { render ->
                org.jetbrains.skia.Bitmap.makeFromImage(render).use { bmp ->
                    assertNull(bounds(bmp, backdrop), "PDF answer is not rendered before reveal")
                    assertNull(bounds(bmp, diagram), "the answer diagram must not leak into the question")
                }
            }

            e.tools.tool = Tool.PdfText
            e.pdfSelection = PdfSelection(pdfId, 0, 0, 1, listOf(app.anotelly.core.model.Rect(180f, 169f, 200f, 183f)), "Synthetic selected text")
            e.recallMode = true
            frames()
            click("Show answer"); settle()
            snapshot().use { render ->
                org.jetbrains.skia.Bitmap.makeFromImage(render).use { bmp ->
                    val pdf = assertNotNull(bounds(bmp, backdrop), "answer PDF still renders beneath the notebook")
                    assertTrue(pdf.width > 100f && pdf.height > 60f, "PDF crop is visible: $pdf")
                    val painted = assertNotNull(bounds(bmp, diagram), "the shape in front of ink appears after reveal")
                    val scale = pdf.width / 120f
                    fun pixel(x: Float, y: Float) =
                        bmp.getColor((pdf.left + (x - 100f) * scale).toInt(), (pdf.top + (y - 160f) * scale).toInt())
                    assertEquals(diagram, pixel(190f, 202f), "front layer is above the crossing ink")
                    val exposedInk = pixel(135f, 202f)
                    assertTrue(((exposedInk shr 16) and 255) < 100 && ((exposedInk shr 8) and 255) > 160,
                        "ink is still visible where the diagram does not cover it")
                    assertTrue(painted.right <= pdf.right && pdf.right - painted.right <= 1.5f, "the diagram stops at the crop edge")
                    assertEquals(backdrop, pixel(190f, 175f), "the live PDF selection is not part of the card")
                    assertEquals(backdrop, pixel(145f, 225f), "Recall tape is not part of the card")
                    assertEquals(backdrop, pixel(170f, 224f), "Recall masks are not part of the card")
                }
            }
        }
        coroutineContext.cancelChildren()
    }

    @Test
    fun theCardToolShowsItsStepAndStudyFitsANarrowFingerWindow() = runTest {
        val r = panelRig(pointer = "Finger", leftHanded = true)
        showPanels(r, 600, 900) {
            r.addTape("a")
            r.editor.tools.tool = Tool.Card
            r.editor.cardFront = CardSide(r.page, 0f, 0f, 100f, 50f)
            r.editor.cardsOpen = true; frames()
            assertTrue(text("Now drag around the answer"))
            click("Cancel new card")
            assertNull(r.editor.cardFront)
            assertSheetPlaced("Study", ShellLayout.of(600f, true, 900f))
            click("Recall")
            assertTargets("Study", 44)
            click("Timer")
            assertTargets("Study", 44)
        }
        coroutineContext.cancelChildren()
    }
}
