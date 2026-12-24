package app.anotelly.core.ui

import app.anotelly.core.model.*

internal fun pageSelection(input: String, count: Int): Set<Int>? {
    if (count < 1) return null
    if (input.isBlank()) return (1..count).toSet()
    val result = mutableSetOf<Int>()
    for (part in input.split(',')) {
        val ends = part.trim().split('-')
        if (ends.size !in 1..2 || ends.any { it.trim().any { c -> c !in '0'..'9' } }) return null
        val first = ends.first().trim().toIntOrNull() ?: return null
        val last = ends.last().trim().toIntOrNull() ?: return null
        if (first !in 1..count || last !in first..count) return null
        result.addAll(first..last)
    }
    return result
}

/** For rendering only. Keep the source PDF indices and never archive this projection. */
fun NotebookState.exportPages(selection: Set<Int>): NotebookState {
    require(selection.isNotEmpty() && selection.all { it in 1..pages.size })
    val result = NotebookState(meta)
    pages.forEachIndexed { index, p ->
        if (index + 1 in selection) result.restorePage(p, strokes(p.id), elements(p.id))
    }
    assets.values.forEach { result.restoreAsset(it) }
    return result
}

fun NotebookState.reviewedText(): String = pages.joinToString("\n\u000c\n") { page ->
    val items = drawnElements(page.id).filter { it.type == ElementKind.Text || it.type == ElementKind.InkText }
        .filter { !it.text.isNullOrBlank() }.sortedBy { it.bounds.top }
    val lines = mutableListOf<MutableList<PageElement>>()
    for (item in items) {
        val last = lines.lastOrNull()
        val anchor = last?.firstOrNull()
        if (anchor != null && item.bounds.top - anchor.bounds.top <=
            minOf(anchor.bounds.height, item.bounds.height) * 0.6f) last.add(item)
        else lines.add(mutableListOf(item))
    }
    lines.joinToString("\n") { row -> row.sortedBy { it.bounds.left }.joinToString(" ") { if (it.list == app.anotelly.core.model.Checklist.LIST) app.anotelly.core.model.Checklist.plain(it.text.orEmpty()) else it.text.orEmpty() } }
}

enum class OutputAction(val label: String) {
    Print("Print…"), Pdf("Share PDF"), Png("Share PNG"), Text("Share typed text")
}

typealias OutputHandler = (String, OutputAction, Set<Int>?) -> Unit

fun AppState.prepareOutput(id: String, selection: Set<Int>?, deliver: suspend (NotebookState) -> Unit) = launch {
    editor?.takeIf { it.notebookId == id }?.session?.flush()
    val snapshot = onStore {
        val state = load(id).state
        if (selection == null) state else state.exportPages(selection)
    }
    deliver(app.anotelly.core.model.Board.cropped(snapshot))
}

fun printSelection(count: Int, ranges: List<IntRange>, cancelled: () -> Boolean): Set<Int> {
    val result = mutableSetOf<Int>()
    for (i in 0 until count) {
        if (cancelled()) throw kotlinx.coroutines.CancellationException("Printing cancelled")
        if (ranges.any { i in it }) result.add(i + 1)
    }
    return result
}
