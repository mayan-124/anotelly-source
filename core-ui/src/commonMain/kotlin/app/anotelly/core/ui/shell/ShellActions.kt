package app.anotelly.core.ui.shell

import app.anotelly.core.ui.design.Words
import androidx.compose.ui.layout.positionInRoot
import app.anotelly.core.ui.headingInk
import app.anotelly.core.ui.ai.AiScope
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.focus.FocusRequester
import app.anotelly.core.model.ArrangeOp
import app.anotelly.core.model.ElementKind
import app.anotelly.core.ui.AppState
import app.anotelly.core.ui.DeskTheme
import app.anotelly.core.ui.PictureOut
import app.anotelly.core.ui.ShelfTools
import app.anotelly.core.ui.SelectShape
import app.anotelly.core.ui.arrangeSelection
import app.anotelly.core.ui.canLockSelection
import app.anotelly.core.ui.groupSelection
import app.anotelly.core.ui.lockSelection
import app.anotelly.core.ui.lockedElements
import app.anotelly.core.ui.pictureAction
import app.anotelly.core.ui.selectedGroups
import app.anotelly.core.ui.selectionItemCount
import app.anotelly.core.ui.ungroupSelection
import app.anotelly.core.ui.unlock
import app.anotelly.core.ui.EditorState
import app.anotelly.core.ui.EraserMode
import app.anotelly.core.ui.InkClipboard
import app.anotelly.core.ui.OpenBooks
import app.anotelly.core.ui.linesOf
import app.anotelly.core.ui.picture
import app.anotelly.core.ui.PdfTab
import app.anotelly.core.ui.PlatformActions
import app.anotelly.core.ui.ShelfEdge
import app.anotelly.core.ui.Tool
import app.anotelly.core.ui.ViewCommand
import app.anotelly.core.ui.addPage
import app.anotelly.core.ui.copySelection
import app.anotelly.core.ui.cutSelection
import app.anotelly.core.ui.deleteSelection
import app.anotelly.core.ui.design.DsIcon
import app.anotelly.core.ui.duplicateSelection
import app.anotelly.core.ui.flipSelection
import app.anotelly.core.ui.hasConvertibleInk
import app.anotelly.core.ui.liveSelection
import app.anotelly.core.ui.openPdfSearch
import app.anotelly.core.ui.pasteAtView
import app.anotelly.core.ui.recolorSelection
import app.anotelly.core.ui.requestBeautify
import app.anotelly.core.ui.toggleLive
import app.anotelly.core.ui.rotateSelection90
import app.anotelly.core.ui.runCommand
import app.anotelly.core.ui.selectAll
import app.anotelly.core.ui.requestRetype
import app.anotelly.core.ui.selectedInkText
import app.anotelly.core.ui.showOriginalInk
import app.anotelly.core.ui.toggleBookmarkHere
import app.anotelly.core.ui.addBranch
import app.anotelly.core.ui.board
import app.anotelly.core.ui.fitDrawing
import app.anotelly.core.ui.mindBox
import app.anotelly.core.ui.singleElement
import app.anotelly.core.ui.startMindMap

/** The groups action search lists, in this order. */
enum class ActionGroup(val label: String) {
    Tools("Tools"), Edit("Edit"), Page("Page"), View("View"), Study("Study"), File("File"), App("App"),
}

/**
 * One thing the user can do, registered once (see [buildShellActions]). The top bar, tool shelf,
 * More menu, page menu and action search read the name, shortcut and behaviour from here, so a
 * feature has one name and one shortcut everywhere. [disabledReason] is shown when it cannot run now.
 */
class ShellAction(
    val id: String,
    val name: String,
    val group: ActionGroup,
    val synonyms: List<String> = emptyList(),
    val shortcut: String? = null,
    val icon: DsIcon? = null,
    val disabledReason: String? = null,
    val run: () -> Unit,
) {
    val enabled: Boolean get() = disabledReason == null
}

/** The sheets of the pen, colour and brush controls (docs/features/pens-in-shell.md). */
sealed interface ShellSheetPage {
    /** Every pen and brush with a live stroke preview, grouped, with search and stars. */
    data object AllPens : ShellSheetPage
    /** One brush's own settings, with a live scratch area. */
    data class EditBrush(val brushId: String) : ShellSheetPage
    /** The pen's (or highlighter's) Basic and Advanced settings. */
    data class PenOptions(val brushId: String) : ShellSheetPage
    /** The full colour picker, saved colours, hex and eyedropper. */
    data object Colour : ShellSheetPage
}

/** Keys of a card review; the first four are the grades, in their order (docs/features/study-flow.md 5). */
enum class ReviewKey { Again, Hard, Good, Easy, Show, TakeBack }

/** Where the shell's own open/closed state lives (popover, menus, search). One per notebook screen. */
@Stable
class ShellState {
    /** The shelf tool whose tray is open ("pen", "insert", ...), or null. */
    var popover by mutableStateOf<String?>(null)
    /** The panel open under the selection bar ("recolour", "moveTo", "more", ...), or null. */
    var barPanel by mutableStateOf<String?>(null)
    var searchOpen by mutableStateOf(false)
    /** The "Arrange the tools" dialog is open. */
    var arrangeOpen by mutableStateOf(false)
    /** The window open over the page for a table, a sum or a graph. */
    var bench by mutableStateOf<Bench?>(null)
    /** The panel of Beautify while writing is open. */
    var liveOpen by mutableStateOf(false)
    /** The AI study helper stands beside the page. */
    var aiOpen by mutableStateOf(false)
    /** The floating tools stand at the foot of the page, and how many pixels of it they cover. */
    internal var toolsAtFoot by mutableStateOf(false)
    /** Android: the tools the bar had no room for; Add offers them. */
    internal var barOverflow by mutableStateOf<List<String>>(emptyList())
    internal var footCover by mutableStateOf(0f)
    /** The web panel lies over the page. */
    var webOpen by mutableStateOf(false)
    /** The flashcard review that is going on. */
    internal var review by mutableStateOf<ReviewSession?>(null)
    val webPlace = PanelPlace(600f, 640f)
    /** The 3D atlas is open over the page. */
    var atlasOpen by mutableStateOf(false)
    val atlasPlace = PanelPlace(980f, 760f)
    /** A web address waiting for "Open this address?". */
    var webLink by mutableStateOf<String?>(null)
    /** Set while a card review is on screen. */
    internal var onReviewKey: ((ReviewKey) -> Boolean)? = null
    /** A key pressed during a card review; false when there is no review or it does nothing now. */
    fun reviewKey(k: ReviewKey): Boolean = !typing && onReviewKey?.invoke(k) == true
    private enum class MoreInput { Other, Keyboard }
    private var moreInput by mutableStateOf<MoreInput?>(null)
    var moreOpen: Boolean
        get() = moreInput != null
        set(open) { moreInput = if (open) moreInput ?: MoreInput.Other else null }
    internal val moreOpenedByKeyboard: Boolean get() = moreInput == MoreInput.Keyboard
    internal val moreTriggerFocus = FocusRequester()

    internal fun openMore(fromKeyboard: Boolean = false) {
        moreInput = if (fromKeyboard) MoreInput.Keyboard else MoreInput.Other
    }

    var pageMenuOpen by mutableStateOf(false)
    var zoomMenuOpen by mutableStateOf(false)
    var exportOpen by mutableStateOf(false)
    var timerOpen by mutableStateOf(false)
    var renameOpen by mutableStateOf(false)
    var zoomValueOpen by mutableStateOf(false)
    /** The Desk's first-run tips are on screen. */
    var tipsOpen by mutableStateOf(false)
    /** The window can hold the Desk's docked side panel (set by the screen; see [DOCK_MIN_WIDTH]). */
    var dockAllowed by mutableStateOf(false)

    /** Where the Desk's controls are, for placing trays and menus next to them. */
    internal val anchors = ShellAnchors()
    internal val shelfDrag = ShelfDrag()
    internal var pageSpace: PageSpace? = null
    /** Where the page area begins in the window. */
    internal fun pageOrigin() = pageSpace?.coords?.takeIf { it.isAttached }?.positionInRoot() ?: androidx.compose.ui.geometry.Offset.Zero
    /** The pen in the shelf whose tray is open: the tray stands beside it. */
    internal var penAnchor by mutableStateOf("pen")

    /** The text fields of the sheets that have the focus (see [tracksTyping]). */
    internal val typingIn = mutableSetOf<Any>()

    /** True while text is being typed in a sheet: single-key shortcuts are off. */
    val typing: Boolean get() = typingIn.isNotEmpty()

    /** Where the page's right-click (or long-press) menu was asked for, in the page area's pixels, or null. */
    var pageContextAt by mutableStateOf<androidx.compose.ui.geometry.Offset?>(null)

    /** The sheet docked beside the page (All pens, Edit brush, Pen options, Colour), or null. Only one at a time. */
    var sheet by mutableStateOf<ShellSheetPage?>(null)

    /** The sheet the back arrow of [sheet] returns to (Edit brush came from All pens), or null for none. */
    var sheetBack by mutableStateOf<ShellSheetPage?>(null)

    /** Opens [page] (closing the popover and menus; the page itself stays visible beside it). */
    fun openSheet(page: ShellSheetPage, back: ShellSheetPage? = null) { popover = null; closeMenus(); sheetBack = back; sheet = page }

    fun closeSheet() { sheet = null; sheetBack = null }

    /** One step back inside the sheets (the back arrow), or a close when there is nowhere to go back to. */
    fun sheetBackOrClose() { val b = sheetBack; sheetBack = null; sheet = b }

    fun closeMenus() { moreOpen = false; pageMenuOpen = false; zoomMenuOpen = false; pageContextAt = null }

    /** Back to a clean state (a notebook was closed). */
    fun reset() {
        barPanel = null; bench = null; aiOpen = false; webOpen = false; atlasOpen = false; review = null; liveOpen = false; closeSheet(); popover = null; searchOpen = false; exportOpen = false; timerOpen = false; renameOpen = false; zoomValueOpen = false; tipsOpen = false; closeMenus() }
}

/** Opens the AI helper, on the selection when there is one, or closes it. */
fun AppState.toggleAi() {
    val e = editor ?: return
    if (!ai.available) return
    shell.closeMenus(); shell.popover = null
    if (shell.aiOpen) { shell.aiOpen = false; return }
    if (e.liveSelection() != null) ai.scope = AiScope.Selection else if (ai.scope == AiScope.Selection) ai.scope = AiScope.Page
    shell.aiOpen = true
}
fun AppState.toggleWeb() { if (editor == null) return; shell.closeMenus(); shell.popover = null; shell.atlasOpen = false; shell.webOpen = !shell.webOpen }
fun AppState.toggleAtlas() { if (editor == null) return; shell.closeMenus(); shell.popover = null; shell.webOpen = false; if (!shell.atlasOpen) atlas.ask(); shell.atlasOpen = !shell.atlasOpen }
/** Looks for the selected words (typed or handwritten) in the 3D atlas. */
fun AppState.showIn3D() {
    val e = editor ?: return
    launch {
        val w = app.anotelly.core.ui.ai.AiNotes.gather(this@showIn3D, e, AiScope.Selection).words.lineSequence().firstOrNull { it.isNotBlank() }?.trim().orEmpty()
        if (editor !== e) return@launch
        if (w.isEmpty()) { message = "No word could be read in the selection."; return@launch }
        if (w.length > 60) { message = "Select one word or name, for example \"left ventricle\"."; return@launch }
        shell.barPanel = null; shell.webOpen = false; atlas.ask(find = w); shell.atlasOpen = true
    }
}

/** What an action needs from the screen. */
class ShellContext(
    val app: AppState,
    val editor: EditorState,
    val platform: PlatformActions,
    val shell: ShellState,
)

/** Builds every action once. The order here is the order of the empty action search. */
fun buildShellActions(c: ShellContext): List<ShellAction> {
    val app = c.app
    val e = c.editor
    val t = e.tools
    val vp = e.viewport
    val shell = c.shell
    val hasSel = e.liveSelection() != null
    val noSel = if (hasSel) null else "Select something with the Lasso first"
    val pdf = e.pdfText != null
    val pageId = vp.layout.ids.getOrNull(vp.currentPage)
    val out = ArrayList<ShellAction>()
    fun add(
        id: String, name: String, group: ActionGroup, icon: DsIcon? = null, shortcut: String? = null,
        synonyms: List<String> = emptyList(), disabled: String? = null, run: () -> Unit,
    ) { out += ShellAction(id, name, group, synonyms, shortcut, icon, disabled, run) }
    fun tool(id: String, name: String, tool: Tool, icon: DsIcon?, key: String?, syn: List<String> = emptyList(), disabled: String? = null) =
        add(id, name, ActionGroup.Tools, icon, key, syn, disabled) { t.tool = tool; shell.closeMenus() }

    // ---- Tools (the strip, in strip order) ----
    tool("pen", "Pen", Tool.Pen, DsIcon.Pen, "P", listOf("write", "ink", "draw", "ballpoint", "fountain"))
    tool("highlighter", "Highlighter", Tool.Highlighter, DsIcon.Highlighter, "H", listOf("marker", "highlight"))
    tool("eraser", "Eraser", Tool.Eraser, DsIcon.Eraser, "E", listOf("rubber", "rub out", "remove ink"))
    tool("lasso", "Lasso", Tool.Lasso, DsIcon.Lasso, "O", listOf("select", "loop", "move", "circle"))
    tool("shape", "Shape", Tool.Shape, DsIcon.Shapes, "S", listOf("shapes", "line", "arrow", "rectangle", "circle", "ellipse"))
    tool("text", "Text", Tool.Text, DsIcon.Text, "N", listOf("type", "note", "typed text", "text box"))
    add("insert", "Insert", ActionGroup.Tools, DsIcon.Add, null, listOf("add", "picture", "sticker", "image")) { shell.closeMenus(); shell.popover = "insert" }
    add("moreTools", "More tools", ActionGroup.Tools, DsIcon.More, null, listOf("fill", "laser", "eyedropper", "other tools")) { shell.closeMenus(); shell.popover = "moreTools" }
    tool("selectText", "Select text", Tool.PdfText, DsIcon.TextSelect, "M", listOf("pdf text", "copy pdf text", "highlight pdf"), if (pdf) null else "Only in a PDF notebook")
    tool("picture", "Insert picture", Tool.Image, DsIcon.Image, null, listOf("image", "photo", "png", "jpeg", "add picture"), if (c.platform.pickImage != null) null else "Not available here")
    tool("sticker", "Sticker", Tool.Sticker, DsIcon.Sticker, null, listOf("stamp", "emoji", "star", "tick"))
    tool("tape", "Recall tape", Tool.Tape, DsIcon.Tape, "T", listOf("tape", "cover", "hide", "mask"))
    tool("card", "Flashcard card", Tool.Card, DsIcon.Cards, null, listOf("make card", "question and answer"))
    tool("fill", "Fill", Tool.Bucket, DsIcon.Bucket, "G", listOf("bucket", "paint bucket", "colour fill"))
    tool("laser", "Laser pointer", Tool.Laser, DsIcon.Laser, "L", listOf("pointer", "present", "trail"))
    tool("eyedropper", "Pick colour from page", Tool.Eyedropper, DsIcon.Eyedropper, "I", listOf("eyedropper", "colour picker", "sample colour"))
    tool("cover", "Cover and retype", Tool.Cover, DsIcon.Text, "K", listOf("whiteout", "replace pdf text"), if (pdf) null else "Only in a PDF notebook")
    val one = e.singleElement()
    val table = one?.takeIf { it.second.type == ElementKind.Table }
    val graph = one?.takeIf { it.second.type == ElementKind.Graph }
    fun bench(b: Bench) { shell.closeMenus(); shell.popover = null; shell.bench = b }
    add("table", if (table != null) "Edit table" else "Table", ActionGroup.Tools, DsIcon.Table, null, listOf("grid", "spreadsheet", "rows", "columns", "csv", "sum")) { bench(Bench.Table(table)) }
    add("maths", if (hasSel) "Work out the selected sum" else "Maths", ActionGroup.Tools, DsIcon.Maths, null, listOf("calculator", "solve", "equation", "math", "algebra", "sum")) { bench(Bench.Maths()) }
    if (app.capture.encode != null) add("scan", "Scan documents", ActionGroup.Tools, DsIcon.Scan, null, listOf("camera", "photo", "paper", "document", "worksheet")) { bench(Bench.Scan(ScanJob(app.capture))) }
    val readable = e.picture()?.takeIf { app.pictureReader != null }
    if (readable != null) add("pictureText", "Copy the text in this picture", ActionGroup.Tools, DsIcon.Text, null, listOf("ocr", "read", "recognise", "words")) {
        shell.closeMenus()
        app.capture.run("Reading picture") {
            val words = readable.assetId?.let(e.state::asset)?.let { app.pictureReader!!.read(it.bytes) }.orEmpty()
            if (words.isEmpty()) app.message = "No text was found in this picture." else { writeMarker?.invoke(linesOf(words)); app.message = "Text copied." }
        }
    }
    add("graph", if (graph != null) "Edit graph" else "Graph", ActionGroup.Tools, DsIcon.Graph, null, listOf("plot", "function", "curve", "chart", "axes")) { bench(Bench.Graph(graph)) }
    add("mindmap", "Start a mind map", ActionGroup.Tools, DsIcon.Branch, null, listOf("mind map", "bubble", "brainstorm")) { shell.closeMenus(); shell.popover = null; e.startMindMap() }
    val boxed = if (e.mindBox() != null) null else "Select one box first"
    add("branch", "Add a branch", ActionGroup.Edit, DsIcon.Branch, "Tab", listOf("child", "mind map", "sub topic"), boxed) { e.addBranch(sibling = false) }
    add("sibling", "Add a box beside it", ActionGroup.Edit, DsIcon.Branch, "Enter", listOf("sibling", "mind map"), boxed) { e.addBranch(sibling = true) }
    if (e.board != null) add("fitDrawing", "Show everything drawn", ActionGroup.View, DsIcon.Board, null, listOf("fit board", "zoom to all", "overview")) { e.fitDrawing() }
    add("strokeEraser", "Stroke eraser", ActionGroup.Tools, DsIcon.Eraser, null, listOf("erase whole stroke")) { t.eraserMode = EraserMode.Stroke; t.tool = Tool.Eraser }
    add("pointEraser", "Point eraser", ActionGroup.Tools, DsIcon.Eraser, "Shift+E", listOf("partial eraser", "erase part")) { t.eraserMode = EraserMode.Partial; t.tool = Tool.Eraser }
    add("penSettings", "Pen settings", ActionGroup.Tools, DsIcon.Pen, "Ctrl+Shift+P", listOf("brush settings", "pen options", "more options", "smoothing", "pressure")) {
        e.penSettingsFor = (t.activeConfig ?: t.penConfig).brushId
    }
    add("penColour", "Pen colour", ActionGroup.Tools, DsIcon.Palette, "Ctrl+Shift+C", listOf("color", "colours", "palette", "more colours"),
        disabled = if (t.activeConfig != null) null else "Choose the Pen or Highlighter first") { e.colorPickerOpen = true }
    add("inputMode", if (app.fingerDraws) "${app.pointerName} draws (tap to pan instead)" else "${app.pointerName} pans (tap to draw instead)", ActionGroup.Tools,
        DsIcon.Pan, null, listOf("finger draws", "mouse draws", "touch drawing", "palm", "pan")) { app.fingerDraws = !app.fingerDraws }

    // ---- Edit ----
    add("undo", "Undo", ActionGroup.Edit, DsIcon.Undo, "Ctrl+Z", listOf("take back", "revert"), if (e.canUndo) null else "Nothing to undo") { e.undo() }
    add("redo", "Redo", ActionGroup.Edit, DsIcon.Redo, "Ctrl+Y", listOf("do again"), if (e.canRedo) null else "Nothing to redo") { e.redo() }
    add("history", "History", ActionGroup.Edit, DsIcon.History, "Ctrl+H", listOf("undo list", "steps", "versions")) { shell.closeMenus(); e.historyOpen = true }
    add("selectAll", "Select all", ActionGroup.Edit, DsIcon.Lasso, "Ctrl+A", listOf("select everything"), if (pageId != null) null else "No page") {
        if (pageId != null) { t.tool = Tool.Lasso; e.selectAll(pageId) }
    }
    add("copy", "Copy", ActionGroup.Edit, DsIcon.Copy, "Ctrl+C", disabled = noSel) { e.copySelection() }
    add("cut", "Cut", ActionGroup.Edit, DsIcon.Cut, "Ctrl+X", disabled = noSel) { e.cutSelection() }
    add("paste", "Paste", ActionGroup.Edit, DsIcon.Paste, "Ctrl+V", disabled = if (InkClipboard.isEmpty && c.app.capture.readClipboard == null) "Nothing copied yet" else null) { e.pasteAtView() }
    add("duplicate", "Duplicate", ActionGroup.Edit, DsIcon.Duplicate, "Ctrl+D", listOf("copy in place", "clone"), noSel) { e.duplicateSelection() }
    add("delete", "Delete selection", ActionGroup.Edit, DsIcon.Delete, "Delete", listOf("bin", "remove", "trash", "clear"), noSel) { e.deleteSelection() }
    add("flipH", "Flip left to right", ActionGroup.Edit, DsIcon.FlipHorizontal, "Ctrl+Shift+F", listOf("mirror"), noSel) { e.flipSelection(horizontal = true) }
    add("flipV", "Flip top to bottom", ActionGroup.Edit, DsIcon.FlipVertical, "Ctrl+Alt+F", listOf("mirror", "upside down"), noSel) { e.flipSelection(horizontal = false) }
    add("turnLeft", "Turn left", ActionGroup.Edit, DsIcon.RotateLeft, "Ctrl+[", listOf("rotate"), noSel) { e.rotateSelection90(clockwise = false) }
    add("turnRight", "Turn right", ActionGroup.Edit, DsIcon.RotateRight, "Ctrl+]", listOf("rotate"), noSel) { e.rotateSelection90(clockwise = true) }
    val onePage = if (e.pages.size > 1) noSel else "The notebook has one page"
    add("copyToPage", "Copy selection to page", ActionGroup.Edit, DsIcon.CopyTo, null, listOf("send to page", "duplicate on page"), onePage) { e.sendToPage = false }
    add("moveToPage", "Move selection to page", ActionGroup.Edit, DsIcon.MoveTo, null, listOf("send to page"), onePage) { e.sendToPage = true }
    // Selection batch: group, lock, arrange, pictures. Ctrl+Alt chords are Windows-only and can be switched off in the Lasso tray.
    val ctrlAlt = t.selectPrefs.ctrlAltKeys
    fun chord(k: String) = if (ctrlAlt) k else null
    val grouped = e.selectedGroups().isNotEmpty()
    add("group", "Group", ActionGroup.Edit, DsIcon.Group, chord("Ctrl+Alt+G"), listOf("join", "bind together"),
        if (e.selectionItemCount() >= 2) null else "Select two or more things") { e.groupSelection() }
    add("ungroup", "Ungroup", ActionGroup.Edit, DsIcon.Group, chord("Ctrl+Alt+Shift+G"), listOf("split group", "separate"),
        if (grouped) null else "The selection is not a group") { e.ungroupSelection() }
    add("lock", "Lock or unlock", ActionGroup.Edit, DsIcon.Lock, chord("Ctrl+Alt+L"), listOf("lock picture", "protect", "freeze", "unlock"),
        if (e.canLockSelection() || e.lockedHint != null) null else "Select text, shapes, stickers or pictures (ink cannot be locked), or tap a locked one") {
        val hint = e.lockedHint
        if (e.canLockSelection()) e.lockSelection() else if (hint != null) e.unlock(hint.pageId, hint.elementId)
    }
    add("toFront", "Bring to front", ActionGroup.Edit, DsIcon.Layers, chord("Ctrl+Alt+]"), listOf("arrange", "on top"), noSel) { e.arrangeSelection(ArrangeOp.ToFront) }
    add("forward", "Bring forward", ActionGroup.Edit, DsIcon.Layers, chord("Ctrl+Alt+Shift+]"), listOf("arrange", "up one"), noSel) { e.arrangeSelection(ArrangeOp.Forward) }
    add("backward", "Send backward", ActionGroup.Edit, DsIcon.Layers, chord("Ctrl+Alt+Shift+["), listOf("arrange", "down one"), noSel) { e.arrangeSelection(ArrangeOp.Backward) }
    add("toBack", "Send to back", ActionGroup.Edit, DsIcon.Layers, chord("Ctrl+Alt+["), listOf("arrange", "behind"), noSel) { e.arrangeSelection(ArrangeOp.ToBack) }
    add("readAloud", "Read the handwriting of this page", ActionGroup.Page, DsIcon.Text, null, listOf("screen reader", "say", "recognise")) { shell.closeMenus(); readAloud(c, vp.currentPage) }
    add("inkHeading", "Make a heading from handwriting", ActionGroup.Edit, DsIcon.Bookmark, chord("Ctrl+Alt+H"), listOf("outline", "contents", "title", "chapter"),
        if (e.headingInk().isEmpty()) "Select handwriting first" else null) { shell.barPanel = "heading" }
    for (p in t.pens) add(ShelfTools.PEN + p.brushId, p.label, ActionGroup.Tools, DsIcon.Pen, null, listOf("pen type", "write")) { shell.closeMenus(); t.selectPen(p.brushId) }
    add("selectorShape", "Toggle freeform and rectangle select", ActionGroup.Tools, DsIcon.Lasso, "Shift+O", listOf("box select", "marquee", "lasso shape")) {
        t.selectPrefs = t.selectPrefs.copy(shape = if (t.selectPrefs.shape == SelectShape.Freeform) SelectShape.Rectangle else SelectShape.Freeform); t.tool = Tool.Lasso
    }
    add("copyAsPicture", "Copy as picture", ActionGroup.Edit, DsIcon.Image, chord("Ctrl+Alt+C"), listOf("copy image", "png"), noSel) { e.pictureAction(PictureOut.Copy) }
    add("sharePicture", "Share selection as picture", ActionGroup.Edit, DsIcon.Share, null, listOf("send picture"), noSel) { e.pictureAction(PictureOut.Share) }
    add("savePicture", "Save selection as picture", ActionGroup.Edit, DsIcon.Image, null, listOf("export png"), noSel) { e.pictureAction(PictureOut.Save) }
    add("turnIntoPicture", "Turn selection into picture", ActionGroup.Edit, DsIcon.Image, null, listOf("flatten", "rasterize"), noSel) { e.pictureAction(PictureOut.Turn) }
    val inkText = if (e.canBeautify && e.liveSelection() != null) e.selectedInkText() else emptyList()
    add("showOriginalInk", "Show original ink", ActionGroup.Edit, DsIcon.History, null, listOf("undo beautify", "handwriting back"),
        if (inkText.isNotEmpty()) null else "Select beautified text first") { e.showOriginalInk() }
    add("editInkText", "Edit converted text", ActionGroup.Edit, DsIcon.Text, null, listOf("retype", "correct", "beautify"),
        if (inkText.size == 1) null else "Select one beautified text first") { e.requestRetype() }
    add("recolour", "Recolour selection", ActionGroup.Edit, DsIcon.Palette, null, listOf("change colour", "colour selection", "color"), noSel) {
        e.recolorSelection(t.activeConfig?.color ?: t.penColor)
    }
    if (e.live != null) add("live", if (e.live?.on == true) "Stop beautifying while I write" else "Beautify while I write", ActionGroup.Tools, DsIcon.LiveText, "F7", listOf("real time", "live", "font", "convert", "automatic", "handwriting to text")) { shell.closeMenus(); app.toggleLive() }
    add("beautify", "Beautify handwriting", ActionGroup.Edit, DsIcon.Convert, "Ctrl+Shift+B", listOf("convert", "handwriting to text", "tidy", "straighten", "ocr"),
        if (!e.canBeautify) "Handwriting recognition is not available" else if (!e.hasConvertibleInk()) "Select handwriting first" else null) { e.requestBeautify() }

    // ---- Page ----
    add("addPage", "Add page", ActionGroup.Page, DsIcon.AddPage, "Ctrl+Enter", listOf("new page", "insert page", "page after")) {
        shell.closeMenus(); val i = e.addPage(vp.currentPage); vp.animateToPage(i)
    }
    add("pages", "Pages", ActionGroup.Page, DsIcon.Pages, "Ctrl+Shift+G", listOf("thumbnails", "page grid", "reorder pages", "delete page", "move page")) { shell.closeMenus(); e.pagesOpen = true }
    add("goToPage", "Go to page", ActionGroup.Page, DsIcon.Page, "Ctrl+G", listOf("jump", "page number")) { shell.closeMenus(); e.goToPageOpen = true }
    add("pageSetup", "Page setup", ActionGroup.Page, DsIcon.Grid, null, listOf("paper", "template", "ruled", "lined", "grid", "dotted", "page size", "a4", "background")) { shell.closeMenus(); e.pagesOpen = true }
    add("nextPage", "Next page", ActionGroup.Page, DsIcon.Forward, "Page Down", disabled = if (vp.currentPage < e.pages.size - 1) null else "This is the last page") { e.runCommand(ViewCommand.NextPage) }
    add("previousPage", "Previous page", ActionGroup.Page, DsIcon.Back, "Page Up", disabled = if (vp.currentPage > 0) null else "This is the first page") { e.runCommand(ViewCommand.PreviousPage) }
    add("firstPage", "First page", ActionGroup.Page, DsIcon.Page, "Home") { e.runCommand(ViewCommand.FirstPage) }
    add("lastPage", "Last page", ActionGroup.Page, DsIcon.Page, "End") { e.runCommand(ViewCommand.LastPage) }
    add("bookmark", "Bookmark this page", ActionGroup.Page, DsIcon.Bookmark, "Ctrl+B", listOf("mark page", "star page")) { shell.closeMenus(); e.toggleBookmarkHere() }
    add("contents", if (pdf) "Contents and bookmarks" else "Bookmarks", ActionGroup.Page, DsIcon.Bookmark, "Ctrl+Shift+M", listOf("outline", "table of contents", "toc")) { shell.closeMenus(); e.pdfPanel = PdfTab.Outline }
    add("find", "Find", ActionGroup.Page, DsIcon.Search, "Ctrl+F", listOf("search", "find text", "look for"),
        if (e.canFind) null else "Find works in PDF notebooks for now") { shell.closeMenus(); e.openPdfSearch() }

    // ---- View ----
    add("focusMode", "Focus mode", ActionGroup.View, DsIcon.Visible, "F11", listOf("hide toolbars", "quiet", "distraction free", "full screen", "hide ui", "quiet screen")) { shell.closeMenus(); shell.popover = null; app.focus.quiet = !app.focus.quiet }
    add("zoomIn", "Zoom in", ActionGroup.View, DsIcon.ZoomIn, "Ctrl++", listOf("bigger", "magnify")) { e.runCommand(ViewCommand.ZoomIn) }
    add("zoomOut", "Zoom out", ActionGroup.View, DsIcon.ZoomOut, "Ctrl+-", listOf("smaller")) { e.runCommand(ViewCommand.ZoomOut) }
    add("fitWidth", "Fit page width", ActionGroup.View, DsIcon.ZoomIn, "Ctrl+0", listOf("fit width", "zoom to width")) { e.runCommand(ViewCommand.FitWidth) }
    add("fitPage", "Fit whole page", ActionGroup.View, DsIcon.ZoomOut, "Ctrl+9", listOf("fit page", "zoom to page")) { e.runCommand(ViewCommand.FitPage) }
    add("zoom100", "Zoom to 100%", ActionGroup.View, DsIcon.ZoomIn, "Ctrl+1", listOf("actual size")) { e.runCommand(ViewCommand.Zoom100) }
    add("zoom200", "Zoom to 200%", ActionGroup.View, DsIcon.ZoomIn, "Ctrl+2") { e.runCommand(ViewCommand.Zoom200) }
    add("zoom400", "Zoom to 400%", ActionGroup.View, DsIcon.ZoomIn, "Ctrl+3") { e.runCommand(ViewCommand.Zoom400) }

    add("floatingBar", if (app.settings.floatingBar) "Use the tool shelf" else "Use the floating toolbar", ActionGroup.View, DsIcon.Sliders, null, listOf("toolbar", "layout", "bars", "floating", "shelf")) { shell.closeMenus(); shell.popover = null; app.settings.updateFloatingBar(!app.settings.floatingBar); app.settings.updateSimpleBar(false) }
    for (edge in ShelfEdge.entries) {
        add("shelf${edge.label}", "Tool shelf at the ${edge.id}", ActionGroup.View, synonyms = listOf("dock", "toolbar position", "shelf")) { shell.closeMenus(); app.settings.updateShelfEdge(edge) }
    }

    if (shell.dockAllowed) add("sidePanel", "Side panel", ActionGroup.View, DsIcon.SidePanel, "F9", listOf("dock", "sidebar", "thumbnails beside the page")) {
        shell.closeMenus(); shell.popover = null; app.toggleSidePanel()
    }
    add("tips", "Quick tour", ActionGroup.App, DsIcon.Help, null, listOf("tips", "help", "first run", "how to")) {
        shell.closeMenus(); shell.popover = null; app.focus.quiet = false; app.settings.showDeskTipsAgain(); shell.tipsOpen = true
    }

    // ---- Study ----
    add("flashcards", "Flashcards", ActionGroup.Study, DsIcon.Cards, null, listOf("cards", "quiz", "revise", "revision", "learn")) { shell.closeMenus(); e.recallOpen = false; shell.timerOpen = false; e.cardsOpen = true }
    add("recall", "Recall", ActionGroup.Study, DsIcon.Recall, "Ctrl+Shift+T", listOf("recall mode", "cover answers", "test myself", "tape list")) { shell.closeMenus(); e.cardsOpen = false; shell.timerOpen = false; e.recallOpen = true }
    add("timer", "Study timer", ActionGroup.Study, DsIcon.Timer, null, listOf("pomodoro", "focus timer", "countdown", "break")) { shell.closeMenus(); e.recallOpen = false; e.cardsOpen = false; shell.timerOpen = true }

    if (app.sound.devices != null) {
        add("record", if (app.sound.recording) "Stop recording" else "Record sound", ActionGroup.Study, DsIcon.Mic, "F8", listOf("audio", "microphone", "lecture", "voice", "sound")) { shell.closeMenus(); shell.popover = null; if (app.sound.recording) app.sound.stop() else app.sound.record() }
        add("recordings", "Recordings", ActionGroup.Study, DsIcon.Play, null, listOf("audio", "listen", "play", "sound")) { shell.closeMenus(); app.sound.listOpen = true }
        val heard = e.liveSelection()?.let { s -> s.strokeIds.mapNotNull { e.state.stroke(s.pageId, it)?.startMs }.filter { it > 0 }.minOrNull() }?.let { app.sound.heardAt(e, it) }
        add("playHere", "Play from here", ActionGroup.Study, DsIcon.Play, null, listOf("listen", "what was said"), if (heard != null) null else "Select ink written during a recording") { heard?.let { (r, ms) -> app.sound.play(r.id, (ms - 2000).coerceAtLeast(0)) } }
    }

    if (app.ai.available) add("ai", "AI study helper", ActionGroup.Study, DsIcon.Spark, "F6", listOf("ai", "chat", "claude", "chatgpt", "gemini", "explain", "summarise", "summary", "quiz", "tutor", "assistant", "ollama")) {
        app.toggleAi()
    }
    add("web", "Web panel", ActionGroup.Study, DsIcon.Language, "F4", listOf("browser", "internet", "google", "website", "youtube", "wikipedia", "translate")) { app.toggleWeb() }
    if (app.atlas.view != null) {
        add("atlas", "3D atlas", ActionGroup.Study, DsIcon.Cube, "F10", listOf("3d", "model", "anatomy", "body", "heart", "brain", "organ", "cell", "dna", "molecule", "atom", "crystal", "planet", "solid", "dissect", "biology", "chemistry")) { app.toggleAtlas() }
        add("show3d", "Show in 3D", ActionGroup.Study, DsIcon.Cube, null, listOf("3d", "model", "look up"), if (e.liveSelection() != null) null else "Select a word first") { app.showIn3D() }
    }

    // ---- Several notebooks ----
    add("newTab", "Open another notebook", ActionGroup.View, DsIcon.Add, "Ctrl+T", listOf("tab", "second notebook", "switch")) { shell.closeMenus(); app.books.picking = OpenBooks.Pick.Tab }
    add("split", if (app.books.side != null) "Close the side view" else "Show a notebook beside this one", ActionGroup.View, DsIcon.Split, "Ctrl+\\", listOf("split view", "side by side", "two notebooks", "reference")) {
        shell.closeMenus(); if (app.books.side != null) app.books.closeSide() else app.books.picking = OpenBooks.Pick.Side
    }
    if (app.vault.engine != null && !app.vault.isProtected(e.notebookId)) add("lockBook", "Lock this notebook", ActionGroup.File, DsIcon.Lock, null, listOf("passcode", "password", "private", "encrypt", "protect")) { shell.closeMenus(); app.vault.lock(listOf(e.notebookId)) }

    // ---- File and app ----
    add("share", "Share", ActionGroup.File, DsIcon.Export, null, listOf("export", "pdf", "png", "send", "save as", "print"),
        if (c.platform.export != null) null else "Export is not available here") { shell.closeMenus(); e.textFlush?.invoke(); shell.exportOpen = true }
    add("rename", "Rename notebook", ActionGroup.File, DsIcon.Text, "F2", listOf("title", "name")) { shell.closeMenus(); shell.renameOpen = true }
    add("back", "Back to Library", ActionGroup.App, DsIcon.Back, "Alt+Left", listOf("library", "close notebook", "home", "exit")) { shell.closeMenus(); app.closeNotebook() }
    add("settings", "Settings", ActionGroup.App, DsIcon.Settings, null, listOf("preferences", "options", "theme", "left handed", "layout", "dark mode")) {
        shell.closeMenus(); if (app.mayClose { app.closeNow(); app.openSettings() }) { app.closeNow(); app.openSettings() }
    }
    add("arrangeTools", "Arrange the tools", ActionGroup.App, DsIcon.Sliders, null, listOf("customise toolbar", "edit toolbar", "add tool", "remove tool", "quick colours")) { shell.closeMenus(); shell.arrangeOpen = true }
    for (theme in DeskTheme.entries) add("theme-${theme.id}", "Colours: ${theme.label}", ActionGroup.View, DsIcon.Palette, null, listOf("theme", "appearance", "skin")) { shell.closeMenus(); c.app.settings.updateDeskTheme(theme) }
    add("searchActions", "Search actions", ActionGroup.App, DsIcon.Search, "Ctrl+K", listOf("command palette", "find a feature", "commands")) { shell.closeMenus(); shell.searchOpen = true }
    add("more", "More", ActionGroup.App, DsIcon.MoreHorizontal, null, listOf("menu", "other")) { shell.openMore() }
    return out
}

/** Finds actions by name, synonym or shortcut. */
object ActionSearch {
    /** Lower score = better match is not used: higher is better; 0 means no match. */
    internal fun score(a: ShellAction, token: String): Int {
        // Where the buttons show plainer names, those are searched too.
        return if (Words.plain && Words.say(a.name) != a.name) maxOf(score(a, a.name, token), score(a, Words.say(a.name), token)) else score(a, a.name, token)
    }

    private fun score(a: ShellAction, shown: String, token: String): Int {
        val name = shown.lowercase()
        val words = name.split(' ', '-', '/')
        return when {
            name == token -> 100
            name.startsWith(token) -> 80
            words.any { it.startsWith(token) } -> 60
            a.synonyms.any { it.lowercase() == token } -> 55
            a.synonyms.any { s -> s.lowercase().split(' ').any { it.startsWith(token) } } -> 45
            name.contains(token) -> 30
            a.synonyms.any { it.lowercase().contains(token) } -> 20
            a.shortcut?.lowercase()?.replace(" ", "")?.contains(token.replace(" ", "")) == true -> 10
            else -> 0
        }
    }

    /** Actions matching every word of [query], best first; ties keep the registry order. An empty query lists all. */
    fun search(all: List<ShellAction>, query: String): List<ShellAction> {
        val tokens = query.trim().lowercase().split(' ').filter { it.isNotEmpty() }
        if (tokens.isEmpty()) return all.filter { it.id != "more" }
        return all.asSequence()
            .mapIndexed { i, a ->
                val scores = tokens.map { score(a, it) }
                Triple(a, if (scores.any { it == 0 }) 0 else scores.sum(), i)
            }
            .filter { it.second > 0 }
            .sortedWith(compareByDescending<Triple<ShellAction, Int, Int>> { it.second }.thenBy { it.third })
            .map { it.first }.toList()
    }
}
