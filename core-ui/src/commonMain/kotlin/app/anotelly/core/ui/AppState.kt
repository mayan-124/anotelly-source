package app.anotelly.core.ui

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.anotelly.core.model.PageSize
import app.anotelly.core.model.PdfRef
import app.anotelly.core.model.Template
import app.anotelly.core.model.newId
import app.anotelly.core.storage.Folder
import app.anotelly.core.storage.LibraryFilter
import app.anotelly.core.storage.NoteStore
import app.anotelly.core.storage.NotebookSession
import app.anotelly.core.storage.NotebookSummary
import app.anotelly.core.storage.SnapshotData
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

sealed interface Screen {
    data object Library : Screen
    data class Notebook(val id: String) : Screen
    data object Settings : Screen
    /** Platform debug screen (Android: the phase 1 pen test with its overlay). */
    data object PenTest : Screen
    /** Debug: the design-system component gallery (Settings > Developer). */
    data object Gallery : Screen
}

/**
 * App-wide state and navigation. [appScope] runs on the UI thread and outlives every screen,
 * so pending saves finish after a screen closes. Every [NoteStore] call goes through [io].
 */
@Stable
class AppState(
    val store: NoteStore,
    val io: CoroutineDispatcher,
    val appScope: CoroutineScope,
    val clock: () -> Long,
    val coverRenderer: ((SnapshotData) -> ByteArray?)? = null,
    /**
     * What "finger" means on this platform, for the toolbar's draw/pan switch: fingers on
     * Android, the mouse (and touch screens, which Windows reports as a mouse) on Windows.
     */
    val pointerName: String = "Finger",
    /** Whether that pointer draws until the user changes it (Windows: the mouse draws). */
    val pointerDrawsDefault: Boolean = false,
    /** The platform draws stamp brushes: offer them in the pen picker. */
    val stampBrushes: Boolean = false,
    /** The platform's renderer honours the Brush quality and frame-time settings (Android). */
    val brushQualitySetting: Boolean = false,
    /** The platform's handwriting engine; null hides Beautify. */
    val recognizer: app.anotelly.core.ink.recognition.HandwritingRecognizer? = null,
    /**
     * The platform reports separate fingers, so two- and three-finger taps can undo and redo
     * (Android). Windows reports touch as a mouse: the settings explain the keyboard shortcuts instead.
     */
    val fingerTapGestures: Boolean = false,
    /** The platform has a keyboard shortcut for undo, redo and the history panel (Windows). */
    val historyShortcuts: Boolean = false,
    val recognitionSamples: app.anotelly.core.storage.RecognitionSamples? = null,
    val conservingPower: () -> Boolean = { false },
    searchCache: app.anotelly.core.storage.SearchCache? = null,
    /**
     * The most memory the app may use (the JVM heap limit). An open notebook keeps the strokes of at most
     * a tenth of it in memory (a drawn stroke costs about three times its data in paths and caches); pages beyond that are dropped and read again when they scroll into view,
     * so no notebook size can fill the heap (docs/features/big-notebooks.md).
     */
    val heapLimitBytes: Long = 256L shl 20,
) {
    val capture = Capture(this)
    var screen by mutableStateOf<Screen>(Screen.Library)
        private set
    internal var labSession = if (recognitionSamples == null) "" else clock().toString()
    internal var labHeld = false
    internal var labPrompt by mutableStateOf(LabPrompts.forSet(false).first())
    internal var labArmed by mutableStateOf(false)
    internal var restorePreview by mutableStateOf<RestorePreview?>(null)
    internal var labSelection by mutableStateOf<BeautifyRequest.Ink?>(null)
    var editor by mutableStateOf<EditorState?>(null)
        private set
    var busy by mutableStateOf(false)
        private set
    /**
     * A converted copy of the notebook for the export that is about to start (handwriting turned into
     * text). The platform's PDF and PNG export read it instead of the stored notebook and clear it.
     */
    var exportStateOverride: app.anotelly.core.model.NotebookState? = null

    /** The converted copy for notebook [id], once (and forgets it); null when there is none for that notebook. */
    fun takeExportOverride(id: String): app.anotelly.core.model.NotebookState? =
        exportStateOverride?.takeIf { it.meta.id == id }.also { exportStateOverride = null }

    internal var lastBackup by mutableStateOf<Long?>(null)
    internal var backupStatus by mutableStateOf("")
    /** The message on screen ([AppMessage]), or null. */
    var note by mutableStateOf<AppNote?>(null)
        private set
    /** One-line message for the user, or null. Setting it replaces the one on screen, with its action. */
    var message: String?
        get() = note?.text
        set(v) { note = v?.let { AppNote(it) } }

    /** A message with one thing to do about it ("Undo"). */
    fun offer(text: String, action: String, run: () -> Unit) { note = AppNote(text, action, run) }
    /** Closes [n] if it is still the message shown. */
    internal fun dismiss(n: AppNote) { if (note === n) note = null }

    val library = LibraryState(this)

    /** Called after a notebook is deleted, so the platform can remove its files (PDF). */
    var onNotebookDeleted: (String) -> Unit = {}
    /** Copies the files a notebook keeps outside the store (PDF) to a new notebook id. Runs on the store thread; throws when it cannot. */
    var copyNotebookFiles: (from: String, to: String) -> Unit = { _, _ -> }

    val settings = AppSettings(this)

    val focus = FocusState(this)

    /** Days with activity, for the streak (docs/features/study-flow.md). */
    val activity = ActivityState(this)

    /** Tabs and the notebook beside the page. */
    val books = OpenBooks(this)

    /** Locked notebooks. */
    val vault = VaultState(this)

    /** Exams and what to learn on which day. */
    val study = StudyState(this)

    /** The same notebooks on several devices. */
    val sync = SyncState(this)

    /** Recording and playing sound. */
    val sound = SoundState(this)

    /** The look of the library shelf and what is selected on it. */
    val shelf = ShelfState(this)

    /** Open/closed state of the new notebook shell's popover, menus and search (docs/features/desk-shell.md). */
    val shell = app.anotelly.core.ui.shell.ShellState()

    val handwriting = HandwritingSettings(this)

    /** The app's own reader of handwriting. */
    internal val reader = ReaderShelf(this)
    /** How the user writes, for the reader to get used to. */
    val hand = HandState(this)
    /** The AI study helper. */
    val ai = app.anotelly.core.ui.ai.AiState(this)
    /** The web panel. */
    val web = WebState(this)
    /** Room left on the disk with the notes, in bytes; null when unknown. */
    var freeBytes: () -> Long? = { null }
    /** The settings page to open next ([openSettings]). */
    internal var settingsAt by mutableStateOf<SettingsGroup?>(null)
    internal var settingsFold by mutableStateOf<SettingsFold?>(null)
    /** Writes down what happened when the app breaks; null where nothing keeps it (tests). */
    var crash: CrashGuard? = null
    /** Looks for new versions; null where the app cannot update itself (tests, debug builds, run from the source). */
    var updates: Updates? = null
    /** The 3D atlas. */
    val atlas = AtlasState(this)
    internal val inkIndex = HandwritingIndex(recognizer, searchCache, appScope, { pictureReader }, { vault.isProtected(it) }, conservingPower)

    /** Reads the words in photos and scans for Find. */
    var pictureReader: PictureReader? = null

    val formatVersion: Int get() = app.anotelly.core.model.format.NoteFormat.CURRENT_VERSION

    /** Fingers draw (one finger) when true; when false (default) fingers pan and zoom. */
    var fingerDraws: Boolean
        get() = settings.fingerDraws
        set(v) = settings.updateFingerDraws(v)

    /** Runs [block] on the storage thread and returns its result on the UI thread. */
    suspend fun <T> onStore(block: NoteStore.() -> T): T = withContext(io) { store.block() }

    fun launch(block: suspend CoroutineScope.() -> Unit) = appScope.launch {
        try {
            block()
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            message = e.message ?: e.toString()
        }
    }

    /**
     * Asked before a notebook opens; returns a lease to close when the notebook closes, or null to
     * refuse (Windows: another copy of the app has it open, and two copies writing one notebook lose edits).
     */
    var openGuard: ((id: String) -> AutoCloseable?)? = null
    private var lease: AutoCloseable? = null

    /** Notebooks with a session: open, being opened, or still writing their last edits. Changed on the UI thread, read on any. */
    @kotlin.concurrent.Volatile private var held = emptyList<String>()
    internal fun hold(id: String) { held = held + id }
    internal fun drop(id: String) { held = held - id }
    /** True when nothing else may change notebook [id] in the store now. Asked on the storage thread. */
    internal fun isHeld(id: String): Boolean {
        if (id in held) return true
        val guard = openGuard ?: return false
        return guard(id)?.close() == null
    }

    fun openNotebook(id: String, reviewCards: Boolean = false) {
        if (busy) return
        if (vault.isLocked(id)) {
            launch { val title = onStore { summary(id) }?.title.orEmpty(); vault.open(id, title) { openNotebook(id, reviewCards) } }
            if (editor == null) screen = Screen.Library
            return
        }
        val find = library.query.trim().takeIf { id in library.contentMatches }
        library.stopSearch()
        val newLease = openGuard?.let { guard ->
            guard(id) ?: run {
                message = "This notebook is open in another copy of Anotelly. Close it there first, or use that window."
                return
            }
        }
        busy = true
        hold(id)
        launch {
            var opened = false
            try {
                val depth = settings.historyDepth
                val keep = settings.keepHistory
                val (loaded, history, view) = onStore {
                    markOpened(id)
                    val nb = load(id, lazy = true)
                    // Undo and redo come back from the history marks in the notebook's log.
                    Triple(nb, loadHistory(id, depth), getSetting(ViewMemory.key(id)))
                }
                val session = NotebookSession(store, loaded, appScope, io, clock, coverRenderer = coverRenderer, pageBudgetBytes = heapLimitBytes / PAGE_BUDGET_DIVISOR)
                // The first page is in memory before the notebook shows; the page loader takes over from there.
                loadFirstPage(session)
                editor = EditorState(session, appScope, history.takeIf { keep }, depth).also {
                    // "Keep history" off: what the log remembers is dropped for good, so it can not come back later.
                    if (!keep && (history.undo.isNotEmpty() || history.redo.isNotEmpty())) it.clearHistory()
                    it.fingerTaps = settings.fingerTaps
                    it.tools.beautify = settings.beautify
                    it.tools.snapShapes = settings.snapShapes
                    it.tools.penGestures = settings.penGestures
                    it.tools.onGesturesChanged = { g -> settings.updatePenGestures(g) }
                    it.tools.eraseTape = settings.eraseTape
                    it.tools.onEraseTapeChanged = { v -> settings.updateEraseTape(v) }
                    it.tapeHintSeen = settings.tapeHintSeen
                    it.onTapeHintShown = { settings.markTapeHintSeen() }
                    if (reviewCards) {
                        it.cardsOpen = true
                        // Straight to the first due card; with none due the deck shows.
                        it.pageReview = app.anotelly.core.model.Srs.dueQueue(it.state.cards, clock()).map { c -> c.id }.ifEmpty { null }
                    }
                    it.searchApp = this@AppState
                    it.live = LiveBeautify(this@AppState, it)
                    if (recognitionSamples != null) it.sampleReview = { request ->
                        if (labArmed) labSelection = request
                        labArmed
                    }
                    it.tools.holdMs = settings.holdMs
                    it.tools.eraserConfig = settings.eraser
                    it.onColorUsed = { c -> settings.useColor(c) }
                    it.tools.onEraserChanged = { c -> settings.updateEraser(c) }
                    it.tools.shape = settings.shape
                    it.tools.onShapeChanged = { c -> settings.updateShape(c) }
                    it.tools.bucket = settings.bucket
                    it.tools.onBucketChanged = { c -> settings.updateBucket(c) }
                    it.tools.markup = settings.pdfMarkup
                    it.tools.onMarkupChanged = { c -> settings.updatePdfMarkup(c) }
                    it.tools.textStyle = settings.textStyle
                    it.tools.insert = settings.insert
                    it.tools.onInsertChanged = { c -> settings.updateInsert(c) }
                    it.tools.onTextStyleChanged = { c -> settings.updateTextStyle(c) }
                    it.tools.lassoMode = settings.lassoMode
                    it.tools.onLassoModeChanged = { m -> settings.updateLassoMode(m) }
                    it.tools.selectPrefs = settings.selectPrefs
                    it.tools.onSelectPrefsChanged = { p -> settings.updateSelectPrefs(p) }
                    it.tools.stampBrushes = stampBrushes
                    it.tools.penConfigs = settings.penConfigs
                    it.tools.penBrushId = settings.currentPen
                    it.tools.onPenConfigChanged = { c -> settings.updatePenConfig(c) }
                    it.tools.onPenSelected = { id -> settings.updateCurrentPen(id) }
                    settings.applyLaser(it.laser)
                    it.zoomSettings = settings.zoom
                    it.viewport.animationsEnabled = settings.zoom.animate
                    it.viewport.flingEnabled = settings.zoom.fling
                    // Back to where the notebook was left (pending until the page area has a size).
                    if (settings.zoom.remember) it.viewport.restore(ViewMemory.decode(view))
                }
                lease?.close()
                lease = newLease
                opened = true
                screen = Screen.Notebook(id)
                books.opened(id, loaded.state.meta.title)
                if (find != null) editor?.let {
                    it.openPdfSearch()
                    it.pdfSearch.query = find
                    it.pdfSearch.search()
                }
                if (!loaded.report.clean) {
                    message = "Parts of this notebook were damaged and have been rebuilt from its edit history."
                }
            } finally {
                if (!opened) { drop(id); newLease?.close(); if (editor == null) screen = Screen.Library }
                busy = false
            }
        }
    }

    /** Writes down where the open notebook's view is (zoom and place), unless "remember zoom" is off. */
    fun saveView() {
        val e = editor ?: return
        if (!settings.zoom.remember) return
        e.viewport.memory()?.let { settings.saveView(e.notebookId, it) }
    }

    private var closeAnyway = false
    /** SQLite does not always say that the disk is full, so the disk itself is asked too. */
    internal val diskFull: Boolean get() = runCatching { freeBytes() }.getOrNull()?.let { it < 20L shl 20 } == true
    /** False while changes of the open notebook are not on the disk: it asks, and does [again] when the user closes anyway. */
    fun mayClose(again: () -> Unit): Boolean {
        val t = editor?.session?.trouble?.value
        if (t == null || closeAnyway) { closeAnyway = false; return true }
        offer("Your last changes are not saved yet. " + t.asSaveTrouble(diskFull), "Close anyway") { closeAnyway = true; again() }
        return false
    }

    /** Closes the open notebook; asks first when something in it is not saved yet. */
    fun closeNotebook() { if (mayClose { closeNotebook() }) closeNow() }

    /** Closes the open notebook without asking (a lock, or after [mayClose]). */
    internal fun closeNow() {
        editor?.pdfSearch?.clear()
        labSelection = null
        labArmed = false
        val e = editor ?: return
        // Text still being typed on the page is kept.
        e.textFlush?.invoke()
        countEdits(e)
        shell.reset()
        trail = emptyList()
        saveView()
        books.renamed(e.notebookId, e.title)
        if (books.side === e) books.closeSide()
        editor = null
        screen = Screen.Library
        val l = lease
        lease = null
        launch {
            try {
                // A recording in progress keeps its last seconds.
                sound.finish()
                e.session.close()
                e.session.trouble.value?.let { message = "The last changes of \"${e.title}\" could not be saved: " + it.asSaveTrouble(diskFull).substringBefore("; Anotelly").substringBefore(" Anotelly") }
                vault.closed(e.notebookId)
            } finally {
                // Only once the last snapshot is written can another copy open the notebook.
                l?.close()
                drop(e.notebookId)
            }
            library.refresh()
            sync.now()
        }
    }

    /** Places to go back to after following links, the latest last. Empty once the library is opened. */
    var trail by mutableStateOf(emptyList<Place>())
        private set

    private fun here(): Place? = editor?.let { e -> Place(e.notebookId, e.title, e.viewport.currentPage + 1, e.viewport.memory()) }

    /** Follows a link to a page or notebook. A web address is not opened here: the caller shows it and asks first. */
    fun follow(link: app.anotelly.core.model.PageLink) {
        val e = editor ?: return
        when (link) {
            is app.anotelly.core.model.PageLink.Page -> {
                val i = e.state.pageIndex(link.pageId)
                if (i < 0) { message = "That page was deleted."; return }
                here()?.let { trail = (trail + it).takeLast(MAX_TRAIL) }
                e.viewport.animateToPage(i)
            }
            is app.anotelly.core.model.PageLink.Notebook -> launch {
                val there = onStore { summary(link.notebookId)?.takeIf { s -> trashed().none { it.id == s.id } } }
                when {
                    there == null -> message = "That notebook is no longer in the library."
                    there.id == e.notebookId -> message = "You are in that notebook."
                    editor === e && !busy -> { val back = here(); switchTo(there.id, if (back == null) trail else (trail + back).takeLast(MAX_TRAIL)) }
                }
            }
            is app.anotelly.core.model.PageLink.Model -> { atlas.ask(view = link.view); shell.webOpen = false; shell.atlasOpen = true }
            is app.anotelly.core.model.PageLink.Web -> Unit
        }
    }

    /** Back to where the last link was followed from. */
    fun goBackAlongTrail() {
        val to = trail.lastOrNull() ?: return
        val rest = trail.dropLast(1)
        val e = editor
        if (e != null && e.notebookId == to.notebookId) { trail = rest; e.viewport.restore(to.view); e.requestRedraw() }
        else if (!busy) switchTo(to.notebookId, rest)
    }

    /** Leaves the open notebook for [id] without showing the library in between. */
    internal fun switchTo(id: String, keep: List<Place> = emptyList()) {
        if (editor != null) { if (!mayClose { switchTo(id, keep) }) return; closeNow() }
        screen = Screen.Notebook(id)
        openNotebook(id)
        trail = keep
    }

    private var countedEdits: Pair<EditorState, Long>? = null

    /** Adds the steps made since the last count to today's activity. */
    private fun countEdits(e: EditorState) {
        val before = countedEdits?.takeIf { it.first === e }?.second ?: 0L
        val now = e.stepsRecorded
        countedEdits = e to now
        activity.edited((now - before).coerceIn(0L, 100_000L).toInt())
    }

    /** Closes the open notebook, if any, and starts a quick note (launcher shortcut, Ctrl+Shift+N). */
    fun quickNote() {
        if (busy || shelf.dialogs > 0) return
        if (editor != null) { if (!mayClose { quickNote() }) return; closeNow() }
        screen = Screen.Library
        library.quickNote()
    }

    /** Leaves the open notebook for [id] and starts its due cards. */
    fun reviewNotebook(id: String) {
        if (busy) return
        if (editor != null) { if (!mayClose { reviewNotebook(id) }) return; closeNow() }
        openNotebook(id, reviewCards = true)
    }

    fun openSettings() { screen = Screen.Settings }
    /** Settings, at "Your notes are safe". */
    fun openSafety() { settingsAt = SettingsGroup.Notes; openSettings() }
    fun openPenTest() { screen = Screen.PenTest }
    fun openGallery() { screen = Screen.Gallery }

    /** Handles system back. Returns false when the app should exit. */
    fun back(): Boolean = when (screen) {
        // One layer per press: a dialog, panel or selection closes before the notebook does.
        is Screen.Notebook -> {
            // The quiet screen (bars hidden) is a layer too: Esc shows the bars again.
            if (editor?.closeTopLayer() != true) { if (focus.quiet) focus.quiet = false else closeNotebook() }
            true
        }
        Screen.Settings -> {
            val preview = restorePreview
            if (preview != null) { restorePreview = null; preview.discard() }
            else { screen = Screen.Library; library.refresh() }
            true
        }
        Screen.PenTest -> { screen = Screen.Settings; true }
        Screen.Gallery -> { screen = Screen.Settings; true }
        // Selecting notebooks is a layer too: Back ends it before it leaves the app.
        Screen.Library -> if (shelf.selecting) { shelf.stopSelecting(); true } else false
    }

    /** Call when the app goes to the background: write a snapshot now. */
    fun onPause() {
        saveView()
        vault.wentAway()
        editor?.let(::countEdits)
        editor?.session?.snapshotNow()
    }
}

private const val MAX_TRAIL = 20
private const val FOLDER_COLOURS = "shelf.folderColours"

/** Name of the PDF background inside a notebook (and in exported notebook files). */
const val PDF_FILE_NAME = "background.pdf"

internal enum class LibraryLoadPhase { Loading, Searching, Ready, Partial, Error }

@Stable
class LibraryState(private val app: AppState) {
    internal var loadPhase by mutableStateOf(LibraryLoadPhase.Loading)
        private set
    private var searchJob: kotlinx.coroutines.Job? = null
    internal val contentMatches = mutableSetOf<String>()
    internal fun stopSearch() { searchJob?.cancel() }
    var searchStatus by mutableStateOf("")
        private set
    private var refreshId = 0L
    /** The query and filter [notebooks] was read for. */
    private var shownFor: Pair<String, LibraryFilter>? = null
    var folders by mutableStateOf(emptyList<Folder>())
        private set
    var notebooks by mutableStateOf(emptyList<NotebookSummary>())
        private set
    var filter by mutableStateOf<LibraryFilter>(LibraryFilter.All)
        private set
    var query by mutableStateOf("")
        private set
    var loaded by mutableStateOf(false)
        private set
    /** Every tag in the library, for the filter row. */
    var tags by mutableStateOf(emptyList<String>())
        private set

    fun refresh(): kotlinx.coroutines.Job {
        searchJob?.cancel()
        contentMatches.clear()
        searchStatus = ""
        val token = ++refreshId
        val q = query
        val f = filter
        // A reload of what is already shown (a rename, a favourite, coming back from a notebook) keeps it on screen.
        val same = loaded && shownFor == q to f
        if (!same || loadPhase == LibraryLoadPhase.Error) loadPhase = LibraryLoadPhase.Loading
        return app.launch {
            val (fs, nbs, ts) = try {
                if (q.isBlank()) {
                    val expired = app.onStore { purgeTrash() }
                    expired.forEach(app.onNotebookDeleted)
                    if (expired.isNotEmpty()) app.inkIndex.reset()
                }
                app.onStore { Triple(folders(), if (q.isBlank()) notebooks(f) else searchTitles(q), allTags()) }
            } catch (cancel: kotlinx.coroutines.CancellationException) {
                throw cancel
            } catch (failure: Exception) {
                if (token != refreshId) return@launch
                loadPhase = LibraryLoadPhase.Error
                throw failure
            }
            if (token != refreshId) return@launch
            folders = fs
            tags = ts
            if (q.isBlank() && (f is LibraryFilter.Tagged && ts.none { it.equals(f.tag, true) } ||
                    f is LibraryFilter.InFolder && fs.none { it.id == f.folderId })) {
                // Don't render results for a deleted filter under the All heading.
                selectFilter(LibraryFilter.All)
                return@launch
            }
            notebooks = nbs
            loaded = true
            shownFor = q to f
            val scanNotes = q.isNotBlank() && app.screen == Screen.Library
            loadPhase = if (scanNotes) LibraryLoadPhase.Searching else LibraryLoadPhase.Ready
            if (q.isBlank() && app.recognizer != null && app.screen == Screen.Library) searchJob = app.launch idle@ {
                kotlinx.coroutines.delay(5000)
                if (app.screen != Screen.Library || app.conservingPower() || app.busy) return@idle
                val options = app.handwriting.readingOptions()
                for (book in nbs) {
                    try {
                        if (app.screen != Screen.Library || app.conservingPower() || app.busy) return@idle
                        // One page in memory at a time: a notebook of 1,000 pages must not be read whole just to be indexed.
                        val reader = app.onStore { openLibraryFind(book.id) }
                        for (pageId in reader.pageIds) {
                            kotlinx.coroutines.delay(150)
                            if (app.screen != Screen.Library || app.conservingPower() || app.busy) return@idle
                            val snapshot = app.onStore { reader.page(pageId) }?.toSearchPage() ?: break
                            if (snapshot.ink.isNotEmpty() || snapshot.pictures.isNotEmpty()) app.inkIndex.find(book.id, snapshot, options, "") { app.onStore { assetBytes(book.id, it) } }
                        }
                    } catch (cancel: kotlinx.coroutines.CancellationException) { throw cancel }
                    catch (_: Exception) { /* A manual query reports unavailable pages. */ }
                }
            }
            if (scanNotes) searchJob = app.launch scan@ {
                if (token != refreshId || app.screen != Screen.Library) return@scan
                searchStatus = "Searching notes."
                var partial = false
                try {
                    kotlinx.coroutines.delay(250)
                    val options = app.handwriting.readingOptions()
                    val all = app.onStore { notebooks() }
                    val ranks = mutableMapOf<String, Int>()
                    val matched = nbs.mapTo(mutableSetOf()) { it.id }
                    fun discardProvisional(id: String) {
                        contentMatches.remove(id)
                        if (ranks.remove(id) != null) notebooks = notebooks.filterNot { it.id == id }
                    }
                    for ((index, book) in all.withIndex()) {
                        if (token != refreshId || app.screen != Screen.Library) return@scan
                        if (book.id in matched) continue
                        searchStatus = "Searching notes · ${index+1}/${all.size}"
                        try {
                            val reader = app.onStore { openLibraryFind(book.id) }
                            app.inkIndex.retain(book.id, reader.pageIds.toSet())
                            for (pageId in reader.pageIds) {
                                if (token != refreshId || app.screen != Screen.Library) return@scan
                                val snapshot = app.onStore { reader.page(pageId) }?.toSearchPage()
                                if (snapshot == null) {
                                    if (token != refreshId || app.screen != Screen.Library) return@scan
                                    discardProvisional(book.id)
                                    partial = true
                                    break
                                }
                                val (hits, skipped) = app.inkIndex.find(book.id, snapshot, options, q.trim()) { app.onStore { assetBytes(book.id, it) } }
                                partial = partial || skipped
                                // A notebook can leave the Library while recognition is suspended, even on the last page.
                                if (hits.isNotEmpty() || book.id in ranks) {
                                    val current = try { app.onStore { reader.isCurrent() } }
                                    catch (cancel: kotlinx.coroutines.CancellationException) { throw cancel }
                                    catch (_: Exception) { false }
                                    if (token != refreshId || app.screen != Screen.Library) return@scan
                                    if (!current) {
                                        discardProvisional(book.id)
                                        partial = true
                                        break
                                    }
                                }
                                if (hits.isNotEmpty()) {
                                    contentMatches.add(book.id)
                                    ranks[book.id] = minOf(ranks[book.id] ?: 3, hits.first().matchRank)
                                    notebooks = (notebooks + book).distinctBy { it.id }.sortedBy { ranks[it.id] ?: -1 }
                                    if (ranks[book.id] == 0) break
                                }
                            }
                        } catch (cancel: kotlinx.coroutines.CancellationException) { throw cancel }
                        catch (_: Exception) { partial = true }
                    }
                } catch (cancel: kotlinx.coroutines.CancellationException) {
                    throw cancel
                } catch (failure: Exception) {
                    partial = true
                    throw failure
                } finally {
                    if (token == refreshId) {
                        loadPhase = if (partial) LibraryLoadPhase.Partial else LibraryLoadPhase.Ready
                        searchStatus = if (partial) "Some pages unavailable. Check language and power saving." else ""
                    }
                }
            }
        }
    }

    fun selectFilter(f: LibraryFilter) { filter = f; refresh() }

    fun search(q: String) { query = q; refresh() }

    fun createNotebook(title: String, template: Template, pageSize: PageSize, paper: Int? = null, cover: app.anotelly.core.model.CoverLook? = null) = app.launch {
        val folder = (filter as? LibraryFilter.InFolder)?.folderId
        val id = app.onStore { createNotebook(title, folder, pageSize, template, paper = paper, cover = cover) }
        refresh()
        app.openNotebook(id)
    }

    /** A notebook named with the date and time, on the default paper, in the open folder; opens at once. */
    fun quickNote() = createNotebook("Quick note, " + formatDateTime(app.clock()), app.settings.defaultTemplate, app.settings.defaultPageSize)

    /** Makes the sample notebook in the open folder and opens it. */
    fun openSample() = app.launch {
        val folder = (filter as? LibraryFilter.InFolder)?.folderId
        val id = app.onStore { SampleNotebook.create(this, folder) }
        refresh()
        app.openNotebook(id)
    }

    /** Folder colours (0xRRGGBB) by folder id, kept on this device. */
    var folderColours by mutableStateOf(emptyMap<String, Int>())
        private set

    internal suspend fun loadFolderColours() {
        folderColours = app.onStore { getSetting(FOLDER_COLOURS) }.orEmpty().split(';').mapNotNull { e ->
            val p = e.split('=')
            if (p.size != 2) null else p[1].toIntOrNull(16)?.let { p[0] to (it and 0xFFFFFF) }
        }.toMap()
    }

    fun setFolderColour(id: String, rgb: Int?) {
        val known = folders.mapTo(HashSet()) { it.id }
        folderColours = (if (rgb == null) folderColours - id else folderColours + (id to rgb)).filterKeys { it in known }
        app.settings.saveRaw(FOLDER_COLOURS, folderColours.entries.joinToString(";") { "${it.key}=${it.value.toString(16)}" })
    }

    fun setCover(id: String, look: app.anotelly.core.model.CoverLook?) = app.launch { app.onStore { setCoverLook(id, look) }; refresh() }

    /** Runs [edit] for each of [ids]; one that fails is counted and the others go on. Returns how many worked. */
    private suspend fun forEach(ids: Collection<String>, edit: suspend (String) -> Unit): Int {
        var ok = 0
        for (id in ids) try { edit(id); ok++ } catch (c: kotlinx.coroutines.CancellationException) { throw c } catch (_: Exception) { }
        if (ok < ids.size) app.message = "${ids.size - ok} of ${count(ids.size)} could not be changed."
        return ok
    }

    private fun count(n: Int) = if (n == 1) "1 notebook" else "$n notebooks"

    /** Changes [ids] and offers to take it back. [was] reads what is there now, null for a notebook that needs no change; [back] puts it there again. */
    private fun <T : Any> change(ids: Collection<String>, words: (what: String) -> String, was: NoteStore.(String) -> T?, edit: NoteStore.(String) -> Unit, back: NoteStore.(String, T) -> Unit) = app.launch {
        val before = LinkedHashMap<String, T>(); val names = notebooks.filter { it.id in ids }.associate { it.id to it.title }
        forEach(ids) { id -> app.onStore { was(id)?.let { old -> edit(id); before[id] = old } } }
        refresh()
        if (before.isEmpty()) return@launch
        val what = before.keys.singleOrNull()?.let { "\"${names[it] ?: app.onStore { summary(it)?.title }.orEmpty()}\"" } ?: count(before.size)
        app.offer(words(what), "Undo") { app.launch { app.onStore { before.forEach { (id, old) -> if (summary(id) != null) back(id, old) } }; refresh() } }
    }
    private fun folderName(id: String?) = if (id == null) null else folders.firstOrNull { it.id == id }?.name

    fun moveAll(ids: Collection<String>, folderId: String?) = change(ids, { w -> folderName(folderId)?.let { "$w moved to \"$it\"." } ?: "$w taken out of its folder." },
        { id -> summary(id)?.let { if (it.folderId == folderId) null else it.folderId.orEmpty() } }, { id -> moveNotebook(id, folderId) }, { id, old -> moveNotebook(id, old.ifEmpty { null }) })
    fun favouriteAll(ids: Collection<String>, on: Boolean) = change(ids, { w -> if (on) "$w added to favourites." else "$w removed from favourites." }, { id -> summary(id)?.favorite?.takeIf { it != on } }, { id -> setFavorite(id, on) }, { id, old -> setFavorite(id, old) })
    /** Adds [tags] to each notebook, keeping the ones it has. */
    fun tagAll(ids: Collection<String>, tags: List<String>) = change(ids, { w -> "$w tagged ${tags.joinToString(" ") { "#$it" }}." },
        { id -> summary(id)?.tags?.takeIf { has -> tags.any { t -> has.none { it.equals(t, true) } } } }, { id -> val has = summary(id)?.tags.orEmpty(); setTags(id, has + tags.filter { t -> has.none { it.equals(t, true) } }) }, { id, old -> setTags(id, old) })

    /** Copies notebooks with everything in them, PDF included. A copy that fails leaves nothing behind. */
    fun duplicateAll(chosen: Collection<String>) = app.launch {
        val ids = chosen.filterNot(app.vault::isLocked)
        if (ids.size < chosen.size) app.message = "Locked notebooks cannot be duplicated."
        val made = forEach(ids) { id ->
            val copy = newId()
            try {
                app.onStore { app.copyNotebookFiles(id, copy); duplicateNotebook(id, copy) }
            } catch (e: Throwable) {
                app.onNotebookDeleted(copy)
                throw e
            }
        }
        refresh()
        if (made == ids.size) app.message = if (made == 1) "Notebook duplicated." else "$made notebooks duplicated."
    }

    /** Moves notebooks to Trash at once, with an Undo message instead of a question. */
    fun trashAll(ids: Collection<String>) = app.launch {
        val names = notebooks.filter { it.id in ids }.map { it.title }
        app.books.forget(ids)
        stopSearch()
        refreshId++
        val gone = ArrayList<String>()
        forEach(ids) { id -> app.onStore { trash(id) }; contentMatches.remove(id); gone += id }
        app.inkIndex.reset()
        refresh()
        if (gone.size == ids.size && gone.isNotEmpty()) app.offer(
            if (gone.size == 1 && names.size == 1) "\"${names[0]}\" moved to Trash." else "${count(gone.size)} moved to Trash.", "Undo",
        ) { app.launch { app.onStore { gone.forEach { untrash(it) } }; refresh() } }
    }

    fun rename(id: String, title: String) = change(listOf(id), { w -> "$w is now \"${title.trim().ifEmpty { "Untitled" }}\"." }, { summary(it)?.title?.takeIf { old -> old != title } }, { renameNotebook(it, title) }, { i, old -> renameNotebook(i, old) })
    fun delete(id: String) = app.launch {
        // Invalidate any continuation already returning from the store before the same-app Trash write.
        stopSearch()
        refreshId++
        if (contentMatches.remove(id)) notebooks = notebooks.filterNot { it.id == id }
        try {
            app.onStore { trash(id) }
            app.inkIndex.reset()
        } finally {
            if (isActive) refresh()
        }
    }

    /** Creates a notebook with one page per PDF page (the PDF file is already in place). */
    fun createPdfNotebook(id: String, title: String, pageSizes: List<PageSize>) = app.launch {
        val folder = (filter as? LibraryFilter.InFolder)?.folderId
        app.onStore {
            createNotebook(
                title, folder, pageSizes.first(), Template.Blank,
                pdf = PdfRef(PDF_FILE_NAME, pageSizes.size), pdfPageSizes = pageSizes, id = id,
            )
        }
        refresh()
        app.openNotebook(id)
    }
    fun move(id: String, folderId: String?) = moveAll(listOf(id), folderId)
    fun createFolder(name: String, parentId: String? = (filter as? LibraryFilter.InFolder)?.folderId) =
        app.launch { app.onStore { createFolder(name, parentId) }; refresh() }
    fun moveFolder(id: String, parentId: String?) = app.launch {
        if (!app.onStore { moveFolder(id, parentId) }) app.message = "A folder cannot go inside one of its own subfolders."
        refresh()
    }
    fun setTags(id: String, tags: List<String>) = change(listOf(id), { w -> "Tags of $w changed." }, { summary(it)?.tags?.takeIf { old -> old != tags } }, { setTags(it, tags) }, { i, old -> setTags(i, old) })
    fun setFavorite(id: String, favorite: Boolean) = app.launch { app.onStore { setFavorite(id, favorite) }; refresh() }

    /** Folders inside [parentId] (null = top level). */
    fun childFolders(parentId: String?) = folders.filter { it.parentId == parentId }

    /** The folder path from the top to [folderId]. */
    fun path(folderId: String): List<Folder> {
        val byId = folders.associateBy { it.id }
        val out = ArrayList<Folder>()
        var f = byId[folderId]
        while (f != null && out.none { it.id == f!!.id }) { out.add(0, f); f = f.parentId?.let(byId::get) }
        return out
    }
    fun renameFolder(id: String, name: String) = app.launch { app.onStore { renameFolder(id, name) }; refresh() }
    fun deleteFolder(id: String) = app.launch { app.onStore { deleteFolder(id) }; refresh() }
}

private suspend fun loadFirstPage(session: NotebookSession) {
    session.state.pages.firstOrNull()?.let { session.ensurePages(listOf(it.id)) }
}

/** Stroke data of an open notebook may take 1/this of the heap limit; the drawing caches that follow the strokes take about as much again. */
internal const val PAGE_BUDGET_DIVISOR = 10L
