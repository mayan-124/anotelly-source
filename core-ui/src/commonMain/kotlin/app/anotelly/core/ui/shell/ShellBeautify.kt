package app.anotelly.core.ui.shell

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.LinearProgressIndicator
import app.anotelly.core.ui.design.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.anotelly.core.ui.*
import app.anotelly.core.ui.design.*
import kotlin.math.min
import kotlin.math.roundToInt

/*
 * Beautify's review, and Retype for one typeset word, as a sheet beside the page (docs/features/panels-in-shell.md, E).
 * Nothing changes on the page until Apply.
 */

@Composable
internal fun BeautifySheet(request: BeautifyRequest, layout: ShellLayout, ctx: ShellContext, modifier: Modifier = Modifier, maxHeight: Dp = Dp.Unspecified) {
    val e = ctx.editor
    val close = { e.beautifyRequest = null }
    // The page stays editable while the sheet is open: if the ink or the word under review is gone, so is the review.
    val gone = remember(request, e.version) {
        when (request) {
            is BeautifyRequest.Ink -> !e.currentInk(request)
            is BeautifyRequest.Retype -> request.element !in e.elements(request.pageId)
        }
    }
    LaunchedEffect(gone) { if (gone) close() }
    key(request) {
        when (request) {
            is BeautifyRequest.Retype -> RetypeSheet(request, layout, ctx, modifier, maxHeight, close)
            is BeautifyRequest.Ink -> ConvertSheet(request, layout, ctx, modifier, maxHeight, close)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ConvertSheet(request: BeautifyRequest.Ink, layout: ShellLayout, ctx: ShellContext, modifier: Modifier, maxHeight: Dp, close: () -> Unit) {
    val e = ctx.editor
    val app = ctx.app
    val c = Ds.colors
    val recognizer = app.recognizer ?: return
    val conversion = rememberConversion(app, e, request, recognizer)
    val settings = app.handwriting
    val config = settings.config
    SheetFrame("Beautify", layout, ctx, modifier, maxHeight, fraction = 0.7f, onClose = close) {
        SheetScroll(fade = true) {
            when (val s = conversion.stage) {
                Stage.Checking -> LinearProgressIndicator(Modifier.fillMaxWidth())
                is Stage.NeedsModel -> {
                    Text(
                        "Reading handwriting needs the ${languageLabel(recognizer, conversion.language)} model (about 25 MB). Download it once; after that it works offline.",
                        style = DsType.body, color = c.onSurface,
                    )
                    s.error?.let { Text(it, style = DsType.body, color = c.danger) }
                    DsButton("Download", conversion.download, kind = DsButtonKind.Primary)
                }
                Stage.Downloading -> {
                    Text("Downloading the ${languageLabel(recognizer, conversion.language)} model…", style = DsType.body, color = c.onSurface)
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                }
                is Stage.Reading -> {
                    Text("Reading word ${min(s.done + 1, s.total)} of ${s.total}…", style = DsType.body, color = c.onSurface)
                    LinearProgressIndicator(progress = { if (s.total == 0) 0f else s.done / s.total.toFloat() }, modifier = Modifier.fillMaxWidth())
                }
                is Stage.Failed -> {
                    Text(s.message, style = DsType.body, color = c.danger)
                    DsButton("Try again", conversion.retry)
                }
                is Stage.Review -> {
                    Explain("Check each word. Apply to replace. Undo or \"Show original ink\" brings it back.")
                    DeskGroup {
                        ReviewActions(app, e, request, conversion, s, if (layout.sheetOverPage) 72.dp else 105.dp, close)
                    }
                    DeskGroup {
                        PopLabel("Words read from your handwriting")
                        s.words.forEachIndexed { k, w -> ReviewWord(ctx, w, config.font, k + 1) }
                    }
                    DeskGroup {
                        PopLabel("Lettering")
                        FontPicker(app)
                        DsSliderRow(
                            "Straighten", "${(config.snapping * 100).roundToInt()}%", config.snapping,
                            onValueChange = { settings.update(config.copy(snapping = it)) }, valueRange = 0f..1f,
                            help = "How far words are levelled onto a shared line.",
                        )
                    }
                }
            }
        }
        SheetFooter(close, enabled = conversion.converted.isNotEmpty()) {
            if (e.currentInk(request)) { e.applyInkText(request.pageId, conversion.converted); (conversion.stage as? Stage.Review)?.words?.forEach { it.teach(app) } }
            close()
        }
    }
}

@Composable
private fun RetypeSheet(request: BeautifyRequest.Retype, layout: ShellLayout, ctx: ShellContext, modifier: Modifier, maxHeight: Dp, close: () -> Unit) {
    val e = ctx.editor
    val element = request.element
    val word = remember { WordState(element.text.orEmpty(), element.alternates.orEmpty(), keep = false) }
    SheetFrame("Edit text", layout, ctx, modifier, maxHeight, fraction = 0.6f, onClose = close) {
        SheetScroll { DeskGroup { ReviewWord(ctx, word, ctx.app.handwriting.config.font, 1) } }
        SheetFooter(close, enabled = word.keepInk || word.text.isNotBlank()) {
            if (word.keepInk) e.showOriginalInk()
            else e.retypeInkText(request.pageId, element.id, word.text, BeautifyFont.of(element.font))
            if (!word.keepInk) { ctx.app.learn(element.text.orEmpty(), word.text); if (word.text.trim() != element.text) ctx.app.hand.learn(word.text, e.inkOf(request.pageId, element), taught = true) }
            close()
        }
    }
}

@Composable
private fun SheetFooter(onCancel: () -> Unit, enabled: Boolean, onApply: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = DsSpace.md, vertical = DsSpace.xs), horizontalArrangement = Arrangement.spacedBy(DsSpace.sm, Alignment.End)) {
        DsButton("Cancel", onCancel, kind = DsButtonKind.Quiet)
        DsButton("Apply", onApply, kind = DsButtonKind.Primary, enabled = enabled)
    }
}

/** One word: what was read (editable), keep it as ink, and the reader's other guesses. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ReviewWord(ctx: ShellContext, word: WordState, font: BeautifyFont, n: Int) {
    val settings = ctx.app.handwriting
    val c = Ds.colors
    Column(verticalArrangement = Arrangement.spacedBy(DsSpace.xs)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(DsSpace.sm)) {
            ShellField(word.text, { word.text = it; word.keepInk = false }, "Word $n", ctx.shell, Modifier.weight(1f))
            DsChip("Keep ink", word.keepInk, { word.keepInk = !word.keepInk })
        }
        val typed = word.text.trim()
        val new = typed.isNotEmpty() && typed !in word.alternates && typed.any { it.isLetter() } &&
            typed.none { it.isWhitespace() } && typed !in settings.config.dictionary
        if (word.alternates.isNotEmpty() || new) Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(DsSpace.xs)) {
            for (a in word.alternates) DsChip(a, !word.keepInk && word.text == a, { word.text = a; word.keepInk = false }, compact = !LocalFingerSized.current)
            if (new) DsButton("Add to my words", { settings.addWord(typed) }, kind = DsButtonKind.Quiet)
        }
        if (!word.keepInk && word.text.isNotBlank() && !font.canDisplay(word.text.trim())) {
            Text("The font has no letters for this: the ink is kept.", style = DsType.caption, color = c.danger)
        }
    }
}
