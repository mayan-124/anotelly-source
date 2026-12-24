package app.anotelly.windows.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Slider
import app.anotelly.core.ui.design.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import kotlinx.coroutines.delay
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.anotelly.core.ink.PressureCurve
import app.anotelly.windows.PenSettings

/** Pressure curve (restyles every stroke), width and smoothing (new strokes), mouse fallback. */
@Composable
fun PenSettingsRow(settings: PenSettings, pressure: () -> Float?) {
    LaunchedEffect(settings) {
        while (true) { settings.lastPressure = pressure(); delay(50) }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("Pressure curve ${"%.2f".format(settings.curveExponent)}", fontSize = 13.sp, modifier = Modifier.width(130.dp))
        Slider(
            value = settings.curveSliderPosition,
            onValueChange = { settings.curveSliderPosition = it },
            modifier = Modifier.width(160.dp),
        )
        CurvePreview(PressureCurve(settings.curveExponent), settings.lastPressure)
        Text("Width ${"%.1f".format(settings.width)} pt", fontSize = 13.sp, modifier = Modifier.width(80.dp))
        Slider(value = settings.width, onValueChange = { settings.width = it }, valueRange = 0.5f..12f, modifier = Modifier.width(120.dp))
        Text("Smoothing ${"%.2f".format(settings.streamline)}", fontSize = 13.sp, modifier = Modifier.width(110.dp))
        Slider(value = settings.streamline, onValueChange = { settings.streamline = it }, valueRange = 0f..0.9f, modifier = Modifier.width(120.dp))
        Checkbox(checked = settings.sideButtonErases, onCheckedChange = { settings.sideButtonErases = it })
        Text("Side button erases", fontSize = 13.sp)
        Checkbox(checked = settings.mouseDraws, onCheckedChange = { settings.mouseDraws = it })
        Text("Mouse draws (simulated pressure)", fontSize = 13.sp)
    }
}

/** The curve, raw pressure on x and effective pressure on y, with the pen's current pressure. */
@Composable
fun CurvePreview(curve: PressureCurve, current: Float?, modifier: Modifier = Modifier.size(40.dp)) {
    Canvas(modifier.background(Color.White)) {
        val w = size.width
        val h = size.height
        drawLine(Color(0xFFCCCCCC), Offset(0f, h), Offset(w, 0f))
        val path = Path()
        for (i in 0..20) {
            val x = i / 20f
            val px = x * w
            val py = h - curve.apply(x) * h
            if (i == 0) path.moveTo(px, py) else path.lineTo(px, py)
        }
        drawPath(path, Color(0xFF1E4FD8), style = Stroke(2f))
        if (current != null) drawCircle(Color(0xFFD32F2F), 3f, Offset(current * w, h - curve.apply(current) * h))
    }
}
