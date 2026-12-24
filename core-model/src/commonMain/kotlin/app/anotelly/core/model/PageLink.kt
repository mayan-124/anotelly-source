package app.anotelly.core.model

/** Where a link on a page element goes (docs/features/links-and-outline.md), stored as text in [PageElement.link]. */
sealed interface PageLink {
    /** A page of the same notebook, by id, so it follows the page when pages move. */
    data class Page(val pageId: String) : PageLink
    data class Notebook(val notebookId: String) : PageLink
    data class Web(val url: String) : PageLink
    /** A view of the 3D atlas ([view]: its settings as JSON). Versions without the atlas show the picture without a badge. */
    data class Model(val view: String) : PageLink

    fun encode(): String = when (this) {
        is Page -> "page:$pageId"
        is Notebook -> "book:$notebookId"
        is Web -> url
        is Model -> "model:$view"
    }

    companion object {
        private const val MAX_URL = 2000
        private const val MAX_VIEW = 6000
        private val address = Regex("(?i)\\b(?:https?://|www\\.)[^\\s<>\"']+")

        /** Null for anything this version cannot open. Only web and mail addresses count as outside links: a file can hold any text. */
        fun decode(text: String?): PageLink? {
            val t = text?.trim().orEmpty()
            return when {
                t.startsWith("page:") -> t.removePrefix("page:").takeIf { it.isNotEmpty() }?.let(::Page)
                t.startsWith("book:") -> t.removePrefix("book:").takeIf { it.isNotEmpty() }?.let(::Notebook)
                t.startsWith("model:") -> t.removePrefix("model:").takeIf { it.startsWith('{') && it.length <= MAX_VIEW }?.let(::Model)
                else -> web(t)
            }
        }

        /** What a user typed as an address, completed ("example.org" is https), or null when it is not one we open. */
        fun web(typed: String): Web? {
            val t = typed.trim()
            if (t.isEmpty() || t.length > MAX_URL || t.any { it.isWhitespace() || it.code < 32 }) return null
            val scheme = Regex("^[A-Za-z][A-Za-z0-9+.-]*:").find(t)?.value?.lowercase()
            val full = when {
                scheme == "http:" || scheme == "https:" -> t.takeIf { it.substringAfter(':').startsWith("//") }
                scheme == "mailto:" -> return if ('@' in t) Web(t) else null
                // "example.org:8080" looks like a scheme; anything else with one (file:, javascript:, intent:) is refused.
                scheme != null && !Regex("^[^/:]+\\.[^/:]+:\\d+(/.*)?$").matches(t) -> null
                '@' in t && '/' !in t && '.' in t.substringAfter('@') -> return Web("mailto:$t")
                else -> "https://$t"
            } ?: return null
            val host = full.substringAfter("//").substringBefore('/').substringBefore('?').substringBefore('#')
            if ('@' in host || '.' !in host && !host.startsWith("localhost") || host.startsWith(".")) return null
            return Web(full)
        }

        /** The first web address inside [text], without a full stop or bracket that ends the sentence. */
        fun firstIn(text: String): Web? = address.find(text)?.value?.trimEnd('.', ',', ';', ':', '!', '?', ')', ']')?.let(::web)
    }
}

/** One line of the outline made from the headings on the pages. [level] is 0 for a title. */
class HeadingRow(val pageId: String, val pageIndex: Int, val elementId: String, val title: String, val level: Int, val y: Float)

/** Every heading, by page and then from top to bottom. */
fun NotebookState.headings(): List<HeadingRow> = pages.flatMapIndexed { i, p ->
    elements(p.id).filter { it.heading != null && !it.text.isNullOrBlank() && (it.type == ElementKind.Text || it.type == ElementKind.InkHeading && InkHeadings.isAlive(this, p.id, it)) }
        .sortedWith(compareBy<PageElement> { it.y }.thenBy { it.x })
        .map { e -> HeadingRow(p.id, i, e.id, (if (e.list == Checklist.LIST) Checklist.words(e.text!!) else e.text!!).replace('\n', ' ').trim().take(120), (e.heading!! - 1).coerceIn(0, 2), e.y) }
}
