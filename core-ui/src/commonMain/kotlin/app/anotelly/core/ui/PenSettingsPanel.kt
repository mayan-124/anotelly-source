package app.anotelly.core.ui



import androidx.compose.foundation.Canvas

import androidx.compose.foundation.background

import androidx.compose.foundation.border








import androidx.compose.foundation.layout.height

import androidx.compose.foundation.layout.padding

import androidx.compose.foundation.layout.size

import androidx.compose.foundation.layout.width




import androidx.compose.foundation.shape.RoundedCornerShape




import androidx.compose.material3.MaterialTheme






import androidx.compose.runtime.Composable

import androidx.compose.runtime.getValue


import androidx.compose.runtime.remember

import androidx.compose.runtime.setValue


import androidx.compose.ui.Modifier

import androidx.compose.ui.draw.clipToBounds

import androidx.compose.ui.geometry.Offset

import androidx.compose.ui.graphics.Color

import androidx.compose.ui.graphics.Path

import androidx.compose.ui.graphics.drawscope.Stroke

import androidx.compose.ui.graphics.drawscope.withTransform




import androidx.compose.ui.unit.dp

import app.anotelly.core.ink.InkParam

import app.anotelly.core.ink.PenConfig

import app.anotelly.core.ink.PressureCurve

import app.anotelly.core.ink.Stabilizer



import app.anotelly.core.model.StrokePoints

import kotlin.math.PI



import kotlin.math.roundToInt

import kotlin.math.sin

import app.anotelly.core.model.Stroke as InkStroke



/** Which page of the pen settings panel is showing. */




/**

 * Per-pen settings for [brushId] (batch C): a live preview stroke, then Stability, Tip,

 * Sensitivity, Thickness, Concentration, Handwriting prediction, the pen's colours and Reset;

 * the Advanced page has the pressure curve and tilt response. Every change applies and is saved

 * at once. Shared by Android and Windows.

 */

internal val CURVE_PRESETS = listOf("Soft" to 0.6f, "Linear" to 1f, "Firm" to 1.7f)



/** One Advanced control of an ink pen: key, title, explanation, and how the value is shown. */

internal class InkControl(val key: Int, val title: String, val detail: String, val degrees: Boolean = false)



internal val INK_CONTROLS = listOf(

    InkControl(InkParam.WIDTH_MIN, "Width at light pressure", "How wide the line is when you barely press. 100 % keeps the width even."),

    InkControl(InkParam.SPEED_THIN, "Thinning when fast", "How much quick strokes get thinner, as ink has less time to flow."),

    InkControl(InkParam.SLOW_SWELL, "Swelling when slow", "How much slow strokes get wider as more ink flows."),

    InkControl(InkParam.NIB_ANGLE, "Nib angle", "Direction of the nib's broad side. Lines across it are widest.", degrees = true),

    InkControl(InkParam.NIB_THIN, "Nib roundness", "Width along the nib's edge compared with across it. 100 % is a round tip."),

    InkControl(InkParam.TAPER, "End taper", "Width at an end you flick off quickly. 100 % keeps round ends."),

    InkControl(InkParam.POOLING, "Ink pooling", "How much wider and darker the line is where the pen rests at a start or end."),

    InkControl(InkParam.START_BLOB, "Start blob", "A small blob of ink where the pen first touches the page."),

    InkControl(InkParam.BASE_ALPHA, "Ink body", "How dense the line is before pressure and flow add to it. 100 % is solid."),

    InkControl(InkParam.DARKENING, "Darkening with pressure", "How much darker the line gets when you press harder."),

    InkControl(InkParam.FLOW, "Flow variation", "How much the ink density varies along the line."),

    InkControl(InkParam.SKIP, "Skipping when fast", "How often a very fast line fades for a moment, as a ballpoint does."),

)



/** Ink pens (pen types): every preset value, with Reset ink. Changes apply to new strokes only. */

/** The in-app explanation of the ink pens. */

const val INK_PEN_HELP = "Ballpoint: an even line that darkens a little as you press, with a small blob where it starts and faint skips when you move very fast. " +

    "Fountain pen: swells when you press or slow down, thins when fast, is widest across its nib, pools ink where it rests and tapers when flicked. " +

    "Pen: an even, crisp line with round ends. A dot (•) marks a value you changed. Changes apply to new strokes; what you already wrote keeps its look."



/** 2.4 → "2.4 pt", 12 → "12 pt". */

fun formatWidth(w: Float): String {

    val r = (w * 100f).roundToInt() / 100f

    val s = if (r == r.toInt().toFloat()) r.toInt().toString() else r.toString()

    return "$s pt"

}



/** The pressure curve as a graph: raw pressure across, effective pressure up. */

@Composable
internal fun CurveGraph(exponent: Float, modifier: Modifier) {

    val line = MaterialTheme.colorScheme.primary

    val grid = MaterialTheme.colorScheme.outlineVariant

    Canvas(modifier.border(1.dp, grid, RoundedCornerShape(6.dp)).padding(8.dp)) {

        val w = size.width; val h = size.height

        drawLine(grid, Offset(0f, h), Offset(w, 0f), 1f)

        val curve = PressureCurve(exponent)

        val path = Path()

        for (k in 0..40) {

            val x = k / 40f

            val y = curve.apply(x)

            if (k == 0) path.moveTo(x * w, h - y * h) else path.lineTo(x * w, h - y * h)

        }

        drawPath(path, line, style = Stroke(2.5f))

    }

}



/**

 * The preview: an S-curve with pressure rising and falling, some tilt and a little hand

 * jitter, drawn by the same code as the page. Stability is applied as it would be on lift.

 */

@Composable
fun PenPreview(c: PenConfig, modifier: Modifier) {

    val sample = remember { previewPoints() }

    val stamps = LocalStampPainter.current

    Canvas(modifier.background(Color.White, RoundedCornerShape(8.dp)).border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(8.dp)).clipToBounds()) {

        val stroke = previewStroke(c, sample)

        // The sample spans 0..PREVIEW_W x 0..PREVIEW_H page units; fit it with a margin.

        val s = minOf(size.width / (PREVIEW_W + maxOf(24f, c.width + 8f)), size.height / (PREVIEW_H + maxOf(24f, c.width + 8f)))

        val ox = (size.width - PREVIEW_W * s) / 2f

        val oy = (size.height - PREVIEW_H * s) / 2f

        withTransform({ translate(ox, oy); scale(s, s, Offset.Zero) }) { drawModelStroke(stroke, stamps) }

    }

}



private const val PREVIEW_W = 220f

private const val PREVIEW_H = 56f



/** Stroke the preview draws for [c]; also used by the tests. */

fun previewStroke(c: PenConfig, sample: StrokePoints = previewPoints()): InkStroke =

    InkStroke("preview", penBrush(c, seed = 7L), Stabilizer.apply(sample, c.stability))



/** The preview's sample points (fixed, so the preview only changes with the settings). */

fun previewPoints(): StrokePoints {

    val n = 90

    val b = StrokePoints.Builder(n)

    var seed = 7L

    fun jitter(): Float { seed = (seed * 0x5DEECE66DL + 0xBL) and ((1L shl 48) - 1); return ((seed ushr 24).toFloat() / (1 shl 24) - 0.5f) * 1.6f }

    for (i in 0 until n) {

        val u = i / (n - 1f)

        val x = u * PREVIEW_W

        val y = PREVIEW_H / 2f + sin(u * 2f * PI.toFloat()) * PREVIEW_H * 0.36f

        val pressure = 0.15f + 0.85f * sin(u * PI.toFloat())

        val tilt = 0.2f + 0.9f * u

        b.add(x + jitter(), y + jitter(), pressure, tilt, 0.8f, i * 8)

    }

    return b.build()

}
