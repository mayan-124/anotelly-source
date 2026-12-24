package app.anotelly.android.ui

import android.annotation.SuppressLint
import android.graphics.Matrix
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import app.anotelly.core.ui.design.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.ink.authoring.InProgressStrokeId
import androidx.ink.authoring.InProgressStrokesFinishedListener
import androidx.ink.authoring.InProgressStrokesView
import androidx.ink.brush.Brush
import androidx.ink.brush.StockBrushes
import androidx.ink.rendering.android.canvas.CanvasStrokeRenderer
import androidx.ink.strokes.Stroke
import app.anotelly.android.ink.DebugStats
import app.anotelly.android.ink.InputSettings
import app.anotelly.android.ink.PenInputController
import kotlinx.coroutines.delay

private const val INK_COLOR = 0xFF1A1A1A.toInt()
private const val BRUSH_EPSILON = 0.1f

/**
 * Phase 1 pen spike: one full-screen canvas.
 * - Dry (finished) strokes are drawn by a Compose Canvas underneath.
 * - Wet (in-progress) strokes are drawn by Jetpack Ink's InProgressStrokesView on top,
 *   which uses front-buffered rendering for low latency.
 */
@Composable
fun PenSpikeScreen() {
    val finishedStrokes = remember { mutableStateListOf<Stroke>() }
    val renderer = remember { CanvasStrokeRenderer.create() }
    val identity = remember { Matrix() }
    val stats = remember { DebugStats() }
    val settings = remember { InputSettings() }

    var stylusOnly by remember { mutableStateOf(false) }
    var showDebug by remember { mutableStateOf(true) }
    SideEffect { settings.stylusOnly = stylusOnly }

    Box(Modifier.fillMaxSize().background(Color.White)) {
        Canvas(Modifier.fillMaxSize()) {
            drawIntoCanvas { canvas ->
                val native = canvas.nativeCanvas
                for (stroke in finishedStrokes) renderer.draw(native, stroke, identity)
            }
        }

        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { context ->
                val density = context.resources.displayMetrics.density
                // Created once: brush objects are immutable and reused for every stroke.
                val penBrush: Brush = Brush.createWithColorIntArgb(
                    family = StockBrushes.pressurePen(),
                    colorIntArgb = INK_COLOR,
                    size = 3f * density,
                    epsilon = BRUSH_EPSILON,
                )
                val fingerBrush: Brush = Brush.createWithColorIntArgb(
                    family = StockBrushes.marker(),
                    colorIntArgb = INK_COLOR,
                    size = 3f * density,
                    epsilon = BRUSH_EPSILON,
                )
                InProgressStrokesView(context).also { inkView ->
                    val controller = PenInputController(
                        inkView = inkView,
                        settings = settings,
                        stats = stats,
                        penBrush = { penBrush },
                        fingerBrush = { fingerBrush },
                    )
                    @SuppressLint("ClickableViewAccessibility") // drawing surface, not a button
                    inkView.setOnTouchListener(controller)
                    inkView.setOnHoverListener(controller)
                    inkView.addFinishedStrokesListener(
                        object : InProgressStrokesFinishedListener {
                            override fun onStrokesFinished(strokes: Map<InProgressStrokeId, Stroke>) {
                                // Hand over to the dry layer and remove from the wet layer in the
                                // same frame, so the stroke never flickers.
                                finishedStrokes.addAll(strokes.values)
                                inkView.removeFinishedStrokes(strokes.keys)
                            }
                        },
                    )
                    inkView.eagerInit()
                }
            },
        )

        Row(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(8.dp)
                .background(Color(0xEEF4F4F4), RoundedCornerShape(12.dp))
                .padding(horizontal = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            FilterChip(
                selected = stylusOnly,
                onClick = { stylusOnly = !stylusOnly },
                label = { Text("Stylus only") },
            )
            FilterChip(
                selected = showDebug,
                onClick = { showDebug = !showDebug },
                label = { Text("Debug") },
            )
            TextButton(onClick = { finishedStrokes.clear() }) { Text("Clear") }
        }

        if (showDebug) {
            DebugOverlay(
                stats = stats,
                strokeCount = { finishedStrokes.size },
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .windowInsetsPadding(WindowInsets.safeDrawing)
                    .padding(8.dp),
            )
        }
    }
}

/** Polls [DebugStats] ten times a second so input handling never waits on recomposition. */
@Composable
private fun DebugOverlay(stats: DebugStats, strokeCount: () -> Int, modifier: Modifier) {
    var snap by remember { mutableStateOf(stats.snapshot()) }
    LaunchedEffect(stats) {
        while (true) {
            snap = stats.snapshot()
            delay(100)
        }
    }
    Column(
        modifier
            .background(Color(0xCC000000), RoundedCornerShape(8.dp))
            .padding(8.dp),
    ) {
        val lines = listOf(
            "tool       ${snap.tool}${if (snap.hovering) "  (hover)" else ""}",
            "pressure   %.3f".format(snap.pressure),
            "tilt       %.1f°".format(snap.tiltDeg),
            "orient.    %.1f°".format(snap.orientationDeg),
            "events/s   %.0f".format(snap.eventsPerSec),
            "samples/s  %.0f".format(snap.samplesPerSec),
            "live       ${snap.activeStrokes}   dry ${strokeCount()}",
            "finger rejected ${snap.fingerRejected}  palm-cancelled ${snap.fingerCancelled}",
        )
        for (line in lines) {
            Text(line, color = Color.White, fontFamily = FontFamily.Monospace, fontSize = 12.sp)
        }
    }
}
