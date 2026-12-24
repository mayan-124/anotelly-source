package app.anotelly.core.ui

import app.anotelly.core.ui.design.FilterChip
import app.anotelly.core.ui.design.DsIcon
import app.anotelly.core.ui.design.DsLabel
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.InputChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import app.anotelly.core.ui.design.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.anotelly.core.ink.recognition.HandwritingRecognizer
import app.anotelly.core.ink.recognition.ModelState
import kotlin.math.roundToInt

@Composable
private fun Detail(text: String) =
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

@Composable
internal fun HandwritingSettingsSection(app: AppState) {
    val recognizer = app.recognizer ?: return
    val settings = app.handwriting
    val config = settings.config
    val language = settings.language()

    Detail("Select handwriting with the Lasso and tap Beautify. You check the words first, and your ink is kept underneath.")

    LiveSettings(app)
    ReaderChoice(app)
    HandChoice(app)

    Label("Language")
    var languagesOpen by remember { mutableStateOf(false) }
    Box {
        OutlinedButton(onClick = { languagesOpen = true }) { DsLabel(languageLabel(recognizer, language), trailing = DsIcon.ChevronDown) }
        DropdownMenu(expanded = languagesOpen, onDismissRequest = { languagesOpen = false }) {
            for (l in recognizer.languages) DropdownMenuItem(
                text = { Text(l.label) },
                onClick = { settings.update(config.copy(language = l.tag)); languagesOpen = false },
            )
        }
    }
    ModelRow(app, recognizer, language)

    Label("Font")
    FontPicker(app)
    SwitchRow("Same size along a line", "Words on one line share one letter size.", config.unifySize) {
        settings.update(config.copy(unifySize = it))
    }
    Label("Snapping: ${(config.snapping * 100).roundToInt()}%")
    Detail("0% keeps each word where and as wide as you wrote it; 100% makes straight, evenly spaced lines.")
    Slider(config.snapping, { settings.update(config.copy(snapping = it)) })
    SwitchRow("Keep numbers and symbols as ink", "Words with no letters are left as written. You can still convert one in the review.", config.keepNumbers) {
        settings.update(config.copy(keepNumbers = it))
    }

    Label("My words")
    Detail("Names and terms you write often. They are preferred when the recogniser is unsure.")
    var word by remember { mutableStateOf("") }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(word, { word = it }, singleLine = true, modifier = Modifier.leavesWithKeyboard().weight(1f), placeholder = { Text("One word") })
        TextButton(onClick = { settings.addWord(word); word = "" }, enabled = word.trim().isNotEmpty() && word.trim().none { it.isWhitespace() }) { Text("Add") }
    }
    if (config.dictionary.isNotEmpty()) {
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for (w in config.dictionary) InputChip(false, { settings.removeWord(w) }, label = { DsLabel(w, trailing = DsIcon.Close) })
        }
    }

    var advanced by remember { mutableStateOf(false) }
    TextButton(onClick = { advanced = !advanced }) { DsLabel("Advanced", trailing = if (advanced) DsIcon.ChevronUp else DsIcon.ChevronDown) }
    if (advanced) {
        Label("Gap between words: ${(config.gapShare * 100).roundToInt()}% of the letter height")
        Detail("Raise it if one word comes out in pieces; lower it if two words run together.")
        Slider(config.gapShare, { settings.update(config.copy(gapShare = it)) }, valueRange = HandwritingConfig.GAP_RANGE)
        Label("Pause that suggests a new word: ${config.pauseMs} ms")
        Detail("Pausing longer than this lets a smaller gap separate words.")
        val range = HandwritingConfig.PAUSE_RANGE
        Slider(config.pauseMs.toFloat(), { settings.update(config.copy(pauseMs = it.roundToInt())) }, valueRange = range.first.toFloat()..range.last.toFloat())
        TextButton(onClick = {
            val d = HandwritingConfig()
            settings.update(config.copy(gapShare = d.gapShare, pauseMs = d.pauseMs))
        }) { Text("Reset word splitting") }
    }

    if (recognizer.downloadable) {
        Label("About Google ML Kit")
        Detail(
            "Handwriting is read on this device by Google's ML Kit; your ink and text are not sent anywhere. ML Kit " +
                "itself contacts Google to download language models and sends performance and usage metrics, including " +
                "the languages you use, device and app details and an installation identifier. It starts only once you " +
                "open Beautify or this settings section.",
        )
    } else {
        Detail("Handwriting is read by the recogniser built into Windows, on this PC.")
    }
}

/** Downloaded state of the chosen language's model, with download and remove. */
@Composable
private fun ModelRow(app: AppState, recognizer: HandwritingRecognizer, language: String) {
    var state by remember(language) { mutableStateOf<ModelState?>(null) }
    var error by remember(language) { mutableStateOf<String?>(null) }
    var refresh by remember { mutableIntStateOf(0) }
    LaunchedEffect(language, refresh) {
        state = runCatching { recognizer.modelState(language) }.getOrElse { ModelState.Unavailable(it.message ?: it.toString()) }
    }
    // The download runs on the app's scope, so leaving the screen does not stop it.
    fun run(busy: ModelState, work: suspend () -> Unit) {
        state = busy
        error = null
        app.launch {
            runCatching { work() }.onFailure { error = it.message }
            refresh++
        }
    }
    when (val s = state) {
        null -> Unit
        ModelState.Ready -> if (recognizer.downloadable) Row(verticalAlignment = Alignment.CenterVertically) {
            Detail("Model downloaded; works offline.")
            TextButton(onClick = { run(ModelState.Ready) { recognizer.delete(language) } }) { Text("Remove") }
        }
        ModelState.Missing -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { run(ModelState.Downloading) { recognizer.download(language) } }) { Text("Download model (about 25 MB)") }
        }
        ModelState.Downloading -> Column {
            Detail("Downloading the model…")
            LinearProgressIndicator(Modifier.fillMaxWidth())
        }
        is ModelState.Unavailable -> Text(s.reason, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
    }
    error?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
}
