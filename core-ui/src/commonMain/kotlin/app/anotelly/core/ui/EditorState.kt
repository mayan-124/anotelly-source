package app.anotelly.core.ui

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.anotelly.core.ink.Beautifier
import app.anotelly.core.ink.PenConfig
import app.anotelly.core.ink.BrushCatalog
import app.anotelly.core.ink.SnapShape
import app.anotelly.core.ink.Eraser
import app.anotelly.core.ink.EraserFilter
import app.anotelly.core.ink.FavoritePen
import app.anotelly.core.ink.PenPresets
import app.anotelly.core.ink.withOpacity
import app.anotelly.core.model.BrushIds
import app.anotelly.core.model.BrushSpec
import app.anotelly.core.model.NotebookState
import app.anotelly.core.model.PageInfo
import app.anotelly.core.model.PaintOrder
import app.anotelly.core.model.Rect
import app.anotelly.core.model.Stroke
import app.anotelly.core.model.oplog.HistoryAction
import app.anotelly.core.model.oplog.HistoryKind
import app.anotelly.core.model.oplog.HistoryStep
import app.anotelly.core.model.oplog.Operation
import app.anotelly.core.model.oplog.RestoredHistory
import app.anotelly.core.model.oplog.StepLabels
import app.anotelly.core.storage.NotebookSession
import kotlinx.coroutines.CoroutineScope

/** The open notebook as the UI sees it. All methods run on the UI thread. */
@Stable
class EditorState(
    val session: NotebookSession,
    val scope: CoroutineScope,
    /** Undo and redo read back from the notebook's log when it was opened, or null for none. */
    restoredHistory: RestoredHistory? = null,
    /** Most steps kept in each of undo and redo ([UndoHistory.limit]). */
    historyLimit: Int = UndoHistory.DEFAULT_LIMIT,
) {
    val state: NotebookState get() = session.state
    val notebookId: String get() = session.notebookId
    val viewport = Viewport()
    val tools = ToolState()

    /** Bumped on every content change; read it in composables/draw code to redraw. */
    var version by mutableLongStateOf(0L)
        private set

    var title by mutableStateOf(state.meta.title)
        private set
    private var viewportLayoutRevision = state.pageLayoutRevision

    init {
        viewport.setLayout(state.pages)
    }

    /**
     * Dialogs and menus open over the page (see [TrackOverlay]). While one is open, a platform
     * whose pen input bypasses Compose's hit testing (Windows) does not start strokes under it.
     */
    var overlaysOpen by mutableIntStateOf(0)

    /**
     * Dismiss callbacks of the layers counted in [overlaysOpen], oldest first (a layer opened later
     * sits on top). [TrackOverlay] adds and removes them; a layer without a callback has null.
     */
    private val overlayDismissers = mutableListOf<OverlayEntry>()

    class OverlayEntry(val counted: Boolean = true, val dismiss: () -> (() -> Unit)?)

    fun pushOverlay(e: OverlayEntry) { overlayDismissers.add(e); if (e.counted) overlaysOpen++ }
    fun popOverlay(e: OverlayEntry) { overlayDismissers.remove(e); if (e.counted) overlaysOpen-- }

    /**
     * Closes the innermost open layer and returns true, or returns false when nothing is open.
     * Order, innermost first: a dialog, menu or panel (the most recently opened), the PDF search
     * bar, the eyedropper, the selected tape's bar, the lasso selection. Esc (Windows) and Back
     * (Android) call this before they leave the notebook.
     */
    fun closeTopLayer(): Boolean {
        if (overlaysOpen > 0 || overlayDismissers.isNotEmpty()) {
            // A layer is open. Close the newest one that can be closed from here; one without a
            // callback closes itself (a menu, say), so the key must still not leave the notebook.
            overlayDismissers.lastOrNull { it.dismiss() != null }?.dismiss()?.invoke()
            return true
        }
        if (pdfPanel != null) { closePdfSearch(); pdfPanel = null; return true }
        if (tools.tool == Tool.Eyedropper) { toggleEyedropper(); return true }
        if (selectedTape != null) { selectedTape = null; return true }
        if (selection != null) { selection = null; return true }
        return false
    }

    /** Dialogs open over the page other than the history panel (which is meant to be used with undo and redo). */
    val dialogsOpen: Int get() = overlaysOpen - if (historyOpen && !historyDocked) 1 else 0

    /** True while the history is a sheet beside the page (new layout), which is not counted in [overlaysOpen]. */
    var historyDocked = false

    /** Zoom, fling and double-tap settings (set from the app settings by the writing screen). */
    var zoomSettings by mutableStateOf(ZoomSettings())
    /** The Go to page dialog is open (also opened by Ctrl+G on Windows). */
    var goToPageOpen by mutableStateOf(false)
    /** The Pages grid is open (also opened by Ctrl+Shift+G on Windows). */
    var pagesOpen by mutableStateOf(false)
    /** One-shot focus handoff when keyboard activation opens the drawer or dock tab. */
    internal var pagesKeyboardFocusRequested by mutableStateOf(false)

    /** Lasso selection on one page, or null. */
    var selection by mutableStateOf<Selection?>(null)
    /** The locked element a tap just met (the "Locked. Unlock?" chip), or null. */
    var lockedHint by mutableStateOf<LockedHint?>(null)
    /** "Paste here" chip: where an empty-space tap with the Lasso tool landed (page units), or null. */
    var pasteHint by mutableStateOf<PasteHint?>(null)
    /** Snap guides to show while a selection is dragged. */
    var snapGuides by mutableStateOf<SnapGuides?>(null)
    /** The page a dragged selection is over when it is not its own (outlined while dragging), or null. */
    var dropTarget by mutableStateOf<String?>(null)
    /** The drag's small bar: dropping on another page copies instead of moves. */
    var dragCopy by mutableStateOf(false)
    /** Where the last tap-select landed, so tapping the same spot again picks what is underneath. */
    internal var tapMemo: TapMemo? = null
    /** Transform being dragged (page units), drawn by the tool layer until it is committed. */
    var selectionPreview by mutableStateOf<app.anotelly.core.model.Affine?>(null)
    /** Recall mode: hidden areas are covered until tapped. Not saved. */
    var recallMode by mutableStateOf(false)
    /** Tapes lifted and hidden areas uncovered in this session. Not saved. */
    var revealed by mutableStateOf(emptySet<String>())

    /** The tape whose bar is showing (Tape tool), or null. */
    var selectedTape by mutableStateOf<TapeRef?>(null)
    /** The Recall menu is open. */
    var recallOpen by mutableStateOf(false)
    /** A one-line hint over the page (first tape), or null. */
    var hint by mutableStateOf<String?>(null)
    /** The first-tape hint was already shown on this device (from the settings). */
    var tapeHintSeen = false
    /** Told when the first-tape hint is shown, so the app can save that it was seen. */
    var onTapeHintShown: (() -> Unit)? = null

    private class BlockedSnapshot(private val bounds: List<Rect>) {
        val union: Rect? = if (bounds.isEmpty()) null else Rect(
            bounds.minOf { it.left }, bounds.minOf { it.top }, bounds.maxOf { it.right }, bounds.maxOf { it.bottom },
        )

        fun contains(x: Float, y: Float): Boolean = bounds.any { it.contains(x, y) }
    }

    // Publish a detached copy with the enclosing rectangle; the native input thread never reads the UI-owned map.
    @kotlin.concurrent.Volatile
    private var blockedSnapshot = BlockedSnapshot(emptyList())
    private val blockedSlots = LinkedHashMap<String, Rect>()

    /**
     * The enclosing rectangle of all controls over the page, for callers that need bounds (not hit testing).
     * Assigning this still sets only the tape bar's slot.
     */
    var blockedRect: Rect?
        get() = blockedSnapshot.union
        set(v) = setBlocked("tape", v)

    /** Sets or clears (null) the blocked rectangle of one control, by [owner]. UI thread. */
    fun setBlocked(owner: String, r: Rect?) {
        if (blockedSlots[owner] == r) return
        if (r == null) blockedSlots.remove(owner) else blockedSlots[owner] = r
        blockedSnapshot = BlockedSnapshot(blockedSlots.values.toList())
    }

    /** The rectangle one control blocks, or null. UI thread. */
    fun blockedBy(owner: String): Rect? = blockedSlots[owner]

    /** True when (x, y) is inside any actual control. Safe to read on the native input thread. */
    fun isBlocked(x: Float, y: Float): Boolean = blockedSnapshot.contains(x, y)

    /** Counts finished strokes added by a pen or finger. The shell's popover closes on a new stroke (a pen-down on the page). */
    var strokesAdded by mutableIntStateOf(0)
        private set

    /** Non-ink tool input (lasso and the rest), fed by the tool layer and by the platform. */
    val gestures = ToolGestures(this)

    /**
     * Call in a composable (or a function made for one) that shows notebook content: it recomposes on every edit.
     * An edit that leaves the page sizes alone does not touch [Viewport.layout], so reading the layout is not enough.
     */
    fun observeContent() { version }

    /** Forces a redraw without a content change (e.g. after background mesh building). */
    fun requestRedraw() { version++ }

    /** Thumbnails of the ink, for the page overview. */
    val sketches = PageSketches()

    private fun onChanged() {
        if (pdfPanel == PdfTab.Search && pdfSearch.query.isNotBlank()) pdfSearch.search()
        refreshUndoState()
        // Ink/edit metadata cannot change page geometry. Keeping the layout identity also avoids
        // cancelling nearest-page prefetch just because a stroke or history mark was committed.
        if (viewportLayoutRevision != state.pageLayoutRevision) {
            viewport.setLayout(state.pages)
            viewportLayoutRevision = state.pageLayoutRevision
        }
        title = state.meta.title
        version++
    }

    /**
     * Applies operations through the session (which logs and autosaves them) and records one undo
     * step for them, with its history mark in the log. [kind] and [label] name the step in the
     * history panel; without them the step is named from the operations ([StepLabels]).
     * Operations that change nothing make no step and leave redo alone.
     */
    fun perform(ops: List<Operation>, kind: HistoryKind? = null, label: String? = null): List<Operation> {
        val described = if (kind == null || label == null) StepLabels.describe(state, ops) else null
        // Lines of a mind map stay on the boxes they join.
        val rec = session.applyRecording(ops + app.anotelly.core.model.MindMap.follow(state, ops) + app.anotelly.core.model.InkHeadings.follow(state, ops))
        if (rec.applied.isNotEmpty()) {
            val step = history.record(
                rec.applied, rec.inverse, kind ?: described!!.kind, label ?: described!!.label, session.clock(),
            )
            if (step != null) logStep(step, HistoryAction.Step)
            onChanged()
        }
        return rec.applied
    }

    // ---- Undo / redo ----

    private val history = UndoHistory(historyLimit)

    var canUndo by mutableStateOf(false)
        private set
    var canRedo by mutableStateOf(false)
        private set
    /** Steps that can be undone / redone now (shown in the history panel). */
    var undoCount by mutableIntStateOf(0)
        private set
    var redoCount by mutableIntStateOf(0)
        private set
    /** The history panel is open. */
    var historyOpen by mutableStateOf(false)
    /** Two- and three-finger taps (Android; set from the settings). */
    var fingerTaps by mutableStateOf(FingerTapSettings())

    init {
        if (restoredHistory != null) history.restore(restoredHistory)
        refreshUndoState()
    }

    /** Most steps kept in each of undo and redo. Changing it trims at once; the log is not touched. */
    var historyLimit: Int
        get() = history.limit
        set(v) { history.limit = v; refreshUndoState() }

    /** New steps made since the notebook was opened; the finger-tap shortcut uses it to spot touches that wrote. */
    val stepsRecorded: Long get() = history.recorded

    /** Steps that can be undone, oldest first. */
    fun undoSteps(): List<HistoryStep> = history.undoSteps()
    /** Steps that can be redone, the next one first. */
    fun redoSteps(): List<HistoryStep> = history.redoSteps()

    /** Writes the history mark of [step] (new step, or the group just closed) to the log. */
    private fun logStep(step: HistoryStep, action: HistoryAction) {
        session.recordHistory(Operation.HistoryMark(action, step.kind, step.label, step.forward.size, step.inverse))
    }

    /**
     * Something is being dragged or erased right now. History then does not move under it: an
     * eraser gesture is left alone, and a selection being dragged is dropped (Undo cancels the drag).
     */
    private fun interrupted(): Boolean {
        if (erasing) return true
        if (gestures.active) { gestures.cancel(); return true }
        return false
    }

    private fun undoOne(): HistoryStep? {
        val step = history.popUndo() ?: return null
        val applied = session.apply(step.inverse)
        history.pushRedo(step)
        session.recordHistory(Operation.HistoryMark(HistoryAction.Undo, step.kind, step.label, applied.size))
        return step
    }

    private fun redoOne(): HistoryStep? {
        val step = history.popRedo() ?: return null
        val applied = session.apply(step.forward)
        history.pushUndo(step)
        session.recordHistory(Operation.HistoryMark(HistoryAction.Redo, step.kind, step.label, applied.size))
        return step
    }

    /** Undoes the last step. Returns false when there is nothing to undo or something is being dragged. */
    fun undo(): Boolean = moveHistory(-1) != null

    fun redo(): Boolean = moveHistory(1) != null

    /**
     * Undoes ([steps] < 0) or redoes ([steps] > 0) that many steps. Returns the last step moved
     * over, or null when nothing moved.
     */
    fun moveHistory(steps: Int): HistoryStep? {
        if (steps == 0 || interrupted()) return null
        var last: HistoryStep? = null
        repeat(kotlin.math.abs(steps)) { last = (if (steps < 0) undoOne() else redoOne()) ?: return@repeat }
        if (last != null) onChanged()
        return last
    }

    /**
     * Moves to the state right after the [position]-th kept step: 0 is before the oldest kept
     * step, [undoCount] is now, and larger numbers are redo steps. Every step on the way is
     * undone or redone, so redo still works afterwards.
     */
    fun jumpTo(position: Int): Boolean {
        if (interrupted()) return false
        val target = position.coerceIn(0, history.undoCount + history.redoCount)
        val back = history.undoCount - target
        var moved = false
        if (back > 0) repeat(back) { if (undoOne() != null) moved = true }
        else repeat(-back) { if (redoOne() != null) moved = true }
        if (moved) onChanged()
        return moved
    }

    /** Forgets every undo and redo step (the notebook itself is not changed). Saved with the notebook. */
    fun clearHistory() {
        if (interrupted()) return
        history.clear()
        session.recordHistory(Operation.HistoryMark(HistoryAction.Clear, HistoryKind.Other, "", 0))
        refreshUndoState()
    }

    /**
     * Handles a finger tap (two fingers: undo, three: redo) that [FingerTaps] recognised.
     * [recordedAtStart] is [stepsRecorded] when the fingers landed: steps made while they were
     * down (a finger that erased on touch) belong to the tap, so they are undone along with it.
     * Shows what happened as a one-line hint.
     */
    fun fingerTap(fingers: Int, recordedAtStart: Long) {
        val s = fingerTaps
        val touched = (history.recorded - recordedAtStart).coerceIn(0L, history.undoCount.toLong()).toInt()
        when {
            fingers == 2 && s.twoFingerUndo -> {
                val moved = moveHistory(-(1 + touched))
                hint = if (moved != null) "Undid: ${moved.label}" else "Nothing to undo"
            }
            fingers == 3 && s.threeFingerRedo -> {
                if (touched > 0) moveHistory(-touched)
                val moved = if (touched == 0) moveHistory(1) else null
                hint = if (moved != null) "Redid: ${moved.label}" else "Nothing to redo"
            }
        }
    }

    private fun refreshUndoState() {
        canUndo = history.canUndo
        canRedo = history.canRedo
        undoCount = history.undoCount
        redoCount = history.redoCount
    }

    val pages: List<PageInfo> get() = state.pages
    fun strokes(pageId: String): List<Stroke> = state.strokes(pageId)

    /**
     * The strokes to draw on [pageId], or none while its page is not in memory yet ([PageLoading] reads
     * it in). Drawing never waits for storage.
     */
    fun drawableStrokes(pageId: String): List<Stroke> {
        if (!state.isLoaded(pageId)) return emptyList()
        val all = state.visibleStrokes(pageId)
        // Asked for on every frame: a mixed page is sorted once per change. The list is a new one when converted ink hides
        // some of it (see visibleStrokes), which has no revision of its own, so that page is sorted each time.
        if (all !== state.strokes(pageId)) return PaintOrder.of(all)
        val revision = state.strokeRevision(pageId)
        val behind = PaintOrder.highlighterBehind
        painted[pageId]?.let { if (it.source === all && it.revision == revision && it.behind == behind) return it.strokes }
        if (painted.size > 24) painted.clear()
        return PaintOrder.of(all, behind).also { painted[pageId] = Painted(all, revision, behind, it) }
    }

    private class Painted(val source: List<Stroke>, val revision: Long, val behind: Boolean, val strokes: List<Stroke>)
    private val painted = HashMap<String, Painted>()

    /** Ids of the strokes in memory (pages that are not loaded add none). */
    fun loadedStrokeIds(): Set<String> {
        val out = HashSet<String>()
        for (p in state.pages) if (state.isLoaded(p.id)) for (s in state.strokes(p.id)) out += s.id
        return out
    }

    /** Reads [pageIds] in, in this order, redrawing as each arrives. */
    suspend fun loadPages(pageIds: List<String>) = session.ensurePages(pageIds) { requestRedraw() }
    fun elements(pageId: String): List<app.anotelly.core.model.PageElement> = state.elements(pageId)

    /**
     * Stores a finished stroke from the platform's ink layer. With beautification on, the stroke
     * is smoothed, and snapped to a shape when the pen rested at its end ([Beautifier]).
     */
    /**
     * Applies operations that are not undo steps (flashcard reviews, anything automatic). They are
     * logged and saved like any edit but never touch the undo and redo stacks, so an automatic
     * change can not clear redo.
     */
    fun performWithoutUndo(ops: List<Operation>) {
        if (session.apply(ops).isNotEmpty()) onChanged()
    }

    /** Front side picked with the Card tool, waiting for the back; null otherwise. */
    var cardFront by mutableStateOf<app.anotelly.core.model.CardSide?>(null)
    /** The flashcards panel is open. */
    var cardsOpen by mutableStateOf(false)
    fun changeStudyPage(delta: Int): Boolean {
        val next = viewport.currentPage + delta
        if (!pageStudy || next !in viewport.layout.ids.indices) return false
        pageReview = null
        revealed = emptySet()
        viewport.animateToPage(next)
        return true
    }

    internal var pageStudy by mutableStateOf(false)
    internal var pageReview by mutableStateOf<List<String>?>(null)
    internal var recallBeforeStudy = false
    /** A shape or element being drawn or edited with a handle: drawn instead of the stored one until release. */
    var draft by mutableStateOf<ElementDraft?>(null)
    /** Height of a text box laid out at its width, set by the composition that can measure text. */
    var textHeightOf: ((app.anotelly.core.model.PageElement) -> Float)? = null
    /** The laid-out lines of a text box, set with [textHeightOf]; to-do boxes are hit-tested with them. */
    /** The linked words of a text box and where they are in it, measured with the screen's fonts. */
    var wordLinksOf: ((app.anotelly.core.model.PageElement) -> List<Pair<app.anotelly.core.model.Rect, String>>)? = null
    var textRowsOf: ((app.anotelly.core.model.PageElement) -> List<app.anotelly.core.model.TextLines.Row>)? = null
    /** The "copy/move to page" chooser is open: false copies, true moves; null closed. */
    var sendToPage by mutableStateOf<Boolean?>(null)
    /** Text box being written or edited (the dialog is open while set). */
    var textDraft by mutableStateOf<TextDraft?>(null)
    /** The text box being typed on the page (new layout): the page does not draw it meanwhile. */
    var textEditing by mutableStateOf<String?>(null)
    /** Keeps the text being typed on the page and closes its box; set while one is open. Call before leaving. */
    var textFlush: (() -> Unit)? = null
    /** Platform image picker, set by the writing screen; null hides the Image tool's action. */
    var imagePicker: ((onPicked: (PickedImage) -> Unit) -> Unit)? = null

    fun addStroke(pageId: String, stroke: Stroke) {
        val pen = stroke.brush.brushId != BrushIds.HIGHLIGHTER
        val g = tools.penGestures
        if (g.scribbleErase && BrushIds.isInk(stroke.brush.brushId)) {
            val gone = rubOut(pageId, stroke)
            if (gone > 0) {
                strokesAdded++
                searchApp?.offer(if (gone == 1) "Rubbed out 1 stroke." else "Rubbed out $gone strokes.", "Undo") { undo() }
                return
            }
        }
        val snapped = if (tools.snapShapes) snapStroke(stroke, tools.holdMs, g.editableShapes) else null
        if (snapped != null) {
            lastSnap = snapped.kind
            val op = snapped.element?.let { Operation.PutElement(pageId, it) } ?: Operation.AddStroke(pageId, stroke.copy(points = snapped.points!!))
            perform(listOf(op), if (snapped.element != null) HistoryKind.Object else null, if (snapped.element != null) "Snap to shape" else null)
            strokesAdded++
            growBoard(pageId, stroke.bounds())
            return
        }
        val straight = if (!pen && g.straightHighlighter) app.anotelly.core.ink.StrokeGestures.straighten(stroke.points) else null
        val result = Beautifier.process(if (straight != null) stroke.copy(points = straight) else stroke, smooth = tools.beautify && pen, snap = false)
        lastSnap = null
        // Stability (per pen): smooth the finished path, unless it was snapped to a clean shape.
        val stability = tools.config(stroke.brush.brushId).stability
        val out = if (result.shape == null && stability > 0f) {
            result.stroke.copy(points = app.anotelly.core.ink.Stabilizer.apply(result.stroke.points, stability))
        } else {
            result.stroke
        }
        perform(listOf(Operation.AddStroke(pageId, out)))
        strokesAdded++
        growBoard(pageId, out.bounds())
        live?.wrote(pageId, out)
    }

    /** Beautify while writing; null where a notebook is only shown. */
    var live: LiveBeautify? = null
    /** True while the pen draws or rubs out (set by the platform's canvas). */
    var penDown: () -> Boolean = { false }

    /** The platform has a handwriting engine (set by the writing screen). */
    var canBeautify by mutableStateOf(false)

    /** The Beautify review sheet is open for this. */
    var beautifyRequest by mutableStateOf<BeautifyRequest?>(null)
    internal var sampleReview: ((BeautifyRequest.Ink) -> Boolean)? = null

    /** The laser pointer's trail and settings (batch C). Never saved, never in undo. */
    val laser = LaserState()

    /** Pen type whose settings panel is open (batch C), or null. */
    var penSettingsFor by mutableStateOf<String?>(null)

    /** Which page of the pen settings panel shows. */

    /** Shape the last stroke was snapped to, for a short hint; null if none. */
    var lastSnap by mutableStateOf<SnapShape?>(null)

    // ---- Eyedropper and menus ----

    /** The eyedropper's preview while the pen is down, or null. */
    var pick by mutableStateOf<Pick?>(null)
    /** A page of the notebook's PDF as an image, set by the platform canvas (for the eyedropper). */
    /** Reads the text and outline of the notebook's PDF (set by the platform; null without a PDF). */
    var pdfRevision by mutableIntStateOf(0)
    var pdfText by mutableStateOf<PdfTextSource?>(null)
    /** The text picked with the Select text tool, shown as a highlight on its page. */
    var pdfSelection by mutableStateOf<PdfSelection?>(null)
    /** Puts text on the system clipboard; set by the screen. */
    var textClipboard: ((String) -> Unit)? = null
    internal val pdfTexts = PdfPageTexts(this)
    /** Follows a link of the PDF itself (Select text, a tap). */
    var onPdfLink: ((app.anotelly.core.model.PdfLink) -> Unit)? = null
    /** The search state of the PDF panel (query, matches, progress). */
    val pdfSearch = PdfSearchState(this)
    internal var searchApp: AppState? = null
    val canFind get() = pdfText != null || searchApp?.recognizer != null
    /** An asynchronous PDF page copy for this open editor, independent of the Pages sheet. */
    internal var pendingPdfPageCopy by mutableStateOf<Any?>(null)
    /** The PDF panel (search, outline, bookmarks) is open, on [PdfTab]. */
    var pdfPanel by mutableStateOf<PdfTab?>(null)
    var pdfImage: ((pdfPageIndex: Int) -> androidx.compose.ui.graphics.ImageBitmap?)? = null
    /** A PDF page at about [widthPx] wide, for small previews; null until it has been rendered. */
    var pdfThumbnail: ((pdfPageIndex: Int, widthPx: Float) -> androidx.compose.ui.graphics.ImageBitmap?)? = null
    /** Told about a colour the eyedropper took, so it joins the recent colours. */
    var onColorUsed: ((Int) -> Unit)? = null
    /** The toolbar's width menu or colour picker is open (also opened by keyboard). */
    var widthMenuOpen by mutableStateOf(false)
    var colorPickerOpen by mutableStateOf(false)

    // ---- Eraser ----

    /** True while an eraser gesture is in progress (its edits form one undo step). */
    var erasing by mutableStateOf(false)
        private set

    /** Last eraser position in screen px while erasing, for the cursor; null otherwise. */
    var eraserCursor by mutableStateOf<Pair<Float, Float>?>(null)

    fun beginErase() {
        erasing = true
        history.beginGroup(HistoryKind.Erase, "Erase")
    }

    fun endErase() {
        erasing = false
        eraserCursor = null
        history.endGroup(session.clock())?.let { logStep(it, HistoryAction.Step) }
        refreshUndoState()
        // Only the Eraser tool goes back; the pen's eraser end and side button leave the tool alone.
        if (tools.eraserReturns && tools.tool == Tool.Eraser) tools.tool = tools.lastWritingTool
    }

    /**
     * Erases along a segment in page units on [pageId]. Stroke mode removes whole strokes;
     * partial mode cuts out the parts under the eraser and keeps the rest as new strokes.
     */
    fun eraseAlong(pageId: String, x0: Float, y0: Float, x1: Float, y1: Float, radius: Float, mode: EraserMode = tools.eraserMode) {
        val filter = tools.eraserFilter
        val custom = tools.eraserConfig.targets
        if (custom != null && custom.isEmpty()) return
        fun targets() = state.visibleStrokes(pageId).filter {
            val target = if (it.brush.brushId == BrushIds.HIGHLIGHTER) EraseTarget.Highlighter else EraseTarget.Pen
            custom?.contains(target) ?: filter.accepts(it.brush.brushId)
        }
        // Tape the eraser touches goes as a whole (in either mode), unless "Erase tape" is off or
        // the eraser is limited to one kind of ink; with a choice of one's own only when tape is chosen.
        if (custom?.contains(EraseTarget.Tape) ?: (tools.eraseTape && filter == EraserFilter.All)) {
            val tapes = tapesHitAlong(pageId, x0, y0, x1, y1, radius)
            if (tapes.isNotEmpty()) {
                if (tapes.any { it.id == selectedTape?.id }) selectedTape = null
                perform(tapes.map { Operation.RemoveElement(pageId, it.id) }, HistoryKind.Erase, "Erase")
            }
        }
        // A shape the eraser touches goes as a whole, in either mode (a shape has no pieces to cut).
        // Like tape, shapes are left alone when the eraser is limited to pen or highlighter ink.
        if (custom?.contains(EraseTarget.Shapes) ?: (filter == EraserFilter.All)) {
            val shapes = shapesHitAlong(pageId, x0, y0, x1, y1, radius)
            if (shapes.isNotEmpty()) {
                val gone = shapes.map { it.id }.toSet()
                selection?.let { sel -> if (sel.pageId == pageId && sel.elementIds.any { it in gone }) selection = null }
                perform(shapes.map { Operation.RemoveElement(pageId, it.id) }, HistoryKind.Erase, "Erase")
            }
        }
        // Converted text goes together with the ink hidden under it, in either mode.
        if (custom?.contains(EraseTarget.Text) ?: (filter != EraserFilter.HighlighterOnly)) {
            eraseInkTextAlong(pageId, x0, y0, x1, y1, radius, includeTextBoxes = custom != null)
        }
        when (mode) {
            EraserMode.Stroke -> {
                val hit = Eraser.strokesHitAlong(targets(), x0, y0, x1, y1, radius)
                if (hit.isNotEmpty()) perform(hit.map { Operation.EraseStroke(pageId, it) }, HistoryKind.Erase, "Erase")
            }
            EraserMode.Partial -> partialEraseAlong(pageId, x0, y0, x1, y1, radius, ::targets) { ops ->
                perform(ops, HistoryKind.Erase, "Erase").isNotEmpty()
            }
        }
    }
}

enum class Tool(val label: String) {
    Pen("Pen"), Highlighter("Highlighter"), Eraser("Eraser"), Laser("Laser"), Lasso("Lasso"), Shape("Shape"), Bucket("Bucket"), PdfText("Select text"), Cover("Cover & retype"), Tape("Tape"), Card("Card"),
    Text("Text"), Image("Image"), Sticker("Sticker"), Eyedropper("Eyedropper");

    /** Pen, highlighter and eraser go to the platform's ink layer; other tools to the editor’s tool overlay. */
    val isInk: Boolean get() = this == Pen || this == Highlighter || this == Eraser
}
enum class EraserMode { Stroke, Partial }
enum class EraseTarget { Pen, Highlighter, Shapes, Text, Tape }

/** The eraser's saved settings. */
data class EraserConfig(
    val mode: EraserMode = EraserMode.Stroke,
    val radiusDp: Float = 12f,
    val filter: EraserFilter = EraserFilter.All,
    val returns: Boolean = false,
    val targets: Set<EraseTarget>? = null,
) {
    fun clamped() = copy(radiusDp = if (radiusDp.isFinite()) radiusDp.coerceIn(MIN_RADIUS, MAX_RADIUS) else 12f)

    fun encode() = "${mode.name}|$radiusDp|${filter.name}|$returns" +
        (targets?.let { set -> "|" + set.joinToString(",") { it.name } } ?: "")

    companion object {
        const val MIN_RADIUS = 2f
        const val MAX_RADIUS = 60f

        /** Reads [encode]'s output; anything missing or unknown takes the default. */
        fun decode(text: String?): EraserConfig {
            val p = text.orEmpty().split('|')
            return EraserConfig(
                EraserMode.entries.firstOrNull { it.name == p.getOrNull(0) } ?: EraserMode.Stroke,
                p.getOrNull(1)?.toFloatOrNull() ?: 12f,
                EraserFilter.entries.firstOrNull { it.name == p.getOrNull(2) } ?: EraserFilter.All,
                p.getOrNull(3) == "true",
                p.getOrNull(4)?.split(',')?.mapNotNull { name -> EraseTarget.entries.find { it.name == name } }?.toSet(),
            ).clamped()
        }
    }
}

/** Current tool, pen choice, colours and widths. Widths are in page units. */
@Stable
class ToolState {
    private var current by mutableStateOf(Tool.Pen)
    var tool: Tool
        get() = current
        set(v) {
            if (v == current) return
            if (v == Tool.Eyedropper) toolBeforeEyedropper = current
            if (v == Tool.Pen || v == Tool.Highlighter) lastWritingTool = v
            current = v
        }
    /** The pen or highlighter used last (the eraser can go back to it). */
    var lastWritingTool = Tool.Pen
        private set
    /** The tool the eyedropper returns to. */
    var toolBeforeEyedropper = Tool.Pen
        private set
    var penBrushId by mutableStateOf(BrushIds.INK_PEN)

    /** The platform draws stamp brushes: offer them in the picker. */
    var stampBrushes by mutableStateOf(false)

    /** Pen types offered by the picker on this platform. */
    val pens: List<app.anotelly.core.ink.PenPreset> get() = PenPresets.pens + if (stampBrushes) PenPresets.stamps else emptyList()

    /** Every pen type's own settings, the highlighter's included (batch C). */
    var penConfigs by mutableStateOf(PenConfig.defaults())
    /** Told about each changed pen setting, so the app can save it. */
    var onPenConfigChanged: ((PenConfig) -> Unit)? = null
    /** Told when another pen type is picked, so the app can remember it. */
    var onPenSelected: ((String) -> Unit)? = null

    fun config(brushId: String): PenConfig = penConfigs[brushId] ?: PenConfig.default(brushId)
    val penConfig: PenConfig get() = config(penBrushId)
    val highlighterConfig: PenConfig get() = config(BrushIds.HIGHLIGHTER)

    /** The settings of the pen the current tool writes with, or null for tools that do not write. */
    val activeConfig: PenConfig? get() = when (tool) {
        Tool.Pen -> penConfig
        Tool.Highlighter -> highlighterConfig
        else -> null
    }

    fun updateConfig(c: PenConfig) {
        val v = c.clamped()
        if (penConfigs[v.brushId] == v) return
        penConfigs = penConfigs + (v.brushId to v)
        onPenConfigChanged?.invoke(v)
    }

    /** Puts [brushId] back to its factory settings. */
    fun resetConfig(brushId: String) = updateConfig(PenConfig.default(brushId))

    var penColor: Int
        get() = penConfig.color
        set(v) = updateConfig(penConfig.copy(color = v))
    /** Thickness of the current pen type, page units. */
    var penWidth: Float
        get() = penConfig.width
        set(v) = updateConfig(penConfig.copy(width = v))
    /** 0..1, multiplied into the pen colour's alpha. */
    var penOpacity: Float
        get() = penConfig.opacity
        set(v) = updateConfig(penConfig.copy(opacity = v))
    var highlighterColor: Int
        get() = highlighterConfig.color
        set(v) = updateConfig(highlighterConfig.copy(color = v))
    var highlighterWidth: Float
        get() = highlighterConfig.width
        set(v) = updateConfig(highlighterConfig.copy(width = v))
    /** The Shape tool's settings; told to [onShapeChanged] so the app can save them. */
    private var shapeCfg by mutableStateOf(ShapeConfig())
    var onShapeChanged: ((ShapeConfig) -> Unit)? = null
    var shape: ShapeConfig
        get() = shapeCfg
        set(v) { val c = v.clamped(); if (c == shapeCfg) return; shapeCfg = c; onShapeChanged?.invoke(c) }
    /** The paint bucket's settings; told to [onBucketChanged] so the app can save them. */
    private var bucketCfg by mutableStateOf(BucketConfig())
    var onBucketChanged: ((BucketConfig) -> Unit)? = null
    var bucket: BucketConfig
        get() = bucketCfg
        set(v) { val c = v.clamped(); if (c == bucketCfg) return; bucketCfg = c; onBucketChanged?.invoke(c) }

    /** Colours and widths of PDF text markup and the cover patch; told to [onMarkupChanged] so the app can save them. */
    private var markupCfg by mutableStateOf(PdfMarkupConfig())
    var onMarkupChanged: ((PdfMarkupConfig) -> Unit)? = null
    var markup: PdfMarkupConfig
        get() = markupCfg
        set(v) { val c = v.clamped(); if (c == markupCfg) return; markupCfg = c; onMarkupChanged?.invoke(c) }
    /** What new text boxes start with. */
    private var textCfg by mutableStateOf(TextStyleConfig())
    var onTextStyleChanged: ((TextStyleConfig) -> Unit)? = null
    var textStyle: TextStyleConfig
        get() = textCfg
        set(v) { val c = v.clamped(); if (c == textCfg) return; textCfg = c; onTextStyleChanged?.invoke(c) }
    /** How the next lasso loop combines with the selection. */
    private var lassoCfg by mutableStateOf(LassoMode.Replace)
    var onLassoModeChanged: ((LassoMode) -> Unit)? = null
    var lassoMode: LassoMode
        get() = lassoCfg
        set(v) { if (v == lassoCfg) return; lassoCfg = v; onLassoModeChanged?.invoke(v) }
    /** Selector shape, type chips, snapping and picture options of the selection tools. */
    private var selectCfg by mutableStateOf(SelectPrefs())
    var onSelectPrefsChanged: ((SelectPrefs) -> Unit)? = null
    var selectPrefs: SelectPrefs
        get() = selectCfg
        set(v) { if (v == selectCfg) return; selectCfg = v; onSelectPrefsChanged?.invoke(v) }
    private var eraser by mutableStateOf(EraserConfig())
    /** Told when the eraser's settings change, so the app can save them. */
    var onEraserChanged: ((EraserConfig) -> Unit)? = null
    var eraserConfig: EraserConfig
        get() = eraser
        set(v) {
            val c = v.clamped()
            if (c == eraser) return
            eraser = c
            onEraserChanged?.invoke(c)
        }
    var eraserMode: EraserMode
        get() = eraser.mode
        set(v) { eraserConfig = eraser.copy(mode = v) }
    var eraserFilter: EraserFilter
        get() = eraser.filter
        set(v) { eraserConfig = eraser.copy(filter = v, targets = null) }

    fun toggleEraseTarget(target: EraseTarget) {
        val old = eraser.targets.orEmpty()
        eraserConfig = eraser.copy(targets = if (target in old) old - target else old + target)
    }
    /** After an erase with the Eraser tool, go back to the pen or highlighter. */
    var eraserReturns: Boolean
        get() = eraser.returns
        set(v) { eraserConfig = eraser.copy(returns = v) }
    /** The eraser also removes tape it touches (saved; on by default). */
    var eraseTape by mutableStateOf(true)
    /** Told when [eraseTape] is changed from the eraser options, so the app can save it. */
    var onEraseTapeChanged: ((Boolean) -> Unit)? = null
    /** Eraser radius in screen dp (constant on screen at every zoom). */
    var eraserRadiusDp: Float
        get() = eraser.radiusDp
        set(v) { eraserConfig = eraser.copy(radiusDp = v) }
    /** Smooth pen strokes and even their width when they are stored. */
    var beautify by mutableStateOf(false)
    /** Snap a stroke to a line, ellipse, rectangle or arrow when the pen rests at its end. */
    var snapShapes by mutableStateOf(true)
    /** How long the pen must rest at the end of a stroke to snap it, in ms. */
    var holdMs by mutableStateOf(app.anotelly.core.ink.Beautifier.HOLD_MS)
    private var gestures by mutableStateOf(PenGestures())
    /** Told when [penGestures] changes, so the app can save it. */
    var onGesturesChanged: ((PenGestures) -> Unit)? = null
    var penGestures: PenGestures
        get() = gestures
        set(v) { if (v != gestures) { gestures = v; onGesturesChanged?.invoke(v) } }
    /** Pattern of the next tape ([TapePattern]). */
    var tapePattern: String?
        get() = insert.tapePattern
        set(v) { insert = insert.copy(tapePattern = v) }
    /** Tape tool: lay tape, or mark an area as hidden for recall mode. */
    var tapeHides by mutableStateOf(false)
    var tapeColor by mutableStateOf(TAPE_COLORS[0])
    /** Text tool: size in page units and colour of new text boxes; the sticker and its colour. Told to [onInsertChanged] so the app can save them. */
    private var insertCfg by mutableStateOf(InsertConfig())
    var onInsertChanged: ((InsertConfig) -> Unit)? = null
    var insert: InsertConfig
        get() = insertCfg
        set(v) { val c = v.clamped(); if (c == insertCfg) return; insertCfg = c; onInsertChanged?.invoke(c) }
    var textSize: Float
        get() = insert.textSize
        set(v) { insert = insert.copy(textSize = v) }
    var textColor: Int
        get() = insert.textColor
        set(v) { insert = insert.copy(textColor = v) }
    var stickerName: String
        get() = insert.sticker
        set(v) { insert = insert.copy(sticker = v) }
    var stickerColor: Int
        get() = insert.stickerColor
        set(v) { insert = insert.copy(stickerColor = v) }

    /** Picks a pen type with its own saved settings (colour, thickness, feel). */
    fun selectPen(brushId: String) {
        val id = PenPresets.forBrush(brushId).brushId.takeIf { stampBrushes || !BrushIds.isStamp(it) } ?: BrushIds.INK_PEN
        tool = Tool.Pen
        if (id == penBrushId) return
        previousPenId = penBrushId
        penBrushId = id
        onPenSelected?.invoke(id)
    }

    /** The pen type picked before the current one (the pen button can draw with it). */
    var previousPenId by mutableStateOf(BrushIds.INK_PEN)
        private set

    /**
     * The next (or previous) stamp brush (Windows `B` / `Shift+B`); from a pen, the last stamp
     * brush used or the first. Does nothing where stamp brushes are not offered.
     */
    fun cycleStampBrush(forward: Boolean) {
        if (!stampBrushes) return
        val ids = BrushIds.STAMP_ALL
        val cur = ids.indexOf(penBrushId)
        val next = when {
            cur < 0 -> ids.indexOf(previousPenId).takeIf { it >= 0 } ?: 0
            forward -> (cur + 1) % ids.size
            else -> (cur - 1 + ids.size) % ids.size
        }
        selectPen(ids[next])
    }

    /** A saved favourite: its pen type with the favourite's colour, thickness and opacity. */
    fun applyFavorite(f: FavoritePen) {
        selectPen(f.brushId)
        updateConfig(penConfig.copy(color = f.colorArgb, width = f.width, opacity = f.opacity))
    }

    fun currentAsFavorite() = FavoritePen(penBrushId, penColor, penWidth, penOpacity)

    /** Brush for a new stroke from the current tool (the eraser draws nothing). */
    fun brush(): BrushSpec = when (tool) {
        Tool.Highlighter -> penBrush(highlighterConfig)
        else -> brushFor(penConfig)
    }

    /**
     * Brush for a new stroke with [c]. Stamp brushes carry their active preset (the seed is set
     * from the stroke's id when the stroke starts: [app.anotelly.core.ink.stamp.StampStrokes]).
     */
    fun brushFor(c: PenConfig): BrushSpec = penBrush(c)
}

/**
 * Brush for a new stroke with pen settings [c]. Stamp brushes carry their active preset; the
 * seed is set from the stroke's id when the stroke starts.
 */
fun penBrush(c: PenConfig, seed: Long = 0L): BrushSpec {
    // Ink pens carry their preset version and Advanced values, so later changes never restyle the stroke.
    if (c.isInk) return BrushSpec(c.brushId, withOpacity(c.color, c.opacity), c.width, c.feel, ink = app.anotelly.core.model.InkSpec(app.anotelly.core.ink.InkPresets.latest(c.brushId).version, c.inkParams))
    if (!c.isStamp) return BrushSpec(c.brushId, withOpacity(c.color, c.opacity), c.width, c.feel, highlighterTip = c.highlighterTip)
    val v = app.anotelly.core.ink.StampConfig.active(c)
    return BrushSpec(c.brushId, withOpacity(c.color, c.opacity), c.width, stamp = app.anotelly.core.model.StampSpec(v.name, v.version, seed, v.params))
}

/**
 * Counts a dialog or menu as open over [editor]'s page while it is in the composition. Pass
 * [onDismiss] so that Esc and Back can close it (see [EditorState.closeTopLayer]).
 */
@androidx.compose.runtime.Composable
fun TrackOverlay(editor: EditorState, onDismiss: (() -> Unit)? = null) {
    val latest = androidx.compose.runtime.rememberUpdatedState(onDismiss)
    androidx.compose.runtime.DisposableEffect(editor) {
        val entry = EditorState.OverlayEntry { latest.value }
        editor.pushOverlay(entry)
        onDispose { editor.popOverlay(entry) }
    }
}
