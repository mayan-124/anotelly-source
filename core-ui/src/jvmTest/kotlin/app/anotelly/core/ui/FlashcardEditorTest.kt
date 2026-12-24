package app.anotelly.core.ui

import app.anotelly.core.model.Grade
import app.anotelly.core.model.Rect
import app.anotelly.core.model.Srs
import app.anotelly.core.model.Template
import app.anotelly.core.storage.JvmStore
import app.anotelly.core.storage.NotebookSession
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull

class FlashcardEditorTest {
    private var now = 1_700_000_000_000L
    private val clock = { now }

    @Test
    fun cardToolMakesACardFromTwoDragsAndReviewsAreSavedButNotUndone() = runTest {
        val store = JvmStore.open(null, clock)
        val id = store.createNotebook("T", template = Template.Lined)
        val session = NotebookSession(store, store.load(id), backgroundScope, StandardTestDispatcher(testScheduler), clock)
        val e = EditorState(session, backgroundScope)
        val p = e.pages[0].id

        e.onPageTool(Tool.Card, p, Rect(10f, 10f, 200f, 40f), tap = false, 0f, 0f)
        assertEquals(10f, e.cardFront!!.x)
        e.onPageTool(Tool.Card, p, Rect(10f, 60f, 200f, 120f), tap = false, 0f, 0f)
        assertNull(e.cardFront)
        val card = e.state.cards.single()
        assertEquals(60f, card.back.y)
        assertEquals(now, card.createdAt)

        e.gradeCard(card, Grade.Good)
        assertEquals(now + Srs.DAY_MS, e.state.card(card.id)!!.due)
        e.session.close()
        val reloaded = store.load(id).state
        assertEquals(e.state.cards.toList(), reloaded.cards.toList())
        assertFalse(reloaded.cards.single().isNew)
    }

    @Test
    fun aReviewIsNotAnUndoStep() = runTest {
        val store = JvmStore.open(null, clock)
        val id = store.createNotebook("T")
        val e = EditorState(NotebookSession(store, store.load(id), backgroundScope, StandardTestDispatcher(testScheduler), clock), backgroundScope)
        val p = e.pages[0].id
        val card = e.addCard(app.anotelly.core.model.CardSide(p, 0f, 0f, 50f, 50f), app.anotelly.core.model.CardSide(p, 0f, 60f, 50f, 50f))
        e.gradeCard(card, Grade.Easy)
        e.undo() // the last undo step is creating the card
        assertEquals(0, e.state.cards.size)
    }
}
