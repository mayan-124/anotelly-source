package app.anotelly.core.ui.shell

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import app.anotelly.core.model.BrushIds
import app.anotelly.core.model.Checklist
import app.anotelly.core.model.ElementKind
import app.anotelly.core.model.PageElement
import app.anotelly.core.model.TableData
import app.anotelly.core.ui.*
import app.anotelly.core.ui.design.Words

/** What a screen reader says of page [index]: its number, the typed words from top to bottom, what pictures are called, and whether there is handwriting. */
internal fun pageInWords(editor: EditorState, index: Int): String {
    val page = editor.pages.getOrNull(index) ?: return ""
    val out = ArrayList<String>(); out += Words.say("Page ${index + 1} of ${editor.pages.size}")
    fun say(e: PageElement): String? = when (e.type) {
        ElementKind.Text -> e.text?.takeIf { it.isNotBlank() }?.let { t ->
            if (e.list != Checklist.LIST) t else Checklist.words(t).split('\n').zip(Checklist.done(t).toList()).joinToString(", ") { (w, done) -> if (done) w + " (" + Words.say("Done") + ")" else w }
        }
        ElementKind.InkText -> e.text
        ElementKind.Table -> TableData.of(e)?.toText(' ')
        ElementKind.Image -> e.alt?.takeIf { it.isNotBlank() }?.let { Words.say("Picture") + ": " + it } ?: Words.say("Picture")
        ElementKind.Bookmark -> Words.say("Bookmark")
        else -> null
    }
    // Words in a font stand one by one: those on one line are said together.
    val rows = editor.state.drawnElements(page.id).mapNotNull { e -> say(e)?.trim()?.takeIf { it.isNotEmpty() }?.let { e to it } }.sortedWith(compareBy({ (it.first.y / 14f).toInt() }, { it.first.x }))
    var last: PageElement? = null; val line = StringBuilder()
    for ((e, t) in rows) { val same = last?.type == ElementKind.InkText && e.type == ElementKind.InkText && kotlin.math.abs(last.y - e.y) < 14f; if (line.isNotEmpty()) line.append(if (same) " " else ". "); line.append(t.replace('\n', ' ')); last = e }
    if (line.isNotEmpty()) out += line.toString()
    if (editor.state.isLoaded(page.id) && editor.state.visibleStrokes(page.id).isNotEmpty()) out += Words.say("There is handwriting on this page.")
    if (out.size == 1) out += Words.say("Empty")
    return out.joinToString(". ").take(4000)
}

/** The page as a screen reader meets it, under the controls that lie on it. Nothing is drawn and no touch is taken. */
@Composable
internal fun BoxScope.PageReader(ctx: ShellContext) {
    val editor = ctx.editor; val vp = editor.viewport
    Box(Modifier.matchParentSize().semantics {
        editor.version; val at = vp.currentPage
        contentDescription = pageInWords(editor, at)
        customActions = listOfNotNull(
            CustomAccessibilityAction(Words.say("Next page")) { editor.runCommand(ViewCommand.NextPage); true }.takeIf { at < editor.pages.size - 1 },
            CustomAccessibilityAction(Words.say("Previous page")) { editor.runCommand(ViewCommand.PreviousPage); true }.takeIf { at > 0 },
            CustomAccessibilityAction(Words.say("Read the handwriting")) { readAloud(ctx, at); true },
        )
    })
}

/** Reads the handwriting of page [index] and says it as a message, which screen readers speak. */
internal fun readAloud(ctx: ShellContext, index: Int) {
    val app = ctx.app; val page = ctx.editor.pages.getOrNull(index) ?: return
    app.launch {
        ctx.editor.loadPages(listOf(page.id))
        val ink = ctx.editor.state.visibleStrokes(page.id).filter { it.brush.brushId != BrushIds.HIGHLIGHTER }
        if (ink.isEmpty()) { app.message = "There is no handwriting on this page."; return@launch }
        val lines = app.readLines(ink)
        app.message = if (lines == null) "Handwriting cannot be read on this device yet." else lines.sortedBy { it.first.top }.joinToString(". ") { it.second }.take(900).ifBlank { "No words were recognised." }
    }
}
