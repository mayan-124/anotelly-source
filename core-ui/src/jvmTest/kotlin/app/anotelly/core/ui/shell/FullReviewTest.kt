package app.anotelly.core.ui.shell

import app.anotelly.core.ui.*
import app.anotelly.core.model.*
import app.anotelly.core.model.oplog.Operation
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.test.runTest
import kotlin.test.*

/** The flashcard review in the whole window, and the deck's order and filters (docs/features/study-flow.md). */
class FullReviewTest {
    private fun card(id: String, page: String, y: Float, due: Long = 0, reviews: Int = 1, lapses: Int = 0) = Flashcard(id, CardSide(page, 20f, y, 200f, 40f), CardSide(page, 20f, y + 50, 200f, 40f), createdAt = 1, due = due, reviews = reviews, lapses = lapses)

    @Test fun theReviewFillsTheWindowMovesToThePanelAndBackAndKeepsItsPlace() = runTest {
        for ((w, h) in listOf(1360 to 900, 420 to 860)) {
            val r = panelRig(); val p = r.editor.pages[0].id; r.editor.perform((0..2).map { Operation.PutCard(card("c$it", p, 20f + it * 120)) }); r.editor.cardsOpen = true
            showPanels(r, w, h) {
                click("Review 3 due"); settle(); val b = paneBounds("Review"); assertTrue(b.width >= w - 1 && b.height >= h - 1, "$w: $b"); assertTrue(text("Card 1 of 3"))
                assertTrue(r.app.shell.reviewKey(ReviewKey.Show)); settle(); assertTrue(r.app.shell.reviewKey(ReviewKey.Good)); settle(); assertTrue(text("Card 2 of 3"))
                click("Review in the panel"); settle(); assertNull(pane("Review")); assertTrue(text("Card 2 of 3"), "the same review goes on"); assertFalse(r.app.settings.reviewFull)
                click("Review in the full window"); settle(); assertNotNull(pane("Review")); click("Show answer"); settle(); click("Undo answer"); settle(); assertTrue(text("Card 1 of 3"))
                click("Close the review"); settle(); assertNull(pane("Review")); assertNull(r.app.shell.review)
            }
        }
        coroutineContext.cancelChildren()
    }

    @Test fun tapeIsFilteredByPlaceStateAndColour() = runTest {
        val r = panelRig(); val e = r.editor; val (p, q) = e.pages.map { it.id }
        e.perform((0..5).map { Operation.PutElement(if (it < 4) p else q, PageElement("t$it", ElementKind.Tape.id, 20f, 20f + it * 30, 80f, 20f, color = TAPE_COLORS[it % 2])) }); e.recallOpen = true; e.setTapeLifted("t1", true)
        val rows = e.allTapes(); fun ids(s: TapeShow, c: Int? = null) = tapes(rows, s, c, p).map { it.tape.id }
        assertEquals(listOf("t0", "t1", "t2", "t3"), ids(TapeShow.Here)); assertEquals(listOf("t1"), ids(TapeShow.Lifted)); assertEquals(listOf("t0", "t2", "t4"), ids(TapeShow.Covered, TAPE_COLORS[0]))
        showPanels(r, 1200, 900) { click("This page"); click("Lift these 4"); assertEquals(setOf("t0", "t1", "t2", "t3"), e.revealed); click("Covered"); click("All"); assertTrue(has("Delete tape 6")) }
        coroutineContext.cancelChildren()
    }

    @Test fun theDeckIsSortedAndFiltered() {
        val now = 1000L; val l = listOf(card("late", "b", 5f, due = 9000), card("hard", "a", 90f, due = 500, lapses = 4), card("new", "a", 10f, reviews = 0), card("gone", "x", 1f, due = 2000, lapses = 2))
        fun ids(d: Deck, s: DeckSort) = deck(l, d, s, "a", now) { listOf("a", "b").indexOf(it) }.map { it.id }
        assertEquals(listOf("new", "hard", "late", "gone"), ids(Deck.All, DeckSort.Page)); assertEquals("hard", ids(Deck.All, DeckSort.Hardest).first()); assertEquals(listOf("hard", "gone"), ids(Deck.Hard, DeckSort.Page)); assertEquals(listOf("new", "hard"), ids(Deck.Here, DeckSort.Page)); assertEquals(listOf("new"), ids(Deck.New, DeckSort.Due)); assertTrue("late" !in ids(Deck.Due, DeckSort.Due))
    }
}
