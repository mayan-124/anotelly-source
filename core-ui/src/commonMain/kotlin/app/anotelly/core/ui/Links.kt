package app.anotelly.core.ui

import app.anotelly.core.model.ElementKind
import app.anotelly.core.model.PageElement
import app.anotelly.core.model.PageLink

/** Where the reader was before following a link: the way back (docs/features/links-and-outline.md 3). */
class Place(val notebookId: String, val title: String, val pageNumber: Int, val view: ViewMemory?)

/** Kinds of element a link can be put on. */
private val LINKABLE = setOf(ElementKind.Text, ElementKind.Shape, ElementKind.Image, ElementKind.Sticker, ElementKind.Table, ElementKind.Graph)

/** The one element a link would go on: the selection is exactly that element. */
fun EditorState.linkTarget(): PageElement? {
    val s = liveSelection() ?: return null
    if (s.strokeIds.isNotEmpty() || s.splits.isNotEmpty() || s.elementIds.size != 1) return null
    return state.element(s.pageId, s.elementIds.single())?.takeIf { it.type in LINKABLE }
}

/** Gives the selected element a link, or removes it with null (one undo step). */
fun EditorState.setLink(link: PageLink?) {
    val target = linkTarget() ?: return
    editSelectedElements(if (link == null) "Remove link" else "Add link") { if (it.id == target.id) it.copy(link = link?.encode()) else it }
}

/** What a link says about itself, for its badge and for screen readers; null when it points at nothing we can open. */
fun EditorState.describeLink(link: PageLink): String = when (link) {
    is PageLink.Page -> state.pageIndex(link.pageId).let { if (it < 0) "a page that was deleted" else "page ${it + 1}" }
    is PageLink.Notebook -> "another notebook"
    is PageLink.Model -> "3D view"
    is PageLink.Web -> link.url.removePrefix("https://").removePrefix("http://").removePrefix("mailto:").trimEnd('/')
}
