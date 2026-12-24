package app.anotelly.core.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.anotelly.core.ink.recognition.HandwritingReader
import app.anotelly.core.ink.recognition.HandwritingRecognizer
import app.anotelly.core.ink.recognition.InkSegmenter
import app.anotelly.core.ink.recognition.LineReading
import app.anotelly.core.ink.recognition.ModelState
import app.anotelly.core.model.Rect
import app.anotelly.core.model.union
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.min

/** One word being reviewed. */
internal class WordState(initial: String, val alternates: List<String>, keep: Boolean, /** The reader is not sure. */ val check: Boolean = false, /** Its ink, and what was read. */ val ink: List<app.anotelly.core.model.Stroke> = emptyList(), private val sure: Float = 0f) {
    private val read = initial
    /** What the user let stand or put right shows how they write. */
    fun teach(app: AppState) { if (!keepInk && ink.isNotEmpty() && (text.trim() != read || sure >= LiveBeautify.LEARN)) app.hand.learn(text, ink, taught = text.trim() != read) }

    var text by mutableStateOf(initial)
    var keepInk by mutableStateOf(keep)
}

internal sealed interface Stage {
    data object Checking : Stage
    data class NeedsModel(val error: String? = null) : Stage
    data object Downloading : Stage
    data class Reading(val done: Int, val total: Int) : Stage
    data class Review(val lines: List<LineReading>, val words: List<WordState>) : Stage
    data class Failed(val message: String) : Stage
}

/** Reading one selection of ink: where it has got to, and the words as they would be typeset now. */
internal class Conversion(val stage: Stage, val converted: List<InkTextWord>, val language: String, val download: () -> Unit, val retry: () -> Unit)

/** Segments and reads the ink of [request] for the review sheet. */
@Composable
internal fun rememberConversion(app: AppState, editor: EditorState, request: BeautifyRequest.Ink, recognizer: HandwritingRecognizer): Conversion {
    val settings = app.handwriting
    var stage by remember(request) { mutableStateOf<Stage>(Stage.Checking) }
    var attempt by remember(request) { mutableIntStateOf(0) }
    var wantDownload by remember(request) { mutableStateOf(false) }
    val language = settings.language()

    LaunchedEffect(request, language, attempt) {
        stage = Stage.Checking
        try {
            if (wantDownload) {
                wantDownload = false
                stage = Stage.Downloading
                recognizer.download(language)
            }
            val own = if (app.reader.reads(language)) app.reader.get() else null
            val second = app.reader.second()
            when (val model = if (own != null) ModelState.Ready else recognizer.modelState(language)) {
                ModelState.Missing -> stage = Stage.NeedsModel()
                ModelState.Downloading -> stage = Stage.Failed("The language model is still downloading. Try again in a moment.")
                is ModelState.Unavailable -> stage = Stage.Failed(model.reason)
                ModelState.Ready -> {
                    val options = settings.readingOptions()
                    val lines = withContext(Dispatchers.Default) { InkSegmenter.segment(request.strokes, options.gapShare, options.pauseMs) }
                    stage = Stage.Reading(0, lines.sumOf { it.words.size })
                    val read = withContext(Dispatchers.Default) { HandwritingReader.read(recognizer, lines, options, own, second) { done, total -> app.appScope.launch { if (stage is Stage.Reading) stage = Stage.Reading(done, total) } } }
                    val words = read.flatMap { it.words }.map { WordState(it.text, it.alternates, it.keepInk, check = (it.sure ?: 1f) < 0.8f, ink = it.word.strokes, sure = it.sure ?: 0f) }
                    stage = Stage.Review(read, words)
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val message = e.message ?: e.toString()
            stage = if (stage == Stage.Downloading) Stage.NeedsModel(message) else Stage.Failed(message)
        }
    }

    val review = stage as? Stage.Review
    val config = settings.config
    val converted = review?.let { r ->
        val reviewed = r.words.map { ReviewedWord(it.text.takeUnless { _ -> it.keepInk }, it.alternates) }
        val pageWidth = editor.pages.firstOrNull { it.id == request.pageId }?.width ?: Float.POSITIVE_INFINITY
        typesetWords(r.lines, reviewed, config.font, settings.typesetOptions(), language, pageWidth)
    }.orEmpty()
    return Conversion(stage, converted, language, download = { wantDownload = true; attempt++ }, retry = { attempt++ })
}

/** The selected part of the page as it will look after Apply. */
@Composable
internal fun BeautifyPreview(editor: EditorState, request: BeautifyRequest.Ink, converted: List<InkTextWord>, height: Dp = 150.dp, original: Boolean = false) {
    val paper = LocalPaperColors.current
    val stamps = LocalStampPainter.current
    val area: Rect = union(request.strokes.map { it.bounds() } + converted.map { it.element.bounds })?.inflate(8f) ?: return
    Canvas(Modifier.fillMaxWidth().height(height).clipToBounds().background(paper.paper)) {
        val scale = min(min(size.width / area.width, size.height / area.height), 4f * density)
        val left = (size.width - area.width * scale) / 2 - area.left * scale
        val top = (size.height - area.height * scale) / 2 - area.top * scale
        val shown = if (original) emptyList() else converted
        val covered = shown.flatMapTo(HashSet()) { it.element.strokeIds.orEmpty() } + editor.state.coveredStrokeIds(request.pageId)
        withTransform({ translate(left, top); scale(scale, scale, Offset.Zero) }) {
            for (stroke in editor.strokes(request.pageId)) {
                if (stroke.id !in covered && stroke.bounds().intersects(area)) drawModelStroke(stroke, stamps)
            }
            for (w in shown) drawInkText(w.element, w.asset)
        }
    }
}

internal fun languageLabel(recognizer: HandwritingRecognizer, tag: String) =
    recognizer.languages.firstOrNull { it.tag == tag }?.label ?: tag
