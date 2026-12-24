package app.anotelly.core.ui

import app.anotelly.core.ui.design.ConfirmButton
import app.anotelly.core.ui.design.FilterChip
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import app.anotelly.core.ui.design.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import app.anotelly.core.ink.PenConfig
import app.anotelly.core.ink.StampConfig
import app.anotelly.core.ink.StampVariant
import app.anotelly.core.ink.stamp.StampParam
import app.anotelly.core.ink.stamp.StampPreset
import app.anotelly.core.ink.stamp.TipShape
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.roundToInt

/** In-app explanation of stamp brushes, shown on their settings pages. */
const val STAMP_BRUSH_HELP =
    "Textured brushes are drawn as many small stamps of a tip along your stroke. Pressure, speed and tilt change each stamp's " +
        "size, ink and spread, and the paper's grain shows through. Each stroke keeps the preset it was drawn with, so changing " +
        "a preset later never changes what you already drew."

/**
 * The presets of a stamp brush: the built-in one and the user's duplicates, with Duplicate,
 * Rename and Delete. The selected one is what the brush draws with.
 */
@Composable
fun StampPresetRow(c: PenConfig, onChange: (PenConfig) -> Unit, newUid: () -> String) {
    var renaming by remember { mutableStateOf<StampVariant?>(null) }
    val active = StampConfig.active(c)
    Column(Modifier.padding(top = 4.dp)) {
        Text("Preset", style = MaterialTheme.typography.labelLarge)
        for (row in c.stampVariants.chunked(3)) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for (v in row) {
                    FilterChip(
                        v.uid == active.uid,
                        { onChange(StampConfig.select(c, v.uid)) },
                        label = { Text(v.name + if (v.isEdited) " •" else "") },
                    )
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = { onChange(StampConfig.duplicate(c, newUid())) }, enabled = c.stampVariants.size < StampVariant.MAX_VARIANTS) { Text("Duplicate") }
            TextButton(onClick = { renaming = active }) { Text("Rename") }
            TextButton(onClick = { onChange(StampConfig.reset(c)) }, enabled = StampConfig.reset(c) != c) { Text("Reset preset") }
            if (!active.isBuiltIn) TextButton(onClick = { onChange(StampConfig.delete(c, active.uid)) }) { Text("Delete") }
        }
        Text(
            "• marks a preset you have changed. Duplicate keeps a copy under its own name; Reset puts the selected preset back to the built-in one.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    renaming?.let { v ->
        var text by remember(v.uid) { mutableStateOf(v.name) }
        LayerAlertDialog(
            onDismissRequest = { renaming = null },
            title = { Text("Rename preset") },
            text = { OutlinedTextField(text, { text = it.take(StampVariant.MAX_NAME) }, singleLine = true, modifier = Modifier.leavesWithKeyboard(), label = { Text("Name") }) },
            confirmButton = { ConfirmButton(onClick = { onChange(StampConfig.rename(c, v.uid, text)); renaming = null }, enabled = text.isNotBlank()) { Text("Rename") } },
            dismissButton = { TextButton(onClick = { renaming = null }) { Text("Cancel") } },
        )
    }
}

/**
 * The Advanced page of a stamp brush: tip, stroke, grain and the responses to pressure, speed
 * and tilt. Every change applies at once to the selected preset and is saved.
 */
@Composable
fun StampAdvanced(c: PenConfig, onChange: (PenConfig) -> Unit) {
    val p = StampConfig.preset(c)
    fun set(param: StampParam, v: Float) = onChange(StampConfig.withParam(c, param, v))

    Section("Tip")
    for (row in TipShape.entries.chunked(3)) Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        for (t in row) FilterChip(p.tip == t, { set(StampParam.Tip, t.code.toFloat()) }, label = { Text(t.label) })
    }
    ParamSlider(p, StampParam.Hardness, "How sharp the tip's edge is (round, spray and wash tips).") { set(StampParam.Hardness, it) }
    ParamSlider(p, StampParam.Roundness, "100 % is round; lower values flatten the tip.") { set(StampParam.Roundness, it) }
    ParamSlider(p, StampParam.Angle, "Which way a flat tip points.") { set(StampParam.Angle, it) }
    ParamSlider(p, StampParam.AngleJitter, "Each stamp turns by a random amount up to this.") { set(StampParam.AngleJitter, it) }
    SwitchLine("Tip follows the stroke", "The tip turns with the direction you draw in, like a flat brush.", p.followDirection) { set(StampParam.FollowDirection, if (it) 1f else 0f) }

    Section("Stroke")
    ParamSlider(p, StampParam.Spacing, "Distance between stamps, as a share of their size. Lower is smoother and slower.") { set(StampParam.Spacing, it) }
    ParamSlider(p, StampParam.Flow, "Ink in each stamp. Low flow builds up where stamps overlap.") { set(StampParam.Flow, it) }
    ParamSlider(p, StampParam.Opacity, "The most ink one stroke can lay down.") { set(StampParam.Opacity, it) }
    ParamSlider(p, StampParam.Scatter, "Stamps wander off the line by up to this share of their size.") { set(StampParam.Scatter, it) }
    ParamSlider(p, StampParam.SizeJitter, "Random change in each stamp's size.") { set(StampParam.SizeJitter, it) }
    ParamSlider(p, StampParam.FlowJitter, "Random change in each stamp's ink.") { set(StampParam.FlowJitter, it) }
    ParamSlider(p, StampParam.Streaks, "Parts of the tip run dry and fill again along the stroke.") { set(StampParam.Streaks, it) }
    ParamSlider(p, StampParam.StreakLength, "How far along the stroke a streak changes.") { set(StampParam.StreakLength, it) }

    Section("Paper grain")
    ParamSlider(p, StampParam.Grain, "How much the paper's grain breaks up the ink. The grain stays fixed to the page.") { set(StampParam.Grain, it) }
    ParamSlider(p, StampParam.GrainScale, "Size of the grain's cells on the page.") { set(StampParam.GrainScale, it) }
    ParamSlider(p, StampParam.GrainPressureFill, "Pressing harder fills the grain in, as with a pencil.") { set(StampParam.GrainPressureFill, it) }

    Section("Pressure, speed and tilt")
    Text("Pressure curve", style = MaterialTheme.typography.labelLarge)
    PresetCurve(p.pressureCurve, Modifier.fillMaxWidth().height(90.dp))
    ParamSlider(p, StampParam.PressureCurve, "Below 1: light pressure already counts a lot. Above 1: you must press harder.") { set(StampParam.PressureCurve, it) }
    ResponseRow("Size", p, StampParam.SizePressure, StampParam.SizeSpeed, StampParam.SizeTilt, ::set)
    ResponseRow("Ink (flow)", p, StampParam.FlowPressure, StampParam.FlowSpeed, StampParam.FlowTilt, ::set)
    ResponseRow("Scatter", p, StampParam.ScatterPressure, StampParam.ScatterSpeed, StampParam.ScatterTilt, ::set)
    ParamSlider(p, StampParam.TiltFlatten, "Laying the pen over flattens the tip along it, for shading with the side.") { set(StampParam.TiltFlatten, it) }
    ParamSlider(p, StampParam.SpeedRef, "The drawing speed that counts as fast.") { set(StampParam.SpeedRef, it) }
    ParamSlider(p, StampParam.SpeedSmoothing, "How calmly the measured speed follows your hand.") { set(StampParam.SpeedSmoothing, it) }
    Text(
        "Pressure: 0 % ignores it, 100 % follows it fully. Speed and tilt: negative values shrink when fast or tilted, positive values grow. " +
            "Size is the brush's thickness on the main page.",
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Text(STAMP_BRUSH_HELP, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 6.dp))
}

@Composable
private fun Section(title: String) {
    Text(title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(top = 10.dp))
}

@Composable
private fun SwitchLine(title: String, detail: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().clickable { onChange(!checked) }.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, style = MaterialTheme.typography.labelLarge)
            Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked, onChange)
    }
}

/** Pressure, speed and tilt response of one value, as three compact sliders. */
@Composable
private fun ResponseRow(title: String, p: StampPreset, pressure: StampParam, speed: StampParam, tilt: StampParam, set: (StampParam, Float) -> Unit) {
    Text(title, style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 6.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for ((name, param) in listOf("Pressure" to pressure, "Speed" to speed, "Tilt" to tilt)) {
            Column(Modifier.weight(1f)) {
                Text("$name ${formatParam(param, p[param])}", style = MaterialTheme.typography.bodySmall)
                Slider(p[param], { set(param, it) }, valueRange = param.min..param.max)
            }
        }
    }
}

@Composable
private fun ParamSlider(p: StampPreset, param: StampParam, detail: String, onChange: (Float) -> Unit) {
    Column(Modifier.padding(top = 2.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(param.label, style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
            Text(formatParam(param, p[param]), style = MaterialTheme.typography.labelLarge)
        }
        val log = param in LOG_PARAMS
        if (log) {
            val lo = kotlin.math.ln(param.min); val hi = kotlin.math.ln(param.max)
            Slider(((kotlin.math.ln(p[param]) - lo) / (hi - lo)).coerceIn(0f, 1f), { onChange(kotlin.math.exp(lo + it * (hi - lo))) })
        } else {
            Slider(p[param], onChange, valueRange = param.min..param.max)
        }
        Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** Parameters whose sliders run on a log scale (fine control at the small end). */
private val LOG_PARAMS = setOf(StampParam.Spacing, StampParam.GrainScale, StampParam.SpeedRef, StampParam.SpeedSmoothing, StampParam.StreakLength, StampParam.PressureCurve, StampParam.Flow)

/** How a parameter's value reads in the panel. */
fun formatParam(p: StampParam, v: Float): String = when (p) {
    StampParam.Angle, StampParam.AngleJitter -> "${v.roundToInt()}°"
    StampParam.GrainScale, StampParam.StreakLength -> "${(v * 10f).roundToInt() / 10f} pt"
    StampParam.SpeedRef -> "${v.roundToInt()} pt/s"
    StampParam.SpeedSmoothing -> "${v.roundToInt()} ms"
    StampParam.PressureCurve -> "${(v * 100f).roundToInt() / 100f}"
    StampParam.Tip -> TipShape.fromCode(v.roundToInt()).label
    StampParam.FollowDirection -> if (v >= 0.5f) "On" else "Off"
    StampParam.SizeSpeed, StampParam.SizeTilt, StampParam.FlowSpeed, StampParam.FlowTilt,
    StampParam.ScatterSpeed, StampParam.ScatterTilt -> (if (v > 0.005f) "+" else if (v < -0.005f) "−" else "") + "${abs(v * 100f).roundToInt()} %"
    else -> "${(v * 100f).roundToInt()} %"
}

@Composable
private fun PresetCurve(exponent: Float, modifier: Modifier) {
    val line = MaterialTheme.colorScheme.primary
    val grid = MaterialTheme.colorScheme.outlineVariant
    Canvas(modifier.border(1.dp, grid, RoundedCornerShape(6.dp)).padding(8.dp)) {
        val w = size.width; val h = size.height
        drawLine(grid, Offset(0f, h), Offset(w, 0f), 1f)
        val path = Path()
        for (k in 0..40) {
            val x = k / 40f
            val y = x.pow(exponent)
            if (k == 0) path.moveTo(x * w, h - y * h) else path.lineTo(x * w, h - y * h)
        }
        drawPath(path, line, style = Stroke(2.5f))
    }
}
