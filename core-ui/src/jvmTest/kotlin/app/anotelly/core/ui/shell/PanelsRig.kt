package app.anotelly.core.ui.shell

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.ui.Alignment
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.Density
import app.anotelly.core.model.*
import app.anotelly.core.model.oplog.Operation
import app.anotelly.core.storage.JvmStore
import app.anotelly.core.ui.*
import app.anotelly.core.ui.design.DesignTheme
import app.anotelly.core.ui.design.DsControlKey
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlin.test.assertTrue

/** A notebook in the new layout, for the sheet tests. */
internal class PanelRig(val app: AppState, val editor: EditorState, val store: app.anotelly.core.storage.NoteStore) {
    var exported: ExportFormat? = null
    val platform = PlatformActions(export = { _, _, f -> exported = f })
    val page get() = editor.pages.first().id
    val shell get() = app.shell
}

internal suspend fun TestScope.panelRig(pointer: String = "Mouse", leftHanded: Boolean = false, pages: Int = 3, recognizer: app.anotelly.core.ink.recognition.HandwritingRecognizer? = null): PanelRig {
    InkClipboard.strokes = emptyList(); InkClipboard.elements = emptyList()
    val store = JvmStore.open(null) { 1L }
    val app = AppState(store, StandardTestDispatcher(testScheduler), this, { 1L }, pointerName = pointer, pointerDrawsDefault = true, recognizer = recognizer)
    app.settings.load(); app.settings.updateFloatingBar(false)
    app.settings.markDeskTipsSeen()
    advanceUntilIdle()
    if (leftHanded) app.settings.updateLeftHanded(true)
    app.openNotebook(store.createNotebook("Maths", pageCount = pages, template = Template.Blank))
    advanceUntilIdle()
    return PanelRig(app, app.editor!!, store)
}

internal class PanelWindow(private val scene: ImageComposeScene, var width: Int, var height: Int, private val test: TestScope, private val size: MutableState<IntSize>) {
    /** Turns or resizes the window while the app runs, as a rotating tablet does. */
    fun resize(w: Int, h: Int) { turn(w, h); settle() }
    /** [resize] without waiting for anything. */
    fun turn(w: Int, h: Int) { width = w; height = h; size.value = IntSize(w, h) }
    private var t = 0L
    fun frames(n: Int = 8) { repeat(n) { t += 16_000_000L; scene.render(t) } }
    @OptIn(androidx.compose.ui.InternalComposeUiApi::class)
    fun sendKey(key: androidx.compose.ui.input.key.Key, type: androidx.compose.ui.input.key.KeyEventType, shift: Boolean = false) {
        scene.sendKeyEvent(androidx.compose.ui.input.key.KeyEvent(key = key, type = type, isShiftPressed = shift))
        frames(2)
    }
    /** The names of what has the keyboard's focus. */
    fun focused(): List<String> = nodes().filter { it.config.getOrNull(SemanticsProperties.Focused) == true }.map(::name)
    /** True when something in the window took the key, so the app's shortcuts never see it. */
    @OptIn(androidx.compose.ui.InternalComposeUiApi::class)
    fun takes(key: androidx.compose.ui.input.key.Key, ctrl: Boolean): Boolean =
        scene.sendKeyEvent(androidx.compose.ui.input.key.KeyEvent(key = key, type = androidx.compose.ui.input.key.KeyEventType.KeyDown, isCtrlPressed = ctrl)).also { frames(2) }
    fun snapshot(): org.jetbrains.skia.Image { t += 16_000_000L; return scene.render(t) }
    @OptIn(androidx.compose.ui.InternalComposeUiApi::class)
    fun dragMouse(start: androidx.compose.ui.geometry.Offset, end: androidx.compose.ui.geometry.Offset) {
        val mouse = androidx.compose.ui.input.pointer.PointerType.Mouse
        val primary = androidx.compose.ui.input.pointer.PointerButton.Primary
        val down = androidx.compose.ui.input.pointer.PointerButtons(isPrimaryPressed = true)
        scene.sendPointerEvent(androidx.compose.ui.input.pointer.PointerEventType.Press, start, type = mouse, buttons = down, button = primary)
        repeat(6) { i ->
            scene.sendPointerEvent(androidx.compose.ui.input.pointer.PointerEventType.Move, start + (end - start) * ((i + 1) / 6f),
                type = mouse, buttons = down)
            frames(1)
        }
        scene.sendPointerEvent(androidx.compose.ui.input.pointer.PointerEventType.Release, end, type = mouse,
            buttons = androidx.compose.ui.input.pointer.PointerButtons(), button = primary)
        frames()
    }
    /** Moves the test clock on by [ms], then draws. For [showPanels] with virtual time, where a blinking
     *  cursor means the clock never runs out of work and [settle] would not return. */
    fun pass(ms: Long) { frames(); test.testScheduler.advanceTimeBy(ms); test.testScheduler.runCurrent(); frames() }
    /** Lets background loads finish, then draws. */
    fun settle() { frames(); test.testScheduler.advanceUntilIdle(); frames() }
    fun nodes(): List<SemanticsNode> = scene.semanticsOwners.flatMap { all(it.rootSemanticsNode) }
    private fun all(n: SemanticsNode): List<SemanticsNode> = listOf(n) + n.children.flatMap { all(it) }
    fun name(n: SemanticsNode) = n.config.getOrNull(SemanticsProperties.ContentDescription)?.joinToString(" ").orEmpty()
    fun named(name: String) = nodes().filter { name(it) == name }
    fun has(name: String) = named(name).isNotEmpty()
    fun text(start: String) = nodes().any { n -> n.config.getOrNull(SemanticsProperties.Text)?.any { it.text.startsWith(start) } == true }
    fun disabled(name: String) = named(name).last().config.contains(SemanticsProperties.Disabled)
    fun click(name: String, inPane: String? = null) {
        val candidates = if (inPane == null) named(name) else all(pane(inPane) ?: error("no pane '$inPane'")).filter { name(it) == name }
        val n = candidates.lastOrNull { it.config.contains(SemanticsActions.OnClick) } ?: error("no clickable '$name'")
        n.config[SemanticsActions.OnClick].action!!.invoke(); frames()
    }
    fun whole(n: SemanticsNode) = Rect(n.positionInRoot, androidx.compose.ui.geometry.Size(n.size.width.toFloat(), n.size.height.toFloat()))
    fun pane(title: String): SemanticsNode? = nodes().firstOrNull { it.config.getOrNull(SemanticsProperties.PaneTitle) == title }
    fun paneBounds(title: String): Rect = (pane(title) ?: error("no pane '$title'")).boundsInRoot

    /** Every design-system control inside the pane [title] is at least [min] px each way. */
    fun assertTargets(title: String, min: Int) {
        val pane = pane(title) ?: error("no pane '$title'")
        val controls = all(pane).filter { it.config.getOrNull(DsControlKey) != null }
        assertTrue(controls.isNotEmpty(), "$title has controls")
        for (n in controls) assertTrue(n.size.height >= min && n.size.width >= min, "$title: '${n.config[DsControlKey]}' is ${n.size.width}x${n.size.height}")
    }

    /** A sheet beside the page is on the side away from the tool strip; over the page it is at the bottom. */
    fun assertSheetPlaced(title: String, layout: ShellLayout) {
        val b = paneBounds(title)
        assertTrue(b.left >= -1f && b.right <= width + 1f && b.bottom <= height + 1f, "$title is inside the window ($b)")
        if (layout.sheetOverPage || title == "Pages") assertTrue(b.top >= height * 0.15f, "$title leaves the top of the page ($b)")
        else if (layout.leftHanded) assertTrue(b.left < width / 2f, "$title is on the left ($b)")
        else assertTrue(b.right > width / 2f && b.left > width / 2f, "$title is on the right ($b)")
    }
}

/** [sizesViewport] makes the stand-in canvas report its size to the viewport, as the real canvas does. */
internal fun TestScope.showPanels(
    rig: PanelRig, width: Int, height: Int = 800, sizesViewport: Boolean = false, virtualTime: Boolean = false,
    dark: Boolean = false, fontScale: Float = 1f, /** As the Android app draws it. */ android: Boolean = false, body: PanelWindow.() -> Unit,
) {
    val size = mutableStateOf(IntSize(width, height))
    // A square scene, so the window inside it can be turned.
    val side = maxOf(width, height)
    // With [virtualTime] the app's own delays run on the test clock, so settle() waits them out at once.
    val context = if (virtualTime) StandardTestDispatcher(testScheduler) else Dispatchers.Unconfined
    val scene = ImageComposeScene(side, side, Density(1f, fontScale), context) {
        AnotellyTheme(dark = dark, designTheme = DesignTheme.Neutral) {
            CompositionLocalProvider(LocalEditorLayers provides rig.editor, LocalAndroidUi provides android) {
                Box(Modifier.wrapContentSize(Alignment.TopStart).requiredSize(size.value.width.dp, size.value.height.dp)) {
                    NotebookShell(rig.app, rig.editor, rig.platform, Modifier) { m ->
                        Box(if (sizesViewport) m.onSizeChanged { rig.editor.viewport.setViewSize(it.width.toFloat(), it.height.toFloat()) } else m)
                    }
                }
            }
        }
    }
    try { val w = PanelWindow(scene, width, height, this, size); w.frames(); w.body() } finally { scene.close() }
}

internal fun PanelRig.addInk(id: String = "s1", pageId: String = page) {
    val points = StrokePoints.Builder().apply { for (i in 0..40) add(100f + i * 3, 200f, 0.5f, timeMs = i) }.build()
    editor.perform(listOf(Operation.AddStroke(pageId, Stroke(id, BrushSpec("ballpoint", -16777216, 2f), points))))
}
