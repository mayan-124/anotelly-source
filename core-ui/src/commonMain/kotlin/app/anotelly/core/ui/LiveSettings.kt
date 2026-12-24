package app.anotelly.core.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.anotelly.core.ui.design.*
import kotlin.math.roundToInt

/** A word drawn in [font] itself, so it can be chosen by looking. */
@Composable
internal fun FontSample(font: BeautifyFont, text: String, color: Color, height: Dp, modifier: Modifier = Modifier) {
    val path = remember(font, text) { font.path(text, 100f) }
    val b = remember(path) { path.getBounds() }
    // Every font has its own idea of size: the small letters are made the same height.
    val size = remember(font) { 0.46f / font.metrics.xHeight }
    Canvas(modifier.height(height).width(height * ((b.width / 100f) * size + 0.1f))) {
        val s = this.size.height / 100f * size
        translate((this.size.width - b.width * s) / 2 - b.left * s, this.size.height * 0.68f) { drawContext.canvas.save(); drawContext.canvas.scale(s, s); drawPath(path, color); drawContext.canvas.restore() }
    }
}

/** The fonts in one row to slide through, for the small panel. */
@Composable
internal fun FontRow(app: AppState) {
    val s = app.handwriting; val c = Ds.colors
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), Arrangement.spacedBy(DsSpace.sm)) { for (f in BeautifyFont.entries) FontTile(f, s.config.font == f, "Notes", c) { s.update(s.config.copy(font = f)) } }
}

@Composable
private fun FontTile(f: BeautifyFont, on: Boolean, sample: String, c: DsColors, choose: () -> Unit) = DsTarget(
    name = f.label, onClick = choose, selected = on, select = DsSelect.Radio, shape = DsShape.small, visualHeight = 54.dp,
    look = { i -> DsLook(stateColor(if (on) c.accentSoft else c.surfaceSunken, c.onSurface, i)) }, modifier = if (on) Modifier.border(2.dp, c.accent, DsShape.small) else Modifier,
) {
    Column(Modifier.padding(horizontal = DsSpace.sm), horizontalAlignment = Alignment.CenterHorizontally) {
        FontSample(f, sample, c.onSurface, 30.dp)
        Verbatim(f.label, style = DsType.caption, color = c.onSurfaceMuted, maxLines = 1)
    }
}

/** All fonts, each showing itself. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun FontPicker(app: AppState, sample: String = "Notes") {
    val s = app.handwriting; val c = Ds.colors
    for (hand in listOf(true, false)) {
        Text(if (hand) "Like handwriting" else "Like print", style = DsType.caption, color = c.onSurfaceMuted)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(DsSpace.sm), verticalArrangement = Arrangement.spacedBy(DsSpace.xs)) {
            for (f in BeautifyFont.entries.filter { it.hand == hand }) {
                FontTile(f, s.config.font == f, sample, c) { s.update(s.config.copy(font = f)) }
            }
        }
    }
}

/** Which of the app's own readers reads the handwriting. */
@Composable
internal fun ReaderChoice(app: AppState) {
    val s = app.handwriting; val models = ReaderModel.all
    if (models.size < 2 || !app.reader.reads(s.language())) return
    val now = ReaderModel.of(s.config.reader)
    Label("Reader")
    DsSegmented(models.map { it.label }, models.indexOf(now), { s.update(s.config.copy(reader = models[it].id)) })
    Text(now.hint, style = DsType.caption, color = Ds.colors.onSurfaceMuted)
}

/** Beautify while writing: the switch and, under it, how careful it is. */
@Composable
internal fun LiveSettings(app: AppState) { LiveSwitch(app); if (app.handwriting.config.live) LiveOptions(app) }

@Composable
internal fun LiveSwitch(app: AppState) {
    val s = app.handwriting; val config = s.config
    val can = app.reader.reads(s.language())
    SwitchRow("Beautify while I write", if (can) "Each word changes to your font as soon as you go on to the next one. Undo brings your ink back." else "Works for English so far. Choose English as the language to use it.", config.live && can) { if (can) s.update(config.copy(live = it)) }
}

@Composable
internal fun LiveOptions(app: AppState) {
    val s = app.handwriting; val c = Ds.colors; val config = s.config
    Label("When to change a word")
    DsSegmented(LiveCare.entries.map { it.label }, config.liveCare.ordinal, { s.update(config.copy(liveCare = LiveCare.entries[it])) })
    Text(
        when (config.liveCare) {
            LiveCare.Careful -> "Only words the reader is very sure about. More of your ink stays."
            LiveCare.Normal -> "Words the reader is sure about. Others stay as ink."
            LiveCare.Eager -> "Nearly every word. More mistakes, which you can correct with one tap."
        }, style = DsType.caption, color = c.onSurfaceMuted,
    )
    val range = HandwritingConfig.WAIT_RANGE
    DsSliderRow("Last word changes after", "${(config.liveWait / 100f).roundToInt() / 10f} s", config.liveWait.toFloat(), { s.update(config.copy(liveWait = (it / 100).roundToInt() * 100)) }, valueRange = range.first.toFloat()..range.last.toFloat())
    SwitchRow("Numbers too", "Off leaves numbers and sums in your ink.", config.liveNumbers) { s.update(config.copy(liveNumbers = it)) }
    SwitchRow("Learn from my corrections", "A name or term you correct is added to My words.", config.learn) { s.update(config.copy(learn = it)) }
}
