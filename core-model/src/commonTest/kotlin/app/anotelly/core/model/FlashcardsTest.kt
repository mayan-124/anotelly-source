package app.anotelly.core.model

import app.anotelly.core.model.format.ManifestCodec
import app.anotelly.core.model.oplog.Inverses
import app.anotelly.core.model.oplog.OpLogCodec
import app.anotelly.core.model.oplog.OpLogEntry
import app.anotelly.core.model.oplog.Operation
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class FlashcardsTest {
    private val day = Srs.DAY_MS
    private val t0 = 1_700_000_000_000L
    private val card = Flashcard("c1", CardSide("p", 0f, 0f, 100f, 40f), CardSide("p", 0f, 50f, 100f, 40f), createdAt = t0)

    @Test
    fun goodAnswersSpaceOut() {
        var c = card
        assertTrue(c.isNew && c.isDue(t0))
        c = Srs.grade(c, Grade.Good, t0)
        assertEquals(1f, c.intervalDays); assertEquals(t0 + day, c.due)
        c = Srs.grade(c, Grade.Good, c.due)
        assertEquals(3f, c.intervalDays)
        c = Srs.grade(c, Grade.Good, c.due)
        assertEquals(7.5f, c.intervalDays, 1e-4f) // 3 × 2.5
        assertEquals(3, c.reps); assertEquals(3, c.correct); assertEquals(3, c.reviews)
    }

    @Test
    fun againResetsAndCountsALapse() {
        var c = Srs.grade(Srs.grade(card, Grade.Good, t0), Grade.Good, t0 + day)
        c = Srs.grade(c, Grade.Again, t0 + 4 * day)
        assertEquals(0, c.reps); assertEquals(1, c.lapses)
        assertEquals(t0 + 4 * day + Srs.RELEARN_MS, c.due)
        assertEquals(2.3f, c.ease, 1e-4f)
        // Again on a new card is not a lapse.
        assertEquals(0, Srs.grade(card, Grade.Again, t0).lapses)
    }

    @Test
    fun easeStaysInRangeAndEasyJumpsFurther() {
        var c = card
        repeat(20) { c = Srs.grade(c, Grade.Hard, t0) }
        assertEquals(Srs.MIN_EASE, c.ease)
        assertEquals(3f, Srs.nextInterval(card, Grade.Easy))
        assertTrue(Srs.nextInterval(card, Grade.Easy) > Srs.nextInterval(card, Grade.Good))
        assertEquals("10 min", Srs.label(0f)); assertEquals("1 day", Srs.label(1f)); assertEquals("3 days", Srs.label(3f))
    }

    @Test
    fun queueAndStats() {
        val learned = Srs.grade(card.copy(id = "a"), Grade.Good, t0) // due in a day
        val overdue = card.copy(id = "b", due = t0 - day, reviews = 3, correct = 2, intervalDays = 30f, reps = 3)
        val fresh = card.copy(id = "c")
        val q = Srs.dueQueue(listOf(learned, overdue, fresh), t0)
        assertEquals(listOf("b", "c"), q.map { it.id })
        val st = DeckStats.of(listOf(learned, overdue, fresh), t0, dayStart = t0)
        assertEquals(3, st.total); assertEquals(1, st.new); assertEquals(1, st.learning); assertEquals(1, st.mature)
        assertEquals(2, st.dueNow)
        assertEquals(listOf(2, 1, 0, 0, 0, 0, 0), st.forecast)
        assertEquals(4, st.reviews)
        assertEquals(0.75f, st.retention!!, 1e-4f)
        assertNull(DeckStats.of(emptyList(), t0).retention)
    }

    @Test
    fun cardOpsInversesAndManifest() {
        val s = NotebookState(TestData.meta())
        val undoAdd = Inverses.of(s, Operation.PutCard(card))
        s.apply(Operation.PutCard(card))
        val graded = Srs.grade(card, Grade.Good, t0)
        val undoGrade = Inverses.of(s, Operation.PutCard(graded))
        s.apply(Operation.PutCard(graded))
        assertEquals(graded, s.card("c1"))
        undoGrade.forEach { s.apply(it) }
        assertEquals(card, s.card("c1"))
        undoAdd.forEach { s.apply(it) }
        assertNull(s.card("c1"))

        for (op in listOf(Operation.PutCard(graded), Operation.RemoveCard("c1"))) {
            val e = OpLogEntry("d", 1, 2, op)
            assertEquals(e, OpLogCodec.decodeFrame(OpLogCodec.encodeFrame(e)))
        }
        s.apply(Operation.PutCard(graded))
        val m = ManifestCodec.decode(ManifestCodec.encode(s.meta, s.pages, s::elements, s.cards))
        assertEquals(listOf(graded), m.cards)
    }
}
