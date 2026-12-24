package app.anotelly.windows.input

import java.io.File
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.concurrent.Executors

/**
 * Input diagnostics with the tag `AnotellyInput`: which window the pen hooks attach to, which
 * pen path is chosen, and the pointer kind and pressure at every stroke start. Lines go to
 * stderr and to `<app folder>\logs\input.log` (the installed app has no console). The file is
 * started fresh at each launch once it passes 1 MB. Writes happen on a background thread, so
 * the input thread never waits on the disk.
 */
object InputLog {
    const val TAG = "AnotellyInput"
    private val writer = Executors.newSingleThreadExecutor { r -> Thread(r, "anotelly-input-log").apply { isDaemon = true } }
    private val time = DateTimeFormatter.ofPattern("HH:mm:ss.SSS")
    @Volatile private var file: File? = null

    /** Also logs to [logFile] from now on. */
    fun init(logFile: File) {
        writer.execute {
            runCatching {
                logFile.parentFile.mkdirs()
                if (logFile.length() > 1_000_000) logFile.delete()
                logFile.appendText("---- ${LocalDateTime.now().withNano(0)} start\n")
                file = logFile
            }
        }
    }

    fun log(message: String) {
        val line = "${LocalDateTime.now().format(time)} $TAG: $message"
        System.err.println(line)
        writer.execute { file?.let { f -> runCatching { f.appendText(line + "\n") } } }
    }
}
