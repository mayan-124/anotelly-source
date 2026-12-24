package app.anotelly.core.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import app.anotelly.core.ui.design.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import app.anotelly.core.storage.NoteStore
import app.anotelly.core.ui.design.Ds
import kotlinx.coroutines.*

private const val LAST_SUCCESS = "local.backup.success"
private const val DAY_MS = 86_400_000L

internal fun NoteStore.lastBackupTime(): Long? =
    (getSetting(LAST_SUCCESS) ?: getSetting("auto.last"))?.toLongOrNull()?.takeIf { it > 0 }

internal fun backupAge(last: Long?, now: Long): String {
    if (last == null || last <= 0 || last > now) return "Last backup: no date recorded"
    val elapsed = now - last
    val age = when (val days = elapsed / DAY_MS) {
        0L -> "today"
        1L -> "1 day ago"
        else -> "$days days ago"
    }
    return "Last backup: $age" + if (elapsed > 7 * DAY_MS) " · Consider backing up soon." else ""
}

suspend fun AppState.recordManualBackup() {
    val now = clock()
    try {
        onStore { putSetting(LAST_SUCCESS, now.toString()) }
        lastBackup = now
    } catch (cancel: CancellationException) { throw cancel }
    catch (_: Exception) { /* The archive itself has already been written. */ }
}

@Composable
internal fun BackupAge(app: AppState) {
    var now by remember { mutableStateOf(app.clock()) }
    LaunchedEffect(app) {
        app.lastBackup = app.onStore { lastBackupTime() }
    }
    LaunchedEffect(app.lastBackup) {
        now = app.clock()
        val last = app.lastBackup ?: return@LaunchedEffect
        while (isActive && now >= last) {
            val elapsed = now - last
            val nextDay = DAY_MS - elapsed % DAY_MS
            delay(if (elapsed <= 7 * DAY_MS) minOf(nextDay, 7 * DAY_MS + 1 - elapsed) else nextDay)
            val updated = app.clock()
            if (updated <= now) break
            now = updated
        }
    }
    // A fresh backup needs no words.
    val last = app.lastBackup
    if (last == null || now - last > 7 * DAY_MS) Text(backupAge(last, now), style = MaterialTheme.typography.bodySmall, color = Ds.colors.onSurfaceMuted)
}

fun AppState.chooseScheduleFolder(folder: String) = launch {
    onStore {
        if (getSetting("auto.folder") != folder) putSetting("auto.copies", "")
        putSetting("auto.folder", folder)
        lastBackupTime()?.let { putSetting(LAST_SUCCESS, it.toString()) }
        putSetting("auto.last", "0")
        putSetting("auto.status", "First backup due on returning to the library")
    }
    backupStatus = "First backup due on returning to the library"
}

internal fun NoteStore.runSchedule(now: Long, write: (NoteStore, String, Int) -> Unit): String? {
    val folder = getSetting("auto.folder")?.takeIf { it.isNotBlank() } ?: return null
    val last = getSetting("auto.last")?.toLongOrNull() ?: 0L
    val days = if (getSetting("auto.days") == "7") 7 else 1
    if (last > 0 && now - last < days * 86_400_000L) return null
    val keep = getSetting("auto.keep")?.toIntOrNull()?.takeIf { it in 1..30 } ?: 7
    val status = try {
        write(this, folder, keep)
        putSetting("auto.last", now.toString())
        putSetting(LAST_SUCCESS, now.toString())
        "Last automatic backup verified · keeping $keep"
    } catch (cancel: CancellationException) { throw cancel }
    catch (_: Exception) { "Automatic backup failed. Check folder access, free space and retention." }
    putSetting("auto.status", status)
    return status
}

@Composable
internal fun BackupSchedule(app: AppState, actions: PlatformActions) {
    val write = actions.scheduledBackup ?: return
    LaunchedEffect(app) {
        while (isActive) {
            delay(3000)
            if (!app.busy && app.screen == Screen.Library && !app.conservingPower()) {
                val status = app.onStore { runSchedule(app.clock(), write) }
                if (status != null) {
                    app.lastBackup = app.onStore { lastBackupTime() }
                    app.backupStatus = status
                    app.message = status
                }
            }
            delay(897000)
        }
    }
}

@Composable
internal fun ScheduleControls(app: AppState, actions: PlatformActions) {
    val choose = actions.chooseBackupFolder ?: return
    var days by remember { mutableStateOf("1") }
    var keep by remember { mutableStateOf("7") }
    LaunchedEffect(app) {
        val prefs = app.onStore { listOf(getSetting("auto.days"), getSetting("auto.keep"), getSetting("auto.status")) }
        days = prefs[0] ?: "1"
        keep = prefs[1] ?: "7"
        app.backupStatus = prefs[2] ?: "Off"
    }
    BackupAge(app)
    Text("Automatic backup · " + app.backupStatus)
    Text("Choose a local folder outside any project to enable. Checks while the library is open on normal power. Changing folders leaves previous copies in place.")
    Row(Modifier.horizontalScroll(rememberScrollState())) {
        TextButton(onClick = choose) { Text("Choose folder") }
        TextButton(onClick = { app.launch {
            app.onStore { putSetting("auto.folder", ""); putSetting("auto.status", "Off") }
            app.backupStatus = "Off"
        } }) { Text("Turn off") }
        for (value in listOf("1", "7")) TextButton(enabled = days != value, onClick = {
            days = value
            app.launch { app.onStore { putSetting("auto.days", value) } }
        }) { Text(if (value == "1") "Daily" else "Weekly") }
        for (value in listOf("3", "7", "14", "30")) TextButton(enabled = keep != value, onClick = {
            keep = value
            app.launch { app.onStore { putSetting("auto.keep", value) } }
        }) { Text("Keep $value") }
    }
}
