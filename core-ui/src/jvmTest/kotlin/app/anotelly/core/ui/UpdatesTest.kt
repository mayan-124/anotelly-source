package app.anotelly.core.ui

import app.anotelly.core.storage.JvmStore
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

@OptIn(ExperimentalCoroutinesApi::class)
class UpdatesTest {
    private class Fake(var newest: String?) : UpdatePlatform {
        var asked = 0; var installed = 0; var broken = false
        override suspend fun latest(): String? { asked++; if (broken) error("no internet"); return newest }
        override suspend fun download(percent: (Int) -> Unit) { percent(100) }
        override fun install() { installed++ }
    }

    @Test fun aNewVersionIsSaidOnceADayAndInstalledOnRequest() = runTest {
        var now = 1_000_000_000_000L
        val app = AppState(JvmStore.open(null) { now }, StandardTestDispatcher(testScheduler), this, { now }, pointerName = "Mouse", pointerDrawsDefault = true)
        app.settings.load(); advanceUntilIdle()
        val p = Fake("1.9.0"); val u = Updates(app, p, "1.8.0") { now }
        u.start(); advanceUntilIdle()
        assertEquals("1.9.0", u.available); assertEquals("Anotelly 1.9.0 is out.", app.message)
        u.start(); advanceUntilIdle(); assertEquals(1, p.asked, "not again the same day")
        now += 24 * 3_600_000L; u.start(); advanceUntilIdle(); assertEquals(2, p.asked)
        u.update(); advanceUntilIdle(); assertEquals(1, p.installed)
        // The same version is not an update, and trouble is only told to who asked.
        p.newest = "1.8.0"; u.check(); advanceUntilIdle(); assertNull(u.available); assertEquals("You have the newest version.", u.said)
        p.broken = true; u.check(); advanceUntilIdle(); assertEquals("Could not look. Check your internet and try again.", u.said)
        app.settings.updateUpdateCheck(false); now += 24 * 3_600_000L; val before = p.asked; u.start(); advanceUntilIdle(); assertEquals(before, p.asked, "switched off")
    }
}
