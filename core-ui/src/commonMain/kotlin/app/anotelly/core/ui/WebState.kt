package app.anotelly.core.ui

import androidx.compose.runtime.*
import androidx.compose.ui.Modifier

/** The page shown in the web panel; the platform's browser drives it and is driven by it. */
@Stable
class WebPage {
    var url by mutableStateOf<String?>(null); var title by mutableStateOf(""); var loading by mutableStateOf(false)
    var canBack by mutableStateOf(false); var canForward by mutableStateOf(false)
    /** Set by the platform's browser while it is on screen. */
    var back: () -> Unit = {}; var forward: () -> Unit = {}; var reload: () -> Unit = {}
}

data class WebSite(val name: String, val url: String)
class WebShelf(val name: String, val sites: List<WebSite>)

/** The web panel over the page (docs/features/web-panel.md). UI thread. */
@Stable
class WebState(private val app: AppState) {
    /** The platform's browser; null: sites open in a window of their own ([outside]). */
    var browser: (@Composable (WebPage, Modifier) -> Unit)? = null
    var outside: ((String) -> Unit)? = null
    /** Removes cookies and everything sites keep. */
    var forget: (() -> Unit)? = null
    val page = WebPage()
    var favourites by mutableStateOf<List<WebSite>>(emptyList()); private set
    var history by mutableStateOf<List<WebSite>>(emptyList()); private set

    internal fun loadFrom(fav: String?, past: String?) { favourites = decode(fav); history = decode(past) }
    fun open(text: String) { val u = address(text) ?: return; if (browser == null) { outside?.invoke(u); visited(u, u) } else page.url = u }
    fun home() { page.url = null; page.title = "" }
    fun visited(url: String, title: String) {
        if (safe(url) == null || app.editor?.notebookId?.let { app.vault.isProtected(it) } == true) return
        history = (listOf(WebSite(title.ifBlank { host(url) }.take(120), url)) + history.filter { it.url != url }).take(60); app.settings.saveRaw(PAST, encode(history))
    }
    fun clearHistory() { history = emptyList(); app.settings.saveRaw(PAST, "") }
    fun isFavourite(url: String) = favourites.any { it.url == url }
    fun toggleFavourite(url: String, title: String) { if (safe(url) == null) return; favourites = if (isFavourite(url)) favourites.filter { it.url != url } else (favourites + WebSite(title.ifBlank { host(url) }.take(60), url)).takeLast(40); app.settings.saveRaw(FAV, encode(favourites)) }

    companion object {
        const val FAV = "web.favourites"; const val PAST = "web.history"
        val shelves = listOf(
            WebShelf("Ask an AI", listOf(WebSite("ChatGPT", "https://chatgpt.com/"), WebSite("Claude", "https://claude.ai/new"), WebSite("Gemini", "https://gemini.google.com/app"), WebSite("DeepSeek", "https://chat.deepseek.com/"), WebSite("Perplexity", "https://www.perplexity.ai/"), WebSite("NotebookLM", "https://notebooklm.google.com/"))),
            WebShelf("Study", listOf(WebSite("Wikipedia", "https://www.wikipedia.org/"), WebSite("Khan Academy", "https://www.khanacademy.org/"), WebSite("Google Scholar", "https://scholar.google.com/"), WebSite("PubMed", "https://pubmed.ncbi.nlm.nih.gov/"), WebSite("WolframAlpha", "https://www.wolframalpha.com/"), WebSite("NCERT books", "https://ncert.nic.in/textbook.php"), WebSite("Coursera", "https://www.coursera.org/"), WebSite("GeoGebra", "https://www.geogebra.org/calculator"))),
            WebShelf("Everyday", listOf(WebSite("YouTube", "https://www.youtube.com/"), WebSite("Google Translate", "https://translate.google.com/"), WebSite("Dictionary", "https://dictionary.cambridge.org/"), WebSite("Google", "https://www.google.com/"))),
        )
        /** Only web pages open; anything else could start other programs. */
        fun safe(u: String): String? = u.trim().takeIf { (it.startsWith("https://", true) || it.startsWith("http://", true)) && it.length > 10 && it.none { c -> c.isWhitespace() || c.code < 32 } }
        fun host(u: String) = u.substringAfter("://").substringBefore('/').removePrefix("www.")
        /** What was typed: an address, or words to search for. */
        fun address(text: String): String? {
            val t = text.trim(); if (t.isEmpty()) return null
            safe(t)?.let { return it }
            if ("://" in t.substringBefore(' ') || t.startsWith("javascript:", true) || t.startsWith("data:", true) || t.startsWith("file:", true)) return null
            if (' ' !in t && Regex("[\\w-]+(\\.[\\w-]+)*\\.[a-zA-Z]{2,}(:\\d+)?([/?#].*)?").matches(t)) return "https://$t"
            return "https://www.google.com/search?q=" + buildString { for (b in t.take(300).encodeToByteArray()) { val c = b.toInt().toChar(); if (b > 0 && (c.isLetterOrDigit() || c in "-._~")) append(c) else append('%').append((b.toInt() and 255).toString(16).uppercase().padStart(2, '0')) } }
        }
        internal fun encode(l: List<WebSite>) = l.joinToString("\n") { it.url + "\t" + it.name.replace('\t', ' ').replace('\n', ' ') }
        internal fun decode(t: String?) = t.orEmpty().lines().mapNotNull { x -> val v = x.split('\t'); if (v.size == 2 && safe(v[0]) != null) WebSite(v[1], v[0]) else null }
    }
}
