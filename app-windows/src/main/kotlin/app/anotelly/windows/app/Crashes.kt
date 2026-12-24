package app.anotelly.windows.app

import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.window.WindowExceptionHandler
import androidx.compose.ui.window.WindowExceptionHandlerFactory
import app.anotelly.core.storage.CrashFile
import app.anotelly.core.ui.AppState
import app.anotelly.core.ui.CrashGuard
import app.anotelly.windows.input.InputLog
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import java.awt.Window
import java.io.File
import javax.swing.JOptionPane

/** When the window breaks: write down why, save what is still waiting, and offer to open again (docs/features/safe-notes.md). */
@OptIn(ExperimentalComposeUiApi::class)
class Crashes(home: File) {
    val guard = CrashGuard(CrashFile(File(home, "crash/last.txt")), APP_VERSION, "Windows ${System.getProperty("os.version")}, Java ${System.getProperty("java.version")}") { System.currentTimeMillis() }
    private var app: AppState? = null
    private var ending = false

    fun watch(a: AppState) {
        app = a; a.crash = guard; guard.openBook = { a.editor?.notebookId }
        // An error beside the window does not end the app: it is only remembered, for the report of a later crash.
        Thread.setDefaultUncaughtExceptionHandler { t, e -> guard.step("error " + e::class.simpleName); InputLog.log("error in ${t.name}: " + e.stackTraceToString().take(3000)) }
    }

    val handler = WindowExceptionHandlerFactory { w -> WindowExceptionHandler { e -> end(w, e) } }

    private fun end(w: Window, e: Throwable) {
        if (ending) return
        ending = true
        guard.caught(e); InputLog.log("crash: " + e.stackTraceToString().take(6000))
        val saved = runCatching {
            val s = app?.editor?.session
            runCatching { s?.snapshotNow() }
            runBlocking { withTimeoutOrNull(SAVE_MS) { s?.flush(); true } } == true && s?.trouble?.value == null
        }.getOrDefault(false)
        val again = restart(); val words = if (saved) "Your notes are saved." else "Your last change may not be saved."
        if (System.getenv("ANOTELLY_SELFTEST") != "1") {
            val choices = if (again != null) arrayOf("Open again", "Close") else arrayOf("Close")
            val pick = JOptionPane.showOptionDialog(w, "Anotelly had a problem and must close.\n$words", "Anotelly", JOptionPane.DEFAULT_OPTION, JOptionPane.ERROR_MESSAGE, null, choices, choices[0])
            if (again != null && pick == 0) runCatching { again.start() }
        }
        Runtime.getRuntime().halt(1)
    }

    /** The installed program, to be started once more; null in a developer's run. */
    private fun restart(): ProcessBuilder? = System.getProperty("jpackage.app-path")?.takeIf { File(it).isFile }?.let { ProcessBuilder(it, AFTER) }

    companion object {
        const val AFTER = "--after-crash"
        private const val SAVE_MS = 5000L
    }
}
