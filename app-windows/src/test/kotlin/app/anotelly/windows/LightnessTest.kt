package app.anotelly.windows

import app.anotelly.windows.app.Lightness
import com.sun.jna.Function
import com.sun.jna.Memory
import com.sun.jna.platform.win32.Kernel32
import java.nio.file.Files
import kotlin.test.*

class LightnessTest {
    @Test fun theDrawingChoiceIsKeptAndUsedAtTheNextStart() {
        val home = Files.createTempDirectory("light").toFile(); val was = System.getProperty(Lightness.RENDER)
        try {
            System.clearProperty(Lightness.RENDER); Lightness.applyDrawing(home); assertNull(System.getProperty(Lightness.RENDER), "the graphics card is the normal way")
            Lightness.drawing(home).set(true); assertTrue(Lightness.drawing(home).on()); Lightness.applyDrawing(home); assertEquals("SOFTWARE_FAST", System.getProperty(Lightness.RENDER))
            Lightness.drawing(home).set(false); assertFalse(Lightness.drawing(home).on())
        } finally { if (was == null) System.clearProperty(Lightness.RENDER) else System.setProperty(Lightness.RENDER, was); home.deleteRecursively() }
    }
    @Test fun memoryIsHandedBackAndTheAppGoesOn() {
        // PROCESS_MEMORY_COUNTERS: the memory in use stands at byte 16.
        fun inUse(): Long { val m = Memory(72); m.setInt(0, 72); assertTrue(Function.getFunction("kernel32", "K32GetProcessMemoryInfo").invokeInt(arrayOf(Kernel32.INSTANCE.GetCurrentProcess(), m, 72)) != 0); return m.getLong(16) }
        val before = inUse(); assertTrue(Lightness.handBack()); val after = inUse(); println("PERF handed back: ${before shr 20} to ${after shr 20} MB")
        assertTrue(after < before / 2, "$before to $after"); assertEquals(4950, (0..99).sum())
    }
}
