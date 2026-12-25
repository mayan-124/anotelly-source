package app.anotelly.android.ui

import app.anotelly.core.model.HighlighterTip

import android.annotation.SuppressLint
import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.padding
import app.anotelly.core.ui.design.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.layer.CompositingStrategy
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import app.anotelly.android.ink.DryStrokes
import app.anotelly.android.ink.EngineInput
import app.anotelly.android.ink.FrameStats
import app.anotelly.android.ink.LiveEngineLayer
import app.anotelly.android.ink.LivePage
import app.anotelly.android.ink.isEngineBrush
import app.anotelly.core.ink.BrushQuality
import app.anotelly.core.ink.stamp.StampSeed
import app.anotelly.core.model.StampSpec
import app.anotelly.core.model.newId
import kotlinx.coroutines.delay
import app.anotelly.core.model.Rect as ModelRect
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.viewinterop.AndroidView
import androidx.ink.authoring.InProgressStrokeId
import androidx.ink.authoring.InProgressStrokesFinishedListener
import androidx.ink.authoring.InProgressStrokesView
import androidx.ink.brush.Brush
import androidx.ink.rendering.android.canvas.CanvasStrokeRenderer
import app.anotelly.android.ink.CanvasTouchRouter
import app.anotelly.android.ink.DebugStats
import app.anotelly.android.ink.InkConversion
import app.anotelly.android.ink.InkStrokeCache
import app.anotelly.android.ink.InputLog
import app.anotelly.android.ink.InputSettings
import app.anotelly.android.ink.PenInputController
import app.anotelly.android.pdf.PdfBackgrounds
import app.anotelly.android.pdf.PdfFiles
import app.anotelly.core.model.BrushIds
import app.anotelly.core.model.BrushSpec
import app.anotelly.core.ui.EditorState
import app.anotelly.core.ui.drawSettled
import app.anotelly.core.ui.PageToolLayer
import app.anotelly.core.ui.ElementLayer
import app.anotelly.core.ui.ElementPainter
import app.anotelly.core.ui.drawPageElements
import app.anotelly.core.ui.drawPageBackground
import app.anotelly.core.ui.rememberElementPainter
import app.anotelly.core.ui.fingerTaps
import app.anotelly.core.ui.isHidden
import app.anotelly.core.ui.LocalPaperColors
import app.anotelly.core.ui.PaperColors
import app.anotelly.core.ui.drawDesk
import app.anotelly.core.ui.drawSheet
import app.anotelly.core.ui.Tool
import app.anotelly.core.ui.drawTemplate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.IdentityHashMap
import androidx.ink.strokes.Stroke as InkStroke

/** Live-ink tolerance in screen px (same as the phase 1 spike). */
private const val WET_EPSILON = 0.1f

/**
 * The page canvas for an open notebook.
 * - Dry layer: a Compose Canvas draws paper, templates and finished strokes. Ink pens and
 *   textured brushes come from the shared core-ink engine ([DryStrokes]); the other tools are
 *   Jetpack Ink meshes in page units.
 * - Wet layer: Jetpack Ink's InProgressStrokesView driven by the phase 1 PenInputController
 *   (unchanged), in screen coordinates. Finished strokes are converted to page units and
 *   handed to the editor, which logs and autosaves them.
 * - On tablets with Android 10+, ink pens and textured brushes are drawn live by [LiveEngineLayer]
 *   (not on phones, docs/features/live-drawing.md). Jetpack Ink still records those strokes, with an invisible brush. Where the layer is not available,
 *   Jetpack Ink draws them.
 */
@Composable
fun NotebookCanvas(
    editor: EditorState,
    inputSettings: InputSettings,
    modifier: Modifier = Modifier,
    fingerDraws: () -> Boolean = { true },
    quality: BrushQuality = BrushQuality.Default,
    showFrameTime: Boolean = false,
    liveDrawing: app.anotelly.core.ink.LiveDrawing = app.anotelly.core.ink.LiveDrawing.Auto,
) {
    val vp = editor.viewport
    val cache = remember(editor) { InkStrokeCache() }
    val renderer = remember { CanvasStrokeRenderer.create(app.anotelly.android.ink.PencilGrain) }
    val matrix = remember { Matrix() }
    val paper = LocalPaperColors.current
    val brushes = remember(editor) { LiveBrushes() }
    val dry = remember(editor, quality) { DryStrokes(quality) { editor.requestRedraw() } }
    DisposableEffect(dry) { onDispose { dry.close() } }
    // Hardware-layer pictures of pages with a lot of ink, reused while scrolling (docs/features/big-notebooks.md).
    val graphics = androidx.compose.ui.platform.LocalGraphicsContext.current
    val pictures = remember(editor, graphics, app.anotelly.core.model.PaintOrder.highlighterBehind) { app.anotelly.core.ui.SettledPages<GraphicsLayer>(release = { graphics.releaseGraphicsLayer(it) }) }
    DisposableEffect(pictures) {
        val unregister = app.anotelly.core.ui.MemoryTrim.register(app.anotelly.core.ui.MemoryTrim.Layer.SettledPages) { pictures.trim(it) }
        onDispose { unregister(); pictures.drop() }
    }
    val currentQuality = rememberUpdatedState(quality)
    val context = LocalContext.current
    val smallestWidth = androidx.compose.ui.platform.LocalConfiguration.current.smallestScreenWidthDp
    // Decided once per notebook: the views below are built once, so a fold or rotation must not swap them.
    val engineLayer = remember(editor, liveDrawing) { liveDrawing.usesEngineLayer(smallestWidth) }
    val live = remember(editor, engineLayer) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && engineLayer) LiveEngineLayer(context) else null
    }
    // Without the engine layer (phones) a finger or pen on the ink view counts as writing, so words are not swapped under it.
    val touching = remember(editor) { booleanArrayOf(false) }
    editor.penDown = { touching[0] || Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && live?.isDrawing == true }
    val perfUndo = remember { arrayOfNulls<() -> Unit>(1) }
    val elements = rememberElementPainter(editor)
    val density = LocalDensity.current.density
    val eraserColor = MaterialTheme.colorScheme.primary
    val pdf = remember(editor, editor.pdfRevision) {
        editor.state.meta.pdf?.let {
            val file = PdfFiles.fileFor(context, editor.notebookId)
            if (!file.exists()) null
            else runCatching { PdfBackgrounds(file) { editor.requestRedraw() } }.getOrNull()
        }
    }
    DisposableEffect(pdf) { onDispose { pdf?.close() } }
    editor.pdfText = remember(editor, editor.pdfRevision) {
        editor.state.meta.pdf?.let {
            val file = PdfFiles.fileFor(context, editor.notebookId)
            if (file.exists()) app.anotelly.android.pdf.AndroidPdfReader.source(context, file) else null
        }
    }
    editor.pdfImage = pdf?.let { p -> { i: Int -> p.bitmap(i, vp.layout.maxWidth * vp.scale)?.asImageBitmap() } }
    editor.pdfThumbnail = pdf?.let { p -> { i: Int, w: Float -> p.thumbnail(i, w)?.asImageBitmap() } }

    // Pages come into memory as they scroll into view, nearest first (a page far away is dropped again over the memory cap).
    app.anotelly.core.ui.PageLoading(editor)
    // Build Ink meshes in the background for the pages that are in memory, so the first frames are fast.
    LaunchedEffect(editor) {
        val all = editor.pages.filter { editor.state.isLoaded(it.id) }.flatMap { editor.strokes(it.id) }.filterNot { isEngineBrush(it.brush.brushId) }
        withContext(Dispatchers.Default) { cache.warm(all) }
        editor.requestRedraw()
    }

    // A page picture in the making asks for its next frame here.
    val turn = remember { androidx.compose.runtime.mutableLongStateOf(0L) }
    val wake = app.anotelly.core.ui.rememberWake { turn.longValue++ }
    // Two-finger tap undoes, three-finger tap redoes; it only watches, so touch handling below is unchanged.
    Box(
        modifier.clipToBounds()
            .onSizeChanged { vp.setViewSize(it.width.toFloat(), it.height.toFloat()) }
            .fingerTaps(editor, slopPx = 10f * density),
    ) {
        Canvas(Modifier.fillMaxSize()) {
            @Suppress("UNUSED_EXPRESSION") editor.version // redraw on content changes
            @Suppress("UNUSED_EXPRESSION") turn.longValue
            val t0 = System.nanoTime()
            drawPages(editor, paper, cache, renderer, matrix, pdf, elements, dry, graphics, pictures)
            pictures.nextFrameIn()?.let(wake)
            FrameStats.pageDraw.add((System.nanoTime() - t0) / 1e6f)
            editor.eraserCursor?.let { (x, y) ->
                val r = editor.tools.eraserRadiusDp * density
                drawCircle(eraserColor.copy(alpha = 0.15f), r, Offset(x, y))
                drawCircle(eraserColor, r, Offset(x, y), style = Stroke(width = 1.5f * density))
            }
        }

        if (live != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            AndroidView(modifier = Modifier.fillMaxSize(), factory = { live.view }, onRelease = { live.release() })
        }

        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { context ->
                InProgressStrokesView(context).also { inkView ->
                    inkView.textureBitmapStore = app.anotelly.android.ink.PencilGrain
                    val controller = PenInputController(
                        inkView = inkView,
                        settings = inputSettings,
                        stats = DebugStats(),
                        penBrush = { brushes.forPen(editor) },
                        fingerBrush = { brushes.forFinger(editor) },
                    )
                    // Whether the touch being handled is the last finger leaving the screen (see PalmPan).
                    var lifting = false
                    val router = CanvasTouchRouter(controller, canvasCallbacks(editor, density, fingerDraws) { lifting })
                    @SuppressLint("ClickableViewAccessibility") // drawing surface, not a button
                    if (live != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        val engine = EngineInput(
                            view = inkView,
                            router = router,
                            hover = router,
                            layer = live,
                            page = { x, y -> livePage(editor, x, y) },
                            quality = { currentQuality.value },
                            prediction = { editor.tools.config(it.brushId).prediction },
                        )
                        brushes.engineReady = { live.isReady }
                        brushes.onEngineStroke = engine::request
                        inkView.setOnTouchListener { v, e -> lifting = e.actionMasked == android.view.MotionEvent.ACTION_UP; touching[0] = stillDown(e); engine.onTouch(v, e) }
                        inkView.setOnHoverListener(engine)
                    } else {
                        inkView.setOnTouchListener { v, e -> lifting = e.actionMasked == android.view.MotionEvent.ACTION_UP; touching[0] = stillDown(e); router.onTouch(v, e) }
                        inkView.setOnHoverListener(router)
                    }
                    inkView.addFinishedStrokesListener(
                        object : InProgressStrokesFinishedListener {
                            override fun onStrokesFinished(strokes: Map<InProgressStrokeId, InkStroke>) {
                                val origin = IntArray(2).also { inkView.getLocationInWindow(it) }
                                var engine = 0
                                for (ink in strokes.values) {
                                    // Strokes the engine layer drew have an invisible Ink brush.
                                    if (ink.brush.colorIntArgb ushr 24 == 0) engine++
                                    commitStroke(editor, cache, brushes, ink, origin)
                                }
                                inkView.removeFinishedStrokes(strokes.keys)
                                if (engine > 0 && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) live?.committed(engine)
                            }
                        },
                    )
                    perfUndo[0] = app.anotelly.android.ink.PerfStress.install(context, inkView, editor.scope)
                    inkView.eagerInit()
                }
            },
        )
        // Lasso and page tools: drawn over the ink, and takes input while such a tool is selected.
        PageToolLayer(editor, handleInput = true, fingerDraws = fingerDraws, modifier = Modifier.fillMaxSize())
        if (showFrameTime) FrameTimeOverlay(editor, quality, live, Modifier.align(Alignment.TopStart))
    }

    DisposableEffect(editor) {
        onDispose { brushes.clear(); perfUndo[0]?.invoke() }
    }
}

/** The frame-time panel (Settings, Brush quality). Refreshes twice a second; also logs to logcat (tag AnotellyPerf) every 2 s. */
@Composable
private fun FrameTimeOverlay(editor: EditorState, quality: BrushQuality, live: LiveEngineLayer?, modifier: Modifier) {
    val frontBuffered = live != null
    // UI-thread stalls: the gap between frames. A long gap is a frame the UI thread was busy for.
    LaunchedEffect(Unit) {
        var last = 0L
        while (true) {
            val now = androidx.compose.runtime.withFrameNanos { it }
            if (last != 0L) FrameStats.uiGap.add((now - last) / 1e6f)
            last = now
        }
    }
    val text by produceState("", quality) {
        var ticks = 0
        while (true) {
            val rt = Runtime.getRuntime()
            val heapMb = (rt.totalMemory() - rt.freeMemory()) / 1_048_576
            val nativeMb = android.os.Debug.getNativeHeapAllocatedSize() / 1_048_576
            val strokes = editor.state.strokeCount
            val pending = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) live?.uncommitted ?: 0 else 0
            value = "Frame time, ms: average / 95 % / worst\n" +
                "Quality ${quality.label} · " + (if (frontBuffered) "front buffer" else "Jetpack Ink") + "\n" +
                "Live stroke  ${FrameStats.liveRaster.summary()}\n" +
                "To screen    ${FrameStats.frontDraw.summary()}\n" +
                "Between      ${FrameStats.interval.summary()}\n" +
                "Page redraw  ${FrameStats.pageDraw.summary()}\n" +
                "UI frame gap ${FrameStats.uiGap.summary()}\n" +
                "Input wait   ${FrameStats.inputDelay.summary()}\n" +
                "Brush render ${FrameStats.dryRender.summary()}\n" +
                "Strokes $strokes · on live layer $pending · heap $heapMb MB · native $nativeMb MB"
            if (++ticks % 4 == 0) android.util.Log.i("AnotellyPerf", value.replace('\n', '|'))
            delay(500)
        }
    }
    Text(
        text,
        fontFamily = FontFamily.Monospace,
        style = MaterialTheme.typography.labelSmall,
        color = Color.White,
        modifier = modifier.padding(8.dp).background(Color(0xC0000000)).padding(6.dp),
    )
}

/** The page under a stroke starting at view point ([x], [y]). */
private fun livePage(editor: EditorState, x: Float, y: Float): LivePage? {
    val vp = editor.viewport
    val layout = vp.layout
    if (layout.size == 0) return null
    val i = vp.pageAtScreenY(y)
    return LivePage(vp.pageOriginX(i), vp.pageOriginY(i), vp.scale, layout.widths[i], layout.heights[i])
}

/** Eraser and pan/zoom gestures from the router, converted to page units. */
private fun canvasCallbacks(editor: EditorState, density: Float, fingerDraws: () -> Boolean, lifted: () -> Boolean) =
    object : CanvasTouchRouter.Callbacks {
        override fun eraserToolSelected() = editor.tools.tool == Tool.Eraser
        override fun toolName() = editor.tools.tool.name +
            if (editor.tools.tool == Tool.Pen) "/" + editor.tools.penBrushId else ""
        override fun fingerDraws() = fingerDraws()
        override fun eraseBegin() = editor.beginErase()
        override fun eraseEnd() = editor.endErase()

        override fun eraseMove(x0: Float, y0: Float, x1: Float, y1: Float) {
            val vp = editor.viewport
            val layout = vp.layout
            editor.eraserCursor = x1 to y1
            if (layout.size == 0) return
            // Hit-testing runs in page space, the same space strokes are stored in.
            val i = vp.pageAtScreenY(y0)
            val radius = editor.tools.eraserRadiusDp * density / vp.scale
            editor.eraseAlong(
                layout.ids[i],
                vp.screenToPageX(i, x0), vp.screenToPageY(i, y0),
                vp.screenToPageX(i, x1), vp.screenToPageY(i, y1),
                radius,
            )
        }

        private val palm = app.anotelly.core.ui.PalmPan(editor.viewport, 10f * density)

        override fun panZoomBegin() = palm.begin()

        override fun panZoom(dx: Float, dy: Float, scale: Float, fx: Float, fy: Float) {
            val vp = editor.viewport
            vp.pan(dx, dy)
            if (scale != 1f) vp.zoomBy(scale, fx, fy)
        }

        /** Cut short by the stylus arriving it was a resting palm: the view goes back. A quick flick stays. */
        override fun panZoomEnd(cancelled: Boolean) = palm.end(cancelled, lifted())
    }

/** Hands a finished live stroke to the editor, in page units of the page it started on. */
private fun commitStroke(editor: EditorState, cache: InkStrokeCache, brushes: LiveBrushes, ink: InkStroke, origin: IntArray) {
    val vp = editor.viewport
    val layout = vp.layout
    if (layout.size == 0 || ink.inputs.size == 0) return
    val first = ink.inputs.get(0)
    // Live strokes are in screen px; stored strokes are in page units (inverse of zoom/pan).
    val pageIndex = vp.pageAtScreenY(first.y)
    val scale = vp.scale
    val spec = brushes.specFor(ink.brush) ?: brushes.lastSpec
        ?: BrushSpec(BrushIds.PEN, ink.brush.colorIntArgb, ink.brush.size / scale)
    val stroke = InkConversion.fromInk(
        ink, spec,
        toPageX = { vp.screenToPageX(pageIndex, it) },
        toPageY = { vp.screenToPageY(pageIndex, it) },
    ).let { s ->
        // Normally the seed was set when the stroke started; Jetpack Ink's own strokes get one here.
        val stamp = s.brush.stamp
        if (BrushIds.isStamp(s.brush.brushId) && (stamp == null || stamp.seed == 0L)) {
            val spec = stamp ?: StampSpec(s.brush.brushId)
            s.copy(brush = s.brush.copy(stamp = spec.copy(seed = StampSeed.fromId(s.id))))
        } else s
    }.let { s ->
        val duration = s.points.timeMs(s.points.size - 1)
        s.copy(startMs = app.anotelly.android.PenDownTimes.startOf(first.x + origin[0], first.y + origin[1], duration))
    }
    InputLog.commit(first.x, first.y, pageIndex, stroke, scale)
    if (!isEngineBrush(stroke.brush.brushId)) cache.get(stroke) // build the dry mesh now so the stroke shows in the next frame
    editor.addStroke(layout.ids[pageIndex], stroke)
}

/** The strokes of one page, drawn with the page's corner at ([left], [top]). Strokes outside [cull] (when given) are skipped without being touched. */
private fun DrawScope.drawInk(
    editor: EditorState, strokes: List<app.anotelly.core.model.Stroke>, visible: ModelRect, cull: ModelRect?,
    left: Float, top: Float, s: Float, cache: InkStrokeCache, renderer: CanvasStrokeRenderer, matrix: Matrix, dry: DryStrokes,
) {
    val near = app.anotelly.core.ui.InkCulling.near(cull)
    drawIntoCanvas { canvas ->
        // Page -> screen: screen = page * scale + page origin (see Viewport.pageToScreen*).
        matrix.setScale(s, s)
        matrix.postTranslate(left, top)
        val native = canvas.nativeCanvas
        // CanvasStrokeRenderer does NOT apply its matrix argument to the canvas; it only
        // uses it for level of detail. The canvas itself must carry the transform.
        val save = native.save()
        native.concat(matrix)
        for (stroke in strokes) {
            if (editor.isHidden(stroke.id)) continue
            if (!app.anotelly.core.ui.InkCulling.touches(stroke, near)) continue
            if (isEngineBrush(stroke.brush.brushId) || stroke.brush.highlighterTip != HighlighterTip.Round)
                dry.draw(native, stroke, s, visible)
            else cache.get(stroke)?.let { renderer.draw(native, it, matrix) }
        }
        native.restoreToCount(save)
    }
}

private fun DrawScope.drawPages(
    editor: EditorState,
    paper: PaperColors,
    cache: InkStrokeCache,
    renderer: CanvasStrokeRenderer,
    matrix: Matrix,
    pdf: PdfBackgrounds?,
    elements: ElementPainter,
    dry: DryStrokes,
    graphics: androidx.compose.ui.graphics.GraphicsContext,
    pictures: app.anotelly.core.ui.SettledPages<GraphicsLayer>,
) {
    val vp = editor.viewport
    val layout = vp.layout
    val s = vp.scale
    drawDesk(editor, paper)
    dry.beginFrame()
    pictures.beginFrame(s)
    for (i in vp.rowsToDraw(size.height)) {
        val left = vp.pageOriginX(i)
        val top = vp.pageOriginY(i)
        val w = layout.widths[i] * s
        val h = layout.heights[i] * s
        if (top > size.height || top + h < 0f || left > size.width || left + w < 0f) continue
        val page = editor.pages.getOrNull(i) ?: continue
        drawSheet(paper.forPage(page), left, top, w, h)
        val pdfIndex = page.pdfPageIndex
        if (pdf != null && pdfIndex != null) {
            val bmp = pdf.bitmap(pdfIndex, w)
            if (bmp != null) drawIntoCanvas { c ->
                c.nativeCanvas.drawBitmap(bmp, null, RectF(left, top, left + w, top + h), pdfPaint)
            }
        }
        drawPageBackground(
            editor, elements, page, left, top, s, paper.forPage(page),
            visibleTop = maxOf(0f, top), visibleBottom = minOf(size.height, top + h),
        )
        drawPageElements(editor, elements, page.id, left, top, s, ElementLayer.Below)
        val all = editor.drawableStrokes(page.id)
        val strokes = if (editor.selectionPreview == null || all.isEmpty()) all else all.filter { !editor.isHidden(it.id) }
        if (all.isNotEmpty()) clipRect(left, top, left + w, top + h) {
            // The part of the page on screen, in page units; strokes outside it are not touched.
            val visible = ModelRect((0f - left) / s, (0f - top) / s, (size.width - left) / s, (size.height - top) / s)
            val plan = pictures.plan(page.id, strokes, s)
            if (plan == null) drawInk(editor, strokes, visible, visible, left, top, s, cache, renderer, matrix, dry)
            else drawSettled(plan, left, top, s, picture = {
                withTransform({ translate(left, top); if (plan.ratio != 1f) scale(plan.ratio, plan.ratio, androidx.compose.ui.geometry.Offset.Zero) }) { drawLayer(plan.picture) }
            }) { ink, part -> drawInk(editor, ink, visible, part ?: visible, left, top, s, cache, renderer, matrix, dry) }
            // A page with a lot of ink gets one picture (a hardware layer) once the zoom has held still; it is recorded in one go.
            pictures.build(
                page.id, strokes, s, plan, worth = app.anotelly.core.ui.SettledPages.worthIt(strokes.size, w * h, size.width * size.height) && w <= 4096f && h <= 4096f, busy = editor.penDown(), chunk = Int.MAX_VALUE,
                make = { graphics.createGraphicsLayer().apply { compositingStrategy = CompositingStrategy.Offscreen } },
                paint = { layer, ink ->
                    dry.complete = true
                    layer.record(size = IntSize(w.toInt().coerceAtLeast(1), h.toInt().coerceAtLeast(1))) { drawInk(editor, ink, ModelRect(0f, 0f, layout.widths[i], layout.heights[i]), null, 0f, 0f, s, cache, renderer, matrix, dry) }
                    dry.complete
                },
            )
        }
        drawPageElements(editor, elements, page.id, left, top, s, ElementLayer.Above)
    }
    dry.endFrame()
}

/** A pointer is still on the glass after [e]. */
private fun stillDown(e: android.view.MotionEvent) =
    e.actionMasked != android.view.MotionEvent.ACTION_UP && e.actionMasked != android.view.MotionEvent.ACTION_CANCEL

private val pdfPaint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)

/**
 * Ink brushes for the live layer, sized for the current zoom. Remembers which model brush each
 * Ink brush stands for, so a finished stroke keeps the exact model width and colour.
 */
private class LiveBrushes {
    private val specs = IdentityHashMap<Brush, BrushSpec>()
    private var lastKey: Pair<BrushSpec, Float>? = null
    private var lastBrush: Brush? = null

    /** The engine layer can draw a new stroke now. */
    var engineReady: () -> Boolean = { false }
    /** Told when a stroke the engine layer should draw is starting. */
    var onEngineStroke: (BrushSpec) -> Unit = {}

    fun forPen(editor: EditorState): Brush = pick(editor.tools.brush(), editor.viewport.scale)

    /**
     * Fingers have no real pressure: pen-type brushes draw as a constant-width marker. Textured
     * brushes stay themselves (at full pressure), as with the mouse on Windows.
     */
    fun forFinger(editor: EditorState): Brush {
        val spec = editor.tools.brush()
        val keep = spec.brushId == BrushIds.HIGHLIGHTER || BrushIds.isStamp(spec.brushId)
        return pick(if (keep) spec else spec.copy(brushId = BrushIds.MARKER), editor.viewport.scale)
    }

    private fun pick(spec: BrushSpec, scale: Float): Brush {
        if (!isEngineBrush(spec.brushId) || !engineReady()) {
            if (app.anotelly.android.ink.PerfStress.verbose) android.util.Log.i("AnotellyPerf", "pen via Jetpack Ink: brush=${spec.brushId} engineBrush=${isEngineBrush(spec.brushId)} ready=${engineReady()}")
            return make(spec, scale)
        }
        // The seed is chosen now, so the live dabs are the stored ones.
        val seeded = if (BrushIds.isStamp(spec.brushId)) {
            val st = spec.stamp ?: StampSpec(spec.brushId)
            spec.copy(stamp = st.copy(seed = StampSeed.fromId(newId())))
        } else spec
        // Jetpack Ink records the stroke but draws nothing: a new fully transparent brush each time.
        val brush = InkConversion.brush(seeded.copy(colorArgb = seeded.colorArgb and 0xFFFFFF), scale, WET_EPSILON)
        if (specs.size > 64) specs.clear()
        specs[brush] = seeded
        lastKey = seeded to scale
        lastBrush = null
        onEngineStroke(seeded)
        return brush
    }

    private fun make(spec: BrushSpec, scale: Float): Brush {
        val key = spec to scale
        lastBrush?.let { if (key == lastKey) return it }
        val brush = InkConversion.brush(spec, scale, WET_EPSILON)
        if (specs.size > 64) specs.clear()
        specs[brush] = spec
        lastKey = key
        lastBrush = brush
        return brush
    }

    fun specFor(brush: Brush): BrushSpec? = specs[brush]

    val lastSpec: BrushSpec? get() = lastKey?.first

    fun clear() { specs.clear(); lastBrush = null; lastKey = null }
}
