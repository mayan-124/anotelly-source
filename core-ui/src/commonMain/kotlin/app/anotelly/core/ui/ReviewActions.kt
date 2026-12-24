package app.anotelly.core.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import app.anotelly.core.ui.design.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.anotelly.core.model.*
import app.anotelly.core.model.oplog.Operation
import app.anotelly.core.model.oplog.HistoryKind
import app.anotelly.core.ui.design.*

internal fun EditorState.currentInk(request: BeautifyRequest.Ink): Boolean {
    val live = state.visibleStrokes(request.pageId).associateBy { it.id }
    return request.strokes.all { live[it.id] == it }
}

internal fun Stage.Review.acceptedText(): String {
    var i = 0
    return lines.map { line ->
        line.words.mapNotNull {
            val word = words[i++]
            word.text.trim().takeUnless { word.keepInk || it.isBlank() }
        }.joinToString(" ")
    }.filter { it.isNotBlank() }.joinToString("\n")
}

/** An inktext needs live backing strokes. Link a translated clone, never the originals. */
internal fun EditorState.keepBoth(request: BeautifyRequest.Ink, words: List<InkTextWord>): Boolean {
    val id = request.pageId
    val page = pages.firstOrNull { it.id == id } ?: return false
    if (page.pdfPageIndex != null || page.background != null || words.isEmpty() || !currentInk(request)) return false
    val ids = words.flatMapTo(mutableSetOf()) { it.element.strokeIds.orEmpty() }
    val originals = request.strokes.filter { it.id in ids }
    if (originals.size != ids.size || ids.isEmpty()) return false
    val block = union(originals.map { it.bounds() } + words.map { it.element.bounds }) ?: return false
    if (block.left < 0 || block.right > page.width) return false
    val obstacles = (strokes(id).map { it.bounds() } + elements(id).map { it.bounds }).sortedBy { it.top }
    var top = request.strokes.maxOf { it.bounds().bottom } + 8f
    for (box in obstacles) {
        if (box.top > top + block.height) break
        if (box.right >= block.left && box.left <= block.right && box.bottom >= top) top = box.bottom + 8f
    }
    if (top + block.height > page.height) return false
    val delta = Affine.translate(0f, top - block.top)
    val copies = originals.associate { it.id to it.transformed(delta, newId()) }
    val ops = mutableListOf<Operation>()
    copies.values.forEach { ops += Operation.AddStroke(id, it) }
    for (word in words) {
        val element = word.element.transformed(delta).copy(
            strokeIds = word.element.strokeIds.orEmpty().map { copies.getValue(it).id },
        )
        ops += Operation.PutAsset(word.asset)
        ops += Operation.PutElement(id, element)
    }
    perform(ops, HistoryKind.Text, "Keep ink and text")
    selection = Selection(id, emptySet(), words.map { it.element.id }.toSet())
    return true
}

@Composable
internal fun ReviewActions(app: AppState, editor: EditorState, request: BeautifyRequest.Ink,
    conversion: Conversion, review: Stage.Review, height: Dp, close: () -> Unit) {
    var message by remember(request) { mutableStateOf("") }
    val words = conversion.converted
    val text = review.acceptedText()
    @Composable fun preview(original: Boolean) {
        Text(if (original) "Handwriting" else "Typed", style = DsType.body)
        BeautifyPreview(editor, request, words, height, original)
    }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        if (maxWidth >= 320.dp) Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Column(Modifier.weight(1f)) { preview(true) }
            Column(Modifier.weight(1f)) { preview(false) }
        } else Column { preview(true); preview(false) }
    }
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        DsButton("Keep both", {
            if (editor.keepBoth(request, words)) close()
            else message = "Use a plain page with space below the selected ink."
        }, enabled = words.isNotEmpty())
        DsButton("Copy text", {
            editor.textClipboard?.invoke(text)
            message = "Copied"
        }, enabled = text.isNotEmpty() && editor.textClipboard != null)
    }
    if (message.isNotEmpty()) Text(message)
    val languages = app.recognizer?.languages.orEmpty()
    if (languages.size > 1) Row(Modifier.horizontalScroll(rememberScrollState())) {
        for (language in languages) DsChip(language.label, conversion.language == language.tag, {
            app.handwriting.update(app.handwriting.config.copy(language = language.tag))
        })
    }
}
