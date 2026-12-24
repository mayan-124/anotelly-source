package app.anotelly.core.ui

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class FailedRendersTest {
    @Test
    fun aFailedPageAtAWidthIsNotAskedForAgain() {
        val f = FailedRenders()
        assertFalse(f.hasFailed(3, 768))
        f.record(3, 768)
        assertTrue(f.hasFailed(3, 768))
        assertFalse(f.hasFailed(3, 1152), "another width may still work (it needs less or more memory)")
        assertFalse(f.hasFailed(4, 768), "another page is unaffected")
    }

    @Test
    fun theMemoryIsBounded() {
        val f = FailedRenders(limit = 10)
        for (i in 0 until 1000) f.record(i, 256)
        var remembered = 0
        for (i in 0 until 1000) if (f.hasFailed(i, 256)) remembered++
        assertTrue(remembered in 1..10, "remembered $remembered")
        assertTrue(f.hasFailed(999, 256), "the newest failure is kept")
    }

    @Test
    fun clearForgetsEverything() {
        val f = FailedRenders()
        f.record(0, 256)
        f.clear()
        assertFalse(f.hasFailed(0, 256))
    }
}
