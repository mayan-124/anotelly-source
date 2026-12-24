package app.anotelly.core.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.OutlinedTextField
import app.anotelly.core.ui.design.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.anotelly.core.storage.NoteStore
import app.anotelly.core.storage.NotebookSummary
import app.anotelly.core.storage.SnapshotData
import app.anotelly.core.storage.StoreAccess
import app.anotelly.core.storage.SyncEngine
import app.anotelly.core.storage.SyncException
import app.anotelly.core.storage.SyncPlace
import app.anotelly.core.ui.design.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** How this device reaches the others. */
enum class SyncWay(val id: String) { Off("off"), Folder("folder"), Wifi("wifi") }

/** What a platform can do for sync. Calls marked "blocks" run off the UI thread. */
interface SyncPlatform {
    val deviceName: String
    /** Which folder to choose, in words. */
    val folderHint: String
    /** Opens the folder chosen before; blocks. */
    fun folder(where: String): SyncPlace
    /** Asks the user for a folder. */
    fun chooseFolder(done: (String) -> Unit)
    /** Connects to a PC; blocks. */
    fun connect(address: String, code: String): SyncPlace
    /** Permission for the local network, where the system asks for one. */
    suspend fun mayUseNetwork(): Boolean = true
    /** Lends this device's own sync folder over Wi-Fi: its addresses, or null when this device cannot (Android). */
    fun host(code: String, used: () -> Unit): HostedSync? = null
    /** True on the device others connect to. */
    val canHost: Boolean get() = false
    fun newCode(): String
    fun readPdf(id: String): ByteArray?
    fun writePdf(id: String, data: ByteArray)
    fun hasPdf(id: String): Boolean
    /** A name for [where] people recognise. */
    fun nameOf(where: String): String = where
}
class HostedSync(val addresses: List<String>, val stop: () -> Unit)

/** Sync between devices (docs/features/sync.md): when the library opens, when a notebook closes, every five minutes, and on request. */
@Stable
class SyncState(private val app: AppState) {
    var platform: SyncPlatform? by mutableStateOf(null)
    var way by mutableStateOf(SyncWay.Off)
        private set
    var folder by mutableStateOf("")
        private set
    var address by mutableStateOf("")
    var code by mutableStateOf("")
    var hosted by mutableStateOf<HostedSync?>(null)
        private set
    var running by mutableStateOf(false)
        private set
    /** Words about the last sync, for the settings and the library. */
    var status by mutableStateOf("")
        private set
    var problem by mutableStateOf(false)
        private set
    var lastAt by mutableStateOf(0L)
        private set
    var devices by mutableStateOf(emptyList<Pair<String, Long>>())
        private set
    var keepHere by mutableStateOf(emptySet<String>())
        private set
    private var job: Job? = null
    private var again = false

    suspend fun load() {
        val s = app.onStore { listOf("sync.way", "sync.folder", "sync.address", "sync.code", "sync.keep", "sync.last").map { getSetting(it) } }
        way = SyncWay.entries.firstOrNull { it.id == s[0] } ?: SyncWay.Off
        folder = s[1].orEmpty(); address = s[2].orEmpty(); code = s[3].orEmpty(); keepHere = s[4].orEmpty().split(',').filter { it.isNotEmpty() }.toSet(); lastAt = s[5]?.toLongOrNull() ?: 0
        if (way == SyncWay.Wifi && platform?.canHost == true) startHost()
    }
    private fun save(k: String, v: String) = app.settings.saveRaw(k, v)

    fun choose(w: SyncWay) {
        val p = platform ?: return
        if (w != SyncWay.Wifi) stopHost()
        way = w; save("sync.way", w.id); problem = false; status = ""
        when (w) {
            SyncWay.Off -> Unit
            SyncWay.Folder -> if (folder.isEmpty()) pickFolder() else now()
            SyncWay.Wifi -> if (p.canHost) { if (code.isEmpty()) { code = p.newCode(); save("sync.code", code) }; startHost(); now() }
        }
    }
    fun pickFolder() { platform?.chooseFolder { f -> folder = f; save("sync.folder", f); way = SyncWay.Folder; save("sync.way", SyncWay.Folder.id); now() } }
    fun newCode() { val p = platform ?: return; code = p.newCode(); save("sync.code", code); stopHost(); startHost() }
    fun connect() { save("sync.address", address.trim()); save("sync.code", code.trim()); now() }
    fun keep(ids: Set<String>) { keepHere = ids; save("sync.keep", ids.joinToString(",")) }

    private fun startHost() { val p = platform ?: return; app.launch { hosted = withContext(Dispatchers.Default) { runCatching { p.host(code) { app.appScope.launch { heard() } } }.getOrNull() }; if (hosted == null) { problem = true; status = "Wi-Fi sync could not start." } } }
    private var quiet: Job? = null
    /** Another device is talking to this one: once it has been silent for a moment, what it brought is taken in. */
    private fun heard() { quiet?.cancel(); quiet = app.appScope.launch { delay(3000); now() } }
    private fun stopHost() { hosted?.stop?.invoke(); hosted = null }

    val ready: Boolean get() = when (way) { SyncWay.Off -> false; SyncWay.Folder -> folder.isNotEmpty(); SyncWay.Wifi -> if (platform?.canHost == true) hosted != null || code.isNotEmpty() else address.isNotBlank() && code.isNotBlank() }

    /** Starts a sync, or another one after the one that is running. */
    fun now() {
        val p = platform ?: return
        if (!ready) return
        if (running) { again = true; return }
        running = true
        job = app.launch {
            try {
                if (way == SyncWay.Wifi && !p.canHost && !p.mayUseNetwork()) throw SyncException("Anotelly may not use the local network. Allow it in the system's settings.")
                val place = withContext(Dispatchers.Default) { when { way == SyncWay.Folder -> p.folder(folder); p.canHost -> p.folder(""); else -> p.connect(address, code) } }
                try {
                    val access = object : StoreAccess { override suspend fun <T> use(block: NoteStore.() -> T): T = app.onStore(block) }
                    val engine = SyncEngine(access, place, p.deviceName, app.clock, app::isHeld,
                        keepHere, p::readPdf, p::writePdf, p::hasPdf, app.coverRenderer, progress = { t -> app.appScope.launch { if (running) status = "Syncing $t" } })
                    val r = withContext(Dispatchers.Default) { engine.run() }
                    devices = withContext(Dispatchers.Default) { engine.devices() }
                    lastAt = app.clock(); save("sync.last", lastAt.toString())
                    problem = r.failed.isNotEmpty()
                    status = when {
                        r.failed.isNotEmpty() -> "Synced, but these had a problem: " + r.failed.take(3).joinToString(", ")
                        r.waiting.isNotEmpty() -> "Synced. Changes to \"${r.waiting[0]}\" come in when you close it."
                        else -> "Up to date"
                    }
                    if (r.changedShelf && app.screen == Screen.Library) { app.books.forget(app.onStore { trashed() }.map { it.id }); app.library.refresh() }
                } finally { withContext(Dispatchers.Default) { runCatching { place.close() } } }
            } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) {
                problem = true; status = (e as? SyncException)?.message ?: "Sync did not work this time. It will try again."
            } finally { running = false; if (again) { again = false; now() } }
        }
    }
}

/** Keeps sync going while the library is on screen. */
@Composable
internal fun SyncWhileHere(app: AppState) {
    val s = app.sync
    LaunchedEffect(s.way, s.ready) { while (s.ready) { delay(1500); if (app.editor == null && !app.busy) s.now(); delay(300_000) } }
}

/** Settings, Sync. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SyncSettings(app: AppState) {
    val s = app.sync
    val p = s.platform ?: return
    val c = Ds.colors
    Column(verticalArrangement = Arrangement.spacedBy(DsSpace.sm)) {
        Text("Your notebooks on all your devices, without an account. Edits from both sides are kept.", style = DsType.body, color = c.onSurfaceMuted)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(DsSpace.sm)) {
            for ((w, label) in listOf(SyncWay.Off to "Off", SyncWay.Folder to "Cloud folder", SyncWay.Wifi to "Wi-Fi")) DsChip(label, s.way == w, { s.choose(w) }, checkMark = false)
        }
        when (s.way) {
            SyncWay.Off -> Unit
            SyncWay.Folder -> {
                Text(p.folderHint, style = DsType.body, color = c.onSurface)
                if (s.folder.isNotEmpty()) Verbatim(p.nameOf(s.folder), style = DsType.caption, color = c.onSurfaceMuted)
                DsButton(if (s.folder.isEmpty()) "Choose folder" else "Change folder", { s.pickFolder() }, icon = DsIcon.Folder)
            }
            SyncWay.Wifi -> if (p.canHost) {
                Text("On the tablet, open Settings, Sync, Wi-Fi and type these two. Both must be in the same network and Anotelly open here.", style = DsType.body, color = c.onSurface)
                val h = s.hosted
                if (h != null) SelectionContainer {
                    Column(Modifier.fillMaxWidth().background(c.accentSoft, DsShape.medium).padding(DsSpace.md)) {
                        Text("Address", style = DsType.caption, color = c.onAccentSoft)
                        for (a in h.addresses.ifEmpty { listOf("This PC is not in a network") }) Verbatim(a, style = DsType.section, color = c.onAccentSoft)
                        Text("Pairing code", style = DsType.caption, color = c.onAccentSoft, modifier = Modifier.padding(top = DsSpace.sm))
                        Verbatim(s.code, style = DsType.title, color = c.onAccentSoft)
                    }
                }
                DsButton("New code", { s.newCode() }, kind = DsButtonKind.Quiet)
            } else {
                Text("On the PC, open Settings, Sync, Wi-Fi. Type the address and the code it shows.", style = DsType.body, color = c.onSurface)
                OutlinedTextField(s.address, { s.address = it }, Modifier.fillMaxWidth().leavesWithKeyboard(), label = { Text("Address") }, singleLine = true)
                OutlinedTextField(s.code, { s.code = it }, Modifier.fillMaxWidth().leavesWithKeyboard(), label = { Text("Pairing code") }, singleLine = true)
                DsButton("Connect", { s.connect() }, kind = DsButtonKind.Primary, enabled = s.address.isNotBlank() && s.code.isNotBlank() && !s.running)
            }
        }
        if (s.way != SyncWay.Off) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(DsSpace.sm)) {
                DsButton("Sync now", { s.now() }, icon = DsIcon.Sync, enabled = s.ready && !s.running)
                Column(Modifier.weight(1f)) {
                    if (s.status.isNotEmpty()) Text(s.status, style = DsType.body, color = if (s.problem) c.danger else c.onSurface)
                    if (s.lastAt > 0) Text("Last sync: ${formatDateTime(s.lastAt)}", style = DsType.caption, color = c.onSurfaceMuted)
                }
            }
            if (s.devices.isNotEmpty()) for ((name, at) in s.devices) Row { Verbatim(name, Modifier.weight(1f), style = DsType.body, color = c.onSurface); Text(formatDateTime(at), style = DsType.caption, color = c.onSurfaceMuted) }
            var choosing by remember { mutableStateOf(false) }
            DsButton("Notebooks that stay on this device: ${s.keepHere.size}", { choosing = !choosing }, kind = DsButtonKind.Quiet)
            if (choosing) {
                val all by produceState<List<NotebookSummary>>(emptyList()) { value = app.onStore { notebooks() }.sortedBy { it.title.lowercase() } }
                for (b in all) Row(verticalAlignment = Alignment.CenterVertically) {
                    androidx.compose.material3.Checkbox(b.id in s.keepHere, { on -> s.keep(if (on) s.keepHere + b.id else s.keepHere - b.id) })
                    Verbatim(b.title, style = DsType.body, color = c.onSurface)
                }
            }
            Text("Locked notebooks stay on this device.", style = DsType.caption, color = c.onSurfaceMuted)
        }
    }
}
