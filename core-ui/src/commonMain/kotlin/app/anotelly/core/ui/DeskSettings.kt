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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.*
import androidx.compose.ui.unit.dp
import app.anotelly.core.ui.design.*
import app.anotelly.core.ui.design.Words

/*
 * Settings in the Desk style (docs/features/settings.md): a few groups with a search field. A group shows its everyday
 * settings in one card and keeps the rest under named headings that start closed. A wide window lists the groups beside
 * the chosen one.
 */

/** From this width the group list stands beside the chosen group. */
internal const val SETTINGS_TWO_PANE = 720f

internal enum class SettingsGroup(val label: String, val icon: DsIcon, val hue: Hue, val hint: String) {
    Writing("Pen and writing", DsIcon.Pen, Hue.Blue, "Finger drawing, handwriting, undo"),
    Pages("Paper and pages", DsIcon.Page, Hue.Coral, "New notebooks, zoom, pictures"),
    Appearance("Appearance", DsIcon.Palette, Hue.Violet, "Colours, toolbar, language, text size"),
    Notes("Backup and sync", DsIcon.Shield, Hue.Green, "Safety, backups, sync, locks, trash"),
    About("About", DsIcon.Info, Hue.Grey, "Version, updates, help"),
}

/** A heading inside a group that starts closed; [hint] says what is under it. */
internal enum class SettingsFold(val label: String, val hint: String) {
    Pen("Pen pressure and lines", "How hard you press, smoothing, line quality"),
    Handwriting("Handwriting", "Language, font, your words"),
    Undo("Undo and redo", "How far back you can go"),
    Zoom("Zoom and scrolling", "Double tap, gliding, remembered zoom"),
    Pictures("Pictures and imports", "Picture size and quality"),
    Reading("Text size and contrast", "Bigger text, stronger contrast"),
    Backup("Backup and restore", "Every day, or bring a backup back"),
    Sync("Sync", "The same notes on PC and tablet"),
    Lock("Locked notebooks", "Passcode and fingerprint"),
    Trash("Trash", "When deleted notebooks are removed"),
    Licences("Licences", ""),
    Developer("For developers", ""),
}

/**
 * One block of settings. Search knows it by its [name] and [keywords]; one with a [fold] waits under that heading.
 */
internal class SettingsItem(val group: SettingsGroup, val name: String, val keywords: String, val fold: SettingsFold? = null, val content: @Composable () -> Unit) {
    /** Where it is, as said above a search result. */
    val place get() = listOfNotNull(group.label, fold?.label)
}

/** Every word typed is somewhere in the group's name or the row's words. */
internal fun settingsMatch(query: String, group: SettingsGroup, keywords: String): Boolean = searchScore(query, "", keywords, group.label) > 0

/** What [query] finds, the best first. Names are also looked for as they are shown, in the app's language. */
internal fun searchSettings(query: String, items: List<SettingsItem>): List<SettingsItem> {
    val terms = searchTerms(query)
    fun rank(typos: Boolean): List<SettingsItem> {
        val found = items.map { item ->
            val name = "${item.name} ${Words.say(item.name)}"
            val place = item.place.joinToString(" ") { "$it ${Words.say(it)}" }
            val own = terms.any { searchScore(it, name, item.keywords, "", typos) > 0 }
            Triple(item, searchScore(query, name, item.keywords, place, typos), own)
        }.filter { it.second > 0 }
        // A whole group is listed for its own name only when no setting itself answers.
        return found.filter { it.third }.ifEmpty { found }.sortedByDescending { it.second }.map { it.first }
    }
    return rank(false).ifEmpty { rank(true) }
}

private fun settingsItems(
    app: AppState, actions: PlatformActions, versionName: String, onPenTest: (() -> Unit)?, inputSection: (@Composable (more: Boolean) -> Unit)?,
): List<SettingsItem> {
    val s = app.settings
    return buildList {
        fun add(group: SettingsGroup, name: String, keywords: String, fold: SettingsFold? = null, content: @Composable () -> Unit) =
            add(SettingsItem(group, name, keywords, fold, content))
        val writing = SettingsGroup.Writing
        if (inputSection != null) {
            add(writing, "Mouse draws, side button", "stylus tablet eraser erase click") { inputSection(false) }
            add(writing, "Pen pressure and smoothing", "pen input curve soft hard tablet ink wintab mouse test stylus wobble shaky diagnostics not working", SettingsFold.Pen) { inputSection(true) }
        } else {
            add(writing, "Finger draws", "stylus pan zoom touch hand palm") { FingerDrawsSetting(s) }
            add(writing, "Pen pressure", "curve strength soft hard test stylus thick thin", SettingsFold.Pen) { PressureBlock(s) }
        }
        add(writing, "Scribble to erase", "rub out delete scratch gesture eraser") { ScribbleEraseSetting(s) }
        if (app.recognizer != null) {
            add(writing, "Beautify while I write", "handwriting font neat tidy improve convert") { LiveSwitch(app) }
            add(writing, "Handwriting", "text language model beautify recognition words dictionary lettering font straighten neat convert read", SettingsFold.Handwriting) {
                HandwritingSettingsSection(app)
            }
        }
        add(writing, "Shapes and highlighter", "snap editable straight line gestures behind ink under marker order circle square") {
            PenGestureSettings(s)
            HighlighterOrderSetting(s)
        }
        if (app.brushQualitySetting) {
            add(writing, "Line quality", "brush live drawing speed compatibility lag slow flicker smooth", SettingsFold.Pen) {
                Label("Line quality")
                BrushQualityBlock(s)
            }
            if (inputSection == null) add(writing, "Show drawing speed", "frame time diagnostics panel lag slow", SettingsFold.Pen) { DiagnosticsSetting(s) }
        }
        actions.lightDrawing?.let { d -> add(writing, "Use less memory", "ram graphics card gpu slow computer performance", SettingsFold.Pen) { LightDrawingSetting(d) } }
        if (onPenTest != null) add(writing, "Test the pen", "debug overlay not working", SettingsFold.Pen) { PenTestButton(onPenTest) }
        add(writing, "Undo and redo", "history steps two finger three finger tap back mistake", SettingsFold.Undo) { UndoSettingsSection(app) }

        val pages = SettingsGroup.Pages
        add(pages, "Paper and page size", "new notebooks template default lined grid blank a4 letter portrait landscape") { NewNotebookSettings(s) }
        add(pages, "Zoom and scrolling", "pages fit width double tap fling glide animate remember resize view", SettingsFold.Zoom) { PagesZoomSettingsSection(app) }
        add(pages, "Pictures and imports", "photo image jpeg quality paste shared files size", SettingsFold.Pictures) { PictureOptions(s) }

        val look = SettingsGroup.Appearance
        add(look, "Theme and colours", "light dark mode night black system color slate forest rose violet mono linen ink") { ThemeSetting(s) }
        add(look, "Dark paper", "night mode black pages eyes") { DarkPaperSetting(s) }
        add(look, "Toolbar", "floating shelf position left right handed mirror quick colours widths arrange tools buttons order customise move hide") { LayoutSettings(s) }
        add(look, "Language", "hindi spanish french german english translate") { LanguageSetting(s) }
        add(look, "Text size and contrast", "font large bigger small letters strong accessibility eyes read", SettingsFold.Reading) { ReadingSetting(s) }

        val notes = SettingsGroup.Notes
        add(notes, "Are my notes safe?", "saved save backup test check damaged repair crash report space disk health lost") { SafetySettings(app, actions) }
        if (hasBackup(actions)) add(notes, "Backup and restore", "import export notebook file every day daily weekly automatic folder copy recover", SettingsFold.Backup) { BackupSettings(app, actions) }
        if (app.sync.platform != null) add(notes, "Sync", "devices tablet phone pc wifi wi-fi cloud folder onedrive google drive dropbox pairing share transfer", SettingsFold.Sync) { SyncSettings(app) }
        if (app.vault.engine != null) add(notes, "Locked notebooks", "lock passcode password pin fingerprint face encrypt private secure", SettingsFold.Lock) { VaultSettings(app) }
        add(notes, "Trash", "bin recycle deleted delete remove retention days restore", SettingsFold.Trash) { TrashSettings(app) }

        val about = SettingsGroup.About
        add(about, "Version and updates", "new update crash report") { AboutSettings(app, versionName) }
        add(about, "Sample notebook", "help tutorial welcome learn guide example") { SampleSetting(app) }
        add(about, "Licences", "licenses file format icons open source credits", SettingsFold.Licences) { LicenceSettings(app) }
        add(about, "For developers", "design theme debug component gallery", SettingsFold.Developer) { DeveloperSettings(app) }
    }
}

@Composable
internal fun DeskSettings(
    app: AppState,
    actions: PlatformActions,
    versionName: String,
    onPenTest: (() -> Unit)?,
    inputSection: (@Composable (more: Boolean) -> Unit)?,
) {
    val c = Ds.colors
    var query by remember { mutableStateOf("") }
    var chosen by remember { mutableStateOf(app.settingsAt ?: SettingsGroup.Writing) }
    // Android, narrow window: the groups are a list, and this is the one that was opened from it.
    val android = LocalAndroidUi.current
    var opened by remember { mutableStateOf<SettingsGroup?>(null) }
    LaunchedEffect(app.settingsAt) { app.settingsAt?.let { chosen = it; opened = it; app.settingsAt = null } }
    // The headings that are open, kept while the screen is.
    var folds by remember { mutableStateOf(emptySet<SettingsFold>()) }
    LaunchedEffect(app.settingsFold) { app.settingsFold?.let { folds = folds + it; app.settingsFold = null } }
    val flip: (SettingsFold) -> Unit = { folds = if (it in folds) folds - it else folds + it }
    val items = settingsItems(app, actions, versionName, onPenTest, inputSection)
    val groups = SettingsGroup.entries.filter { g -> items.any { it.group == g } }
    fun goTo(item: SettingsItem) {
        query = ""
        chosen = item.group
        opened = item.group
        item.fold?.let { folds = folds + it }
    }
    // With a keyboard, typing on arriving searches at once. Never on a touch screen, where it would raise the keyboard.
    val focus = remember { FocusRequester() }

    BoxWithConstraints(Modifier.fillMaxSize().background(c.surface)) {
        val twoPane = maxWidth.value >= SETTINGS_TWO_PANE
        val insets = WindowInsets.systemBars.union(WindowInsets.displayCutout)
        val current = if (chosen in groups) chosen else groups.first()
        @Composable fun header() = Row(Modifier.fillMaxWidth().padding(vertical = DsSpace.sm), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(DsSpace.xs)) {
            DsIconButton(DsIcon.Back, { app.back() }, name = "Back", iconSize = DsSize.iconChrome, shape = DsShape.full)
            Text("Settings", style = DsType.title, color = Ds.colors.onSurface, maxLines = 1)
        }
        @Composable fun search() = DeskSearchPill(
            query, { query = it }, "Search settings",
            Modifier.fillMaxWidth().padding(bottom = DsSpace.sm).focusRequester(focus).onPreviewKeyEvent { e ->
                if (e.type != KeyEventType.KeyDown || query.isEmpty()) false
                else when (e.key) {
                    Key.Escape -> { query = ""; true }
                    Key.Enter, Key.NumPadEnter -> { searchSettings(query, items).firstOrNull()?.let(::goTo); true }
                    else -> false
                }
            },
        )
        @OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
        @Composable fun results(m: Modifier) {
            val found = searchSettings(query, items)
            SettingsScroll(m, query) {
                if (found.isEmpty()) {
                    Text("No settings match \"$query\".", style = DsType.body, color = c.onSurfaceMuted)
                    Text("Try one of these:", style = DsType.body, color = c.onSurfaceMuted)
                    androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(DsSpace.sm)) {
                        for (word in listOf("Dark", "Backup", "Finger", "Language")) DsChip(word, false, { query = word }, checkMark = false)
                    }
                }
                Spacer(Modifier.height(DsSpace.xs))
                // Grouped by where they are, in the order of the best of each.
                for ((_, rows) in found.groupBy { it.group to it.fold }) { ResultTitle(rows.first()) { goTo(rows.first()) }; SettingsCard(rows) }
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
                    Text(current.label, style = DsType.display, color = c.onSurface, modifier = Modifier.padding(top = DsSpace.md))
                    Text(current.hint, style = DsType.body, color = c.onSurfaceMuted, modifier = Modifier.padding(bottom = DsSpace.xs))
                    Group(current, items, folds, flip)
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
                SettingsScroll(Modifier.fillMaxSize(), group) { Group(group, items, folds, flip) }
            }
        } else Column(Modifier.fillMaxSize().windowInsetsPadding(insets).imePadding().padding(horizontal = DsSpace.md)) {
            header()
            search()
            if (query.isNotBlank()) results(Modifier.fillMaxSize())
            else SettingsScroll(Modifier.fillMaxSize(), "all") { for (g in groups) { GroupTitle(g); Group(g, items, folds, flip) } }
        }
        if (!android) LaunchedEffect(twoPane) { runCatching { focus.requestFocus() } }
    }
}

/** The scrolling side of the screen; [key] starts it from the top again when what it shows changes. */
@Composable
private fun SettingsScroll(modifier: Modifier, key: Any, content: @Composable ColumnScope.() -> Unit) {
    val scroll = key(key) { rememberScrollState() }
    Column(modifier.verticalScroll(scroll).padding(bottom = DsSpace.lg), verticalArrangement = Arrangement.spacedBy(DsSpace.sm), content = content)
}

/** A group's everyday rows in a card, then one card of headings that open to the rest. */
@Composable
private fun Group(group: SettingsGroup, items: List<SettingsItem>, open: Set<SettingsFold>, flip: (SettingsFold) -> Unit) {
    val rows = items.filter { it.group == group && it.fold == null }
    val folds = items.filter { it.group == group && it.fold != null }.groupBy { it.fold!! }
    if (rows.isNotEmpty()) SettingsCard(rows)
    if (folds.isEmpty()) return
    val c = Ds.colors
    val shape = RoundedCornerShape(DeskRadius.panel)
    Column(Modifier.fillMaxWidth().background(c.surfaceRaised, shape).border(1.dp, c.outline, shape).padding(vertical = DsSpace.xs)) {
        folds.entries.forEachIndexed { n, (fold, inside) ->
            if (n > 0) Box(Modifier.padding(horizontal = DsSpace.md + 4.dp).fillMaxWidth().height(1.dp).background(c.outline))
            val isOpen = fold in open
            DsTarget(
                name = fold.label, onClick = { flip(fold) }, selected = isOpen, select = DsSelect.Toggle, fillWidth = true,
                shape = RoundedCornerShape(DeskRadius.panel), tooltip = false, visualHeight = 56.dp, touchHeight = 56.dp,
                look = { i -> DsLook(stateColor(c.surfaceRaised, c.onSurface, i), androidx.compose.ui.graphics.Color.Transparent) },
            ) {
                Row(Modifier.fillMaxWidth().padding(horizontal = DsSpace.md + 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(fold.label, style = DsType.bodyStrong, color = c.onSurface)
                        if (!isOpen && fold.hint.isNotEmpty()) Text(fold.hint, style = DsType.caption, color = c.onSurfaceMuted)
                    }
                    DsIconImage(if (isOpen) DsIcon.ChevronUp else DsIcon.ChevronDown, c.onSurfaceMuted, Modifier.size(DsSize.iconChrome))
                }
            }
            if (isOpen) Column(Modifier.fillMaxWidth().padding(horizontal = DsSpace.md + 4.dp).padding(bottom = DsSpace.sm)) { Rows(inside) }
        }
    }
}

@Composable
private fun Rows(rows: List<SettingsItem>) {
    rows.forEachIndexed { n, item ->
        if (n > 0) Box(Modifier.padding(vertical = DsSpace.sm).fillMaxWidth().height(1.dp).background(Ds.colors.outline))
        key(item.group, item.name) { Column(Modifier.fillMaxWidth()) { item.content() } }
    }
}

@Composable
private fun SettingsCard(rows: List<SettingsItem>) {
    val c = Ds.colors
    val shape = RoundedCornerShape(DeskRadius.panel)
    Column(Modifier.fillMaxWidth().background(c.surfaceRaised, shape).border(1.dp, c.outline, shape).padding(horizontal = DsSpace.md + 4.dp, vertical = DsSpace.md)) { Rows(rows) }
}

/** A group in the list: its picture and name; the whole line opens it. */
@Composable
private fun GroupRow(group: SettingsGroup, open: () -> Unit) {
    val c = Ds.colors
    DsTarget(
        name = group.label, onClick = open, fillWidth = true, tooltip = false, shape = RoundedCornerShape(DeskRadius.panel), visualHeight = 68.dp, touchHeight = 68.dp,
        look = { i -> DsLook(stateColor(c.surfaceRaised, c.onSurface, i), c.outline) },
    ) {
        Row(Modifier.fillMaxWidth().padding(horizontal = DsSpace.md), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.size(32.dp).background(group.hue.tile, DsShape.small), contentAlignment = Alignment.Center) { DsIconImage(group.icon, androidx.compose.ui.graphics.Color.White, Modifier.size(20.dp)) }
            Column(Modifier.weight(1f)) {
                Text(group.label, style = DsType.bodyStrong, color = c.onSurface)
                Text(group.hint, style = DsType.caption, color = c.onSurfaceMuted)
            }
            DsIconImage(DsIcon.Forward, c.onSurfaceMuted, Modifier.size(DsSize.iconChrome))
        }
    }
}

@Composable
private fun GroupTitle(group: SettingsGroup) = Row(Modifier.padding(top = DsSpace.md), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
    Box(Modifier.size(28.dp).background(group.hue.tile, DsShape.small), contentAlignment = Alignment.Center) { DsIconImage(group.icon, androidx.compose.ui.graphics.Color.White, Modifier.size(18.dp)) }
    Text(group.label, style = DsType.section, color = Ds.colors.onSurface)
}

/** Where a search result lives; a tap goes there. */
@Composable
private fun ResultTitle(item: SettingsItem, open: () -> Unit) {
    val c = Ds.colors
    DsTarget(
        name = "Open ${item.place.last()}", onClick = open, fillWidth = true, tooltip = false, shape = RoundedCornerShape(DeskRadius.panel), visualHeight = DsSize.touch,
        look = { i -> DsLook(stateColor(c.surface, c.onSurface, i), androidx.compose.ui.graphics.Color.Transparent) },
    ) {
        Row(Modifier.fillMaxWidth().padding(horizontal = DsSpace.sm), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(Modifier.size(24.dp).background(item.group.hue.tile, DsShape.small), contentAlignment = Alignment.Center) { DsIconImage(item.group.icon, androidx.compose.ui.graphics.Color.White, Modifier.size(16.dp)) }
            Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                item.place.forEachIndexed { n, part ->
                    if (n > 0) Text("›", style = DsType.bodyStrong, color = c.onSurfaceMuted)
                    Text(part, style = DsType.bodyStrong, color = if (n == item.place.lastIndex) c.onSurface else c.onSurfaceMuted, maxLines = 1)
                }
            }
            DsIconImage(DsIcon.Forward, c.onSurfaceMuted, Modifier.size(DsSize.iconChrome))
        }
    }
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
    Text("For menus and buttons, not pages.", style = DsType.caption, color = Ds.colors.onSurfaceMuted)
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun LanguageSetting(s: AppSettings) {
    Label("Language")
    androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(DsSpace.sm)) {
        DsChip("As on this device", s.language.isEmpty(), { s.updateLanguage("") }, checkMark = false)
        for ((tag, name) in Words.languages) DsChip(name, s.language == tag, { s.updateLanguage(tag) }, checkMark = false)
    }
    if (Words.tag != "en") Text("AI translation, not checked yet.", style = DsType.caption, color = Ds.colors.onSurfaceMuted)
}

@Composable
private fun LightDrawingSetting(d: StartSwitch) {
    var on by remember(d) { mutableStateOf(d.on()) }
    SwitchRow("Use less memory", "Saves memory, may be slower. Restart needed.", on) { d.set(it); on = d.on() }
}
