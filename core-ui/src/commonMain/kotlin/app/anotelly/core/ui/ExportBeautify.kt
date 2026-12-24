package app.anotelly.core.ui

import app.anotelly.core.ink.recognition.HandwritingReader
import app.anotelly.core.ink.recognition.HandwritingRecognizer
import app.anotelly.core.ink.recognition.InkSegmenter
import app.anotelly.core.ink.recognition.ModelState
import app.anotelly.core.model.BrushIds
import app.anotelly.core.model.NotebookState
import app.anotelly.core.model.copy
import app.anotelly.core.model.oplog.Operation
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/** What an export with converted handwriting did. */
class BeautifiedExport(val state: NotebookState, val wordsConverted: Int, val wordsKept: Int)

/**
 * A copy of [state] with the handwriting of every page typeset like Beautify does it, for an
 * export. The notebook itself is not changed: the copy's strokes stay but are hidden under the
 * typeset words, exactly as after "Convert to text". Highlighter strokes, numbers and symbols
 * and anything the engine cannot read stay as ink. [onProgress] gets (words read, words found).
 *
 * Returns null when the recogniser has no model for the language yet.
 */
suspend fun beautifiedCopy(
    state: NotebookState,
    recognizer: HandwritingRecognizer,
    config: HandwritingConfig,
    language: String,
    reading: app.anotelly.core.ink.recognition.ReadingOptions,
    typeset: app.anotelly.core.ink.recognition.TypesetOptions,
    reader: app.anotelly.core.ink.recognition.InkReader? = null, second: (suspend (List<app.anotelly.core.model.Stroke>, String) -> List<String>)? = null,
    onProgress: (done: Int, total: Int) -> Unit = { _, _ -> },
): BeautifiedExport? = withContext(Dispatchers.Default) {
    if (reader == null && recognizer.modelState(language) != ModelState.Ready) return@withContext null
    val copy = state.copy()
    // Segment every page first, so progress knows its total.
    val perPage = copy.pages.map { page ->
        val ink = copy.visibleStrokes(page.id).filter { it.brush.brushId != BrushIds.HIGHLIGHTER && it.points.size > 0 }
        page to if (ink.isEmpty()) emptyList() else InkSegmenter.segment(ink, reading.gapShare, reading.pauseMs)
    }
    val total = perPage.sumOf { (_, lines) -> lines.sumOf { it.words.size } }
    var base = 0
    var converted = 0
    var kept = 0
    for ((page, lines) in perPage) {
        if (lines.isEmpty()) continue
        ensureActive()
        val offset = base
        val read = HandwritingReader.read(recognizer, lines, reading, reader, second) { done, _ -> onProgress(offset + done, total) }
        base += lines.sumOf { it.words.size }
        val words = read.flatMap { it.words }.map { ReviewedWord(it.text.takeUnless { _ -> it.keepInk }, it.alternates) }
        kept += read.sumOf { l -> l.words.count { it.keepInk } }
        val set = typesetWords(read, words, config.font, typeset, language, page.width)
        for (w in set) {
            // A word whose strokes are gone cannot be typeset over them.
            if (w.element.strokeIds.orEmpty().any { copy.stroke(page.id, it) == null }) continue
            copy.apply(Operation.PutAsset(w.asset))
            copy.apply(Operation.PutElement(page.id, w.element))
            converted++
        }
    }
    onProgress(total, total)
    BeautifiedExport(copy, converted, kept)
}

/**
 * The Export button's "convert handwriting" step: reads the open notebook's handwriting and sets
 * [AppState.exportStateOverride] to the converted copy, which the platform's PDF and PNG export
 * use instead of the stored notebook. Shows progress in the app's message line. Returns whether
 * the export can go on.
 */
suspend fun EditorState.prepareBeautifiedExport(app: AppState, source: NotebookState = state): Boolean {
    val recognizer = app.recognizer
    if (recognizer == null) { app.message = "Reading handwriting is not available on this device."; return false }
    session.flush()
    val language = app.handwriting.language()
    val result = beautifiedCopy(
        source, recognizer, app.handwriting.config, language, app.handwriting.readingOptions(), app.handwriting.typesetOptions(),
        if (app.reader.reads(language)) app.reader.get() else null, app.reader.second(),
    ) { done, total -> app.message = "Converting handwriting… $done of $total words" }
    if (result == null) {
        app.message = "Download the handwriting language in Beautify first (select some writing, then Beautify)."
        return false
    }
    app.exportStateOverride = result.state
    app.message = "Converted ${result.wordsConverted} words (${result.wordsKept} left as ink). Exporting…"
    return true
}
