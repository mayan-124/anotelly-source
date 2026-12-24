package app.anotelly.core.model

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlin.math.max
import kotlin.math.roundToLong

/** A region of a page, in page units: one side of a flashcard. */
@Serializable
data class CardSide(val pageId: String, val x: Float, val y: Float, val w: Float, val h: Float) {
    val rect get() = Rect(x, y, x + w, y + h)
}

/**
 * A flashcard made from two page regions, with its spaced-repetition state. [due] is epoch ms
 * (0 = a new card, due at once); [intervalDays] is the gap after the last good answer.
 */
@Serializable
data class Flashcard(
    val id: String,
    val front: CardSide,
    val back: CardSide,
    val createdAt: Long,
    val due: Long = 0,
    val intervalDays: Float = 0f,
    val ease: Float = Srs.START_EASE,
    /** Correct answers in a row. */
    val reps: Int = 0,
    /** Times a learned card was forgotten. */
    val lapses: Int = 0,
    val reviews: Int = 0,
    /** Reviews graded Hard, Good or Easy. */
    val correct: Int = 0,
    val lastReviewed: Long = 0,
) {
    val isNew get() = reviews == 0
    fun isDue(now: Long) = due <= now

    companion object {
        private val json = Json { ignoreUnknownKeys = true; encodeDefaults = false; explicitNulls = false }
        fun encode(c: Flashcard): String = json.encodeToString(serializer(), c)
        fun decode(text: String): Flashcard = json.decodeFromString(serializer(), text)
    }
}

enum class Grade { Again, Hard, Good, Easy }

/**
 * Spaced repetition, a small SM-2 variant:
 * - Again: back to the start (seen again in 10 minutes), ease −0.2, a lapse if it had been learned.
 * - Hard: 1 day for a new card, else 1.2 × the interval; ease −0.15.
 * - Good: 1 day, then 3 days, then interval × ease.
 * - Easy: 3 days, then 4, then interval × ease × 1.3; ease +0.15.
 * Ease stays between 1.3 and 3.0.
 */
object Srs {
    const val START_EASE = 2.5f
    const val MIN_EASE = 1.3f
    const val MAX_EASE = 3.0f
    const val DAY_MS = 86_400_000L
    const val RELEARN_MS = 10 * 60_000L
    /** Interval from which a card counts as mature. */
    const val MATURE_DAYS = 21f

    fun grade(c: Flashcard, g: Grade, now: Long): Flashcard {
        val ease = when (g) {
            Grade.Again -> c.ease - 0.2f
            Grade.Hard -> c.ease - 0.15f
            Grade.Good -> c.ease
            Grade.Easy -> c.ease + 0.15f
        }.coerceIn(MIN_EASE, MAX_EASE)
        val interval = nextInterval(c, g)
        return c.copy(
            ease = ease,
            intervalDays = interval,
            reps = if (g == Grade.Again) 0 else c.reps + 1,
            lapses = c.lapses + if (g == Grade.Again && c.reps > 0) 1 else 0,
            reviews = c.reviews + 1,
            correct = c.correct + if (g == Grade.Again) 0 else 1,
            lastReviewed = now,
            due = now + if (g == Grade.Again) RELEARN_MS else (interval * DAY_MS).roundToLong(),
        )
    }

    /** Days until the card is due again after [g] (0 for Again: minutes). */
    fun nextInterval(c: Flashcard, g: Grade): Float = when (g) {
        Grade.Again -> 0f
        Grade.Hard -> if (c.reps == 0) 1f else max(1f, c.intervalDays * 1.2f)
        Grade.Good -> when (c.reps) { 0 -> 1f; 1 -> 3f; else -> max(c.intervalDays + 1f, c.intervalDays * c.ease) }
        Grade.Easy -> when (c.reps) { 0 -> 3f; 1 -> 4f; else -> max(c.intervalDays + 1f, c.intervalDays * c.ease * 1.3f) }
    }

    /** "10 min", "1 day", "3 days", "2 mo" — for the grade buttons. */
    fun label(days: Float): String = when {
        days <= 0f -> "10 min"
        days < 1.5f -> "1 day"
        days < 30f -> "${days.toInt()} days"
        days < 365f -> "${(days / 30f).toInt()} mo"
        else -> "${kotlin.math.round(days / 36.5f) / 10f} yr"
    }

    /** Due cards, the longest overdue first, new cards last. */
    fun dueQueue(cards: Collection<Flashcard>, now: Long): List<Flashcard> =
        cards.filter { it.isDue(now) }.sortedWith(compareBy<Flashcard> { it.isNew }.thenBy { it.due })
}

/** Deck numbers for the stats panel. */
data class DeckStats(
    val total: Int,
    val new: Int,
    val learning: Int,
    val mature: Int,
    val dueNow: Int,
    /** Cards due on each of the next 7 days, today first (today includes overdue). */
    val forecast: List<Int>,
    val reviews: Int,
    /** Share of reviews answered correctly, 0..1, or null before any review. */
    val retention: Float?,
    val lapses: Int,
) {
    companion object {
        fun of(cards: Collection<Flashcard>, now: Long, dayStart: Long = now - now % Srs.DAY_MS): DeckStats {
            val reviews = cards.sumOf { it.reviews }
            val correct = cards.sumOf { it.correct }
            val forecast = (0 until 7).map { d ->
                val end = dayStart + (d + 1) * Srs.DAY_MS
                val start = dayStart + d * Srs.DAY_MS
                cards.count { if (d == 0) it.due < end else it.due in start until end }
            }
            return DeckStats(
                total = cards.size,
                new = cards.count { it.isNew },
                learning = cards.count { !it.isNew && it.intervalDays < Srs.MATURE_DAYS },
                mature = cards.count { it.intervalDays >= Srs.MATURE_DAYS },
                dueNow = cards.count { it.isDue(now) },
                forecast = forecast,
                reviews = reviews,
                retention = if (reviews == 0) null else correct.toFloat() / reviews,
                lapses = cards.sumOf { it.lapses },
            )
        }
    }
}
