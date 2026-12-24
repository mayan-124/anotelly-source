package app.anotelly.windows.app

import app.anotelly.core.ui.Reminders
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.awt.SystemTray
import java.awt.TrayIcon
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import javax.imageio.ImageIO

/** A Windows notification at the chosen time, while Anotelly is running. */
class WindowsReminders(private val scope: CoroutineScope) : Reminders {
    private var job: Job? = null
    override suspend fun allow() = SystemTray.isSupported()
    override fun set(minute: Int?, words: Map<Long, String>) {
        job?.cancel()
        if (minute == null || words.isEmpty()) return
        job = scope.launch {
            while (true) {
                var at = LocalDate.now().atTime(minute / 60, minute % 60)
                if (!at.isAfter(LocalDateTime.now())) at = at.plusDays(1)
                // In short steps, so that a PC that slept over the time does not wait on.
                while (LocalDateTime.now().isBefore(at)) delay(Duration.between(LocalDateTime.now(), at).toMillis().coerceIn(500, 30_000))
                words[at.toLocalDate().toEpochDay()]?.let { show(it) }
            }
        }
    }
    private suspend fun show(text: String) {
        val image = WindowsReminders::class.java.getResource("/icons/icon-32.png")?.let(ImageIO::read) ?: return
        val icon = TrayIcon(image, "Anotelly").apply { isImageAutoSize = true }
        try { SystemTray.getSystemTray().add(icon); icon.displayMessage("Your study plan for today", text, TrayIcon.MessageType.NONE); delay(20_000) }
        catch (_: java.awt.AWTException) { } finally { SystemTray.getSystemTray().remove(icon) }
    }
}
