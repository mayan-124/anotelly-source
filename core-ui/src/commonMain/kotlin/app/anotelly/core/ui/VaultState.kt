package app.anotelly.core.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Checkbox
import androidx.compose.material3.OutlinedTextField
import app.anotelly.core.ui.design.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import app.anotelly.core.storage.VaultEngine
import app.anotelly.core.storage.sealedIds
import app.anotelly.core.ui.design.*
import kotlinx.coroutines.delay

/** The device's fingerprint or face, keeping its own sealed copy of the key. Null results mean "use the passcode". */
interface Biometric {
    suspend fun keep(key: ByteArray): Boolean
    suspend fun read(): ByteArray?
    fun forget()
}

/** Which notebooks are locked, and the key while it may be used (docs/features/notebook-lock.md). */
@Stable
class VaultState(private val app: AppState) {
    var engine: VaultEngine? by mutableStateOf(null)
    var biometric: Biometric? by mutableStateOf(null)
    /** Notebooks with a sealed block. The one that is open is readable until it closes. */
    var sealed by mutableStateOf(emptySet<String>())
        private set
    private var readable by mutableStateOf<String?>(null)
    /** Notebooks to seal for the first time when they close. */
    private var onClose = emptySet<String>()
    private var key: ByteArray? = null
    private var usedAt = 0L
    var minutes by mutableStateOf(5)
        private set
    var useBiometric by mutableStateOf(false)
        private set
    internal var ask by mutableStateOf<Ask?>(null)
    private var tries = 0
    private var waitUntil = 0L

    internal sealed interface Ask {
        class Create(val then: () -> Unit) : Ask
        class Passcode(val id: String?, val title: String, val then: (ByteArray) -> Unit) : Ask
        class Change(val key: ByteArray) : Ask
    }

    fun isLocked(id: String) = id in sealed && id != readable
    fun isProtected(id: String) = id in sealed || id in onClose
    /** The page on screen belongs to a locked notebook: no screenshots, no picture in the list of recent apps. */
    val secret: Boolean get() = app.editor?.notebookId?.let(::isProtected) == true

    /** At the start: what was left open by a crash is sealed again. */
    suspend fun load() {
        val e = engine ?: return
        val s = app.onStore { listOf(getSetting(MINUTES), getSetting(BIO), getSetting(TRIES), getSetting(WAIT)) }
        minutes = s[0]?.toIntOrNull() ?: 5; useBiometric = s[1] == "true"; tries = s[2]?.toIntOrNull() ?: 0; waitUntil = s[3]?.toLongOrNull() ?: 0
        sealed = app.onStore { sealedIds() }
        for (id in sealed) if (app.onStore { summary(id)?.pageCount ?: 0 } > 0) runCatching { app.onStore { e.seal(id) } }
    }

    private suspend fun refresh() { sealed = app.onStore { sealedIds() } }
    private fun fresh(): ByteArray? { if (minutes >= 0 && app.clock() - usedAt > maxOf(minutes, 1) * 60_000L && readable == null) key = null; return key }

    /** Opens a locked notebook, asking for the passcode or finger when needed, then runs [then]. */
    fun open(id: String, title: String, then: () -> Unit) {
        val e = engine ?: return
        fun go(k: ByteArray) = app.launch {
            if (app.onStore { e.open(id, k) }) { key = k; usedAt = app.clock(); readable = id; then() }
            else app.message = "This notebook could not be opened. Its data is damaged."
        }
        app.launch {
            val have = fresh()
            if (have != null && app.onStore { e.open(id, have) }) { usedAt = app.clock(); readable = id; then(); return@launch }
            val finger = if (useBiometric) biometric?.read() else null
            if (finger != null) go(finger) else ask = Ask.Passcode(id, title, ::go)
        }
    }

    /** After the open notebook was saved and closed. */
    suspend fun closed(id: String) {
        if (!isProtected(id)) return
        val e = engine ?: return
        app.onStore { e.seal(id) }
        app.inkIndex.forget(id)
        onClose = onClose - id
        if (readable == id) readable = null
        usedAt = app.clock()
        if (minutes == 0) key = null
        refresh()
    }

    /** Locks notebooks; the first time a passcode is chosen. */
    fun lock(ids: Collection<String>) {
        val e = engine ?: return
        if (ids.isEmpty()) return
        app.launch {
            if (!app.onStore { e.exists() }) { ask = Ask.Create { lock(ids) }; return@launch }
            var done = 0
            for (id in ids) {
                if (app.editor?.notebookId == id) { onClose = onClose + id; continue }
                if (id !in sealed) try { app.onStore { e.seal(id) }; done++ } catch (c: kotlinx.coroutines.CancellationException) { throw c } catch (_: Exception) { app.message = "One notebook could not be locked. Nothing in it was changed." }
            }
            app.books.forget(ids.filter { it != app.editor?.notebookId })
            app.inkIndex.reset()
            refresh()
            if (app.editor?.notebookId in onClose) app.closeNow()
            else { app.library.refresh(); if (done > 0) app.message = if (done == 1) "Notebook locked." else "$done notebooks locked." }
        }
    }

    /** Takes the lock off for good. */
    fun unlock(id: String, title: String) = open(id, title) {
        app.launch { app.onStore { engine?.release(id) }; readable = null; onClose = onClose - id; refresh(); app.library.refresh(); app.message = "The lock was removed." }
    }

    fun changePasscode() { ask = Ask.Passcode(null, "") { ask = Ask.Change(it) } }
    fun updateMinutes(m: Int) { minutes = m; app.settings.saveRaw(MINUTES, m.toString()); if (m == 0 && readable == null) key = null }
    fun updateBiometric(on: Boolean) {
        val b = biometric ?: return
        if (!on) { useBiometric = false; b.forget(); app.settings.saveRaw(BIO, "false"); return }
        ask = Ask.Passcode(null, "") { k -> app.launch { if (b.keep(k)) { useBiometric = true; app.settings.saveRaw(BIO, "true") } else app.message = "The fingerprint could not be set up." } }
    }

    private var away = 0L
    fun wentAway() { away = app.clock() }
    /** Back after more than the chosen time: the locked notebook closes and the key is forgotten. */
    fun cameBack() {
        if (away == 0L || app.clock() - away < minutes * 60_000L) return
        key = null
        app.editor?.notebookId?.let { if (isProtected(it)) app.closeNow() }
    }

    /** Seconds until another try is allowed. */
    internal fun waiting(): Int = ((waitUntil - app.clock() + 999) / 1000).coerceIn(0, 3600).toInt()

    internal suspend fun tryPasscode(id: String?, text: String): ByteArray? {
        val e = engine ?: return null
        if (waiting() > 0) return null
        val k = app.onStore { e.unlock(text) ?: id?.let { e.keyFor(it, text) } }
        if (k != null) { tries = 0; waitUntil = 0 } else {
            tries++
            if (tries >= 5) waitUntil = app.clock() + 30_000L * (1L shl (tries - 5).coerceAtMost(7))
        }
        app.settings.saveRaw(TRIES, tries.toString()); app.settings.saveRaw(WAIT, waitUntil.toString())
        return k
    }

    internal suspend fun create(text: String) { val e = engine ?: return; key = app.onStore { e.create(text) }; usedAt = app.clock() }
    internal suspend fun change(k: ByteArray, text: String) { app.onStore { engine?.change(k, text) }; app.message = "Passcode changed." }

    companion object {
        private const val MINUTES = "vault.minutes"; private const val BIO = "vault.bio"; private const val TRIES = "vault.tries"; private const val WAIT = "vault.wait"
        val CHOICES = listOf(0 to "At once", 1 to "1 minute", 5 to "5 minutes", 15 to "15 minutes")
    }
}

/** The passcode questions, wherever the app is. */
@Composable
fun VaultDialogs(app: AppState) {
    val v = app.vault
    val close = { v.ask = null }
    when (val ask = v.ask) {
        null -> Unit
        is VaultState.Ask.Create -> NewPasscode("Choose a passcode", app, warn = true, close) { t -> v.create(t); close(); ask.then() }
        is VaultState.Ask.Change -> NewPasscode("New passcode", app, warn = false, close) { t -> v.change(ask.key, t); close() }
        is VaultState.Ask.Passcode -> {
            var text by remember(ask) { mutableStateOf("") }
            var wrong by remember(ask) { mutableStateOf(false) }
            var busy by remember(ask) { mutableStateOf(false) }
            var wait by remember(ask) { mutableStateOf(v.waiting()) }
            val focus = remember { FocusRequester() }
            LaunchedEffect(wait > 0) { while (v.waiting() > 0) { wait = v.waiting(); delay(500) }; wait = 0; runCatching { focus.requestFocus() } }
            fun go() {
                if (busy || wait > 0 || text.isEmpty()) return
                busy = true
                app.launch {
                    try { val k = v.tryPasscode(ask.id, text); if (k != null) { close(); ask.then(k) } else { wrong = true; text = ""; wait = v.waiting() } } finally { busy = false }
                }
            }
            CountsAsDialog(app)
            LayerAlertDialog(
                onDismissRequest = close, title = { if (ask.title.isEmpty()) Text("Passcode") else Verbatim(ask.title, style = DsType.title) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(DsSpace.sm)) {
                        Text("Enter the passcode for locked notebooks.", style = DsType.body)
                        PasscodeField(text, { text = it; wrong = false }, "Passcode", Modifier.focusRequester(focus), ::go)
                        val note = when { wait > 0 -> "Too many wrong tries. Try again in $wait seconds."; busy -> "Checking…"; wrong -> "That is not the passcode."; else -> null }
                        if (note != null) Text(note, style = DsType.caption, color = if (busy) Ds.colors.onSurfaceMuted else Ds.colors.danger, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                    }
                },
                confirmButton = { ConfirmButton(onClick = ::go, enabled = text.isNotEmpty() && !busy && wait == 0) { Text("Open") } },
                dismissButton = { TextButton(onClick = close) { Text("Cancel") } },
            )
        }
    }
}

@Composable
private fun PasscodeField(text: String, onText: (String) -> Unit, label: String, modifier: Modifier = Modifier, done: () -> Unit = {}) = OutlinedTextField(
    text, { onText(it.take(200)) }, modifier.fillMaxWidth(), label = { Text(label) }, singleLine = true, visualTransformation = PasswordVisualTransformation(),
    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done), keyboardActions = KeyboardActions(onDone = { done() }),
)

@Composable
private fun NewPasscode(title: String, app: AppState, warn: Boolean, close: () -> Unit, save: suspend (String) -> Unit) {
    var a by remember { mutableStateOf("") }
    var b by remember { mutableStateOf("") }
    var understood by remember { mutableStateOf(!warn) }
    var busy by remember { mutableStateOf(false) }
    val ok = a.length >= 4 && a == b && understood && !busy
    fun go() { if (ok) { busy = true; app.launch { try { save(a) } finally { busy = false } } } }
    CountsAsDialog(app)
    LayerAlertDialog(
        onDismissRequest = { if (!busy) close() }, title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(DsSpace.sm)) {
                PasscodeField(a, { a = it }, "Passcode, 4 characters or more")
                PasscodeField(b, { b = it }, "The same again", done = ::go)
                if (b.isNotEmpty() && a != b) Text("The two are not the same.", style = DsType.caption, color = Ds.colors.danger)
                if (a.length in 4..5 && a.all { it.isDigit() }) Text("Longer is safer: a few words are easy to remember.", style = DsType.caption, color = Ds.colors.onSurfaceMuted)
                if (warn) Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(understood, { understood = it })
                    Text("I understand that nobody can open locked notebooks if I forget it, not even Anotelly.", style = DsType.body, modifier = Modifier.weight(1f))
                }
                if (busy) Text("Making the keys…", style = DsType.caption, color = Ds.colors.onSurfaceMuted)
            }
        },
        confirmButton = { ConfirmButton(onClick = ::go, enabled = ok) { Text("Save passcode") } },
        dismissButton = { TextButton(onClick = close, enabled = !busy) { Text("Cancel") } },
    )
}

/** Settings, Locked notebooks. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun VaultSettings(app: AppState) {
    val v = app.vault
    val made by produceState(false, v.sealed) { value = app.onStore { v.engine?.exists() == true } }
    if (!made) { Text("Lock a notebook from its menu in the library. It is then encrypted on this device.", style = DsType.body, color = Ds.colors.onSurfaceMuted); return }
    Label("Ask for the passcode again after")
    FlowRow(horizontalArrangement = Arrangement.spacedBy(DsSpace.sm)) { for ((m, label) in VaultState.CHOICES) DsChip(label, v.minutes == m, { v.updateMinutes(m) }, checkMark = false) }
    if (v.biometric != null) SwitchRow("Fingerprint or face", "Opens locked notebooks without typing. The passcode still works.", v.useBiometric) { v.updateBiometric(it) }
    DsButton("Change passcode", { v.changePasscode() })
}
