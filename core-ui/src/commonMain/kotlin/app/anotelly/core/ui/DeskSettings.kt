package app.anotelly.core.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import app.anotelly.core.ui.design.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.anotelly.core.ui.design.*

/*
 * Settings in the Desk style (docs/features/desk-shell.md 14.3): the same settings as the plain screen, in groups with a
 * search field. A wide window lists the groups beside the chosen one; a narrow one stacks them all.
 */

/** From this width the group list stands beside the chosen group. */
internal const val SETTINGS_TWO_PANE = 720f

internal enum class SettingsGroup(val label: String, val icon: DsIcon, val hue: Hue) {
    Safety("Are my notes safe?", DsIcon.Shield, Hue.Green),
    Input("Pen and input", DsIcon.Pen, Hue.Blue),
    Layout("Layout", DsIcon.Grid, Hue.Violet),
    Handwriting("Handwriting", DsIcon.Convert, Hue.Teal),
    NewNotebooks("New notebooks", DsIcon.Page, Hue.Green),
    Pages("Pages and zoom", DsIcon.ZoomIn, Hue.Coral),
    History("Undo and redo", DsIcon.Undo, Hue.Rose),
    Library("Library and backup", DsIcon.Library, Hue.Yellow),
    Sync("Sync", DsIcon.Sync, Hue.Teal),
    Lock("Locked notebooks", DsIcon.Lock, Hue.Coral),
    Appearance("Appearance", DsIcon.Palette, Hue.Violet),
    Developer("Developer", DsIcon.Sliders, Hue.Grey),
    About("About", DsIcon.Info, Hue.Blue),
}

/** One row of settings. [keywords] are the words search finds it by; an [advanced] one is folded away in its group. */
internal class SettingsItem(val group: SettingsGroup, val keywords: String, val advanced: Boolean = false, val content: @Composable () -> Unit)

/** Every word typed is somewhere in the group's name or the row's words. */
internal fun settingsMatch(query: String, group: SettingsGroup, keywords: String): Boolean {
    val text = "${group.label} $keywords".lowercase()
    return query.lowercase().split(' ').filter { it.isNotEmpty() }.all { it in text }
}

private fun settingsItems(
    app: AppState, actions: PlatformActions, versionName: String, onPenTest: (() -> Unit)?, inputSection: (@Composable () -> Unit)?,
): List<SettingsItem> {
    val s = app.settings
    return buildList {
        fun add(group: SettingsGroup, keywords: String, advanced: Boolean = false, content: @Composable () -> Unit) =
            add(SettingsItem(group, keywords, advanced, content))
        add(SettingsGroup.Safety, "safe saved save backup restore test check damaged repair crash report space disk health") { SafetySettings(app, actions) }
        if (inputSection != null) add(SettingsGroup.Input, "pen input pressure curve tablet ink mouse test stylus") { inputSection() }
        else {
            add(SettingsGroup.Input, "finger draws stylus pan zoom touch") { FingerDrawsSetting(s) }
            add(SettingsGroup.Input, "pressure curve strength test stylus", advanced = true) { PressureBlock(s) }
        }
        if (app.brushQualitySetting) {
            add(SettingsGroup.Input, "brush quality live drawing frame time compatibility lag flicker", advanced = true) {
                Label("Brush quality")
                BrushQualityBlock(s)
            }
            if (inputSection == null) add(SettingsGroup.Input, "diagnostics frame time panel", advanced = true) { DiagnosticsSetting(s) }
        }
        add(SettingsGroup.Input, "scribble erase rub snap shapes editable straight highlighter line gestures") { PenGestureSettings(s) }
        add(SettingsGroup.Input, "highlighter behind ink under writing marker order") { HighlighterOrderSetting(s) }
        if (onPenTest != null) add(SettingsGroup.Input, "pen test debug overlay", advanced = true) { PenTestButton(onPenTest) }
        add(SettingsGroup.Layout, "tool shelf position left-handed mirror quick colours widths arrange toolbar tools order customise") { LayoutSettings(s) }
        if (app.recognizer != null) add(SettingsGroup.Handwriting, "handwriting text language model beautify recognition words dictionary lettering straighten") {
            HandwritingSettingsSection(app)
        }
        add(SettingsGroup.NewNotebooks, "Pictures and imports JPEG quality paste", true) { PictureOptions(s) }
        add(SettingsGroup.NewNotebooks, "paper template page size default") { NewNotebookSettings(s) }
        add(SettingsGroup.Pages, "pages zoom fit double tap fling scroll view units") { PagesZoomSettingsSection(app) }
        add(SettingsGroup.History, "undo redo history steps two finger three finger tap") { UndoSettingsSection(app) }
        add(SettingsGroup.Library, "trash retention delete") { TrashSettings(app) }
        if (hasBackup(actions)) add(SettingsGroup.Library, "backup restore import notebook file") { BackupSettings(app, actions) }
        if (app.sync.platform != null) add(SettingsGroup.Sync, "sync devices tablet pc wifi wi-fi cloud folder onedrive google drive dropbox pairing") { SyncSettings(app) }
        if (app.vault.engine != null) add(SettingsGroup.Lock, "lock passcode password fingerprint face encrypt private") { VaultSettings(app) }
        add(SettingsGroup.Appearance, "language hindi spanish french german english translate") { LanguageSetting(s) }
        add(SettingsGroup.Appearance, "text size large small letters contrast strong accessibility eyes read") { ReadingSetting(s) }
        add(SettingsGroup.Appearance, "theme light dark system colour colours slate forest rose indigo mono desk") { ThemeSetting(s) }
        add(SettingsGroup.Appearance, "dark paper pages ink") { DarkPaperSetting(s) }
        actions.lightDrawing?.let { d -> add(SettingsGroup.Appearance, "memory ram less light graphics card gpu slow computer performance", advanced = true) { LightDrawingSetting(d) } }
        add(SettingsGroup.Developer, "design theme debug component gallery") { DeveloperSettings(app) }
        add(SettingsGroup.About, "help sample notebook tutorial welcome learn") { SampleSetting(app) }
        add(SettingsGroup.About, "version licence file format icons") { AboutSettings(app, versionName) }
    }
}

@Composable
internal fun DeskSettings(
    app: AppState,
    actions: PlatformActions,
    versionName: String,
    onPenTest: (() -> Unit)?,
    inputSection: (@Composable () -> Unit)?,
) {
    val c = Ds.colors
    var query by remember { mutableStateOf("") }
    var chosen by remember { mutableStateOf(app.settingsAt ?: SettingsGroup.Input) }
    // Android, narrow window: the groups are a list, and this is the one that was opened from it.
    val android = LocalAndroidUi.current
    var opened by remember { mutableStateOf<SettingsGroup?>(null) }
    LaunchedEffect(app.settingsAt) { app.settingsAt?.let { chosen = it; opened = it; app.settingsAt = null } }
    val items = settingsItems(app, actions, versionName, onPenTest, inputSection)
    val groups = SettingsGroup.entries.filter { g -> items.any { it.group == g } }

    BoxWithConstraints(Modifier.fillMaxSize().background(c.surface)) {
        val twoPane = maxWidth.value >= SETTINGS_TWO_PANE
        val insets = WindowInsets.systemBars.union(WindowInsets.displayCutout)
        val current = if (chosen in groups) chosen else groups.first()
        @Composable fun header() = Row(Modifier.fillMaxWidth().padding(vertical = DsSpace.sm), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(DsSpace.xs)) {
            DsIconButton(DsIcon.Back, { app.back() }, name = "Back", iconSize = DsSize.iconChrome, shape = DsShape.full)
            Text("Settings", style = DsType.title, color = Ds.colors.onSurface, maxLines = 1)
        }
        @Composable fun search() = DeskSearchPill(query, { query = it }, "Search settings", Modifier.fillMaxWidth().padding(bottom = DsSpace.sm))
        @Composable fun results(m: Modifier) {
            val found = items.filter { settingsMatch(query, it.group, it.keywords) }
            SettingsScroll(m, query) {
                if (found.isEmpty()) Text("No settings match \"$query\".", style = DsType.body, color = c.onSurfaceMuted)
                for (g in groups) {
                    val rows = found.filter { it.group == g }
                    if (rows.isNotEmpty()) { GroupTitle(g); SettingsCard(rows) }
                }
            }
        }
        if (twoPane) Row(Modifier.fillMaxSize()) {
            Column(
                Modifier.background(deskTokens(c.dark).band.background).windowInsetsPadding(insets.only(WindowInsetsSides.Vertical + WindowInsetsSides.Start)).width(248.dp).fillMaxHeight().padding(horizontal = 12.dp),
            ) {
                OnBand { Column { header(); search() } }
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(bottom = DsSpace.md)) {
                    OnBand { Column { for (g in groups) NavRow(g.label, g.icon, g == current && query.isBlank(), { query = ""; chosen = g }, tile = g.hue.tile) } }
                }
            }
            Box(Modifier.weight(1f).fillMaxHeight().windowInsetsPadding(insets.only(WindowInsetsSides.Vertical + WindowInsetsSides.End)).imePadding().padding(horizontal = DsSpace.lg), contentAlignment = Alignment.TopCenter) {
                val column = Modifier.widthIn(max = 760.dp).fillMaxSize()
                if (query.isNotBlank()) results(column)
                else SettingsScroll(column, current) {
                    Text(current.label, style = DsType.display, color = c.onSurface, modifier = Modifier.padding(top = DsSpace.md, bottom = DsSpace.xs))
                    Group(current, items)
                }
            }
        } else if (android) Column(Modifier.fillMaxSize().windowInsetsPadding(insets).imePadding().padding(horizontal = DsSpace.md)) {
            val group = opened?.takeIf { it in groups }
            if (group == null) {
                header()
                search()
                if (query.isNotBlank()) results(Modifier.fillMaxSize())
                else SettingsScroll(Modifier.fillMaxSize(), "list") { for (g in groups) GroupRow(g) { opened = g } }
            } else {
                // Back, on the screen or the system's, goes to the list first.
                TrackLayer { opened = null }
                Row(Modifier.fillMaxWidth().padding(vertical = DsSpace.sm), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(DsSpace.xs)) {
                    DsIconButton(DsIcon.Back, { opened = null }, name = "Back to Settings", iconSize = DsSize.iconChrome, shape = DsShape.full)
                    Text(group.label, style = DsType.title, color = c.onSurface, maxLines = 2)
                }
                SettingsScroll(Modifier.fillMaxSize(), group) { Group(group, items) }
            }
        } else Column(Modifier.fillMaxSize().windowInsetsPadding(insets).imePadding().padding(horizontal = DsSpace.md)) {
            header()
            search()
            if (query.isNotBlank()) results(Modifier.fillMaxSize())
            else SettingsScroll(Modifier.fillMaxSize(), "all") { for (g in groups) { GroupTitle(g); Group(g, items) } }
        }
    }
}

/** The scrolling side of the screen; [key] starts it from the top again when what it shows changes. */
@Composable
private fun SettingsScroll(modifier: Modifier, key: Any, content: @Composable ColumnScope.() -> Unit) {
    val scroll = key(key) { rememberScrollState() }
    Column(modifier.verticalScroll(scroll).padding(bottom = DsSpace.lg), verticalArrangement = Arrangement.spacedBy(DsSpace.sm), content = content)
}

/** A group's rows in a card, then its advanced rows folded under Advanced. */
@Composable
private fun Group(group: SettingsGroup, items: List<SettingsItem>) {
    val rows = items.filter { it.group == group && !it.advanced }
    val advanced = items.filter { it.group == group && it.advanced }
    if (rows.isNotEmpty()) SettingsCard(rows)
    if (advanced.isEmpty()) return
    var open by remember(group) { mutableStateOf(false) }
    val c = Ds.colors
    DsTarget(
        name = "Advanced", onClick = { open = !open }, selected = open, select = DsSelect.Toggle, fillWidth = true,
        shape = RoundedCornerShape(DeskRadius.panel), tooltip = false, visualHeight = DsSize.touch,
        look = { i -> DsLook(stateColor(c.surfaceRaised, c.onSurface, i), c.outline) },
    ) {
        Row(Modifier.fillMaxWidth().padding(horizontal = DsSpace.md + 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Advanced", style = DsType.bodyStrong, color = c.onSurface, modifier = Modifier.weight(1f))
            DsIconImage(if (open) DsIcon.ChevronUp else DsIcon.ChevronDown, c.onSurfaceMuted, Modifier.size(DsSize.iconChrome))
        }
    }
    if (open) SettingsCard(advanced)
}

@Composable
private fun SettingsCard(rows: List<SettingsItem>) {
    val c = Ds.colors
    val shape = RoundedCornerShape(DeskRadius.panel)
    Column(Modifier.fillMaxWidth().background(c.surfaceRaised, shape).border(1.dp, c.outline, shape).padding(horizontal = DsSpace.md + 4.dp, vertical = DsSpace.md)) {
        rows.forEachIndexed { n, item ->
            if (n > 0) Box(Modifier.padding(vertical = DsSpace.sm).fillMaxWidth().height(1.dp).background(c.outline))
            key(item.group, item.keywords) { Column(Modifier.fillMaxWidth()) { item.content() } }
        }
    }
}

/** A group in the list: its picture and name; the whole line opens it. */
@Composable
private fun GroupRow(group: SettingsGroup, open: () -> Unit) {
    val c = Ds.colors
    DsTarget(
        name = group.label, onClick = open, fillWidth = true, tooltip = false, shape = RoundedCornerShape(DeskRadius.panel), visualHeight = 56.dp, touchHeight = 56.dp,
        look = { i -> DsLook(stateColor(c.surfaceRaised, c.onSurface, i), c.outline) },
    ) {
        Row(Modifier.fillMaxWidth().padding(horizontal = DsSpace.md), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.size(32.dp).background(group.hue.tile, DsShape.small), contentAlignment = Alignment.Center) { DsIconImage(group.icon, androidx.compose.ui.graphics.Color.White, Modifier.size(20.dp)) }
            Text(group.label, style = DsType.bodyStrong, color = c.onSurface, modifier = Modifier.weight(1f))
            DsIconImage(DsIcon.Forward, c.onSurfaceMuted, Modifier.size(DsSize.iconChrome))
        }
    }
}

@Composable
private fun GroupTitle(group: SettingsGroup) = Row(Modifier.padding(top = DsSpace.md), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
    Box(Modifier.size(28.dp).background(group.hue.tile, DsShape.small), contentAlignment = Alignment.Center) { DsIconImage(group.icon, androidx.compose.ui.graphics.Color.White, Modifier.size(18.dp)) }
    Text(group.label, style = DsType.section, color = Ds.colors.onSurface)
}

/** Text size and contrast: for the app's own words and controls, never for what is on a page. */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun ReadingSetting(s: AppSettings) {
    Label("Text size")
    androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for ((v, name) in AppSettings.TEXT_SIZES.zip(listOf("Small", "Normal", "Large", "Larger", "Largest"))) DsChip(name, s.textSize == v, { s.updateTextSize(v) }, checkMark = false)
    }
    Label("Contrast")
    androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for ((v, name) in listOf(null to "As on this device", false to "Normal", true to "Strong")) DsChip(name, s.contrast == v, { s.updateContrast(v) }, checkMark = false)
    }
    Text("For menus, buttons and settings. Pages keep their own look.", style = DsType.caption, color = Ds.colors.onSurfaceMuted)
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun LanguageSetting(s: AppSettings) {
    Label("Language")
    androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(DsSpace.sm)) {
        DsChip("As on this device", s.language.isEmpty(), { s.updateLanguage("") }, checkMark = false)
        for ((tag, name) in Words.languages) DsChip(name, s.language == tag, { s.updateLanguage(tag) }, checkMark = false)
    }
    if (Words.tag != "en") Text("Translated by an AI. No native speaker has checked it yet.", style = DsType.caption, color = Ds.colors.onSurfaceMuted)
}

@Composable
private fun LightDrawingSetting(d: StartSwitch) {
    var on by remember(d) { mutableStateOf(d.on()) }
    SwitchRow("Use less memory", "Draws without the graphics card. Saves about 90 MB, but large screens may feel slower. Takes effect the next time Anotelly starts.", on) { d.set(it); on = d.on() }
}
