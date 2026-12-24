package app.anotelly.core.ui

import kotlin.test.Test
import kotlin.test.assertEquals

class WhenReadyTest {
    @Test
    fun workQueuedBeforeTheValueExistsRunsInOrderOnceItDoes() {
        val w = WhenReady<String>()
        val log = ArrayList<String>()
        w.perform { log += "a:$it" }
        w.perform { log += "b:$it" }
        assertEquals(emptyList(), log)
        w.set("app")
        assertEquals(listOf("a:app", "b:app"), log)
    }

    @Test
    fun workAfterTheValueExistsRunsAtOnce() {
        val w = WhenReady<Int>()
        w.set(7)
        var got = 0
        w.perform { got = it }
        assertEquals(7, got)
    }

    @Test
    fun queuedWorkRunsOnlyOnce() {
        val w = WhenReady<Int>()
        var n = 0
        w.perform { n++ }
        w.set(1)
        w.set(2)
        assertEquals(1, n)
    }

    @Test
    fun workQueuedByQueuedWorkStillRuns() {
        val w = WhenReady<Int>()
        val log = ArrayList<Int>()
        w.perform { v -> log += v; w.perform { log += it + 1 } }
        w.set(1)
        assertEquals(listOf(1, 2), log)
    }
}
