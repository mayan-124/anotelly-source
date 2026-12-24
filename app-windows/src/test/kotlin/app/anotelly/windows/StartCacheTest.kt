package app.anotelly.windows

import app.anotelly.windows.app.StartCache
import java.io.File
import java.nio.file.Files
import kotlin.test.*

class StartCacheTest {
    @Test fun oneTryForEachVersion() {
        val dir = Files.createTempDirectory("start").toFile()
        try {
            val f = StartCache.Files(dir); assertTrue(StartCache.wanted(f, "1.0")); f.made.writeText("1.0"); assertFalse(StartCache.wanted(f, "1.0"), "not again"); assertTrue(StartCache.wanted(f, "1.1"), "a new version makes its own")
            assertFalse(StartCache.wanted(StartCache.Files(File(dir, "missing")), "1.0"), "nowhere to write")
        } finally { dir.deleteRecursively() }
    }
    @Test fun theHiddenRunGoesThroughTheAppAndShowsNoWindow() {
        StartCache.rehearse(); assertTrue(java.awt.Window.getWindows().none { it.isShowing })
    }
}
