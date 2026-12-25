package app.anotelly.core.ui

import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import app.anotelly.core.ui.design.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import app.anotelly.core.ink.BrushCatalog
import app.anotelly.core.ink.PressureCurve
import app.anotelly.core.ink.PressureStrength
import app.anotelly.core.ink.pressureCurve
import app.anotelly.core.ink.widthAt
import kotlin.math.abs
import kotlin.math.roundToInt

/** Device pressure curve and sensitivity, the same on Android and Windows. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PressureSettings(position: Float, strength: Float, onPosition: (Float) -> Unit, onStrength: (Float) -> Unit) {
    val curve = pressureCurve(position)
    Column {
        Label("Pen pressure")
        Slider(position, onPosition, modifier = Modifier.width(260.dp))
        // Wraps on a phone, where the button would otherwise be squeezed to a letter a line.
        FlowRow(verticalArrangement = Arrangement.Center, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            CurveGraph(curve.exponent, Modifier.size(64.dp))
            WidthRamp(curve, strength, Modifier.size(width = 140.dp, height = 48.dp))
            val two = (curve.exponent * 100f).roundToInt() / 100f
            Text(
                when {
                    curve.exponent < 0.95f -> "Soft ($two)"
                    curve.exponent > 1.05f -> "Firm ($two)"
                    else -> "Linear"
                },
                style = MaterialTheme.typography.bodyMedium,
            )
            TextButton(onClick = { onPosition(0.5f) }, enabled = abs(position - 0.5f) > 0.005f) { Text("Reset") }
        }
        Explain("Soft: press lightly. Firm: press harder. Changes old strokes too.")

        Label("Sensitivity")
        Slider(strength, onStrength, valueRange = 0f..PressureStrength.MAX, modifier = Modifier.width(260.dp))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            val isDefault = abs(strength - PressureStrength.DEFAULT) < 0.01f
            Text("${(strength * 100).roundToInt()} %" + if (isDefault) " (default)" else "", style = MaterialTheme.typography.bodyMedium)
            TextButton(onClick = { onStrength(PressureStrength.DEFAULT) }, enabled = !isDefault) { Text("Reset") }
        }
        Explain(
            "How much pressure changes width. Not for markers or textured brushes.",
        )
    }
}

/** A line from no pressure (left) to full pressure (right) with the current settings. */
@Composable
private fun WidthRamp(curve: PressureCurve, strength: Float, modifier: Modifier) {
    Canvas(modifier.background(Color.White)) {
        val pen = BrushCatalog.pen
        val maxHalf = size.height * 0.4f
        val left = size.height * 0.1f
        val right = size.width - left
        val mid = size.height / 2f
        val steps = 32
        val xs = FloatArray(steps + 1) { left + (right - left) * it / steps }
        val hs = FloatArray(steps + 1) { pen.widthAt(1f, it / steps.toFloat(), curve, strength) * maxHalf }
        val path = Path()
        path.moveTo(xs[0], mid - hs[0])
        for (i in 1..steps) path.lineTo(xs[i], mid - hs[i])
        for (i in steps downTo 0) path.lineTo(xs[i], mid + hs[i])
        path.close()
        drawPath(path, Color(0xFF1A1A1A))
    }
}

/** What was drawn in the pressure test area. Nothing here is saved. */
@Stable
class PressureTestState {
    class Point(val x: Float, val y: Float, val pressure: Float)

    private val lines = ArrayList<ArrayList<Point>>()
    var version by mutableIntStateOf(0)
        private set
    /** Raw pen pressure of the latest sample, or null for a pointer without pressure. */
    var latest by mutableStateOf<Float?>(null)
        private set
    var peak by mutableStateOf(0f)
        private set

    val strokes: List<List<Point>> get() = lines

    /** A sample in the area's pixels; [raw] is null for a mouse or finger. */
    fun add(x: Float, y: Float, raw: Float?, first: Boolean) {
        if (first || lines.isEmpty()) lines += ArrayList<Point>()
        if (lines.size > 40) lines.removeAt(0)
        if (lines.last().size < 4000) lines.last() += Point(x, y, raw?.coerceIn(0f, 1f) ?: 0.5f)
        latest = raw?.coerceIn(0f, 1f)
        peak = maxOf(peak, latest ?: 0f)
        version++
    }

    fun clear() {
        lines.clear()
        latest = null
        peak = 0f
        version++
    }
}

/**
 * A scratch area to feel the pressure settings. Pointer events draw in it; [ignorePointer] lets a
 * platform drop the mouse events it makes from its pen and feed [state] from the pen itself.
 */
@Composable
fun PressureTestArea(
    curve: PressureCurve,
    strength: Float,
    state: PressureTestState = remember { PressureTestState() },
    modifier: Modifier = Modifier,
    ignorePointer: (uptimeMillis: Long) -> Boolean = { false },
) {
    val ignore by rememberUpdatedState(ignorePointer)
    Column {
        Label("Try it")
        Canvas(
            modifier.fillMaxWidth().height(160.dp).background(Color.White).border(1.dp, MaterialTheme.colorScheme.outlineVariant)
                .clipToBounds().pointerInput(state) {
                    awaitEachGesture {
                        var change = awaitFirstDown()
                        var first = true
                        while (change.pressed) {
                            if (!ignore(change.uptimeMillis)) {
                                val pen = change.type == PointerType.Stylus || change.type == PointerType.Eraser
                                state.add(change.position.x, change.position.y, if (pen) change.pressure else null, first)
                                first = false
                            }
                            // Consumed so the settings page does not scroll under the pen.
                            change.consume()
                            change = awaitPointerEvent().changes.firstOrNull { it.id == change.id } ?: break
                        }
                    }
                },
        ) {
            @Suppress("UNUSED_EXPRESSION") state.version
            val pen = BrushCatalog.pen
            val base = 12.dp.toPx()
            for (line in state.strokes) {
                for (i in line.indices) {
                    val p = line[i]
                    val from = if (i > 0) line[i - 1] else p
                    val w = pen.widthAt(base, p.pressure, curve, strength)
                    drawLine(Color(0xFF1A1A1A), Offset(from.x, from.y), Offset(p.x, p.y), w, StrokeCap.Round)
                }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            val raw = state.latest
            Text(
                if (raw == null) "Draw with the pen to see its pressure." else
                    "Pen ${(raw * 100).roundToInt()} %, after curve ${(curve.apply(raw) * 100).roundToInt()} %, highest ${(state.peak * 100).roundToInt()} %",
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.weight(1f).padding(end = 8.dp),
            )
            TextButton(onClick = { state.clear() }) { Text("Clear") }
        }
        Explain("Stays under 100 %? Choose a softer curve.")
    }
}

@Composable
private fun Explain(text: String) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp))
}
