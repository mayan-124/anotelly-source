package app.anotelly.windows.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import app.anotelly.core.ui.design.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.anotelly.windows.debug.DebugStats
import kotlinx.coroutines.delay

/** Polls [stats] 10× a second; never touched by the input path. */
@Composable
fun DebugOverlay(stats: DebugStats, modifier: Modifier = Modifier) {
    var text by remember { mutableStateOf("") }
    LaunchedEffect(stats) {
        while (true) {
            text = format(stats.snapshot())
            delay(100)
        }
    }
    Column(
        modifier
            .widthIn(max = 600.dp)
            .background(Color(0xCC101418), RoundedCornerShape(6.dp))
            .padding(10.dp),
    ) {
        Text(text, color = Color(0xFFE8EAED), fontFamily = FontFamily.Monospace, fontSize = 12.sp, lineHeight = 16.sp)
    }
}

fun format(s: DebugStats.Snapshot): String = buildString {
    val e = s.last
    appendLine("backend     ${s.backendStatus.ifEmpty { "-" }}")
    appendLine("pointer     ${e?.kind ?: "-"}")
    appendLine("phase       ${e?.phase ?: "-"}   in range: ${yn(s.inRange)}   contact: ${yn(e?.inContact == true)}")
    appendLine("pressure    ${e?.pressure?.let { "%.3f".format(it) } ?: "none"}   (max this run ${"%.3f".format(s.maxPressureSeen)})")
    appendLine("tilt x/y    ${e?.tiltXDeg?.let { "%.1f°".format(it) } ?: "none"} / ${e?.tiltYDeg?.let { "%.1f°".format(it) } ?: "none"}")
    if (e?.tiltXDeg != null) {
        appendLine("tilt/az     ${"%.1f°".format(Math.toDegrees(e.tiltRad.toDouble()))} / ${"%.1f°".format(Math.toDegrees(e.azimuthRad.toDouble()))}")
    }
    appendLine("buttons     barrel: ${yn(e?.barrel == true)}   barrel 2: ${yn(e?.barrel2 == true)}")
    appendLine("eraser end  ${yn(e?.eraser == true)}")
    appendLine("position    ${e?.let { "%.1f, %.1f".format(it.x, it.y) } ?: "-"}")
    appendLine("samples/s   ${s.samplesPerSec}   in contact: ${s.contactSamplesPerSec}   coalesced: ${s.historicalPerSec}")
    appendLine("latency     ${lat(s.latency)}")
    appendLine("os→app      ${lat(s.osDelay)}")
    appendLine("draw        ${"%.2f".format(s.drawMs)} ms   strokes: ${s.strokes}")
    val n = s.seen
    appendLine("since reset tilt x ${rng(n.tiltXMin, n.tiltXMax)}  tilt y ${rng(n.tiltYMin, n.tiltYMax)}  min contact p ${if (n.minContactPressure.isNaN()) "-" else "%.3f".format(n.minContactPressure)}")
    appendLine("            hover ${yn(n.hover)}  leave ${yn(n.leave)}  barrel ${yn(n.barrel)}  barrel 2 ${yn(n.barrel2)}  eraser ${yn(n.eraser)}  peak contact/s ${n.maxContactSamplesPerSec}")
    if (!e?.raw.isNullOrEmpty()) append("raw         ${e!!.raw}")
}

private fun rng(a: Float, b: Float) = if (a.isNaN()) "-" else "%.1f..%.1f°".format(a, b)

private fun yn(b: Boolean) = if (b) "yes" else "no"

private fun lat(l: DebugStats.Latency?) =
    if (l == null) "n/a" else "avg %.1f  p50 %.1f  p95 %.1f  max %.1f ms  (n=%d)".format(l.avg, l.p50, l.p95, l.max, l.count)
