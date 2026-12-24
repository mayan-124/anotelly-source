package app.anotelly.core.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.anotelly.core.storage.BackupTest
import app.anotelly.core.storage.LibraryCheck
import app.anotelly.core.storage.NotebookSession
import app.anotelly.core.storage.checkLibrary
import app.anotelly.core.ui.design.*
import kotlinx.coroutines.CancellationException

/** How a row of "Your notes are safe" stands. */
internal enum class Safe { Good, Look, Off }
internal class SafeRow(val state: Safe, val title: String, val words: String)

/** The rows in words, apart from their buttons, so they can be tested (docs/features/safe-notes.md). */
internal object SafetyWords {
    private const val DAY = 86_400_000L
    fun saving(trouble: String?, lastChange: Long?): SafeRow = if (trouble != null) SafeRow(Safe.Look, "Some changes are not saved yet", trouble) else
        SafeRow(Safe.Good, "Every line is saved as you write it", if (lastChange == null) "Nothing has been written yet." else "Last change: ${formatDateTime(lastChange)}.")
    fun backup(last: Long?, now: Long, auto: Boolean, failed: Boolean, books: Int): SafeRow = when {
        failed -> SafeRow(Safe.Look, "The automatic backup failed", "Check that its folder is there and has room, or choose another one.")
        last == null -> SafeRow(if (books == 0) Safe.Off else Safe.Look, "No backup yet", "If this device breaks or is lost, a backup brings everything back.")
        now - last > 14 * DAY -> SafeRow(Safe.Look, "The last backup is ${(now - last) / DAY} days old", "What you wrote since is only on this device.")
        else -> SafeRow(Safe.Good, "Backed up " + when (val d = (now - last).coerceAtLeast(0) / DAY) { 0L -> "in the last 24 hours"; 1L -> "yesterday"; else -> "$d days ago" }, if (auto) "Automatic backup is on." else "Automatic backup is off: you make each backup yourself.")
    }
    fun test(t: BackupTest?, asked: Boolean, error: String?): SafeRow = when {
        error != null -> SafeRow(Safe.Look, "The backup could not be read", error)
        t == null -> SafeRow(Safe.Off, "Does the backup work?", if (asked) "There is no automatic backup to try yet." else "Opens the newest automatic backup and reads every notebook in it, as a restore would. Nothing is changed.")
        t.missing.isNotEmpty() || t.older.isNotEmpty() -> SafeRow(Safe.Good, "The backup works: ${count(t.books, "notebook")}, ${size(t.bytes)}", listOfNotNull(
            t.missing.takeIf { it.isNotEmpty() }?.let { "Not in it yet: ${names(it)}." }, t.older.takeIf { it.isNotEmpty() }?.let { "Changed since: ${names(it)}." }).joinToString(" "))
        else -> SafeRow(Safe.Good, "The backup works: ${count(t.books, "notebook")}, ${size(t.bytes)}", "Everything in your library is in it.")
    }
    fun health(c: LibraryCheck?): SafeRow = when {
        c == null -> SafeRow(Safe.Off, "Health of the library", "Reads every notebook once, page by page, and lets the database check itself.")
        c.sound -> SafeRow(Safe.Good, "The library is healthy", "${count(c.books, "notebook")}, ${count(c.pages, "page")} and ${grouped(c.strokes)} strokes read without a fault.")
        c.database != "ok" -> SafeRow(Safe.Look, "The database file is damaged", "Make a backup now. Then restore it, or ask for help with the crash report.")
        c.damaged.all { it.pages == 0 && !it.unreadable } -> SafeRow(Safe.Good, "The notes are healthy", "In ${names(c.damaged.map { it.title })} some old undo steps cannot be read any more. The pages are complete.")
        else -> SafeRow(Safe.Look, "${count(c.damaged.size, "notebook")} with damaged pages", names(c.damaged.map { it.title }) + ". Repair rebuilds the pages from the notebook's history.")
    }
    fun space(free: Long?): SafeRow? = free?.let { if (it < 500L shl 20) SafeRow(Safe.Look, "Little room on this device", "${size(it)} left. Below 20 MB nothing can be saved.") else SafeRow(Safe.Good, "Enough room on this device", "${size(it)} left.") }
    fun sync(on: Boolean, problem: Boolean, words: String, lastAt: Long): SafeRow = when { !on -> SafeRow(Safe.Off, "Not synced with other devices", "Sync keeps the same notebooks on your tablet and PC."); problem -> SafeRow(Safe.Look, "The last sync had a problem", words); else -> SafeRow(Safe.Good, "Synced with your devices", if (lastAt > 0) "Last time: ${formatDateTime(lastAt)}." else "Waiting for the first sync.") }
    /** The line on top. */
    fun all(rows: List<SafeRow>): SafeRow { val n = rows.count { it.state == Safe.Look }; return if (n == 0) SafeRow(Safe.Good, "Your notes are safe", "Nothing needs your attention.") else SafeRow(Safe.Look, if (n == 1) "One thing needs your attention" else "$n things need your attention", rows.first { it.state == Safe.Look }.title + ".") }

    fun count(n: Int, what: String) = "$n $what" + if (n == 1) "" else "s"
    fun names(l: List<String>) = l.take(3).joinToString(", ") { "\"${it.ifBlank { "Untitled" }}\"" } + if (l.size > 3) " and ${l.size - 3} more" else ""
    fun size(b: Long) = when { b >= 10L shl 30 -> "${b shr 30} GB"; b >= 1L shl 30 -> "${(b * 10 / (1L shl 30)) / 10.0} GB"; b >= 1L shl 20 -> "${b shr 20} MB"; else -> "${(b shr 10).coerceAtLeast(1)} KB" }
    fun grouped(n: Long) = n.toString().reversed().chunked(3).joinToString(",").reversed()
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SafetySettings(app: AppState, actions: PlatformActions) {
    var lastChange by remember { mutableStateOf<Long?>(null) }; var books by remember { mutableIntStateOf(0) }; var auto by remember { mutableStateOf(false) }; var round by remember { mutableIntStateOf(0) }
    var test by remember { mutableStateOf<BackupTest?>(null) }; var asked by remember { mutableStateOf(false) }; var testError by remember { mutableStateOf<String?>(null) }; var testing by remember { mutableStateOf(false) }
    var health by remember { mutableStateOf<LibraryCheck?>(null) }; var part by remember { mutableStateOf<Float?>(null) }; var details by remember { mutableStateOf(false) }
    LaunchedEffect(app, round, app.backupStatus) {
        app.lastBackup = app.onStore { lastBackupTime() }
        val (l, a) = app.onStore { notebooks() to !getSetting("auto.folder").isNullOrBlank() }; books = l.size; lastChange = l.maxOfOrNull { it.modifiedAt }; auto = a
    }
    val trouble = app.editor?.session?.trouble?.collectAsState()?.value
    val saving = SafetyWords.saving(trouble?.asSaveTrouble(app.diskFull), lastChange)
    val backup = SafetyWords.backup(app.lastBackup, app.clock(), auto, "failed" in app.backupStatus, books)
    val tested = SafetyWords.test(test, asked, testError); val healthy = SafetyWords.health(health); val space = SafetyWords.space(remember(round) { runCatching { app.freeBytes() }.getOrNull() })
    val sync = if (app.sync.platform != null) SafetyWords.sync(app.sync.ready, app.sync.problem, app.sync.status, app.sync.lastAt) else null
    val top = SafetyWords.all(listOfNotNull(saving, backup, tested, healthy, space, sync))

    fun runTest() { if (testing) return; val f = actions.testBackup ?: return; testing = true; asked = true; testError = null
        app.launch { try { test = app.onStore { getSetting("auto.folder")?.takeIf { it.isNotBlank() }?.let { f(this, it) } } } catch (c: CancellationException) { throw c } catch (e: Exception) { test = null; testError = e.message?.take(160) ?: "The file is damaged." } finally { testing = false } } }
    fun runHealth() { if (part != null) return; part = 0f; app.launch { try { health = app.onStore { checkLibrary({ d, a -> part = d.toFloat() / a.coerceAtLeast(1) }) } } finally { part = null } } }
    fun repair() { val l = health?.damaged.orEmpty().filter { !it.unreadable && it.pages > 0 && !app.isHeld(it.id) }; if (l.isEmpty() || part != null) return; part = 0f
        app.launch { try { for ((i, d) in l.withIndex()) { part = i.toFloat() / l.size; app.rebuild(d.id) } } finally { part = null }; runHealth() } }

    Column(verticalArrangement = Arrangement.spacedBy(DsSpace.sm)) {
        val good = top.state == Safe.Good; val tint = if (good) Hue.Green.tile else Hue.Yellow.tile
        Row(Modifier.fillMaxWidth().clip(DsShape.medium).background(tint.copy(alpha = .16f)).padding(DsSpace.md), Arrangement.spacedBy(DsSpace.md), Alignment.CenterVertically) {
            Box(Modifier.size(48.dp).background(tint, DsShape.full), Alignment.Center) { DsIconImage(if (good) DsIcon.Shield else DsIcon.Warning, Color.White, Modifier.size(28.dp)) }
            Column { Text(top.title, style = DsType.title, color = Ds.colors.onSurface); Text(top.words, style = DsType.body, color = Ds.colors.onSurface) }
        }
        Row_(saving) {}
        Row_(backup) {
            actions.backupAll?.let { b -> DsButton("Back up now", { b() }, kind = if (backup.state == Safe.Look) DsButtonKind.Primary else DsButtonKind.Quiet) }
            if (!auto) actions.chooseBackupFolder?.let { b -> DsButton("Back up every day", { b() }, kind = DsButtonKind.Quiet) }
        }
        if (actions.testBackup != null) Row_(tested) { if (testing) LinearProgressIndicator(Modifier.width(160.dp)) else DsButton(if (asked) "Try again" else "Try it", ::runTest, kind = DsButtonKind.Quiet, enabled = auto) }
        Row_(healthy) {
            val p = part
            if (p != null) LinearProgressIndicator({ p }, Modifier.width(160.dp).semantics { contentDescription = Words.say("Reading the library") })
            else { if (healthy.state == Safe.Look && health?.damaged.orEmpty().any { !it.unreadable && it.pages > 0 }) DsButton("Repair", ::repair, kind = DsButtonKind.Primary); DsButton(if (health == null) "Check now" else "Check again", ::runHealth, kind = DsButtonKind.Quiet) }
        }
        sync?.let { Row_(it) { DsButton(if (app.sync.ready) "Sync now" else "Set up", { if (app.sync.ready) app.sync.now() else app.settingsAt = SettingsGroup.Sync }, kind = DsButtonKind.Quiet, enabled = !app.sync.running) } }
        space?.let { Row_(it) {} }
        val report = app.crash?.last
        if (report != null || health?.damaged?.isNotEmpty() == true) {
            DsButton(if (details) "Hide details" else "Details", { details = !details }, kind = DsButtonKind.Quiet)
            if (details) {
                health?.damaged.orEmpty().forEach { d -> Text("\"${d.title}\": " + when { d.unreadable -> "cannot be read"; d.pages > 0 -> SafetyWords.count(d.pages, "damaged page"); else -> "pages complete" } + if (d.lostSteps > 0) ", ${SafetyWords.count(d.lostSteps, "old step")} not readable" else "", style = DsType.body, color = Ds.colors.onSurface) }
                report?.let { Row(verticalAlignment = Alignment.CenterVertically) { Text("Anotelly closed unexpectedly on ${formatDateTime(it.at)}.", style = DsType.body, color = Ds.colors.onSurface, modifier = Modifier.weight(1f)); DsButton("See report", { app.crash?.showing = true }, kind = DsButtonKind.Quiet) } }
            }
        }
    }
}

/** Opens [id] and writes it whole again from what its history gives. */
internal suspend fun AppState.rebuild(id: String) { val l = onStore { load(id) }; val s = NotebookSession(store, l, appScope, io, clock, coverRenderer = coverRenderer); s.close() }

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Row_(r: SafeRow, actions: @Composable FlowRowScope.() -> Unit) {
    val c = Ds.colors; val (icon, tint) = when (r.state) { Safe.Good -> DsIcon.Check to Hue.Green.tile; Safe.Look -> DsIcon.Warning to Hue.Yellow.tile; Safe.Off -> DsIcon.Info to c.onSurfaceMuted }
    Row(Modifier.fillMaxWidth().padding(vertical = DsSpace.xs), Arrangement.spacedBy(DsSpace.md)) {
        Box(Modifier.padding(top = 2.dp).size(28.dp).background(tint, DsShape.full), Alignment.Center) { DsIconImage(icon, Color.White, Modifier.size(18.dp)) }
        Column(Modifier.weight(1f)) {
            Text(r.title, style = DsType.bodyStrong, color = c.onSurface); Text(r.words, style = DsType.body, color = c.onSurfaceMuted)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(DsSpace.sm), verticalArrangement = Arrangement.Center, content = actions)
        }
    }
}
