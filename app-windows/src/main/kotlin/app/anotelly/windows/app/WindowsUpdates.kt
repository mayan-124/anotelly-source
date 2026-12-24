package app.anotelly.windows.app

import app.anotelly.core.storage.ReleaseFeed
import app.anotelly.core.storage.ReleaseFile
import app.anotelly.core.ui.UpdatePlatform
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/** Updates for the installed Windows app (docs/features/updates.md). [app] is the running Anotelly.exe; [quit] closes it, saving first. */
class WindowsUpdates(private val app: String, private val quit: () -> Unit) : UpdatePlatform {
    private val feed = ReleaseFeed()
    private var found: ReleaseFile? = null
    private val folder = File(System.getProperty("java.io.tmpdir"), "anotelly-update")

    override suspend fun latest(): String? = withContext(Dispatchers.IO) { feed.latest("Anotelly-windows.exe").also { found = it }?.version }

    override suspend fun download(percent: (Int) -> Unit) = withContext(Dispatchers.IO) { feed.download(checkNotNull(found), File(folder, "Anotelly-windows.exe"), percent) }

    /** A small script waits for this process to end, runs the installer and opens the app again. */
    override fun install() {
        val script = File(folder, "update.cmd")
        script.writeText(SCRIPT.replace("\n", "\r\n"))
        ProcessBuilder("cmd", "/c", "start", "Anotelly update", "/min", "cmd", "/c", "update.cmd").directory(folder).also {
            it.environment()["ANOTELLY_PID"] = ProcessHandle.current().pid().toString()
            it.environment()["ANOTELLY_APP"] = app
        }.start()
        quit()
    }

    internal companion object {
        // Paths come by the environment and the script's own folder, so none is written into it.
        val SCRIPT = """
            @echo off
            :wait
            tasklist /FI "PID eq %ANOTELLY_PID%" /NH | find " %ANOTELLY_PID% " >nul
            if not errorlevel 1 (
              ping -n 2 127.0.0.1 >nul
              goto wait
            )
            "%~dp0Anotelly-windows.exe" /passive /norestart
            start "" "%ANOTELLY_APP%"
        """.trimIndent() + "\n"
    }
}
