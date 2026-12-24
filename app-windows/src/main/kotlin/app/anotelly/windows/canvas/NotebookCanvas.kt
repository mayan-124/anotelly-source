package app.anotelly.windows.canvas

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.asSkiaBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import app.anotelly.core.ui.SettledPages
import app.anotelly.core.ui.drawSettled
import kotlin.math.roundToInt
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isAltPressed
import androidx.compose.ui.input.pointer.isCtrlPressed
import androidx.compose.ui.input.pointer.isPrimaryPressed
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.isTertiaryPressed
import androidx.compose.ui.input.pointer.isShiftPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import app.anotelly.core.ink.PointerKind
import app.anotelly.core.ui.EditorState
import app.anotelly.core.ui.VelocityTracker
import app.anotelly.core.ui.PageToolLayer
import app.anotelly.core.ui.ElementLayer
import app.anotelly.core.ui.ElementPainter
import app.anotelly.core.ui.drawPageElements
import app.anotelly.core.ui.drawPageBackground
import app.anotelly.core.ui.rememberElementPainter
import app.anotelly.core.ui.isHidden
import app.anotelly.core.ui.LocalPaperColors
import app.anotelly.core.ui.PaperColors
import app.anotelly.core.ui.drawDesk
import app.anotelly.core.ui.drawSheet
import app.anotelly.core.ui.drawTemplate
import app.anotelly.windows.app.InputMode
import app.anotelly.windows.input.PenEvent
import app.anotelly.windows.input.PenInputService
import app.anotelly.windows.input.PenPhase
import app.anotelly.windows.ui.DebugOverlay
import javax.swing.SwingUtilities
import kotlin.math.pow

/** Page images behind the ink (PDF pages). Implemented with PDFBox in the pdf package. */
interface PageBackgrounds {
    /** Best image available now for [pdfPageIndex], at least [widthPx] wide if possible; may be null. */
    fun image(pdfPageIndex: Int, widthPx: Float): ImageBitmap?
    fun close()
}

/**
 * The page canvas for an open notebook on Windows.
 * - Dry layer: paper, templates, PDF pages and finished strokes (Compose paths from the shared
 *   stroke outline, cached in page units and drawn with the zoom/pan transform).
 * - Live layer: [CanvasInk], fed by the pen hooks ([PenInputService]) and by the mouse.
 * Mouse: the left button draws when "mouse draws" is on (pressure simulated from speed),
 * otherwise it pans; the right and middle buttons pan; the wheel scrolls; Ctrl+wheel zooms at
 * the cursor; Shift+wheel scrolls sideways.
 */
@Composable
fun NotebookCanvas(
    editor: EditorState,
    pen: PenInputService,
    prefs: InkPrefs,
    mouseDraws: () -> Boolean,
    showDebug: Boolean,
    backgrounds: (EditorState) -> PageBackgrounds?,
    isOpen: () -> Boolean,
    inputMode: InputMode,
    onInputMode: (InputMode) -> Unit,
    modifier: Modifier = Modifier,
    /** The pen status pill over the page. The new layout turns it off by default (Settings, Pen and input, Diagnostics). */
    showPenStatus: Boolean = true,
) {
    val vp = editor.viewport
    val density = LocalDensity.current.density
    val paper = LocalPaperColors.current
    val eraserColor = MaterialTheme.colorScheme.primary
    val paths = remember(editor) { StrokePaths() }
    val stamps = remember(editor) { StampCache(requestRedraw = { editor.requestRedraw() }) }
    DisposableEffect(stamps) { onDispose { stamps.close() } }
    // Pictures of pages with a lot of ink, reused while scrolling (docs/features/big-notebooks.md).
    // Changed pressure rendering must not mix already-painted pixels with the new stroke style.
    val pictures = remember(editor, prefs.curve, prefs.strength, app.anotelly.core.model.PaintOrder.highlighterBehind) {
        SettledPages<ImageBitmap>(release = { it.asSkiaBitmap().close() })
    }
    DisposableEffect(pictures) {
        val unregister = app.anotelly.core.ui.MemoryTrim.register(app.anotelly.core.ui.MemoryTrim.Layer.SettledPages) { pictures.trim(it) }
        onDispose { unregister(); pictures.drop() }
    }
    val elements = rememberElementPainter(editor)
    // Pages come into memory as they scroll into view, nearest first (a page far away is dropped again over the memory cap).
    app.anotelly.core.ui.PageLoading(editor)
    paths.curve = prefs.curve
    paths.strength = prefs.strength
    val ink = remember(editor) {
        CanvasInk(editor, prefs, density, pen.stats, post = { SwingUtilities.invokeLater(it) }, isOpen = isOpen, onStrokeStart = pen::strokeStarted, ownsPoint = pen::ownsPoint, stamps = stamps)
    }
    ink.prefs = prefs
    editor.penDown = { ink.isBusy }
    val bg = remember(editor,editor.pdfRevision) { backgrounds(editor) }
    DisposableEffect(bg) { onDispose { bg?.close() } }
    editor.pdfImage = bg?.let { b -> { i: Int -> b.image(i, vp.layout.maxWidth * vp.scale) } }
    editor.pdfThumbnail = bg?.let { b -> { i: Int, width: Float -> b.image(i, width) } }

    DisposableEffect(ink) {
        pen.target = ink::onEvent
        onDispose {
            pen.target = null
            ink.cancel()
            ink.release()
        }
    }

    // Redraw on the frame after any live-ink change, never more than once per frame. While the pen is in use every frame is awaited, so ink
    // is never a frame late; after a moment without any change the canvas sleeps, and the whole window with it, until the bell rings.
    var frame by remember { mutableLongStateOf(0L) }
    LaunchedEffect(ink) {
        val bell = kotlinx.coroutines.channels.Channel<Unit>(kotlinx.coroutines.channels.Channel.CONFLATED); ink.bell = { bell.trySend(Unit) }
        var seen = -1L
        while (true) {
            var last = 0L; var awake = true
            while (awake) withFrameNanos { t ->
                val v = ink.version.get()
                if (v != seen) { seen = v; last = t; frame++ } else if (last == 0L) last = t
                awake = t - last < AWAKE_NS || ink.isBusy
            }
            bell.receive()
        }
    }

    // A page picture in the making asks for its next frame here.
    val wake = app.anotelly.core.ui.rememberWake { frame++ }
    Box(
        modifier.clipToBounds().onGloballyPositioned {
            val b = it.boundsInWindow()
            ink.left = b.left
            ink.top = b.top
            ink.width = b.width
            ink.height = b.height
            CanvasProbe.left = b.left
            CanvasProbe.top = b.top
            vp.setViewSize(it.size.width.toFloat(), it.size.height.toFloat())
        },
    ) {
        Canvas(
            Modifier.fillMaxSize().pointerInput(ink) {
                var panning = false
                var toolDrag = false
                var last = Offset.Zero
                // Fling after a drag-pan, and double click to zoom (the mouse pans: right or middle button, or left when it does not draw).
                val tracker = VelocityTracker()
                var panDownMs = 0L
                var panDown = Offset.Zero
                var panMoved = false
                var panPrimary = false
                var lastClickMs = Long.MIN_VALUE / 2
                var lastClick = Offset.Zero
                awaitPointerEventScope {
                    while (true) {
                        val ev = awaitPointerEvent()
                        val c = ev.changes.firstOrNull() ?: continue
                        if (ev.type == PointerEventType.Scroll) {
                            val d = c.scrollDelta
                            val mods = ev.keyboardModifiers
                            when {
                                mods.isCtrlPressed -> vp.zoomBy(1.15f.pow(-d.y), c.position.x, c.position.y)
                                mods.isShiftPressed -> vp.pan(-d.y * SCROLL_STEP_DP * density, 0f)
                                else -> vp.pan(-d.x * SCROLL_STEP_DP * density, -d.y * SCROLL_STEP_DP * density)
                            }
                            c.consume()
                            continue
                        }
                        // Mouse events Windows makes from the pen are ignored (the pen hook has the pen's own
                        // samples). Decided by when the event happened, not when it is handled here.
                        if (!panning && pen.isFromPen(c.uptimeMillis)) continue
                        val buttons = ev.buttons
                        // Lasso and page tools: the left button drives the shared tool gestures.
                        if (toolDrag) {
                            when (ev.type) {
                                PointerEventType.Move -> editor.gestures.move(c.position.x, c.position.y)
                                PointerEventType.Release -> { editor.gestures.up(c.position.x, c.position.y); toolDrag = false }
                                else -> Unit
                            }
                            c.consume()
                            continue
                        }
                        if (ev.type == PointerEventType.Press && !ink.isBusy && !editor.tools.tool.isInk &&
                            buttons.isPrimaryPressed && !buttons.isSecondaryPressed && !buttons.isTertiaryPressed
                        ) {
                            toolDrag = true
                            // Keyboard modifiers: Shift adds to a selection (or keeps equal sides), Alt takes away.
                            val km = ev.keyboardModifiers
                            editor.gestures.equalSidesHeld = km.isShiftPressed
                            editor.gestures.modeOverride = when {
                                km.isShiftPressed -> app.anotelly.core.ui.LassoMode.Add
                                km.isAltPressed -> app.anotelly.core.ui.LassoMode.Subtract
                                else -> null
                            }
                            editor.gestures.noSnap = km.isAltPressed
                            editor.gestures.copyHeld = km.isCtrlPressed
                            editor.gestures.down(c.position.x, c.position.y)
                            c.consume()
                            continue
                        }
                        if (ev.type == PointerEventType.Press && !ink.isBusy) {
                            val primaryOnly = buttons.isPrimaryPressed && !buttons.isSecondaryPressed && !buttons.isTertiaryPressed
                            if (!primaryOnly || !mouseDraws()) {
                                vp.stopMotion()
                                panning = true
                                last = c.position
                                tracker.reset(); tracker.add(c.uptimeMillis, c.position.x, c.position.y)
                                panDownMs = c.uptimeMillis; panDown = c.position; panMoved = false; panPrimary = primaryOnly
                                c.consume()
                                continue
                            }
                        }
                        if (panning) {
                            if (ev.type == PointerEventType.Move) {
                                vp.pan(c.position.x - last.x, c.position.y - last.y)
                                last = c.position
                                tracker.add(c.uptimeMillis, c.position.x, c.position.y)
                                if ((c.position - panDown).getDistance() > 6f * density) panMoved = true
                            }
                            if (ev.type == PointerEventType.Release && !buttons.isPrimaryPressed && !buttons.isSecondaryPressed && !buttons.isTertiaryPressed) {
                                panning = false
                                val zs = editor.zoomSettings
                                if (panMoved) {
                                    if (zs.fling) tracker.velocity(c.uptimeMillis).let { (vx, vy) -> vp.startFling(vx, vy) }
                                } else if (panPrimary && c.uptimeMillis - panDownMs <= 300) {
                                    if (c.uptimeMillis - lastClickMs <= 350 && (c.position - lastClick).getDistance() <= 24f * density) {
                                        lastClickMs = Long.MIN_VALUE / 2
                                        vp.doubleTap(c.position.x, c.position.y, zs)
                                    } else { lastClickMs = c.uptimeMillis; lastClick = c.position }
                                }
                            }
                            c.consume()
                            continue
                        }
                        val phase = when {
                            ev.type == PointerEventType.Press -> PenPhase.Down
                            ev.type == PointerEventType.Release -> PenPhase.Up
                            ev.type == PointerEventType.Exit -> if (c.pressed) PenPhase.Move else PenPhase.Hover
                            c.pressed -> PenPhase.Move
                            else -> PenPhase.Hover
                        }
                        ink.onEvent(
                            PenEvent(
                                phase, PointerKind.Mouse, c.position.x + ink.left, c.position.y + ink.top, null,
                                raw = "event time ${c.uptimeMillis}, handled ${System.currentTimeMillis() - c.uptimeMillis} ms later",
                            ),
                        )
                        if (phase != PenPhase.Hover) c.consume()
                    }
                }
            },
        ) {
            @Suppress("UNUSED_EXPRESSION") editor.version // redraw on content changes
            @Suppress("UNUSED_EXPRESSION") frame // and on live-ink changes
            val drawStart = if (CanvasProbe.measuring) System.nanoTime() else 0L
            drawPages(editor, paper, paths, bg, elements, stamps, pictures, ink.isBusy)
            pictures.nextFrameIn()?.let(wake)
            ink.draw(this, paths)
            if (drawStart != 0L) CanvasProbe.drawn(drawStart)
            editor.eraserCursor?.let { (x, y) ->
                val r = editor.tools.eraserRadiusDp * density
                drawCircle(eraserColor.copy(alpha = 0.15f), r, Offset(x, y))
                drawCircle(eraserColor, r, Offset(x, y), style = Stroke(width = 1.5f * density))
            }
        }
        // Lasso and page tools (drawing only: the pen hook and the mouse handler above feed its gestures).
        androidx.compose.runtime.CompositionLocalProvider(app.anotelly.core.ui.LocalStampPainter provides remember(stamps) { WindowsStampPainter(stamps) }) {
            PageToolLayer(editor, handleInput = false, fingerDraws = mouseDraws, modifier = Modifier.fillMaxSize())
        }
        if (showDebug) DebugOverlay(pen.stats, Modifier.align(Alignment.BottomStart).padding(12.dp))
        if (showPenStatus) PenStatusBar(pen, editor, inputMode, onInputMode, Modifier.align(Alignment.BottomEnd).padding(8.dp))
    }
}

private const val SCROLL_STEP_DP = 48f

/** Where the notebook canvas sits in the window, in px (read by the self-test to map screen points). */
object CanvasProbe {
    @Volatile var left = 0f
    @Volatile var top = 0f

    /** Set by the self-test's timing step: each page redraw is then recorded. */
    @Volatile var measuring = false
    /** Start time (ns) and duration (ms) of each page redraw while [measuring]. UI thread only. */
    val draws = ArrayList<Pair<Long, Float>>()
    fun drawn(startNs: Long) { draws.add(startNs to (System.nanoTime() - startNs) / 1e6f) }
}

private const val MAX_PICTURE_SIDE = 4096f

/** How long the canvas goes on awaiting frames after the last change. */
private const val AWAKE_NS = 1_500_000_000L

/** The strokes of one page, in page units. Strokes outside [cull] (when given) are skipped without being touched. */
internal fun DrawScope.drawInk(
    hidden: (String) -> Boolean, strokes: List<app.anotelly.core.model.Stroke>, visible: app.anotelly.core.model.Rect,
    cull: app.anotelly.core.model.Rect?, s: Float, paths: StrokePaths, stamps: StampCache,
): Boolean {
    val near = app.anotelly.core.ui.InkCulling.near(cull)
    var complete = true
    for (stroke in strokes) {
        if (hidden(stroke.id)) continue
        if (!app.anotelly.core.ui.InkCulling.touches(stroke, near)) continue
        if (app.anotelly.core.model.BrushIds.isStamp(stroke.brush.brushId)) {
            drawIntoCanvas { c -> if (!stamps.draw(c.nativeCanvas, stroke, s, visible)) complete = false }
        } else {
            StrokePaths.drawStroke(this, paths.path(stroke), stroke.brush, paths.soft(stroke))
        }
    }
    return complete
}

/** Draws [ink] into a page picture made at [s] pixels a page unit. False when a textured stroke is not ready yet. */
internal fun DrawScope.paintPicture(image: ImageBitmap, ink: List<app.anotelly.core.model.Stroke>, whole: app.anotelly.core.model.Rect, s: Float, paths: StrokePaths, stamps: StampCache): Boolean {
    var complete = false
    CanvasDrawScope().draw(this, layoutDirection, Canvas(image), Size(image.width.toFloat(), image.height.toFloat())) {
        withTransform({ scale(s, s, Offset.Zero) }) { complete = drawInk({ false }, ink, whole, null, s, paths, stamps) }
    }
    return complete
}

/** The ink of one page with its corner at ([left], [top]): by its picture where there is one, else stroke by stroke. Makes a new picture when it is time. */
internal fun DrawScope.drawPageInk(
    pictures: SettledPages<ImageBitmap>, pageId: String, strokes: List<app.anotelly.core.model.Stroke>, left: Float, top: Float, pageW: Float, pageH: Float, s: Float,
    paths: StrokePaths, stamps: StampCache, busy: Boolean,
) {
    val w = pageW * s; val h = pageH * s; val whole = app.anotelly.core.model.Rect(0f, 0f, pageW, pageH)
    // The part of the page on screen, in page units (stamp strokes render only near it).
    val visible = app.anotelly.core.model.Rect(maxOf(0f, -left / s), maxOf(0f, -top / s), minOf(pageW, (size.width - left) / s), minOf(pageH, (size.height - top) / s))
    val plan = pictures.plan(pageId, strokes, s)
    if (plan == null) withTransform({ translate(left, top); scale(s, s, Offset.Zero) }) { drawInk({ false }, strokes, visible, visible, s, paths, stamps) }
    else {
        val x = left.roundToInt(); val y = top.roundToInt()
        drawSettled(plan, x.toFloat(), y.toFloat(), s, picture = {
            if (plan.ratio == 1f) drawImage(plan.picture, dstOffset = IntOffset(x, y))
            else drawImage(plan.picture, dstOffset = IntOffset(x, y), dstSize = IntSize((plan.picture.width * plan.ratio).roundToInt().coerceAtLeast(1), (plan.picture.height * plan.ratio).roundToInt().coerceAtLeast(1)), filterQuality = FilterQuality.Medium)
        }) { ink, part -> withTransform({ translate(x.toFloat(), y.toFloat()); scale(s, s, Offset.Zero) }) { drawInk({ false }, ink, visible, part ?: visible, s, paths, stamps) } }
    }
    pictures.build(
        pageId, strokes, s, plan, worth = SettledPages.worthIt(strokes.size, w * h, size.width * size.height) && w <= MAX_PICTURE_SIDE && h <= MAX_PICTURE_SIDE, busy = busy,
        make = {
            // All textured strokes must be ready first; the strokes in view are drawn until then.
            var ready = true; for (k in strokes) if (app.anotelly.core.model.BrushIds.isStamp(k.brush.brushId) && !stamps.prepareForPicture(k, s, whole)) ready = false
            if (ready) ImageBitmap(w.toInt().coerceAtLeast(1), h.toInt().coerceAtLeast(1)) else null
        },
        paint = { image, ink -> paintPicture(image, ink, whole, s, paths, stamps) },
        // Finished: from now on Skia may keep it on the graphics card. A bitmap that could still change is copied for every frame.
        finish = { it.asSkiaBitmap().setImmutable() },
    )
}

private fun DrawScope.drawPages(editor: EditorState, paper: PaperColors, paths: StrokePaths, bg: PageBackgrounds?, elements: ElementPainter, stamps: StampCache, pictures: SettledPages<ImageBitmap>, busy: Boolean) {
    val vp = editor.viewport
    stamps.beginFrame()
    pictures.beginFrame(vp.scale)
    val layout = vp.layout
    val s = vp.scale
    drawDesk(editor, paper)
    for (i in vp.rowsToDraw(size.height)) {
        val left = vp.pageOriginX(i)
        val top = vp.pageOriginY(i)
        val w = layout.widths[i] * s
        val h = layout.heights[i] * s
        if (top > size.height || top + h < 0f || left > size.width || left + w < 0f) continue
        val page = editor.pages.getOrNull(i) ?: continue
        drawSheet(paper.forPage(page), left, top, w, h)
        val pdfIndex = page.pdfPageIndex
        if (bg != null && pdfIndex != null) {
            bg.image(pdfIndex, w)?.let { img ->
                drawImage(
                    img,
                    dstOffset = IntOffset(left.toInt(), top.toInt()),
                    dstSize = IntSize(w.toInt().coerceAtLeast(1), h.toInt().coerceAtLeast(1)),
                    filterQuality = FilterQuality.Medium,
                )
            }
        }
        drawPageBackground(
            editor, elements, page, left, top, s, paper.forPage(page),
            visibleTop = maxOf(0f, top), visibleBottom = minOf(size.height, top + h),
        )
        drawPageElements(editor, elements, page.id, left, top, s, ElementLayer.Below)
        val all = editor.drawableStrokes(page.id)
        val strokes = if (editor.selectionPreview == null || all.isEmpty()) all else all.filter { !editor.isHidden(it.id) }
        if (all.isNotEmpty()) clipRect(left, top, left + w, top + h) { drawPageInk(pictures, page.id, strokes, left, top, layout.widths[i], layout.heights[i], s, paths, stamps, busy) }
        drawPageElements(editor, elements, page.id, left, top, s, ElementLayer.Above)
    }
    paths.trimIfLarge { editor.loadedStrokeIds() }
    stamps.endFrame()
    HeapWatch.frame()
}
