package app.anotelly.core.ui

import app.anotelly.core.ui.design.FilterChip
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import app.anotelly.core.ui.design.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import app.anotelly.core.ink.recognition.ModelState
import app.anotelly.core.model.newId
import app.anotelly.core.storage.RecognitionSample
import app.anotelly.core.storage.RecognitionSamples
import kotlinx.coroutines.*

@Composable
internal fun LabCopyPrompt(app: AppState) {
    Surface(tonalElevation = 2.dp) {
        Row(Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.statusBars).padding(horizontal = 12.dp),
            verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            val prompt = app.labPrompt
            Column(Modifier.weight(1f)) {
                Text(if (prompt.negative) "Non-text · draw this" else "Copy by hand · lasso and choose Beautify",
                    style = MaterialTheme.typography.labelSmall)
                Text(prompt.label, style = MaterialTheme.typography.titleMedium)
            }
            TextButton({ app.labArmed = false }) { Text("Stop recording") }
        }
    }
}

@Composable
internal fun RecognitionLab(app: AppState, files: RecognitionSamples, selection: BeautifyRequest.Ink? = null, close: () -> Unit = {}) {
    val engine = app.recognizer ?: return
    var open by remember { mutableStateOf(false) }
    if (selection == null) OutlinedButton({ open = true }) { Text("Recognition lab") }
    if (!open && selection == null) return
    val options = app.handwriting.readingOptions().copy(dictionary = emptyList())
    val session = app.labSession
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("") }
    var held by remember { mutableStateOf(app.labHeld) }
    var negative by remember { mutableStateOf(app.labPrompt.negative) }
    var label by remember { mutableStateOf(app.labPrompt.label) }
    var index by remember { mutableStateOf(0) }
    val deck = LabPrompts.forSet(held)
    var saved by remember { mutableStateOf(emptyMap<String, RecognitionSample>()) }
    var removing by remember { mutableStateOf<String?>(null) }
    val strokes = selection?.strokes.orEmpty()
    fun choose(position: Int, set: Boolean = held) {
        index = position
        val next = LabPrompts.forSet(set)[position]
        label = next.label
        negative = next.negative
    }
    fun resume(set: Boolean) {
        val position = LabPrompts.resume(set, options.language, saved.values)
        choose(position.coerceAtLeast(0), set)
        if (position < 0) status = "All prompts saved. Choose a prompt to repeat."
    }
    fun dismiss() { open = false; close() }
    fun runTask(action: suspend () -> String) {
        if (busy) return
        busy = true
        status = "Working…"
        scope.launch {
            try {
                status = action()
            } catch (e: CancellationException) {
                throw e
            } catch (_: IllegalArgumentException) {
                status = "Check sample data. Keep repeated labels and each session in one set."
            } catch (_: Exception) {
                status = "Could not complete. Check sample files and installed language."
            } finally {
                busy = false
            }
        }
    }
    LaunchedEffect(files) {
        runTask {
            saved = withContext(Dispatchers.IO) { files.load() }
            if (selection == null && !app.labArmed) resume(held)
            else index = deck.indexOf(app.labPrompt).coerceAtLeast(0)
            status
        }
    }
    Dialog(onDismissRequest = { if (!busy) dismiss() }) {
        Surface(shape = MaterialTheme.shapes.large) {
            Column(Modifier.padding(16.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Recognition lab · ${files.platform} · ${options.language}", style = MaterialTheme.typography.titleMedium)
                Text("Local only · AnotellyRecognition. Use a dummy notebook. Lasso the prompt and choose Beautify (Ctrl+Shift+B).",
                    style = MaterialTheme.typography.bodySmall)
                Row {
                    for (test in listOf(false, true)) {
                        FilterChip(held == test, { held = test; status = ""; resume(test) },
                            label = { Text(if (test) "Held out" else "Tune") },
                            enabled = !busy && !app.labArmed && strokes.isEmpty() && saved.values.none { it.session == session })
                    }
                }
                if (selection == null && !app.labArmed) {
                    Text("Prompt ${index + 1} of ${deck.size} · ${if (negative) "Draw" else "Copy by hand"}")
                    Row {
                        TextButton({ choose(index - 1) }, enabled = !busy && index > 0) { Text("Previous") }
                        TextButton({ choose(index + 1) }, enabled = !busy && index < deck.lastIndex) { Text("Next") }
                    }
                }
                OutlinedTextField(label, { label = it.take(200) }, enabled = !busy, singleLine = true,
                    label = { Text("Write this or edit the label") })
                FilterChip(negative, { negative = !negative }, enabled = !busy,
                    label = { Text("Non-text (diagram, maths, shape)") })
                if (selection == null) {
                    Button({
                        app.labHeld = held
                        app.labPrompt = LabPrompt(label.trim(), negative)
                        app.labArmed = !app.labArmed
                        dismiss()
                    }, enabled = !busy && label.isNotBlank()) {
                        Text(if (app.labArmed) "Stop recording" else "Use Beautify for samples")
                    }
                    TextButton({
                        app.labSession = newId()
                        app.labHeld = held
                        dismiss()
                    }, enabled = !busy && !app.labArmed) { Text("New session") }
                } else {
                    Text("Selected ${strokes.size} stored strokes. Save confirms this label.")
                    app.editor?.let { BeautifyPreview(it, selection, emptyList(), 88.dp) }
                }
                if (selection != null) Row {
                    TextButton({ dismiss() }, enabled = !busy) { Text("Retry") }
                    Button({
                        val sample = RecognitionSample(session, held, options.language, label, negative, strokes.toList())
                        runTask {
                            withContext(Dispatchers.IO) { files.save(sample) }
                            val next = LabPrompts.resume(held, options.language, saved.values + sample, index + 1)
                            if (next >= 0) app.labPrompt = deck[next] else app.labArmed = false
                            app.message = if (next >= 0) "Sample saved locally" else "All prompts saved"
                            dismiss()
                            "Saved"
                        }
                    }, enabled = !busy && label.isNotBlank() && strokes.isNotEmpty()) { Text("Save") }
                }
                if (selection != null) {
                    if (status.isNotBlank()) Text(status)
                    return@Column
                }
                val cohort = saved.filterValues { it.heldOut == held && it.language == options.language }
                OutlinedButton({
                    runTask {
                        withContext(Dispatchers.Default) {
                            if (engine.modelState(options.language) != ModelState.Ready) "Language unavailable"
                            else scoreSamples(engine, options, cohort.values.toList()).toString()
                        }
                    }
                }, enabled = !busy && cohort.isNotEmpty()) { Text("Score set (${cohort.size})") }
                val key = "lab.freeze.${files.platform}.${options.language}"
                Text("Personal samples only. Freeze both sets before comparisons. Changes to either set require a new freeze.",
                    style = MaterialTheme.typography.bodySmall)
                OutlinedButton({
                    runTask {
                        val (digest, samples) = withContext(Dispatchers.IO) { files.cohort(options.language) }
                        withContext(Dispatchers.Default) {
                            comparePersonal(engine, options, files.platform, digest, samples,
                                read = { name -> app.onStore { getSetting(name) } },
                                write = { name, value -> app.onStore { putSetting(name, value) } })
                        }
                    }
                }, enabled = !busy && listOf(false,true).all { test ->
                    saved.values.any { it.language == options.language && it.heldOut == test && !it.negative }
                }) { Text("Freeze and score both sets") }
                TextButton({
                    if (removing != key) removing = key else runTask {
                        app.onStore { putSetting("$key.baseline", ""); putSetting(key, "") }
                        removing = null
                        "Freeze and baseline cleared. Samples retained."
                    }
                }, enabled = !busy) { Text(if (removing == key) "Confirm reset freeze" else "Reset freeze") }
                if (status.isNotBlank()) Text(status)
                TextButton({ dismiss() }, enabled = !busy) { Text("Close") }
                for ((id, sample) in cohort) {
                    TextButton({
                        if (removing != id) removing = id else runTask {
                            withContext(Dispatchers.IO) { files.delete(id) }
                            saved = saved - id
                            removing = null
                            "Deleted"
                        }
                    }, enabled = !busy) {
                        Text(if (removing == id) "Confirm delete · ${sample.label}" else "Delete · ${sample.label}")
                    }
                }
            }
        }
    }
}
