package app.anotelly.core.ui.shell

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import app.anotelly.core.ui.design.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import app.anotelly.core.ink.recognition.InkSegmenter
import app.anotelly.core.ink.recognition.ModelState
import app.anotelly.core.ink.recognition.RecognitionRequest
import app.anotelly.core.ink.recognition.defaultLanguage
import app.anotelly.core.model.ElementKind
import app.anotelly.core.model.GraphData
import app.anotelly.core.model.GraphFn
import app.anotelly.core.model.PageElement
import app.anotelly.core.model.Stroke
import app.anotelly.core.model.math.MathResult
import app.anotelly.core.model.math.MathSolver
import app.anotelly.core.model.math.MathText
import app.anotelly.core.model.oplog.Operation
import app.anotelly.core.ui.*
import app.anotelly.core.ui.design.*
import kotlin.math.pow

/** What a handwriting reader makes of a sum, line by line, put right where only one thing can be meant. */
object MathReading {
    /** Letters a reader writes for figures and signs, when the neighbours say so. */
    fun tidy(line: String): String {
        var t = line.trim().replace(" ", "")
        t = Regex("(?<=[0-9)])[xX](?=[0-9(])").replace(t, "×").replace(Regex("(?<=[0-9)])[·•](?=[0-9(])"), "×")
        t = Regex("(?<=[0-9+\\-×÷=(])[oO](?=[0-9+\\-×÷=).]|$)").replace(t, "0")
        t = Regex("(?<![A-Za-z])[lI|](?=[0-9])").replace(t, "1").replace(Regex("(?<=[0-9])[lI](?![A-Za-z])"), "1")
        t = Regex("(?<=[0-9])[sS](?=[0-9]|$)").replace(t, "5")
        t = t.replace("--", "=").replace("X", "x").trimEnd('?')
        // "12+5=" asks for the answer.
        return if (t.count { it == '=' } == 1 && t.endsWith("=")) t.dropLast(1) else t
    }

    /** The reading that can be worked out wins over the reader's favourite. */
    fun best(readings: List<String>): String {
        val tidied = readings.map(::tidy).filter { it.isNotEmpty() }
        return tidied.firstOrNull { MathSolver.solve(it).kind != MathResult.Kind.Problem } ?: tidied.firstOrNull().orEmpty()
    }

    suspend fun read(app: AppState, strokes: List<Stroke>): String? {
        val r = app.recognizer ?: return null
        val tag = defaultLanguage(r.languages, "en-US")
        if (r.modelState(tag) != ModelState.Ready) return null
        // Word gaps mean nothing in a sum: each line is read whole.
        return InkSegmenter.segment(strokes, gapShare = 100f).map { line ->
            val ink = line.words.flatMap { it.strokes }
            best(r.recognize(tag, RecognitionRequest(ink, areaWidth = line.metrics.right - line.metrics.left, areaHeight = line.metrics.bottom - line.metrics.top)))
        }.filter { it.isNotEmpty() }.joinToString("\n")
    }
}

private val KEYS = listOf("7", "8", "9", "÷", "(", ")", "4", "5", "6", "×", "x", "^", "1", "2", "3", "−", "√(", "π", "0", ".", "=", "+", "sin(", "y")

/** Sums, equations and formulas, typed or read from the selected handwriting (docs/features/tables-and-maths.md). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun MathsBench(ctx: ShellContext, bench: Bench.Maths, close: () -> Unit) {
    val editor = ctx.editor
    val c = Ds.colors
    var field by remember { mutableStateOf(TextFieldValue(bench.text, TextRange(bench.text.length))) }
    var degrees by remember { mutableStateOf(false) }
    var reading by remember { mutableStateOf(false) }
    var note by remember { mutableStateOf<String?>(null) }
    val picked = remember { editor.liveSelection()?.let(editor::selectedStrokes).orEmpty() }
    LaunchedEffect(Unit) {
        if (bench.text.isEmpty() && picked.isNotEmpty()) {
            reading = true
            val t = try { MathReading.read(ctx.app, picked) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) { null }
            reading = false
            if (t.isNullOrBlank()) note = "The handwriting could not be read. Type the sum instead." else { field = TextFieldValue(t, TextRange(t.length)); note = "Read from your handwriting. Correct it here if needed." }
        }
    }
    val result = remember(field.text, degrees) { MathSolver.solve(field.text, degrees) }
    fun type(s: String) {
        val a = field.selection.min; val b = field.selection.max
        field = TextFieldValue(field.text.replaceRange(a, b, s), TextRange(a + s.length))
    }
    fun insert(steps: Boolean) {
        val lines = field.text.trim().lines() + (if (steps) result.steps else emptyList()) + result.answer.let { if (result.kind == MathResult.Kind.Value) "= $it" else it }
        val size = 14f
        val text = lines.joinToString("\n")
        editor.placeNew(ElementKind.Text, lines.maxOf { it.length } * size * 0.56f + 24f, lines.size * size * 1.4f + 12f) { it.copy(text = text, color = editor.tools.textColor, fontSize = size) }
        close()
    }
    BenchFrame("Maths", close, wide = 620.dp, extra = {
        DsChip("Degrees", degrees, { degrees = !degrees })
    }) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(DsSpace.sm)) {
            BasicTextField(
                field, { field = it.copy(text = it.text.take(400)) }, textStyle = DsType.title.copy(color = c.onSurface), cursorBrush = SolidColor(c.accent),
                modifier = Modifier.fillMaxWidth().tracksTyping(ctx.shell).semantics { contentDescription = Words.say("Sum or equation") },
                decorationBox = { inner ->
                    Box(Modifier.fillMaxWidth().heightIn(min = 64.dp).background(c.surfaceSunken, DsShape.medium).border(1.dp, c.outline, DsShape.medium).padding(DsSpace.md)) {
                        if (field.text.isEmpty()) Text("2x + 3 = 11", style = DsType.title, color = c.onSurfaceMuted.copy(alpha = 0.6f))
                        inner()
                    }
                },
            )
            (if (reading) "Reading your handwriting…" else note)?.let { Text(it, style = DsType.caption, color = c.onSurfaceMuted) }
            FlowRow(Modifier.fillMaxWidth(), maxItemsInEachRow = 6, horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                for (k in KEYS) DsTarget(name = k, onClick = { type(k) }, modifier = Modifier.weight(1f), fillWidth = true, tooltip = false, touchWidth = 0.dp, touchHeight = 44.dp, visualHeight = 40.dp, visualMinWidth = 0.dp,
                    look = { i -> DsLook(stateColor(c.surfaceSunken, c.onSurface, i)) }) { Verbatim(if (k.length > 1) k.removeSuffix("(") else k, style = DsType.bodyStrong, color = c.onSurface) }
            }
            if (field.text.isNotBlank()) SelectionContainer {
                Column(Modifier.fillMaxWidth().background(if (result.kind == MathResult.Kind.Problem) c.dangerSoft else c.accentSoft, DsShape.medium).padding(DsSpace.md).semantics { liveRegion = LiveRegionMode.Polite }, verticalArrangement = Arrangement.spacedBy(DsSpace.xs)) {
                    val ink = if (result.kind == MathResult.Kind.Problem) c.onDangerSoft else c.onAccentSoft
                    Text(result.answer, style = if (result.kind == MathResult.Kind.Problem) DsType.body else DsType.title, color = ink)
                    for ((k, v) in result.facts) Row { Text(k, style = DsType.body, color = ink.copy(alpha = 0.8f), modifier = Modifier.width(150.dp)); Text(v, style = DsType.bodyStrong, color = ink) }
                }
            }
            if (result.steps.isNotEmpty()) {
                Text("Steps", style = DsType.section, color = c.onSurface)
                SelectionContainer { Column(verticalArrangement = Arrangement.spacedBy(DsSpace.xs)) {
                    result.steps.forEachIndexed { n, s -> Row { Text("${n + 1}", style = DsType.bodyStrong, color = c.accent, modifier = Modifier.width(28.dp)); Text(s, style = DsType.body, color = c.onSurface) } }
                } }
            }
        }
        if (field.text.isNotBlank() && result.kind != MathResult.Kind.Problem) FlowRow(Modifier.fillMaxWidth().padding(vertical = DsSpace.sm), horizontalArrangement = Arrangement.spacedBy(DsSpace.sm)) {
            DsButton("Put answer on page", { insert(false) }, kind = DsButtonKind.Primary)
            if (result.steps.isNotEmpty()) DsButton("With steps", { insert(true) })
            if (result.graphs.isNotEmpty()) DsButton("Draw graph", { ctx.shell.bench = Bench.Graph(formulas = result.graphs) }, icon = DsIcon.Graph)
        }
    }
}

/** Curves with sliders for their letters. Drag moves the plane, the wheel or two fingers zoom. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun GraphBench(ctx: ShellContext, bench: Bench.Graph, close: () -> Unit) {
    val editor = ctx.editor
    val c = Ds.colors
    val measurer = rememberTextMeasurer()
    val painter = remember(measurer) { ElementPainter(measurer, null) }
    var g by remember {
        mutableStateOf(bench.on?.second?.let(GraphData::of) ?: GraphData(bench.formulas.ifEmpty { listOf("x^2") }.take(GraphData.MAX_FNS).mapIndexed { i, f -> GraphFn(f, GraphData.COLOURS[i]) }))
    }
    fun done() {
        if (bench.on == null) editor.placeNew(ElementKind.Graph, 360f, 270f) { it.copy(text = g.encode()) }
        else editor.perform(listOf(Operation.PutElement(bench.on.first, bench.on.second.copy(text = g.encode()))))
        close()
    }
    BenchFrame("Graph", close, action = if (bench.on == null) "Insert" else "Done", onAction = ::done, enabled = g.fns.any { GraphData.expr(it.text) != null }) {
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().padding(bottom = DsSpace.md)) {
            val wide = maxWidth >= 640.dp
            @Composable fun picture(m: Modifier) = Box(m.clipToBounds().border(1.dp, c.outline, DsShape.small)) {
                var px by remember { mutableStateOf(1f to 1f) }
                Canvas(
                    Modifier.fillMaxSize().semantics { contentDescription = "Graph of " + g.fns.joinToString(" and ") { it.text } }
                        .pointerInput(Unit) {
                            detectTransformGestures { at, pan, zoom, _ ->
                                val (w, h) = px
                                val moved = g.panned(-pan.x / w * (g.x1 - g.x0), pan.y / h * (g.y1 - g.y0))
                                g = if (zoom == 1f) moved else moved.zoomed(1.0 / zoom, moved.x0 + at.x / w * (moved.x1 - moved.x0), moved.y1 - at.y / h * (moved.y1 - moved.y0))
                            }
                        }
                        .pointerInput(Unit) {
                            awaitPointerEventScope { while (true) {
                                val ev = awaitPointerEvent(); val ch = ev.changes.firstOrNull() ?: continue
                                if (ev.type == PointerEventType.Scroll) { val (w, h) = px; g = g.zoomed(1.15.pow(ch.scrollDelta.y.toDouble()), g.x0 + ch.position.x / w * (g.x1 - g.x0), g.y1 - ch.position.y / h * (g.y1 - g.y0)); ch.consume() }
                            } }
                        },
                ) {
                    px = size.width to size.height
                    val k = density
                    withTransform({ scale(k, k, Offset.Zero) }) { drawMarks(painter, PageElement("g", ElementKind.Graph.id, 0f, 0f, size.width / k, size.height / k, text = g.encode())) }
                }
            }
            @Composable fun controls(m: Modifier) = Column(m, verticalArrangement = Arrangement.spacedBy(DsSpace.sm)) {
                g.fns.forEachIndexed { i, f ->
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(DsSpace.xs)) {
                        DsColorSwatch(f.color, false, { g = g.copy(fns = g.fns.mapIndexed { n, o -> if (n == i) o.copy(color = GraphData.COLOURS[(GraphData.COLOURS.indexOf(o.color) + 1) % GraphData.COLOURS.size]) else o }) }, name = "Colour of curve ${i + 1}", dot = true, touchWidth = 36.dp, touchHeight = 40.dp)
                        ShellField(f.text, { v -> g = g.copy(fns = g.fns.mapIndexed { n, o -> if (n == i) o.copy(text = v.take(120)) else o }) }, "Curve ${i + 1}, like x^2 or sin(x)", ctx.shell, Modifier.weight(1f))
                        DsIconButton(DsIcon.Visible, { g = g.copy(fns = g.fns.mapIndexed { n, o -> if (n == i) o.copy(shown = !o.shown) else o }) }, name = if (f.shown) "Hide curve ${i + 1}" else "Show curve ${i + 1}", selected = f.shown, toggle = true, iconSize = DsSize.iconChrome)
                        DsIconButton(DsIcon.Remove, { g = g.copy(fns = g.fns - f) }, name = "Remove curve ${i + 1}", enabled = g.fns.size > 1, iconSize = DsSize.iconChrome)
                    }
                    if (f.text.isNotBlank() && GraphData.expr(f.text) == null) Text("This curve cannot be read yet.", style = DsType.caption, color = c.danger)
                }
                if (g.fns.size < GraphData.MAX_FNS) DsButton("Add curve", { g = g.copy(fns = g.fns + GraphFn("", GraphData.COLOURS.first { k -> g.fns.none { it.color == k } })) }, icon = DsIcon.Add)
                for (l in g.freeLetters()) {
                    val v = g.letters[l] ?: 1.0
                    DsSliderRow(l, MathText.number(v, 4), v.toFloat().coerceIn(-10f, 10f), { n -> g = g.copy(letters = g.letters + (l to kotlin.math.round(n * 20) / 20.0)) }, valueRange = -10f..10f)
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(DsSpace.sm)) {
                    DsChip("Mark points", g.marks, { g = g.copy(marks = !g.marks) })
                    DsChip("Degrees", g.degrees, { g = if (g.degrees) g.copy(degrees = false, x0 = -10.0, x1 = 10.0) else g.copy(degrees = true, x0 = -360.0, x1 = 360.0) })
                    DsButton("Reset view", { g = g.copy(x0 = if (g.degrees) -360.0 else -10.0, x1 = if (g.degrees) 360.0 else 10.0, y0 = -10.0, y1 = 10.0) }, kind = DsButtonKind.Quiet)
                }
            }
            if (wide) Row(horizontalArrangement = Arrangement.spacedBy(DsSpace.md)) { picture(Modifier.weight(1f).fillMaxHeight()); controls(Modifier.width(310.dp).fillMaxHeight().verticalScroll(rememberScrollState())) }
            else Column(verticalArrangement = Arrangement.spacedBy(DsSpace.sm)) { picture(Modifier.fillMaxWidth().weight(1f)); controls(Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState())) }
        }
    }
}
