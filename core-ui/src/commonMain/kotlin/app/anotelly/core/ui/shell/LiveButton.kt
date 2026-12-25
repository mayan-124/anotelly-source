package app.anotelly.core.ui.shell

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.anotelly.core.ink.recognition.ModelState
import app.anotelly.core.model.ElementKind
import app.anotelly.core.model.PageElement
import app.anotelly.core.ui.*
import app.anotelly.core.ui.design.*

/** The switch for Beautify while writing on the top bar; it opens a panel with the fonts and the words changed last (docs/features/live-beautify.md). */
@Composable
internal fun LiveButton(ctx: ShellContext, page: DsColors, /** In a floating bar: without a disc of its own. */ bare: Boolean = false) {
    val live = ctx.editor.live ?: return
    val shell = ctx.shell; val c = Ds.colors
    Box(Modifier.anchor(shell.anchors, "live")) {
        DeskDisc(DsSize.touch, if (live.on) c.marker else if (bare) androidx.compose.ui.graphics.Color.Transparent else deskTokens(c.dark).barDisc) {
            val name = if (live.on) "Beautify while I write, on" else "Beautify while I write"
            DsTarget(name = name, onClick = { shell.closeMenus(); shell.liveOpen = !shell.liveOpen }, shortcut = "F7", shape = DsShape.full, visualHeight = DsSize.touch, visualMinWidth = DsSize.touch, look = { DsLook(androidx.compose.ui.graphics.Color.Transparent) }) {
                DsIconImage(DsIcon.LiveText, if (live.on) c.onMarker else c.onSurface, Modifier.size(DsSize.iconChrome))
            }
        }
        LiveMenu(ctx, page)
    }
}

/** Beautify's settings, hanging from whichever button opened them. */
@Composable
internal fun LiveMenu(ctx: ShellContext, page: DsColors) = CompositionLocalProvider(LocalDsColors provides page) {
    LayerMenu(ctx.shell.liveOpen, { ctx.shell.liveOpen = false }) { LivePanel(ctx, Modifier.width(332.dp).padding(horizontal = DsSpace.md, vertical = DsSpace.sm)) }
}

@Composable
private fun LivePanel(ctx: ShellContext, modifier: Modifier) = Column(modifier, verticalArrangement = Arrangement.spacedBy(DsSpace.sm)) {
    val app = ctx.app; val e = ctx.editor; val c = Ds.colors
    LiveSwitch(app)
    ReadingHelper(app)
    e.live?.let { live ->
        @Suppress("UNUSED_EXPRESSION") e.version
        val left = e.pages.getOrNull(e.viewport.currentPage)?.let { live.unsureOn(it.id) }.orEmpty()
        if (left.isNotEmpty()) {
            PopLabel("Left as your ink")
            for (u in left.asReversed()) Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(DsSpace.xs), Alignment.CenterVertically) {
                for (r in u.readings) DsChip(r, false, { live.accept(u, r) }, checkMark = false, compact = !LocalFingerSized.current)
            }
            Text("Not sure about these. Tap the right word to change it.", style = DsType.caption, color = c.onSurfaceMuted)
        }
    }
    val words = recentWords(e)
    if (words.isNotEmpty()) {
        PopLabel("Last words")
        for ((page, w) in words) LastWord(ctx, page, w)
        Text("Tap the right reading. The pencil brings your ink back.", style = DsType.caption, color = c.onSurfaceMuted)
    }
    PopLabel("Font")
    FontRow(app)
    if (app.handwriting.config.live) DsMoreOptions(title = "Options") { LiveOptions(app); ReaderChoice(app); HandChoice(app) }
}

/**
 * The device's handwriting engine is Beautify's second opinion, and without its model many more words stay ink. Where the
 * model is downloaded by the user (Android), it is offered right here.
 */
@Composable
private fun ReadingHelper(app: AppState) {
    val engine = app.recognizer?.takeIf { it.downloadable } ?: return
    val language = app.handwriting.language()
    var state by remember(language) { mutableStateOf<ModelState?>(null) }
    LaunchedEffect(language, state) {
        if (state == ModelState.Downloading) kotlinx.coroutines.delay(1000)
        if (state == null || state == ModelState.Downloading) state = runCatching { engine.modelState(language) }.getOrNull()
    }
    if (state != ModelState.Missing && state != ModelState.Downloading) return
    Text("More words change with this phone's handwriting helper. It is downloaded once and works offline.", style = DsType.caption, color = Ds.colors.onSurfaceMuted)
    DsButton(if (state == ModelState.Downloading) "Getting it…" else "Get the helper (about 25 MB)", {
        state = ModelState.Downloading
        app.launch {
            try { engine.download(language) } catch (c: kotlinx.coroutines.CancellationException) { throw c } catch (f: Exception) { app.message = f.message ?: "The download did not work. Try again." }
            state = null
        }
    }, enabled = state == ModelState.Missing)
}

/** The words changed last on the page in view, the newest first. */
@Composable
private fun recentWords(e: EditorState): List<Pair<String, PageElement>> {
    @Suppress("UNUSED_EXPRESSION") e.version
    val page = e.pages.getOrNull(e.viewport.currentPage)?.id ?: return emptyList()
    return e.elements(page).filter { it.type == ElementKind.InkText }.takeLast(4).reversed().map { page to it }
}

@Composable
private fun LastWord(ctx: ShellContext, page: String, w: PageElement) {
    val e = ctx.editor; val c = Ds.colors; val text = w.text.orEmpty()
    var typing by remember(w.id) { mutableStateOf(false) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()), Arrangement.spacedBy(DsSpace.xs), Alignment.CenterVertically) {
            for (a in (listOf(text) + w.alternates.orEmpty()).distinct().take(6)) DsChip(a, a == text, { ctx.app.correctWord(e, page, w, a) }, checkMark = false, compact = !LocalFingerSized.current)
        }
        DsIconButton(DsIcon.Text, { typing = !typing }, name = "Type the word", iconSize = DsSize.iconChrome)
        DsIconButton(DsIcon.Pen, { e.inkBack(page, w) }, name = "Show my ink again", iconSize = DsSize.iconChrome)
    }
    if (typing) {
        var typed by remember(w.id) { mutableStateOf(text) }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(DsSpace.sm)) {
            ShellField(typed, { typed = it.take(80) }, "The right word", ctx.shell, Modifier.weight(1f))
            DsButton("Use", { ctx.app.correctWord(e, page, w, typed.trim()); typing = false }, enabled = typed.isNotBlank() && typed.trim() != text)
        }
    }
}
