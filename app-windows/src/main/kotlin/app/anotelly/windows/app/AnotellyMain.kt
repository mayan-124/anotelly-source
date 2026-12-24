package app.anotelly.windows.app

import app.anotelly.core.perf.PerfBridge
import androidx.compose.runtime.CompositionLocalProvider
import app.anotelly.core.ui.Updates
import app.anotelly.core.ui.recover
import app.anotelly.core.ui.shell.toggleAi
import app.anotelly.core.ui.shell.toggleAtlas
import app.anotelly.core.ui.shell.toggleWeb
import app.anotelly.core.ui.shell.toggleSidePanel
import app.anotelly.core.model.BrushIds
import app.anotelly.core.ink.StampConfig
import app.anotelly.core.model.newId
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import app.anotelly.core.ui.shell.ReviewKey
import app.anotelly.core.ui.shell.ShellItems
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import app.anotelly.core.model.Affine
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.FrameWindowScope
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import app.anotelly.core.ui.AppState
import app.anotelly.core.ui.ShelfKey
import app.anotelly.core.ui.deleteTape
import app.anotelly.core.ui.openPicture
import app.anotelly.core.ui.PdfTab
import app.anotelly.core.ui.PdfMark
import app.anotelly.core.ui.copyPdfSelection
import app.anotelly.core.ui.markPdfSelection
import app.anotelly.core.ui.openPdfSearch
import app.anotelly.core.ui.toggleBookmarkHere
import app.anotelly.core.ui.copySelection
import app.anotelly.core.ui.cutSelection
import app.anotelly.core.ui.pasteAtView
import app.anotelly.core.ui.selectAll
import app.anotelly.core.ui.flipSelection
import app.anotelly.core.ui.rotateSelection90
import app.anotelly.core.ui.duplicateSelection
import app.anotelly.core.ui.liveSelection
import app.anotelly.core.ui.transformSelection
import app.anotelly.core.ui.deleteSelection
import app.anotelly.core.ui.hasConvertibleInk
import app.anotelly.core.ui.headingInk
import app.anotelly.core.ui.requestBeautify
import app.anotelly.core.ui.showOriginalInk
import app.anotelly.core.ui.selectedTapeElement
import app.anotelly.core.ui.EditorState
import app.anotelly.core.ui.SelectShape
import app.anotelly.core.ui.PictureOut
import app.anotelly.core.ui.groupSelection
import app.anotelly.core.ui.ungroupSelection
import app.anotelly.core.ui.canLockSelection
import app.anotelly.core.ui.lockSelection
import app.anotelly.core.ui.unlock
import app.anotelly.core.ui.pictureAction
import app.anotelly.core.model.ArrangeOp
import app.anotelly.core.ui.arrangeSelection
import app.anotelly.windows.canvas.PageBackgrounds
import app.anotelly.windows.pdf.PdfBackgrounds
import app.anotelly.core.ui.restMemory
import app.anotelly.core.ui.Screen
import app.anotelly.core.ui.OpenBooks
import app.anotelly.core.ui.PdfPages
import app.anotelly.core.ui.Tool
import app.anotelly.core.ui.toggleLive
import app.anotelly.core.ui.addBranch
import app.anotelly.core.ui.mindBox
import app.anotelly.core.ui.ViewCommand
import app.anotelly.core.ui.runCommand
import app.anotelly.core.ui.EraserMode
import app.anotelly.core.ui.toggleEyedropper
import app.anotelly.core.ink.EraserFilter
import app.anotelly.windows.input.AwtPenHost
import app.anotelly.windows.input.InputLog
import app.anotelly.windows.input.PenInputService
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.awt.event.WindowAdapter
import java.awt.event.WindowEvent
import java.io.File
import javax.swing.SwingUtilities

/** Entry point of the Windows app. A `.anote` path argument (file association) is imported on start. */
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
fun main(args: Array<String>) {
    if (StartCache.ARG in args) { runCatching { StartCache.rehearse() }; System.exit(0) }
    val files = AppFiles.default()
    val openFiles = args.map(::File).filter { it.isFile }
    // One copy per data folder: a second start hands its file to the running copy and ends.
    val instance = SingleInstance(files.home)
    var outcome = instance.acquire()
    // Started by a copy that is just ending after a crash: wait until it is gone.
    if (Crashes.AFTER in args) { val end = System.currentTimeMillis() + 12_000; while (outcome == SingleInstance.Outcome.Other && System.currentTimeMillis() < end) { Thread.sleep(200); outcome = instance.acquire() } }
    if (outcome == SingleInstance.Outcome.Other) {
        val taken = instance.forward(openFiles, waitMs = FORWARD_WAIT_MS)
        if (!taken) {
            runCatching {
                javax.swing.JOptionPane.showMessageDialog(
                    null,
                    "Anotelly is already running but did not answer. Close it (Task Manager) and try again.",
                    "Anotelly", javax.swing.JOptionPane.WARNING_MESSAGE,
                )
            }
        }
        System.exit(if (taken) 0 else 1)
    }
    Lightness.applyDrawing(files.home)
    val locks = NotebookLocks(files.home)
    val graph = AppGraph(files)
    InputLog.init(File(graph.files.home, "logs/input.log"))
    InputLog.log("Anotelly $APP_VERSION starting; java ${System.getProperty("java.version")}, data in ${graph.files.home}")
    AppFiles.legacyHome()?.let { old ->
        runCatching { graph.files.migrateFrom(old) }
            .onSuccess { it?.let(InputLog::log) }
            .onFailure { InputLog.log("could not move notebooks from $old: $it (they stay there; nothing was deleted)") }
    }
    val crashes = Crashes(graph.files.home)
    application {
        var app by remember { mutableStateOf<AppState?>(null) }
        var win by remember { mutableStateOf<WindowsSettings?>(null) }
        var closing by remember { mutableStateOf(false) }
        val pen = remember { PenInputService() }
        var quit: () -> Unit = {}
        LaunchedEffect(Unit) {
            val a = graph.appState()
            a.openGuard = locks::acquire
            crashes.watch(a)
            // Automatic checks and screenshots run beside the real app and must not answer for it.
            if (System.getenv("ANOTELLY_SELFTEST") != "1") a.study.reminders = WindowsReminders(a.appScope)
            a.study.load()
            if (System.getenv("ANOTELLY_SELFTEST") != "1") { a.sync.platform = WindowsSync(graph.files) { java.awt.Frame.getFrames().firstOrNull { it.isShowing }?.let { FileDialogs(it).folder("Folder for sync", "Use this folder") } }; a.sync.load() }
            val w = WindowsSettings(a).also { it.load() }
            win = w
            app = a
            if (System.getenv("ANOTELLY_SELFTEST") != "1" && !PerfRun.enabled && openFiles.isEmpty()) a.recover()
            if (System.getenv("ANOTELLY_SELFTEST") != "1" && !PerfRun.enabled) {
                StartCache.later(a.appScope, APP_VERSION, a.conservingPower)
                // Only the installed app knows where it is, and only it can be updated.
                System.getProperty("jpackage.app-path")?.let { path -> a.updates = Updates(a, WindowsUpdates(path) { quit() }, APP_VERSION) { System.currentTimeMillis() }.also { it.start() } }
            }
        }

        fun exit() {
            if (closing) return
            closing = true
            val a = app
            if (a == null) { exitApplication(); return }
            if (!a.mayClose { exit() }) { closing = false; return }
            // Text still being typed on the page is kept.
            a.editor?.textFlush?.invoke()
            a.appScope.launch {
                // The operation log is already on disk; this writes the final snapshot.
                withTimeoutOrNull(20_000) { a.sound.finish(); a.editor?.let { e -> e.session.close(); a.vault.closed(e.notebookId) } }
                pen.dispose()
                exitApplication()
            }
        }

        quit = ::exit
        CompositionLocalProvider(androidx.compose.ui.window.LocalWindowExceptionHandlerFactory provides crashes.handler) { Window(
            onCloseRequest = ::exit,
            title = "Anotelly",
            state = rememberWindowState(width = 1360.dp, height = 900.dp),
            onKeyEvent = { e -> app?.let { handleKey(it, e) } ?: false },
        ) {
            // The shell needs room for its top bar, shelf and status row.
            LaunchedEffect(window) {
                window.minimumSize = java.awt.Dimension(ShellItems.MIN_WINDOW_WIDTH_DP, ShellItems.MIN_WINDOW_HEIGHT_DP)
                // Every size, so the title bar, taskbar and Alt+Tab each get a sharp one.
                window.iconImages = listOf(16, 24, 32, 48, 64, 128, 256).mapNotNull { px -> AppGraph::class.java.getResource("/icons/icon-$px.png")?.let(javax.imageio.ImageIO::read) }
            }
            val a = app
            val w = win
            if (a == null || w == null) {
                Box(Modifier.fillMaxSize())
            } else {
                AttachPen(pen, w)
                SnapshotOnDeactivate(a)
                val actions = remember(a) { WindowsActions(a, graph.files, window) { w.curve to w.strength } }
                DisposableEffect(a,window) { val detach = actions.attachCapture(window); onDispose(detach) }
                LaunchedEffect(openFiles) { if (openFiles.isNotEmpty()) actions.incoming(openFiles,null,true) }
                // A second start (a double-clicked .anote file) hands its request to this copy.
                LaunchedEffect(instance) {
                    instance.requests { r ->
                        bringToFront(window)
                        if (r.paths.isNotEmpty()) actions.incoming(r.paths,null,true)
                    }
                }
                LaunchedEffect(Unit) {
                    if (AppSelfTest.enabled && System.getenv("ANOTELLY_UIAUDIT_SCRIPT") == null) a.settings.markDeskTipsSeen()
                    if (AppSelfTest.enabled) AppSelfTest(a, pen, window, AppSelfTest.outDir(), selfTestSteps(a, graph.files, actions)).start()
                }
                if (PerfRun.enabled) {
                    PerfBridge.Host()
                    LaunchedEffect(Unit) { a.settings.markDeskTipsSeen(); PerfRun.start(a, graph.files, window) }
                }
                a.books.pdfPages = { e -> pdfBackgrounds(graph.files, e)?.let { b -> PdfPages(b::image, b::close) } }
                WindowsRoot(a, w, pen, actions.platform, backgrounds = { e -> pdfBackgrounds(graph.files, e) })
            }
        } }
    }
}

/** How long a second start waits for the running copy to take its request. */
private const val FORWARD_WAIT_MS = 15_000L

/** Brings the window out of the taskbar and in front of the others (Windows may only flash the taskbar button). */
private fun bringToFront(window: java.awt.Frame) {
    window.extendedState = window.extendedState and java.awt.Frame.ICONIFIED.inv()
    window.isAlwaysOnTop = true
    window.toFront()
    window.requestFocus()
    window.isAlwaysOnTop = false
}

/**
 * Attaches the pen hooks to the window's page canvas once it has a native handle, and keeps
 * them attached: once a second it checks the canvas HWND and re-attaches if it is new (the
 * window's native canvas can be recreated) or was not there yet. Everything goes to the
 * AnotellyInput log.
 */
@Composable
private fun FrameWindowScope.AttachPen(pen: PenInputService, win: WindowsSettings) {
    DisposableEffect(window) {
        var lastProblem: String? = null
        fun ensure() {
            val hwnd = AwtPenHost.currentHwnd(window)
            if (hwnd != 0L && hwnd == pen.attachedHwnd) return
            if (hwnd == 0L) {
                val p = "no canvas HWND yet; canvases: ${AwtPenHost.describe(window)}"
                if (p != lastProblem) InputLog.log(p)
                lastProblem = p
                return
            }
            if (pen.attachedHwnd != 0L) {
                InputLog.log("canvas HWND changed from 0x${pen.attachedHwnd.toString(16)} to 0x${hwnd.toString(16)}: re-attaching")
            }
            InputLog.log("window canvases: ${AwtPenHost.describe(window)}")
            try {
                pen.attach(AwtPenHost(window), win.inputMode)
                lastProblem = null
            } catch (t: Throwable) {
                val p = "pen hooks could not attach: $t"
                if (p != lastProblem) InputLog.log(p)
                lastProblem = p
            }
        }
        val timer = javax.swing.Timer(1000) { ensure() }
        SwingUtilities.invokeLater { ensure(); timer.start() }
        onDispose {
            timer.stop()
            pen.dispose()
        }
    }
}

/**
 * Writes a snapshot when the window loses focus or is minimised (Android does it on pause). Soon after it is minimised, or after two
 * minutes behind other windows, the app gives back the memory it can make again (docs/features/light-quiet-fast.md).
 */
@Composable
private fun FrameWindowScope.SnapshotOnDeactivate(app: AppState) {
    DisposableEffect(window, app) {
        val rest = javax.swing.Timer(REST_AFTER_MS) { app.restMemory(); System.gc(); if (window.extendedState and java.awt.Frame.ICONIFIED != 0) Lightness.handBack() }.apply { isRepeats = false }
        fun restIn(ms: Int) { rest.initialDelay = ms; rest.restart() }
        val l = object : WindowAdapter() {
            override fun windowDeactivated(e: WindowEvent?) { app.onPause(); if (!rest.isRunning) restIn(REST_AFTER_MS) }
            override fun windowIconified(e: WindowEvent?) { app.onPause(); restIn(3_000) }
            override fun windowActivated(e: WindowEvent?) = rest.stop()
        }
        window.addWindowListener(l)
        onDispose { rest.stop(); window.removeWindowListener(l) }
    }
}

private const val REST_AFTER_MS = 120_000

/** Keys of the library: Ctrl+N new notebook, Ctrl+F search, and while selecting Ctrl+A, Delete and Esc (docs/features/home-shelf.md). */
private fun libraryKey(app: AppState, e: KeyEvent): Boolean = when {
    e.isAltPressed || e.isShiftPressed -> false
    e.isCtrlPressed -> when (e.key) {
        Key.N -> app.shelf.key(ShelfKey.New)
        Key.F -> app.shelf.key(ShelfKey.Search)
        Key.A -> app.shelf.selecting && app.shelf.key(ShelfKey.SelectAll)
        else -> false
    }
    e.key == Key.Delete -> app.shelf.selecting && app.shelf.key(ShelfKey.Delete)
    e.key == Key.Escape -> app.shelf.key(ShelfKey.Escape)
    else -> false
}

/**
 * Keyboard shortcuts not taken by a focused text field: Ctrl+Z / Ctrl+Y / Ctrl+Shift+Z undo and
 * redo, Ctrl+= / Ctrl+- / Ctrl+0 zoom, Page Up / Page Down pages, P / H / E / L tools, Esc closes the innermost layer or goes back,
 * [ / ] thinner / thicker (Shift: five steps; with the eraser: its size), I eyedropper,
 * Shift+E stroke / point eraser, Ctrl+Shift+E eraser filter, Ctrl+Shift+C colour picker,
 * Ctrl+Shift+W width menu, B / Shift+B next / previous textured brush, Ctrl+Shift+P pen settings,
 * Ctrl+Shift+D duplicate the textured brush's preset, 1 / 2 / 3 ballpoint / pen / fountain pen,
 * Ctrl+Shift+R reset the ink pen's ink values, Ctrl+Shift+B Beautify the selection, Ctrl+Shift+O show its
 * original ink, Ctrl+H the history panel, T tape tool, Delete / Backspace delete the selected
 * tape, Ctrl+Shift+T the Recall menu.
 */
internal fun handleKey(app: AppState, e: KeyEvent): Boolean {
    if (e.type != KeyEventType.KeyDown) return false
    // Ctrl+Alt+Shift+F12: the design-system component gallery (debug; also in Settings > Developer).
    if (e.isCtrlPressed && e.isAltPressed && e.isShiftPressed && e.key == Key.F12 && app.screen != Screen.Gallery) { app.openGallery(); return true }
    // Esc closes one layer per press, innermost first (dialog, menu or panel, PDF search bar, eyedropper,
    // tape bar, selection, quiet screen) and leaves the notebook only when nothing is open: see AppState.back().
    if (e.key == Key.Escape && app.screen != Screen.Library) return app.back()
    // Alt+Left is Back, one layer per press like Esc (docs/ui-navigation.md section 5).
    if (e.isAltPressed && !e.isCtrlPressed && !e.isShiftPressed && e.key == Key.DirectionLeft && app.screen != Screen.Library) return app.back()
    // Ctrl+Shift+N: a quick note, from the library or a notebook.
    if (e.isCtrlPressed && e.isShiftPressed && !e.isAltPressed && e.key == Key.N && (app.editor?.dialogsOpen ?: 0) == 0) { app.quickNote(); return true }
    if (app.screen == Screen.Library) return libraryKey(app, e)
    val editor = app.editor?.takeIf { app.screen is Screen.Notebook } ?: return false
    // Typing in a box on the page: a key the field did not use must not switch tools or undo something else.
    if (editor.textDraft != null) return false
    // Likewise while typing in a field of a sheet or the find bar.
    if (app.shell.typing && !e.isCtrlPressed && e.key != Key.F3 && e.key != Key.F11) return false
    if (!app.shell.typing && editor.overlaysOpen == 0 && e.isAltPressed && !e.isCtrlPressed) {
        if (e.key == Key.PageUp && editor.changeStudyPage(-1)) return true
        if (e.key == Key.PageDown && editor.changeStudyPage(1)) return true
    }
    // A card review: Space shows the answer, 1 to 4 grade it, Backspace takes the last answer back.
    if (!e.isCtrlPressed && !e.isAltPressed && !e.isShiftPressed) {
        val k = when (e.key) {
            Key.One, Key.NumPad1 -> ReviewKey.Again
            Key.Two, Key.NumPad2 -> ReviewKey.Hard
            Key.Three, Key.NumPad3 -> ReviewKey.Good
            Key.Four, Key.NumPad4 -> ReviewKey.Easy
            Key.Spacebar -> ReviewKey.Show
            Key.Backspace -> ReviewKey.TakeBack
            else -> null
        }
        if (k != null && app.shell.reviewKey(k)) return true
    }
    // Desk keys: Ctrl+K action search, F11 Focus mode, F2 rename (docs/features/desk-shell.md).
    val sh = app.shell
    if (e.isCtrlPressed && !e.isAltPressed && !e.isShiftPressed && e.key == Key.K && (editor.overlaysOpen == 0 || sh.searchOpen)) { sh.searchOpen = !sh.searchOpen; return true }
    if (!e.isCtrlPressed && !e.isAltPressed && e.key == Key.F11 && editor.overlaysOpen == 0) { sh.popover = null; app.focus.quiet = !app.focus.quiet; return true }
    // F7: Beautify while writing, on or off.
    if (!e.isCtrlPressed && !e.isAltPressed && (e.key == Key.F6 || e.key == Key.F4) && editor.overlaysOpen == 0) { if (e.key == Key.F6) app.toggleAi() else app.toggleWeb(); return true }
    if (!e.isCtrlPressed && !e.isAltPressed && !e.isShiftPressed && e.key == Key.F10 && app.atlas.view != null && (editor.overlaysOpen == 0 || app.shell.atlasOpen)) { app.toggleAtlas(); return true }
    if (!e.isCtrlPressed && !e.isAltPressed && e.key == Key.F7 && editor.overlaysOpen == 0) { app.toggleLive(); return true }
    // F8: record sound, or stop.
    if (!e.isCtrlPressed && !e.isAltPressed && e.key == Key.F8 && editor.overlaysOpen == 0 && app.sound.devices != null) { if (app.sound.recording) app.sound.stop() else app.sound.record(); return true }
    // F9: the Desk's docked side panel (wide windows).
    if (!e.isCtrlPressed && !e.isAltPressed && e.key == Key.F9 && sh.dockAllowed && editor.overlaysOpen == 0) { sh.popover = null; app.toggleSidePanel(); return true }
    if (!e.isCtrlPressed && !e.isAltPressed && e.key == Key.F2 && editor.overlaysOpen == 0) { sh.renameOpen = true; return true }
    // A selected box of a mind map: Tab adds a branch, Enter one beside it.
    if (!e.isCtrlPressed && !e.isAltPressed && !e.isShiftPressed && editor.overlaysOpen == 0 && sh.popover == null && editor.tools.tool == Tool.Lasso && editor.mindBox() != null) {
        if (e.key == Key.Tab) return editor.addBranch(sibling = false)
        if (e.key == Key.Enter) return editor.addBranch(sibling = true)
    }
    val vp = editor.viewport
    if (e.isCtrlPressed && e.isAltPressed && ctrlAltChord(app, editor, e)) return true
    if (e.isCtrlPressed) {
        when (e.key) {
            // Undo and redo leave the page alone while a dialog is open over it (the history panel itself is fine).
            Key.Z -> { if (editor.dialogsOpen > 0) return false; if (e.isShiftPressed) editor.redo() else editor.undo() }
            Key.Y -> { if (editor.dialogsOpen > 0) return false; editor.redo() }
            // Ctrl+H: the history panel (again to close it). Ctrl+Shift+H: highlight the picked PDF text.
            // (One branch for both: a second `Key.H` branch further down was never reached.)
            Key.H -> {
                if (e.isShiftPressed) { if (editor.overlaysOpen > 0 || !editor.markPdfSelection(PdfMark.Highlight)) return false }
                else { if (editor.dialogsOpen > 0) return false; editor.historyOpen = !editor.historyOpen }
            }
            Key.Equals, Key.Plus, Key.NumPadAdd -> editor.runCommand(ViewCommand.ZoomIn)
            Key.Minus, Key.NumPadSubtract -> editor.runCommand(ViewCommand.ZoomOut)
            // Ctrl+0 fit width, Ctrl+9 fit page, Ctrl+1 / 2 / 3: 100 / 200 / 400 %.
            Key.Zero, Key.NumPad0 -> editor.runCommand(ViewCommand.FitWidth)
            Key.Nine, Key.NumPad9 -> editor.runCommand(ViewCommand.FitPage)
            Key.One, Key.NumPad1 -> editor.runCommand(ViewCommand.Zoom100)
            Key.Two, Key.NumPad2 -> editor.runCommand(ViewCommand.Zoom200)
            Key.Three, Key.NumPad3 -> editor.runCommand(ViewCommand.Zoom400)
            // Ctrl+G go to page, Ctrl+Shift+G the pages grid, Ctrl+Enter a new page after this one.
            Key.G -> { if (editor.dialogsOpen > 0 && !editor.pagesOpen) return false; editor.runCommand(if (e.isShiftPressed) ViewCommand.PagesGrid else ViewCommand.GoToPage) }
            Key.Enter, Key.NumPadEnter -> { if (editor.dialogsOpen > 0) return false; editor.runCommand(ViewCommand.NewPageAfter) }
            // Ctrl+Shift+P: settings of the pen (or highlighter) in use.
            Key.P -> {
                if (!e.isShiftPressed) return false
                val c = editor.tools.activeConfig ?: editor.tools.penConfig
                editor.penSettingsFor = c.brushId
            }
            // Ctrl+Shift+B: Beautify the selected handwriting; Ctrl+Shift+O: show its original ink.
            // Ctrl+Shift+C: the colour picker; Ctrl+Shift+W: the width menu.
            Key.C -> {
                if (editor.overlaysOpen > 0 || e.isAltPressed) return false
                if (!e.isShiftPressed) {
                    // Ctrl+C: copy the PDF text picked with Select text, else what the lasso picked.
                    if (editor.tools.tool == Tool.PdfText && editor.pdfSelection != null) { editor.copyPdfSelection(); return true }
                    if (!editor.copySelection()) return false
                } else {
                    if (editor.tools.activeConfig == null) return false
                    editor.colorPickerOpen = true
                }
            }
            // Ctrl+X cut, Ctrl+V paste (middle of the view), Ctrl+A select the whole page, Ctrl+Shift+F flip left-right.
            // Ctrl+F: find in the PDF; Ctrl+B: bookmark this page; Ctrl+Shift+M: the contents (outline, bookmarks).
            Key.B -> {
                if (editor.overlaysOpen > 0) return false
                if (e.isShiftPressed) {
                    if (!editor.canBeautify || !editor.hasConvertibleInk()) return false
                    editor.requestBeautify()
                } else editor.toggleBookmarkHere()
            }
            Key.M -> { if (!e.isShiftPressed || editor.overlaysOpen > 0) return false; editor.pdfPanel = PdfTab.Outline }
            Key.X -> {
                if (editor.overlaysOpen > 0) return false
                // Ctrl+Shift+X: strike through the picked PDF text.
                if (e.isShiftPressed) { if (!editor.markPdfSelection(PdfMark.Strikethrough)) return false; return true }
                if (editor.liveSelection() == null) return false
                editor.cutSelection()
            }
            // Ctrl+U: underline the picked PDF text.
            Key.U -> { if (editor.overlaysOpen > 0 || !editor.markPdfSelection(PdfMark.Underline)) return false }
            Key.I -> { if (editor.overlaysOpen > 0) return false; if (e.isShiftPressed) app.capture.pickPdf?.invoke() else editor.tools.tool = Tool.Image }
            Key.J -> { if (!e.isShiftPressed || editor.overlaysOpen > 0) return false; editor.openPicture("Crop") }
            Key.V -> { if (editor.overlaysOpen > 0) return false; editor.pasteAtView(app.capture.pointer) }
            Key.A -> {
                if (editor.overlaysOpen > 0) return false
                val page = vp.layout.ids.getOrNull(vp.currentPage) ?: return false
                editor.tools.tool = Tool.Lasso
                editor.selectAll(page)
            }
            // Ctrl+T another notebook, Ctrl+W closes its tab, Ctrl+Tab goes through them, Ctrl+\ a notebook beside the page.
            Key.T -> if (e.isShiftPressed) editor.recallOpen = true else if (editor.overlaysOpen == 0) app.books.picking = OpenBooks.Pick.Tab else return false
            Key.Tab -> app.books.step(if (e.isShiftPressed) -1 else 1)
            Key.Backslash -> if (app.books.side != null) app.books.closeSide() else if (editor.overlaysOpen == 0) app.books.picking = OpenBooks.Pick.Side else return false
            Key.F -> {
                if (!e.isShiftPressed && !e.isAltPressed) {
                    // Ctrl+F: search the PDF's text.
                    if (!editor.canFind) return false
                    editor.openPdfSearch()
                } else {
                    if (editor.overlaysOpen > 0 || editor.liveSelection() == null) return false
                    editor.flipSelection(horizontal = !e.isAltPressed)
                }
            }
            // Ctrl+[ and Ctrl+]: turn the selection a quarter turn left or right.
            Key.LeftBracket, Key.RightBracket -> {
                if (editor.overlaysOpen > 0 || e.isAltPressed || editor.liveSelection() == null) return false
                editor.rotateSelection90(clockwise = e.key == Key.RightBracket)
            }
            Key.W -> {
                if (!e.isShiftPressed && editor.overlaysOpen == 0) { app.books.closeTab(editor.notebookId); return true }
                if (!e.isShiftPressed || editor.overlaysOpen > 0 || editor.tools.activeConfig == null) return false
                editor.widthMenuOpen = true
            }
            // Ctrl+Shift+E: what the eraser removes (all, pen only, highlighter only).
            Key.E -> {
                if (!e.isShiftPressed || editor.overlaysOpen > 0) return false
                val f = EraserFilter.entries
                editor.tools.eraserFilter = f[(editor.tools.eraserFilter.ordinal + 1) % f.size]
                editor.tools.tool = Tool.Eraser
            }
            Key.O -> {
                if (!e.isShiftPressed || editor.overlaysOpen > 0 || !editor.showOriginalInk()) return false
            }
            // Ctrl+Shift+T: the Recall menu (tape list, remove all).
            // Ctrl+Shift+R: put the ink pen's Advanced ink values back to its preset.
            Key.R -> {
                if (!e.isShiftPressed) return false
                val c = editor.tools.penConfig.takeIf { it.isInk && editor.tools.tool == Tool.Pen } ?: return false
                editor.tools.updateConfig(c.copy(inkParams = emptyMap()))
            }
            // Ctrl+Shift+D: duplicate the stamp brush preset in use (a copy to experiment with).
            Key.D -> {
                if (editor.overlaysOpen > 0) return false
                // Ctrl+D: duplicate the selection.
                if (!e.isShiftPressed) { if (editor.liveSelection() == null) return false; editor.duplicateSelection(); return true }
                val c = editor.tools.penConfig.takeIf { it.isStamp && editor.tools.tool == Tool.Pen } ?: return false
                editor.tools.updateConfig(StampConfig.duplicate(c, newId()))
            }
            else -> return false
        }
        return true
    }
    when (e.key) {
        Key.PageDown -> { if (editor.dialogsOpen > 0) return false; editor.runCommand(ViewCommand.NextPage) }
        Key.PageUp -> { if (editor.dialogsOpen > 0) return false; editor.runCommand(ViewCommand.PreviousPage) }
        Key.MoveHome -> { if (editor.dialogsOpen > 0) return false; editor.runCommand(ViewCommand.FirstPage) }
        Key.MoveEnd -> { if (editor.dialogsOpen > 0) return false; editor.runCommand(ViewCommand.LastPage) }
        // Arrow keys nudge a selection (1 unit, 10 with Shift); without one they scroll.
        Key.DirectionUp, Key.DirectionDown, Key.DirectionLeft, Key.DirectionRight -> {
            if (editor.dialogsOpen > 0) return false
            if (editor.liveSelection() != null) {
                val step = if (e.isShiftPressed) 10f else 1f
                val dx = when (e.key) { Key.DirectionLeft -> -step; Key.DirectionRight -> step; else -> 0f }
                val dy = when (e.key) { Key.DirectionUp -> -step; Key.DirectionDown -> step; else -> 0f }
                editor.transformSelection(Affine.translate(dx, dy), "Nudge selection")
            } else editor.runCommand(when (e.key) {
                Key.DirectionUp -> ViewCommand.ScrollUp
                Key.DirectionDown -> ViewCommand.ScrollDown
                Key.DirectionLeft -> ViewCommand.ScrollLeft
                else -> ViewCommand.ScrollRight
            })
        }
        // F3 / Shift+F3: next / previous search match.
        Key.F3 -> { if (!editor.pdfSearch.hasHits) return false; if (e.isShiftPressed) editor.pdfSearch.previous() else editor.pdfSearch.next() }
        // S: shapes, N: text (note), O: lasso (loop).
        Key.S -> { if (editor.overlaysOpen > 0) return false; editor.tools.tool = Tool.Shape }
        Key.N -> { if (editor.overlaysOpen > 0) return false; editor.tools.tool = Tool.Text }
        Key.O -> {
            if (editor.overlaysOpen > 0) return false
            if (e.isShiftPressed) { val t = editor.tools; t.selectPrefs = t.selectPrefs.copy(shape = if (t.selectPrefs.shape == SelectShape.Freeform) SelectShape.Rectangle else SelectShape.Freeform) }
            editor.tools.tool = Tool.Lasso
        }
        Key.Spacebar -> { if (editor.dialogsOpen > 0) return false; editor.runCommand(if (e.isShiftPressed) ViewCommand.PageUpBySpace else ViewCommand.PageDownBySpace) }
        // Tool letters do nothing while a dialog is open over the page (typing into a text box must not switch tools).
        Key.P -> { if (editor.overlaysOpen > 0) return false; editor.tools.tool = Tool.Pen }
        Key.H -> { if (editor.overlaysOpen > 0) return false; editor.tools.tool = Tool.Highlighter }
        // E: eraser; Shift+E: stroke or point eraser.
        Key.E -> {
            if (editor.overlaysOpen > 0) return false
            if (e.isShiftPressed) editor.tools.eraserMode = if (editor.tools.eraserMode == EraserMode.Stroke) EraserMode.Partial else EraserMode.Stroke
            editor.tools.tool = Tool.Eraser
        }
        Key.I -> { if (editor.overlaysOpen > 0) return false; editor.toggleEyedropper() }
        Key.L -> { if (editor.overlaysOpen > 0) return false; editor.tools.tool = Tool.Laser }
        Key.T -> { if (editor.overlaysOpen > 0) return false; editor.tools.tool = Tool.Tape }
        // G: paint bucket (fill).
        Key.G -> { if (editor.overlaysOpen > 0) return false; editor.tools.tool = Tool.Bucket }
        // M: select PDF text; K: cover and retype.
        Key.M -> { if (editor.overlaysOpen > 0 || editor.pdfText == null) return false; editor.tools.tool = Tool.PdfText }
        Key.K -> { if (editor.overlaysOpen > 0 || editor.pdfText == null) return false; editor.tools.tool = Tool.Cover }
        // Delete / Backspace: delete the selected tape.
        Key.Delete, Key.Backspace -> {
            if (editor.overlaysOpen > 0) return false
            val tape = editor.selectedTapeElement()
            if (tape == null) {
                // No tape picked: delete what the lasso picked.
                if (editor.liveSelection() == null) return false
                editor.deleteSelection()
            } else editor.deleteTape(editor.selectedTape!!.pageId, tape.id)
        }
        // 1 / 2 / 3: ballpoint, pen, fountain pen.
        Key.One, Key.NumPad1 -> { if (editor.overlaysOpen > 0) return false; editor.tools.selectPen(BrushIds.INK_BALLPOINT) }
        Key.Two, Key.NumPad2 -> { if (editor.overlaysOpen > 0) return false; editor.tools.selectPen(BrushIds.INK_PEN) }
        Key.Three, Key.NumPad3 -> { if (editor.overlaysOpen > 0) return false; editor.tools.selectPen(BrushIds.INK_FOUNTAIN) }
        // B / Shift+B: next / previous textured brush.
        Key.B -> { if (editor.overlaysOpen > 0) return false; editor.tools.cycleStampBrush(forward = !e.isShiftPressed) }
        // [ and ]: thinner and thicker (the pen or highlighter in use).
        Key.LeftBracket, Key.RightBracket -> {
            if (editor.overlaysOpen > 0) return false
            val up = e.key == Key.RightBracket
            if (editor.tools.tool == Tool.Eraser) {
                editor.tools.eraserRadiusDp += (if (up) 2f else -2f) * (if (e.isShiftPressed) 5 else 1)
            } else {
                var c = editor.tools.activeConfig ?: return false
                repeat(if (e.isShiftPressed) 5 else 1) { c = c.widthStep(up) }
                editor.tools.updateConfig(c)
            }
        }
        else -> return false
    }
    return true
}

/** Steps the self-test runs after the core ones (PDF, export, backup). */
internal fun selfTestSteps(app: AppState, files: AppFiles, actions: WindowsActions) =
    SelfTestSteps(app, files, actions).all() + UiAuditSteps(app, files, actions).all()

/** The PDF behind a notebook's pages, or null for a notebook without one (or a missing file). */
private fun pdfBackgrounds(files: AppFiles, editor: EditorState): PageBackgrounds? {
    if (editor.state.meta.pdf == null) return null
    val file = files.pdfFor(editor.notebookId)
    if (!file.exists()) return null
    editor.pdfText = app.anotelly.windows.pdf.WindowsPdfReader.source(file)
    return runCatching { PdfBackgrounds(file) { editor.requestRedraw() } }.getOrNull()
}

/** True when the AltGr key (reported as Ctrl+Alt) is down: those keys type characters on some layouts. */
private fun isAltGr(e: KeyEvent): Boolean {
    // Compose wraps the AWT event in an internal class; its getNativeEvent() holds the AWT event.
    val inner = e.nativeKeyEvent ?: return false
    val awt = inner as? java.awt.event.KeyEvent
        ?: runCatching { inner.javaClass.getMethod("getNativeEvent").invoke(inner) as? java.awt.event.KeyEvent }.getOrNull()
    return awt?.isAltGraphDown ?: false
}

/**
 * The Ctrl+Alt selection chords (docs/features/selection-power.md): G group, Shift+G ungroup, L lock or unlock,
 * ] / [ to front / back (Shift: one step), C copy as picture. Ignored with AltGr, while typing, over a dialog or
 * when the "Use Ctrl+Alt shortcuts" switch is off. Ctrl+Alt+F (flip) stays with the Ctrl keys.
 */
internal fun ctrlAltChord(app: AppState, editor: EditorState, e: KeyEvent): Boolean {
    if (!editor.tools.selectPrefs.ctrlAltKeys || app.shell.typing || editor.overlaysOpen > 0 || isAltGr(e)) return false
    when (e.key) {
        Key.G -> if (e.isShiftPressed) editor.ungroupSelection() else editor.groupSelection()
        Key.L -> {
            val hint = editor.lockedHint
            if (editor.canLockSelection()) editor.lockSelection() else if (hint != null) editor.unlock(hint.pageId, hint.elementId) else return false
        }
        Key.RightBracket -> editor.arrangeSelection(if (e.isShiftPressed) ArrangeOp.Forward else ArrangeOp.ToFront)
        Key.LeftBracket -> editor.arrangeSelection(if (e.isShiftPressed) ArrangeOp.Backward else ArrangeOp.ToBack)
        Key.C -> { if (editor.liveSelection() == null) return false; editor.pictureAction(PictureOut.Copy) }
        Key.H -> { if (e.isShiftPressed || editor.headingInk().isEmpty()) return false; app.shell.barPanel = "heading" }
        else -> return false
    }
    return true
}
