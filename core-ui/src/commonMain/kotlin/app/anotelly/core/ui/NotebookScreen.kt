package app.anotelly.core.ui

import app.anotelly.core.model.PageLink
import app.anotelly.core.ui.design.ConfirmButton
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import app.anotelly.core.ui.design.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import kotlinx.coroutines.flow.first
import app.anotelly.core.model.oplog.MetaKeys
import app.anotelly.core.ui.shell.NotebookShell
import app.anotelly.core.model.oplog.Operation

/**
 * The writing screen: a top bar and the page canvas. The canvas (live ink + page rendering)
 * is platform code, passed in as [canvas].
 */
@Composable
fun NotebookScreen(
    app: AppState,
    editor: EditorState,
    actions: PlatformActions,
    canvas: @Composable (Modifier) -> Unit,
) {
    // Layers below register with the editor so Esc and Back close the newest one first (see Layers.kt).
    androidx.compose.runtime.CompositionLocalProvider(LocalEditorLayers provides editor) {
        if (app.recognitionSamples == null) NotebookScreenBody(app, editor, actions, canvas)
        else Column(Modifier.fillMaxSize()) {
            if (app.labArmed) LabCopyPrompt(app)
            NotebookScreenBody(app, editor, actions, canvas)
        }
    }
}

@Composable
private fun NotebookScreenBody(
    app: AppState,
    editor: EditorState,
    actions: PlatformActions,
    canvas: @Composable (Modifier) -> Unit,
) {
    // The rename and Study timer dialogs are opened from the new shell too, so their flags live in the shell state.
    var renaming by app.shell::renameOpen
    val slop = androidx.compose.ui.platform.LocalDensity.current.density * 10f
    val motion = Modifier.pictureTarget(app,editor).pageMotion(editor, fingerDraws = { app.fingerDraws }, slopPx = slop)
    editor.imagePicker = actions.pickImage
    editor.onPdfLink = { l -> val to = l.page?.let { n -> editor.pages.firstOrNull { it.pdfPageIndex == n } }; if (to != null) app.follow(PageLink.Page(to.id)) else if (l.url != null) app.shell.webLink = l.url else app.message = "That page of the PDF is not in this notebook." }
    // The links of the page in view are looked up as soon as Select text is in hand.
    val pdfHere by remember(editor) { androidx.compose.runtime.derivedStateOf { if (editor.tools.tool == Tool.PdfText) editor.pages.getOrNull(editor.viewport.currentPage)?.pdfPageIndex else null } }
    LaunchedEffect(editor, pdfHere) { pdfHere?.let { if (editor.pdfTexts.cached(it) == null && editor.pdfTexts.load(it)?.links?.isNotEmpty() == true) editor.requestRedraw() } }
    editor.canBeautify = app.recognizer != null
    app.recognitionSamples?.let { files ->
        app.labSelection?.let { selection ->
            RecognitionLab(app, files, selection) { app.labSelection = null }
        }
    }
    val clipboard = androidx.compose.ui.platform.LocalClipboardManager.current
    editor.textClipboard = { text -> clipboard.setText(androidx.compose.ui.text.AnnotatedString(text)) }
    // Zoom and scroll settings, and where the notebook was left (saved every few seconds and on leaving).
    val zoom = app.settings.zoom
    editor.viewport.animationsEnabled = zoom.animate
    editor.viewport.flingEnabled = zoom.fling
    editor.zoomSettings = zoom
    LaunchedEffect(editor, zoom.remember) {
        if (!zoom.remember) return@LaunchedEffect
        var saved: ViewMemory? = null
        while (true) {
            kotlinx.coroutines.delay(VIEW_SAVE_MS)
            val m = editor.viewport.memory()
            if (m != null && m != saved) { saved = m; app.settings.saveView(editor.notebookId, m) }
        }
    }
    editor.sendToPage?.let { move ->
        TrackOverlay(editor) { editor.sendToPage = null }
        SendToPageDialog(editor, move)
    }
    if (editor.goToPageOpen) {
        TrackOverlay(editor) { editor.goToPageOpen = false }
        GoToPageDialog(editor) { editor.goToPageOpen = false }
    }
    NotebookShell(app, editor, actions, motion, canvas)
    if (renaming) {
        TrackOverlay(editor) { renaming = false }
        TextInputDialog("Rename notebook", "Title", editor.title, "Rename", onDismiss = { renaming = false }) {
            renaming = false
            editor.perform(listOf(Operation.EditMeta(MetaKeys.TITLE, it.trim().ifEmpty { "Untitled" })))
        }
    }
}

/**
 * The area the page canvas lives in. It clips to its own bounds, so pages that are zoomed or
 * panned past its edges can never draw over the header, the toolbar or panels next to it.
 */
@Composable
fun PageArea(
    modifier: Modifier,
    overlays: @Composable androidx.compose.foundation.layout.BoxScope.() -> Unit = {},
    viewport: Viewport? = null,
    /** Extra pointer behaviour over the whole page area (touch fling and double tap). */
    motion: Modifier = Modifier,
    canvas: @Composable (Modifier) -> Unit,
) {
    // Drives animated zoom and fling: one step per frame while the viewport is moving, idle otherwise.
    if (viewport != null) {
        LaunchedEffect(viewport) {
            while (true) {
                androidx.compose.runtime.snapshotFlow { viewport.isMoving }.first { it }
                while (true) {
                    val now = androidx.compose.runtime.withFrameMillis { it }
                    if (!viewport.tick(now)) break
                }
            }
        }
    }
    Box(modifier.clipToBounds().then(motion)) {
        canvas(Modifier.fillMaxSize())
        overlays()
    }
}

/** How often the view's place is saved while the notebook is open. */
private const val VIEW_SAVE_MS = 5000L

/** Jump to a page by number. */
@Composable
fun GoToPageDialog(editor: EditorState, onDismiss: () -> Unit) {
    val count = editor.pages.size
    var text by remember { mutableStateOf((editor.viewport.currentPage + 1).toString()) }
    val n = text.trim().toIntOrNull()
    val valid = n != null && n in 1..count
    LayerAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Go to page") },
        text = {
            androidx.compose.material3.OutlinedTextField(
                text, { text = it }, modifier = Modifier.leavesWithKeyboard(), singleLine = true, isError = !valid,
                label = { Text("Page (1 to $count)") },
            )
        },
        confirmButton = { ConfirmButton(onClick = { editor.viewport.animateToPage(n!! - 1); onDismiss() }, enabled = valid) { Text("Go") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
