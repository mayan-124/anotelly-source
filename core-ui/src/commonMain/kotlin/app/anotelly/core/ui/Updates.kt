package app.anotelly.core.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** How this device finds, fetches and installs a new version (docs/features/updates.md). */
interface UpdatePlatform {
    /** The newest published version with a file for this device, or null. Throws when it cannot be asked. */
    suspend fun latest(): String?
    /** Fetches the file of the version [latest] last named. */
    suspend fun download(percent: (Int) -> Unit)
    /** Hands the fetched file to the system's installer. */
    fun install()
}

/** Whether [candidate] is a later version than [current]: numbers between dots, compared one by one. */
fun newerVersion(candidate: String, current: String): Boolean {
    val a = candidate.split('.').map { it.toIntOrNull() ?: 0 }; val b = current.split('.').map { it.toIntOrNull() ?: 0 }
    for (i in 0 until maxOf(a.size, b.size)) { val d = a.getOrElse(i) { 0 }.compareTo(b.getOrElse(i) { 0 }); if (d != 0) return d > 0 }
    return false
}

/** The update check: what is known, and what is being done about it. */
class Updates(private val app: AppState, private val platform: UpdatePlatform, private val current: String, private val clock: () -> Long) {
    /** A newer version that is out. */
    var available by mutableStateOf<String?>(null); private set
    /** Downloading: how far. */
    var percent by mutableStateOf<Int?>(null); private set
    /** What the last check or download the user asked for came to. */
    var said by mutableStateOf<String?>(null); private set
    private var asking = false

    /** On opening: once a day, unless switched off; says nothing unless there is something new. */
    fun start() {
        if (!app.settings.updateCheck) return
        val since = clock() - app.settings.updateCheckedAt
        if (since in 0 until DAY) return
        check(asked = false)
    }

    fun check(asked: Boolean = true) {
        if (asking || percent != null) return
        asking = true; if (asked) said = "Looking…"
        app.appScope.launch {
            try {
                val v = platform.latest()
                app.settings.updateChecked(clock())
                available = v?.takeIf { newerVersion(it, current) }
                available?.let { app.offer("Anotelly $it is out.", "Update") { update() } }
                if (asked) said = if (available == null) "You have the newest version." else null
            } catch (e: CancellationException) { throw e } catch (_: Exception) { if (asked) said = "Could not look. Check your internet and try again." }
            asking = false
        }
    }

    fun update() {
        if (available == null || percent != null) return
        percent = 0; said = null; app.message = "Downloading the new version…"
        app.appScope.launch {
            try {
                platform.download { percent = it }
                percent = null
                platform.install()
            } catch (e: CancellationException) { throw e } catch (_: Exception) {
                percent = null; said = "The update did not work. Try again, or use the download page."; app.message = said
            }
        }
    }

    private companion object { const val DAY = 20 * 60 * 60 * 1000L }
}
