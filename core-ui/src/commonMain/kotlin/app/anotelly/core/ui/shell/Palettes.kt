package app.anotelly.core.ui.shell

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import app.anotelly.core.ink.BrushCatalog
import app.anotelly.core.ink.Palette
import app.anotelly.core.ink.Palettes
import app.anotelly.core.ui.*
import app.anotelly.core.ui.design.*

/** The app's settings for rows of colours: the palette in use, any other colour, and the colours used lately. Null in a preview. */
internal val LocalColours = staticCompositionLocalOf<AppSettings?> { null }

/** The colours every tool offers: the palette in use, and [now] when it is not among them. */
@Composable
internal fun paletteColours(now: Int? = null): List<Int> {
    val list = LocalColours.current?.palette?.colors?.ifEmpty { null } ?: BrushCatalog.colors
    return if (now == null || now == 0 || list.any { (it and 0xFFFFFF) == (now and 0xFFFFFF) }) list else list + (now or (0xFF shl 24))
}

/**
 * The palette in use with its colours, and everything done to palettes: choosing one, making, naming, changing, sending and removing
 * one's own (docs/features/colour-picker.md). [chosen] is the colour that can be added.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PaletteSection(settings: AppSettings, chosen: Int, alpha: Float = 1f, offer: (String, () -> Unit) -> Unit, onUse: ((Palette) -> Unit)? = null, onPick: (Int) -> Unit) {
    val p = settings.palette
    @Suppress("DEPRECATION") val clip = LocalClipboardManager.current
    var menu by remember { mutableStateOf(false) }
    var naming by remember(p.id) { mutableStateOf<String?>(null) }
    var say by remember { mutableStateOf<String?>(null) }
    val finger = LocalFingerSized.current
    val cell = if (finger) DsSize.touch else DsSize.popoverDotCell
    fun make(name: String, colors: List<Int>) { say = if (settings.addPalette(name, colors)) null else "There are ${Palettes.MAX} palettes already. Remove one first." }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(DsSpace.xs)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(DsSpace.xs)) {
            Box {
                DsChip(p.name, selected = false, onClick = { menu = true }, hasMenu = true, choice = false, compact = !finger)
                LayerMenu(menu, { menu = false }) {
                    for (o in Palettes.ready + settings.palettes) DsMenuItem(o.name, { menu = false; settings.choosePalette(o.id) }, checked = o.id == p.id)
                    DsMenuItem("New palette", { menu = false; make("My colours", listOf(chosen)) }, icon = DsIcon.Add)
                    if (settings.savedColors.isNotEmpty()) DsMenuItem("New palette from the saved colours", { menu = false; make("Saved colours", settings.savedColors) })
                    DsMenuItem("Copy of ${p.name}", { menu = false; make(p.name, p.colors) })
                    DsMenuItem("New palette from copied text", {
                        menu = false; val got = clip.getText()?.text?.let(Palettes::parse)
                        if (got == null) say = "The copied text has no colours like #1E4FD8." else make(got.first.ifEmpty { "Copied colours" }, got.second)
                    })
                }
            }
            Box(Modifier.weight(1f))
            if (p.own) {
                DsIconButton(DsIcon.Text, { naming = if (naming == null) p.name else null }, name = "Rename palette")
                DsIconButton(DsIcon.Delete, { val back = settings.removePalette(p.id); offer("${p.name} was removed.", back) }, name = "Delete palette")
            }
            DsIconButton(DsIcon.Copy, { clip.setText(AnnotatedString(p.toText())); say = "The colours are copied as text." }, name = "Copy palette as text")
        }
        naming?.let { n ->
            val done = { settings.changePalette(p.id, name = n); naming = null }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(DsSpace.xs)) { ShellField(n, { v -> naming = v.take(Palettes.NAME) }, "Name of the palette", settings.shell, Modifier.weight(1f), onDone = done); DsButton("Save", done, kind = DsButtonKind.Primary) }
        }
        FlowRow(Modifier.fillMaxWidth()) {
            for (c in p.colors) DsColorSwatch(c, selected = c == (chosen or (0xFF shl 24)), onClick = { onPick(c) }, name = "Palette ${ColorNames.nameOf(c)}", alpha = alpha, dot = true, touchWidth = cell, touchHeight = if (finger) DsSize.touch else DsSize.popoverDotCell)
        }
        if (p.colors.isEmpty()) Explain("This palette is empty. Choose a colour and add it.")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(DsSpace.xs)) {
            val has = (chosen or (0xFF shl 24)) in p.colors
            if (p.own && !has && p.colors.size < Palettes.MAX_COLORS) DsButton("Add ${ColorNames.nameOf(chosen).lowercase()}", { settings.changePalette(p.id, colors = p.colors + chosen) }, kind = DsButtonKind.Quiet, icon = DsIcon.Add)
            if (p.own && has) DsButton("Take ${ColorNames.nameOf(chosen).lowercase()} out", { val was = p.colors; settings.changePalette(p.id, colors = p.colors - (chosen or (0xFF shl 24))); offer("The colour was taken out.") { settings.changePalette(p.id, colors = was) } }, kind = DsButtonKind.Quiet)
            if (onUse != null && p.colors.isNotEmpty()) DsButton("Use for this pen", { onUse(p) }, kind = DsButtonKind.Quiet)
        }
        say?.let { Explain(it) }
    }
}
