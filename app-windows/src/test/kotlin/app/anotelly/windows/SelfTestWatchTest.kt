package app.anotelly.windows

import app.anotelly.windows.app.SelfTestWatch
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SelfTestWatchTest {
    @Test
    fun `only input from a real device counts as interference`() {
        assertTrue(SelfTestWatch.isReal(0, SelfTestWatch.MOUSE_INJECTED, 0L))
        assertTrue(SelfTestWatch.isReal(0, SelfTestWatch.KEY_INJECTED, 0L))
        // java.awt.Robot input carries the injected flag.
        assertFalse(SelfTestWatch.isReal(0x1, SelfTestWatch.MOUSE_INJECTED, 0L))
        assertFalse(SelfTestWatch.isReal(0x10, SelfTestWatch.KEY_INJECTED, 0L))
        // Mouse messages Windows makes from the (synthetic) pen.
        assertFalse(SelfTestWatch.isReal(0, SelfTestWatch.MOUSE_INJECTED, 0xFF515701L))
    }
}
