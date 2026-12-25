package app.anotelly.core.ui

import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import app.anotelly.core.model.PageLink
import app.anotelly.core.model.Rect
import app.anotelly.core.ui.ai.AiScope
import app.anotelly.core.ui.ai.CardText
import app.anotelly.core.ui.ai.addCards
import app.anotelly.core.ui.ai.putText
import kotlinx.serialization.json.*
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi

/** The files of the atlas, as they came with the app. Nothing else can be read through here. */
object AtlasFiles {
    /** Where the atlas lives for the platform's browser. The name cannot exist on the internet, so nothing is ever looked up. */
    const val ORIGIN = "https://atlas.invalid"
    const val HOME = "$ORIGIN/index.html"
    private val path = Regex("([a-z]+/)?[A-Za-z0-9.]+\\.(html|js|css|atm|webp)")
    fun mime(p: String) = when (p.substringAfterLast('.')) { "html" -> "text/html"; "js" -> "text/javascript"; "css" -> "text/css"; "webp" -> "image/webp"; else -> "application/octet-stream" }
    /** The bytes behind [url], or null for everything that is no file of the atlas. */
    fun read(url: String): ByteArray? {
        if (!url.startsWith("$ORIGIN/")) return null
        val p = url.removePrefix("$ORIGIN/").substringBefore('?').substringBefore('#').ifEmpty { "index.html" }
        if (".." in p || !path.matches(p)) return null
        return runCatching { resourceBytes("atlas/$p") }.getOrNull()
    }
}

/** The 3D atlas (docs/features/atlas-3d.md): what it shows, and what it gives to the notes. UI thread. */
@OptIn(ExperimentalEncodingApi::class)
@Stable
class AtlasState(private val app: AppState) {
    /** The platform's view of the atlas page; null where there is none. */
    var view: (@Composable (AtlasState, Modifier) -> Unit)? = null
    /** Says a word aloud where the view cannot do it itself. */
    var speak: ((String) -> Unit)? = null
    /** Set by the platform's view while it is on screen: runs a line of script in the atlas page. */
    var run: ((String) -> Unit)? = null
    /** The atlas page is up and listens. */
    var ready by mutableStateOf(false); private set
    var failed by mutableStateOf(false)
    /** The view stopped while it was open, mostly for want of memory: not a missing web view. */
    var stopped by mutableStateOf(false)
    var light = false; private set
    private var last: JsonObject? = null
    private var wish: JsonObject? = null
    private var words: String? = null
    /** Flashcards made one after another share a page. */
    private var cardPage: String? = null

    internal fun loadFrom(text: String?) { last = text?.let(::parse) }

    /** The view left the screen. */
    fun gone() { run = null; ready = false }
    fun look(light: Boolean) { this.light = light; if (ready) run?.invoke("atlas.light($light)") }
    /** Shows a view that was kept with a picture, looks for [find], or goes on where the student was. */
    fun ask(view: String? = null, find: String? = null) { wish = view?.let(::parse); words = find?.trim()?.take(80)?.ifEmpty { null }; if (ready) hello() }

    private fun hello() {
        val o = buildJsonObject {
            put("light", light); (wish ?: last.takeIf { words == null })?.let { put("view", it) }; words?.let { put("find", it) }
            putJsonObject("can") { put("ai", app.ai.available); put("files", true); put("say", speak != null) }
        }
        wish = null; words = null; run?.invoke("atlas.hello($o)")
    }

    /** What the atlas page says. Only the app's own page can speak here, still nothing in it is trusted. */
    fun hear(text: String) {
        if (text.length > MAX) return
        val o = parse(text, MAX) ?: return; val e = app.editor ?: return
        fun s(k: String) = (o[k] as? JsonPrimitive)?.contentOrNull.orEmpty()
        when (s("t")) {
            "ready" -> { ready = true; hello() }
            "state" -> (o["view"] as? JsonObject)?.takeIf { it.toString().length < MAX_VIEW }?.let { last = it; app.settings.saveRaw(KEY, it.toString()) }
            "close" -> app.shell.atlasOpen = false
            "say" -> speak?.invoke(s("text").take(200))
            "text" -> if (e.putText(s("text"))) app.message = "The text is on your page."
            "picture" -> {
                val bytes = runCatching { Base64.decode(s("png")) }.getOrNull() ?: return; val w = s("w").toIntOrNull() ?: return; val h = s("h").toIntOrNull() ?: return
                if (w !in 1..6000 || h !in 1..6000 || bytes.size < 8 || bytes[1] != 'P'.code.toByte()) return
                app.message = if (e.putModel(PickedImage(bytes, "image/png", w, h), (o["view"] as? JsonObject)?.toString()?.takeIf { it.length < MAX_VIEW })) "The picture is on your page. Its badge opens the 3D view again." else "There is no room for a picture here."
            }
            "cards" -> {
                val l = (o["cards"] as? JsonArray).orEmpty().mapNotNull { c -> (c as? JsonObject)?.let { CardText((it["front"] as? JsonPrimitive)?.contentOrNull.orEmpty().trim().take(600), (it["back"] as? JsonPrimitive)?.contentOrNull.orEmpty().trim().take(1500)) } }.filter { it.front.isNotEmpty() && it.back.isNotEmpty() }.take(20)
                if (l.isEmpty()) return
                cardPage = e.addCards(l, cardPage, "Flashcards from the 3D atlas"); app.message = if (l.size == 1) "The flashcard is in your notebook." else "${l.size} flashcards are in your notebook."
            }
            "ask" -> {
                if (!app.ai.available) return
                val part = s("part").take(120); if (part.isBlank()) return; val model = s("model").take(80)
                app.shell.aiOpen = true
                if (app.ai.ready) { app.ai.scope = AiScope.Nothing; app.ai.ask(e, "Explain: $part", "I am looking at a 3D model (${model.ifBlank { "anatomy" }}). Explain this part to me: $part. What is it, what does it do, what lies around it, and what goes wrong with it?") }
            }
        }
    }

    companion object {
        const val KEY = "atlas"; private const val MAX = 24_000_000; private const val MAX_VIEW = 6000
        private fun parse(t: String, most: Int = MAX_VIEW): JsonObject? = if (t.length > most) null else runCatching { Json.parseToJsonElement(t) as? JsonObject }.getOrNull()
    }
}

/** Puts a picture from the atlas on the page in view; [view] is kept with it, so the picture can open its 3D view again. One undo step. */
internal fun EditorState.putModel(img: PickedImage, view: String?): Boolean {
    val at = placement() ?: return false; val page = state.page(at.id) ?: return false; val before = state.elements(at.id).size
    val k = minOf(page.width * .62f / img.width, page.height * .5f / img.height); val w = img.width * k; val h = img.height * k
    val x = (at.x - w / 2).coerceIn(0f, page.width - w); val y = (at.y - h / 2).coerceIn(0f, page.height - h)
    placePictures(at, listOf(img), Rect(x, y, x + w, y + h), link = view?.let { PageLink.Model(it).encode() })
    return state.elements(at.id).size > before
}
