package app.anotelly.windows

import app.anotelly.core.storage.ReleaseFeed
import app.anotelly.core.ui.newerVersion
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ReleaseFeedTest {
    private val feed = ReleaseFeed("owner/app")

    @Test fun aReleaseGivesItsVersionAndOnlyItsOwnFiles() {
        val (version, urls) = feed.read(
            """{"tag_name": "v1.8.0", "assets": [{"browser_download_url": "https://github.com/owner/app/releases/download/v1.8.0/Anotelly-windows.exe"},
               {"browser_download_url":"https://elsewhere.example/releases/download/v1.8.0/Anotelly-android.apk"}]}""",
        )!!
        assertEquals("1.8.0", version); assertEquals(setOf("Anotelly-windows.exe"), urls.keys)
        assertNull(feed.read("""{"message": "Not Found"}"""))
    }

    @Test fun theSumIsThatOfTheNamedFile() {
        val a = "a".repeat(64); val b = "B".repeat(64)
        val text = "$a  Anotelly-android.apk\r\n$b  Anotelly-windows.exe\r\n"
        assertEquals(b.lowercase(), feed.sumOf(text, "Anotelly-windows.exe")); assertNull(feed.sumOf(text, "other"))
    }

    @Test fun versionsAreComparedNumberByNumber() {
        assertTrue(newerVersion("1.8.0", "1.7.9")); assertTrue(newerVersion("1.10", "1.9.5")); assertTrue(newerVersion("2", "1.9"))
        assertFalse(newerVersion("1.8", "1.8.0")); assertFalse(newerVersion("1.7.1", "1.8.0"))
    }
}
