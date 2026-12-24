package app.anotelly.core.ui

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.anotelly.core.ink.recognition.ReadingOptions
import app.anotelly.core.ink.recognition.TypesetOptions
import app.anotelly.core.ink.recognition.defaultLanguage
import app.anotelly.core.model.BrushIds
import app.anotelly.core.model.ElementKind
import app.anotelly.core.model.PageElement
import app.anotelly.core.model.Stroke

/** What the Beautify settings hold. */
data class HandwritingConfig(
    /** Empty: follow the device language. */
    val language: String = "",
    val font: BeautifyFont = BeautifyFont.Regular,
    val unifySize: Boolean = true,
    /** 0 = as written, 1 = straight and even. */
    val snapping: Float = 0.5f,
    val keepNumbers: Boolean = true,
    val gapShare: Float = 0.9f,
    val pauseMs: Int = 400,
    val dictionary: List<String> = emptyList(),
    /** Beautify while writing: each word changes when the pen goes on to the next. */
    val live: Boolean = false,
    val liveCare: LiveCare = LiveCare.Normal,
    /** How long the pen rests before the last word changes too. */
    val liveWait: Int = 1200,
    val liveNumbers: Boolean = true,
    /** Words the user corrects are added to their words. */
    val learn: Boolean = true,
    /** The chosen [ReaderModel]; empty: the first one. */
    val reader: String = "",
    /** The reader gets used to the user's hand ([HandState]). */
    val adapt: Boolean = true,
) {
    /** One `key=value` per line; the user's words come last, one per line. */
    fun encode(): String = buildString {
        appendLine("language=$language")
        appendLine("font=${font.id}")
        appendLine("unifySize=$unifySize")
        appendLine("snapping=$snapping")
        appendLine("keepNumbers=$keepNumbers")
        appendLine("gapShare=$gapShare")
        appendLine("pauseMs=$pauseMs")
        appendLine("live=$live")
        appendLine("liveCare=${liveCare.name}")
        appendLine("liveWait=$liveWait")
        appendLine("liveNumbers=$liveNumbers")
        appendLine("learn=$learn")
        if (reader.isNotEmpty()) appendLine("reader=$reader")
        appendLine("adapt=$adapt")
        for (w in dictionary) appendLine("word=$w")
    }

    companion object {
        val GAP_RANGE = 0.2f..1.2f
        val PAUSE_RANGE = 150..1000
        val WAIT_RANGE = 400..4000
        const val MAX_WORDS = 500

        fun decode(text: String?): HandwritingConfig {
            val d = HandwritingConfig()
            if (text == null) return d
            val pairs = text.lines().mapNotNull { line -> line.indexOf('=').takeIf { it > 0 }?.let { line.substring(0, it) to line.substring(it + 1) } }
            val v = pairs.toMap()
            fun float(key: String, range: ClosedFloatingPointRange<Float>, or: Float) =
                v[key]?.toFloatOrNull()?.takeIf { it.isFinite() }?.coerceIn(range.start, range.endInclusive) ?: or
            return HandwritingConfig(
                language = v["language"].orEmpty(),
                font = BeautifyFont.fromId(v["font"]),
                unifySize = v["unifySize"] != "false",
                snapping = float("snapping", 0f..1f, d.snapping),
                keepNumbers = v["keepNumbers"] != "false",
                gapShare = float("gapShare", GAP_RANGE, d.gapShare),
                pauseMs = v["pauseMs"]?.toIntOrNull()?.coerceIn(PAUSE_RANGE.first, PAUSE_RANGE.last) ?: d.pauseMs,
                dictionary = pairs.filter { it.first == "word" && it.second.isNotBlank() }.map { it.second }.take(MAX_WORDS),
                live = v["live"] == "true",
                liveCare = LiveCare.entries.firstOrNull { it.name == v["liveCare"] } ?: d.liveCare,
                liveWait = v["liveWait"]?.toIntOrNull()?.coerceIn(WAIT_RANGE.first, WAIT_RANGE.last) ?: d.liveWait,
                liveNumbers = v["liveNumbers"] != "false",
                learn = v["learn"] != "false",
                reader = v["reader"].orEmpty(),
                adapt = v["adapt"] != "false",
            )
        }
    }
}

/** The saved Beautify settings. UI thread. */
@Stable
class HandwritingSettings(private val app: AppState) {
    var config by mutableStateOf(HandwritingConfig())
        private set

    internal fun loadFrom(value: String?) { config = HandwritingConfig.decode(value) }

    fun update(c: HandwritingConfig) {
        if (c == config) return
        config = c
        app.settings.saveRaw(KEY, c.encode())
    }

    fun addWord(word: String) {
        val clean = word.trim()
        if (clean.isEmpty() || clean.any { it.isWhitespace() } || config.dictionary.any { it == clean }) return
        update(config.copy(dictionary = (config.dictionary + clean).takeLast(HandwritingConfig.MAX_WORDS)))
    }

    fun removeWord(word: String) = update(config.copy(dictionary = config.dictionary - word))

    /** The language to read with: the chosen one, else the device's. */
    fun language(): String {
        val available = app.recognizer?.languages.orEmpty()
        return config.language.takeIf { chosen -> available.any { it.tag == chosen } }
            ?: defaultLanguage(available, androidx.compose.ui.text.intl.Locale.current.toLanguageTag())
    }

    fun readingOptions() = ReadingOptions(language(), config.dictionary, config.keepNumbers, config.gapShare, config.pauseMs)

    fun typesetOptions() = TypesetOptions(config.unifySize, config.snapping)

    companion object {
        const val KEY = "handwriting"
    }
}

/** What the review sheet was opened for. */
sealed interface BeautifyRequest {
    val pageId: String

    /** Ink to convert. */
    data class Ink(override val pageId: String, val strokes: List<Stroke>) : BeautifyRequest

    /** A converted word to retype. */
    data class Retype(override val pageId: String, val element: PageElement) : BeautifyRequest
}

/**
 * The ink of the selection that can be converted: highlighter is left alone, and a stroke the
 * lasso cuts counts when most of it is inside.
 */
fun EditorState.convertibleInk(): List<Stroke> {
    val s = liveSelection() ?: return emptyList()
    val mostlyInside = s.splits.filter { split ->
        val inside = split.inside.sumOf { it.points.size }
        inside * 2 > inside + split.outside.sumOf { it.points.size }
    }.mapTo(HashSet()) { it.originalId }
    val ids = s.strokeIds + mostlyInside
    return strokes(s.pageId).filter { it.id in ids && it.brush.brushId != BrushIds.HIGHLIGHTER }
}

fun EditorState.hasConvertibleInk(): Boolean = convertibleInk().isNotEmpty()

fun EditorState.selectedInkText(): List<PageElement> {
    val s = liveSelection() ?: return emptyList()
    return s.elementIds.mapNotNull { state.element(s.pageId, it) }.filter { it.type == ElementKind.InkText }
}

fun EditorState.requestBeautify() {
    val pageId = liveSelection()?.pageId ?: return
    val ink = convertibleInk()
    if (ink.isNotEmpty()) {
        val request = BeautifyRequest.Ink(pageId, ink)
        if (sampleReview?.invoke(request) != true) beautifyRequest = request
    }
}

fun EditorState.requestRetype() {
    val pageId = liveSelection()?.pageId ?: return
    selectedInkText().singleOrNull()?.let { beautifyRequest = BeautifyRequest.Retype(pageId, it) }
}
