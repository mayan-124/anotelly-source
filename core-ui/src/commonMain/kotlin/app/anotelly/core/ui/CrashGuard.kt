package app.anotelly.core.ui

import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.anotelly.core.storage.CrashStore
import app.anotelly.core.ui.design.*

/** What is known about the last crash. [text] is what the user sees and may copy; [book] stays on this device. */
class CrashReport(val at: Long, val book: String?, /** How often the same notebook failed, each time soon after the last. */ val times: Int, val seen: Boolean, val text: String) {
    internal fun encode() = "at=$at\nbook=${book.orEmpty()}\ntimes=$times\nseen=$seen\n\n$text"
    companion object {
        internal fun decode(t: String?): CrashReport? {
            val head = t?.substringBefore("\n\n")?.lines()?.associate { it.substringBefore('=') to it.substringAfter('=', "") } ?: return null
            return CrashReport(head["at"]?.toLongOrNull() ?: return null, head["book"]?.ifEmpty { null }, head["times"]?.toIntOrNull() ?: 1, head["seen"] == "true", t.substringAfter("\n\n"))
        }
    }
}

/**
 * Writes down what happened when the app breaks, so it can open where it was and the mistake can be found (docs/features/safe-notes.md). The report
 * names actions and places in the program, never anything the user wrote, and it is not sent anywhere.
 */
class CrashGuard(private val store: CrashStore, private val version: String, private val system: String, private val clock: () -> Long) {
    /** The notebook that is open now; asked from any thread. */
    var openBook: () -> String? = { null }
    private val steps = ArrayList<String>()
    var last by mutableStateOf(runCatching { CrashReport.decode(store.read()) }.getOrNull()); private set
    var showing by mutableStateOf(false)

    /** Remembers an action by its name in the program ("undo"). */
    fun step(name: String) = locked { steps += name.filter { it.isLetterOrDigit() || it in " -_." }.take(40); while (steps.size > STEPS) steps.removeAt(0) }

    /** The app is ending because of [e]. From any thread; never fails itself. */
    fun caught(e: Throwable) {
        runCatching {
            val now = clock(); val book = runCatching { openBook() }.getOrNull(); val before = runCatching { CrashReport.decode(store.read()) }.getOrNull()
            val again = if (before != null && book != null && before.book == book && now - before.at in 0..SOON_MS) before.times + 1 else 1
            val done = locked { steps.joinToString(", ") }
            val r = CrashReport(now, book, again, false, "Anotelly $version on $system\nLast actions: ${done.ifEmpty { "none" }}\n\n" + clean(e.stackTraceToString()))
            store.write(r.encode())
        }
    }

    /** The report was told of; it stays until it is deleted. */
    fun tell() { val l = last ?: return; if (!l.seen) { last = CrashReport(l.at, l.book, l.times, true, l.text); runCatching { store.write(last!!.encode()) } } }
    fun delete() { last = null; showing = false; runCatching { store.clear() } }

    private inline fun <T> locked(f: () -> T): T = synchronized(steps, f)

    companion object {
        private const val STEPS = 30
        /** A crash this soon after the last one, in the same notebook, is the same crash. */
        const val SOON_MS = 90_000L
        private val quoted = Regex("\"[^\"]*\"|'[^']*'|“[^”]*”")
        private val places = Regex("[A-Za-z]:[\\\\/][^\\s,;)]+|(?<![\\w.])/[^\\s,;):]{2,}|\\b\\w+://\\S+|\\S+@\\S+")
        private val trusted = listOf("java.", "kotlin.", "kotlinx.", "android.", "androidx.", "org.sqlite.", "javax.")

        /** The places in the program and the kinds of error; words of an error only when the system wrote them, and then without names, paths and anything in quotes. */
        internal fun clean(trace: String): String {
            val out = StringBuilder(); var kept = 0
            for (raw in trace.lineSequence()) {
                val l = raw.trim()
                when {
                    l.startsWith("at ") || l.startsWith("... ") -> if (kept++ < 70) out.append("  ").append(l.take(200)).append('\n')
                    l.isEmpty() -> Unit
                    else -> {
                        val lead = listOf("Caused by: ", "Suppressed: ").firstOrNull { l.startsWith(it) }.orEmpty(); val rest = l.removePrefix(lead); val name = rest.substringBefore(':').trim()
                        // A line that does not begin with the name of an error is the rest of a message.
                        if (!Regex("[A-Za-z_][\\w$]*(\\.[A-Za-z_][\\w$]*)+").matches(name)) continue
                        out.append(lead).append(name)
                        if (trusted.any { name.startsWith(it) } && ':' in rest) out.append(": ").append(rest.substringAfter(':').trim().replace(quoted, "\"…\"").replace(places, "…").take(140))
                        out.append('\n'); kept = minOf(kept, 40)
                    }
                }
            }
            return out.toString().trimEnd()
        }
    }
}

/** After a crash: back to the notebook that was open, on its page, and a word about it. Call once, when the library is there. */
fun AppState.recover() {
    val g = crash ?: return; val r = g.last ?: return
    if (r.seen) return
    g.tell()
    launch {
        val there = r.book?.let { id -> onStore { summary(id) != null && trashed().none { it.id == id } } } == true
        val open = there && r.times < 2 && editor == null && !busy && screen == Screen.Library
        if (open) switchTo(r.book!!)
        while (busy) kotlinx.coroutines.delay(30)
        offer(if (there && r.times >= 2) "Anotelly closed twice in the same notebook, so it opened the library this time. Your notes are saved." else "Anotelly closed unexpectedly. Your notes are saved.", "See report") { g.showing = true }
    }
}

@Composable
internal fun CrashDialog(app: AppState) {
    val g = app.crash ?: return; val r = g.last; if (!g.showing || r == null) return
    @Suppress("DEPRECATION") val clip = androidx.compose.ui.platform.LocalClipboardManager.current
    LayerAlertDialog(
        onDismissRequest = { g.showing = false }, title = { Text("What went wrong") },
        text = {
            Column {
                Text("This report was written on this device and was not sent anywhere. It names what the app was doing, never what is in your notes. Copy it if you want to tell somebody about the problem.", style = DsType.body, color = Ds.colors.onSurface)
                SelectionContainer(Modifier.heightIn(max = 320.dp).verticalScroll(rememberScrollState())) { Verbatim(r.text, style = DsType.caption.copy(fontFamily = FontFamily.Monospace, fontSize = 11.sp), color = Ds.colors.onSurfaceMuted) }
            }
        },
        confirmButton = { ConfirmButton(onClick = { clip.setText(AnnotatedString(r.text)); app.message = "The report is copied." }) { Text("Copy") } },
        dismissButton = { TextButton(onClick = { g.delete() }) { Text("Delete") }; TextButton(onClick = { g.showing = false }) { Text("Close") } },
    )
}
