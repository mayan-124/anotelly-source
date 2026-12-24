package app.anotelly.core.ui

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class FocusTimerTest {
    private val min = 60_000L

    @Test
    fun workThenBreakStartsByItselfThenWaits() {
        val t = PomodoroTimer(FocusConfig(25, 5, 15, 4))
        t.start(0)
        assertEquals(25 * min, t.remaining(0))
        assertNull(t.tick(24 * min))
        val done = t.tick(25 * min + 300)!!
        assertEquals(FocusPhase.Work, done.phase)
        assertTrue(done.completed)
        assertEquals(25f, done.minutes)
        assertEquals(FocusPhase.ShortBreak, t.phase)
        assertTrue(t.running, "the break starts at once")
        assertEquals(5 * min, t.remaining(25 * min))
        t.tick(30 * min)
        assertEquals(FocusPhase.Work, t.phase)
        assertFalse(t.running, "the next focus session waits for the user")
    }

    @Test
    fun pauseKeepsTheRemainingTime() {
        val t = PomodoroTimer()
        t.start(0)
        t.pause(10 * min)
        assertEquals(15 * min, t.remaining(20 * min))
        t.start(20 * min)
        assertEquals(15 * min, t.remaining(20 * min))
        assertNull(t.tick(34 * min))
        assertTrue(t.tick(35 * min) != null)
    }

    @Test
    fun longBreakAfterFourAndSkipIsLoggedAsIncomplete() {
        val t = PomodoroTimer(FocusConfig(1, 1, 2, 4))
        var now = 0L
        repeat(3) {
            t.start(now); now += min; t.tick(now) // work
            now += min; t.tick(now) // short break
        }
        t.start(now); now += min; t.tick(now)
        assertEquals(FocusPhase.LongBreak, t.phase)
        val skipped = t.skip(now + 30_000)!!
        assertFalse(skipped.completed)
        assertEquals(FocusPhase.Work, t.phase)
        assertNull(PomodoroTimer().skip(0), "skipping an unstarted phase logs nothing")
    }

    @Test
    fun configLogAndTodayRoundTrip() {
        assertEquals(FocusConfig(50, 10, 20, 3), FocusConfig.decode(FocusConfig(50, 10, 20, 3).encode()))
        assertEquals(FocusConfig.Default, FocusConfig.decode("garbage"))
        val log = listOf(
            FocusSession(0, 25 * min, FocusPhase.Work, 25, true),
            FocusSession(100 * min, 110 * min, FocusPhase.Work, 25, false),
            FocusSession(25 * min, 30 * min, FocusPhase.ShortBreak, 5, true),
        )
        assertEquals(log, FocusSession.decode(FocusSession.encode(log)))
        assertEquals(FocusToday(1, 35), FocusToday.of(log, 0))
        assertEquals(FocusToday(0, 10), FocusToday.of(log, 50 * min))
        assertEquals("24:59", PomodoroTimer.format(24 * min + 58_100))
    }
}
