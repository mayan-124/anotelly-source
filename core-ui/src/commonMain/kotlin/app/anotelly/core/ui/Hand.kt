package app.anotelly.core.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke as Pen
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.anotelly.core.ink.recognition.HandMemory
import app.anotelly.core.ink.recognition.HandWord
import app.anotelly.core.model.BrushSpec
import app.anotelly.core.model.PageElement
import app.anotelly.core.model.Stroke
import app.anotelly.core.model.StrokePoints
import app.anotelly.core.model.newId
import app.anotelly.core.ui.design.*
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay

/**
 * How the user writes, for the reader to get used to (docs/features/live-beautify.md). Kept on this device in the settings, never sent
 * anywhere and not part of a notebook. UI thread.
 */
@Stable
class HandState(private val app: AppState) {
    var memory by mutableStateOf(HandMemory())
        private set
    private var saving: Job? = null

    internal fun loadFrom(value: String?) { memory = HandMemory.decode(value) }

    /** [strokes] say [text]: [taught] when the user said so, otherwise the reader was sure. */
    fun learn(text: String, strokes: List<Stroke>, taught: Boolean) {
        if (!app.handwriting.config.adapt || !app.reader.reads(app.handwriting.language())) return
        change(memory.with(HandWord.of(text, strokes, taught) ?: return))
    }
    /** The ink that starts with stroke [first] was not what the reader thought. */
    fun unlearn(first: String) = change(memory.without(first))
    fun forget() = change(HandMemory())

    private fun change(next: HandMemory) {
        if (next === memory) return
        memory = next; app.reader.warm()
        // A page of writing changes this many times: it is saved once the pen rests.
        saving?.cancel(); saving = app.launch { delay(2000); app.settings.saveRaw(KEY, memory.encode()) }
    }
    companion object { const val KEY = "handwriting.hand" }
}

/** The ink under a changed word, in the order it was written. */
internal fun EditorState.inkOf(page: String, w: PageElement): List<Stroke> = w.strokeIds.orEmpty().toSet().let { ids -> state.strokes(page).filter { it.id in ids } }

/** Getting used to the user's hand: the switch, what is remembered, the exercise and forgetting. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun HandChoice(app: AppState) {
    val s = app.handwriting; val config = s.config; val c = Ds.colors
    if (!app.reader.reads(s.language())) return
    SwitchRow("Get used to my handwriting", "Remembers how you write your letters and reads you better with every page. It stays on this device.", config.adapt) { s.update(config.copy(adapt = it)); app.reader.warm() }
    if (!config.adapt) return
    val n = app.hand.memory.words.size; val taught = app.hand.memory.words.count { it.taught }
    Text(if (n == 0) "Nothing remembered yet. Write as usual, or teach it in about a minute." else "$n ${if (n == 1) "word" else "words"} of yours remembered, $taught of them confirmed by you.", style = DsType.caption, color = c.onSurfaceMuted)
    var teach by remember { mutableStateOf(false) }; var sure by remember { mutableStateOf(false) }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(DsSpace.sm), verticalArrangement = Arrangement.spacedBy(DsSpace.xs)) {
        DsButton("Teach it my handwriting", { teach = true }, icon = DsIcon.Pen)
        if (n > 0) DsButton("Forget", { sure = true }, kind = DsButtonKind.Quiet)
    }
    if (teach) TeachHand(app) { teach = false }
    if (sure) DsDialog("Forget your handwriting?", { sure = false }, "Forget", { app.hand.forget(); sure = false }, message = "The $n remembered words are deleted from this device. Your notes stay as they are.")
}

/** Words that together hold every small letter, most capitals and all figures. */
internal val TEACH_WORDS = listOf("The", "quick", "brown", "fox", "jumps", "over", "lazy", "dog", "Which", "vegetable", "Physics", "Kingdom", "Zebra", "Ready", "Maths", "Notes", "2048", "13579", "6")

/** A pad to write given words on, one after the other. */
@Composable
internal fun TeachHand(app: AppState, close: () -> Unit) {
    val c = Ds.colors; var at by remember { mutableIntStateOf(0) }; val word = TEACH_WORDS[at]
    val lines = remember { mutableStateListOf<List<Offset>>() }; var now by remember { mutableStateOf<List<Offset>>(emptyList()) }
    fun next(keep: Boolean) {
        if (keep) app.hand.learn(word, lines.map { l -> val b = StrokePoints.Builder(); for (p in l) b.add(p.x, p.y, .5f); Stroke(newId(), BrushSpec("ballpoint", 0, 1f), b.build()) }, taught = true)
        lines.clear(); now = emptyList()
        if (at == TEACH_WORDS.lastIndex) { app.message = "Thank you. Your handwriting is remembered."; close() } else at++
    }
    LayerDialog(onDismissRequest = close) {
        DsDialogPanel("Teach it your handwriting", actions = {
            DsButton("Stop", close, kind = DsButtonKind.Quiet)
            DsButton("Skip", { next(false) }, kind = DsButtonKind.Quiet)
            DsButton("Again", { lines.clear() }, kind = DsButtonKind.Quiet, enabled = lines.isNotEmpty())
            DsButton(if (at == TEACH_WORDS.lastIndex) "Finish" else "Next", { next(true) }, kind = DsButtonKind.Primary, enabled = lines.isNotEmpty())
        }) {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(DsSpace.sm)) {
                Text("Write this word the way you always write.", style = DsType.body, color = c.onSurfaceMuted)
                Verbatim(word, style = DsType.title, color = c.onSurface)
                Canvas(Modifier.fillMaxWidth().height(170.dp).background(c.surfaceSunken, DsShape.small).border(1.dp, c.outline, DsShape.small).clipToBounds()
                    .semantics { contentDescription = Words.say("Writing pad for $word") }
                    .pointerInput(at) {
                        awaitEachGesture {
                            val down = awaitFirstDown(); down.consume(); val line = ArrayList<Offset>().apply { add(down.position) }; now = line.toList()
                            while (true) {
                                val e = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                                e.historical.forEach { line += it.position }; line += e.position; now = line.toList(); e.consume()
                                if (!e.pressed) break
                            }
                            lines += line; now = emptyList()
                        }
                    }) {
                    drawLine(c.outline, Offset(16.dp.toPx(), size.height * 0.68f), Offset(size.width - 16.dp.toPx(), size.height * 0.68f), 1.dp.toPx())
                    for (l in lines + listOf(now)) if (l.isNotEmpty()) {
                        val p = Path().apply { moveTo(l[0].x, l[0].y); for (q in l) lineTo(q.x + 0.01f, q.y) }
                        drawPath(p, c.onSurface, style = Pen(2.6f.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
                    }
                }
                LinearProgressIndicator({ at / TEACH_WORDS.size.toFloat() }, Modifier.fillMaxWidth())
                Text("Word ${at + 1} of ${TEACH_WORDS.size}. You can stop at any time: what you wrote so far already helps.", style = DsType.caption, color = c.onSurfaceMuted)
            }
        }
    }
}
