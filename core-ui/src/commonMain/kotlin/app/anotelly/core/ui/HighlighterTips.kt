package app.anotelly.core.ui

import androidx.compose.runtime.Composable
import app.anotelly.core.ink.PenConfig
import app.anotelly.core.model.HighlighterTip
import app.anotelly.core.ui.design.DsSegmented

@Composable
internal fun HighlighterTips(config: PenConfig, set: (PenConfig) -> Unit) {
    androidx.compose.material3.Text("The selected tip appears when you lift the pen. Live ink may look round.")
    DsSegmented(HighlighterTip.entries.map { it.name }, config.highlighterTip.ordinal,
        { set(config.copy(highlighterTip = HighlighterTip.entries[it])) }, fill = true)
}

internal fun ToolState.targetHelp(): String {
    val selected = eraserConfig.targets ?: return eraserHelp(eraserFilter, eraseTape)
    if (selected.isEmpty()) return "Nothing selected. Choose what to erase."
    return "Erase only " + selected.joinToString { it.name.lowercase() } + (if (EraseTarget.Tape in selected) "." else ". Tape stays.")
}
