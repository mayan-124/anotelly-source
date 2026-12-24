package app.anotelly.core.ui.shell

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import app.anotelly.core.ui.design.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.anotelly.core.ink.BrushCatalog
import app.anotelly.core.model.Checklist
import app.anotelly.core.model.PageElement
import app.anotelly.core.model.TextLines
import app.anotelly.core.model.TextSpans
import app.anotelly.core.ui.*
import app.anotelly.core.ui.design.*
import kotlin.math.PI
import kotlin.math.roundToInt

/** Backgrounds a text box can have (ARGB), as in the old New text dialog. */
internal val TEXT_BACKGROUNDS = listOf(0xFFFFF59D.toInt(), 0xFFC8E6C9.toInt(), 0xFFBBDEFB.toInt(), 0xFFF8BBD0.toInt())
internal val LINE_GAPS = listOf(1f, 1.15f, 1.5f, 2f)

private fun PageElement.format() = TextFormat(bold == true, italic == true, underline == true, align ?: "start", list, family ?: "sans")

private fun PageElement.with(f: TextFormat) = copy(
    bold = f.bold.takeIf { it }, italic = f.italic.takeIf { it }, underline = f.underline.takeIf { it },
    align = f.align.takeIf { it != "start" }, list = f.list, family = f.family.takeIf { it != "sans" },
)

/** Size chips of a text box or of the defaults. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SizeChips(size: Float, onPick: (Float) -> Unit) {
    val finger = LocalFingerSized.current
    FlowRow(horizontalArrangement = Arrangement.spacedBy(DsSpace.xs)) {
        for (s in TEXT_SIZES) DsChip("${s.toInt()} pt", selected = size == s, onClick = { onPick(s) }, compact = !finger, checkMark = false)
    }
}

/** A text size for a label: one decimal at most ("8.3", "14"). */
internal fun formatTextSize(size: Float): String {
    val tenths = (size * 10).roundToInt()
    return if (tenths % 10 == 0) "${tenths / 10}" else "${tenths / 10}.${tenths % 10}"
}

/** Line spacing and background: the "More" part of the text options. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SpacingAndBackground(lineGap: Float, fill: Int, onLineGap: (Float) -> Unit, onFill: (Int) -> Unit) {
    val finger = LocalFingerSized.current
    PopLabel("Line spacing")
    FlowRow(horizontalArrangement = Arrangement.spacedBy(DsSpace.xs)) {
        for (g in LINE_GAPS) DsChip("${if (g == g.toInt().toFloat()) g.toInt().toString() else g.toString()}×", selected = lineGap == g, onClick = { onLineGap(g) }, compact = !finger, checkMark = false)
    }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f)) { PopLabel("Background") }
        DsChip("No background", selected = fill == 0, onClick = { onFill(0) }, compact = !finger)
    }
    ColourRow(if (fill == 0 || fill in TEXT_BACKGROUNDS) TEXT_BACKGROUNDS else TEXT_BACKGROUNDS + fill, { fill == it }, "Background", onPick = onFill)
    Help("A background gives the box a little padding, like a sticky note.")
}

/**
 * A text box typed on the page, with its formatting bar (docs/features/editing-in-shell.md). The field is laid
 * out in page units (1 dp = 1 unit at the current zoom), so the type has the size it will have on the page.
 * Done, Esc, Ctrl+Enter, another tool, another box and leaving the notebook all keep the text; only Cancel
 * drops it. An emptied box is removed. The whole edit is one undo step.
 */
@Composable
internal fun TextEditLayer(ctx: ShellContext, draft: TextDraft) {
    val editor = ctx.editor
    val shell = ctx.shell
    val original = remember { draft.element.copy(fontSize = draft.element.fontSize ?: editor.tools.textSize) }
    var box by remember { mutableStateOf(original) }
    var value by remember { mutableStateOf(TextFieldValue(original.text.orEmpty(), TextRange(original.text.orEmpty().length))) }
    var panel by remember { mutableStateOf<String?>(null) }
    val closed = remember { booleanArrayOf(false) }
    val painter = rememberElementPainter(editor)

    fun finish(keep: Boolean, delete: Boolean = false) {
        if (closed[0]) return
        closed[0] = true
        if (editor.textEditing == draft.element.id) editor.textEditing = null
        val current = box.copy(text = if (delete) "" else value.text).let { it.copy(spans = it.spans?.let { l -> TextSpans.clean(l, TextSpans.words(it).length) }) }
        val gone = !draft.isNew && editor.state.element(draft.pageId, draft.element.id) == null
        if (keep && !gone && (draft.isNew || current != original)) {
            if (current.heading != null) {
                // What comes after a heading is usually plain text, so the next box starts as Body.
                val t = editor.tools
                t.textSize = TextPreset.Body.size
                t.textStyle = t.textStyle.copy(heading = 0, bold = false)
            } else if (!current.text.isNullOrBlank()) {
                // What was chosen becomes what the next new box starts with.
                val t = editor.tools
                t.textSize = current.fontSize ?: t.textSize
                t.textColor = current.color
                t.textStyle = TextStyleConfig(
                    family = current.family ?: "sans", bold = current.bold == true, italic = current.italic == true, underline = current.underline == true,
                    align = current.align ?: "start", list = current.list, lineGap = current.lineGap ?: 1f, fill = current.fill ?: 0,
                )
            }
            val height = painter.textHeight(current).coerceAtLeast(current.fontSize ?: 14f)
            editor.saveTextBox(draft, current, height)
        } else if (editor.textDraft == draft) {
            editor.textDraft = null
        }
        editor.requestRedraw()
    }

    // The selected letters of the words as shown, or null when only the caret stands somewhere.
    val check = box.list == Checklist.LIST
    fun shown(at: Int) = if (check) Checklist.toWords(value.text, at) else at
    val picked = if (value.selection.collapsed) null else (shown(value.selection.min) to shown(value.selection.max)).takeIf { it.first < it.second }
    val now = box.copy(text = value.text)

    /** The look the bar shows: of the selected words, or of the box. */
    fun look() = box.format().let { f -> if (picked == null) f else f.copy(bold = TextSpans.all(now, picked.first, picked.second) { it.bold }, italic = TextSpans.all(now, picked.first, picked.second) { it.italic }, underline = TextSpans.all(now, picked.first, picked.second) { it.underline }) }

    fun onWords(from: Int, to: Int, change: (app.anotelly.core.model.TextSpan) -> app.anotelly.core.model.TextSpan) { box = box.copy(spans = TextSpans.set(box.spans, TextSpans.words(now).length, from, to, change)) }

    /** Bold, italic and underlined go on the selected words, or on the whole box without a selection. */
    fun restyle(next: TextFormat) {
        // Another kind of list, or none: the ticks go and the words stay.
        if (check && next.list != Checklist.LIST) value = TextFieldValue(Checklist.words(value.text), TextRange(shown(value.selection.start), shown(value.selection.end)))
        val was = look()
        if (picked == null) { box = TextSpans.wholeBox(box, box.with(next)); return }
        if (next.bold != was.bold) onWords(picked.first, picked.second) { it.copy(bold = next.bold.takeIf { v -> v != (box.bold == true) }) }
        if (next.italic != was.italic) onWords(picked.first, picked.second) { it.copy(italic = next.italic.takeIf { v -> v != (box.italic == true) }) }
        if (next.underline != was.underline) onWords(picked.first, picked.second) { it.copy(underline = next.underline.takeIf { v -> v != (box.underline == true || it.link != null) }) }
        val f = box.format(); box = box.with(f.copy(align = next.align, list = next.list, family = next.family))
    }

    /** Ticks or clears line [line], keeping the caret on its letter. */
    fun tick(line: Int) {
        val shown = Checklist.toWords(value.text, value.selection.end)
        val text = Checklist.toggle(value.text, line)
        value = TextFieldValue(text, TextRange(Checklist.toStored(text, shown)))
    }

    DisposableEffect(Unit) {
        // The page stops drawing the box while it is typed, and a PDF cover patch arrives already filled in.
        editor.textEditing = draft.element.id
        val flush = { finish(true) }
        editor.textFlush = flush
        editor.requestRedraw()
        onDispose {
            finish(true)
            if (editor.textFlush === flush) editor.textFlush = null
        }
    }
    val startTool = remember { editor.tools.tool }
    LaunchedEffect(editor.tools.tool) { if (editor.tools.tool != startTool) finish(true) }
    LaunchedEffect(shell.popover) { if (shell.popover != null) finish(true) }
    TrackLayer { finish(true) }

    val vp = editor.viewport
    val index = vp.layout.indexOf(draft.pageId)
    if (index < 0) return
    val scale = vp.scale
    val focus = remember { FocusRequester() }
    var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
    LaunchedEffect(box.copy(text = null), panel) { if (panel == null) runCatching { focus.requestFocus() } }

    // With a phone keyboard open, the page moves up so the box stays in sight.
    val ime = WindowInsets.ime.getBottom(LocalDensity.current)
    val space = LocalPageSpace.current
    var fieldBottom by remember { mutableStateOf(0f) }
    var fieldTop by remember { mutableStateOf(0f) }
    var barHeight by remember { mutableStateOf(0) }
    var areaSize by remember { mutableStateOf(IntSize.Zero) }
    // How much of the page area the keyboard covers: the bar is placed above it.
    var covered by remember { mutableStateOf(0f) }
    fun coveredNow(): Float {
        val area = space.coords?.takeIf { it.isAttached }
        return if (ime <= 0 || area == null) 0f else (area.boundsInWindow().bottom - (area.findRootCoordinates().size.height - ime)).coerceAtLeast(0f)
    }
    val margin = with(LocalDensity.current) { 8.dp.toPx() }
    val barAt = remember { floatArrayOf(Float.NaN) }
    var lastSize by remember { mutableStateOf(IntSize.Zero) }
    var turned by remember { mutableStateOf(false) }
    // Runs again while the window or the keyboard is still changing, so it acts on the sizes they settle at.
    LaunchedEffect(areaSize, ime) {
        if (areaSize == IntSize.Zero) return@LaunchedEffect
        // The tablet was turned (or the window resized) mid-edit: the box has to be brought back into view.
        if (lastSize != IntSize.Zero && areaSize != lastSize) turned = true
        lastSize = areaSize
        kotlinx.coroutines.delay(if (turned) 400 else 120)
        covered = coveredNow()
        vp.bottomCover = covered
        if (turned) {
            turned = false
            val dy = textBoxPan(fieldTop, fieldBottom, barHeight.toFloat(), areaSize.height - covered, margin)
            if (kotlin.math.abs(dy) > 1f) vp.pan(0f, dy)
        }
    }
    DisposableEffect(vp) { onDispose { vp.bottomCover = 0f } }
    LaunchedEffect(ime, fieldBottom) {
        if (ime <= 0) return@LaunchedEffect
        kotlinx.coroutines.delay(120)
        val area = space.coords?.takeIf { it.isAttached } ?: return@LaunchedEffect
        val bounds = area.boundsInWindow()
        val visible = minOf(bounds.bottom, area.findRootCoordinates().size.height - ime.toFloat())
        // On the last page the box can only clear the keyboard if the view may scroll past the end.
        vp.bottomCover = (bounds.bottom - visible).coerceAtLeast(0f)
        val over = bounds.top + fieldBottom - (visible - 8f)
        if (over > 1f) vp.pan(0f, -over)
    }

    Layout(
        modifier = Modifier.fillMaxSize(),
        content = {
            Box {
                PageField(
                    box, value, { next ->
                        val before = TextSpans.words(now)
                        // To-do lines carry a mark the field does not show; typing around it is put right here.
                        value = if (box.list != Checklist.LIST || next.text == value.text) next else {
                            val (text, caret) = Checklist.typed(value.text, next.text, next.selection.end)
                            if (text == next.text) next else TextFieldValue(text, TextRange(caret))
                        }
                        // Bold words, coloured words and links stay on their letters.
                        if (box.spans != null) box = box.copy(spans = TextSpans.edited(box.spans, before, TextSpans.words(box.copy(text = value.text))))
                    }, ::tick, scale, painter, focus, layout, { layout = it },
                    onKey = { e ->
                        if (e.type != KeyEventType.KeyDown) return@PageField false
                        when {
                            e.key == Key.Escape -> { if (panel != null) panel = null else finish(true); true }
                            e.isCtrlPressed && (e.key == Key.Enter || e.key == Key.NumPadEnter) -> { finish(true); true }
                            e.isCtrlPressed && e.isShiftPressed && e.key == Key.X && box.list == Checklist.LIST -> { tick(Checklist.lineAt(value.text, value.selection.end)); true }
                            e.isCtrlPressed && e.key == Key.B -> { restyle(look().let { it.copy(bold = !it.bold) }); true }
                            e.isCtrlPressed && e.key == Key.I -> { restyle(look().let { it.copy(italic = !it.italic) }); true }
                            e.isCtrlPressed && e.key == Key.U -> { restyle(look().let { it.copy(underline = !it.underline) }); true }
                            e.isCtrlPressed && e.key == Key.K -> { panel = "link"; true }
                            else -> false
                        }
                    },
                )
            }
            FormatBar(ctx, box, { next ->
                box = next
            }, panel, { panel = it }, look(), ::restyle,
                onColour = { argb -> if (picked == null) box = TextSpans.wholeBox(box, box.copy(color = argb)) else onWords(picked.first, picked.second) { it.copy(color = argb.takeIf { v -> v != box.color || it.link != null }) } },
                colour = picked?.let { TextSpans.runs(now, it.first, it.second).firstOrNull()?.color } ?: box.color,
                linkPanel = {
                    // The selected words, or the linked words the caret stands in.
                    val caret = shown(value.selection.end)
                    val on = picked ?: box.spans?.firstOrNull { it.link != null && caret in it.from..it.to }?.let { it.from to it.to }
                    if (on == null) Explain("Select the words that should be the link.") else {
                        val old = TextSpans.runs(now, on.first, on.second).firstNotNullOfOrNull { it.link }
                        Verbatim(TextSpans.words(now).substring(on.first, on.second).replace('\n', ' '), style = DsType.bodyStrong, color = Ds.colors.onSurface, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                        LinkPicker(ctx, on, old?.let(app.anotelly.core.model.PageLink::decode), draft.pageId) { l -> onWords(on.first, on.second) { it.copy(link = l?.encode()) }; panel = null }
                    }
                }, isNew = draft.isNew, onDelete = { finish(true, delete = true) }, onCancel = { finish(false) }, onDone = { finish(true) })
        },
    ) { (fieldM, barM), constraints ->
        val w = constraints.maxWidth
        val h = constraints.maxHeight
        val margin = 8.dp.roundToPx()
        val left = vp.pageToScreenX(index, box.x)
        val top = vp.pageToScreenY(index, box.y)
        val field = fieldM.measure(Constraints())
        // As wide as the page area allows, so the bar is one row whenever it fits.
        val bar = barM.measure(Constraints(maxWidth = (w - 2 * margin).coerceAtLeast(0), maxHeight = h))
        val bottom = top + field.height
        fieldTop = top
        fieldBottom = bottom
        barHeight = bar.height
        areaSize = IntSize(w, h)
        layout(w, h) {
            field.place(IntOffset(left.roundToInt(), top.roundToInt()))
            val x = left.coerceIn(0f, (w - bar.width).coerceAtLeast(0).toFloat())
            val y = textBarSpot(top, bottom, bar.height.toFloat(), h - covered, margin.toFloat(), vp.topCover, barAt[0]) { t -> covers(editor, draft.element.id, x, t, x + bar.width, t + bar.height) }
            barAt[0] = y
            bar.place(IntOffset(x.roundToInt(), y.roundToInt()))
        }
    }
}

/**
 * How far to move the page (positive is down) so a box from [top] to [bottom] and a bar [barH] tall above it fit in the
 * [visibleH] of the page area that can be seen. A box too tall for that keeps its end, where the typing is, in view.
 */
internal fun textBoxPan(top: Float, bottom: Float, barH: Float, visibleH: Float, margin: Float): Float {
    val height = bottom - top
    val highest = barH + 2 * margin
    val lowest = visibleH - margin - height
    return (if (lowest >= highest) top.coerceIn(highest, lowest) else lowest) - top
}

/**
 * Where the text bar goes for a box from [top] to [bottom] in a page area [areaH] tall: above the box; below it when there
 * is no room above; when neither side has room, at the edge of the side that has more.
 */
internal fun textBarY(top: Float, bottom: Float, barH: Float, areaH: Float, margin: Float): Float = when {
    top - margin - barH >= 0f -> top - margin - barH
    bottom + margin + barH <= areaH -> (bottom + margin).coerceAtLeast(0f)
    areaH - bottom >= top -> (areaH - barH).coerceAtLeast(0f)
    else -> 0f
}

/**
 * Where the text bar goes: above the box, below it, at the head or at the foot of the page area, the first of these where it covers
 * nothing that is written ([covers] a top edge). When all do, [textBarY] decides. It stays at [now] while that still works, so it does not jump about while
 * one types.
 */
internal fun textBarSpot(top: Float, bottom: Float, barH: Float, areaH: Float, margin: Float, head: Float, now: Float, covers: (Float) -> Boolean): Float {
    fun fits(y: Float) = y >= head && y + barH <= areaH && (y + barH + margin <= top + 0.5f || y >= bottom + margin - 0.5f)
    val near = listOf(top - margin - barH, bottom + margin); val far = listOf(head + margin, areaH - barH - margin)
    if (!now.isNaN() && fits(now) && !covers(now) && (now in far || near.any { kotlin.math.abs(it - now) < 1f })) return now
    return (near + far).firstOrNull { fits(it) && !covers(it) } ?: textBarY(top, bottom, barH, areaH, margin)
}

/** Whether something written or placed on a page lies under this part of the page area (pixels), other than box [but]. */
private fun covers(editor: app.anotelly.core.ui.EditorState, but: String, left: Float, top: Float, right: Float, bottom: Float): Boolean {
    val vp = editor.viewport
    for (i in vp.pageAtScreenY(top)..vp.pageAtScreenY(bottom)) {
        val page = editor.pages.getOrNull(i) ?: continue
        val area = app.anotelly.core.model.Rect(vp.screenToPageX(i, left), vp.screenToPageY(i, top), vp.screenToPageX(i, right), vp.screenToPageY(i, bottom))
        if (editor.elements(page.id).any { it.id != but && it.type != app.anotelly.core.model.ElementKind.Bookmark && it.bounds.intersects(area) } || editor.state.visibleStrokes(page.id).any { it.bounds().intersects(area) }) return true
    }
    return false
}

/** The typing field, drawn as the box will look: font, size, colour, alignment, line spacing, markers, background, turn. */
@Composable
private fun PageField(
    box: PageElement,
    value: TextFieldValue,
    onValue: (TextFieldValue) -> Unit,
    onTick: (Int) -> Unit,
    scale: Float,
    painter: ElementPainter,
    focus: FocusRequester,
    laid: TextLayoutResult?,
    onLayout: (TextLayoutResult) -> Unit,
    onKey: (KeyEvent) -> Boolean,
) {
    val accent = Ds.colors.accent
    // Read before the field switches to page units, so the outline stays 1.5 screen dp at every zoom.
    val screenDensity = LocalDensity.current.density
    val style = textStyleOf(box).copy(
        lineHeight = TextLines.lineHeight(box).sp,
        lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Top, LineHeightStyle.Trim.None),
        textAlign = when (box.align) { "center" -> TextAlign.Center; "end" -> TextAlign.End; else -> TextAlign.Start },
        textDecoration = if (box.underline == true) TextDecoration.Underline else null,
    )
    val pad = TextLines.padding(box)
    // Lists: the same indent the page uses, the widest marker plus a space and a half.
    val check = box.list == Checklist.LIST
    val paragraphs = (if (check) Checklist.words(value.text) else value.text).split('\n')
    val measurer = painter.text
    val indent = if (check) TextLines.layout(box.copy(text = null)) { 0f }.first().indent else if (box.list == null || measurer == null) 0f else {
        val unit = Density(1f, 1f)
        fun width(s: String) = measurer.measure(s, textStyleOf(box), density = unit, softWrap = false, maxLines = 1).size.width.toFloat()
        paragraphs.indices.maxOf { width(TextLines.marker(box.list, it).orEmpty()) } + width(" ") * 1.5f
    }
    CompositionLocalProvider(LocalDensity provides Density(scale.coerceAtLeast(0.05f), 1f)) {
        Box(
            Modifier.width(box.w.dp).heightIn(min = box.h.dp)
                .graphicsLayer { rotationZ = (box.rotation * 180f / PI.toFloat()); transformOrigin = TransformOrigin.Center }
                .then(if ((box.fill ?: 0) != 0) Modifier.background(Color(box.fill!!), RoundedCornerShape(4.dp)) else Modifier)
                .border((1.5f * screenDensity / scale.coerceAtLeast(0.05f)).dp, accent),
        ) {
            BasicTextField(
                value = value, onValueChange = onValue, textStyle = style, cursorBrush = SolidColor(accent), onTextLayout = onLayout,
                visualTransformation = if (check || !box.spans.isNullOrEmpty()) remember(box) { WordsField(box) } else androidx.compose.ui.text.input.VisualTransformation.None,
                keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                modifier = Modifier.padding(start = (pad + indent).dp, end = pad.dp, top = pad.dp, bottom = pad.dp).fillMaxWidth()
                    // A little more than the lines are high: the field would cut the foot of a g or y off.
                    .heightIn(min = ((laid?.lineCount ?: 1) * TextLines.lineHeight(box) + (box.fontSize ?: 14f) * 0.3f).dp)
                    .leavesWithKeyboard().focusRequester(focus).onPreviewKeyEvent(onKey).semantics { contentDescription = Words.say("Text box") },
            )
            if (box.list != null && laid != null) {
                var start = 0
                for ((i, p) in paragraphs.withIndex()) {
                    if (start <= laid.layoutInput.text.length) {
                        val top = laid.getLineTop(laid.getLineForOffset(start)) / scale.coerceAtLeast(0.05f)
                        if (check) {
                            val done = Checklist.done(value.text)[i]
                            val side = TextLines.checkBox(box.copy(fill = null), 0)
                            Box(
                                Modifier.padding(top = (pad + top).dp).size(width = (pad + indent).dp, height = TextLines.lineHeight(box).dp)
                                    .pointerInput(i) { detectTapGestures { onTick(i) } }
                                    .semantics { contentDescription = Words.say(if (done) "Clear item ${i + 1}" else "Tick item ${i + 1}"); onClick { onTick(i); true } }
                                    .drawBehind {
                                        val unit = density
                                        val b = app.anotelly.core.model.Rect((pad + side.left) * unit, side.top * unit, (pad + side.right) * unit, side.bottom * unit)
                                        drawCheckBox(b, done, box.color)
                                    },
                            )
                        } else Text(TextLines.marker(box.list, i).orEmpty(), style = style.copy(textAlign = TextAlign.Start, textDecoration = null), modifier = Modifier.padding(start = pad.dp, top = (pad + top).dp))
                    }
                    start += p.length + 1
                }
            }
        }
    }
}

/** Shows words with a look of their own, and a to-do list without its marks, finished lines faint and struck through. */
private class WordsField(private val box: PageElement) : androidx.compose.ui.text.input.VisualTransformation {
    override fun filter(text: androidx.compose.ui.text.AnnotatedString): androidx.compose.ui.text.input.TransformedText {
        val stored = text.text
        val check = box.list == Checklist.LIST
        val shown = if (check) Checklist.words(stored) else stored
        val done = if (check) Checklist.done(stored) else null
        val styled = androidx.compose.ui.text.buildAnnotatedString {
            append(shown)
            for (r in if (box.spans.isNullOrEmpty()) emptyList() else TextSpans.runs(box, 0, shown.length, shown)) addStyle(androidx.compose.ui.text.SpanStyle(
                color = Color(r.color), fontWeight = if (r.bold) androidx.compose.ui.text.font.FontWeight.Bold else androidx.compose.ui.text.font.FontWeight.Normal,
                fontStyle = if (r.italic) androidx.compose.ui.text.font.FontStyle.Italic else androidx.compose.ui.text.font.FontStyle.Normal, textDecoration = if (r.underline) TextDecoration.Underline else TextDecoration.None,
            ), r.from, r.to)
            var start = 0
            for ((i, line) in shown.split('\n').withIndex()) {
                if (done?.get(i) == true) addStyle(androidx.compose.ui.text.SpanStyle(color = Color(TextLines.doneColor(box.color)), textDecoration = TextDecoration.LineThrough), start, start + line.length)
                start += line.length + 1
            }
        }
        if (!check) return androidx.compose.ui.text.input.TransformedText(styled, androidx.compose.ui.text.input.OffsetMapping.Identity)
        return androidx.compose.ui.text.input.TransformedText(styled, object : androidx.compose.ui.text.input.OffsetMapping {
            override fun originalToTransformed(offset: Int) = Checklist.toWords(stored, offset)
            override fun transformedToOriginal(offset: Int) = Checklist.toStored(stored, offset)
        })
    }
}

/** The formatting bar: size, B I U, alignment, list, font, colour, more, delete, cancel, done; each menu opens inside it. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FormatBar(
    ctx: ShellContext,
    box: PageElement,
    onBox: (PageElement) -> Unit,
    panel: String?,
    onPanel: (String?) -> Unit,
    f: TextFormat,
    set: (TextFormat) -> Unit,
    onColour: (Int) -> Unit,
    colour: Int,
    linkPanel: @Composable () -> Unit,
    isNew: Boolean,
    onDelete: () -> Unit,
    onCancel: () -> Unit,
    onDone: () -> Unit,
) {
    fun toggle(id: String) = onPanel(if (panel == id) null else id)
    val finger = LocalFingerSized.current
    val c = Ds.colors
    Column(
        Modifier.blocksPen(ctx.editor, "textBar").floatingPanel(DsShape.medium)
            .pointerInput(Unit) { detectTapGestures { } }
            .semantics { paneTitle = Words.say("Text format") }.arrowKeyFocus().padding(DsSpace.xs),
        verticalArrangement = Arrangement.spacedBy(DsSpace.xs),
    ) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(DsSpace.xs), verticalArrangement = Arrangement.spacedBy(DsSpace.xs), itemVerticalAlignment = Alignment.CenterVertically) {
            DsChip(TextPreset.of(box)?.label ?: "Style", selected = panel == "preset", onClick = { toggle("preset") }, hasMenu = true, choice = false, compact = !finger)
            val size = formatTextSize(box.fontSize ?: 14f)
            DsChip("$size pt", selected = panel == "size", onClick = { toggle("size") }, hasMenu = true, choice = false, compact = !finger)
            StyleToggles(f, set)
            DsIconButton(DsIcon.Link, { toggle("link") }, name = "Link words", selected = panel == "link", shortcut = "Ctrl+K")
            DsChip(when (f.align) { "center" -> "Centre"; "end" -> "Right"; else -> "Left" }, selected = panel == "align", onClick = { toggle("align") }, hasMenu = true, choice = false, compact = !finger)
            DsChip(LISTS.first { it.first == f.list }.second, selected = panel == "list", onClick = { toggle("list") }, hasMenu = true, choice = false, compact = !finger)
            DsChip(TEXT_FAMILIES.first { it.first == f.family }.second, selected = panel == "font", onClick = { toggle("font") }, hasMenu = true, choice = false, compact = !finger)
            DsColorSwatch(colour, selected = false, onClick = { toggle("colour") }, name = "Text colour")
            DsIconButton(DsIcon.MoreHorizontal, { toggle("more") }, name = "More text options", selected = panel == "more")
            if (!isNew) DsIconButton(DsIcon.Delete, onDelete, name = "Delete text box")
            DsButton("Cancel", onCancel, kind = DsButtonKind.Quiet)
            DsButton("Done", onDone, kind = DsButtonKind.Primary)
        }
        if (panel != null) {
            TrackLayer { onPanel(null) }
            // A hairline above the open menu, drawn so it does not stretch the card to the window's width.
            Column(Modifier.widthIn(max = 320.dp).heightIn(max = 280.dp).drawBehind { drawLine(c.outline, Offset.Zero, Offset(size.width, 0f), 1.dp.toPx()) }.verticalScroll(rememberScrollState()).padding(DsSpace.xs), verticalArrangement = Arrangement.spacedBy(DsSpace.sm)) {
                when (panel) {
                    "preset" -> TextPresetChips(TextPreset.of(box)) { onBox(it.on(box)); onPanel(null) }
                    "size" -> SizeChips(box.fontSize ?: 14f) { onBox(box.copy(fontSize = it)); onPanel(null) }
                    "align" -> AlignControl(f) { set(it); onPanel(null) }
                    "list" -> ListChips(f) { set(it); onPanel(null) }
                    "font" -> FontChips(f) { set(it); onPanel(null) }
                    "colour" -> ColourRow(paletteColours(colour), { it == colour }, "Text") { onColour(it); onPanel(null) }
                    "link" -> linkPanel()
                    "more" -> SpacingAndBackground(box.lineGap ?: 1f, box.fill ?: 0, { g -> onBox(box.copy(lineGap = g.takeIf { it != 1f })) }, { c -> onBox(box.copy(fill = c.takeIf { it != 0 })) })
                }
            }
        }
    }
}
