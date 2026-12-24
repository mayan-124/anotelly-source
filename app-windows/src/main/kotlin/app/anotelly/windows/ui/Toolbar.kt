package app.anotelly.windows.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedButton
import app.anotelly.core.ui.design.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.anotelly.windows.SpikeState
import app.anotelly.windows.input.BackendId

@Composable
fun Toolbar(state: SpikeState) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Input:", fontSize = 13.sp)
            for (id in BackendId.entries) {
                FilterChip(
                    selected = state.backendId == id,
                    onClick = { state.select(id) },
                    label = { Text(id.label, fontSize = 13.sp) },
                )
            }
            OutlinedButton(onClick = { state.ink.clear() }) { Text("Clear", fontSize = 13.sp) }
            OutlinedButton(onClick = { state.stats.resetLatency() }) { Text("Reset stats", fontSize = 13.sp) }
            OutlinedButton(onClick = { state.saveReport() }) { Text("Save to report", fontSize = 13.sp) }
            state.reportMessage?.let { Text(it, fontSize = 12.sp) }
        }
        PenSettingsRow(state.settings) { state.stats.snapshot().last?.takeIf { it.inContact }?.pressure }
        state.backendError?.let {
            Text(it, color = Color(0xFFB00020), fontSize = 12.sp,
                modifier = Modifier.background(Color(0xFFFFEBEE), RoundedCornerShape(4.dp)).padding(4.dp))
        }
    }
}
